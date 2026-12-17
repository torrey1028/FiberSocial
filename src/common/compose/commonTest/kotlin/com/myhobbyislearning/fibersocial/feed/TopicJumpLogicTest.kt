package com.myhobbyislearning.fibersocial.feed

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TopicJumpLogicTest {
    // Target choice
    @Test fun `first unread past post one is the target`() = assertEquals(7, jumpTargetFor(7, 20))
    @Test fun `no unread post targets the last post`() = assertEquals(20, jumpTargetFor(null, 20))
    @Test fun `nothing ever read targets the last post`() = assertEquals(20, jumpTargetFor(1, 20))
    @Test fun `first unread of zero targets the last post`() = assertEquals(20, jumpTargetFor(0, 20))

    @Test fun `effective target follows the deeper furthest seen`() = assertEquals(50, effectiveJumpTarget(7, 50))
    @Test fun `effective target keeps the original when furthest seen is shallower`() =
        assertEquals(7, effectiveJumpTarget(7, 3))

    // Furthest-seen bookkeeping
    @Test fun `seen post is the last visible index`() = assertEquals(5, seenPostFor(5, 20))
    @Test fun `seen post clamps the footer row to the post count`() = assertEquals(20, seenPostFor(21, 20))
    @Test fun `seen post never goes below zero`() = assertEquals(0, seenPostFor(-1, 20))
    @Test fun `furthest seen only moves forward`() {
        assertEquals(9, advanceFurthestSeen(5, 9))
        assertEquals(9, advanceFurthestSeen(9, 5))
        assertEquals(9, advanceFurthestSeen(9, 9))
    }

    // Button visibility
    @Test fun `last read button hides after mark all read`() =
        assertFalse(showJumpToLastRead(markedAllRead = true, pendingJump = true, lastVisibleIndex = 0, jumpTarget = 9, furthestSeen = 0))
    @Test fun `last read button shows while a deep jump loads`() =
        assertTrue(showJumpToLastRead(markedAllRead = false, pendingJump = true, lastVisibleIndex = 99, jumpTarget = 9, furthestSeen = 0))
    @Test fun `last read button shows until the target is visible`() {
        assertTrue(showJumpToLastRead(false, false, 8, 9, 0))
        assertFalse(showJumpToLastRead(false, false, 9, 9, 0))
    }
    @Test fun `last read button follows a deeper furthest seen`() {
        assertTrue(showJumpToLastRead(false, false, 30, 9, 50))
        assertFalse(showJumpToLastRead(false, false, 50, 9, 50))
    }
    @Test fun `newest button shows while a newest jump loads`() =
        assertTrue(showJumpToNewest(pendingJumpToNewest = true, hasMore = false, lastVisibleIndex = 20, postCount = 20))
    @Test fun `newest button shows while more pages remain`() =
        assertTrue(showJumpToNewest(false, true, 20, 20))
    @Test fun `newest button shows until the last post is visible`() {
        assertTrue(showJumpToNewest(false, false, 19, 20))
        assertFalse(showJumpToNewest(false, false, 20, 20))
    }

    // Jump planning
    @Test fun `last read scrolls now when the target is loaded`() =
        assertEquals(JumpPlan.ScrollNow(9), planLastReadJump(9, loadedCount = 9, hasMore = true))
    @Test fun `last read scrolls now when nothing more can load`() =
        assertEquals(JumpPlan.ScrollNow(5), planLastReadJump(9, loadedCount = 5, hasMore = false))
    @Test fun `last read loads first when the target is pages away`() =
        assertEquals(JumpPlan.LoadFirst(9), planLastReadJump(9, loadedCount = 5, hasMore = true))
    @Test fun `last read clamps the scroll target to the loaded count`() =
        assertEquals(JumpPlan.ScrollNow(5), planLastReadJump(9, loadedCount = 5, hasMore = null))
    @Test fun `newest scrolls now when fully loaded`() =
        assertEquals(JumpPlan.ScrollNow(20), planNewestJump(loadedCount = 20, hasMore = false))
    @Test fun `newest scrolls now when nothing is loaded`() =
        assertEquals(JumpPlan.ScrollNow(0), planNewestJump(loadedCount = 0, hasMore = null))
    @Test fun `newest loads to the true end when more pages remain`() =
        assertEquals(JumpPlan.LoadFirst(Int.MAX_VALUE), planNewestJump(loadedCount = 20, hasMore = true))

    @Test fun `landing target is clamped into the loaded posts`() {
        assertEquals(5, clampLandingTarget(9, 5))
        assertEquals(0, clampLandingTarget(-3, 5))
        assertEquals(4, clampLandingTarget(4, 5))
    }
}
