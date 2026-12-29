package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.notifications.DeepLink
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DeepLinkRouterTest {

    private fun feed(
        loaded: Boolean = true,
        myPosts: Boolean = false,
        selected: Long? = null,
        groups: Set<Long> = setOf(1L, 2L),
    ) = DeepLinkFeedSnapshot(loaded, myPosts, selected?.let(::GroupId), groups.map(::GroupId).toSet())

    private fun route(link: DeepLink, feed: DeepLinkFeedSnapshot = feed(), messages: Boolean = true) =
        routeDeepLink(link, feed, messages)

    // --- MyPosts and Topic -------------------------------------------------------------

    @Test
    fun `my posts waits while the feed is not loaded`() {
        val plan = route(DeepLink.MyPosts, feed(loaded = false))
        assertFalse(plan.consume)
        assertFalse(plan.clearNavigation)
        assertEquals(DeepLinkFeedAction.None, plan.feedAction)
    }

    @Test
    fun `my posts switches to the feed and persists it when loaded`() {
        val plan = route(DeepLink.MyPosts)
        assertTrue(plan.consume)
        assertTrue(plan.clearNavigation)
        assertEquals(DeepLinkFeedAction.SelectMyPosts, plan.feedAction)
        assertTrue(plan.refreshDrawerUnread)
        assertEquals(LastDestination.MyPosts, plan.persisted)
        assertNull(plan.parkTopicId)
    }

    @Test
    fun `my posts refreshes without persisting when already showing`() {
        // #465: the refresh leg saves nothing, the select leg saves My Posts.
        val plan = route(DeepLink.MyPosts, feed(myPosts = true))
        assertEquals(DeepLinkFeedAction.RefreshMyPosts, plan.feedAction)
        assertNull(plan.persisted)
        assertTrue(plan.refreshDrawerUnread)
    }

    @Test
    fun `topic waits while the feed is not loaded and parks nothing`() {
        val plan = route(DeepLink.Topic(TopicId(7L)), feed(loaded = false, myPosts = true))
        assertFalse(plan.consume)
        assertNull(plan.parkTopicId)
        assertFalse(plan.clearNavigation)
    }

    @Test
    fun `topic selects my posts and parks the id when loaded`() {
        val plan = route(DeepLink.Topic(TopicId(7L)))
        assertTrue(plan.consume)
        assertTrue(plan.clearNavigation)
        assertEquals(DeepLinkFeedAction.SelectMyPosts, plan.feedAction)
        assertEquals(TopicId(7L), plan.parkTopicId)
        assertEquals(LastDestination.MyPosts, plan.persisted)
    }

    @Test
    fun `topic refreshes my posts when already showing and still parks the id`() {
        val plan = route(DeepLink.Topic(TopicId(7L)), feed(myPosts = true))
        assertEquals(DeepLinkFeedAction.RefreshMyPosts, plan.feedAction)
        assertEquals(TopicId(7L), plan.parkTopicId)
        assertNull(plan.persisted)
    }

    // --- Event -------------------------------------------------------------------------

    @Test
    fun `event acts at once even when the feed is not loaded`() {
        val plan = route(DeepLink.Event("evt", GroupId(1L)), feed(loaded = false, groups = emptySet()))
        assertTrue(plan.consume)
        assertTrue(plan.clearNavigation)
        assertEquals("evt", plan.openEventPermalink)
        assertNull(plan.eventsGroupId)
        assertEquals("evt" to GroupId(1L), plan.parkEventGroup)
        assertNull(plan.persisted)
        assertEquals(DeepLinkFeedAction.None, plan.feedAction)
    }

    @Test
    fun `event with a loaded group sets the events list and parks nothing`() {
        val plan = route(DeepLink.Event("evt", GroupId(2L)))
        assertEquals(GroupId(2L), plan.eventsGroupId)
        assertNull(plan.parkEventGroup)
    }

    @Test
    fun `event with a group the user has left parks it for the resolver`() {
        val plan = route(DeepLink.Event("evt", GroupId(99L)))
        assertNull(plan.eventsGroupId)
        assertEquals("evt" to GroupId(99L), plan.parkEventGroup)
    }

    @Test
    fun `event without a group neither sets nor parks one`() {
        val plan = route(DeepLink.Event("evt", null))
        assertNull(plan.eventsGroupId)
        assertNull(plan.parkEventGroup)
        assertEquals("evt", plan.openEventPermalink)
    }

    // --- Group -------------------------------------------------------------------------

    @Test
    fun `group waits while the feed is not loaded`() {
        val plan = route(DeepLink.Group(GroupId(1L)), feed(loaded = false))
        assertFalse(plan.consume)
        assertFalse(plan.clearNavigation)
    }

    @Test
    fun `group selects a joined group and persists it`() {
        val plan = route(DeepLink.Group(GroupId(1L)), feed(selected = 2L))
        assertEquals(DeepLinkFeedAction.SelectGroup(GroupId(1L)), plan.feedAction)
        assertEquals(LastDestination.Group(GroupId(1L)), plan.persisted)
        assertTrue(plan.refreshDrawerUnread)
        assertTrue(plan.clearNavigation)
    }

    @Test
    fun `group refreshes without persisting when already the filter`() {
        val plan = route(DeepLink.Group(GroupId(1L)), feed(selected = 1L))
        assertEquals(DeepLinkFeedAction.RefreshGroup, plan.feedAction)
        assertNull(plan.persisted)
        assertTrue(plan.refreshDrawerUnread)
    }

    @Test
    fun `chat waits while the feed is not loaded`() {
        val plan = route(DeepLink.Chat(5L, GroupId(1L)), feed(loaded = false))
        assertFalse(plan.consume)
        assertNull(plan.openChat)
    }

    @Test
    fun `chat of a joined group opens the room and leaves the feed alone`() {
        val plan = route(DeepLink.Chat(5L, GroupId(1L)))
        assertTrue(plan.consume)
        assertTrue(plan.clearNavigation)
        assertEquals(5L to GroupId(1L), plan.openChat)
        assertEquals(DeepLinkFeedAction.None, plan.feedAction)
        assertNull(plan.persisted)
    }

    @Test
    fun `chat of a group the user has left opens nothing`() {
        val plan = route(DeepLink.Chat(5L, GroupId(99L)))
        assertTrue(plan.consume)
        assertTrue(plan.groupNotJoined)
        assertTrue(plan.clearNavigation)
        assertNull(plan.openChat)
    }

    @Test
    fun `group the user has left clears navigation and does nothing else`() {
        val plan = route(DeepLink.Group(GroupId(99L)))
        assertTrue(plan.consume)
        assertTrue(plan.clearNavigation)
        assertTrue(plan.groupNotJoined)
        assertEquals(DeepLinkFeedAction.None, plan.feedAction)
        assertFalse(plan.refreshDrawerUnread)
        assertNull(plan.persisted)
    }

    // --- Message and Messages ------------------------------------------------------------

    @Test
    fun `message links act at once and open messages without persisting`() {
        // #465: Messages is saved only by the drawer tap, never by a deep link.
        for (link in listOf(DeepLink.Message(1L, 2L), DeepLink.Messages)) {
            val plan = route(link, feed(loaded = false))
            assertTrue(plan.consume)
            assertTrue(plan.clearNavigation)
            assertTrue(plan.showMessages)
            assertNull(plan.persisted)
        }
    }

    @Test
    fun `message link names the conversation to open and messages link does not`() {
        assertEquals(1L to 2L, route(DeepLink.Message(1L, 2L)).openMessage)
        assertNull(route(DeepLink.Messages).openMessage)
    }

    @Test
    fun `message link opens no conversation when messages are disabled`() {
        assertNull(route(DeepLink.Message(1L, 2L), messages = false).openMessage)
    }

    @Test
    fun `message links are consumed and do nothing when messages are disabled`() {
        for (link in listOf(DeepLink.Message(1L, 2L), DeepLink.Messages)) {
            val plan = route(link, messages = false)
            assertEquals(DeepLinkPlan(consume = true), plan)
        }
    }

    @Test
    fun `message links ignore the feed state`() {
        val loaded = route(DeepLink.Messages, feed(loaded = true, myPosts = true, selected = 1L))
        val loading = route(DeepLink.Messages, feed(loaded = false))
        assertEquals(loaded, loading)
    }

    // --- Parked topic resolver (#631 round 2) --------------------------------------------

    @Test
    fun `parked topic waits while there is no snapshot`() {
        assertEquals(ParkedTopicStep.Wait, resolveParkedTopic(TopicId(7L), false, false, false, emptyList()))
    }

    @Test
    fun `parked topic is dropped when the feed moved off my posts`() {
        assertEquals(ParkedTopicStep.Drop, resolveParkedTopic(TopicId(7L), true, false, true, listOf(TopicId(7L))))
    }

    @Test
    fun `parked topic waits while my posts is empty and still refreshing`() {
        assertEquals(ParkedTopicStep.Wait, resolveParkedTopic(TopicId(7L), true, true, false, emptyList()))
    }

    @Test
    fun `parked topic opens when it is on the page`() {
        assertEquals(ParkedTopicStep.Open, resolveParkedTopic(TopicId(7L), true, true, true, listOf(TopicId(5L), TopicId(7L))))
    }

    @Test
    fun `parked topic opens from a refreshing snapshot`() {
        assertEquals(ParkedTopicStep.Open, resolveParkedTopic(TopicId(7L), true, true, false, listOf(TopicId(7L))))
    }

    @Test
    fun `parked topic that is missing from a loaded page is released`() {
        assertEquals(ParkedTopicStep.NotFound, resolveParkedTopic(TopicId(7L), true, true, true, listOf(TopicId(5L))))
    }

    @Test
    fun `parked topic on an empty loaded page is released`() {
        assertEquals(ParkedTopicStep.NotFound, resolveParkedTopic(TopicId(7L), true, true, true, emptyList()))
    }

    // --- Parked event group resolver -----------------------------------------------------

    @Test
    fun `parked event group waits until groups load`() {
        assertEquals(ParkedEventGroupStep.Wait, resolveParkedEventGroup("evt", false, "evt"))
    }

    @Test
    fun `parked event group is dropped once the user left the event`() {
        assertEquals(ParkedEventGroupStep.Drop, resolveParkedEventGroup("evt", true, null))
        assertEquals(ParkedEventGroupStep.Drop, resolveParkedEventGroup("evt", true, "other"))
    }

    @Test
    fun `parked event group applies while the event is still open`() {
        assertEquals(ParkedEventGroupStep.Apply, resolveParkedEventGroup("evt", true, "evt"))
    }

    // --- Parked topic then event ---------------------------------------------------------

    @Test
    fun `an event link after a parked topic plans a clear so the parked topic cannot cover it`() {
        // #631 round 2: the topic early return sits above the event one. The screen
        // clears the park whenever a plan has clearNavigation, and the event plan parks
        // no topic, so only the event survives.
        val first = route(DeepLink.Topic(TopicId(7L)), feed(loaded = true))
        assertEquals(TopicId(7L), first.parkTopicId)
        val second = route(DeepLink.Event("evt", GroupId(1L)), feed(loaded = true, myPosts = true))
        assertTrue(second.clearNavigation)
        assertNull(second.parkTopicId)
        assertEquals("evt", second.openEventPermalink)
    }
}
