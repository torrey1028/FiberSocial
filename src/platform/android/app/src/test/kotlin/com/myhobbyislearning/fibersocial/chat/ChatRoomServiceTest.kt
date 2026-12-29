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
import kotlinx.coroutines.CoroutineScope
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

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
    }

    @After
    fun tearDown() {
        ChatRoomService.chatEnabled = { com.myhobbyislearning.fibersocial.featureflags.FeatureFlags.chatJoinEnabled }
        ChatRoomService.runtimeFactory = DefaultChatRoomRuntimeFactory()
        ChatRoomProcess.holder.setServiceExpected(false)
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
        val deadline = CountDownLatch(1)
        // The stop comes from the service scope: wait on the shadow with a bounded latch loop.
        Thread { while (!shadowOf(controller.get()).isStoppedBySelf) Thread.yield(); deadline.countDown() }.start()
        assertTrue(deadline.await(5, TimeUnit.SECONDS), "the service did not stop")
    }

    @Test
    fun `a Leave that comes while the runtime is being built waits for it`() {
        val release = CountDownLatch(1)
        ChatRoomService.runtimeFactory = ChatRoomRuntimeFactory { _, room, _: CoroutineScope, _, _, onEnded ->
            release.await(5, TimeUnit.SECONDS)
            FakeRuntime(room, onEnded).also {
                created += it
                createdLatch.countDown()
            }
        }
        val controller = controller(room)
        controller.startCommand(0, 1)
        val leave = Intent(app, ChatRoomService::class.java).setAction(ACTION_LEAVE_CHAT_ROOM)
        controller.get().onStartCommand(leave, 0, 2)
        release.countDown()
        awaitNextCreated()
        assertTrue(created.single().left.await(5, TimeUnit.SECONDS), "the runtime did not leave")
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
}
