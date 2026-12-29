package com.myhobbyislearning.fibersocial.chat

import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.notifications.ChatLineNotification
import com.myhobbyislearning.fibersocial.notifications.JoinedChat
import com.myhobbyislearning.fibersocial.notifications.JoinedChatsStore
import com.myhobbyislearning.fibersocial.notifications.chatLineNotification
import com.myhobbyislearning.fibersocial.notifications.clearJoinedChatOnColdStart
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where [ChatRoomSession] hands a line notification to. The platform posts it. */
fun interface ChatLineSink {
    fun post(notification: ChatLineNotification)
}

/** What [ChatRoomSession] reads about the user. Each call is read at the time of a frame. */
class ChatRoomSessionInputs(
    /** The signed-in username, or null when unknown (nothing notifies then: an own line must not). */
    val username: suspend () -> Username?,
    /** The blocked usernames as they are now. */
    val blockedUsernames: suspend () -> Set<Username>,
    /** Whether the "Chat messages" switch in Settings is on. */
    val chatMessagesEnabled: suspend () -> Boolean,
)

/**
 * The logic of the joined room while it is joined (chat-7e), without any Android class so that
 * it is a JVM test: what happens to each frame, the 8 h expiry and the leave.
 *
 * For every frame: the frame id and the line id are stored (presence frames included, so a
 * resume and the replay rule see the newest), the room's expiry is checked, and the line
 * becomes a notification by the never-notify rules ([chatLineNotification]). A line that would
 * notify counts as missed ([ChatRoomHolder.missed]); it is posted to [sink] only when the "Chat
 * messages" switch is on, so the switch off still counts the bubble and posts nothing.
 *
 * The room leaves (the stored room cleared, the leave request made, [onEnded] called) when 8 h
 * pass with no activity: checked on every frame and on a timer of [expiryCheckInterval], and
 * when the stored room is gone. When the stored room is another room (a switch, not a leave)
 * the session stops and calls neither [onEnded] nor a leave request.
 *
 * @param room The room as joined; its ids and name are fixed for the session.
 * @param membership Makes the leave (store and request).
 * @param workContext Where the disk reads and writes, the frame parse and the reads of [inputs]
 *   run, so that a burst of frames does not hold the thread of [scope] (on Android the main
 *   thread). The state of the session is changed on the caller only.
 * @param onEnded Called once after the session left, or found the room already left. Not called
 *   when it found another room stored (a switch).
 */
