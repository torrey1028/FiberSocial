package com.myhobbyislearning.fibersocial.chat

import com.myhobbyislearning.fibersocial.auth.ForbiddenException
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.net.isNoNetworkFailure
import com.myhobbyislearning.fibersocial.notifications.JoinedChat
import kotlin.coroutines.cancellation.CancellationException
import kotlin.random.Random
import kotlin.time.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The one live connection of the joined room, as the chat screen sees it (chat-7e, plan section
 * 8 of `docs/planning/group-chat.md`: one socket per room while joined). The service that owns
 * the socket publishes it in a [ChatRoomHolder]; the screen of that room subscribes here and
 * opens no socket of its own, because a second subscribe is also a second presence.
 */
interface ChatRoomFeed {
    /** The chat id of the room this connection holds. */
    val chatId: Long

    /**
     * Every frame the socket delivers, in order. A new subscriber first gets the most recent
     * frames (up to 64), so a screen that comes back from the background sees the lines that
     * arrived while it was away. A frame can reach a subscriber twice; the screen merges lines by
     * id, and the service's session skips a line it has already seen.
     */
    val frames: SharedFlow<ChatLiveFrame>

    /** Whether lines arrive (the same states as the screen's own socket). */
    val status: StateFlow<ChatLiveStatus>

    /** Who is in the room: read by the 60 s `/users` poll and after a join or leave frame. */
    val presence: StateFlow<ChatPresence?>
}

/**
 * Starts and stops what holds the joined room's connection: on Android the foreground service
 * (chat-7e), on iOS [ForegroundChatRoom] while the app is open (chat-7f).
 */
interface ChatRoomLauncher {
    /** [room] was joined: start holding its connection (or switch to it). */
    fun start(room: JoinedChat)

    /** The room was left: stop holding the connection. */
    fun stop()

    /** A launcher that does nothing. */
    object None : ChatRoomLauncher {
        override fun start(room: JoinedChat) {}
        override fun stop() {}
    }
}

/** A leave of the room [chatId]; [sequence] rises with each leave in the process. */
data class RoomLeft(val chatId: Long, val sequence: Long)

/**
 * What the process shares between the joined room's connection owner (on Android the foreground
 * service) and the screens: the published [active] connection, which room is on screen, and the
 * count of lines missed. One instance per process.
 */
class ChatRoomHolder {
    private val _active = MutableStateFlow<ChatRoomFeed?>(null)

    /** The connection of the joined room, or null while no service holds one. */
    val active: StateFlow<ChatRoomFeed?> = _active.asStateFlow()

    private val _visibleChatId = MutableStateFlow<Long?>(null)

    /** The room whose chat screen is on screen (started and in the foreground), or null. */
    val visibleChatId: StateFlow<Long?> = _visibleChatId.asStateFlow()

    private val _missed = MutableStateFlow(0)

    /**
     * How many lines of the joined room arrived while its screen was not on screen: no join or
     * leave notices, no own lines, no blocked users. The chat button shows it. Cleared when the
     * room is opened ([clearMissed]), and when a connection is published or withdrawn.
     */
    val missed: StateFlow<Int> = _missed.asStateFlow()

    private val _serviceExpected = MutableStateFlow(false)

    /**
     * True from the moment a join asks for the service (on iOS: for the launcher) until it is
     * asked to stop. It tells the cold-start clear that a stored room is held by a live service,
     * and covers the gap before the connection is published: the screen of the joined room waits
     * for it and opens no socket of its own.
     */
    val serviceExpected: StateFlow<Boolean> = _serviceExpected.asStateFlow()

    private val _lastLeft = MutableStateFlow<RoomLeft?>(null)

    /**
     * The last room the user left in this process, or null. Every real leave sets it (the Leave
     * tap, the notification's Leave action, the 8 h expiry, a sign-out), by
     * [ChatMembership.leave], before the service is stopped and the connection is withdrawn. A
     * start that was refused or failed is not a leave: it clears the stored room without one.
     * Each leave has a new [RoomLeft.sequence], so a screen tells a leave made while it was
     * open from an older one.
     */
    val lastLeft: StateFlow<RoomLeft?> = _lastLeft.asStateFlow()

    /** The user left the room [chatId]. */
    fun roomLeft(chatId: Long) {
        _lastLeft.update { RoomLeft(chatId, (it?.sequence ?: 0L) + 1L) }
    }

    /** Records that the service was asked to run ([expected] true) or to stop. */
    fun setServiceExpected(expected: Boolean) {
        _serviceExpected.value = expected
    }

    /** Publishes [feed] as the joined room's connection. */
    fun publish(feed: ChatRoomFeed) {
        _missed.value = 0
        _active.value = feed
    }

