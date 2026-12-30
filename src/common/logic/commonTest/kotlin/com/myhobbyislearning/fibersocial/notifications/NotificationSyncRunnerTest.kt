package com.myhobbyislearning.fibersocial.notifications

import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.testing.inlineMockEngine
import com.myhobbyislearning.fibersocial.testing.requestRecorder
import com.myhobbyislearning.fibersocial.testing.RequestRecorder
import com.myhobbyislearning.fibersocial.auth.AccountPin
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.auth.TestDevice
import com.myhobbyislearning.fibersocial.feed.FakeFeedTokenStorage
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.feed.topicDetailJson
import com.myhobbyislearning.fibersocial.moderation.BlockedUsersStore
import com.myhobbyislearning.fibersocial.storage.StoreNames
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.runTest
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json

private val NOW = Instant.parse("2026-07-03T12:00:00Z")
private val ZONE = TimeZone.of("America/Los_Angeles")

private class InMemoryStateStore(private var state: NotificationState? = null) : NotificationStateStore {
    var saveCount = 0
    override suspend fun load(): NotificationState? = state
    override suspend fun save(state: NotificationState) {
        this.state = state
        saveCount++
    }
}

private class InMemorySettingsStore(
    private val settings: NotificationSettings = NotificationSettings(),
) : NotificationSettingsStore {
    override suspend fun load(): NotificationSettings = settings
    override suspend fun save(settings: NotificationSettings) = Unit
}

private class InMemoryMutedTopicsStore(initial: Set<TopicId> = emptySet()) : MutedTopicsStore {
    var muted: Set<TopicId> = initial
        private set
    var saveCount = 0
    override suspend fun load(): Set<TopicId> = muted
    override suspend fun save(mutedTopicIds: Set<TopicId>) {
        muted = mutedTopicIds
        saveCount++
    }
    override suspend fun mutate(transform: (Set<TopicId>) -> Set<TopicId>): Set<TopicId> {
        val updated = transform(muted)
        if (updated != muted) save(updated)
        return updated
    }
}

private class InMemoryBlockedUsersStore(
    initial: Set<Username> = emptySet(),
    private val perAccount: Map<String, Set<Username>> = emptyMap(),
) : BlockedUsersStore {
    private val flow = MutableStateFlow(initial)
    override val blockedUsernames: StateFlow<Set<Username>> = flow
    val selected = mutableListOf<String>()
    override suspend fun load() = Unit
    override suspend fun selectAccount(accountKey: String) {
        selected += accountKey
        perAccount[accountKey]?.let { flow.value = it }
    }
    override suspend fun block(username: Username) = Unit
    override suspend fun unblock(username: Username) = Unit
}

private class InMemorySubscribedGroupsStore(initial: Set<GroupId> = emptySet()) : SubscribedGroupsStore {
    private val ids = MutableStateFlow(initial)
    override val subscribedGroupIds: StateFlow<Set<GroupId>> = ids
    override suspend fun load() = Unit
    override suspend fun setSubscribed(groupId: GroupId, subscribed: Boolean) {
        ids.value = if (subscribed) ids.value + groupId else ids.value - groupId
    }
    override suspend fun retainAll(groupIds: Set<GroupId>) {
        ids.value = ids.value.intersect(groupIds)
    }
}

/**
 * Serves every page the sync touches: current user, memberships, group search, group
 * page (one upcoming event), saved events (one RSVP for July 5), and the event page
 * (5:30 PM start).
 */
private fun syncApiClient(
    messagesStatus: HttpStatusCode = HttpStatusCode.OK,
    messagesBody: String = """{"messages":[]}""",
    requestedPaths: RequestRecorder<String>? = null,
    storage: FakeFeedTokenStorage = FakeFeedTokenStorage(),
): RavelryApiClient {
    val engine = inlineMockEngine { request ->
        val path = request.url.encodedPath
        requestedPaths?.add(path)
        if (path.contains("/messages/list")) {
            return@inlineMockEngine respond(
                messagesBody,
                messagesStatus,
                headersOf("Content-Type", ContentType.Application.Json.toString()),
            )
        }
        val (body, type) = when {
            path.contains("filtered_topics") ->
                """{"topics":[]}""" to ContentType.Application.Json
            path.contains("/messages/list") ->
                """{"messages":[]}""" to ContentType.Application.Json
            path.contains("current_user") ->
                """{"user":{"username":"yarnie"}}""" to ContentType.Application.Json
            path.contains("memberships") ->
                """<a href="https://www.ravelry.com/groups/example-fiber-circle-2">K</a>""" to ContentType.Text.Html
            path.contains("groups/search") ->
                """{"groups":[{"id":1,"name":"Example Fiber Circle","permalink":"example-fiber-circle-2","forum_id":9}]}""" to ContentType.Application.Json
            path.endsWith("/events/saved") ->
                """<div class="event_list"><div class="month">July 2026</div>
                   <div class="event"><div class="date"><div class="day">5th</div></div>
                   <div class="details"><a href="https://www.ravelry.com/events/sunday-circle" class="title">Sunday Circle</a></div>
                   </div></div>""" to ContentType.Text.Html
            path.contains("/events/sunday-circle") ->
                """<div class="page_title">Sunday Circle</div>
                   <div class="event__detail"><div class="event__dates">July  5, 2026 @  1:00 PM</div></div>""" to ContentType.Text.Html
            path.contains("/groups/") ->
                """<div id="upcoming_events"><div class="event">
                   <div class="what"><a href="https://www.ravelry.com/events/sunday-circle">Sunday Circle</a></div>
                   <div class="when">July  5, 2026 @  1:00 PM</div>
                   <div class="who"><a href="https://www.ravelry.com/events/sunday-circle/people">1 person</a></div>
                   </div></div>""" to ContentType.Text.Html
            else -> error("Unexpected path: $path")
        }
        respond(body, HttpStatusCode.OK, headersOf("Content-Type", type.toString()))
    }
    val client = HttpClient(engine) {
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
    }
    return RavelryApiClient(client, storage)
}

class NotificationSyncRunnerTest {

    @Test
    fun `first sync seeds known events silently and schedules RSVP reminders`() = runTest {
        val store = InMemoryStateStore()
        val plan = NotificationSyncRunner(syncApiClient(), store, InMemorySettingsStore(), messagesEnabled = true).sync(NOW, ZONE)

        assertTrue(plan.newEventNotifications.isEmpty())
        assertEquals(setOf("sunday-circle"), plan.newState.knownEvents.keys)
        // July 5 1:00 PM PDT is under two days away: both reminders are in the future.
        assertEquals(
            setOf(ReminderKind.DAY_BEFORE, ReminderKind.SOON),
            plan.remindersToSchedule.map { it.kind }.toSet(),
        )
        assertEquals("Sunday Circle", plan.remindersToSchedule.first().eventTitle)
        assertEquals(1, store.saveCount)
    }

    @Test
    fun `groups are scraped concurrently and a shared event is deduplicated`() = runTest {
        val engine = inlineMockEngine { request ->
            val path = request.url.encodedPath
            val (body, type) = when {
                path.contains("filtered_topics") ->
                    """{"topics":[]}""" to ContentType.Application.Json
                path.contains("/messages/list") ->
                    """{"messages":[]}""" to ContentType.Application.Json
                path.contains("current_user") ->
                    """{"user":{"username":"yarnie"}}""" to ContentType.Application.Json
                path.contains("memberships") ->
                    """<a href="https://www.ravelry.com/groups/example-fiber-circle-2">K</a>
                       <a href="https://www.ravelry.com/groups/sock-knitters">S</a>""" to ContentType.Text.Html
                path.contains("groups/search") -> {
                    val query = request.url.parameters["query"].orEmpty()
                    if (query.contains("sock")) {
                        """{"groups":[{"id":2,"name":"Sock Knitters","permalink":"sock-knitters","forum_id":8}]}""" to ContentType.Application.Json
                    } else {
                        """{"groups":[{"id":1,"name":"Example Fiber Circle","permalink":"example-fiber-circle-2","forum_id":9}]}""" to ContentType.Application.Json
                    }
                }
                path.endsWith("/events/saved") ->
                    """<div class="event_list"></div>""" to ContentType.Text.Html
                path.contains("/groups/example") ->
                    // Both groups list the same event — the plan must not double-schedule it.
                    """<div id="upcoming_events"><div class="event">
                       <div class="what"><a href="https://www.ravelry.com/events/shared-event">Shared</a></div>
                       <div class="when">July  5, 2026 @  1:00 PM</div>
                       <div class="who"><a href="https://www.ravelry.com/events/shared-event/people">1 person</a></div>
                       </div></div>""" to ContentType.Text.Html
                path.contains("/groups/sock-knitters") ->
                    """<div id="upcoming_events"><div class="event">
                       <div class="what"><a href="https://www.ravelry.com/events/shared-event">Shared</a></div>
                       <div class="when">July  5, 2026 @  1:00 PM</div>
                       <div class="who"><a href="https://www.ravelry.com/events/shared-event/people">1 person</a></div>
                       </div></div>""" to ContentType.Text.Html
                else -> error("Unexpected path: $path")
            }
            respond(body, HttpStatusCode.OK, headersOf("Content-Type", type.toString()))
        }
        val client = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val runner = NotificationSyncRunner(RavelryApiClient(client, FakeFeedTokenStorage()), InMemoryStateStore(), InMemorySettingsStore(), messagesEnabled = true)

        val plan = runner.sync(NOW, ZONE)

        assertEquals(setOf("shared-event"), plan.newState.knownEvents.keys)
    }

