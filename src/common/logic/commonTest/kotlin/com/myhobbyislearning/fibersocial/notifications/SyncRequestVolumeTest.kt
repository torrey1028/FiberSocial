package com.myhobbyislearning.fibersocial.notifications

import com.myhobbyislearning.fibersocial.feed.FakeFeedTokenStorage
import com.myhobbyislearning.fibersocial.feed.FakeGroupMapStore
import com.myhobbyislearning.fibersocial.feed.FakeGroupMembershipsStore
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import com.myhobbyislearning.fibersocial.storage.FakeKeyValueStore
import com.myhobbyislearning.fibersocial.storage.StoreNames
import com.myhobbyislearning.fibersocial.testing.RequestRecorder
import com.myhobbyislearning.fibersocial.testing.inlineMockEngine
import com.myhobbyislearning.fibersocial.testing.requestRecorder
import com.myhobbyislearning.fibersocial.testing.restoreParseDispatcher
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json

private val SYNC_NOW = Instant.parse("2026-07-03T12:00:00Z")
private val SYNC_ZONE = TimeZone.of("America/Los_Angeles")

private const val ONE_SAVED_EVENT = """<div class="event_list"><div class="month">July 2026</div>
   <div class="event"><div class="date"><div class="day">5th</div></div>
   <div class="details"><a href="https://www.ravelry.com/events/sunday-circle" class="title">Sunday Circle</a></div>
   </div></div>"""

private const val NO_SAVED_EVENTS = """<div class="event_list"></div>"""

/**
 * The requests of one sync run, with a fake Ravelry that has [groups] groups, one saved event and
 * no topics (one topic and one upcoming event per group with `withContent`). Every request path
 * is recorded in [paths].
 */
private class FakeRavelry(
    val groups: Int,
    var savedHtml: String = ONE_SAVED_EVENT,
    var failSavedList: Boolean = false,
    // True: each group page lists one upcoming event, and the user has one topic.
    val withContent: Boolean = false,
) {
    val paths: RequestRecorder<String> = requestRecorder()
    private val catalog = (1..groups).map { "g$it" }

    val size get() = paths.size
    val searches get() = paths.count { it.contains("groups/search") }
    val memberships get() = paths.count { it.contains("memberships") }
    val groupPages get() = paths.count { it.startsWith("/groups/g") }

    private fun catalogJson() = """{"groups":[${
        catalog.joinToString(",") {
            """{"id":${it.drop(1)},"name":"Name of $it","permalink":"$it","forum_id":${100 + it.drop(1).toInt()}}"""
        }
    }]}"""

    fun client() = HttpClient(
        inlineMockEngine { request ->
            val path = request.url.encodedPath
            paths += path
            val (body, type) = when {
                path.contains("filtered_topics") -> (
                    if (withContent) {
                        """{"topics":[{"id":500,"title":"Cast-on question","forum_id":101,"forum_posts_count":3,"last_read":3}]}"""
                    } else {
                        """{"topics":[]}"""
                    }
                    ) to ContentType.Application.Json
                path.contains("current_user") -> """{"user":{"id":1,"username":"yarnie"}}""" to ContentType.Application.Json
                path.contains("memberships") -> catalog.joinToString(prefix = "<html><body>", postfix = "</body></html>", separator = "") {
                    """<a href="https://www.ravelry.com/groups/$it">$it</a>"""
                } to ContentType.Text.Html
                path.contains("groups/search") -> catalogJson() to ContentType.Application.Json
                path.endsWith("/events/saved") -> {
                    if (failSavedList) return@inlineMockEngine respondError(HttpStatusCode.InternalServerError)
                    savedHtml to ContentType.Text.Html
                }
                path.contains("/events/sunday-circle") ->
                    """<div class="page_title">Sunday Circle</div>
                       <div class="event__detail"><div class="event__dates">July  5, 2026 @  1:00 PM</div></div>""" to ContentType.Text.Html
                path.contains("/groups/") -> {
                    val permalink = path.substringAfter("/groups/").substringBefore(".")
                    val events = if (withContent) {
                        """<div class="event">
                           <div class="what"><a href="https://www.ravelry.com/events/event-of-$permalink">Event of $permalink</a></div>
                           <div class="when">July  9, 2026 @  1:00 PM</div>
                           <div class="who"><a href="https://www.ravelry.com/events/event-of-$permalink/people">1 person</a></div>
                           </div>"""
                    } else {
                        ""
                    }
                    """<div id="upcoming_events">$events</div>""" to ContentType.Text.Html
                }
                else -> error("Unexpected path: $path")
            }
            respond(body, HttpStatusCode.OK, headersOf("Content-Type", type.toString()))
        },
    ) { install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) } }
}

