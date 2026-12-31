package com.myhobbyislearning.fibersocial.notifications

import com.myhobbyislearning.fibersocial.auth.AccountSelection
import com.myhobbyislearning.fibersocial.chat.ChatLineSink
import com.myhobbyislearning.fibersocial.chat.ChatLiveFrame
import com.myhobbyislearning.fibersocial.chat.ChatLiveStatus
import com.myhobbyislearning.fibersocial.chat.ChatMembership
import com.myhobbyislearning.fibersocial.chat.ChatPresence
import com.myhobbyislearning.fibersocial.chat.ChatRoomFeed
import com.myhobbyislearning.fibersocial.chat.ChatRoomHolder
import com.myhobbyislearning.fibersocial.chat.ChatRoomSession
import com.myhobbyislearning.fibersocial.chat.ChatRoomSessionInputs
import com.myhobbyislearning.fibersocial.chat.groupPageChatBox
import com.myhobbyislearning.fibersocial.chat.sessionFrame
import com.myhobbyislearning.fibersocial.feed.FakeFeedTokenStorage
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.storage.FakeKeyValueStore
import com.myhobbyislearning.fibersocial.testing.restoreParseDispatcher
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json

private val NOW = Instant.parse("2026-12-29T12:00:00Z")
private const val GROUP_NAME = "FiberSocial App Test Group"
private const val GROUP_PERMALINK = "fibersocial-app-test-group"

private class ChatLegMemoryState : NotificationStateStore {
    private var state: NotificationState? = null
    override suspend fun load() = state
    override suspend fun save(state: NotificationState) {
        this.state = state
    }
}

private class ChatLegFixedSettings(private val settings: NotificationSettings) : NotificationSettingsStore {
    override suspend fun load() = settings
    override suspend fun save(settings: NotificationSettings) = Unit
}

/** The chat leg of the sync (chat-7g): the group page of the joined room says "New activity". */
class NotificationSyncChatLegTest {
    @BeforeTest
    fun pinParsing() {
        restoreParseDispatcher()
    }

    @AfterTest
    fun restoreParsing() {
        restoreParseDispatcher()
    }


    /** Serves the test group's membership and group page; [chatBox] is read at every request. */
    private class Site(var chatBox: () -> String, var pageStatus: HttpStatusCode = HttpStatusCode.OK) {
        /** Runs while a group page is being served (a sign-out that comes in the middle of a cycle). */
        var onGroupPage: suspend () -> Unit = {}
        val groupPageRequests = mutableListOf<String>()
        val paths = mutableListOf<String>()

