package com.myhobbyislearning.fibersocial.chat

import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.notifications.JoinedChat
import com.myhobbyislearning.fibersocial.notifications.JoinedChatsStore
import kotlin.coroutines.CoroutineContext
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * The joined room's socket while the app is open, on iOS (chat-7f; plan section 9 of
 * `docs/planning/group-chat.md`). It is the iOS counterpart of Android's foreground service:
 * [ChatMembership] tells it about a Join ([start]) and a leave ([stop]) through the
 * [ChatRoomLauncher] hooks, and it owns the room's one connection ([JoinedRoomConnection], the
 * 60 s `/users` poll and the `last_event_id` resume) and the frame logic ([ChatRoomSession]).
 * The connection is published in the process-wide [ChatRoomHolder]: the screen of the joined room
 * shows it (`ChatViewModel.attachFeed`) and opens no socket of its own, because a second
 * subscribe is also a second presence.
 *
 * **When it is open.** While a room is joined in this process, the app is in the foreground
 * ([foreground]) and the feature switch ([enabled]) is on. It closes when the app goes to the
 * background (iOS gives no socket there; chat-7g adds the background read), on a leave ([stop]),
 * on sign-out (the leave), and on the 8 h expiry (the session leaves). It opens again on return
 * and resumes from the stored frame id. The stored room alone opens nothing: after a process
 * death nothing was joined in this process, and the cold-start clear removes the stored room
 * ([ColdStartChatClear]).
 *
 * The session checks the 8 h expiry when the room opens (so on every return) and then on its
 * 5 minute timer. Every call must come from the one thread of [scope] (iOS: the main thread).
 *
 * @param inputs What the frame logic reads about the user at the time of a frame.
 * @param sink Posts a line notification (iOS: a banner through `UNUserNotificationCenter`).
 * @param enabled The feature switch, read each time the room would open.
 * @param foreground Whether the app is in the foreground.
 * @param resumes Counts the returns from the background ([com.myhobbyislearning.fibersocial.app.AppForeground.resumes]).
 *   A rise opens the room's socket again, even when [foreground] never showed "false" to this
 *   class: a socket that lived through a background may be dead and still look open. The new one
 *   resumes from the stored frame id, so the lines of the gap arrive once.
 * @param now The clock of the expiry check.
 * @param workContext Where the session does its disk work ([ChatRoomSession]).
 * @param connect Builds the connection of a room: its chat id, the stored frame id to resume from
 *   and what to do when the session is over.
 */