private class MemoryState(var state: NotificationState? = null) : NotificationStateStore {
    override suspend fun load() = state
    override suspend fun save(state: NotificationState) {
        this.state = state
    }
}

private class FixedSettings(private val settings: NotificationSettings) : NotificationSettingsStore {
    override suspend fun load() = settings
    override suspend fun save(settings: NotificationSettings) = Unit
}

/**
 * D14: what one notification sync costs in requests, and which runs may skip legs. The request
 * counts are the measurement of `docs/planning/performance-deep-analysis.md` D14 (with G groups).
 */
class SyncRequestVolumeTest {
    @BeforeTest
    fun startWithInlineParsing() {
        restoreParseDispatcher()
    }

    @AfterTest
    fun restoreParsing() {
        restoreParseDispatcher()
    }

    private fun runner(
        ravelry: FakeRavelry,
        state: MemoryState,
        map: FakeGroupMapStore? = FakeGroupMapStore(),
        memberships: FakeGroupMembershipsStore? = FakeGroupMembershipsStore(),
    ) = NotificationSyncRunner(
        RavelryApiClient(ravelry.client(), FakeFeedTokenStorage(), groupMap = map, groupMemberships = memberships),
        state,
        FixedSettings(NotificationSettings()),
        messagesEnabled = false,
    )

    @Test
    fun `a sync with the saved group map sends no group search`() = runTest {
        val groups = 5
        val map = FakeGroupMapStore()
        val memberships = FakeGroupMembershipsStore()

        // First run: the map is empty, so each of the G groups is searched for.
        val first = FakeRavelry(groups)
        runner(first, MemoryState(), map, memberships).sync(SYNC_NOW, SYNC_ZONE)
        assertEquals(groups, first.searches)

        // Later run with the saved map: no search at all, the same pages otherwise.
        val second = FakeRavelry(groups)
        runner(second, MemoryState(), map, memberships).sync(SYNC_NOW, SYNC_ZONE)
        assertEquals(0, second.searches)
        assertEquals(first.size - groups, second.size)
        assertEquals(groups, second.groupPages)
    }

    @Test
    fun `a saved events only sync reads the saved list and the event pages and no group`() = runTest {
        val ravelry = FakeRavelry(groups = 15)
        val plan = runner(ravelry, MemoryState()).sync(SYNC_NOW, SYNC_ZONE, savedEventsOnly = true)

        assertEquals(listOf("/events/saved", "/events/sunday-circle"), ravelry.paths.map { it.removeSuffix(".json") })
        assertEquals(
            setOf(ReminderKind.DAY_BEFORE, ReminderKind.SOON),
            plan.remindersToSchedule.map { it.kind }.toSet(),
        )
        assertTrue(plan.failedLegs.isEmpty())
    }

    @Test
    fun `a full sync costs five plus two per group plus the saved events`() = runTest {
        val groups = 15
        val ravelry = FakeRavelry(groups)
        runner(ravelry, MemoryState()).sync(SYNC_NOW, SYNC_ZONE)
        // current user, memberships, G searches, G group pages, saved list, one event page, My Posts.
        assertEquals(1 + 1 + groups + groups + 1 + 1 + 1, ravelry.size)
    }

