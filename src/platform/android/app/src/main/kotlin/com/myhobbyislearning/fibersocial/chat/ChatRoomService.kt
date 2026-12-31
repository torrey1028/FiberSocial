package com.myhobbyislearning.fibersocial.chat

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import com.myhobbyislearning.fibersocial.BuildConfig
import com.myhobbyislearning.fibersocial.app.AppStores
import com.myhobbyislearning.fibersocial.storage.plainKeyValueStore
import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.debug.DebugFlags
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.featureflags.FeatureFlags
import com.myhobbyislearning.fibersocial.notifications.JoinedChat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val EXTRA_SERVICE_CHAT_ID = "service_chat_id"
private const val EXTRA_SERVICE_GROUP_ID = "service_group_id"
private const val EXTRA_SERVICE_GROUP_NAME = "service_group_name"

/**
 * The foreground service of a joined chat room (chat-7e, plan section 8 of
 * `docs/planning/group-chat.md`). It starts on Join and stops on any leave. It owns the room's
 * one socket and the 60 s `/users` poll (through [ChatRoomRuntime]) and shows the persistent
 * "In #<group>" notification with its Leave button.
 *
 * Type `specialUse` (see the manifest). `START_NOT_STICKY`: a kill is not restarted, and the boot
 * receiver does not start it. The whole path sits behind [FeatureFlags.chatJoinEnabled]: with the
 * flag off the service stops itself at once.
 */
class ChatRoomService : Service() {

    // The state below is read and written on the main thread only: the scope runs on it. The
    // socket runs on its engine threads, and the session reads and parses each frame on
    // Dispatchers.Default (ChatRoomSession); only the result comes back here.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var runtime: ChatRoomRuntime? = null
    private var starting: Job? = null
    private var readWatch: Job? = null
    private var room: JoinedChat? = null

