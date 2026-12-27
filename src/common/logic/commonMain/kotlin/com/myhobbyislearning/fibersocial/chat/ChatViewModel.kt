package com.myhobbyislearning.fibersocial.chat

import com.myhobbyislearning.fibersocial.auth.ForbiddenException
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.auth.SessionExpirySignal
import com.myhobbyislearning.fibersocial.auth.SessionScoped
import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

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

/**
 * Drives the chat screen: reads the history of one group chat room and sends lines to it (no
 * live updates: after a send the history is read again). Chat text is user content, so it is
 * never logged here.
 *
 * @param apiClient Reads the chat page.
 * @param scope Coroutine scope tied to the host ViewModel's lifecycle.
 */
class ChatViewModel(
    private val apiClient: RavelryApiClient,
    private val scope: CoroutineScope,
) : SessionScoped {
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
     *   sent to another.
     */
    fun load(chatId: Long, refresh: Boolean = false) {
        if (!refresh) {
            sendGeneration++
            _sendState.value = ChatSendState.Idle
            _draft.value = ""
        }
        val generation = sessionGeneration
        val expiryToken = sessionExpirySignal.token()
        val load = ++loadCounter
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
                ChatState.Loaded(apiClient.getChatHistory(chatId))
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
        }
    }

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
                // Keep what the user typed since the tap: only the sent text is cleared.
                if (_draft.value.trim() == text) _draft.value = ""
                load(chatId, refresh = true)
            }
        }
    }

    /**
     * Drops the loaded history, the draft and the send state. A load or send still in flight
     * is not cancelled, but its result is ignored. A [load] started after the reset is not
     * affected.
     */
    override fun resetSession() {
        sessionGeneration++
        sessionExpirySignal.drain()
        _state.value = ChatState.Loading
        sendGeneration++
        _sendState.value = ChatSendState.Idle
        _draft.value = ""
    }

    companion object {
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
