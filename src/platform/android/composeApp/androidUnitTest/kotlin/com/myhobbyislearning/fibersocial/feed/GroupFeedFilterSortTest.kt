package com.myhobbyislearning.fibersocial.feed

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The group feed's sheet state: its options, its defaults and what a stored id means. */
class GroupFeedFilterSortTest {
    @Test
    fun `the sheet lists the three sorts and the three show choices`() {
        val state = groupFeedFilterSort(null, null)

        assertEquals(
            listOf("Newest activity", "Newest started", "Oldest started"),
            state.sort!!.options.map { it.label },
        )
        assertEquals(listOf("All topics", "Unread only", "Started by me"), state.show!!.options.map { it.label })
        assertEquals(listOf("last_activity", "started", "started_oldest"), state.sort!!.options.map { it.id })
        assertEquals(listOf("all", "unread", "mine"), state.show!!.options.map { it.id })
    }

    @Test
    fun `the defaults get no chip`() {
        val state = groupFeedFilterSort(null, null)

        assertEquals(emptyList(), state.activeChoices)
        assertEquals("Filter and sort. Tap to change.", state.description)
    }

    @Test
    fun `a stored id that no option has counts as the default`() {
        val state = groupFeedFilterSort("everything", "by_colour")

        assertNull(state.sort!!.activeOption)
        assertNull(state.show!!.activeOption)
    }

    @Test
    fun `a chosen sort and show each get a chip and the description names both`() {
        val state = groupFeedFilterSort("mine", "started_oldest")

        assertEquals(listOf("Oldest started", "Started by me"), state.activeChoices.map { it.option.label })
        assertEquals(
            "Filter and sort: Oldest started, Started by me. Tap to change.",
            state.description,
        )
    }
}