    // Counts the rooms this service was started for. A runtime ends the service only while its
    // number is the latest: the end of an older room (a switch) must not stop the new one.
    private var generation = 0
    private var lastStartId = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        DebugFlags.initDebugBuild(BuildConfig.DEBUG)
        lastStartId = startId
        val notifier = ChatNotifier(this)
        val requested = intent?.toRoom()
        if (!chatEnabled() || (intent?.action != ACTION_LEAVE_CHAT_ROOM && requested == null)) {
            // Fail closed. A start call needs a foreground notification before it may end.
            requested?.let { startForegroundSafely(notifier, it) }
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_LEAVE_CHAT_ROOM) {
            // A Leave that comes while the runtime is still being built waits for it.
            scope.launch {
                starting?.join()
                val current = runtime
                if (current == null) stopSelf(lastStartId) else current.leave()
            }
            return START_NOT_STICKY
        }
        val target = requested ?: return START_NOT_STICKY
        if (!startForegroundSafely(notifier, target)) return START_NOT_STICKY
        // The same room again: one runtime, one socket, whether it is built yet or still being.
        if (room?.chatId == target.chatId && (runtime != null || starting?.isActive == true)) {
            return START_NOT_STICKY
        }
        // A different room (or the first one): stop the old connection, open the new one.
        starting?.cancel()
        readWatch?.cancel()
        runtime?.close()
        runtime = null
        room = target
        val mine = ++generation
        // Opening the room reads its lines: the summary counts new lines from then on.
        readWatch = scope.launch {
            ChatRoomProcess.holder.visibleChatId.collect { if (it == target.chatId) notifier.markRead(it) }
        }
        starting = scope.launch {
            val created = try {
                runtimeFactory.create(
                    context = this@ChatRoomService,
                    room = target,
                    scope = scope,
                    holder = ChatRoomProcess.holder,
                    sink = ChatLineSink { notifier.postLine(it) },
                    onEnded = { endRuntime(mine) },
                )
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.error("chat room service failed to start", e)
                null
            }
            if (created == null) {
                if (mine == generation) failedStart(target)
            } else if (mine != generation || !isActive) {
                // Another start or a stop came while this one was being built.
                created.close()
            } else {
                runtime = created
            }
        }
        return START_NOT_STICKY
    }

    /**
     * The runtime of start number [mine] ended (a leave, or the room was already left). It stops
     * the service only when no later start replaced it, and only up to the latest start id.
     * Callable from any thread.
     */
    private fun endRuntime(mine: Int) {
        scope.launch { if (mine == generation) stopSelf(lastStartId) }
    }

    /**
     * The runtime could not be built: the stored room is cleared (no leave request, because no
     * connection was ever opened, so nothing was joined on the server) and the service stops,
     * so the screen offers "Join room" again.
     */
    private suspend fun failedStart(target: JoinedChat) {
        try {
            clearStoredRoom(this, target)
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.error("chat room service could not clear the room", e)
        }
        stopSelf(lastStartId)
    }

    /**
     * Calls [startForegroundNow]. The system can refuse it (from API 31, a service started while
     * the app went to the background; or a missing permission): the stored room is cleared like
     * a failed build and the service stops, so the screen offers "Join room" again. Returns
     * false then.
     */
    private fun startForegroundSafely(notifier: ChatNotifier, target: JoinedChat): Boolean {
        try {
            foregroundStarter(this, notifier, target)
            return true
        } catch (e: IllegalStateException) {
            AppLog.error("chat room service foreground start refused", e)
        } catch (e: SecurityException) {
            AppLog.error("chat room service foreground start refused", e)
        }
        val mine = ++generation
        scope.launch { if (mine == generation) failedStart(target) }
        return false
    }

    internal fun startForegroundNow(notifier: ChatNotifier, target: JoinedChat) {
        ServiceCompat.startForeground(
            this,
            CHAT_ROOM_NOTIFICATION_ID,
            notifier.roomNotification(target),
            // The type exists from API 34. Below it the manifest type is not enforced, so none
            // is passed.
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0,
        )
    }

    override fun onDestroy() {
        starting?.cancel()
        runtime?.close()
        runtime = null
        room?.let { ChatNotifier(this).cancelLines(it.chatId) }
        ChatRoomProcess.holder.setServiceExpected(false)
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        /**
         * The one switch of the whole service path ([FeatureFlags.chatJoinEnabled]); a test
         * replaces it.
         */
        internal var chatEnabled: () -> Boolean = { FeatureFlags.chatJoinEnabled }

        /** The real clear: the stored room goes only when it is still [JoinedChat] `room`. */
        internal val defaultClearStoredRoom: suspend (Context, JoinedChat) -> Unit = { context, room ->
            withContext(Dispatchers.IO) {
                val store = AppStores { name -> plainKeyValueStore(context.applicationContext, name) }
                    .newJoinedChats()
                // Only this room: another one may have been joined while this start failed.
                if (store.load()?.chatId == room.chatId) store.leave()
            }
        }

        /** Puts the service in the foreground with the room notification. Replaced by a test. */
        internal var foregroundStarter: (ChatRoomService, ChatNotifier, JoinedChat) -> Unit =
            { service, notifier, target -> service.startForegroundNow(notifier, target) }

        /** Clears the stored room after a start that failed. Replaced by a test. */
        internal var clearStoredRoom: suspend (Context, JoinedChat) -> Unit = defaultClearStoredRoom

        /** Replaced by a test. */
        internal var runtimeFactory: ChatRoomRuntimeFactory = DefaultChatRoomRuntimeFactory()

        /** Starts the service for [room] (a join), or switches it to [room]. */
        fun start(context: Context, room: JoinedChat) {
            val intent = Intent(context, ChatRoomService::class.java)
                .putExtra(EXTRA_SERVICE_CHAT_ID, room.chatId)
                .putExtra(EXTRA_SERVICE_GROUP_ID, room.groupId.value)
                .putExtra(EXTRA_SERVICE_GROUP_NAME, room.groupName)
            context.startForegroundService(intent)
        }

        /** Stops the service (a leave). */
        fun stop(context: Context) {
            context.stopService(Intent(context, ChatRoomService::class.java))
        }

        private fun Intent.toRoom(): JoinedChat? {
            val chatId = getLongExtra(EXTRA_SERVICE_CHAT_ID, 0L)
            val groupId = getLongExtra(EXTRA_SERVICE_GROUP_ID, 0L)
            if (chatId == 0L || groupId == 0L) return null
            return JoinedChat(
                chatId = chatId,
                groupId = GroupId(groupId),
                groupName = getStringExtra(EXTRA_SERVICE_GROUP_NAME).orEmpty(),
            )
        }
    }
}

/**
 * Starts and stops [ChatRoomService] for the shared models (the launcher of [ChatMembership]).
 * [scope] runs the clear of a room whose service start was refused.
 */
class AndroidChatRoomLauncher(
    private val context: Context,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) : ChatRoomLauncher {
    override fun start(room: JoinedChat) {
        // The flag is checked again in the service; here it only avoids a start that would stop
        // at once.
        if (!ChatRoomService.chatEnabled()) return
        try {
            ChatRoomService.start(context, room)
        } catch (e: IllegalStateException) {
            refused(room, e)
        } catch (e: SecurityException) {
            refused(room, e)
        }
    }

    /**
     * The system refused the start (the app went to the background first, which is a
     * ForegroundServiceStartNotAllowedException from API 31, or a permission is missing). No
     * service will hold the room, and no socket was opened, so there is nothing to leave on the
     * server: the stored room is cleared (only while it is still [room]) and then the screen is
     * told, so that it reads the store and offers "Join room" again.
     */
    private fun refused(room: JoinedChat, e: RuntimeException) {
        AppLog.error("chat room service start refused", e)
        scope.launch {
            try {
                ChatRoomService.clearStoredRoom(context, room)
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.error("chat room could not be cleared after a refused start", e)
            }
            ChatRoomProcess.holder.setServiceExpected(false)
        }
    }

    override fun stop() = ChatRoomService.stop(context)
}
