package com.myhobbyislearning.fibersocial.notifications

import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.feed.FakeFeedTokenStorage
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.storage.FakeKeyValueStore
import com.myhobbyislearning.fibersocial.testing.inlineMockEngine
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.respond
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.ktor.serialization.kotlinx.json.json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.Json

/**
 * One failing page in one leg of the background sync must not stop the other legs, and
 * the failed leg must keep its saved baseline (issue #566).
 */
class SyncLegIsolationTest {
    private val now = Instant.parse("2026-07-03T12:00:00Z")
    private val zone = TimeZone.of("America/Los_Angeles")

    /** What the fake Ravelry serves; each field makes one page fail. */
    private class Site(
        var topicPosts: Int = 3,
        var groupEventsStatus: HttpStatusCode = HttpStatusCode.OK,
        var savedEventStatus: HttpStatusCode = HttpStatusCode.OK,
        var membershipsStatus: HttpStatusCode = HttpStatusCode.OK,
        var currentUserThrows: Throwable? = null,
        var inbox: String = "",
        var myTopicsStatus: HttpStatusCode = HttpStatusCode.OK,
        var myTopicsThrows: Throwable? = null,
        var newGroupEvent: Boolean = false,
        // A second group ("Spare Yarn Club", id 2), listed in the memberships page.
        var secondGroup: Boolean = false,
        var secondGroupStatus: HttpStatusCode = HttpStatusCode.OK,
        // The forum topics page of the second group (the group posts leg).
        var secondGroupTopicsStatus: HttpStatusCode = HttpStatusCode.OK,
        var secondGroupEvents: List<String> = listOf("spare-event"),
        // True: the group search finds nothing for the second group (incomplete membership list).
        var secondGroupLookupFails: Boolean = false,
        // True: the group search finds nothing for the first group (id 1).
        var firstGroupLookupFails: Boolean = false,
    )

