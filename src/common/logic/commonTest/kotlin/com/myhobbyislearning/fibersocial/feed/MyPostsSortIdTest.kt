package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.forum.MyPostsSort
import kotlin.test.Test
import kotlin.test.assertEquals

class MyPostsSortIdTest {
    @Test
    fun `each sort is found by its saved id`() {
        assertEquals(MyPostsSort.LAST_ACTIVITY, MyPostsSort.fromId("last_activity"))
        assertEquals(MyPostsSort.STARTED_NEWEST, MyPostsSort.fromId("started"))
        assertEquals(MyPostsSort.STARTED_OLDEST, MyPostsSort.fromId("started_oldest"))
    }

    @Test
    fun `a missing or unknown id gives the default which is today's order`() {
        assertEquals(MyPostsSort.LAST_ACTIVITY, MyPostsSort.fromId(null))
        assertEquals(MyPostsSort.LAST_ACTIVITY, MyPostsSort.fromId("started_"))
        assertEquals(MyPostsSort.LAST_ACTIVITY, MyPostsSort.DEFAULT)
        assertEquals("replied", MyPostsSort.DEFAULT.param)
    }

    @Test
    fun `the saved ids are distinct and stable`() {
        assertEquals(
            listOf("last_activity", "started", "started_oldest"),
            MyPostsSort.entries.map { it.id },
        )
    }
}