    @Test
    fun `a saved event whose page no longer resolves gets no reminders`() = runTest {
        // Same routing as syncApiClient, but the event page is a 404-style page.
        val engine = inlineMockEngine { request ->
            val path = request.url.encodedPath
            val (body, type) = when {
                path.contains("filtered_topics") ->
                    """{"topics":[]}""" to ContentType.Application.Json
                path.contains("/messages/list") ->
                    """{"messages":[]}""" to ContentType.Application.Json
                path.contains("current_user") ->
                    """{"user":{"username":"yarnie"}}""" to ContentType.Application.Json
                path.contains("memberships") ->
                    """<a href="https://www.ravelry.com/groups/example-fiber-circle-2">K</a>""" to ContentType.Text.Html
                path.contains("groups/search") ->
                    """{"groups":[{"id":1,"name":"Springfield","permalink":"example-fiber-circle-2","forum_id":9}]}""" to ContentType.Application.Json
                path.endsWith("/events/saved") ->
                    """<div class="event_list"><div class="month">July 2026</div>
                       <div class="event"><div class="date"><div class="day">5th</div></div>
                       <div class="details"><a href="https://www.ravelry.com/events/gone" class="title">Gone</a></div>
                       </div></div>""" to ContentType.Text.Html
                path.contains("/events/gone") ->
                    "<html><body>this event was deleted</body></html>" to ContentType.Text.Html
                path.contains("/groups/") ->
                    """<div id="upcoming_events"></div>""" to ContentType.Text.Html
                else -> error("Unexpected path: ${'$'}path")
            }
            respond(body, HttpStatusCode.OK, headersOf("Content-Type", type.toString()))
        }
        val client = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val runner = NotificationSyncRunner(RavelryApiClient(client, FakeFeedTokenStorage()), InMemoryStateStore(), InMemorySettingsStore(), messagesEnabled = true)

        val plan = runner.sync(NOW, ZONE)

        assertTrue(plan.remindersToSchedule.isEmpty())
    }

    @Test
    fun `second sync over unchanged data is a no-op plan`() = runTest {
        val store = InMemoryStateStore()
        val runner = NotificationSyncRunner(syncApiClient(), store, InMemorySettingsStore(), messagesEnabled = true)
        runner.sync(NOW, ZONE)
        val second = runner.sync(NOW, ZONE)

        assertTrue(second.newEventNotifications.isEmpty())
        assertTrue(second.remindersToSchedule.isEmpty())
        assertTrue(second.remindersToCancel.isEmpty())
        assertEquals(2, store.saveCount)
    }

    @Test
    fun `state saved by one runner is visible to the next`() = runTest {
        val store = InMemoryStateStore()
        NotificationSyncRunner(syncApiClient(), store, InMemorySettingsStore(), messagesEnabled = true).sync(NOW, ZONE)
        // A brand-new runner (fresh worker process) sees the seeded state.
        val plan = NotificationSyncRunner(syncApiClient(), store, InMemorySettingsStore(), messagesEnabled = true).sync(NOW, ZONE)
        assertTrue(plan.newEventNotifications.isEmpty())
    }

    /** Like [syncApiClient] but with a My Posts topic whose post count is mutable. */
    private fun syncApiClientWithMyTopic(
        postsCount: () -> Int,
        lastRead: () -> Int = { 0 },
        messagesStatus: HttpStatusCode = HttpStatusCode.OK,
        messagesBody: String = """{"messages":[]}""",
    ): RavelryApiClient {
        val engine = inlineMockEngine { request ->
            val path = request.url.encodedPath
            if (path.contains("/messages/list")) {
                return@inlineMockEngine respond(
                    messagesBody,
                    messagesStatus,
                    headersOf("Content-Type", ContentType.Application.Json.toString()),
                )
            }
            val (body, type) = when {
                path.contains("filtered_topics") ->
                    """{"topics":[{"id":500,"title":"Cast-on question","forum_id":9,
                        "forum_posts_count":${postsCount()},"last_read":${lastRead()}}]}""" to
                        ContentType.Application.Json
                path.contains("current_user") ->
                    """{"user":{"username":"yarnie"}}""" to ContentType.Application.Json
                path.contains("memberships") ->
                    """<a href="https://www.ravelry.com/groups/example-fiber-circle-2">K</a>""" to ContentType.Text.Html
                path.contains("groups/search") ->
                    """{"groups":[{"id":1,"name":"Example Fiber Circle","permalink":"example-fiber-circle-2","forum_id":9}]}""" to ContentType.Application.Json
                path.endsWith("/events/saved") ->
                    """<div class="event_list"></div>""" to ContentType.Text.Html
                path.contains("/groups/") ->
                    """<div id="upcoming_events"></div>""" to ContentType.Text.Html
                else -> error("Unexpected path: $path")
            }
            respond(body, HttpStatusCode.OK, headersOf("Content-Type", type.toString()))
        }
        val client = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        return RavelryApiClient(client, FakeFeedTokenStorage())
    }

    @Test
    fun `a topic that grew unread posts since the last sync yields a reply notification`() = runTest {
        var posts = 3
        val store = InMemoryStateStore()
        val runner = NotificationSyncRunner(syncApiClientWithMyTopic({ posts }), store, InMemorySettingsStore(), messagesEnabled = true)

        val first = runner.sync(NOW, ZONE)
        assertTrue(first.newReplyNotifications.isEmpty()) // first sync seeds silently
        assertEquals(3, first.newState.knownTopics.getValue(TopicId(500L)).postCount)

        posts = 5
        val second = runner.sync(NOW, ZONE)

        val notification = second.newReplyNotifications.single()
        assertEquals(TopicId(500L), notification.topicId)
        assertEquals("Cast-on question", notification.topicTitle)
        // Attributed via the list entry's forum_id 9 -> the user's group.
        assertEquals("Example Fiber Circle", notification.groupName)
        assertEquals(2, notification.newReplyCount)
        assertEquals(5, second.newState.knownTopics.getValue(TopicId(500L)).postCount)
    }

    @Test
    fun `replies the user already read do not notify`() = runTest {
        var posts = 3
        var lastRead = 3
        val store = InMemoryStateStore()
        val runner = NotificationSyncRunner(syncApiClientWithMyTopic({ posts }, { lastRead }), store, InMemorySettingsStore(), messagesEnabled = true)
        runner.sync(NOW, ZONE)

        // Two new posts arrive but the user has read everything (e.g. their own reply
        // plus one they saw in-app before this sync ran).
        posts = 5
        lastRead = 5
        val plan = runner.sync(NOW, ZONE)

        assertTrue(plan.newReplyNotifications.isEmpty())
        // The count still advances so the next growth is measured from here.
        assertEquals(5, plan.newState.knownTopics.getValue(TopicId(500L)).postCount)
    }

    /**
     * My Posts topics from [topicsJson]; `/topics/{id}` details answer with `sticky` per
     * [stickyDetailIds]; [membershipsStatus] lets the memberships lookup fail.
     */
    private fun syncApiClientWithPins(
        topicsJson: () -> String,
        stickyDetailIds: Set<Long> = emptySet(),
        membershipsStatus: HttpStatusCode = HttpStatusCode.OK,
        detailRequests: RequestRecorder<String>? = null,
    ): RavelryApiClient {
        val engine = inlineMockEngine { request ->
            val path = request.url.encodedPath
            if (path.contains("/messages/list")) {
                return@inlineMockEngine respond(
                    """{"messages":[]}""",
                    HttpStatusCode.OK,
                    headersOf("Content-Type", ContentType.Application.Json.toString()),
                )
            }
            if (path.contains("memberships") && membershipsStatus != HttpStatusCode.OK) {
                return@inlineMockEngine respondError(membershipsStatus)
            }
            val (body, type) = when {
                path.contains("filtered_topics") -> topicsJson() to ContentType.Application.Json
                path.contains("/topics/") -> {
                    detailRequests?.add(path)
                    val id = Regex("""/topics/(\d+)""").find(path)!!.groupValues[1].toLong()
                    topicDetailJson(id, sticky = id in stickyDetailIds) to ContentType.Application.Json
                }
                path.contains("current_user") ->
                    """{"user":{"username":"yarnie"}}""" to ContentType.Application.Json
                path.contains("memberships") ->
                    """<a href="https://www.ravelry.com/groups/example-fiber-circle-2">K</a>""" to ContentType.Text.Html
                path.contains("groups/search") ->
                    """{"groups":[{"id":1,"name":"Example Fiber Circle","permalink":"example-fiber-circle-2","forum_id":9}]}""" to ContentType.Application.Json
                path.endsWith("/events/saved") ->
                    """<div class="event_list"></div>""" to ContentType.Text.Html
                path.contains("/groups/") ->
                    """<div id="upcoming_events"></div>""" to ContentType.Text.Html
                else -> error("Unexpected path: $path")
            }
            respond(body, HttpStatusCode.OK, headersOf("Content-Type", type.toString()))
        }
        val client = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        return RavelryApiClient(client, FakeFeedTokenStorage())
    }

