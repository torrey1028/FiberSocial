package com.myhobbyislearning.fibersocial.feed

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The short-list rule of owner answer Q5: at most 2 pages after a tap, and none once a screenful shows. */
class FeedAutoLoadTest {
    @Test
    fun `the cap is two pages`() = assertEquals(2, MAX_AUTO_LOAD_PAGES)

    @Test
    fun `an empty list with more pages loads one`() = assertTrue(shouldAutoLoadMore(0, true, false, 0))

    @Test
    fun `a second page may load after the first`() = assertTrue(shouldAutoLoadMore(0, true, false, 1))

    @Test
    fun `a third page does not load by itself`() = assertFalse(shouldAutoLoadMore(0, true, false, 2))

    @Test
    fun `a screenful of cards stops it`() =
        assertFalse(shouldAutoLoadMore(AUTO_LOAD_SCREENFUL, true, false, 0))

    @Test
    fun `fewer cards than a screenful keep it going`() =
        assertTrue(shouldAutoLoadMore(AUTO_LOAD_SCREENFUL - 1, true, false, 1))

    @Test
    fun `no further page stops it`() = assertFalse(shouldAutoLoadMore(0, false, false, 0))

    @Test
    fun `a page that is loading stops it`() = assertFalse(shouldAutoLoadMore(0, true, true, 0))
}
