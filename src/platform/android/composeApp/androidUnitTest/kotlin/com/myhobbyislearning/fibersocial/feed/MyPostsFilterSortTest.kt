package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.feed.browse.MyPostsView
import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.forum.MyPostsSort
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** My Posts' sheet state: its options, its defaults and what a stored id means. */
class MyPostsFilterSortTest {
    private val groups = listOf(
        Group(id = GroupId(10), name = "KAL Hub", permalink = "kal-hub", forumId = ForumId(42)),
        Group(id = GroupId(11), name = "Moss Club", permalink = "moss-club", forumId = ForumId(44)),
    )

    @Test
    fun `the sheet lists three sorts two show choices and every group after all groups`() {
        val state = myPostsFilterSort(null, null, null, groups)

        assertEquals(
            listOf("Newest activity", "Newest started", "Oldest started"),
            state.sort!!.options.map { it.label },
        )
        assertEquals(listOf("All posts", "Unread only"), state.show!!.options.map { it.label })
        assertEquals(listOf("All groups", "KAL Hub", "Moss Club"), state.group!!.options.map { it.label })
        assertEquals(listOf("all", "42", "44"), state.group!!.options.map { it.id })
    }

    @Test
    fun `the defaults get no chip`() {
        val state = myPostsFilterSort(null, null, null, groups)

        assertEquals(emptyList(), state.activeChoices)
        assertEquals("Filter and sort. Tap to change.", state.description)
    }

    @Test
    fun `a user in no group gets no group section`() {
        assertNull(myPostsFilterSort(null, null, null, emptyList()).group)
    }

    @Test
    fun `a chosen group gets a chip with its name`() {
        val state = myPostsFilterSort(null, "44", null, groups)

        assertEquals(listOf("Moss Club"), state.activeChoices.map { it.option.label })
        assertEquals("Filter and sort: Moss Club. Tap to change.", state.description)
    }

    @Test
    fun `unread alone says unread only and carries no note`() {
        val state = myPostsFilterSort("unread", null, null, groups)

        assertEquals(listOf("Unread only"), state.activeChoices.map { it.option.label })
        assertNull(state.show!!.note)
    }

    @Test
    fun `unread with a group says it lists the unread topics of the group and the sheet explains`() {
        val state = myPostsFilterSort("unread", "42", null, groups)

        assertEquals(
            listOf("Unread topics in this group", "KAL Hub"),
            state.activeChoices.map { it.option.label },
        )
        assertEquals("Ravelry lists the unread topics of the group, not only the ones you posted in.", state.show!!.note)
    }

    @Test
    fun `a sort a show and a group are three chips in sheet order`() {
        val state = myPostsFilterSort("unread", "42", "started_oldest", groups)

        assertEquals(
            listOf("Oldest started", "Unread topics in this group", "KAL Hub"),
            state.activeChoices.map { it.option.label },
        )
    }

    @Test
    fun `a stored id that no option has counts as the default`() {
        val state = myPostsFilterSort("everything", "999", "by_colour", groups)

        assertEquals(emptyList(), state.activeChoices)
    }

    @Test
    fun `the empty words follow the view the list was built with`() {
        val group = ForumId(42)

        assertNull(myPostsEmptyMessage(MyPostsView.DEFAULT))
        assertNull(myPostsEmptyMessage(MyPostsView(sort = MyPostsSort.STARTED_NEWEST)))
        assertEquals("No unread topics", myPostsEmptyMessage(MyPostsView(unreadOnly = true)))
        assertEquals("You have no posts in this group", myPostsEmptyMessage(MyPostsView(forumId = group)))
        assertEquals(
            "No unread topics in this group",
            myPostsEmptyMessage(MyPostsView(unreadOnly = true, forumId = group)),
        )
    }
}