    private fun pinTopicsJson(posts: Int, pinSticky: Boolean = false) =
        """{"topics":[{"id":700,"title":"CFOM July 2026","forum_id":999,"sticky":$pinSticky,
            "forum_posts_count":$posts,"last_read":0}]}"""

    @Test
    fun `a pin flagged sticky only on the detail never notifies and is never seeded`() = runTest {
        var posts = 40
        val store = InMemoryStateStore()
        val runner = NotificationSyncRunner(
            syncApiClientWithPins({ pinTopicsJson(posts) }, stickyDetailIds = setOf(700L)),
            store, InMemorySettingsStore(), messagesEnabled = true,
        )
        val first = runner.sync(NOW, ZONE)
        assertTrue(TopicId(700L) !in first.newState.knownTopics)

        posts = 50
        val second = runner.sync(NOW, ZONE)
        assertTrue(second.newReplyNotifications.isEmpty())
        assertTrue(TopicId(700L) !in second.newState.knownTopics)
    }

    @Test
    fun `a pin flagged sticky on the list entry is dropped without a detail request`() = runTest {
        val detailRequests = requestRecorder<String>()
        val runner = NotificationSyncRunner(
            syncApiClientWithPins({ pinTopicsJson(50, pinSticky = true) }, detailRequests = detailRequests),
            InMemoryStateStore(), InMemorySettingsStore(), messagesEnabled = true,
        )
        val plan = runner.sync(NOW, ZONE)
        assertTrue(TopicId(700L) !in plan.newState.knownTopics)
        assertTrue(detailRequests.toList().isEmpty())
    }

    @Test
    fun `a failed memberships lookup skips the pin filter so a sticky own-group topic still notifies`() = runTest {
        var posts = 3
        val topics = { """{"topics":[{"id":500,"title":"Pinned in my group","forum_id":9,"sticky":true,
            "forum_posts_count":$posts,"last_read":0}]}""" }
        val store = InMemoryStateStore()
        val runner = NotificationSyncRunner(
            syncApiClientWithPins(topics, membershipsStatus = HttpStatusCode.InternalServerError),
            store, InMemorySettingsStore(), messagesEnabled = true,
        )
        // First sync under failure still seeds the sticky topic.
        val first = runner.sync(NOW, ZONE)
        assertEquals(3, first.newState.knownTopics.getValue(TopicId(500L)).postCount)

        posts = 5
        val second = runner.sync(NOW, ZONE)
        assertEquals(2, second.newReplyNotifications.single().newReplyCount)
    }

    // --- Per-kind toggles (issue #335) ---

    @Test
    fun `replies disabled skips the reply leg and clears known topics`() = runTest {
        var posts = 3
        val store = InMemoryStateStore()
        // Seed knownTopics with replies enabled.
        NotificationSyncRunner(syncApiClientWithMyTopic({ posts }), store, InMemorySettingsStore(), messagesEnabled = true).sync(NOW, ZONE)

        // With replies off, a grown topic notifies nothing and its state is cleared so a
        // later re-enable seeds silently instead of firing the backlog.
        posts = 9
        val plan = NotificationSyncRunner(
            syncApiClientWithMyTopic({ posts }),
            store,
            InMemorySettingsStore(NotificationSettings(topicRepliesEnabled = false)),
            messagesEnabled = true,
        ).sync(NOW, ZONE)

        assertTrue(plan.newReplyNotifications.isEmpty())
        assertTrue(plan.newState.knownTopics.isEmpty())
    }

    @Test
    fun `re-enabling replies seeds silently rather than firing the backlog`() = runTest {
        var posts = 3
        val store = InMemoryStateStore()
        val enabled = InMemorySettingsStore()
        val disabled = InMemorySettingsStore(NotificationSettings(topicRepliesEnabled = false))

        NotificationSyncRunner(syncApiClientWithMyTopic({ posts }), store, enabled, messagesEnabled = true).sync(NOW, ZONE)
        // A pile of replies arrive while replies are off.
        posts = 30
        NotificationSyncRunner(syncApiClientWithMyTopic({ posts }), store, disabled, messagesEnabled = true).sync(NOW, ZONE)
        // First sync after re-enabling must NOT announce the 27-post backlog.
        val reenabled = NotificationSyncRunner(syncApiClientWithMyTopic({ posts }), store, enabled, messagesEnabled = true).sync(NOW, ZONE)

        assertTrue(reenabled.newReplyNotifications.isEmpty())
        assertEquals(30, reenabled.newState.knownTopics.getValue(TopicId(500L)).postCount)

        // A genuine new reply after re-seeding notifies from the fresh baseline.
        posts = 32
        val next = NotificationSyncRunner(syncApiClientWithMyTopic({ posts }), store, enabled, messagesEnabled = true).sync(NOW, ZONE)
        assertEquals(2, next.newReplyNotifications.single().newReplyCount)
    }

    @Test
    fun `new group events disabled produces no event notifications and clears known events`() = runTest {
        val store = InMemoryStateStore()
        NotificationSyncRunner(syncApiClient(), store, InMemorySettingsStore(), messagesEnabled = true).sync(NOW, ZONE)

        val plan = NotificationSyncRunner(
            syncApiClient(),
            store,
            InMemorySettingsStore(NotificationSettings(newGroupEventsEnabled = false)),
            messagesEnabled = true,
        ).sync(NOW, ZONE)

        assertTrue(plan.newEventNotifications.isEmpty())
        assertTrue(plan.newState.knownEvents.isEmpty())
    }

    // --- Per-topic mute (issue #338) ---

    @Test
    fun `a muted topic yields no reply notification but keeps advancing its count`() = runTest {
        var posts = 3
        val store = InMemoryStateStore()
        val muted = InMemoryMutedTopicsStore(setOf(TopicId(500L)))
        val runner = NotificationSyncRunner(
            syncApiClientWithMyTopic({ posts }),
            store,
            InMemorySettingsStore(),
            muted,
            messagesEnabled = true,
        )
        runner.sync(NOW, ZONE) // seed

        posts = 8
        val plan = runner.sync(NOW, ZONE)

        assertTrue(plan.newReplyNotifications.isEmpty())
        assertEquals(8, plan.newState.knownTopics.getValue(TopicId(500L)).postCount)
    }

    @Test
    fun `a mute for a topic no longer tracked is pruned`() = runTest {
        // 999 isn't among the user's My Posts topics, so it never enters knownTopics;
        // its mute is pruned so the set can't grow forever.
        val store = InMemoryStateStore()
        val muted = InMemoryMutedTopicsStore(setOf(TopicId(999L)))
        NotificationSyncRunner(syncApiClient(), store, InMemorySettingsStore(), muted, messagesEnabled = true).sync(NOW, ZONE)

        assertTrue(muted.muted.isEmpty())
        assertEquals(1, muted.saveCount)
    }

    @Test
    fun `mutes are left untouched when replies are disabled`() = runTest {
        val store = InMemoryStateStore()
        val muted = InMemoryMutedTopicsStore(setOf(TopicId(500L)))
        NotificationSyncRunner(
            syncApiClientWithMyTopic({ 5 }),
            store,
            InMemorySettingsStore(NotificationSettings(topicRepliesEnabled = false)),
            muted,
            messagesEnabled = true,
        ).sync(NOW, ZONE)

        assertEquals(setOf(TopicId(500L)), muted.muted)
        assertEquals(0, muted.saveCount)
    }

    // --- Messages leg (issue #375) ---

    /**
     * Like [syncApiClient] but serving a mutable unread inbox. [unreadIds] are returned as
     * unread inbox messages from "knitter_beta" to the signed-in user.
     */
    private fun syncApiClientWithInbox(unreadIds: () -> List<Long>): RavelryApiClient {
        val engine = inlineMockEngine { request ->
            val path = request.url.encodedPath
            val (body, type) = when {
                path.contains("filtered_topics") ->
                    """{"topics":[]}""" to ContentType.Application.Json
                path.contains("/messages/list") -> {
                    val entries = unreadIds().joinToString(",") { id ->
                        """{"id":$id,"subject":"Yarn swap $id","read_message":false,
                           "sender":{"username":"knitter_beta"},"recipient":{"username":"yarnie"}}"""
                    }
                    """{"messages":[$entries]}""" to ContentType.Application.Json
                }
                path.contains("current_user") ->
                    """{"user":{"username":"yarnie"}}""" to ContentType.Application.Json
                path.contains("memberships") ->
                    """<a href="https://www.ravelry.com/groups/example-fiber-circle-2">K</a>""" to ContentType.Text.Html
                path.contains("groups/search") ->
                    """{"groups":[{"id":1,"name":"Example Fiber Circle","permalink":"example-fiber-circle-2","forum_id":9}]}""" to ContentType.Application.Json
                path.endsWith("/events/saved") ->
                    """<div class="event_list"></div>""" to ContentType.Text.Html
                path.contains("/groups/") ->
                    """<div id="upcoming_events"></div>""" to ContentType.Text.Html
                else -> error("Unexpected path: $path")
            }
            respond(body, HttpStatusCode.OK, headersOf("Content-Type", type.toString()))
        }
        val client = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        return RavelryApiClient(client, FakeFeedTokenStorage())
    }

