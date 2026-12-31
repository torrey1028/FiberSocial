package com.myhobbyislearning.fibersocial.chat

import com.myhobbyislearning.fibersocial.auth.ForbiddenException
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.auth.SessionExpirySignal
import com.myhobbyislearning.fibersocial.auth.SessionScoped
import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.net.isNoNetworkFailure
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlin.random.Random
import kotlin.time.Clock

/** The state of the chat screen, as emitted by [ChatViewModel]. */
sealed class ChatState {
    /** The history is being read. */
    data object Loading : ChatState()

    /**
     * The history is loaded. A room with no lines is a loaded state whose
     * [ChatHistory.messages] is empty: the screen shows its empty text.
     *
     * @property refreshing Whether a refresh is in flight over this content. The lines stay on
     *   screen under the pull spinner until the new result lands.
     */
    data class Loaded(val history: ChatHistory, val refreshing: Boolean = false) : ChatState()

    /**
     * Loading failed.
     *
     * @property message Text that is safe to show.
     * @property stale The history that a failed refresh was showing, if it was one. The screen
     *   shows the error, not these lines.
     */
    // Not a data class: each failure must be a new value, so two failures never compare equal.
    class Error(val message: String, val stale: Loaded? = null) : ChatState()
}

/** The state of sending one line, kept apart from the history so a failure never hides the lines. */
sealed class ChatSendState {
    /** Nothing is being sent. */
    data object Idle : ChatSendState()

    /** A line is on its way. A second send is ignored until it ends. */
    data object Sending : ChatSendState()

    /**
     * The last send failed. The typed text is still in [ChatViewModel.draft].
     *
     * @property message Text that is safe to show.
     */
    // Not a data class: each failure must be a new value, so two failures never compare equal.
    class Failed(val message: String) : ChatSendState()
}

/** Whether the open room is receiving live lines. */
enum class ChatLiveStatus {
    /** No live socket: the screen is not open on a room, or the session expired. */
    Off,

    /** The first socket is being opened and has not failed yet. No notice shows. */
    Connecting,

    /** The socket is open: new lines arrive without a refresh. */
    Live,

    /** The socket failed after a try and a new try is scheduled. The lines on screen are unchanged. */
    Paused,

    /**
     * The server refused the socket (HTTP 403). No new try is made while the screen stays open;
     * the lines on screen are unchanged and a refresh still reads the room.
     */
    Refused,
}

/**
 * Drives the chat screen: reads the history of one group chat room, sends lines to it, and
 * while the screen is open ([startLive] to [stopLive]) adds the lines the live socket pushes.
 * Live lines are matched to the history by line id, so a line that is in both, such as one the
 * user just sent, shows once. Every time the socket reconnects the history is read again and
 * merged, whether or not the server replays missed lines. Chat text is user content, so it is
 * never logged here.
 *
 * @param apiClient Reads the chat page.
 * @param scope Coroutine scope tied to the host ViewModel's lifecycle.
 * @param liveClient Opens the live socket of a room.
 * @param reconnectDelayMillis How long to wait before a new try, the site's random 5 to 10 s.
 * @param refetchOnReconnect Whether a socket that opens again (after a drop, or after the screen
 *   came back from the background) reads the page again. Off: **the page read is what can post a
 *   "has joined the chat" line that the whole room sees** (see `docs/planning/group-chat.md`,
 *   "What chat-6 found"), so a return reads nothing and the socket resumes from the last frame
 *   id (`last_event_id`). Whether the server replays the lines of the gap is not proven; the
 *   user can pull to refresh. On: the old behaviour, a read on every reconnect. While the socket
 *   is live the model asks the site's users call every [PRESENCE_HEARTBEAT_MILLIS], as the site's
 *   page does, because that call may be what keeps the user in the room. It posts no line.
 * @param nowSeconds The clock, in Unix seconds. It dates a page read (see [stopLive]).
 */
