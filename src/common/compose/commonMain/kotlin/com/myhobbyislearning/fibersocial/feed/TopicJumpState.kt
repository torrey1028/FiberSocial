package com.myhobbyislearning.fibersocial.feed

import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.myhobbyislearning.fibersocial.feed.models.FeedItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Read-marker and jump state of the topic screen, for one topic. The decisions are the pure
 * functions in TopicJumpLogic.kt; this class holds the observable state and runs the scrolls
 * on the shared [LazyListState].
 *
 * States of a jump: idle, then (only when the target is pages away) pending while pages load,
 * then jumping while the scroll runs, then idle again. [isJumping] and a pending flag always
 * reset in a `finally`: Compose scroll calls share one MutatorMutex per list, so a competing
 * scroll cancels the running one, and a skipped reset would freeze the furthest-seen tracker
 * for the rest of the session.
 */
@Stable
internal class TopicJumpState internal constructor(
    private val listState: LazyListState,
    private val scope: CoroutineScope,
) {
    /**
     * Furthest post number the user scrolled to this visit (issue #206): the read marker
     * follows how far they got, not how many posts the app fetched.
     */
    var furthestSeen by mutableIntStateOf(0)
        private set

    /** Set by "mark all as read" (issue #227): hides the jump-to-last-read button. */
    var markedAllRead by mutableStateOf(false)

    /** A deep jump to the last read post waits for pages to load (issue #205). */
    var pendingJump by mutableStateOf(false)
        private set

    /** The same wait for jump to newest. */
    var pendingJumpToNewest by mutableStateOf(false)
        private set

    /**
     * True while a programmatic scroll runs. It suppresses the furthest-seen tracker: a jump
     * lands its target at the TOP of the viewport and shows posts past it for one frame before
     * [snapTargetToBottom] corrects it, and a high-water mark would keep that frame forever
     * (issue #257 follow-up). The jump sets [furthestSeen] itself once it has landed.
     */
    var isJumping by mutableStateOf(false)
        private set

    // Inputs refreshed on every composition by rememberTopicJumpState. Writing them during
    // composition is safe here: they are plain mirrors of the caller's arguments. They are
    // written before anything in this composition reads them, and rewritten with the same
    // values on every pass, so the write never invalidates the composition again. They are
    // state so that derived values recompute when they change. isLoadingMore is also a key
    // of the LaunchedEffects in rememberTopicJumpState, which restart when it changes.
    private var jumpTarget by mutableIntStateOf(0)
    private var postCount by mutableIntStateOf(0)
    private var hasMore by mutableStateOf<Boolean?>(null)
    internal var isLoadingMore by mutableStateOf<Boolean?>(null)
        private set
    private var onLoadUntil: (Int) -> Unit = {}

    /** Index of the last visible list item. */
    val lastVisibleIndex: Int by derivedStateOf {
        listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
    }

    val showJump: Boolean by derivedStateOf {
        showJumpToLastRead(markedAllRead, pendingJump, lastVisibleIndex, jumpTarget, furthestSeen)
    }

    val showJumpToNewest: Boolean by derivedStateOf {
        showJumpToNewest(pendingJumpToNewest, hasMore, lastVisibleIndex, postCount)
    }

    /** Any jump is loading pages or scrolling. The jump button shows a spinner then. */
    val isBusy: Boolean get() = pendingJump || pendingJumpToNewest || isJumping

    internal fun update(
        jumpTarget: Int,
        postCount: Int,
        hasMore: Boolean?,
        isLoadingMore: Boolean?,
        onLoadUntil: (Int) -> Unit,
    ) {
        this.jumpTarget = jumpTarget
        this.postCount = postCount
        this.hasMore = hasMore
        this.isLoadingMore = isLoadingMore
        this.onLoadUntil = onLoadUntil
    }

    fun jumpToLastRead() {
        // isJumping also guards against the OTHER destination mid-scroll: a second scroll on
        // the same list would cancel it instead of queueing.
        if (pendingJump || isJumping) return
        when (val plan = planLastReadJump(effectiveJumpTarget(jumpTarget, furthestSeen), postCount, hasMore)) {
            is JumpPlan.ScrollNow -> scope.launch { jump(plan.target, animate = true) }
            is JumpPlan.LoadFirst -> {
                pendingJump = true
                onLoadUntil(plan.loadUntil)
            }
        }
    }

    fun jumpToNewest() {
        if (pendingJumpToNewest || isJumping) return
        when (val plan = planNewestJump(postCount, hasMore)) {
            is JumpPlan.ScrollNow -> scope.launch { jump(plan.target, animate = true) }
            is JumpPlan.LoadFirst -> {
                pendingJumpToNewest = true
                onLoadUntil(plan.loadUntil)
            }
        }
    }

    /** Records the last visible item as seen, unless a jump is running. */
    internal fun onLastVisibleChanged(lastIndex: Int) {
        if (isJumping) return
        furthestSeen = advanceFurthestSeen(furthestSeen, seenPostFor(lastIndex, postCount))
    }

    /** Finishes a deep jump once the load driving it settled. Landing is instant, never animated. */
    internal suspend fun finishPendingJump() {
        if (pendingJump && isLoadingMore == false) {
            try {
                jump(clampLandingTarget(effectiveJumpTarget(jumpTarget, furthestSeen), postCount), animate = false)
            } finally {
                pendingJump = false
            }
        }
    }

    internal suspend fun finishPendingJumpToNewest() {
        if (pendingJumpToNewest && isLoadingMore == false) {
            try {
                // Same count twice: every post is loaded, so the newest post is the last item.
                jump(clampLandingTarget(postCount, postCount), animate = false)
            } finally {
                pendingJumpToNewest = false
            }
        }
    }

    /** The one scroll: lands [target], anchors it at the bottom, then advances the read marker. */
    private suspend fun jump(target: Int, animate: Boolean) {
        isJumping = true
        try {
            if (animate) listState.animateScrollToItem(target) else listState.scrollToItem(target)
            listState.snapTargetToBottom(target)
            furthestSeen = advanceFurthestSeen(furthestSeen, target)
        } finally {
            isJumping = false
        }
    }
}

