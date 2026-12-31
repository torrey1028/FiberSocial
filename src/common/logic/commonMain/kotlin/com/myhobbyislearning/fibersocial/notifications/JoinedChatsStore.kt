package com.myhobbyislearning.fibersocial.notifications

import com.myhobbyislearning.fibersocial.auth.AccountDataStore
import com.myhobbyislearning.fibersocial.debug.AppLog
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
 * @property joinedAtMs When the user joined, in epoch milliseconds (`*Ms` values are epoch
 *   milliseconds).
 * @property lastActivityMs The last activity of the user in the room (see [isJoinExpired]),
 *   in epoch milliseconds.
 * @property lastFrameId The id of the newest live frame seen, or null when none was seen
 *   yet. It is the server's id, `<seconds>:<n>`: seconds since the epoch (not milliseconds),
 *   then a counter within that second. It is for the socket resume only.
 * @property lastLineId The id of the newest chat line seen (`chatMessageId`, a number that
 *   grows), or null when none was seen yet. It is for the never-notify replay rule (a replayed
 *   line is not new; plan section 10), not the frame id.
 * @property lastSeenActivityMs The estimated time of the newest activity the iOS background check
 *   saw in the room, in epoch milliseconds, or null when it saw none yet (chat-7g). It is the
 *   time the group page's "last message" text pointed at, so it is rounded (see
 *   [ChatActivityPlanner]). The check notifies only for activity later than this.
 * @property username The signed-in username as of the join, or null when it was not known. The
 *   service uses it for the never-notify rule of own lines, so it does not need a Ravelry
 *   request of its own to learn who is signed in. A room joined by an older build has none.
 */
@Serializable
data class JoinedChat(
    val chatId: Long,
    val groupId: GroupId,
    val groupName: String = "",
    val joinedAtMs: Long = 0L,
    val lastActivityMs: Long = 0L,
    val lastFrameId: String? = null,
    val lastLineId: Long? = null,
    val lastSeenActivityMs: Long? = null,
    val username: String? = null,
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
     * Joins [chat] and replaces any other joined room. Returns the room that was replaced, or
     * null when none was joined or the same room (same chat id) was joined again. The caller
     * leaves the replaced room (the store only says which one it was).
     *
     * Joining the room that is already joined keeps the stored [JoinedChat.lastFrameId],
     * [JoinedChat.lastLineId] and [JoinedChat.joinedAtMs], so a resume does not forget which
     * lines were seen. It takes the group name and the username of [chat] (the stored username when [chat]
     * has none) and the later of the two [JoinedChat.lastActivityMs] values.
     *
     * The store does not check expiry: a stored room that is [JoinedChat.isExpired] stays
     * stored until the caller leaves it. Checking is the caller's job (the chat screen, the
     * service, the background sync).
     */
    suspend fun join(chat: JoinedChat): JoinedChat?

    /**
     * Records activity of the user (a line sent, or the room opened) at [at] in the room
     * [chatId]. Does nothing when another room, or none, is joined.
     */
    suspend fun recordActivity(chatId: Long, at: Instant)

    /**
     * Records [frameId] as the newest seen live frame of the room [chatId]. Keeps the
     * newest id: an id that is not newer than the stored one (a replay) changes nothing, and
     * an id that is not `<seconds>:<n>` with two numbers is ignored (and logged, without the id).
     * Ids compare as numbers, seconds first, then the counter. Does nothing when another room, or none, is joined.
     */
    suspend fun recordFrameId(chatId: Long, frameId: String)

    /**
     * Records [lineId] as the newest seen chat line of the room [chatId]. Keeps the newest
     * id: an id that is not larger than the stored one (a replay) changes nothing. Does
     * nothing when another room, or none, is joined.
     */
    suspend fun recordLineId(chatId: Long, lineId: Long)

    /**
     * Records [atMs] (epoch milliseconds) as the estimated time of the newest activity the
     * background check saw in the room [chatId] ([JoinedChat.lastSeenActivityMs]). Keeps the
     * larger value: a value that is not larger than the stored one changes nothing. Does
     * nothing when another room, or none, is joined.
     */
    suspend fun recordSeenActivity(chatId: Long, atMs: Long)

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
        if (previous != null && previous.chatId == chat.chatId) {
            entry.save(
                previous.copy(
                    groupName = chat.groupName,
                    username = chat.username ?: previous.username,
                    lastActivityMs = maxOf(previous.lastActivityMs, chat.lastActivityMs),
                ),
            )
            null
        } else {
            entry.save(chat)
            previous
        }
    }

    override suspend fun recordActivity(chatId: Long, at: Instant) =
        update(chatId) { it.copy(lastActivityMs = at.toEpochMilliseconds()) }

    override suspend fun recordFrameId(chatId: Long, frameId: String) =
        update(chatId) { current ->
            if (isNewerFrameId(frameId, current.lastFrameId)) {
                current.copy(lastFrameId = frameId)
            } else {
                current
            }
        }

    override suspend fun recordLineId(chatId: Long, lineId: Long) =
        update(chatId) { current ->
            if (current.lastLineId.let { it == null || lineId > it }) {
                current.copy(lastLineId = lineId)
            } else {
                current
            }
        }

    override suspend fun recordSeenActivity(chatId: Long, atMs: Long) =
        update(chatId) { current ->
            if (current.lastSeenActivityMs.let { it == null || atMs > it }) {
                current.copy(lastSeenActivityMs = atMs)
            } else {
                current
            }
        }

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

/** A frame id `<seconds>:<n>` as two numbers, or null when it has another form. */
private fun parseFrameId(id: String): Pair<Long, Long>? {
    val parts = id.split(':')
    if (parts.size != 2) return null
    val seconds = parts[0].toLongOrNull() ?: return null
    val counter = parts[1].toLongOrNull() ?: return null
    return seconds to counter
}

/**
 * True when [candidate] parses and is newer than [stored]. A [stored] id that is null or does
 * not parse counts as older than any id that parses.
 */
internal fun isNewerFrameId(candidate: String, stored: String?): Boolean {
    val new = parseFrameId(candidate)
    if (new == null) {
        // The id text stays out of the log: AppLog.d prints in debug builds only.
        AppLog.d("joined chat: a frame id that does not parse was ignored")
        return false
    }
    val old = stored?.let(::parseFrameId) ?: return true
    return new.first > old.first || (new.first == old.first && new.second > old.second)
}

/**
 * Clears a joined room left over from an earlier run. The app start calls it once per cold
 * start, on both platforms, before anything reads the joined room.
 *
 * It needs an active account: the store is keyed by account and does nothing while no
 * account is active. Call it after the active account is selected, and again for the new
 * account on an account switch, after the previous account's connection has stopped. Called
 * earlier, it clears nothing.
 *
 * A stored room with no running connection means the process died (a kill, a reboot, the
 * Task Manager's Stop), and the room is not rejoined by itself. Android needs this because
 * its foreground service does not restart (`START_NOT_STICKY`). iOS clears on a cold start
 * too (owner override, 2026-12-28; `docs/planning/group-chat.md`, section 9), so the rule is
 * the same on both platforms. Returns the room that was cleared, or null when none was.
 */
suspend fun clearJoinedChatOnColdStart(store: JoinedChatsStore): JoinedChat? = store.leave()