class ChatViewModel internal constructor(
    private val apiClient: RavelryApiClient,
    private val scope: CoroutineScope,
    private val liveClient: ChatLiveClient,
    private val reconnectDelayMillis: () -> Long,
    private val refetchOnReconnect: Boolean = false,
    private val nowSeconds: () -> Long = { Clock.System.now().epochSeconds },
) : SessionScoped {

    constructor(apiClient: RavelryApiClient, scope: CoroutineScope) :
        this(
            apiClient,
            scope,
            apiClient.chatLiveClient(),
            { Random.nextLong(RECONNECT_MIN_MILLIS, RECONNECT_MAX_MILLIS) },
        )

    private val _state = MutableStateFlow<ChatState>(ChatState.Loading)
    private val sessionExpirySignal = SessionExpirySignal()

    /** Counts account resets. A load that started before a reset is dropped when it ends. */
    private var sessionGeneration = 0

    /** Counts loads. Only the newest load may publish its result. */
    private var loadCounter = 0

    private val _sendState = MutableStateFlow<ChatSendState>(ChatSendState.Idle)
    private val _draft = MutableStateFlow("")

    /** Counts sends, so a send that ends after a reset is dropped. */
    private var sendGeneration = 0

    /** Observable chat state. */
    val state: StateFlow<ChatState> = _state.asStateFlow()

    private val _liveStatus = MutableStateFlow(ChatLiveStatus.Off)
    private var liveJob: Job? = null

    /** The lines the socket delivered for the open room, kept so a history read never drops one. */
    private val liveLines = LinkedHashMap<Long, ChatMessage>()
    private var liveChatId: Long? = null

    /**
     * The id of the newest frame seen and the room it belongs to. It survives [stopLive], so a
     * return from the background resumes the socket there. It is dropped for another room.
     */
    private var resumeEventId: String? = null
    private var resumeEventRoom: Long? = null

    /**
     * The second the last non-refresh read of [readRoom] began. [stopLive] uses it, less
     * [RESUME_CLOCK_MARGIN_SECONDS], as the resume id of a room that no frame has set one for,
     * so a return asks the socket for every line since the read.
     */
    private var readStartedAt: Long? = null
    private var readRoom: Long? = null

    private val _presence = MutableStateFlow<ChatPresence?>(null)
    private var presenceJob: Job? = null
    private var heartbeatJob: Job? = null

    private val _sentCount = MutableStateFlow(0)

    /** How many sends have succeeded. The screen scrolls to the end when it grows. */
    val sentCount: StateFlow<Int> = _sentCount.asStateFlow()

    /**
     * Who is in the room: from the page when it is read, and from the site's users call after a
     * join or leave frame. Null until a page has been read.
     */
    val presence: StateFlow<ChatPresence?> = _presence.asStateFlow()

    /** The room whose live socket [stopLive] ended, so the next [startLive] of it reads the room again. */
    private var stoppedLiveChatId: Long? = null

    /**
     * Whether live lines arrive. The screen shows a notice while it is [ChatLiveStatus.Paused]
     * or [ChatLiveStatus.Refused].
     */
    val liveStatus: StateFlow<ChatLiveStatus> = _liveStatus.asStateFlow()

    /** Observable state of the send action, separate from [state]. */
    val sendState: StateFlow<ChatSendState> = _sendState.asStateFlow()

    /** The text typed so far. It is kept after a failed send and cleared after a successful one. */
    val draft: StateFlow<String> = _draft.asStateFlow()

    /** Sets the typed text. A failed send is dismissed when the user edits. */
    fun setDraft(text: String) {
        _draft.value = text
        if (_sendState.value is ChatSendState.Failed) _sendState.value = ChatSendState.Idle
    }

    /** @see SessionExpirySignal.flow */
    val sessionExpired: Flow<Unit> = sessionExpirySignal.flow

    /**
     * Reads the history of the room [chatId], replacing any previous state.
     *
     * @param refresh `true` for a pull-to-refresh or a retry after a failed refresh: loaded lines
     *   stay in the state with [ChatState.Loaded.refreshing] set. Otherwise the state is
     *   [ChatState.Loading]. Session expiry leaves the state at [ChatState.Loading] and emits
     *   [sessionExpired]. Cancellation is never shown as an error. A load that is not a
     *   refresh also drops the draft and the send state, so a line typed in one room is never
     *   sent to another. A load that is not a refresh also notes the second its read began, for
     *   [stopLive].
     */
    fun load(chatId: Long, refresh: Boolean = false) {
        if (!refresh) {
            sendGeneration++
            _sendState.value = ChatSendState.Idle
            _draft.value = ""
        }
        if (!refresh) {
            _presence.value = null
            // A room opened fresh starts its socket "now": the page read has the lines.
            resumeEventId = null
            resumeEventRoom = null
            // A return before this read ends must not use the time of an older visit.
            readStartedAt = null
            readRoom = null
        }
        val generation = sessionGeneration
        val expiryToken = sessionExpirySignal.token()
        val load = ++loadCounter
        val readStartedAtSeconds = nowSeconds()
        val stale = if (refresh) {
            when (val current = _state.value) {
                is ChatState.Loaded -> current.takeIf { it.history.chatId == chatId }
                is ChatState.Error -> current.stale?.takeIf { it.history.chatId == chatId }
                ChatState.Loading -> null
            }
        } else {
            null
        }
        // Synchronously, not inside the coroutine: a host whose scope dispatches later (iOS)
        // must not show one frame without the pull spinner.
        _state.value = stale?.copy(refreshing = true) ?: ChatState.Loading
        scope.launch {
            if (generation != sessionGeneration) return@launch
            AppLog.d("ChatViewModel.load($chatId)")
            val result = try {
                ChatState.Loaded(withLiveLines(apiClient.getChatHistory(chatId)))
            } catch (e: CancellationException) {
                throw e
            } catch (e: SessionExpiredException) {
                if (generation != sessionGeneration) return@launch
                AppLog.d("ChatViewModel.load session expired")
                sessionExpirySignal.signal(expiryToken)
                ChatState.Loading
            } catch (e: ChatUnavailableException) {
                // Not a RavelryException: it needs its own branch next to the generic one.
                AppLog.error("ChatViewModel.load unavailable", e)
                ChatState.Error(CHAT_UNAVAILABLE_MESSAGE, stale?.copy(refreshing = false))
            } catch (e: ForbiddenException) {
                // A 403 is a refused permission, not an expired session.
                AppLog.error("ChatViewModel.load forbidden", e)
                ChatState.Error(CHAT_FORBIDDEN_MESSAGE, stale?.copy(refreshing = false))
            } catch (e: Exception) {
                AppLog.error("ChatViewModel.load failed", e)
                ChatState.Error(CHAT_LOAD_FAILED_MESSAGE, stale?.copy(refreshing = false))
            }
            if (generation != sessionGeneration || load != loadCounter) return@launch
            _state.value = result
            if (result is ChatState.Loaded) {
                _presence.value = presenceOf(result.history)
                if (!refresh) {
                    readStartedAt = readStartedAtSeconds
                    readRoom = chatId
                }
            }
        }
    }

    private fun presenceOf(history: ChatHistory) = ChatPresence(history.presentUsers, emptyList())

    /**
     * Sends the [draft] to the room [chatId]. Text that is blank is not sent, and a send while
     * another is in flight is ignored. On success the draft is cleared (unless the user typed
     * on meanwhile) and the history is read again with [load] (`refresh = true`), so the lines
     * stay on screen. On failure the draft and the lines stay and [sendState] is
     * [ChatSendState.Failed]. Session expiry emits [sessionExpired] and keeps the draft.
     * Cancellation is never shown as an error.
     */
    fun send(chatId: Long) {
        val text = _draft.value.trim()
        if (text.isEmpty() || _sendState.value == ChatSendState.Sending) return
        val generation = sessionGeneration
        val send = ++sendGeneration
        val expiryToken = sessionExpirySignal.token()
        // Synchronously, so a second tap before the coroutine runs is already ignored.
        _sendState.value = ChatSendState.Sending
        scope.launch {
            if (generation != sessionGeneration) return@launch
            AppLog.d("ChatViewModel.send($chatId)")
            var sent = false
            val result: ChatSendState = try {
                apiClient.sendChatMessage(chatId, text)
                sent = true
                ChatSendState.Idle
            } catch (e: CancellationException) {
                throw e
            } catch (e: SessionExpiredException) {
                if (generation != sessionGeneration) return@launch
                AppLog.d("ChatViewModel.send session expired")
                sessionExpirySignal.signal(expiryToken)
                ChatSendState.Idle
            } catch (e: ChatUnavailableException) {
                AppLog.error("ChatViewModel.send unavailable", e)
                ChatSendState.Failed(CHAT_UNAVAILABLE_MESSAGE)
            } catch (e: ForbiddenException) {
                // A 403 is a refused permission, not an expired session.
                AppLog.error("ChatViewModel.send forbidden", e)
                ChatSendState.Failed(CHAT_SEND_FORBIDDEN_MESSAGE)
            } catch (e: Exception) {
                AppLog.error("ChatViewModel.send failed", e)
                ChatSendState.Failed(CHAT_SEND_FAILED_MESSAGE)
            }
            if (generation != sessionGeneration || send != sendGeneration) return@launch
            _sendState.value = result
            if (sent) {
                _sentCount.value++
                // Keep what the user typed since the tap: only the sent text is cleared.
                if (_draft.value.trim() == text) _draft.value = ""
                load(chatId, refresh = true)
            }
        }
    }

    /**
     * Starts the live socket of the room [chatId], and replaces a socket of another room. The socket
     * stays up, and is opened again after a failure, until [stopLive]. Call it when the chat
     * screen opens and when the app starts again: there is no background connection. Lines that
     * arrive are added to the loaded history (or kept until it loads). When the socket of the
     * same room was stopped before, the first connect reads the room again, like a reconnect.
     */
    fun startLive(chatId: Long) {
        detachFeed()
        liveJob?.cancel()
        liveLines.clear()
        liveChatId = chatId
        _liveStatus.value = ChatLiveStatus.Connecting
        val generation = sessionGeneration
        val refetchOnOpen = stoppedLiveChatId == chatId
        stoppedLiveChatId = null
        liveJob = scope.launch { runLive(chatId, generation, refetchOnOpen) }
    }

    /**
     * Ends the live socket. Call it when the chat screen closes or the app stops. When no frame
     * has set the room's resume id, the second its page read began, less
     * [RESUME_CLOCK_MARGIN_SECONDS], becomes the id (`<seconds>:0`), so the next [startLive] asks
     * for the lines of the gap.
     */
    fun stopLive() {
        detachFeed()
        if (liveJob != null) AppLog.d("chat live socket stopped")
        liveJob?.cancel()
        liveJob = null
        presenceJob?.cancel()
        presenceJob = null
        heartbeatJob?.cancel()
        heartbeatJob = null
        liveLines.clear()
        // Left before any frame arrived: the list is as old as the page read. Without an id the
        // next socket would start "now" and every line sent in the gap would be missing until a
        // pull to refresh. The id has the form of the site's own (`<Unix seconds>:0`); a line
        // that the read already showed is not added twice.
        val room = liveChatId
        val readAt = readStartedAt
        if (room != null && readAt != null && readRoom == room &&
            (resumeEventId == null || resumeEventRoom != room)
        ) {
            resumeEventId = "${readAt - RESUME_CLOCK_MARGIN_SECONDS}:0"
            resumeEventRoom = room
        }
        stoppedLiveChatId = liveChatId
        liveChatId = null
        _liveStatus.value = ChatLiveStatus.Off
    }

    private var feedJob: Job? = null

    /**
     * Shows the joined room's lines from [feed], the one connection the service holds, instead of
     * opening a socket of this screen (plan section 8: one socket per room while joined; a
     * second subscribe is also a second presence). Replaces this screen's own socket and any
     * earlier feed. [stopLive] (also called by [startLive]) detaches it. Frames, the live
     * status and who is in the room follow the feed.
     */
    fun attachFeed(feed: ChatRoomFeed) {
        detachFeed()
        liveJob?.cancel()
        liveJob = null
        presenceJob?.cancel()
        presenceJob = null
        heartbeatJob?.cancel()
        heartbeatJob = null
        liveLines.clear()
        liveChatId = feed.chatId
        stoppedLiveChatId = null
        _liveStatus.value = feed.status.value
        feedJob = scope.launch {
            launch { feed.frames.collect { applyLiveFrame(feed.chatId, it) } }
            launch { feed.status.collect { _liveStatus.value = it } }
            launch { feed.presence.collect { fresh -> if (fresh != null) _presence.value = fresh } }
        }
    }

    private fun detachFeed() {
        val job = feedJob ?: return
        job.cancel()
        feedJob = null
    }

    private suspend fun runLive(chatId: Long, generation: Int, refetchOnOpen: Boolean) {
        var lastEventId = resumeEventId.takeIf { resumeEventRoom == chatId }
        var attempts = 0
        var failures = 0
        // Tries in a row that sent an id and never opened, whatever the cause.
        var idFailures = 0
        val expiryToken = sessionExpirySignal.token()
        while (true) {
            // Every connect after the first one may have missed lines: read the page again.
            val notFirst = refetchOnOpen || attempts > 0
            attempts++
            val reconnect = refetchOnReconnect && notFirst
            // A socket that asks for the gap by id: count what arrives right after it opens, so a
            // debug log shows whether the server replays. Counts only, never text or names.
            val resuming = lastEventId != null
            var opened = false
            // The server answered the handshake with an error (not a network failure).
            var refused = false
            // The request never reached the server: the device has no network.
            var noNetwork = false
            var framesSinceOpen = 0
            var replayWindow: Job? = null
            var heartbeat: Job? = null
            try {
                liveClient.connect(chatId, lastEventId).collect { event ->
                    when (event) {
                        ChatLiveEvent.Open -> {
                            opened = true
                            _liveStatus.value = ChatLiveStatus.Live
                            failures = 0
                            idFailures = 0
                            heartbeat?.cancel()
                            heartbeat = startHeartbeat(chatId, generation, expiryToken)
                            if (resuming) {
                                replayWindow = scope.launch {
                                    delay(REPLAY_WINDOW_MILLIS)
                                    AppLog.d(
                                        "chat socket resumed by id: $framesSinceOpen frame(s) " +
                                            "within $REPLAY_WINDOW_MILLIS ms of open",
                                    )
                                }
                            }
                            AppLog.d("chat live socket open (reconnect=$reconnect)")
                            if (reconnect) refetchHistory(chatId, generation, expiryToken)
                            // Back after a gap, or resumed by id: the list is as old as the gap.
                            if (notFirst || resuming) refreshPresence(chatId, generation, expiryToken, 0L)
                        }
                        is ChatLiveEvent.Line -> {
                            framesSinceOpen++
                            lastEventId = event.frame.eventId
                            resumeEventId = lastEventId
                            resumeEventRoom = chatId
                            applyLiveFrame(chatId, event.frame)
                            if (event.frame.messageType == PRESENCE_MESSAGE_TYPE) {
                                refreshPresence(chatId, generation, expiryToken, PRESENCE_SETTLE_MILLIS)
                            }
                        }
                    }
                }
                AppLog.d("chat live socket closed by the server")
            } catch (e: CancellationException) {
                throw e
            } catch (e: SessionExpiredException) {
                if (generation == sessionGeneration) sessionExpirySignal.signal(expiryToken)
                _liveStatus.value = ChatLiveStatus.Off
                return
            } catch (e: ForbiddenException) {
                // A 403 is a refused permission, not an expired session, and a new try would be
                // refused again.
                AppLog.error("chat live socket forbidden", e)
                _liveStatus.value = ChatLiveStatus.Refused
                return
            } catch (e: Exception) {
                AppLog.error("chat live socket failed", e)
                refused = e is ChatSocketHandshakeException && e.refused
                noNetwork = isNoNetworkFailure(e)
            } finally {
                replayWindow?.cancel()
                heartbeat?.cancel()
            }
            // A failure with no network says nothing about the id: it does not count.
            if (resuming && !opened && !noNetwork) idFailures++
            if (resuming && !opened && (refused || idFailures >= RESUME_ID_MAX_FAILED_TRIES)) {
                // The server refused a handshake that sent an id, or the id failed several tries
                // in a row for a cause not known (a refusal shape not seen yet must not loop for
                // ever). Try again without it, or the room could never resume. A network
                // failure alone keeps the id for the first tries.
                AppLog.d("chat resume id dropped (refused=$refused tries=$idFailures)")
                lastEventId = null
                resumeEventId = null
                resumeEventRoom = null
                idFailures = 0
            }
            _liveStatus.value = ChatLiveStatus.Paused
            failures++
            // A socket that keeps failing may be failing because the session expired. Read the
            // room once: that read runs the expiry detection (a socket never opened gives none).
            if (failures == FAILURES_BEFORE_BACKOFF) refetchHistory(chatId, generation, expiryToken)
            delay(retryDelayMillis(failures))
        }
    }

    /**
     * Reads who is in the room after a join or leave frame, as the site's script does. A newer
     * call replaces one still running. It first waits [settleMillis] with nothing sent, so a run
     * of frames (such as a replay of missed lines) sends one request: each new call cancels the
     * wait of the one before. A failure is not shown: the list stays as it was.
     */
    private fun refreshPresence(
        chatId: Long,
        generation: Int,
        expiryToken: SessionExpirySignal.Token,
        settleMillis: Long,
    ) {
        presenceJob?.cancel()
        presenceJob = scope.launch {
            if (settleMillis > 0) delay(settleMillis)
            readPresence(chatId, generation, expiryToken)
        }
    }

    /**
     * The site's page asks the users call every 60 s while it is open, and that may be what keeps
     * the user in the room. While the socket is live the same is done here, so a send after a
     * quiet stretch does not read as a new arrival. It ends with the socket ([stopLive] or a
     * failure) and posts no line.
     */
    private fun startHeartbeat(chatId: Long, generation: Int, expiryToken: SessionExpirySignal.Token): Job {
        heartbeatJob?.cancel()
        val job = scope.launch {
            while (true) {
                delay(PRESENCE_HEARTBEAT_MILLIS)
                readPresence(chatId, generation, expiryToken)
            }
        }
        heartbeatJob = job
        return job
    }

    private suspend fun readPresence(chatId: Long, generation: Int, expiryToken: SessionExpirySignal.Token) {
        try {
            val fresh = apiClient.getChatUsers(chatId, _presence.value?.userIds.orEmpty())
            // Null: the site says nothing changed, so the list stays as it is.
            if (fresh != null && generation == sessionGeneration && liveChatId == chatId) {
                _presence.value = fresh
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SessionExpiredException) {
            if (generation == sessionGeneration) sessionExpirySignal.signal(expiryToken)
        } catch (e: Exception) {
            AppLog.error("chat users failed", e)
        }
    }

    /** The wait before the next try: the site's delay, growing after [FAILURES_BEFORE_BACKOFF] failures. */
    private fun retryDelayMillis(failures: Int): Long = chatLiveRetryDelayMillis(reconnectDelayMillis(), failures)

    private fun applyLiveFrame(chatId: Long, frame: ChatLiveFrame) {
        val line = ChatPageParser.parseLiveLine(frame)
        if (line == null) {
            AppLog.d("chat live frame had no line (type ${frame.messageType})")
            return
        }
        AppLog.d("chat live line ${line.id} (${line.kind}), already shown=${line.id in liveLines}")
        liveLines[line.id] = line
        val current = _state.value
        if (current is ChatState.Loaded && current.history.chatId == chatId) {
            val history = current.history
            _state.value = current.copy(
                history = history.copy(messages = mergeChatMessages(history.messages, listOf(line))),
            )
        }
    }

    /**
     * Reads the page again after a reconnect and merges it into the lines on screen. Failures are
     * not shown. The lines on screen are kept, so a line the room has since removed stays until
     * the next [load] (intended: the live socket sends no removals either).
     */
    private suspend fun refetchHistory(chatId: Long, generation: Int, expiryToken: SessionExpirySignal.Token) {
        val fresh = try {
            apiClient.getChatHistory(chatId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: SessionExpiredException) {
            if (generation == sessionGeneration) sessionExpirySignal.signal(expiryToken)
            return
        } catch (e: Exception) {
            AppLog.error("chat live refetch failed", e)
            return
        }
        val current = _state.value
        if (generation != sessionGeneration || current !is ChatState.Loaded || current.history.chatId != chatId) return
        val shown = current.history
        _state.value = current.copy(
            history = fresh.copy(
                title = fresh.title ?: shown.title,
                messages = mergeChatMessages(fresh.messages, shown.messages + liveLines.values),
            ),
        )
        _presence.value = presenceOf(fresh)
    }

    private fun withLiveLines(history: ChatHistory): ChatHistory =
        if (history.chatId == liveChatId && liveLines.isNotEmpty()) {
            history.copy(messages = mergeChatMessages(history.messages, liveLines.values))
        } else {
            history
        }

    /**
     * Drops the loaded history, the draft and the send state. A load or send still in flight
     * is not cancelled, but its result is ignored. A [load] started after the reset is not
     * affected.
     */
    override fun resetSession() {
        sessionGeneration++
        sessionExpirySignal.drain()
        stopLive()
        resumeEventId = null
        resumeEventRoom = null
        readStartedAt = null
        readRoom = null
        _presence.value = null
        _state.value = ChatState.Loading
        sendGeneration++
        _sendState.value = ChatSendState.Idle
        _draft.value = ""
    }

    companion object {
        /**
         * A model whose live socket never opens and never fails (it waits until stopped), so a host
         * test that opens the chat screen sees no socket retries and no page read after failures.
         * For tests only: the app uses the public constructor.
         */
        fun withIdleLiveClient(apiClient: RavelryApiClient, scope: CoroutineScope): ChatViewModel =
            ChatViewModel(
                apiClient,
                scope,
                object : ChatLiveClient {
                    override fun connect(chatId: Long, lastEventId: String?): Flow<ChatLiveEvent> =
                        flow { awaitCancellation() }
                },
                { Random.nextLong(RECONNECT_MIN_MILLIS, RECONNECT_MAX_MILLIS) },
            )

        /**
         * A model whose live socket opens at once and then stays open until stopped, so a host
         * test sees the presence heartbeat that an open socket starts. [onConnect] runs each
         * time a socket is opened, so a test can tell that none was. For tests only.
         */
        fun withOpenLiveClient(
            apiClient: RavelryApiClient,
            scope: CoroutineScope,
            onConnect: () -> Unit = {},
        ): ChatViewModel =
            ChatViewModel(
                apiClient,
                scope,
                object : ChatLiveClient {
                    override fun connect(chatId: Long, lastEventId: String?): Flow<ChatLiveEvent> =
                        flow {
                            onConnect()
                            emit(ChatLiveEvent.Open)
                            awaitCancellation()
                        }
                },
                { Random.nextLong(RECONNECT_MIN_MILLIS, RECONNECT_MAX_MILLIS) },
            )

        /** The site's reconnect delay is a random 5000 to 9999 ms. */
        internal const val RECONNECT_MIN_MILLIS = 5_000L
        internal const val RECONNECT_MAX_MILLIS = 10_000L

        /** How long after a resumed socket opens the debug log counts the frames that arrived. */
        private const val REPLAY_WINDOW_MILLIS = 2_000L

        /** The `messageType` of a frame that announces a join or a leave. */
        internal const val PRESENCE_MESSAGE_TYPE = 1

        /** How long after the last join or leave frame the users call is sent (one call per burst). */
        internal const val PRESENCE_SETTLE_MILLIS = 500L

        /** The site's page asks the users call this often while it is open. */
        internal const val PRESENCE_HEARTBEAT_MILLIS = 60_000L

        /** Failures in a row (no socket opened between them) after which the waits grow. */
        internal const val FAILURES_BEFORE_BACKOFF = 5
        internal const val BACKOFF_MAX_SHIFT = 3
        internal const val BACKOFF_MAX_MILLIS = 60_000L

        /** Shown while [ChatLiveStatus.Refused]. */
        const val CHAT_LIVE_REFUSED_MESSAGE = "Live updates aren't available for this chat"

        /** Shown while [ChatLiveStatus.Paused]. */
        const val CHAT_LIVE_PAUSED_MESSAGE = "Live updates paused. Trying again\u2026"

        /** Shown when the chat page cannot be read or has an unexpected format. */
        const val CHAT_UNAVAILABLE_MESSAGE = "Chat isn't available right now"

        /** Shown when Ravelry refuses the user the chat (HTTP 403). */
        const val CHAT_FORBIDDEN_MESSAGE = "You don't have access to this chat"

        /** Shown when Ravelry refuses the user to talk in the chat (HTTP 403). */
        const val CHAT_SEND_FORBIDDEN_MESSAGE = "You can't send messages in this chat"

        /**
         * Shown when a line could not be confirmed as sent, such as after a network error. The
         * line may have been posted, so the text does not say that a retry is safe.
         */
        const val CHAT_SEND_FAILED_MESSAGE =
            "Couldn't confirm your message was sent. Check the chat before you try again; " +
                "your message may have been sent."

        /** Shown for any other failure, such as a network error. */
        const val CHAT_LOAD_FAILED_MESSAGE = "Couldn't load the chat. Check your connection and try again."
    }
}

/**
 * How many seconds before the page read a resume id reaches back. The id comes from the phone's
 * clock, which can run ahead of the site's, and a line tagged with the id's own second would be
 * skipped by `<second>:0`. Replayed lines are de-duplicated by id, so asking for too much is
 * harmless.
 */
internal const val RESUME_CLOCK_MARGIN_SECONDS = 60L

/**
 * The wait before the next socket try after [failures] failures in a row: the site's random
 * [base] delay, growing after [ChatViewModel.FAILURES_BEFORE_BACKOFF] failures up to one minute.
 * The chat screen's own socket and the joined room's socket share this rule.
 */
internal fun chatLiveRetryDelayMillis(base: Long, failures: Int): Long {
    val steps = failures - ChatViewModel.FAILURES_BEFORE_BACKOFF
    if (steps < 0) return base
    return minOf(base shl minOf(steps + 1, ChatViewModel.BACKOFF_MAX_SHIFT), ChatViewModel.BACKOFF_MAX_MILLIS)
}
