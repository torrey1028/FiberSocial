package com.myhobbyislearning.fibersocial.feed.routes

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.myhobbyislearning.fibersocial.feed.FeedScreenModel
import com.myhobbyislearning.fibersocial.feed.GroupPreviewScreen
import com.myhobbyislearning.fibersocial.feed.GroupPreviewState
import com.myhobbyislearning.fibersocial.feed.GroupSearchScreen
import com.myhobbyislearning.fibersocial.feed.models.FeedItem
import com.myhobbyislearning.fibersocial.feed.models.Group

/**
 * The preview of a group (issues #232 and #538): one the user has not joined, or one they
 * are in per [isMember]. [state] is the non-Hidden state FeedScreen already read to decide
 * to show this. A topic opened from here layers over it, exactly as one opened from the
 * feed does.
 */
@Composable
internal fun GroupPreviewRoute(
    viewModel: FeedScreenModel,
    state: GroupPreviewState,
    isMember: (Group) -> Boolean,
    onOpenTopic: (FeedItem) -> Unit,
) {
    val groupSearch = viewModel.groupSearch
    val joiningPermalink by groupSearch.joiningPermalink.collectAsState()
    val joinedPermalinks by groupSearch.joinedPermalinks.collectAsState()
    val joinError by groupSearch.joinError.collectAsState()
    val previewGroup = (state as? GroupPreviewState.Loaded)?.group
        ?: (state as? GroupPreviewState.Loading)?.group
        ?: (state as? GroupPreviewState.Error)?.group
    GroupPreviewScreen(
        state = state,
        onBack = { viewModel.groupPreview.close() },
        onTopicClick = onOpenTopic,
        isJoining = previewGroup != null && joiningPermalink == previewGroup.permalink,
        isJoined = previewGroup != null &&
            (previewGroup.permalink in joinedPermalinks || isMember(previewGroup)),
        joinError = joinError,
        onJoin = { group -> groupSearch.join(group) },
        onDismissJoinError = groupSearch::dismissJoinError,
        onRetry = { viewModel.groupPreview.retry() },
        onLoadMore = { viewModel.groupPreview.loadMore() },
    )
}

/** The in-app group browser (issue #232). */
@Composable
internal fun GroupSearchRoute(
    viewModel: FeedScreenModel,
    onBack: () -> Unit,
) {
    val groupSearch = viewModel.groupSearch
    val joiningPermalink by groupSearch.joiningPermalink.collectAsState()
    val joinedPermalinks by groupSearch.joinedPermalinks.collectAsState()
    val joinError by groupSearch.joinError.collectAsState()
    val groupSearchState by groupSearch.state.collectAsState()
    val groupSearchQuery by groupSearch.query.collectAsState()
    // Loads the browse listing on first entry; the ViewModel makes repeat calls a
    // no-op, so re-entering the screen doesn't re-fetch what's already there.
    LaunchedEffect(Unit) { groupSearch.start() }
    GroupSearchScreen(
        state = groupSearchState,
        query = groupSearchQuery,
        onQueryChange = groupSearch::onQueryChanged,
        joiningPermalink = joiningPermalink,
        joinedPermalinks = joinedPermalinks,
        joinError = joinError,
        onRetry = groupSearch::retry,
        onLoadMore = groupSearch::loadMore,
        onJoin = groupSearch::join,
        onDismissJoinError = groupSearch::dismissJoinError,
        onBack = onBack,
        // Opens the group in-app rather than bouncing to ravelry.com: its topics read
        // exactly as a joined group's do, with a Join button on top.
        onOpenGroup = { group -> viewModel.groupPreview.open(group) },
    )
}