    private fun client(site: Site): RavelryApiClient {
        val engine = inlineMockEngine { request ->
            val path = request.url.encodedPath
            fun ok(body: String, type: ContentType, status: HttpStatusCode = HttpStatusCode.OK) =
                respond(body, status, headersOf("Content-Type", type.toString()))
            when {
                path.contains("filtered_topics") -> {
                    site.myTopicsThrows?.let { throw it }
                    ok(
                        """{"topics":[{"id":500,"title":"Cast-on question","forum_id":9,"forum_posts_count":${site.topicPosts},"last_read":3}]}""",
                        ContentType.Application.Json,
                        site.myTopicsStatus,
                    )
                }
                path == "/forums/10/topics.json" -> ok(
                    """{"topics":[]}""",
                    ContentType.Application.Json,
                    site.secondGroupTopicsStatus,
                )
                path.contains("/messages/list") -> ok("""{"messages":[${site.inbox}]}""", ContentType.Application.Json)
                path.contains("current_user") -> {
                    site.currentUserThrows?.let { throw it }
                    ok("""{"user":{"username":"yarnie"}}""", ContentType.Application.Json)
                }
                path.contains("memberships") -> ok(
                    """<a href="https://www.ravelry.com/groups/example-fiber-circle-2">K</a>""" +
                        if (site.secondGroup) """<a href="https://www.ravelry.com/groups/spare-yarn-club">S</a>""" else "",
                    ContentType.Text.Html,
                    site.membershipsStatus,
                )
                path.contains("groups/search") && request.url.parameters["query"].orEmpty().contains("spare") -> ok(
                    if (site.secondGroupLookupFails) {
                        """{"groups":[]}"""
                    } else {
                        """{"groups":[{"id":2,"name":"Spare Yarn Club","permalink":"spare-yarn-club","forum_id":10}]}"""
                    },
                    ContentType.Application.Json,
                )
                path.contains("groups/search") -> ok(
                    if (site.firstGroupLookupFails) {
                        """{"groups":[]}"""
                    } else {
                        """{"groups":[{"id":1,"name":"Example Fiber Circle","permalink":"example-fiber-circle-2","forum_id":9}]}"""
                    },
                    ContentType.Application.Json,
                )
                path.endsWith("/events/saved") -> ok(
                    """<div class="event_list"><div class="month">July 2026</div>
                       <div class="event"><div class="date"><div class="day">5th</div></div>
                       <div class="details"><a href="https://www.ravelry.com/events/sunday-circle" class="title">Sunday Circle</a></div>
                       </div></div>""",
                    ContentType.Text.Html,
                )
                path.contains("/events/sunday-circle") -> ok(
                    """<div class="page_title">Sunday Circle</div>
                       <div class="event__detail"><div class="event__dates">July  5, 2026 @  1:00 PM</div></div>""",
                    ContentType.Text.Html,
                    site.savedEventStatus,
                )
                path.contains("/groups/spare-yarn-club") -> ok(
                    """<div id="upcoming_events">""" + site.secondGroupEvents.joinToString("") {
                        """<div class="event">
                           <div class="what"><a href="https://www.ravelry.com/events/$it">Spare $it</a></div>
                           <div class="when">July  9, 2026 @  1:00 PM</div>
                           <div class="who"><a href="https://www.ravelry.com/events/$it/people">1 person</a></div>
                           </div>"""
                    } + "</div>",
                    ContentType.Text.Html,
                    site.secondGroupStatus,
                )
                path.contains("/groups/") -> {
                    val extra = if (site.newGroupEvent) {
                        """<div class="event">
                           <div class="what"><a href="https://www.ravelry.com/events/fresh-event">Fresh Event</a></div>
                           <div class="when">July  9, 2026 @  1:00 PM</div>
                           <div class="who"><a href="https://www.ravelry.com/events/fresh-event/people">1 person</a></div>
                           </div>"""
                    } else {
                        ""
                    }
                    ok(
                        """<div id="upcoming_events"><div class="event">
                           <div class="what"><a href="https://www.ravelry.com/events/sunday-circle">Sunday Circle</a></div>
                           <div class="when">July  5, 2026 @  1:00 PM</div>
                           <div class="who"><a href="https://www.ravelry.com/events/sunday-circle/people">1 person</a></div>
                           </div>$extra</div>""",
                        ContentType.Text.Html,
                        site.groupEventsStatus,
                    )
                }
                else -> error("Unexpected path: $path")
            }
        }
        return RavelryApiClient(
            HttpClient(engine) { install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) } },
            FakeFeedTokenStorage(),
        )
    }

    private class Store : NotificationStateStore {
        var state: NotificationState? = null
        override suspend fun load() = state
        override suspend fun save(state: NotificationState) {
            this.state = state
        }
    }

    private class Settings : NotificationSettingsStore {
        override suspend fun load() = NotificationSettings()
        override suspend fun save(settings: NotificationSettings) = Unit
    }

    /** A healthy first sync, which seeds the saved state. */
    private suspend fun seeded(): Pair<Store, NotificationState> {
        val store = Store()
        NotificationSyncRunner(client(Site()), store, Settings(), messagesEnabled = true).sync(now, zone)
        return store to store.state!!
    }

    private suspend fun secondSync(store: Store, site: Site): NotificationSyncPlan =
        NotificationSyncRunner(client(site), store, Settings(), messagesEnabled = true).sync(now, zone)

    @Test
    fun `control - a healthy second sync notifies the reply and fails no leg`() = runTest {
        val (store, _) = seeded()
        val plan = secondSync(store, Site(topicPosts = 5))
        assertEquals(1, plan.newReplyNotifications.size)
        assertTrue(plan.failedLegs.isEmpty())
    }

    @Test
    fun `a group events page 403 still notifies the reply and keeps the known events`() = runTest {
        val (store, seed) = seeded()
        val plan = secondSync(store, Site(topicPosts = 5, groupEventsStatus = HttpStatusCode.Forbidden))
        assertEquals(1, plan.newReplyNotifications.size)
        assertEquals(setOf(SyncLeg.GROUP_EVENTS), plan.failedLegs)
        assertEquals(seed.knownEvents.keys, plan.newState.knownEvents.keys)
        // The group page works again: the event it always listed is not announced as new.
        val healed = secondSync(store, Site(topicPosts = 5))
        assertTrue(healed.newEventNotifications.isEmpty())
    }

    @Test
    fun `a group whose events page failed keeps its mark and its known events through a full cycle`() = runTest {
        val store = Store()
        val subscribed = KeyValueSubscribedGroupsStore(FakeKeyValueStore())
        subscribed.setSubscribed(GroupId(2), true)
        fun runner(site: Site) = NotificationSyncRunner(
            client(site), store, Settings(), messagesEnabled = true, subscribedGroupsStore = subscribed,
        )
        runner(Site(secondGroup = true)).sync(now, zone)
        val seed = store.state!!
        assertTrue("spare-event" in seed.knownEvents)
        val mark = KnownGroupPosts(latestActivityMs = 4L, lastSeenMs = now.toEpochMilliseconds())
        store.state = seed.copy(knownGroups = seed.knownGroups + (GroupId(2) to mark))

        val plan = runner(
            Site(
                secondGroup = true,
                secondGroupStatus = HttpStatusCode.Forbidden,
                secondGroupTopicsStatus = HttpStatusCode.Forbidden,
            ),
        ).sync(now, zone)

        assertEquals(setOf(SyncLeg.GROUP_EVENTS, SyncLeg.GROUP_POSTS), plan.failedLegs)
        assertEquals(seed.knownEvents["spare-event"], plan.newState.knownEvents["spare-event"])
        assertEquals(mark, plan.newState.knownGroups[GroupId(2)])
        // The pages work again: nothing is announced as new.
        val healed = runner(Site(secondGroup = true)).sync(now, zone)
        assertTrue(healed.newEventNotifications.isEmpty())
        assertTrue(healed.newGroupPostsNotifications.isEmpty())
    }

    @Test
    fun `a dead saved event still notifies the reply and keeps its reminders`() = runTest {
        val (store, seed) = seeded()
        assertTrue(seed.scheduledReminders.isNotEmpty())
        val plan = secondSync(store, Site(topicPosts = 5, savedEventStatus = HttpStatusCode.NotFound))
        assertEquals(1, plan.newReplyNotifications.size)
        assertEquals(setOf(SyncLeg.SAVED_EVENTS), plan.failedLegs)
        assertEquals(seed.scheduledReminders, plan.newState.scheduledReminders)
        assertTrue(plan.remindersToCancel.isEmpty())
    }

    @Test
    fun `a failed memberships scrape still notifies the reply and keeps the other baselines`() = runTest {
        val (store, seed) = seeded()
        val plan = secondSync(
            store,
            Site(topicPosts = 5, membershipsStatus = HttpStatusCode.InternalServerError, newGroupEvent = true),
        )
        assertEquals(1, plan.newReplyNotifications.size)
        assertTrue(SyncLeg.MEMBERSHIPS in plan.failedLegs)
        assertEquals(seed.knownEvents, plan.newState.knownEvents)
        assertEquals(seed.knownGroups, plan.newState.knownGroups)
        assertEquals(seed.knownMessages, plan.newState.knownMessages)
        assertTrue(plan.newEventNotifications.isEmpty())
    }

    private val newMessage = """{"id":2,"subject":"Hi","read_message":false,"sender":{"username":"bob"}}"""

    @Test
    fun `a failed memberships scrape does not stop the messages leg`() = runTest {
        val (store, seed) = seeded()
        store.state = seed.copy(knownMessages = KnownMessages(newestMessageId = 1, lastSeenMs = now.toEpochMilliseconds()))
        val plan = secondSync(
            store,
            Site(membershipsStatus = HttpStatusCode.InternalServerError, inbox = newMessage),
        )
        assertTrue(SyncLeg.MESSAGES !in plan.failedLegs)
        assertEquals(listOf(2L), plan.newMessageNotifications.map { it.messageId })
    }

    @Test
    fun `a failed current user call still notifies the reply and keeps the other baselines`() = runTest {
        val (store, seed) = seeded()
        val mark = KnownMessages(newestMessageId = 1, lastSeenMs = now.toEpochMilliseconds())
        store.state = seed.copy(knownMessages = mark)
        val plan = secondSync(
            store,
            Site(
                topicPosts = 5,
                currentUserThrows = RuntimeException("network unreachable"),
                newGroupEvent = true,
                inbox = newMessage,
            ),
        )
        assertEquals(1, plan.newReplyNotifications.size)
        assertEquals(setOf(SyncLeg.CURRENT_USER), plan.failedLegs)
        assertEquals(seed.knownEvents, plan.newState.knownEvents)
        assertEquals(seed.knownGroups, plan.newState.knownGroups)
        assertEquals(mark, plan.newState.knownMessages)
        assertTrue(plan.newEventNotifications.isEmpty())
        assertTrue(plan.newMessageNotifications.isEmpty())
        // The user call works again: the events and messages legs resume from their baselines.
        val healed = secondSync(store, Site(topicPosts = 5, newGroupEvent = true, inbox = newMessage))
        assertEquals(listOf("fresh-event"), healed.newEventNotifications.map { it.eventPermalink })
        assertEquals(listOf(2L), healed.newMessageNotifications.map { it.messageId })
    }

    @Test
    fun `a failed group page during the seeding sync does not announce its events later`() = runTest {
        val store = Store()
        val first = NotificationSyncRunner(client(Site(groupEventsStatus = HttpStatusCode.ServiceUnavailable)), store, Settings(), messagesEnabled = true)
            .sync(now, zone)
        assertEquals(setOf(SyncLeg.GROUP_EVENTS), first.failedLegs)
        assertTrue(store.state!!.knownEvents.isEmpty())
        // The page works again: this is the seeding cycle, so nothing is announced.
        val healed = secondSync(store, Site())
        assertTrue(healed.newEventNotifications.isEmpty())
        assertEquals(setOf("sunday-circle"), healed.newState.knownEvents.keys)
    }

    @Test
    fun `a group page that always fails with 403 does not block the seed`() = runTest {
        val store = Store()
        val site = { Site(secondGroup = true, secondGroupStatus = HttpStatusCode.Forbidden) }
        val first = NotificationSyncRunner(client(site()), store, Settings(), messagesEnabled = true).sync(now, zone)
        assertEquals(setOf("sunday-circle"), store.state!!.knownEvents.keys)
        assertEquals(setOf(GroupId(2L)), store.state!!.unseededEventGroups)
        assertTrue(first.newEventNotifications.isEmpty())
        // A new event in the healthy group notifies although group 2 still fails.
        val next = secondSync(store, site().apply { newGroupEvent = true })
        assertEquals(listOf("fresh-event"), next.newEventNotifications.map { it.eventPermalink })
        assertEquals(setOf(GroupId(2L)), next.newState.unseededEventGroups)
    }

    @Test
    fun `a group that succeeds after the seed is seeded without notifying its old events`() = runTest {
        val store = Store()
        NotificationSyncRunner(client(Site(secondGroup = true, secondGroupStatus = HttpStatusCode.Forbidden)), store, Settings(), messagesEnabled = true)
            .sync(now, zone)
        val healed = secondSync(store, Site(secondGroup = true, secondGroupEvents = listOf("spare-event")))
        assertTrue(healed.newEventNotifications.isEmpty())
        assertTrue("spare-event" in healed.newState.knownEvents)
        assertTrue(healed.newState.unseededEventGroups.isEmpty())
        // From now on a new event in that group notifies.
        val later = secondSync(store, Site(secondGroup = true, secondGroupEvents = listOf("spare-event", "spare-new")))
        assertEquals(listOf("spare-new"), later.newEventNotifications.map { it.eventPermalink })
    }

    @Test
    fun `a seed cycle where every group fails records all of them and notifies nothing`() = runTest {
        val store = Store()
        val site = { Site(groupEventsStatus = HttpStatusCode.Forbidden, secondGroup = true, secondGroupStatus = HttpStatusCode.Forbidden) }
        val first = NotificationSyncRunner(client(site()), store, Settings(), messagesEnabled = true).sync(now, zone)
        assertTrue(first.newEventNotifications.isEmpty())
        assertEquals(setOf(GroupId(1L), GroupId(2L)), store.state!!.unseededEventGroups)
        // Both pages work again: they are folded in silently.
        val healed = secondSync(store, Site(secondGroup = true))
        assertTrue(healed.newEventNotifications.isEmpty())
        assertTrue(healed.newState.unseededEventGroups.isEmpty())
        assertEquals(setOf("sunday-circle", "spare-event"), healed.newState.knownEvents.keys)
    }

    @Test
    fun `an unseeded group that loads during an incomplete memberships cycle notifies its next new event`() = runTest {
        val store = Store()
        NotificationSyncRunner(client(Site(secondGroup = true, secondGroupStatus = HttpStatusCode.Forbidden)), store, Settings(), messagesEnabled = true)
            .sync(now, zone)
        assertEquals(setOf(GroupId(2L)), store.state!!.unseededEventGroups)
        // Group 1 cannot be looked up this cycle, so the list is partial. Group 2 loads.
        val partial = secondSync(store, Site(secondGroup = true, firstGroupLookupFails = true))
        assertTrue(partial.newEventNotifications.isEmpty())
        assertTrue("spare-event" in partial.newState.knownEvents)
        assertTrue(partial.newState.unseededEventGroups.isEmpty())
        val later = secondSync(store, Site(secondGroup = true, secondGroupEvents = listOf("spare-event", "spare-new")))
        assertEquals(listOf("spare-new"), later.newEventNotifications.map { it.eventPermalink })
    }

    @Test
    fun `a group the user has left is dropped from the unseeded set on a complete cycle`() = runTest {
        val store = Store()
        NotificationSyncRunner(client(Site(secondGroup = true, secondGroupStatus = HttpStatusCode.Forbidden)), store, Settings(), messagesEnabled = true)
            .sync(now, zone)
        assertEquals(setOf(GroupId(2L)), store.state!!.unseededEventGroups)
        val left = secondSync(store, Site())
        assertTrue(left.newState.unseededEventGroups.isEmpty())
    }

    @Test
    fun `an incomplete memberships list saves no seed that cycle`() = runTest {
        val store = Store()
        val first = NotificationSyncRunner(client(Site(secondGroup = true, secondGroupLookupFails = true)), store, Settings(), messagesEnabled = true)
            .sync(now, zone)
        assertTrue(first.newEventNotifications.isEmpty())
        assertTrue(store.state!!.knownEvents.isEmpty())
        // The list is complete next cycle: seeds silently with both groups.
        val healed = secondSync(store, Site(secondGroup = true))
        assertTrue(healed.newEventNotifications.isEmpty())
        assertEquals(setOf("sunday-circle", "spare-event"), healed.newState.knownEvents.keys)
    }

    @Test
    fun `a failed my-topics call keeps the topic baseline and leaves the other legs working`() = runTest {
        val (store, seed) = seeded()
        val plan = secondSync(
            store,
            Site(topicPosts = 5, myTopicsThrows = RuntimeException("network unreachable"), newGroupEvent = true),
        )
        assertTrue(plan.newReplyNotifications.isEmpty())
        assertEquals(setOf(SyncLeg.MY_TOPICS), plan.failedLegs)
        assertEquals(seed.knownTopics, plan.newState.knownTopics)
        assertEquals(listOf("fresh-event"), plan.newEventNotifications.map { it.eventPermalink })
        // The topic page works again: the replies that arrived meanwhile are announced.
        val healed = secondSync(store, Site(topicPosts = 5))
        assertEquals(1, healed.newReplyNotifications.size)
    }

    @Test
    fun `an HTTP 500 on the my-topics call stays in that leg and does not log the user out`() = runTest {
        val (store, seed) = seeded()
        val plan = secondSync(
            store,
            Site(topicPosts = 5, myTopicsStatus = HttpStatusCode.InternalServerError, newGroupEvent = true),
        )
        assertEquals(setOf(SyncLeg.MY_TOPICS), plan.failedLegs)
        assertEquals(seed.knownTopics, plan.newState.knownTopics)
        assertEquals(listOf("fresh-event"), plan.newEventNotifications.map { it.eventPermalink })
    }

    @Test
    fun `session expiry still ends the whole sync`() = runTest {
        val (store, seed) = seeded()
        assertFailsWith<SessionExpiredException> {
            secondSync(store, Site(topicPosts = 5, myTopicsStatus = HttpStatusCode.Unauthorized))
        }
        assertEquals(seed, store.state)
    }

    @Test
    fun `cancellation still propagates`() = runTest {
        val (store, seed) = seeded()
        assertFailsWith<CancellationException> {
            secondSync(store, Site(myTopicsThrows = CancellationException("cancelled")))
        }
        assertEquals(seed, store.state)
    }
}