    @Test
    fun `the first messages sync seeds the mark silently`() = runTest {
        // The highest-risk bug in #375: an inbox full of unread history must produce no
        // notifications at all on the first sync after upgrading.
        val store = InMemoryStateStore()
        val plan = NotificationSyncRunner(
            syncApiClientWithInbox { listOf(101L, 102L, 103L) },
            store,
            InMemorySettingsStore(),
            messagesEnabled = true,
        ).sync(NOW, ZONE)

        assertTrue(plan.newMessageNotifications.isEmpty())
        assertEquals(103L, plan.newState.knownMessages?.newestMessageId)
    }

    @Test
    fun `a message arriving after the first sync notifies`() = runTest {
        var unread = listOf(101L)
        val store = InMemoryStateStore()
        val runner = NotificationSyncRunner(syncApiClientWithInbox { unread }, store, InMemorySettingsStore(), messagesEnabled = true)

        assertTrue(runner.sync(NOW, ZONE).newMessageNotifications.isEmpty()) // seeds

        unread = listOf(101L, 102L)
        val plan = runner.sync(NOW, ZONE)

        val notification = plan.newMessageNotifications.single()
        assertEquals(102L, notification.messageId)
        assertEquals("knitter_beta", notification.senderName)
        assertEquals("Yarn swap 102", notification.subject)
        assertEquals(102L, plan.newState.knownMessages?.newestMessageId)
    }

    @Test
    fun `a message from a blocked sender does not notify but advances the mark`() = runTest {
        var unread = listOf(101L)
        val store = InMemoryStateStore()
        // Blocked in a different case than the sender's username: matching ignores case.
        val blocked = InMemoryBlockedUsersStore(setOf(Username("KNITTER_BETA")))
        val runner = NotificationSyncRunner(
            syncApiClientWithInbox { unread },
            store,
            InMemorySettingsStore(),
            blockedUsersStore = blocked,
            messagesEnabled = true,
        )
        runner.sync(NOW, ZONE) // seeds

        unread = listOf(101L, 102L)
        val plan = runner.sync(NOW, ZONE)

        assertTrue(plan.newMessageNotifications.isEmpty())
        // The mark moves past the blocked message, so unblocking later replays nothing.
        assertEquals(102L, plan.newState.knownMessages?.newestMessageId)
    }

    @Test
    fun `the messages leg selects the signed in account's blocked list`() = runTest {
        var unread = listOf(101L)
        val blocked = InMemoryBlockedUsersStore(
            perAccount = mapOf("yarnie" to setOf(Username("knitter_beta"))),
        )
        val runner = NotificationSyncRunner(
            syncApiClientWithInbox { unread },
            InMemoryStateStore(),
            InMemorySettingsStore(NotificationSettings(groupPostsEnabled = false)),
            blockedUsersStore = blocked,
            messagesEnabled = true,
        )
        runner.sync(NOW, ZONE) // seeds

        unread = listOf(101L, 102L)
        val plan = runner.sync(NOW, ZONE)

        // Only the messages leg runs here (group posts are off), so the selection below
        // can come from nowhere else.
        assertEquals(listOf("yarnie"), blocked.selected.distinct())
        assertTrue(plan.newMessageNotifications.isEmpty())
    }

    @Test
    fun `messages disabled skips the messages leg and clears the mark`() = runTest {
        var unread = listOf(101L)
        val store = InMemoryStateStore()
        NotificationSyncRunner(syncApiClientWithInbox { unread }, store, InMemorySettingsStore(), messagesEnabled = true).sync(NOW, ZONE)

        // With messages off, new arrivals notify nothing and the mark is cleared so a
        // later re-enable seeds silently instead of firing the backlog.
        unread = listOf(101L, 102L, 103L)
        val plan = NotificationSyncRunner(
            syncApiClientWithInbox { unread },
            store,
            InMemorySettingsStore(NotificationSettings(newMessagesEnabled = false)),
            messagesEnabled = true,
        ).sync(NOW, ZONE)

        assertTrue(plan.newMessageNotifications.isEmpty())
        assertNull(plan.newState.knownMessages)
    }

    @Test
    fun `re-enabling messages seeds silently rather than firing the backlog`() = runTest {
        var unread = listOf(101L)
        val store = InMemoryStateStore()
        val enabled = InMemorySettingsStore()
        val disabled = InMemorySettingsStore(NotificationSettings(newMessagesEnabled = false))

        NotificationSyncRunner(syncApiClientWithInbox { unread }, store, enabled, messagesEnabled = true).sync(NOW, ZONE)
        // A pile of messages arrives while the kind is off.
        unread = (101L..130L).toList()
        NotificationSyncRunner(syncApiClientWithInbox { unread }, store, disabled, messagesEnabled = true).sync(NOW, ZONE)
        // First sync after re-enabling must NOT announce the 29-message backlog.
        val reenabled = NotificationSyncRunner(syncApiClientWithInbox { unread }, store, enabled, messagesEnabled = true).sync(NOW, ZONE)

        assertTrue(reenabled.newMessageNotifications.isEmpty())
        assertEquals(130L, reenabled.newState.knownMessages?.newestMessageId)

        // A genuine new message after re-seeding notifies from the fresh baseline.
        unread = unread + 131L
        val next = NotificationSyncRunner(syncApiClientWithInbox { unread }, store, enabled, messagesEnabled = true).sync(NOW, ZONE)
        assertEquals(listOf(131L), next.newMessageNotifications.map { it.messageId })
    }

    @Test
    fun `the messages leg leaves the other legs' state alone`() = runTest {
        // A regression guard for the newState.copy() merge: adding knownMessages must not
        // drop knownEvents or knownTopics on the way through.
        val store = InMemoryStateStore()
        val plan = NotificationSyncRunner(syncApiClient(), store, InMemorySettingsStore(), messagesEnabled = true).sync(NOW, ZONE)

        assertEquals(setOf("sunday-circle"), plan.newState.knownEvents.keys)
        assertTrue(plan.newState.scheduledReminders.isNotEmpty())
    }

    @Test
    fun `a message-read 403 leaves the other legs working`() = runTest {
        val plan = NotificationSyncRunner(
            syncApiClient(
                messagesStatus = HttpStatusCode.Forbidden,
                messagesBody = """{"error":"message-read scope is required for this action"}""",
            ),
            InMemoryStateStore(),
            InMemorySettingsStore(),
            messagesEnabled = true,
        ).sync(NOW, ZONE)

        assertTrue(plan.newMessageNotifications.isEmpty())
        assertEquals(setOf("sunday-circle"), plan.newState.knownEvents.keys)
        assertTrue(plan.newState.scheduledReminders.isNotEmpty())
    }

    @Test
    fun `any other message-list 403 also leaves the other legs working`() = runTest {
        val plan = NotificationSyncRunner(
            syncApiClient(messagesStatus = HttpStatusCode.Forbidden, messagesBody = "{}"),
            InMemoryStateStore(),
            InMemorySettingsStore(),
            messagesEnabled = true,
        ).sync(NOW, ZONE)

        assertEquals(setOf("sunday-circle"), plan.newState.knownEvents.keys)
    }

    @Test
    fun `a message-list 403 does not stop the reply leg in the same cycle`() = runTest {
        val bodies = listOf("""{"error":"message-read scope is required for this action"}""", "{}")
        for (body in bodies) {
            var posts = 3
            val runner = NotificationSyncRunner(
                syncApiClientWithMyTopic(
                    postsCount = { posts },
                    messagesStatus = HttpStatusCode.Forbidden,
                    messagesBody = body,
                ),
                InMemoryStateStore(),
                InMemorySettingsStore(),
                messagesEnabled = true,
            )
            runner.sync(NOW, ZONE) // seeds the topic mark

            posts = 5
            val plan = runner.sync(NOW, ZONE)

            assertTrue(plan.newMessageNotifications.isEmpty(), body)
            assertEquals(2, plan.newReplyNotifications.single().newReplyCount, body)
        }
    }

    @Test
    fun `messages flag off makes no message requests`() = runTest {
        val paths = requestRecorder<String>()
        val plan = NotificationSyncRunner(
            syncApiClient(requestedPaths = paths),
            InMemoryStateStore(),
            InMemorySettingsStore(),
            messagesEnabled = false,
        ).sync(NOW, ZONE)

        assertTrue(paths.none { it.contains("/messages") })
        assertNull(plan.newState.knownMessages)
        assertEquals(setOf("sunday-circle"), plan.newState.knownEvents.keys)
    }