    @Test
    fun `a saved events only sync keeps every other baseline as it was`() = runTest {
        val before = NotificationState(
            knownEvents = mapOf("old-event" to 5L),
            scheduledReminders = emptyList(),
            knownTopics = mapOf(TopicId(500) to KnownTopicActivity(postCount = 2, lastSeenMs = 3L)),
            knownMessages = KnownMessages(newestMessageId = 7, lastSeenMs = 1L),
            knownGroups = mapOf(GroupId(1) to KnownGroupPosts(latestActivityMs = 4L, lastSeenMs = 5L)),
            unseededEventGroups = setOf(GroupId(3)),
        )
        val state = MemoryState(before)
        runner(FakeRavelry(groups = 2), state).sync(SYNC_NOW, SYNC_ZONE, savedEventsOnly = true)

        val after = state.state!!
        assertEquals(before.knownEvents, after.knownEvents)
        assertEquals(before.knownTopics, after.knownTopics)
        assertEquals(before.knownMessages, after.knownMessages)
        assertEquals(before.knownGroups, after.knownGroups)
        assertEquals(before.unseededEventGroups, after.unseededEventGroups)
        assertEquals(2, after.scheduledReminders.size)
    }

    @Test
    fun `a withdrawn RSVP cancels its reminders in a saved events only sync`() = runTest {
        val state = MemoryState()
        runner(FakeRavelry(groups = 1), state).sync(SYNC_NOW, SYNC_ZONE, savedEventsOnly = true)
        val scheduled = state.state!!.scheduledReminders
        assertEquals(2, scheduled.size)

        val gone = FakeRavelry(groups = 1, savedHtml = NO_SAVED_EVENTS)
        val plan = runner(gone, state).sync(SYNC_NOW, SYNC_ZONE, savedEventsOnly = true)

        assertEquals(scheduled.toSet(), plan.remindersToCancel.toSet())
        assertTrue(state.state!!.scheduledReminders.isEmpty())
    }

    @Test
    fun `a failed saved list in a saved events only sync keeps the reminders and reports the leg`() = runTest {
        val state = MemoryState()
        runner(FakeRavelry(groups = 1), state).sync(SYNC_NOW, SYNC_ZONE, savedEventsOnly = true)
        val scheduled = state.state!!.scheduledReminders

        val failing = FakeRavelry(groups = 1, failSavedList = true)
        val plan = runner(failing, state).sync(SYNC_NOW, SYNC_ZONE, savedEventsOnly = true)

        assertEquals(setOf(SyncLeg.SAVED_EVENTS), plan.failedLegs)
        assertTrue(plan.remindersToCancel.isEmpty())
        assertEquals(scheduled, state.state!!.scheduledReminders)
    }

    @Test
    fun `a full sync after a saved events only first sync announces no existing event`() = runTest {
        val state = MemoryState()
        val ravelry = FakeRavelry(groups = 2)
        runner(ravelry, state).sync(SYNC_NOW, SYNC_ZONE, savedEventsOnly = true)
        assertTrue(state.state!!.knownEvents.isEmpty())

        val full = FakeRavelry(groups = 2, withContent = true)
        val plan = runner(full, state).sync(SYNC_NOW, SYNC_ZONE)

        // The groups list upcoming events, yet the seeding is silent.
        assertTrue(plan.newEventNotifications.isEmpty())
        assertTrue(state.state!!.knownEvents.keys.containsAll(listOf("event-of-g1", "event-of-g2")))
    }

    @Test
    fun `runNotificationSync passes the saved events only mode to the runner`() = runTest {
        val files = mutableMapOf(
            StoreNames.ACCOUNT_SETTINGS to FakeKeyValueStore(mapOf("active_account" to "1", "migrated" to "1")),
        )
        val ravelry = FakeRavelry(groups = 15)
        val outcome = runNotificationSync(
            tokenStorage = FakeFeedTokenStorage(),
            clientId = "id",
            clientSecret = "secret",
            storage = { NotificationSyncStorage { name -> files.getOrPut(name) { FakeKeyValueStore() } } },
            messagesEnabled = false,
            now = SYNC_NOW,
            timeZone = SYNC_ZONE,
            httpClient = ravelry.client(),
            savedEventsOnly = true,
            apply = {},
        )
        assertIs<NotificationSyncOutcome.Synced>(outcome)
        // The user of the token, the saved list and its one event page: no group request.
        assertEquals(3, ravelry.size)
        assertEquals(0, ravelry.memberships + ravelry.searches + ravelry.groupPages)
    }
}
