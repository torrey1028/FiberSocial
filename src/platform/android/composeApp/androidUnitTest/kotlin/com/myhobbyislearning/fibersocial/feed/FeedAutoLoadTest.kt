package com.myhobbyislearning.fibersocial.feed

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The auto-load rule of owner answer Q5, for an empty list: at most 2 pages after a tap. */
class FeedAutoLoadTest {
    @Test
    fun `the cap is two pages`() = assertEquals(2, MAX_AUTO_LOAD_PAGES)

    @Test
    fun `an empty list with more pages loads one`() = assertTrue(shouldAutoLoadMore(true, false, 0))

    @Test
    fun `a second page may load after the first`() = assertTrue(shouldAutoLoadMore(true, false, 1))

    @Test
    fun `a third page does not load by itself`() = assertFalse(shouldAutoLoadMore(true, false, 2))

    @Test
    fun `no further page stops it`() = assertFalse(shouldAutoLoadMore(false, false, 0))

    @Test
    fun `a page that is loading stops it`() = assertFalse(shouldAutoLoadMore(true, true, 0))
}