class ChatRoomSession(
    private val room: JoinedChat,
    private val feed: ChatRoomFeed,
    private val store: JoinedChatsStore,
    private val membership: ChatMembership,
    private val holder: ChatRoomHolder,
    private val inputs: ChatRoomSessionInputs,
    private val sink: ChatLineSink,
    private val scope: CoroutineScope,
    private val onEnded: () -> Unit,
    private val now: () -> Instant = { Clock.System.now() },
    private val expiryCheckInterval: Duration = 5.minutes,
    private val workContext: CoroutineContext = Dispatchers.Default,
) {
    private val jobs = mutableListOf<Job>()
    private var ended = false

    /** True once the session ended (left, found its room gone or found another room stored). */
    internal val isEnded: Boolean get() = ended

    /** Starts listening to [feed] and the expiry timer. */
    fun start() {
        jobs += scope.launch { feed.frames.collect { handleFrame(it) } }
        jobs += scope.launch {
            while (true) {
                delay(expiryCheckInterval)
                checkExpiry()
            }
        }
    }

    /** Stops listening. It makes no leave request and clears nothing. */
    fun stop() {
        jobs.forEach { it.cancel() }
        jobs.clear()
    }

    /** Leaves the room now (the Leave button): clears it, makes the request, ends. */
    suspend fun leave() {
        end { membership.leave() }
    }

    /** Leaves when 8 h passed with no activity, or ends when the room is gone. */
    suspend fun checkExpiry() {
        val stored = withContext(workContext) { store.load() }
        val current = stored?.takeIf { it.chatId == room.chatId }
        if (current == null) {
            endNoLongerStored(stored)
        } else if (current.isExpired(now())) {
            end { membership.leave() }
        }
    }

    internal suspend fun handleFrame(frame: ChatLiveFrame): Unit {
        if (ended) return
        // The store reads and writes, the parse and the reads of the inputs run on [workContext];
        // what changes state here (ended, the missed count, the sink) runs on the caller.
        val outcome = withContext(workContext) { readFrame(frame) }
        if (ended) return
        return when (outcome) {
            is FrameOutcome.NoLongerStored -> endNoLongerStored(outcome.stored)
            FrameOutcome.Expired -> end { membership.leave() }
            FrameOutcome.Quiet -> Unit
            is FrameOutcome.Notify -> {
                holder.addMissed()
                if (outcome.post) sink.post(outcome.notification) else Unit
            }
        }
    }

    private sealed interface FrameOutcome {
        class NoLongerStored(val stored: JoinedChat?) : FrameOutcome
        object Expired : FrameOutcome
        object Quiet : FrameOutcome
        class Notify(val notification: ChatLineNotification, val post: Boolean) : FrameOutcome
    }

    private suspend fun readFrame(frame: ChatLiveFrame): FrameOutcome {
        val stored = store.load()
        val current = stored?.takeIf { it.chatId == room.chatId }
        if (current == null) return FrameOutcome.NoLongerStored(stored)
        if (current.isExpired(now())) return FrameOutcome.Expired
        // Every frame advances both ids, presence frames and frames with no line included.
        store.recordFrameId(room.chatId, frame.eventId)
        store.recordLineId(room.chatId, frame.chatMessageId)
        // Whatever the frame is, the user can see it now (a line, a join or a leave notice of
        // anybody, their own join line on a return). The iOS background check must not notify
        // for it again later (chat-7g), so its time counts as seen.
        store.recordSeenActivity(room.chatId, now().toEpochMilliseconds())
        val line = ChatPageParser.parseLiveLine(frame)
        if (line == null) {
            AppLog.d("joined room frame had no line (type ${frame.messageType})")
            return FrameOutcome.Quiet
        }
        val notification = chatLineNotification(
            line = line,
            chatId = room.chatId,
            groupId = room.groupId,
            groupName = current.groupName.ifEmpty { room.groupName },
            currentUsername = inputs.username(),
            blockedUsernames = inputs.blockedUsernames(),
            visibleChatId = holder.visibleChatId.value,
            newestSeenLineId = current.lastLineId,
        ) ?: return FrameOutcome.Quiet
        return FrameOutcome.Notify(notification, post = inputs.chatMessagesEnabled())
    }

    /**
     * This room is not the stored one. [stored] null: the room was left from the screen or from
     * another place, so the session is over and [onEnded] runs. [stored] another room: the user
     * switched rooms, so this session only stops listening. [onEnded] does not run, because it
     * stops the service that is moving to the other room.
     */
    private suspend fun endNoLongerStored(stored: JoinedChat?) {
        end(notifyEnded = stored == null) { }
    }

    private suspend fun end(notifyEnded: Boolean = true, leave: suspend () -> Unit) {
        if (ended) return
        ended = true
        // Leave first: this may run in one of the jobs that stop() cancels. The request is not
        // cancelled with them (a background that closes the room while the request is in
        // flight must not lose it; it ends by its own timeout).
        // Known limit: when a sign-out comes between the store clear and the request, the
        // request is built after the cookie changed. It goes out with the old cookie or none,
        // never the next account's (that needs a new login, which takes longer than the
        // request timeout), and the server ignores a leave for a room the account is not in.
        withContext(NonCancellable) { leave() }
        stop()
        if (notifyEnded) onEnded()
    }
}

/**
 * Clears a joined room left over from an earlier run, once per account per process (chat-7e,
 * plan section 8 "Reboot and process death"). The app calls [onAccountSelected] right after the
 * active account is selected: that is the first moment the per-account store can be read.
 *
 * It does nothing while a service is expected or publishes a connection (the room is really
 * joined; this is a new screen, not a new process). A skip is not recorded, so a later selection
 * tries again; a clear is, and does nothing twice for the same account.
 * A switch to another account runs it again, after the sign-out of the first account stopped
 * its service.
 */
class ColdStartChatClear(
    private val store: JoinedChatsStore,
    private val holder: ChatRoomHolder,
) {
    private var clearedFor: String? = null

    /** Returns the room that was cleared, or null when nothing was. */
    suspend fun onAccountSelected(accountKey: String): JoinedChat? {
        if (clearedFor == accountKey) return null
        if (holder.serviceExpected.value || holder.active.value != null) return null
        clearedFor = accountKey
        return clearJoinedChatOnColdStart(store)
    }
}