    /** Withdraws [feed] when it is still the published one. */
    fun withdraw(feed: ChatRoomFeed) {
        if (_active.compareAndSet(feed, null)) _missed.value = 0
    }

    /** The chat screen of [chatId] started ([chatId] set) or stopped (null). */
    fun setVisible(chatId: Long?) {
        _visibleChatId.value = chatId
    }

    /** One more missed line. */
    fun addMissed() {
        _missed.value += 1
    }

    /** The room was opened: nothing is missed any more. */
    fun clearMissed() {
        _missed.value = 0
    }
}

/**
 * The socket and the `/users` poll of the joined room (chat-7e). It is the same connection the
 * chat screen opens for a room that is not joined (reconnect after 5 to 10 s, growing after five
 * failures, `last_event_id` resume), moved out of the screen so that it lives as long as the
 * service. It does not read the chat page, which can post a join line to the room.
 *
 * Frames go to [frames]. The owner stores the frame ids and decides about notifications
 * ([ChatRoomSession]); this class only holds the connection.
 *
 * @param resumeFrom The id to resume from on the first connect (the stored `lastFrameId`, or the
 *   time-based id a closed connection of this room ended with), or null to start at the present.
 * @param onSessionExpired Called once when the handshake says the session is over (a 401 or a
 *   redirect to login). The connection stops after it.
 */
