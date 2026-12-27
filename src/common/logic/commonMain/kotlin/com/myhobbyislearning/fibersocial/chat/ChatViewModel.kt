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

/**
 * Drives the chat screen: reads the history of one group chat room (read-only, no live
 * updates). Chat text is user content, so it is never logged here.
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

    /** Observable chat state. */
    val state: StateFlow<ChatState> = _state.asStateFlow()

    /** @see SessionExpirySignal.flow */
    val sessionExpired: Flow<Unit> = sessionExpirySignal.flow

    /**
     * Reads the history of the room [chatId], replacing any previous state.
     *
     * @param refresh `true` for a pull-to-refresh or a retry after a failed refresh: loaded lines
     *   stay in the state with [ChatState.Loaded.refreshing] set. Otherwise the state is
     *   [ChatState.Loading]. Session expiry leaves the state at [ChatState.Loading] and emits
     *   [sessionExpired]. Cancellation is never shown as an error.
     */
    fun load(chatId: Long, refresh: Boolean = false) {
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
     * Drops the loaded history. A load still in flight is not cancelled, but its result is
     * ignored. A [load] started after the reset is not affected.
     */
    override fun resetSession() {
        sessionGeneration++
        sessionExpirySignal.drain()
        _state.value = ChatState.Loading
    }

    companion object {
        /** Shown when the chat page cannot be read or has an unexpected format. */
        const val CHAT_UNAVAILABLE_MESSAGE = "Chat isn't available right now"

        /** Shown when Ravelry refuses the user the chat (HTTP 403). */
        const val CHAT_FORBIDDEN_MESSAGE = "You don't have access to this chat"

        /** Shown for any other failure, such as a network error. */
        const val CHAT_LOAD_FAILED_MESSAGE = "Couldn't load the chat. Check your connection and try again."
    }
}