    @Test
    fun `a legacy token with no session cookie ends the sync as session expired`() = runTest {
        // Accepted behaviour: a null cookie only exists for a token saved before cookie
        // capture. The saved-events scrape throws SessionExpiredException, which ends the
        // whole sync, so no partial plan and no notification comes out. A new login fixes it.
        val token = FakeFeedTokenStorage().load()!!.copy(sessionCookie = null)
        val runner = NotificationSyncRunner(
            syncApiClient(storage = FakeFeedTokenStorage(initial = token)),
            InMemoryStateStore(),
            InMemorySettingsStore(),
            messagesEnabled = true,
        )

        assertFailsWith<SessionExpiredException> { runner.sync(NOW, ZONE) }
    }

    @Test
    fun `session expiry on the messages leg still propagates`() = runTest {
        val runner = NotificationSyncRunner(
            syncApiClient(messagesStatus = HttpStatusCode.Unauthorized, messagesBody = "{}"),
            InMemoryStateStore(),
            InMemorySettingsStore(),
            messagesEnabled = true,
        )

        assertFailsWith<SessionExpiredException> { runner.sync(NOW, ZONE) }
    }

    @Test
    fun `event reminders disabled schedules none and cancels the pending ones`() = runTest {
        val store = InMemoryStateStore()
        val first = NotificationSyncRunner(syncApiClient(), store, InMemorySettingsStore(), messagesEnabled = true).sync(NOW, ZONE)
        assertTrue(first.remindersToSchedule.isNotEmpty())

        val plan = NotificationSyncRunner(
            syncApiClient(),
            store,
            InMemorySettingsStore(NotificationSettings(eventRemindersEnabled = false)),
            messagesEnabled = true,
        ).sync(NOW, ZONE)

        assertTrue(plan.remindersToSchedule.isEmpty())
        assertEquals(first.remindersToSchedule.toSet(), plan.remindersToCancel.toSet())
        assertTrue(plan.newState.scheduledReminders.isEmpty())
    }

    // --- Group posts (issue #510) ---

    /**
     * Adds `/forums/{id}/topics.json` (the subscribed-group scrape) to the base fixture.
     * Every other path behaves exactly as in [syncApiClient]; anything unexpected still
     * errors, which is what lets the tests below prove a leg was *not* scraped.
     */
    private fun syncApiClientWithGroupTopic(
        repliedAt: () -> String,
        lastRead: () -> Int = { 0 },
    ): RavelryApiClient {
        val engine = inlineMockEngine { request ->
            val path = request.url.encodedPath
            val (body, type) = when {
                // `/forums/{id}/topics.json`, the subscribed-group scrape. Matched on the
                // suffix, not the `/forums/` prefix: `/forums/filtered_topics.json` (the My
                // Posts leg) shares that prefix, and letting it serve topic 800 too would
                // quietly put the topic in knownTopics and invalidate the mute-pruning test.
                path.contains("/topics.json") ->
                    """{"topics":[{"id":800,"title":"Yarn swap","forum_id":9,
                        "forum_posts_count":12,"last_read":${lastRead()},
                        "replied_at":"${repliedAt()}"}]}""" to ContentType.Application.Json
                path.contains("filtered_topics") ->
                    """{"topics":[]}""" to ContentType.Application.Json
                path.contains("/messages/list") ->
                    """{"messages":[]}""" to ContentType.Application.Json
                path.contains("current_user") ->
                    """{"user":{"username":"yarnie"}}""" to ContentType.Application.Json
                path.contains("memberships") ->
                    """<a href="https://www.ravelry.com/groups/kirkland-fiber-arts-circle-2">K</a>""" to ContentType.Text.Html
                path.contains("groups/search") ->
                    """{"groups":[{"id":1,"name":"Kirkland Fiber Arts Circle","permalink":"kirkland-fiber-arts-circle-2","forum_id":9}]}""" to ContentType.Application.Json
                path.endsWith("/events/saved") ->
                    """<div class="event_list"></div>""" to ContentType.Text.Html
                path.contains("/groups/") ->
                    """<div id="upcoming_events"></div>""" to ContentType.Text.Html
                else -> error("Unexpected path: $path")
            }
            respond(body, HttpStatusCode.OK, headersOf("Content-Type", type.toString()))
        }
        val client = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        return RavelryApiClient(client, FakeFeedTokenStorage())
    }

    @Test
    fun `a subscribed group seeds silently then notifies on the next new post`() = runTest {
        var repliedAt = "2026/07/02 06:00:00 +0000"
        val store = InMemoryStateStore()
        val runner = NotificationSyncRunner(
            syncApiClientWithGroupTopic({ repliedAt }),
            store,
            InMemorySettingsStore(),
            subscribedGroupsStore = InMemorySubscribedGroupsStore(setOf(1L).map(::GroupId).toSet()),
            messagesEnabled = true,
        )

        val first = runner.sync(NOW, ZONE)
        assertTrue(first.newGroupPostsNotifications.isEmpty())
        assertTrue(first.newState.knownGroups.containsKey(GroupId(1L)))

        repliedAt = "2026/07/03 06:00:00 +0000"
        val second = runner.sync(NOW, ZONE)

        val notification = second.newGroupPostsNotifications.single()
        assertEquals(GroupId(1L), notification.groupId)
        assertEquals("Kirkland Fiber Arts Circle", notification.groupName)
        assertEquals(listOf("Yarn swap"), notification.topicTitles)
    }

    @Test
    fun `a sync after sign out never uses the subscriptions of the previous account`() = runTest {
        val device = TestDevice()
        device.logIn("alice")
        device.subscribed.setSubscribed(GroupId(1L), true)
        device.accounts.detachAccount()
        // The token now belongs to yarnie, whose own subscriptions are empty.
        val runner = NotificationSyncRunner(
            syncApiClientWithGroupTopic({ "2026/07/02 06:00:00 +0000" }),
            TestDevice(device.files).state,
            InMemorySettingsStore(),
            subscribedGroupsStore = TestDevice(device.files).subscribed,
            accountSettings = TestDevice(device.files).accounts,
            messagesEnabled = true,
        )

        val plan = runner.sync(NOW, ZONE)

        assertTrue(plan.newState.knownGroups.isEmpty())
        assertTrue(plan.newGroupPostsNotifications.isEmpty())
        assertEquals("yarnie", TestDevice(device.files).accounts.active())
        // The state of this cycle went to yarnie, not to alice.
        device.logIn("alice")
        assertNull(device.state.load())
    }

    @Test
    fun `a sync with the token of another user never reads or writes the active account`() = runTest {
        // Alice is still the active account on disk, but the token belongs to yarnie
        // (a restored backup, or a sign-out that died before it detached the account).
        val device = TestDevice()
        device.logIn("alice")
        device.subscribed.setSubscribed(GroupId(1L), true)
        device.state.save(NotificationState(knownGroups = mapOf(GroupId(1L) to KnownGroupPosts(1L, 1L))))
        val aliceStateBefore = device.raw(StoreNames.NOTIFICATION_STATE).getString("acct:alice:state")
        val aliceSubscribedBefore = device.raw(StoreNames.NOTIFICATION_STATE).getString("acct:alice:subscribed_groups")
        val syncDevice = TestDevice(device.files)
        val pin = AccountPin()
        val pinned = syncDevice.accounts.keyed(StoreNames.NOTIFICATION_STATE, pin)

        val plan = NotificationSyncRunner(
            syncApiClientWithGroupTopic({ "2026/07/02 06:00:00 +0000" }),
            KeyValueNotificationStateStore(pinned),
            InMemorySettingsStore(),
            subscribedGroupsStore = KeyValueSubscribedGroupsStore(pinned),
            accountSettings = syncDevice.accounts,
            accountPin = pin,
            messagesEnabled = true,
        ).sync(NOW, ZONE)

        // Alice's subscription was not used, and her keys are as they were.
        assertTrue(plan.newGroupPostsNotifications.isEmpty())
        assertEquals(aliceStateBefore, device.raw(StoreNames.NOTIFICATION_STATE).getString("acct:alice:state"))
        assertEquals(
            aliceSubscribedBefore,
            device.raw(StoreNames.NOTIFICATION_STATE).getString("acct:alice:subscribed_groups"),
        )
        // The cycle selected the token's user and saved its state under that account.
        assertEquals("yarnie", syncDevice.accounts.active())
        assertTrue(device.raw(StoreNames.NOTIFICATION_STATE).getString("acct:yarnie:state") != null)
    }

    @Test
    fun `a pinned store ignores a change of the active account in the middle of a cycle`() = runTest {
        val device = TestDevice()
        val pin = AccountPin()
        val pinned = device.accounts.keyed(StoreNames.NOTIFICATION_STATE, pin)
        // Before the cycle resolves its account, a pinned store reads nothing and drops writes.
        pinned.putString("k", "dropped")
        pin.pin("Yarnie")
        pinned.putString("k", "v")
        device.accounts.select("bob")

        assertEquals("v", pinned.getString("k"))
        assertEquals("v", device.raw(StoreNames.NOTIFICATION_STATE).getString("acct:yarnie:k"))
        assertNull(device.raw(StoreNames.NOTIFICATION_STATE).getString("acct:bob:k"))
    }

