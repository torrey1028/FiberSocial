package com.myhobbyislearning.fibersocial.feed

/*
 * Pure decisions behind the topic screen's jump buttons and read marker. They hold no
 * Compose state, so every transition is unit-testable in commonTest. The state holder
 * that wires them to a LazyListState is in TopicJumpState.kt.
 *
 * List layout: the header is index 0 and posts follow, so post number N is list index N.
 */

/** What a jump does first: scroll straight away, or load more pages and scroll after. */
sealed interface JumpPlan {
    /** The target is loaded (or nothing more can load): scroll to [target] now. */
    data class ScrollNow(val target: Int) : JumpPlan

    /** The target is pages away: ask for pages up to [loadUntil], then scroll. */
    data class LoadFirst(val loadUntil: Int) : JumpPlan
}

/**
 * "Jump to last read" targets the first unread post when there is a real one to resume
 * from (issue #185). With nothing unread, or nothing ever read (first unread is post 1),
 * it targets the last post instead.
 */
internal fun jumpTargetFor(firstUnread: Int?, postCount: Int): Int =
    if (firstUnread == null || firstUnread <= 1) postCount else firstUnread

/** Once the user scrolled deeper than [jumpTarget], the deeper point is the one to return to (issue #257). */
internal fun effectiveJumpTarget(jumpTarget: Int, furthestSeen: Int): Int = maxOf(jumpTarget, furthestSeen)

/** Post number shown at [lastVisibleIndex]; the footer row after the last post is clamped away. */
internal fun seenPostFor(lastVisibleIndex: Int, postCount: Int): Int = lastVisibleIndex.coerceIn(0, postCount)

/** The furthest-seen mark is a high-water mark: it never moves back. */
internal fun advanceFurthestSeen(current: Int, candidate: Int): Int = if (candidate > current) candidate else current

internal fun showJumpToLastRead(
    markedAllRead: Boolean,
    pendingJump: Boolean,
    lastVisibleIndex: Int,
    jumpTarget: Int,
    furthestSeen: Int,
): Boolean {
    if (markedAllRead) return false
    if (pendingJump) return true
    return lastVisibleIndex < effectiveJumpTarget(jumpTarget, furthestSeen)
}

internal fun showJumpToNewest(
    pendingJumpToNewest: Boolean,
    hasMore: Boolean?,
    lastVisibleIndex: Int,
    postCount: Int,
): Boolean {
    if (pendingJumpToNewest) return true
    return hasMore == true || lastVisibleIndex < postCount
}

internal fun planLastReadJump(effectiveTarget: Int, loadedCount: Int, hasMore: Boolean?): JumpPlan =
    if (loadedCount >= effectiveTarget || hasMore != true) {
        JumpPlan.ScrollNow(clampLandingTarget(effectiveTarget, loadedCount))
    } else {
        JumpPlan.LoadFirst(effectiveTarget)
    }

internal fun planNewestJump(loadedCount: Int, hasMore: Boolean?): JumpPlan =
    if (hasMore != true) {
        // Same count twice: nothing more to load, so the newest post is the last loaded item.
        JumpPlan.ScrollNow(clampLandingTarget(loadedCount, loadedCount))
    } else {
        // MAX_VALUE makes the load loop run until no page remains, whatever the last number is.
        JumpPlan.LoadFirst(Int.MAX_VALUE)
    }

internal fun clampLandingTarget(target: Int, postCount: Int): Int = target.coerceIn(0, postCount)
