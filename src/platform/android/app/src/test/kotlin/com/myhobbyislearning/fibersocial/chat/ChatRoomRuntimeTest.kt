package com.myhobbyislearning.fibersocial.chat

import android.app.Application
import com.myhobbyislearning.fibersocial.app.AppStores
import com.myhobbyislearning.fibersocial.auth.AuthToken
import com.myhobbyislearning.fibersocial.auth.TokenStorage
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.moderation.KeyValueBlockedUsersStore
import com.myhobbyislearning.fibersocial.notifications.JoinedChat
import com.myhobbyislearning.fibersocial.notifications.KeyValueNotificationSettingsStore
import com.myhobbyislearning.fibersocial.notifications.NotificationSettings
import com.myhobbyislearning.fibersocial.storage.StoreNames
import com.myhobbyislearning.fibersocial.storage.plainKeyValueStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** The runtime of the joined room on a mock engine, and the inputs the session reads. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ChatRoomRuntimeTest {
    private class MemoryTokens : TokenStorage {
        private var token: AuthToken? = AuthToken("t", "r", Long.MAX_VALUE, "sess=test")
        override suspend fun save(token: AuthToken) {
            this.token = token
        }
        override suspend fun load(): AuthToken? = token
        override suspend fun clear() {
            token = null
        }
    }

    private lateinit var app: Application
    private val requests = Collections.synchronizedList(mutableListOf<String>())
    private var currentUserStatus = HttpStatusCode.OK
    private var closed = 0
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val room = JoinedChat(25058L, GroupId(3L), "Knitters", 1L, 1L)

    private fun api() = RavelryApiClient(
        HttpClient(
            MockEngine { request ->
                requests += request.url.encodedPath
                when {
                    request.url.encodedPath.contains("/current_user") ->
                        respond("""{"user":{"id":42,"username":"yarnie"}}""", currentUserStatus, headersOf("Content-Type", "application/json"))
                    else -> respond("", HttpStatusCode.OK)
                }
            },
        ),
        MemoryTokens(),
    )

    @Before
    fun setUp() {
        app = RuntimeEnvironment.getApplication()
        runBlocking {
            val stores = AppStores { name -> plainKeyValueStore(app, name) }
            stores.accountSettings.select("42")
            stores.newJoinedChats().join(room)
        }
    }

    @After
    fun tearDown() {
        scope.cancel()
    }

    private fun factory() = DefaultChatRoomRuntimeFactory { ChatClientGraph(api()) { closed++ } }

    @Test
    fun `the runtime publishes the one connection and leaves with the request`() = runBlocking {
        val holder = ChatRoomHolder()
        val ended = CountDownLatch(1)
        val runtime = assertNotNull(factory().create(app, room, scope, holder, ChatLineSink { }) { ended.countDown() })
        assertEquals(25058L, holder.active.value?.chatId)
        runtime.leave()
        assertTrue(ended.await(5, TimeUnit.SECONDS))
        assertEquals(listOf("/chats/25058/leave_onunload"), requests.filter { it.contains("leave_onunload") })
        val stored = AppStores { name -> plainKeyValueStore(app, name) }.newJoinedChats().load()
        assertNull(stored)
        runtime.close()
        assertNull(holder.active.value)
        assertEquals(1, closed)
    }

    @Test
    fun `a room that is not the stored one gives no runtime`() = runBlocking {
        val holder = ChatRoomHolder()
        val runtime = factory().create(app, room.copy(chatId = 99L), scope, holder, ChatLineSink { }) { }
        assertNull(runtime)
        assertNull(holder.active.value)
        assertEquals(0, closed)
    }

    @Test
    fun `close withdraws the connection and releases the clients without a leave request`() = runBlocking {
        val holder = ChatRoomHolder()
        val runtime = assertNotNull(factory().create(app, room, scope, holder, ChatLineSink { }) { })
        runtime.close()
        assertNull(holder.active.value)
        assertEquals(1, closed)
        assertEquals(emptyList(), requests.filter { it.contains("leave_onunload") })
    }

    @Test
    fun `a start cancelled while the clients are built closes them`() = runBlocking {
        val building = CountDownLatch(1)
        val release = CountDownLatch(1)
        val factory = DefaultChatRoomRuntimeFactory {
            building.countDown()
            release.await(5, TimeUnit.SECONDS)
            ChatClientGraph(api()) { closed++ }
        }
        val holder = ChatRoomHolder()
        val start = launch(Dispatchers.Default) {
            factory.create(app, room, scope, holder, ChatLineSink { }) { }
        }
        assertTrue(building.await(5, TimeUnit.SECONDS), "the build did not start")
        // The service cancels the start (a switch or a stop) while the build runs uncancelled.
        start.cancel()
        release.countDown()
        start.join()
        assertEquals(1, closed)
        assertNull(holder.active.value)
    }

    @Test
    fun `the username is asked once and kept`() = runBlocking {
        val inputs = chatRoomInputs(api(), KeyValueNotificationSettingsStore(plainKeyValueStore(app, "settings")), blocked())
        assertEquals(Username("yarnie"), inputs.username())
        assertEquals(Username("yarnie"), inputs.username())
        assertEquals(1, requests.count { it.contains("/current_user") })
    }

    @Test
    fun `a username stored at the join needs no request`() = runBlocking {
        val inputs = chatRoomInputs(
            api(),
            KeyValueNotificationSettingsStore(plainKeyValueStore(app, "settings")),
            blocked(),
            Username("yarnie"),
        )
        assertEquals(Username("yarnie"), inputs.username())
        assertEquals(0, requests.count { it.contains("/current_user") })
    }

    @Test
    fun `a failed username read gives null and is tried again`() = runBlocking {
        currentUserStatus = HttpStatusCode.InternalServerError
        val inputs = chatRoomInputs(api(), KeyValueNotificationSettingsStore(plainKeyValueStore(app, "settings")), blocked())
        assertNull(inputs.username())
        currentUserStatus = HttpStatusCode.OK
        assertEquals(Username("yarnie"), inputs.username())
    }

    @Test
    fun `the blocked list is read from disk each time`() = runBlocking {
        val store = blocked()
        val inputs = chatRoomInputs(api(), KeyValueNotificationSettingsStore(plainKeyValueStore(app, "settings")), store)
        assertEquals(emptySet(), inputs.blockedUsernames())
        // Another store instance (the screen's) blocks a user after the session started.
        blocked().block(Username("ann"))
        assertEquals(setOf(Username("ann")), inputs.blockedUsernames())
    }

    @Test
    fun `the Chat messages switch is read from the settings`() = runBlocking {
        val settings = KeyValueNotificationSettingsStore(plainKeyValueStore(app, "settings"))
        val inputs = chatRoomInputs(api(), settings, blocked())
        assertTrue(inputs.chatMessagesEnabled())
        settings.save(NotificationSettings(chatMessagesEnabled = false))
        assertEquals(false, inputs.chatMessagesEnabled())
    }

    private fun blocked() = KeyValueBlockedUsersStore(plainKeyValueStore(app, StoreNames.BLOCKED_USERS))
}
