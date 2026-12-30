package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import kotlin.test.Test
import kotlin.test.assertEquals

class DrawerViewTest {
    private fun group(id: Long, name: String) =
        Group(id = GroupId(id), name = name, permalink = "g$id", forumId = ForumId(id + 100))

    // Custom order: Mohair, apple, Zebra, Beta.
    private val groups = listOf(group(1, "Mohair"), group(2, "apple"), group(3, "Zebra"), group(4, "Beta"))
    private val unread = setOf(ForumId(103), ForumId(104))

    private fun view(sort: DrawerSort, unreadOnly: Boolean = false, selected: Long? = null) =
        drawerGroups(groups, sort, unreadOnly, unread, selected?.let { GroupId(it) }).map { it.id.value }

    @Test
    fun `the custom order lists the groups as stored`() {
        assertEquals(listOf(1L, 2L, 3L, 4L), view(DrawerSort.CUSTOM))
    }

    @Test
    fun `name order ignores case`() {
        assertEquals(listOf(2L, 4L, 1L, 3L), view(DrawerSort.NAME))
    }

    @Test
    fun `new activity puts the groups with a dot first and keeps the custom order in each part`() {
        assertEquals(listOf(3L, 4L, 1L, 2L), view(DrawerSort.NEW_ACTIVITY))
    }

    @Test
    fun `unread only lists the groups with a dot`() {
        assertEquals(listOf(3L, 4L), view(DrawerSort.CUSTOM, unreadOnly = true))
    }

    @Test
    fun `unread only keeps the selected group even without a dot`() {
        assertEquals(listOf(1L, 3L, 4L), view(DrawerSort.CUSTOM, unreadOnly = true, selected = 1))
    }

    @Test
    fun `unread only with no dot and nothing selected lists nothing`() {
        val none = drawerGroups(groups, DrawerSort.CUSTOM, true, emptySet(), null)
        assertEquals(emptyList(), none)
    }

    @Test
    fun `a view does not change the stored list so the first group stays the default group`() {
        val before = groups.toList()

        drawerGroups(groups, DrawerSort.NAME, true, unread, GroupId(2))

        assertEquals(before, groups)
        assertEquals(GroupId(1), groups.first().id)
    }

    @Test
    fun `a sort id that no sort has gives the custom order`() {
        assertEquals(DrawerSort.CUSTOM, DrawerSort.fromId(null))
        assertEquals(DrawerSort.CUSTOM, DrawerSort.fromId("last_week"))
        assertEquals(DrawerSort.NAME, DrawerSort.fromId("name"))
        assertEquals(DrawerSort.NEW_ACTIVITY, DrawerSort.fromId("activity"))
    }
}
