package com.myhobbyislearning.fibersocial.notifications

import com.myhobbyislearning.fibersocial.auth.AccountDataStore
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.storage.JsonKeyValueEntry
import com.myhobbyislearning.fibersocial.storage.KeyValueStore
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable

/**
 * How long a joined chat room stays joined with no activity of the user: 8 hours (owner
 * decision, 2026-12-28; `docs/planning/group-chat.md`, "Notifications design (chat-7)",
 * section 8, "8 h auto-leave").
 */
val JOINED_CHAT_IDLE_LIMIT: Duration = 8.hours

/**
 * True when [JOINED_CHAT_IDLE_LIMIT] (8 hours) or more passed between [lastActivity] and [now].
 *
 * Activity is a line the user sent or the room being opened (the chat screen shown). Lines
 * from other users are not activity, so a busy room does not keep itself joined. See section 8
 * of "Notifications design (chat-7)" in `docs/planning/group-chat.md`. A [now] before
 * [lastActivity] (the clock moved back) is not expired: the room stays joined rather than
 * leaving by mistake.
 */
fun isJoinExpired(lastActivity: Instant, now: Instant): Boolean =
    now - lastActivity >= JOINED_CHAT_IDLE_LIMIT

/**
 * The one chat room the user joined (section 8, "Rooms at once": one room at a time).
 *
 * @property chatId The chat id of the room.
 * @property groupId The group the room belongs to.
 * @property groupName The group name as the app shows it.
 * @property joinedAtMs When the user joined, in epoch milliseconds.
 * @property lastActivityMs The last activity of the user in the room (see [isJoinExpired]),
 *   in epoch milliseconds.
 * @property lastFrameId The id of the newest live frame seen (`<seconds>:<n>`), or null when
 *   none was seen yet.
 */
@Serializable
data class JoinedChat(
    val chatId: Long,
    val groupId: GroupId,
    val groupName: String = "",
    val joinedAtMs: Long = 0L,
    val lastActivityMs: Long = 0L,
    val lastFrameId: String? = null,
) {
    /** [lastActivityMs] as an [Instant]. */
    val lastActivity: Instant get() = Instant.fromEpochMilliseconds(lastActivityMs)

    /** True when [isJoinExpired] holds for this room at [now]. */
    fun isExpired(now: Instant): Boolean = isJoinExpired(lastActivity, now)
}

/** Persistence for the joined chat room of the signed-in account. */
interface JoinedChatsStore {
    /** The joined room, or null when none is joined (or the stored value is unreadable). */
    suspend fun load(): JoinedChat?

    /**
     * Joins [chat] and replaces any other joined room. Returns the room that was replaced,
     * or null when none was joined or the same room (same chat id) was joined again. The
     * caller leaves the replaced room (the store only says which one it was).
     */
    suspend fun join(chat: JoinedChat): JoinedChat?

    /**
     * Records activity of the user (a line sent, or the room opened) at [at] in the room
     * [chatId]. Does nothing when another room, or none, is joined.
     */
    suspend fun recordActivity(chatId: Long, at: Instant)

    /**
     * Records [frameId] as the newest seen live frame of the room [chatId]. Does nothing
     * when another room, or none, is joined.
     */
    suspend fun recordFrameId(chatId: Long, frameId: String)

    /** Leaves: clears the joined room and returns it, or null when none was joined. */
    suspend fun leave(): JoinedChat?
}

/**
 * [JoinedChatsStore] backed by a [KeyValueStore]. Shares the notification-state store (a
 * distinct [KEY] within it), same as [KeyValueSubscribedGroupsStore]. A stored value that
 * cannot be read reads as "not joined".
 */
class KeyValueJoinedChatsStore(store: KeyValueStore) : JoinedChatsStore, AccountDataStore {
    private val entry = JsonKeyValueEntry(store, KEY, JoinedChat.serializer())

    override suspend fun load(): JoinedChat? = entry.load()

    override suspend fun join(chat: JoinedChat): JoinedChat? = mutex.withLock {
        val previous = entry.load()
        entry.save(chat)
        previous?.takeIf { it.chatId != chat.chatId }
    }

    override suspend fun recordActivity(chatId: Long, at: Instant) =
        update(chatId) { it.copy(lastActivityMs = at.toEpochMilliseconds()) }

    override suspend fun recordFrameId(chatId: Long, frameId: String) =
        update(chatId) { it.copy(lastFrameId = frameId) }

    override suspend fun leave(): JoinedChat? = mutex.withLock {
        val previous = entry.load()
        entry.clear()
        previous
    }

    override suspend fun clearAccountData() = mutex.withLock { entry.clear() }

    private suspend fun update(chatId: Long, transform: (JoinedChat) -> JoinedChat) {
        mutex.withLock {
            val current = entry.load()?.takeIf { it.chatId == chatId } ?: return
            val updated = transform(current)
            if (updated != current) entry.save(updated)
        }
    }

    // Process-wide, like the sibling stores: the UI, the service and the sync each build
    // their own instance, so an instance lock would not serialize them.
    private companion object {
        const val KEY = "joined_chat"
        val mutex = Mutex()
    }
}

/**
 * Clears a joined room left over from an earlier run. The app start calls it once per cold
 * start, on both platforms, before anything reads the joined room.
 *
 * A stored room with no running connection means the process died (a kill, a reboot, the
 * Task Manager's Stop), and the room is not rejoined by itself. Android needs this because
 * its foreground service does not restart (`START_NOT_STICKY`). iOS clears on a cold start
 * too (owner override, 2026-12-28; `docs/planning/group-chat.md`, section 9), so the rule is
 * the same on both platforms. Returns the room that was cleared, or null when none was.
 */
suspend fun clearJoinedChatOnColdStart(store: JoinedChatsStore): JoinedChat? = store.leave()
