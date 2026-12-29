package com.myhobbyislearning.fibersocial.chat

import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.notifications.JoinedChat
import com.myhobbyislearning.fibersocial.notifications.JoinedChatsStore
import kotlinx.coroutines.CoroutineScope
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
    private val connect: (chatId: Long, resumeFrom: String?, onSessionExpired: () -> Unit) -> JoinedRoomConnection,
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
    ) : this(
        store, apiClient::leaveChat, holder, inputs, sink, scope, enabled, foreground,
        { chatId, resumeFrom, onSessionExpired ->
            JoinedRoomConnection(chatId, apiClient, scope, resumeFrom, onSessionExpired)
        },
    )

    /** What runs for the open room. */
    private class Live(val chatId: Long, val session: ChatRoomSession, val connection: JoinedRoomConnection)

    private var room: JoinedChat? = null
    private var isForeground = foreground.value
    private var live: Live? = null

    // Counts the opens and closes. An open that was started and then closed (a background that
    // came while it read the store) must not publish a connection.
    private var generation = 0

    init {
        scope.launch {
            foreground.collect {
                isForeground = it
                reconcile()
            }
        }
    }

    /** [room] was joined (or the same room joined again): hold its connection while open. */
    override fun start(room: JoinedChat) {
        this.room = room
        reconcile()
    }

    /** The room was left (the button, sign-out or the expiry): close the connection. */
    override fun stop() {
        room = null
        reconcile()
    }

    private fun reconcile() {
        val target = room?.takeIf { isForeground && enabled() }
        val current = live
        if (target == null) {
            if (current != null) close()
            return
        }
        if (current?.chatId == target.chatId) return
        if (current != null) close()
        open(target)
    }

    private fun open(target: JoinedChat) {
        val mine = ++generation
        // Undispatched: it runs up to its first real suspension at once, so the connection is
        // published in the same turn as the foreground event, before the screen asks for it.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val stored = store.load()?.takeIf { it.chatId == target.chatId }
            if (stored == null) {
                // Left from another place while this was starting: nothing to hold.
                if (mine == generation) ended(mine)
                return@launch
            }
            if (mine != generation) return@launch
            // The username stored at the join is what the own-line rule uses; with none stored the
            // caller's lookup runs (a failed lookup gives null, so nothing notifies).
            val known = stored.username?.let(::Username)
            val roomInputs = if (known == null) {
                inputs
            } else {
                ChatRoomSessionInputs({ known }, inputs.blockedUsernames, inputs.chatMessagesEnabled)
            }
            lateinit var session: ChatRoomSession
            val connection = connect(target.chatId, stored.lastFrameId) {
                // The session is over: leave (the request fails on its own too) and stop.
                scope.launch { session.leave() }
            }
            session = ChatRoomSession(
                room = stored,
                feed = connection,
                store = store,
                membership = ChatMembership(store, leaveRequest),
                holder = holder,
                inputs = roomInputs,
                sink = sink,
                scope = scope,
                onEnded = { ended(mine) },
            )
            val running = Live(target.chatId, session, connection)
            live = running
            session.start()
            holder.publish(connection)
            // An expired room leaves here, with its request, and ends this open.
            session.checkExpiry()
            if (live === running) {
                connection.start()
                AppLog.d("chat room opened in the foreground")
            }
        }
    }

    private fun close() {
        generation++
        val running = live ?: return
        live = null
        running.session.stop()
        running.connection.stop()
        holder.withdraw(running.connection)
        AppLog.d("chat room closed")
    }

    /** The session of open number [mine] left, or found the room already left. */
    private fun ended(mine: Int) {
        if (mine != generation) return
        room = null
        close()
        holder.setServiceExpected(false)
    }
}
