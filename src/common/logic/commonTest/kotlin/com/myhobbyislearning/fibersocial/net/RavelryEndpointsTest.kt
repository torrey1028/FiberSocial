package com.myhobbyislearning.fibersocial.net

import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.models.TopicId
import com.myhobbyislearning.fibersocial.feed.models.Username
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Pins every path to the literal the calls used before they moved into [RavelryEndpoints].
 * The expected strings are written out in full on purpose: do not build them from the
 * constants under test.
 */
class RavelryEndpointsTest {

    @Test
    fun `json api paths are unchanged`() {
        assertEquals("/current_user.json", RavelryEndpoints.CURRENT_USER)
        assertEquals("/search.json", RavelryEndpoints.SEARCH)
        assertEquals("/people/yarnie.json", RavelryEndpoints.person(Username("yarnie")))
        assertEquals("/groups/search.json", RavelryEndpoints.GROUPS_SEARCH)

        assertEquals("/forums/7/topics.json", RavelryEndpoints.forumTopics(ForumId(7)))
        assertEquals("/forums/filtered_topics.json", RavelryEndpoints.FORUMS_FILTERED_TOPICS)
        assertEquals("/topics/12.json", RavelryEndpoints.topic(TopicId(12)))
        assertEquals("/topics/12/posts.json", RavelryEndpoints.topicPosts(TopicId(12)))
        assertEquals("/topics/12/reply.json", RavelryEndpoints.topicReply(TopicId(12)))
        assertEquals("/topics/12/read.json", RavelryEndpoints.topicRead(TopicId(12)))
        assertEquals("/topics/create.json", RavelryEndpoints.TOPICS_CREATE)
        assertEquals("/forum_posts/34.json", RavelryEndpoints.forumPost(34))
        assertEquals("/forum_posts/34/vote.json", RavelryEndpoints.forumPostVote(34))

        assertEquals("/messages/list.json", RavelryEndpoints.MESSAGES_LIST)
        assertEquals("/messages/create.json", RavelryEndpoints.MESSAGES_CREATE)
        assertEquals("/messages/56.json", RavelryEndpoints.message(56))
        assertEquals("/messages/56/mark_read.json", RavelryEndpoints.messageMarkRead(56))
        assertEquals("/messages/56/reply.json", RavelryEndpoints.messageReply(56))
        assertEquals("/messages/56/mark_unread.json", RavelryEndpoints.messageMarkUnread(56))
        assertEquals("/messages/56/archive.json", RavelryEndpoints.messageArchive(56))
        assertEquals("/messages/56/unarchive.json", RavelryEndpoints.messageUnarchive(56))

        assertEquals("/projects/yarnie/list.json", RavelryEndpoints.projectList(Username("yarnie")))
        assertEquals("/projects/yarnie/socks.json", RavelryEndpoints.project(Username("yarnie"), "socks"))
        assertEquals("/projects/yarnie/78/comments.json", RavelryEndpoints.projectComments(Username("yarnie"), 78))
        assertEquals("/comments/create.json", RavelryEndpoints.COMMENTS_CREATE)
        assertEquals("/comments/90.json", RavelryEndpoints.comment(90))
        assertEquals("/patterns/11.json", RavelryEndpoints.pattern(11))

        assertEquals("/upload/request_token.json", RavelryEndpoints.UPLOAD_REQUEST_TOKEN)
        assertEquals("/upload/image.json", RavelryEndpoints.UPLOAD_IMAGE)
        assertEquals("/extras/create_attachment.json", RavelryEndpoints.EXTRAS_CREATE_ATTACHMENT)
    }

    @Test
    fun `website urls are unchanged`() {
        assertEquals(
            "https://www.ravelry.com/people/yarnie/groups/memberships",
            RavelryEndpoints.userGroupMemberships(Username("yarnie")),
        )
        assertEquals("https://www.ravelry.com/groups/knit-club", RavelryEndpoints.groupPage("knit-club"))
        assertEquals(
            "https://www.ravelry.com/groups/browse/activity/knit-club?page=2&type=1&type=2",
            RavelryEndpoints.groupActivity("knit-club", 2, "type=1&type=2"),
        )
        assertEquals(
            "https://www.ravelry.com/groups/knit-club/join",
            RavelryEndpoints.groupMembership("knit-club", "join"),
        )
        assertEquals(
            "https://www.ravelry.com/groups/knit-club/leave",
            RavelryEndpoints.groupMembership("knit-club", "leave"),
        )

        assertEquals("https://www.ravelry.com/events", RavelryEndpoints.EVENTS)
        assertEquals("https://www.ravelry.com/events/saved", RavelryEndpoints.EVENTS_SAVED)
        assertEquals("https://www.ravelry.com/events/new", RavelryEndpoints.EVENTS_NEW)
        assertEquals("https://www.ravelry.com/events/new?group=42", RavelryEndpoints.eventsNewForGroup(GroupId(42)))
        assertEquals("https://www.ravelry.com/events/sock-night", RavelryEndpoints.eventPage("sock-night"))
        assertEquals("https://www.ravelry.com/events/sock-night/people", RavelryEndpoints.eventPeople("sock-night"))
        assertEquals(
            "https://www.ravelry.com/events/sock-night/attend?attending=1",
            RavelryEndpoints.eventAttend("sock-night"),
        )
        assertEquals("https://www.ravelry.com/events/sock-night/unattend", RavelryEndpoints.eventUnattend("sock-night"))
        assertEquals("/events/sock-night", RavelryEndpoints.eventPath("sock-night"))
        assertEquals("https://www.ravelry.com/locations/states", RavelryEndpoints.LOCATIONS_STATES)

        assertEquals("https://www.ravelry.com/forum_posts/34", RavelryEndpoints.forumPostPage(34))
        assertEquals(
            "https://www.ravelry.com/forum_posts/34/prepare_flag",
            RavelryEndpoints.forumPostPrepareFlag(34),
        )
    }

    @Test
    fun `scrape guards are unchanged`() {
        assertEquals("/people/", RavelryEndpoints.PEOPLE_GUARD)
        assertEquals("/groups/", RavelryEndpoints.GROUPS_GUARD)
        assertEquals("/events/", RavelryEndpoints.EVENTS_GUARD)
        assertEquals("/events/saved", RavelryEndpoints.EVENTS_SAVED_GUARD)
        assertEquals("/events/new", RavelryEndpoints.EVENTS_NEW_GUARD)
        assertEquals("/forum_posts/", RavelryEndpoints.FORUM_POSTS_GUARD)
    }
}
