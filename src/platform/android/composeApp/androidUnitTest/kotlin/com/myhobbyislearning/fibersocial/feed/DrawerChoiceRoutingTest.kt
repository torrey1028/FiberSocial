package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.ui.ChoiceGroup
import com.myhobbyislearning.fibersocial.ui.ChoiceOption
import kotlin.test.Test
import kotlin.test.assertEquals

/** Which saved value a choice of the drawer's sheet goes to. */
class DrawerChoiceRoutingTest {
    private val state = drawerFilterSort(null, null)

    private fun route(group: ChoiceGroup, id: String): List<String> {
        val calls = mutableListOf<String>()
        routeDrawerChoice(group, id, onSort = { calls += "sort:$it" }, onShow = { calls += "show:$it" })
        return calls
    }

    @Test
    fun `a choice in the sort group is saved as the sort and nowhere else`() {
        assertEquals(listOf("sort:name"), route(state.sort!!, "name"))
    }

    @Test
    fun `a choice in the show group is saved as the show choice and nowhere else`() {
        assertEquals(listOf("show:unread"), route(state.show!!, "unread"))
    }

    @Test
    fun `every option of the sheet reaches the callback of its own group`() {
        val groups: List<ChoiceGroup> = listOf(state.sort!!, state.show!!)
        for (group in groups) {
            for (option: ChoiceOption in group.options) {
                val prefix = if (group.id == SORT_GROUP) "sort" else "show"
                assertEquals(listOf("$prefix:${option.id}"), route(group, option.id))
            }
        }
    }
}