class JoinedRoomConnection internal constructor(
    override val chatId: Long,
    private val liveClient: ChatLiveClient,
    private val readUsers: suspend (chatId: Long, compare: List<Long>) -> ChatPresence?,
    private val scope: CoroutineScope,
    private val resumeFrom: String?,
    private val reconnectDelayMillis: () -> Long,
    private val onSessionExpired: () -> Unit,
    private val nowSeconds: () -> Long = { Clock.System.now().epochSeconds },
) : ChatRoomFeed {

    /** The connection of [chatId] on [apiClient]'s shared client. */
    constructor(
        chatId: Long,
        apiClient: RavelryApiClient,
        scope: CoroutineScope,
        resumeFrom: String?,
        onSessionExpired: () -> Unit,
    ) : this(
        chatId,
        apiClient.chatLiveClient(),
        apiClient::getChatUsers,
        scope,
        resumeFrom,
        { Random.nextLong(ChatViewModel.RECONNECT_MIN_MILLIS, ChatViewModel.RECONNECT_MAX_MILLIS) },
        onSessionExpired,
    )

    private val _frames = MutableSharedFlow<ChatLiveFrame>(
        replay = FRAME_BUFFER,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    private val _status = MutableStateFlow(ChatLiveStatus.Off)
    private val _presence = MutableStateFlow<ChatPresence?>(null)
    private var job: Job? = null
    private var presenceJob: Job? = null

    // The scope of the running connection job: the poll and the heartbeat are its children, so
    // stop() cancels them with it.
    private var connectionScope: CoroutineScope? = null

    // The id of the newest frame this connection saw, or [resumeFrom].
    private var lastEventId: String? = resumeFrom

    // The time-based id (`<seconds>:0`) for a room that has seen no frame; see [resumeId].
    private var fallbackId: String? = null

    /**
     * The id a new connection of this room asks to resume from: the newest frame id seen, or,
     * when no frame came, the time-based id (`<second>:0`, the site's own form) of the first
     * connect. The id has no clock margin: a line sent before the first connect was already
     * shown (the join screen read the history), so it must not come again as a notification or
     * a missed line. Null until the first connect, if [resumeFrom] is also null. The first
     * connect starts at the present, so a join replays nothing. A quiet room has no frame id,
     * and without this a reconnect would start at the present too: every line sent while the
     * connection was away would be lost. Replayed lines are de-duplicated by id and by the
     * stored newest line id. A phone clock behind the server by N seconds replays N seconds
     * from before the join. A phone clock ahead by N seconds can miss a line sent in the first N
     * seconds after the join, when the first connect fails or drops before any frame arrives.
     * An id that failed [RESUME_ID_MAX_FAILED_TRIES] tries in a row, or that the server refused,
     * is dropped and the connection starts at the present. A try that failed with no network
     * does not count, so an offline spell of any length keeps the id.
     */
    val resumeId: String?
        get() = lastEventId ?: fallbackId

    override val frames: SharedFlow<ChatLiveFrame> = _frames.asSharedFlow()
    override val status: StateFlow<ChatLiveStatus> = _status.asStateFlow()
    override val presence: StateFlow<ChatPresence?> = _presence.asStateFlow()

    /** Opens the socket and keeps it open, with the reconnect rules, until [stop]. */
    fun start() {
        if (job != null) return
        _status.value = ChatLiveStatus.Connecting
        job = scope.launch {
            connectionScope = this
            run()
        }
    }

    /** Closes the socket and ends the poll. */
    fun stop() {
        job?.cancel()
        job = null
        connectionScope = null
        presenceJob?.cancel()
        presenceJob = null
        _status.value = ChatLiveStatus.Off
    }

    private suspend fun run() {
        var failures = 0
        var attempts = 0
        // Set after a failed handshake that sent an id: the next connect sends none.
        var skipId = false
        // Tries in a row that sent an id and never opened, whatever the cause.
        var idFailures = 0
        while (true) {
            val notFirst = attempts > 0
            attempts++
            // No frame yet: ask for the lines since this connection first tried, so a drop of a
            // quiet room loses nothing. The very first connect starts at the present. No clock
            // margin: lines from before the join were shown already.
            if (lastEventId == null && fallbackId == null) {
                fallbackId = "${nowSeconds()}:0"
            }
            val sentId = if (notFirst && !skipId) resumeId else lastEventId
            skipId = false
            val resuming = sentId != null
            var opened = false
            // The server answered the handshake with an error (not a network failure).
            var refused = false
            // The request never reached the server: the device has no network.
            var noNetwork = false
            var heartbeat: Job? = null
            try {
                liveClient.connect(chatId, sentId).collect { event ->
                    when (event) {
                        ChatLiveEvent.Open -> {
                            opened = true
                            _status.value = ChatLiveStatus.Live
                            failures = 0
                            idFailures = 0
                            heartbeat?.cancel()
                            heartbeat = startHeartbeat()
                            AppLog.d("joined room socket open (resume=$resuming)")
                            // Back after a gap, or resumed by id: the list is as old as the gap.
                            if (notFirst || resuming) refreshPresence(0L)
                        }
                        is ChatLiveEvent.Line -> {
                            lastEventId = event.frame.eventId
                            _frames.tryEmit(event.frame)
                            if (event.frame.messageType == ChatViewModel.PRESENCE_MESSAGE_TYPE) {
                                refreshPresence(ChatViewModel.PRESENCE_SETTLE_MILLIS)
                            }
                        }
                    }
                }
                AppLog.d("joined room socket closed by the server")
            } catch (e: CancellationException) {
                throw e
            } catch (e: SessionExpiredException) {
                _status.value = ChatLiveStatus.Off
                onSessionExpired()
                return
            } catch (e: ForbiddenException) {
                AppLog.error("joined room socket forbidden", e)
                _status.value = ChatLiveStatus.Refused
                return
            } catch (e: Exception) {
                AppLog.error("joined room socket failed", e)
                refused = e is ChatSocketHandshakeException && e.refused
                noNetwork = isNoNetworkFailure(e)
            } finally {
                heartbeat?.cancel()
            }
            // A failure with no network says nothing about the id: it does not count.
            if (resuming && !opened && !noNetwork) idFailures++
            if (resuming && !opened && (refused || idFailures >= RESUME_ID_MAX_FAILED_TRIES)) {
                // The server refused a handshake that sent an id (the id may be what it refuses),
                // or the id failed several tries in a row for a cause not known (an engine whose
                // refusal has a shape not seen yet must not loop for ever). Try again without
                // it, or the room could never resume. A network failure alone keeps the id for
                // the first tries, so the gap replays once the phone is back online.
                AppLog.d("joined room resume id dropped (refused=$refused tries=$idFailures)")
                lastEventId = null
                fallbackId = null
                skipId = true
                idFailures = 0
            }
            _status.value = ChatLiveStatus.Paused
            failures++
            delay(chatLiveRetryDelayMillis(reconnectDelayMillis(), failures))
        }
    }

    private fun startHeartbeat(): Job = (connectionScope ?: scope).launch {
        while (true) {
            delay(ChatViewModel.PRESENCE_HEARTBEAT_MILLIS)
            readPresence()
        }
    }

    private fun refreshPresence(settleMillis: Long) {
        presenceJob?.cancel()
        // After stop() there is no connection scope: no poll starts.
        val parent = connectionScope ?: return
        presenceJob = parent.launch {
            if (settleMillis > 0) delay(settleMillis)
            readPresence()
        }
    }

    private suspend fun readPresence() {
        try {
            val fresh = readUsers(chatId, _presence.value?.userIds.orEmpty())
            // Null: the site says nothing changed, so the list stays as it is.
            if (fresh != null) _presence.value = fresh
        } catch (e: CancellationException) {
            throw e
        } catch (e: SessionExpiredException) {
            AppLog.d("joined room users poll: session expired")
        } catch (e: Exception) {
            AppLog.error("joined room users failed", e)
        }
    }

    private companion object {
        /** Frames kept for a subscriber that comes late. The oldest is dropped, never the socket slowed. */
        const val FRAME_BUFFER = 64
    }
}