class ForegroundChatRoom internal constructor(
    private val store: JoinedChatsStore,
    private val leaveRequest: suspend (chatId: Long) -> Unit,
    private val holder: ChatRoomHolder,
    private val inputs: ChatRoomSessionInputs,
    private val sink: ChatLineSink,
    private val scope: CoroutineScope,
    private val enabled: () -> Boolean,
    foreground: StateFlow<Boolean>,
    private val resumes: StateFlow<Int>,
    private val connect: (chatId: Long, resumeFrom: String?, onSessionExpired: () -> Unit) -> JoinedRoomConnection,
    private val now: () -> Instant = { Clock.System.now() },
    private val workContext: CoroutineContext = Dispatchers.Default,
    private val joinedHere: JoinedInProcess = JoinedInProcess.shared,
) : ChatRoomLauncher {

    /** The real connection on [apiClient]'s shared client. */
    constructor(
        store: JoinedChatsStore,
        apiClient: RavelryApiClient,
        holder: ChatRoomHolder,
        inputs: ChatRoomSessionInputs,
        sink: ChatLineSink,
        scope: CoroutineScope,
        enabled: () -> Boolean,
        foreground: StateFlow<Boolean>,
        resumes: StateFlow<Int>,
    ) : this(
        store, apiClient::leaveChat, holder, inputs, sink, scope, enabled, foreground, resumes,
        { chatId, resumeFrom, onSessionExpired ->
            JoinedRoomConnection(chatId, apiClient, scope, resumeFrom, onSessionExpired)
        },
    )

    /** What runs for the open room. */
    private class Live(val chatId: Long, val session: ChatRoomSession, val connection: JoinedRoomConnection)

    private var room: JoinedChat? = null
    private var isForeground = foreground.value
    private var live: Live? = null

    // The chat id of the room that is open or being opened, or null. A call of reconcile that
    // changes it is a new target.
    private var wanted: Long? = null

    // Counts the changes of the target. An open that was started and then overtaken (a
    // background, a leave or another room that came while it read the store) must not publish a
    // connection.
    private var generation = 0

    // The count of returns that the open room was opened under, and the last count handled.
    private var openedUnder = resumes.value

    init {
        scope.launch {
            foreground.collect {
                isForeground = it
                reconcile()
            }
        }
        scope.launch {
            resumes.collect { count ->
                // A socket opened under an older count lived through a background: replace it.
                // One opened since the return (the foreground collector was first) is new enough.
                if (count != openedUnder && wanted != null) {
                    AppLog.d("chat room reopened after a return from the background")
                    close()
                    reconcile()
                }
            }
        }
    }

    /** [room] was joined (or the same room joined again): hold its connection while open. */
    override fun start(room: JoinedChat) {
        this.room = room
        joinedHere.set(room.chatId)
        reconcile()
    }

    /** The room was left (the button, sign-out or the expiry): close the connection. */
    override fun stop() {
        room = null
        joinedHere.clear()
        reconcile()
    }

    private fun reconcile() {
        val target = room?.takeIf { isForeground && enabled() }
        if (target?.chatId == wanted) return
        // Also while an open has no `live` yet: the bump makes that open give up.
        close()
        if (target != null) {
            wanted = target.chatId
            open(target)
        }
    }

    private fun open(target: JoinedChat) {
        val mine = ++generation
        openedUnder = resumes.value
        // Undispatched: it runs up to its first real suspension at once. The collector of the
        // foreground flow runs on Dispatchers.Main, so the open starts a turn of the main loop
        // after the event itself; the screen of the joined room waits for the connection
        // meanwhile (ChatRoute, `serviceExpected`).
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val stored = store.load()?.takeIf { it.chatId == target.chatId }
            if (stored == null) {
                // Left from another place while this was starting: nothing to hold.
                if (mine == generation) ended(mine, target.chatId)
                return@launch
            }
            if (mine != generation) return@launch
            // The username stored at the join is what the own-line rule uses; with none stored the
            // caller's lookup runs (a failed lookup gives null, so nothing notifies).
            var known = stored.username?.let(::Username)
            val roomInputs = ChatRoomSessionInputs(
                // The first good lookup is kept, so the lookup is not repeated for every frame.
                { known ?: inputs.username()?.also { known = it } },
                inputs.blockedUsernames,
                inputs.chatMessagesEnabled,
            )
            lateinit var session: ChatRoomSession
            val connection = connect(target.chatId, stored.lastFrameId) {
                // The session is over: leave (the request fails on its own too) and stop.
                scope.launch { session.leave() }
            }
            session = ChatRoomSession(
                room = stored,
                feed = connection,
                store = store,
                membership = ChatMembership(store, leaveRequest, onRoomLeft = holder::roomLeft),
                holder = holder,
                inputs = roomInputs,
                sink = sink,
                scope = scope,
                onEnded = { ended(mine, target.chatId) },
                now = now,
                workContext = workContext,
            )
            val running = Live(target.chatId, session, connection)
            live = running
            session.start()
            if (stored.isExpired(now())) {
                // An expired room leaves here, with its request, and ends this open. Its
                // connection is never published.
                session.checkExpiry()
                // The check reads the store again. When the room was used in the meantime (a
                // line sent) it is not expired any more and did not end: this open goes on.
                // A session that ended without telling (another room was stored) is over too, but
                // `live` still names it: ask the session.
                if (live !== running || session.isEnded) return@launch
            }
            holder.publish(connection)
            connection.start()
            AppLog.d("chat room opened in the foreground")
        }
    }

    private fun close() {
        generation++
        wanted = null
        val running = live ?: return
        live = null
        running.session.stop()
        running.connection.stop()
        holder.withdraw(running.connection)
        AppLog.d("chat room closed")
    }

    /**
     * The session of open number [mine] for room [chatId] left, or found the room already left.
     * A session that ends after its open was closed (the app went to the background while the
     * leave request was in flight) has left the room all the same: the room and the expected
     * flag are cleared, unless the room was opened again or another room took its place.
     */
    private fun ended(mine: Int, chatId: Long) {
        if (mine != generation) {
            if (room?.chatId == chatId && live == null && wanted == null) {
                room = null
                joinedHere.clear()
                holder.setServiceExpected(false)
            }
            return
        }
        room = null
        joinedHere.clear()
        close()
        holder.setServiceExpected(false)
    }
}