        fun client(): RavelryApiClient {
            val engine = MockEngine { request ->
                val path = request.url.encodedPath
                paths += path
                val json = ContentType.Application.Json
                val html = ContentType.Text.Html
                if (path.contains("/groups/") && !path.contains("groups/search") && !path.contains("memberships")) {
                    groupPageRequests += path
                    onGroupPage()
                    if (pageStatus != HttpStatusCode.OK) return@MockEngine respondError(pageStatus)
                }
                val (body, type) = when {
                    path.contains("current_user") -> """{"user":{"username":"yarnie"}}""" to json
                    path.contains("memberships") ->
                        """<a href="https://www.ravelry.com/groups/$GROUP_PERMALINK">K</a>""" to html
                    path.contains("groups/search") ->
                        """{"groups":[{"id":1,"name":"$GROUP_NAME","permalink":"$GROUP_PERMALINK","forum_id":9}]}""" to json
                    path.contains("/groups/") ->
                        """<html><body><div id="upcoming_events"></div>${chatBox()}</body></html>""" to html
                    else -> error("Unexpected path: $path")
                }
                respond(body, HttpStatusCode.OK, headersOf("Content-Type", type.toString()))
            }
            val client = HttpClient(engine) { install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) } }
            return RavelryApiClient(client, FakeFeedTokenStorage())
        }
    }

    private val joinedChats = KeyValueJoinedChatsStore(FakeKeyValueStore())

    private suspend fun joinedAt(joinedMs: Long, groupId: Long = 1L) {
        joinedChats.join(JoinedChat(25058L, GroupId(groupId), GROUP_NAME, joinedMs, joinedMs, username = "yarnie"))
    }

    private fun runner(
        site: Site,
        settings: NotificationSettings = NotificationSettings(),
        chatActivityEnabled: Boolean = true,
        state: NotificationStateStore = ChatLegMemoryState(),
        joinedInProcess: (Long) -> Boolean = { true },
    ) = NotificationSyncRunner(
        site.client(),
        state,
        ChatLegFixedSettings(
            // Only the legs under test: no reminders, replies, messages or group posts.
            settings.copy(
                eventRemindersEnabled = false,
                topicRepliesEnabled = false,
                newMessagesEnabled = false,
                groupPostsEnabled = false,
            ),
        ),
        messagesEnabled = false,
        joinedChatsStore = joinedChats,
        chatActivityEnabled = chatActivityEnabled,
        joinedInProcess = joinedInProcess,
    )

    private suspend fun NotificationSyncRunner.at(now: Instant) = sync(now, TimeZone.UTC)

    private val joinedTwoHoursAgo get() = (NOW - 2.hours).toEpochMilliseconds()

    @Test
    fun `a new line in the box notifies once with the group name and no text`() = runTest {
        joinedAt(joinedTwoHoursAgo)
        val site = Site({ groupPageChatBox("1 person here", "10 minutes") })
        val runner = runner(site)

        val first = runner.at(NOW)
        assertEquals(listOf("New activity in #$GROUP_NAME"), first.newChatActivityNotifications.map { it.title })
        assertEquals("", first.newChatActivityNotifications.single().body)
        assertEquals(DeepLink.Chat(25058L, GroupId(1L)), first.newChatActivityNotifications.single().deepLink)
        // What was seen is saved, so the same event does not notify at the next sync.
        assertEquals((NOW - 10.minutes).toEpochMilliseconds(), joinedChats.load()?.lastSeenActivityMs)

        site.chatBox = { groupPageChatBox("1 person here", "25 minutes") }
        assertTrue(runner.at(NOW + 15.minutes).newChatActivityNotifications.isEmpty())

        // A newer line notifies again.
        site.chatBox = { groupPageChatBox("2 people here", "2 minutes") }
        assertEquals(1, runner.at(NOW + 30.minutes).newChatActivityNotifications.size)
    }

    @Test
    fun `one group page request serves the events and the chat box`() = runTest {
        joinedAt(joinedTwoHoursAgo)
        val site = Site({ groupPageChatBox("1 person here", "10 minutes") })

        val plan = runner(site).at(NOW)

        assertEquals(1, plan.newChatActivityNotifications.size)
        assertEquals(1, site.groupPageRequests.size)
    }

    @Test
    fun `the group page is read for the chat when new events are off`() = runTest {
        joinedAt(joinedTwoHoursAgo)
        val site = Site({ groupPageChatBox("1 person here", "10 minutes") })

        val plan = runner(site, NotificationSettings(newGroupEventsEnabled = false)).at(NOW)

        assertEquals(1, plan.newChatActivityNotifications.size)
        assertEquals(1, site.groupPageRequests.size)
        assertTrue(plan.newEventNotifications.isEmpty())
        assertTrue(plan.failedLegs.isEmpty())
    }

    @Test
    fun `chat messages off reads no page for the chat and notifies nothing`() = runTest {
        joinedAt(joinedTwoHoursAgo)
        val site = Site({ groupPageChatBox("1 person here", "10 minutes") })

        val plan = runner(
            site,
            NotificationSettings(newGroupEventsEnabled = false, chatMessagesEnabled = false),
        ).at(NOW)

        assertTrue(plan.newChatActivityNotifications.isEmpty())
        assertEquals(emptyList(), site.groupPageRequests)
        assertNull(joinedChats.load()?.lastSeenActivityMs)
    }

    @Test
    fun `the chat leg off reads no page for the chat and notifies nothing`() = runTest {
        joinedAt(joinedTwoHoursAgo)
        val site = Site({ groupPageChatBox("1 person here", "10 minutes") })

        val plan = runner(site, NotificationSettings(newGroupEventsEnabled = false), chatActivityEnabled = false).at(NOW)

        assertTrue(plan.newChatActivityNotifications.isEmpty())
        assertEquals(emptyList(), site.groupPageRequests)
    }

    @Test
    fun `no joined room means no chat notification and no page read for it`() = runTest {
        val site = Site({ groupPageChatBox("1 person here", "10 minutes") })

        val plan = runner(site, NotificationSettings(newGroupEventsEnabled = false)).at(NOW)

        assertTrue(plan.newChatActivityNotifications.isEmpty())
        assertEquals(emptyList(), site.groupPageRequests)
    }

    @Test
    fun `an expired room notifies nothing`() = runTest {
        joinedAt((NOW - 9.hours).toEpochMilliseconds())
        val site = Site({ groupPageChatBox("1 person here", "10 minutes") })

        val plan = runner(site, NotificationSettings(newGroupEventsEnabled = false)).at(NOW)

        assertTrue(plan.newChatActivityNotifications.isEmpty())
        assertEquals(emptyList(), site.groupPageRequests)
    }

    @Test
    fun `an empty room and an unknown text notify nothing and record nothing`() = runTest {
        joinedAt(joinedTwoHoursAgo)
        val site = Site({ groupPageChatBox("chat room is empty", null) })
        val runner = runner(site)

        assertTrue(runner.at(NOW).newChatActivityNotifications.isEmpty())
        site.chatBox = { groupPageChatBox("1 person here", "about 1 month") }
        assertTrue(runner.at(NOW).newChatActivityNotifications.isEmpty())
        assertNull(joinedChats.load()?.lastSeenActivityMs)
    }

    @Test
    fun `activity from before the join does not notify`() = runTest {
        joinedAt(joinedTwoHoursAgo)
        val site = Site({ groupPageChatBox("1 person here", "about 5 hours") })

        assertTrue(runner(site).at(NOW).newChatActivityNotifications.isEmpty())
    }

    @Test
    fun `a failed group page fails the chat leg and keeps the baseline`() = runTest {
        joinedAt(joinedTwoHoursAgo)
        val site = Site({ groupPageChatBox("1 person here", "10 minutes") }, pageStatus = HttpStatusCode.InternalServerError)

        val plan = runner(site, NotificationSettings(newGroupEventsEnabled = false)).at(NOW)

        assertTrue(plan.newChatActivityNotifications.isEmpty())
        assertTrue(SyncLeg.CHAT in plan.failedLegs)
        assertNull(joinedChats.load()?.lastSeenActivityMs)
    }

    @Test
    fun `a room whose group is not a membership notifies nothing`() = runTest {
        joinedAt(joinedTwoHoursAgo, groupId = 77L)
        val site = Site({ groupPageChatBox("1 person here", "10 minutes") })

        val plan = runner(site, NotificationSettings(newGroupEventsEnabled = false)).at(NOW)

        assertTrue(plan.newChatActivityNotifications.isEmpty())
        assertEquals(emptyList(), site.groupPageRequests)
        assertTrue(SyncLeg.CHAT !in plan.failedLegs)
    }

    @Test
    fun `a page that shows another chat room notifies nothing`() = runTest {
        joinedAt(joinedTwoHoursAgo)
        val site = Site({ groupPageChatBox("1 person here", "10 minutes").replace("/chats/25058", "/chats/99") })

        assertTrue(runner(site).at(NOW).newChatActivityNotifications.isEmpty())
    }

    @Test
    fun `the room opened after the activity hides it`() = runTest {
        joinedAt(joinedTwoHoursAgo)
        // The user opened the room 5 minutes ago; the box says the last event was 10 minutes ago.
        joinedChats.recordActivity(25058L, NOW - 5.minutes)
        val site = Site({ groupPageChatBox("1 person here", "10 minutes") })

        assertTrue(runner(site).at(NOW).newChatActivityNotifications.isEmpty())
    }

    @Test
    fun `a stored room that was not joined in this process notifies nothing and reads no page`() = runTest {
        // A background launch after a kill: the stored room is left over from the last run.
        joinedAt(joinedTwoHoursAgo)
        val site = Site({ groupPageChatBox("1 person here", "10 minutes") })

        val plan = runner(
            site,
            NotificationSettings(newGroupEventsEnabled = false),
            joinedInProcess = { false },
        ).at(NOW)

        assertTrue(plan.newChatActivityNotifications.isEmpty())
        assertEquals(emptyList(), site.groupPageRequests)
        assertNull(joinedChats.load()?.lastSeenActivityMs)
    }

    @Test
    fun `only the room joined in this process is looked at`() = runTest {
        joinedAt(joinedTwoHoursAgo)
        val site = Site({ groupPageChatBox("1 person here", "10 minutes") })
        val asked = mutableListOf<Long>()

        runner(site, joinedInProcess = { asked += it; true }).at(NOW)

        assertEquals(listOf(25058L), asked)
    }

    @Test
    fun `a sign-out during the chat leg records nothing`() = runTest {
        joinedAt(joinedTwoHoursAgo)
        val site = Site({ groupPageChatBox("1 person here", "10 minutes") })
        // `AccountSelection` is a process-wide counter of sign-outs that only grows. Every test
        // reads `generation` fresh, so this one needs no restore for the tests after it.
        site.onGroupPage = { AccountSelection.endSession { } }

        val plan = runner(site).at(NOW)

        assertTrue(plan.newChatActivityNotifications.isEmpty())
        assertNull(joinedChats.load()?.lastSeenActivityMs)
    }

    /** The joined room's session in the foreground: it handles frames at the clock [now]. */
    private class Foreground(scope: CoroutineScope, store: JoinedChatsStore, var now: Instant) {
        val frames = MutableSharedFlow<ChatLiveFrame>()
        private val feed = object : ChatRoomFeed {
            override val chatId = 25058L
            override val frames: SharedFlow<ChatLiveFrame> = this@Foreground.frames
            override val status: StateFlow<ChatLiveStatus> = MutableStateFlow(ChatLiveStatus.Live)
            override val presence: StateFlow<ChatPresence?> = MutableStateFlow(null)
        }
        private val session = ChatRoomSession(
            room = JoinedChat(25058L, GroupId(1L), GROUP_NAME),
            feed = feed,
            store = store,
            membership = ChatMembership(store, {}),
            holder = ChatRoomHolder(),
            inputs = ChatRoomSessionInputs({ Username("yarnie") }, { emptySet() }, { true }),
            sink = ChatLineSink { },
            scope = scope,
            onEnded = {},
            now = { now },
            workContext = EmptyCoroutineContext,
        )

        suspend fun handle(frame: ChatLiveFrame) = session.handleFrame(frame)
    }

    @Test
    fun `a line handled in the foreground does not notify at the next sync`() = runTest {
        joinedAt(joinedTwoHoursAgo)
        val foreground = Foreground(this, joinedChats, NOW - 9.minutes)
        foreground.handle(sessionFrame(30L, "Ann"))
        // The user left the app; the page says the last event was 9 minutes ago: the one just seen.
        val site = Site({ groupPageChatBox("1 person here", "9 minutes") })

        assertTrue(runner(site).at(NOW).newChatActivityNotifications.isEmpty())

        // A line after the one that was seen still notifies.
        site.chatBox = { groupPageChatBox("2 people here", "1 minute") }
        assertEquals(1, runner(site).at(NOW).newChatActivityNotifications.size)
    }

    @Test
    fun `the join line of the user on a return does not notify at the next sync`() = runTest {
        joinedAt(joinedTwoHoursAgo)
        val foreground = Foreground(this, joinedChats, NOW - 3.minutes)
        // The socket subscribe on a return shows the user's own join notice, 3 minutes ago.
        foreground.handle(sessionFrame(31L, "yarnie", presence = true))
        val site = Site({ groupPageChatBox("1 person here", "3 minutes") })

        assertTrue(runner(site).at(NOW).newChatActivityNotifications.isEmpty())
    }
}
