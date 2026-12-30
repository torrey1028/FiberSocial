package com.myhobbyislearning.fibersocial.chat

import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.notifications.JoinedChat
import com.myhobbyislearning.fibersocial.notifications.JoinedChatsStore
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** What [ChatMembership.join] did. */
sealed class JoinResult {
    /**
     * The room is joined. [chatMessagesOff] is true when the "Chat messages" switch in Settings
     * is off: the room is joined all the same, and the screen says that chat notifications are off.
     */
    data class Joined(val chatMessagesOff: Boolean) : JoinResult()

    /** The notification permission was refused, so nothing was joined (and nothing stored). */
    data object PermissionRefused : JoinResult()
}

/**
 * Join and leave for the user's one joined chat room (chat-7d; plan section 8 of
 * `docs/planning/group-chat.md`). It joins no socket and posts no line: it keeps the stored
 * [JoinedChat] (through [JoinedChatsStore]) and makes the leave request (through [leaveRequest],
 * `ChatApi.leave`) on an explicit leave only.
 *
 * The leave request is made once on each of: [leave] (the Leave button), [join] of another room
 * (the replaced room), [leaveForSignOut] and [onRoomShown] with an expired room (the 8 h
 * auto-leave). It is never made on a screen close, and never after process death. The stored
 * room is cleared first, whatever the request does: a failed request is logged and ignored, so
 * a leave never fails and never blocks.
 *
 * @param leaveRequest Makes the leave request for a chat id. It may throw; [ChatMembership]
 *   logs and ignores that.
 * @param now The clock.
 * @param onJoined Called after [join] stored a room, every time (also when the same room is joined
 *   again). The platform starts the service that holds the room's socket here (chat-7e).
 * @param onLeft Called after a leave cleared the stored room by [leave], [leaveForSignOut] or the
 *   8 h auto-leave of [onRoomShown]. The platform stops the service here.
 * @param onRoomLeft Called with the chat id of the room that was stored, when a leave cleared a
 *   room (not when none was stored), before [onLeft]. It is the "this room was left" signal
 *   ([ChatRoomHolder.roomLeft]): every leave of this class makes it, whichever instance runs
 *   it (the screen's, the Android service's or the iOS foreground room's).
 */
class ChatMembership(
    private val store: JoinedChatsStore,
    private val leaveRequest: suspend (chatId: Long) -> Unit,
    private val now: () -> Instant = { Clock.System.now() },
    private val onJoined: (JoinedChat) -> Unit = {},
    private val onLeft: () -> Unit = {},
    private val onRoomLeft: (chatId: Long) -> Unit = {},
) {
    private val _joined = MutableStateFlow<JoinedChat?>(null)
    private val _loaded = MutableStateFlow(false)

    /**
     * The joined room as of the last [refresh] or change made here, or null. A screen calls
     * [refresh] when it opens, because the store is per account and the account can change.
     */
    val joined: StateFlow<JoinedChat?> = _joined.asStateFlow()

    /**
     * False until the store was read once (by [refresh] or a change made here). While it is
     * false, [joined] null means "not known yet", not "no room": a screen must not show
     * "not joined" for it.
     */
    val loaded: StateFlow<Boolean> = _loaded.asStateFlow()

    /** Reads the stored room into [joined]. */
    suspend fun refresh() = publish(store.load())

    private fun publish(room: JoinedChat?) {
        _joined.value = room
        _loaded.value = true
    }

    /**
     * Joins the room [chatId] of the group [groupId] ([groupName] as the app shows it).
     *
     * First [askPermission] runs: it asks for the notification permission when it is not granted
     * and returns whether notifications are allowed. When not, nothing is joined and the result is
     * [JoinResult.PermissionRefused]. Otherwise the room is stored with the join time and the
     * activity time both [now]. A different room that was joined is left, with its leave request.
     * [chatMessagesEnabled] only decides [JoinResult.Joined.chatMessagesOff]. [username] is the
     * signed-in username, kept in the stored room for the service's own-line rule.
     */
    suspend fun join(
        chatId: Long,
        groupId: GroupId,
        groupName: String,
        askPermission: suspend () -> Boolean,
        chatMessagesEnabled: suspend () -> Boolean,
        username: String? = null,
    ): JoinResult {
        if (!askPermission()) return JoinResult.PermissionRefused
        val at = now().toEpochMilliseconds()
        val chat = JoinedChat(
            chatId = chatId,
            groupId = groupId,
            groupName = groupName,
            joinedAtMs = at,
            lastActivityMs = at,
            username = username,
        )
        val replaced = store.join(chat)
        publish(store.load())
        onJoined(chat)
        replaced?.let { request(it.chatId) }
        AppLog.d("chat joined room $chatId")
        return JoinResult.Joined(chatMessagesOff = !chatMessagesEnabled())
    }

    /** Leaves the joined room, if any: clears it, then makes the leave request. */
    suspend fun leave() {
        val room = store.leave()
        publish(null)
        room?.let { onRoomLeft(it.chatId) }
        onLeft()
        room?.let { request(it.chatId) }
    }

    /**
     * Leaves for a sign-out: the same as [leave]. The session resetter calls it while the
     * session is still valid, whatever the feature switch says (a stored room must not outlive
     * the sign-out).
     */
    suspend fun leaveForSignOut() {
        leave()
        reset()
    }

    /**
     * Forgets what was read: [joined] is null and [loaded] is false until the next [refresh].
     * Sign-out and an account switch call it, because the stored room belongs to an account and
     * this state must not show the previous account's room (or "no room") to the next one.
     */
    fun reset() {
        _joined.value = null
        _loaded.value = false
    }

    /** Records the user's activity (a line sent, or the room opened) in the room [chatId]. */
    suspend fun recordActivity(chatId: Long) {
        store.recordActivity(chatId, now())
        publish(store.load())
    }

    /**
     * The chat screen of [chatId] opened or came back. When that room is the joined one: if it
     * is expired ([JoinedChat.isExpired], 8 h with no activity) it is left, with the request, and
     * the result is true; otherwise the opening counts as activity. Any other room changes
     * nothing.
     *
     * @return true when the room was left because it expired.
     */
    suspend fun onRoomShown(chatId: Long): Boolean {
        val room = store.load()?.takeIf { it.chatId == chatId }
        if (room == null) {
            publish(store.load())
            return false
        }
        if (room.isExpired(now())) {
            leave()
            return true
        }
        recordActivity(chatId)
        return false
    }

    private suspend fun request(chatId: Long) {
        try {
            leaveRequest(chatId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.error("chat leave request failed", e)
        }
    }
}