    @Test
    fun `one sync cycle fetches the current user once`() = runTest {
        val device = TestDevice()
        val paths = requestRecorder<String>()

        NotificationSyncRunner(
            syncApiClient(requestedPaths = paths),
            device.state,
            InMemorySettingsStore(),
            subscribedGroupsStore = device.subscribed,
            accountSettings = device.accounts,
            messagesEnabled = true,
        ).sync(NOW, ZONE)

        assertEquals(1, paths.count { it.contains("current_user") })
    }

    @Test
    fun `a sync with no account and no known user does nothing`() = runTest {
        val device = TestDevice()
        device.logIn("alice")
        device.subscribed.setSubscribed(GroupId(1L), true)
        device.accounts.detachAccount()
        val engine = inlineMockEngine { respondError(HttpStatusCode.InternalServerError) }
        val failing = RavelryApiClient(
            HttpClient(engine) { install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) } },
            FakeFeedTokenStorage(),
        )

        val plan = NotificationSyncRunner(
            failing,
            device.state,
            InMemorySettingsStore(),
            subscribedGroupsStore = device.subscribed,
            accountSettings = device.accounts,
            messagesEnabled = true,
        ).sync(NOW, ZONE)

        assertEquals(setOf(SyncLeg.CURRENT_USER), plan.failedLegs)
        assertTrue(plan.newGroupPostsNotifications.isEmpty())
        assertNull(device.accounts.active())
    }

    @Test
    fun `a sync of the active account uses its own subscriptions and saves to its own state`() = runTest {
        val device = TestDevice()
        device.logIn("yarnie")
        device.subscribed.setSubscribed(GroupId(1L), true)

        val plan = NotificationSyncRunner(
            syncApiClientWithGroupTopic({ "2026/07/02 06:00:00 +0000" }),
            device.state,
            InMemorySettingsStore(),
            subscribedGroupsStore = device.subscribed,
            accountSettings = device.accounts,
            messagesEnabled = true,
        ).sync(NOW, ZONE)

        assertTrue(plan.newState.knownGroups.containsKey(GroupId(1L)))
    }

    @Test
    fun `an unsubscribed group is never scraped`() = runTest {
        // The base fixture errors on /forums/, so a scrape here would fail the sync
        // outright. Subscription is opt-in: an empty store means no per-group requests.
        val plan = NotificationSyncRunner(
            syncApiClient(),
            InMemoryStateStore(),
            InMemorySettingsStore(),
            subscribedGroupsStore = InMemorySubscribedGroupsStore(),
            messagesEnabled = true,
        ).sync(NOW, ZONE)

        assertTrue(plan.newGroupPostsNotifications.isEmpty())
        assertTrue(plan.newState.knownGroups.isEmpty())
    }

    @Test
    fun `group posts disabled skips the scrape even for a subscribed group`() = runTest {
        // Same proof-by-fixture: reaching /forums/ would throw.
        val plan = NotificationSyncRunner(
            syncApiClient(),
            InMemoryStateStore(),
            InMemorySettingsStore(NotificationSettings(groupPostsEnabled = false)),
            subscribedGroupsStore = InMemorySubscribedGroupsStore(setOf(1L).map(::GroupId).toSet()),
            messagesEnabled = true,
        ).sync(NOW, ZONE)

        assertTrue(plan.newGroupPostsNotifications.isEmpty())
    }

    @Test
    fun `re-enabling group posts seeds silently rather than firing the backlog`() = runTest {
        var repliedAt = "2026/07/02 06:00:00 +0000"
        val store = InMemoryStateStore()
        val subscribed = InMemorySubscribedGroupsStore(setOf(1L).map(::GroupId).toSet())
        val enabled = InMemorySettingsStore()
        val disabled = InMemorySettingsStore(NotificationSettings(groupPostsEnabled = false))

        NotificationSyncRunner(
            syncApiClientWithGroupTopic({ repliedAt }), store, enabled, subscribedGroupsStore = subscribed,
            messagesEnabled = true,
        ).sync(NOW, ZONE)
        // A week of posts arrives while the kind is off; the marks are cleared.
        val off = NotificationSyncRunner(
            syncApiClient(), store, disabled, subscribedGroupsStore = subscribed,
            messagesEnabled = true,
        ).sync(NOW, ZONE)
        assertTrue(off.newState.knownGroups.isEmpty())

        repliedAt = "2026/07/03 06:00:00 +0000"
        val reenabled = NotificationSyncRunner(
            syncApiClientWithGroupTopic({ repliedAt }), store, enabled, subscribedGroupsStore = subscribed,
            messagesEnabled = true,
        ).sync(NOW, ZONE)

        assertTrue(reenabled.newGroupPostsNotifications.isEmpty())
        assertTrue(reenabled.newState.knownGroups.containsKey(GroupId(1L)))
    }

    @Test
    fun `a subscription to a group the user has left is dropped`() = runTest {
        // The fixture's membership list holds only group 1, so 77 is a group they left.
        val subscribed = InMemorySubscribedGroupsStore(setOf(1L, 77L).map(::GroupId).toSet())
        NotificationSyncRunner(
            syncApiClientWithGroupTopic({ "2026/07/02 06:00:00 +0000" }),
            InMemoryStateStore(),
            InMemorySettingsStore(),
            subscribedGroupsStore = subscribed,
            messagesEnabled = true,
        ).sync(NOW, ZONE)

        assertEquals(setOf(GroupId(1L)), subscribed.subscribedGroupIds.value)
    }

    @Test
    fun `a topic muted from its thread stays quiet on the group leg too`() = runTest {
        var repliedAt = "2026/07/02 06:00:00 +0000"
        val store = InMemoryStateStore()
        val runner = NotificationSyncRunner(
            syncApiClientWithGroupTopic({ repliedAt }),
            store,
            InMemorySettingsStore(),
            InMemoryMutedTopicsStore(setOf(TopicId(800L))),
            InMemorySubscribedGroupsStore(setOf(1L).map(::GroupId).toSet()),
            messagesEnabled = true,
        )
        runner.sync(NOW, ZONE)

        repliedAt = "2026/07/03 06:00:00 +0000"
        val second = runner.sync(NOW, ZONE)

        assertTrue(second.newGroupPostsNotifications.isEmpty())
    }

    @Test
    fun `a subscribed group whose page fails is skipped without sinking the sync`() = runTest {
        // Fail-fast here would take the reminder and reply legs down with one 500.
        val engine = inlineMockEngine { request ->
            val path = request.url.encodedPath
            // `/forums/{id}/topics.json` only — `/forums/filtered_topics.json` is the My
            // Posts leg, which shares the prefix and must keep working here.
            if (path.contains("/topics.json")) {
                respond("boom", HttpStatusCode.InternalServerError, headersOf("Content-Type", "text/plain"))
            } else {
                val (body, type) = when {
                    path.contains("filtered_topics") -> """{"topics":[]}""" to ContentType.Application.Json
                    path.contains("/messages/list") -> """{"messages":[]}""" to ContentType.Application.Json
                    path.contains("current_user") ->
                        """{"user":{"username":"yarnie"}}""" to ContentType.Application.Json
                    path.contains("memberships") ->
                        """<a href="https://www.ravelry.com/groups/kirkland-fiber-arts-circle-2">K</a>""" to ContentType.Text.Html
                    path.contains("groups/search") ->
                        """{"groups":[{"id":1,"name":"Kirkland Fiber Arts Circle","permalink":"kirkland-fiber-arts-circle-2","forum_id":9}]}""" to ContentType.Application.Json
                    path.endsWith("/events/saved") -> """<div class="event_list"></div>""" to ContentType.Text.Html
                    path.contains("/groups/") -> """<div id="upcoming_events"></div>""" to ContentType.Text.Html
                    else -> error("Unexpected path: $path")
                }
                respond(body, HttpStatusCode.OK, headersOf("Content-Type", type.toString()))
            }
        }
        val client = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        val store = InMemoryStateStore()

        val plan = NotificationSyncRunner(
            RavelryApiClient(client, FakeFeedTokenStorage()),
            store,
            InMemorySettingsStore(),
            subscribedGroupsStore = InMemorySubscribedGroupsStore(setOf(1L).map(::GroupId).toSet()),
            messagesEnabled = true,
        ).sync(NOW, ZONE)

        assertTrue(plan.newGroupPostsNotifications.isEmpty())
        // No snapshot means no mark: the next sync compares against the same baseline
        // (here, none at all) rather than recording a bogus one.
        assertTrue(plan.newState.knownGroups.isEmpty())
        // ...and the rest of the cycle still ran.
        assertEquals(1, store.saveCount)
    }

    @Test
    fun `a mute on a topic seen only in a subscribed group survives pruning`() = runTest {
        // knownTopics never sees topic 800 (the user hasn't posted in it), so pruning
        // against knownTopics alone would silently un-mute it on the next sync.
        val muted = InMemoryMutedTopicsStore(setOf(TopicId(800L)))
        NotificationSyncRunner(
            syncApiClientWithGroupTopic({ "2026/07/02 06:00:00 +0000" }),
            InMemoryStateStore(),
            InMemorySettingsStore(),
            muted,
            InMemorySubscribedGroupsStore(setOf(1L).map(::GroupId).toSet()),
            messagesEnabled = true,
        ).sync(NOW, ZONE)

        assertEquals(setOf(TopicId(800L)), muted.muted)
    }

    // --- Review fixes on #514 ---

    /**
     * A two-group fixture: group 1 (forum 9) and group 2 (forum 10, permalink
     * `second-group`). [searchFails] decides, per group-search query, whether Ravelry
     * answers 429 — which `getGroup` swallows to null, indistinguishable from "no such
     * group". [topics] is the JSON body of group `forumId`'s topic page.
     */
    private fun twoGroupClient(
        searchFails: (String) -> Boolean = { false },
        topics: (Long) -> String = { """{"topics":[]}""" },
        detail: ((Long) -> String?)? = null,
        detailRequests: RequestRecorder<Long>? = null,
        detailFailure: HttpStatusCode = HttpStatusCode.InternalServerError,
        onRequest: suspend (String) -> Unit = {},
        userId: () -> Long = { 42 },
    ): RavelryApiClient {
        val engine = inlineMockEngine { request ->
            val path = request.url.encodedPath
            onRequest(path)
            Regex("/topics/(\\d+)\\.json").find(path)?.let { m ->
                val id = m.groupValues[1].toLong()
                detailRequests?.add(id)
                val body = detail?.invoke(id)
                    ?: return@inlineMockEngine respond("boom", detailFailure, headersOf("Content-Type", "text/plain"))
                return@inlineMockEngine respond(body, HttpStatusCode.OK, headersOf("Content-Type", "application/json"))
            }
            if (path.contains("groups/search") && searchFails(request.url.parameters["query"].orEmpty())) {
                return@inlineMockEngine respond("slow down", HttpStatusCode.TooManyRequests, headersOf("Content-Type", "text/plain"))
            }
            val (body, type) = when {
                path.contains("/topics.json") ->
                    topics(path.substringAfter("/forums/").substringBefore("/").toLong()) to ContentType.Application.Json
                path.contains("filtered_topics") -> """{"topics":[]}""" to ContentType.Application.Json
                path.contains("/messages/list") -> """{"messages":[]}""" to ContentType.Application.Json
                path.contains("current_user") -> """{"user":{"id":${userId()},"username":"yarnie"}}""" to ContentType.Application.Json
                path.contains("memberships") ->
                    """<a href="https://www.ravelry.com/groups/kirkland-fiber-arts-circle-2">K</a>
                       <a href="https://www.ravelry.com/groups/second-group">S</a>""" to ContentType.Text.Html
                path.contains("groups/search") ->
                    """{"groups":[
                        {"id":1,"name":"Kirkland Fiber Arts Circle","permalink":"kirkland-fiber-arts-circle-2","forum_id":9},
                        {"id":2,"name":"Second Group","permalink":"second-group","forum_id":10}]}""" to ContentType.Application.Json
                path.endsWith("/events/saved") -> """<div class="event_list"></div>""" to ContentType.Text.Html
                path.contains("/groups/") -> """<div id="upcoming_events"></div>""" to ContentType.Text.Html
                else -> error("Unexpected path: $path")
            }
            respond(body, HttpStatusCode.OK, headersOf("Content-Type", type.toString()))
        }
        val client = HttpClient(engine) {
            install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        }
        return RavelryApiClient(client, FakeFeedTokenStorage())
    }

    @Test
    fun `a sign out while the sync asks who is signed in does not select the old account again`() = runTest {
        // Bob is the active account on disk, the token of this cycle belongs to user 42 (Ravelry id).
        val device = TestDevice()
        device.logIn("bob")
        val syncDevice = TestDevice(device.files)
        val reached = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val cycle = async {
            runCatching {
                NotificationSyncRunner(
                    twoGroupClient(
                        onRequest = { path ->
                            if (path.contains("current_user")) {
                                reached.complete(Unit)
                                release.await()
                            }
                        },
                    ),
                    syncDevice.state,
                    InMemorySettingsStore(),
                    accountSettings = syncDevice.accounts,
                    messagesEnabled = true,
                ).sync(NOW, ZONE)
            }
        }
        reached.await()

        // The sign-out detaches every account store, then the cycle goes on with its old token.
        device.scopedStores.forEach { it.detachAccount() }
        release.complete(Unit)
        cycle.await()

        assertNull(syncDevice.accounts.active())
        assertNull(device.raw(StoreNames.NOTIFICATION_STATE).getString("acct:42:state"))
    }

    @Test
    fun `a sign out during the group leg does not select the old account in the blocked users store`() = runTest {
        val device = TestDevice()
        device.logIn("42")
        device.subscribed.setSubscribed(GroupId(1L), true)
        val syncDevice = TestDevice(device.files)
        val reached = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val cycle = async {
            runCatching {
                NotificationSyncRunner(
                    twoGroupClient(
                        topics = { _ -> """{"topics":[]}""" },
                        onRequest = { path ->
                            if (path.contains("/topics.json")) {
                                reached.complete(Unit)
                                release.await()
                            }
                        },
                    ),
                    syncDevice.state,
                    InMemorySettingsStore(),
                    subscribedGroupsStore = syncDevice.subscribed,
                    blockedUsersStore = syncDevice.blocked,
                    accountSettings = syncDevice.accounts,
                    messagesEnabled = true,
                ).sync(NOW, ZONE)
            }
        }
        reached.await()

        device.scopedStores.forEach { it.detachAccount() }
        release.complete(Unit)
        // The cycle ends with no plan, and not with a cancellation nobody asked for.
        val plan = cycle.await().getOrThrow()
        assertEquals(setOf(SyncLeg.CURRENT_USER), plan.failedLegs)
        assertNull(device.raw(StoreNames.NOTIFICATION_STATE).getString("acct:42:state"))
        assertNull(device.raw(StoreNames.BLOCKED_USERS).getString("blocked_active_account"))
        assertNull(syncDevice.accounts.active())
    }

    @Test
    fun `a sign out during a cycle that needed no select saves no state and returns no plan`() = runTest {
        // The token's user is already the active account, so the cycle selects nothing. The
        // sign-out comes after the user lookup, while the inbox leg runs.
        val device = TestDevice()
        device.logIn("42")
        device.state.save(NotificationState(knownTopics = mapOf(TopicId(3L) to KnownTopicActivity(4, 5L))))
        val stateBefore = device.raw(StoreNames.NOTIFICATION_STATE).getString("acct:42:state")
        assertNotNull(stateBefore)
        val syncDevice = TestDevice(device.files)
        val pin = AccountPin()
        val pinned = syncDevice.accounts.keyed(StoreNames.NOTIFICATION_STATE, pin)
        val reached = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val cycle = async {
            NotificationSyncRunner(
                twoGroupClient(
                    onRequest = { path ->
                        if (path.contains("messages/list")) {
                            reached.complete(Unit)
                            release.await()
                        }
                    },
                ),
                KeyValueNotificationStateStore(pinned),
                InMemorySettingsStore(),
                accountSettings = syncDevice.accounts,
                accountPin = pin,
                messagesEnabled = true,
            ).sync(NOW, ZONE)
        }
        reached.await()

        device.scopedStores.forEach { it.detachAccount() }
        release.complete(Unit)
        val plan = cycle.await()

        assertEquals(setOf(SyncLeg.CURRENT_USER), plan.failedLegs)
        assertEquals(stateBefore, device.raw(StoreNames.NOTIFICATION_STATE).getString("acct:42:state"))
    }

    @Test
    fun `a transient group lookup failure does not delete a live subscription`() = runTest {
        // Group 2's search 429s, so it is missing from the resolved groups exactly as a
        // left group would be. Pruning against that list used to delete the subscription.
        val subscribed = InMemorySubscribedGroupsStore(setOf(1L, 2L).map(::GroupId).toSet())
        NotificationSyncRunner(
            twoGroupClient(searchFails = { "second" in it }),
            InMemoryStateStore(),
            InMemorySettingsStore(),
            subscribedGroupsStore = subscribed,
            messagesEnabled = true,
        ).sync(NOW, ZONE)

        assertEquals(setOf(GroupId(1L), GroupId(2L)), subscribed.subscribedGroupIds.value)
    }

    @Test
    fun `a subscription to a left group is still dropped when every lookup succeeds`() = runTest {
        val subscribed = InMemorySubscribedGroupsStore(setOf(1L, 2L, 77L).map(::GroupId).toSet())
        NotificationSyncRunner(
            twoGroupClient(),
            InMemoryStateStore(),
            InMemorySettingsStore(),
            subscribedGroupsStore = subscribed,
            messagesEnabled = true,
        ).sync(NOW, ZONE)

        assertEquals(setOf(GroupId(1L), GroupId(2L)), subscribed.subscribedGroupIds.value)
    }

    @Test
    fun `a mute survives when its topic falls off the subscribed group's page`() = runTest {
        // Topic 800 is muted but the page the sync reads only holds newer topics.
        val muted = InMemoryMutedTopicsStore(setOf(TopicId(800L)))
        NotificationSyncRunner(
            twoGroupClient(topics = {
                """{"topics":[{"id":900,"title":"Newer","forum_id":9,"forum_posts_count":3,
                    "replied_at":"2026/07/02 06:00:00 +0000"}]}"""
            }),
            InMemoryStateStore(),
            InMemorySettingsStore(),
            muted,
            InMemorySubscribedGroupsStore(setOf(1L).map(::GroupId).toSet()),
            messagesEnabled = true,
        ).sync(NOW, ZONE)

        assertEquals(setOf(TopicId(800L)), muted.muted)
    }

    @Test
    fun `unsubscribing then resubscribing seeds silently instead of announcing the backlog`() = runTest {
        var repliedAt = "2026/07/02 06:00:00 +0000"
        val topics = { _: Long ->
            """{"topics":[{"id":800,"title":"Yarn swap","forum_id":9,"forum_posts_count":12,
                "replied_at":"$repliedAt"}]}"""
        }
        val subscribed = InMemorySubscribedGroupsStore(setOf(1L).map(::GroupId).toSet())
        val store = InMemoryStateStore()
        val runner = NotificationSyncRunner(
            twoGroupClient(topics = topics), store, InMemorySettingsStore(), subscribedGroupsStore = subscribed,
            messagesEnabled = true,
        )
        runner.sync(NOW, ZONE)
        assertTrue(GroupId(1L) in store.load()!!.knownGroups)

        subscribed.setSubscribed(GroupId(1L), false)
        val whileOff = runner.sync(NOW, ZONE)
        assertTrue(whileOff.newState.knownGroups.isEmpty())

        // Weeks of posts later, the user subscribes again.
        repliedAt = "2026/07/03 06:00:00 +0000"
        subscribed.setSubscribed(GroupId(1L), true)
        val resubscribed = runner.sync(NOW, ZONE)
        assertTrue(resubscribed.newGroupPostsNotifications.isEmpty())
        assertTrue(GroupId(1L) in resubscribed.newState.knownGroups)
    }

    // The real list endpoint omits created_by_user (only /topics/{id}.json carries it), so
    // the list fixture here deliberately does not either.
    private suspend fun blockedLegNotifications(
        blocked: Set<Username>,
        detail: (Long) -> String?,
        requests: RequestRecorder<Long>,
        detailFailure: HttpStatusCode = HttpStatusCode.InternalServerError,
    ): List<NewGroupPostsNotification> {
        var repliedAt = "2026/07/02 06:00:00 +0000"
        val topics = { _: Long ->
            """{"topics":[{"id":800,"title":"Rude title","forum_id":9,"forum_posts_count":12,
                "replied_at":"$repliedAt"}]}"""
        }
        val runner = NotificationSyncRunner(
            twoGroupClient(topics = topics, detail = detail, detailRequests = requests, detailFailure = detailFailure),
            InMemoryStateStore(),
            InMemorySettingsStore(),
            subscribedGroupsStore = InMemorySubscribedGroupsStore(setOf(1L).map(::GroupId).toSet()),
            blockedUsersStore = InMemoryBlockedUsersStore(blocked),
            messagesEnabled = true,
        )
        runner.sync(NOW, ZONE) // seeds the mark
        repliedAt = "2026/07/03 06:00:00 +0000"
        requests.clear()
        return runner.sync(NOW, ZONE).newGroupPostsNotifications
    }

    @Test
    fun `a blocked user's topic does not notify on the group leg`() = runTest {
        val requests = requestRecorder<Long>()
        val result = blockedLegNotifications(
            blocked = setOf(Username("troll")),
            detail = { """{"topic":{"id":$it,"title":"Rude title","created_by_user":{"username":"Troll"}}}""" },
            requests = requests,
        )
        assertTrue(result.isEmpty())
        assertEquals(listOf(800L), requests)
    }

    @Test
    fun `the group leg selects the account of the signed-in user and filters with its list`() = runTest {
        var repliedAt = "2026/07/02 06:00:00 +0000"
        var signedInUserId = 42L
        val store = InMemoryBlockedUsersStore(
            initial = emptySet(),
            perAccount = mapOf("42" to setOf(Username("troll")), "99" to emptySet()),
        )
        val runner = NotificationSyncRunner(
            twoGroupClient(
                topics = { _ ->
                    """{"topics":[{"id":800,"title":"Rude title","forum_id":9,
                        "forum_posts_count":12,"replied_at":"$repliedAt"}]}"""
                },
                detail = { """{"topic":{"id":$it,"title":"Rude title","created_by_user":{"username":"Troll"}}}""" },
                detailRequests = RequestRecorder(),
                userId = { signedInUserId },
            ),
            InMemoryStateStore(),
            InMemorySettingsStore(),
            subscribedGroupsStore = InMemorySubscribedGroupsStore(setOf(1L).map(::GroupId).toSet()),
            blockedUsersStore = store,
            messagesEnabled = true,
        )
        runner.sync(NOW, ZONE)
        repliedAt = "2026/07/03 06:00:00 +0000"
        val result = runner.sync(NOW, ZONE)
        assertTrue(store.selected.isNotEmpty() && store.selected.all { it == "42" })
        assertTrue(result.newGroupPostsNotifications.isEmpty())

        // Another account signs in: its own list ("99", empty) applies, so the same author notifies.
        signedInUserId = 99L
        repliedAt = "2026/07/04 06:00:00 +0000"
        val switched = runner.sync(NOW, ZONE)
        assertEquals("99", store.selected.last())
        assertEquals(1, switched.newGroupPostsNotifications.size)
    }

    @Test
    fun `the group leg loads the stored list when no user was fetched`() = runTest {
        var loads = 0
        val store = object : BlockedUsersStore {
            override val blockedUsernames: StateFlow<Set<Username>> = MutableStateFlow(emptySet())
            override suspend fun load() { loads++ }
            override suspend fun block(username: Username) = Unit
            override suspend fun unblock(username: Username) = Unit
        }
        val runner = NotificationSyncRunner(
            twoGroupClient(topics = { _ -> """{"topics":[]}""" }, detail = { null }, detailRequests = RequestRecorder()),
            InMemoryStateStore(),
            InMemorySettingsStore(
                NotificationSettings(
                    newGroupEventsEnabled = false,
                    topicRepliesEnabled = false,
                    newMessagesEnabled = false,
                ),
            ),
            subscribedGroupsStore = InMemorySubscribedGroupsStore(emptySet()),
            blockedUsersStore = store,
            messagesEnabled = true,
        )
        runner.sync(NOW, ZONE)
        assertEquals(1, loads)
    }

    @Test
    fun `an unblocked starter still gets the banner when others are blocked`() = runTest {
        val result = blockedLegNotifications(
            blocked = setOf(Username("troll")),
            detail = { """{"topic":{"id":$it,"title":"Rude title","created_by_user":{"username":"friend"}}}""" },
            requests = requestRecorder(),
        )
        assertEquals(listOf("Rude title"), result.single().topicTitles)
    }

    @Test
    fun `nobody blocked means no topic detail requests at all`() = runTest {
        val requests = requestRecorder<Long>()
        val result = blockedLegNotifications(
            blocked = emptySet(),
            detail = { error("must not be requested") },
            requests = requests,
        )
        assertEquals(listOf("Rude title"), result.single().topicTitles)
        assertTrue(requests.isEmpty())
    }

    @Test
    fun `a failed starter lookup withholds the title but keeps the count`() = runTest {
        val result = blockedLegNotifications(
            blocked = setOf(Username("troll")),
            detail = { null },
            requests = requestRecorder(),
        )
        val n = result.single()
        assertTrue(n.topicTitles.isEmpty())
        assertEquals(1, n.untitledTopicCount)
        assertEquals("New posts", GroupPostsNotificationContent.groupPostsText(n))
    }

    @Test
    fun `a 403 on the starter lookup is swallowed and the title is withheld`() = runTest {
        val result = blockedLegNotifications(
            blocked = setOf(Username("troll")),
            detail = { null },
            requests = requestRecorder(),
            detailFailure = HttpStatusCode.Forbidden,
        )
        val n = result.single()
        assertTrue(n.topicTitles.isEmpty())
        assertEquals(1, n.untitledTopicCount)
    }

    @Test
    fun `a 401 on the starter lookup ends the sync as a session expiry`() = runTest {
        assertFailsWith<SessionExpiredException> {
            blockedLegNotifications(
                blocked = setOf(Username("troll")),
                detail = { null },
                requests = requestRecorder(),
                detailFailure = HttpStatusCode.Unauthorized,
            )
        }
    }
}
