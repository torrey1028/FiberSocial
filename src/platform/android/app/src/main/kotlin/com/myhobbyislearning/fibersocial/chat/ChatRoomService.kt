package com.myhobbyislearning.fibersocial.chat

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import com.myhobbyislearning.fibersocial.BuildConfig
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
import kotlinx.coroutines.launch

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

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var runtime: ChatRoomRuntime? = null
    private var starting: Job? = null
    private var room: JoinedChat? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        DebugFlags.initDebugBuild(BuildConfig.DEBUG)
        val notifier = ChatNotifier(this)
        val requested = intent?.toRoom()
        if (!chatEnabled() || (intent?.action != ACTION_LEAVE_CHAT_ROOM && requested == null)) {
            // Fail closed. A start call needs a foreground notification before it may end.
            requested?.let { startForegroundNow(notifier, it) }
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_LEAVE_CHAT_ROOM) {
            // A Leave that comes while the runtime is still being built waits for it.
            scope.launch {
                starting?.join()
                val current = runtime
                if (current == null) stopSelf() else current.leave()
            }
            return START_NOT_STICKY
        }
        val target = requested ?: return START_NOT_STICKY
        startForegroundNow(notifier, target)
        if (room?.chatId == target.chatId && runtime != null) return START_NOT_STICKY
        // A different room (or the first one): stop the old connection, open the new one.
        starting?.cancel()
        runtime?.close()
        runtime = null
        room = target
        starting = scope.launch {
            val created = try {
                runtimeFactory.create(
                    context = this@ChatRoomService,
                    room = target,
                    scope = scope,
                    holder = ChatRoomProcess.holder,
                    sink = ChatLineSink { notifier.postLine(it) },
                    onEnded = { stopSelf() },
                )
            } catch (e: kotlin.coroutines.cancellation.CancellationException) {
                throw e
            } catch (e: Exception) {
                AppLog.error("chat room service failed to start", e)
                null
            }
            if (created == null) stopSelf() else runtime = created
        }
        return START_NOT_STICKY
    }

    private fun startForegroundNow(notifier: ChatNotifier, target: JoinedChat) {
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

/** Starts and stops [ChatRoomService] for the shared models (the launcher of [ChatMembership]). */
class AndroidChatRoomLauncher(private val context: Context) : ChatRoomLauncher {
    override fun start(room: JoinedChat) {
        // The flag is checked again in the service; here it only avoids a start that would stop
        // at once.
        if (ChatRoomService.chatEnabled()) ChatRoomService.start(context, room)
    }

    override fun stop() = ChatRoomService.stop(context)
}
