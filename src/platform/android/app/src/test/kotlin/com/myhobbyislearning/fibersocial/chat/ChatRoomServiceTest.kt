package com.myhobbyislearning.fibersocial.chat

import android.app.Application
import android.content.Intent
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.notifications.JoinedChat
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** A context whose foreground start is refused with [error], as the system does in the background. */
private class RefusingContext(base: android.content.Context, private val error: RuntimeException) :
    android.content.ContextWrapper(base) {
    override fun startForegroundService(service: Intent?): android.content.ComponentName? = throw error
}

/** Start and stop of the foreground service, on a fake runtime (the real one opens a socket). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChatRoomServiceTest {
    private class FakeRuntime(val room: JoinedChat, val onEnded: () -> Unit) : ChatRoomRuntime {
        var leaves = 0
        val left = CountDownLatch(1)
        var closed = false
        override suspend fun leave() {
            leaves++
            left.countDown()
            onEnded()
        }
        override fun close() {
            closed = true
        }
    }

    private lateinit var app: Application
    private val created = CopyOnWriteArrayList<FakeRuntime>()
    private var createdLatch = CountDownLatch(1)
    private var enabled = true
    private val clearedRooms = CopyOnWriteArrayList<JoinedChat>()

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication()
        shadowOf(app).grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS)
        ChatRoomService.chatEnabled = { enabled }
        ChatRoomService.runtimeFactory = ChatRoomRuntimeFactory { _, room, _: CoroutineScope, _, _, onEnded ->
            FakeRuntime(room, onEnded).also {
                created += it
                createdLatch.countDown()
            }
        }
        ChatRoomService.clearStoredRoom = { _, room -> clearedRooms += room }
    }

    @After
    fun tearDown() {
        ChatRoomService.chatEnabled = { com.myhobbyislearning.fibersocial.featureflags.FeatureFlags.chatJoinEnabled }
        ChatRoomService.runtimeFactory = DefaultChatRoomRuntimeFactory()
        ChatRoomService.clearStoredRoom = ChatRoomService.defaultClearStoredRoom
        ChatRoomService.foregroundStarter = { service, notifier, target ->
            service.startForegroundNow(notifier, target)
        }
        ChatRoomProcess.holder.setServiceExpected(false)
        ChatRoomProcess.holder.setVisible(null)
    }

    private val room = JoinedChat(25058L, GroupId(3L), "Knitters")

    private fun startIntent(room: JoinedChat) = Intent(app, ChatRoomService::class.java).apply {
        putExtra("service_chat_id", room.chatId)
        putExtra("service_group_id", room.groupId.value)
        putExtra("service_group_name", room.groupName)
    }

    private fun controller(room: JoinedChat) =
        Robolectric.buildService(ChatRoomService::class.java, startIntent(room)).create()

    /** Waits for the next runtime the service creates on its own scope (a latch, no polling). */
    private fun awaitNextCreated() {
        assertTrue(createdLatch.await(5, TimeUnit.SECONDS), "no runtime was created")
        createdLatch = CountDownLatch(1)
    }

    @Test
    fun `a start shows the persistent notification as a special use foreground service`() {
        val controller = controller(room)
        controller.startCommand(0, 1)
        val service = controller.get()
        val posted = shadowOf(service).lastForegroundNotification
        assertNotNull(posted)
        assertEquals("In #Knitters", shadowOf(posted).contentTitle)
        assertEquals(CHAT_ROOM_NOTIFICATION_ID, shadowOf(service).lastForegroundNotificationId)
        awaitNextCreated()
        assertEquals(room.chatId, created.single().room.chatId)
    }

    @Test
    fun `a second start for the same room keeps the one runtime`() {
        val controller = controller(room)
        controller.startCommand(0, 1)
        awaitNextCreated()
        controller.startCommand(0, 2)
        assertEquals(1, created.size)
    }

    @Test
    fun `a start for another room closes the first runtime and opens the second`() {
        val controller = controller(room)
        controller.startCommand(0, 1)
        awaitNextCreated()
        val other = JoinedChat(99L, GroupId(4L), "Spinners")
        // The same service instance gets the second command.
        controller.get().onStartCommand(startIntent(other), 0, 2)
        awaitNextCreated()
        assertTrue(created[0].closed)
        assertEquals(99L, created[1].room.chatId)
    }

    @Test
    fun `the Leave action leaves through the runtime and the service stops`() {
        val controller = controller(room)
        controller.startCommand(0, 1)
        awaitNextCreated()
        val leave = Intent(app, ChatRoomService::class.java).setAction(ACTION_LEAVE_CHAT_ROOM)
        val runtime = created.single()
        controller.get().onStartCommand(leave, 0, 2)
        assertTrue(runtime.left.await(5, TimeUnit.SECONDS), "the runtime did not leave")
        assertEquals(1, runtime.leaves)
    }

    @Test
    fun `a Leave with no runtime stops the service`() {
        val controller = controller(room)
        val leave = Intent(app, ChatRoomService::class.java).setAction(ACTION_LEAVE_CHAT_ROOM)
        controller.get().onStartCommand(leave, 0, 1)
        // The service scope runs on the main thread, as this test does: the stop is done.
        assertTrue(shadowOf(controller.get()).isStoppedBySelf)
    }

    @Test
    fun `a Leave that comes while the runtime is being built waits for it`() {
        val gate = CompletableDeferred<Unit>()
        ChatRoomService.runtimeFactory = ChatRoomRuntimeFactory { _, room, _: CoroutineScope, _, _, onEnded ->
            gate.await()
            FakeRuntime(room, onEnded).also {
                created += it
                createdLatch.countDown()
            }
        }
        val controller = controller(room)
        controller.startCommand(0, 1)
        val leave = Intent(app, ChatRoomService::class.java).setAction(ACTION_LEAVE_CHAT_ROOM)
        controller.get().onStartCommand(leave, 0, 2)
        assertEquals(0, created.size)
        gate.complete(Unit)
        awaitNextCreated()
        assertTrue(created.single().left.await(5, TimeUnit.SECONDS), "the runtime did not leave")
    }

    @Test
    fun `joining the same room twice while it is being built makes one runtime`() {
        val gate = CompletableDeferred<Unit>()
        var calls = 0
        ChatRoomService.runtimeFactory = ChatRoomRuntimeFactory { _, room, _: CoroutineScope, _, _, onEnded ->
            calls++
            gate.await()
            FakeRuntime(room, onEnded).also {
                created += it
                createdLatch.countDown()
            }
        }
        val controller = controller(room)
        controller.startCommand(0, 1)
        controller.get().onStartCommand(startIntent(room), 0, 2)
        gate.complete(Unit)
        awaitNextCreated()
        assertEquals(1, calls)
        assertEquals(1, created.size)
        assertEquals(false, created.single().closed)
    }

    @Test
    fun `a build that finishes after a switch is closed and the new room keeps its runtime`() {
        val gates = mutableMapOf<Long, CompletableDeferred<Unit>>()
        val other = JoinedChat(99L, GroupId(4L), "Spinners")
        gates[room.chatId] = CompletableDeferred()
        gates[other.chatId] = CompletableDeferred()
        ChatRoomService.runtimeFactory = ChatRoomRuntimeFactory { _, room, _: CoroutineScope, _, _, onEnded ->
            // The real build does its disk work uncancelled, so the cancel of the switch is late.
            kotlinx.coroutines.withContext(kotlinx.coroutines.NonCancellable) {
                gates.getValue(room.chatId).await()
            }
            FakeRuntime(room, onEnded).also { created += it }
        }
        val controller = controller(room)
        controller.startCommand(0, 1)
        controller.get().onStartCommand(startIntent(other), 0, 2)
        // The first build ends after the switch; the second after it.
        gates.getValue(room.chatId).complete(Unit)
        gates.getValue(other.chatId).complete(Unit)
        assertEquals(listOf(room.chatId, other.chatId), created.map { it.room.chatId })
        assertTrue(created[0].closed)
        assertEquals(false, created[1].closed)
    }

    @Test
    fun `the end of the old room after a switch does not stop the new room`() {
        val controller = controller(room)
        controller.startCommand(0, 1)
        awaitNextCreated()
        val other = JoinedChat(99L, GroupId(4L), "Spinners")
        controller.get().onStartCommand(startIntent(other), 0, 2)
        awaitNextCreated()
        // The old session finds the other room stored and reports its end late.
        created[0].onEnded()
        assertEquals(false, shadowOf(controller.get()).isStoppedBySelf)
        assertEquals(false, created[1].closed)
        // The new room's own end still stops the service.
        created[1].onEnded()
        assertTrue(shadowOf(controller.get()).isStoppedBySelf)
    }

    @Test
    fun `the end of the room stops the service up to the latest start id only`() {
        val controller = controller(room)
        controller.startCommand(0, 1)
        awaitNextCreated()
        // A repeated Join of the same room is a new start command with a newer id.
        controller.get().onStartCommand(startIntent(room), 0, 5)
        created.single().onEnded()
        assertTrue(shadowOf(controller.get()).isStoppedBySelf)
        assertEquals(5, shadowOf(controller.get()).stopSelfId)
    }

    @Test
    fun `a refused start clears the stored room before the screen is told and leaves no service`() {
        val seenExpected = mutableListOf<Boolean>()
        ChatRoomService.clearStoredRoom = { _, room ->
            seenExpected += ChatRoomProcess.holder.serviceExpected.value
            clearedRooms += room
        }
        ChatRoomProcess.holder.setServiceExpected(true)
        val launcher = AndroidChatRoomLauncher(RefusingContext(app, IllegalStateException("background")), CoroutineScope(Dispatchers.Unconfined))
        launcher.start(room)
        assertEquals(listOf(room), clearedRooms.toList())
        // The room was cleared while the service was still expected, then the flag dropped.
        assertEquals(listOf(true), seenExpected)
        assertEquals(false, ChatRoomProcess.holder.serviceExpected.value)
    }

    @Test
    fun `a start refused for a missing permission is handled the same way`() {
        ChatRoomProcess.holder.setServiceExpected(true)
        val launcher = AndroidChatRoomLauncher(RefusingContext(app, SecurityException("no permission")), CoroutineScope(Dispatchers.Unconfined))
        launcher.start(room)
        assertEquals(listOf(room), clearedRooms.toList())
        assertEquals(false, ChatRoomProcess.holder.serviceExpected.value)
    }

    @Test
    fun `a clear that fails after a refused start still drops the expected flag`() {
        ChatRoomService.clearStoredRoom = { _, _ -> throw IllegalStateException("disk") }
        ChatRoomProcess.holder.setServiceExpected(true)
        val launcher = AndroidChatRoomLauncher(RefusingContext(app, IllegalStateException("background")), CoroutineScope(Dispatchers.Unconfined))
        launcher.start(room)
        assertEquals(false, ChatRoomProcess.holder.serviceExpected.value)
    }

    @Test
    fun `with the switch off the launcher starts nothing`() {
        enabled = false
        ChatRoomProcess.holder.setServiceExpected(true)
        val launcher = AndroidChatRoomLauncher(RefusingContext(app, IllegalStateException("never")), CoroutineScope(Dispatchers.Unconfined))
        launcher.start(room)
        assertEquals(emptyList(), clearedRooms.toList())
        assertEquals(true, ChatRoomProcess.holder.serviceExpected.value)
    }

    @Test
    fun `a runtime that fails to start clears the stored room and stops the service`() {
        ChatRoomService.runtimeFactory = ChatRoomRuntimeFactory { _, _, _: CoroutineScope, _, _, _ ->
            throw IllegalStateException("keystore busy")
        }
        val controller = controller(room)
        controller.startCommand(0, 1)
        assertEquals(listOf(room), clearedRooms.toList())
        assertTrue(shadowOf(controller.get()).isStoppedBySelf)
    }

    @Test
    fun `the runtime ending stops the service`() {
        val controller = controller(room)
        controller.startCommand(0, 1)
        awaitNextCreated()
        created.single().onEnded()
        assertTrue(shadowOf(controller.get()).isStoppedBySelf)
    }

    @Test
    fun `destroying the service closes the runtime and clears the expected flag`() {
        ChatRoomProcess.holder.setServiceExpected(true)
        val controller = controller(room)
        controller.startCommand(0, 1)
        awaitNextCreated()
        controller.destroy()
        assertTrue(created.single().closed)
        assertEquals(false, ChatRoomProcess.holder.serviceExpected.value)
    }

    @Test
    fun `with the switch off the service stops at once and opens no runtime`() {
        enabled = false
        val controller = controller(room)
        controller.startCommand(0, 1)
        assertTrue(shadowOf(controller.get()).isStoppedBySelf)
        assertEquals(0, created.size)
    }

    @Test
    fun `the service is not sticky`() {
        val controller = controller(room)
        val result = controller.get().onStartCommand(startIntent(room), 0, 1)
        assertEquals(android.app.Service.START_NOT_STICKY, result)
        awaitNextCreated()
    }

    @Test
    fun `a refusal of the foreground start clears the stored room and stops the service`() {
        ChatRoomService.foregroundStarter = { _, _, _ -> throw IllegalStateException("not allowed") }
        val controller = controller(room)
        controller.startCommand(0, 1)
        assertEquals(listOf(room), clearedRooms.toList())
        assertTrue(shadowOf(controller.get()).isStoppedBySelf)
        assertEquals(0, created.size)
    }

    @Test
    fun `a missing permission for the foreground start is handled the same way`() {
        ChatRoomService.foregroundStarter = { _, _, _ -> throw SecurityException("no permission") }
        val controller = controller(room)
        controller.startCommand(0, 1)
        assertEquals(listOf(room), clearedRooms.toList())
        assertTrue(shadowOf(controller.get()).isStoppedBySelf)
    }

    @Test
    fun `opening the room makes the next summary count new lines only`() {
        var sink: ChatLineSink? = null
        ChatRoomService.runtimeFactory = ChatRoomRuntimeFactory { _, room, _: CoroutineScope, _, lineSink, onEnded ->
            sink = lineSink
            FakeRuntime(room, onEnded).also { created += it }
        }
        val controller = controller(room)
        controller.startCommand(0, 1)
        val post = { id: Long ->
            sink!!.post(
                com.myhobbyislearning.fibersocial.notifications.ChatLineNotification(
                    title = "Ann in #Knitters",
                    body = "hello",
                    groupKey = com.myhobbyislearning.fibersocial.notifications.chatGroupKey(room.chatId),
                    deepLink = com.myhobbyislearning.fibersocial.notifications.DeepLink.Chat(room.chatId, room.groupId),
                    lineId = id,
                ),
            )
        }
        post(100)
        post(101)
        // The screen of the room comes to the front: its lines are read.
        ChatRoomProcess.holder.setVisible(room.chatId)
        post(102)
        val manager = app.getSystemService(android.content.Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        val summary = shadowOf(manager).allNotifications.single {
            it.flags and android.app.Notification.FLAG_GROUP_SUMMARY != 0
        }
        assertEquals("1 new line", shadowOf(summary).contentText)
    }
}
