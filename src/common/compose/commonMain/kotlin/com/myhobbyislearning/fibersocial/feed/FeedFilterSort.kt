package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.ui.ChoiceGroup
import com.myhobbyislearning.fibersocial.ui.ChoiceOption
import com.myhobbyislearning.fibersocial.ui.FilterSortState
import com.myhobbyislearning.fibersocial.ui.UiStrings

internal const val FEED_SHOW_GROUP = "show"
internal const val FEED_SHOW_ALL = "all"
internal const val FEED_SHOW_UNREAD = "unread"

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