/** Creates the jump and read-marker state for [topic], reset when the topic changes. */
@Composable
internal fun rememberTopicJumpState(
    listState: LazyListState,
    topic: FeedItem,
    loaded: TopicDetailState.Loaded?,
    onLoadUntil: (Int) -> Unit,
): TopicJumpState {
    val scope = rememberCoroutineScope()
    val state = remember(topic.id, listState) { TopicJumpState(listState, scope) }
    state.update(
        jumpTarget = jumpTargetFor(topic.firstUnreadPostNumber, topic.postCount),
        postCount = loaded?.posts?.size ?: 0,
        hasMore = loaded?.hasMore,
        isLoadingMore = loaded?.isLoadingMore,
        onLoadUntil = onLoadUntil,
    )
    LaunchedEffect(state) {
        snapshotFlow { state.lastVisibleIndex }.collect { state.onLastVisibleChanged(it) }
    }
    // Keyed on the mirrored isLoadingMore (see the note on its declaration), which `update` set
    // above in this same composition, so it always equals loaded?.isLoadingMore here.
    LaunchedEffect(state.pendingJump, state.isLoadingMore) { state.finishPendingJump() }
    LaunchedEffect(state.pendingJumpToNewest, state.isLoadingMore) { state.finishPendingJumpToNewest() }
    return state
}

/**
 * Nudges the list so [index] sits at the BOTTOM of the viewport, correcting a scroll that
 * already landed [index] at the top (`scrollToItem`/`animateScrollToItem`'s default).
 *
 * Landing the jump target at the top pulls a whole extra screenful of posts the user hasn't
 * actually read into view below it. The furthest-seen mark tracks the LAST visible item, so
 * those freshly-visible-but-unread posts immediately count as "seen" too — advancing the read
 * marker past where the user actually left off, and making repeated jumps creep further and
 * further ahead each time (issue #257 follow-up, found on-device). Anchoring the target to
 * the bottom instead means nothing past it is visible until the user actually scrolls there.
 *
 * No-ops if [index] isn't currently laid out (shouldn't happen right after scrolling to it,
 * but layout info can theoretically lag a frame) or doesn't need to move (already at/above
 * the bottom edge — e.g. a target near the very end of a short thread).
 */
private suspend fun LazyListState.snapTargetToBottom(index: Int) {
    val info = layoutInfo
    val item = info.visibleItemsInfo.find { it.index == index } ?: return
    // viewportEndOffset is the physical viewport's bottom edge — NOT reduced by
    // afterContentPadding, which only extends how far you can overscroll past the true
    // last item and has no bearing on a middle item's alignment. Subtracting it here would
    // align to a boundary that itself moves once the jump button's own reserved bottom
    // padding shrinks back down after showJump flips off, reintroducing drift.
    val viewportEnd = info.viewportEndOffset
    // Positive when the item's bottom is above the viewport's bottom edge (the common case
    // right after landing it at the TOP) — closing that gap means bringing EARLIER items
    // into view above it, i.e. scrolling backward, hence the negated delta.
    val gap = viewportEnd - (item.offset + item.size)
    if (gap > 0) scrollBy(-gap.toFloat())
}
