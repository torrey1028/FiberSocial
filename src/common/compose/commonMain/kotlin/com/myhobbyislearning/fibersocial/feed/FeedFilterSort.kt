package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.feed.browse.BrowseSort
import com.myhobbyislearning.fibersocial.feed.browse.BrowseStatus
import com.myhobbyislearning.fibersocial.forum.MyPostsSort
import com.myhobbyislearning.fibersocial.ui.ChoiceGroup
import com.myhobbyislearning.fibersocial.ui.ChoiceOption
import com.myhobbyislearning.fibersocial.ui.FilterSortState
import com.myhobbyislearning.fibersocial.ui.UiStrings

internal const val FEED_SHOW_GROUP = "show"
internal const val FEED_SHOW_ALL = "all"
internal const val FEED_SHOW_UNREAD = "unread"
internal const val FEED_SHOW_MINE = "mine"

/**
 * The group feed's view of the shared filter-and-sort sheet (issue #779): a "Show" choice of
 * all topics or unread only, and no "Sort" section yet, because the feed has only one order.
 * The choice is saved per account by `FeedViewModel.showChoice` ([filterUnread] reads the flag).
 */
internal fun feedFilterSort(showUnreadOnly: Boolean) = FilterSortState(
    show = ChoiceGroup(
        id = FEED_SHOW_GROUP,
        title = UiStrings.SHOW,
        options = listOf(
            ChoiceOption(FEED_SHOW_ALL, "All topics"),
            ChoiceOption(FEED_SHOW_UNREAD, UiStrings.UNREAD_ONLY),
        ),
        selectedId = if (showUnreadOnly) FEED_SHOW_UNREAD else FEED_SHOW_ALL,
        defaultId = FEED_SHOW_ALL,
    ),
)

/**
 * Whether the saved Show choice [savedId] means "unread only". A missing id, or one that no
 * option has (for example one a later release removed), means the default: all topics.
 */
internal fun feedShowsUnreadOnly(savedId: String?): Boolean = savedId == FEED_SHOW_UNREAD

/** The id of the "Sort" group of the shared sheet, for My Posts and the group feed. */
internal const val SORT_GROUP = "sort"

private fun MyPostsSort.label() = when (this) {
    MyPostsSort.LAST_ACTIVITY -> UiStrings.NEWEST_ACTIVITY
    MyPostsSort.STARTED_NEWEST -> UiStrings.NEWEST_STARTED
    MyPostsSort.STARTED_OLDEST -> UiStrings.OLDEST_STARTED
}

/**
 * My Posts' view of the shared sheet (issue #779): a "Sort" choice that Ravelry applies (see
 * [MyPostsSort]), and the same "Show" choice as the feed. [sort] is the saved sort id; an id
 * that names no sort counts as the default, newest activity. The default gets no chip.
 */
internal fun myPostsFilterSort(showUnreadOnly: Boolean, sort: String?): FilterSortState {
    val shown = MyPostsSort.fromId(sort)
    return feedFilterSort(showUnreadOnly).copy(
        sort = ChoiceGroup(
            id = SORT_GROUP,
            title = UiStrings.SORT,
            options = MyPostsSort.entries.map { ChoiceOption(it.id, it.label()) },
            selectedId = shown.id,
            defaultId = MyPostsSort.DEFAULT.id,
        ),
    )
}

private fun BrowseSort.label() = when (this) {
    BrowseSort.REPLIED -> UiStrings.NEWEST_ACTIVITY
    BrowseSort.STARTED_NEWEST -> UiStrings.NEWEST_STARTED
    BrowseSort.STARTED_OLDEST -> UiStrings.OLDEST_STARTED
}

private fun BrowseStatus.label() = when (this) {
    BrowseStatus.ANY -> "All topics"
    BrowseStatus.UNREAD -> UiStrings.UNREAD_ONLY
    BrowseStatus.MINE -> UiStrings.STARTED_BY_ME
}

/**
 * A group feed's view of the shared sheet (issue #779): "Sort by" (newest activity, newest
 * started, oldest started) and "Show" (all topics, unread only, started by me). Ravelry applies
 * both, so the sheet says where the sort or filter comes from. [show] and [sort] are the saved
 * ids; an id that names no option counts as the default, so a stored id from another release
 * is harmless. The defaults get no chip.
 */
internal fun groupFeedFilterSort(show: String?, sort: String?) = FilterSortState(
    sort = ChoiceGroup(
        id = SORT_GROUP,
        title = UiStrings.SORT,
        options = BrowseSort.entries.map { ChoiceOption(it.id, it.label()) },
        selectedId = BrowseSort.fromId(sort).id,
        defaultId = BrowseSort.DEFAULT.id,
    ),
    show = ChoiceGroup(
        id = FEED_SHOW_GROUP,
        title = UiStrings.SHOW,
        options = BrowseStatus.entries.map { ChoiceOption(it.id, it.label()) },
        selectedId = BrowseStatus.fromId(show).id,
        defaultId = BrowseStatus.DEFAULT.id,
    ),
)
