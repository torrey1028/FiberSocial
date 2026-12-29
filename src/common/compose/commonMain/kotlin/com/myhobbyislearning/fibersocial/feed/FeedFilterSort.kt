package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.feed.browse.BrowseSort
import com.myhobbyislearning.fibersocial.feed.browse.BrowseStatus
import com.myhobbyislearning.fibersocial.feed.browse.MyPostsView
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.forum.MyPostsSort
import com.myhobbyislearning.fibersocial.ui.ChoiceGroup
import com.myhobbyislearning.fibersocial.ui.ChoiceOption
import com.myhobbyislearning.fibersocial.ui.FilterSortState
import com.myhobbyislearning.fibersocial.ui.UiStrings

internal const val FEED_SHOW_GROUP = "show"
internal const val FEED_SHOW_ALL = "all"
/** The same id as My Posts' saved choice, so the sheet and the saved value cannot drift. */
internal const val FEED_SHOW_UNREAD = MY_POSTS_SHOW_UNREAD
internal const val FEED_SHOW_MINE = "mine"

/** The id of the "Sort" group of the shared sheet, for My Posts and the group feed. */
internal const val SORT_GROUP = "sort"

private fun MyPostsSort.label() = when (this) {
    MyPostsSort.LAST_ACTIVITY -> UiStrings.NEWEST_ACTIVITY
    MyPostsSort.STARTED_NEWEST -> UiStrings.NEWEST_STARTED
    MyPostsSort.STARTED_OLDEST -> UiStrings.OLDEST_STARTED
}

/** The id of the "Group" section of the sheet (My Posts). */
internal const val MY_POSTS_GROUP_SECTION = "group"

/**
 * My Posts' view of the shared sheet (issue #779): "Sort by" (Ravelry applies it, see
 * [MyPostsSort]), "Show" (all posts or unread only, which Ravelry's browse page filters) and
 * "Group" (all groups, or one of [groups]). [sort], [show] and [group] are the saved ids; an id
 * that names no option counts as the default, so a stored id from another release, or of a group
 * the user left, is harmless. The defaults get no chip. The unread choice lists what Ravelry's
 * `status=unread` lists, which is not limited to the topics the user posted in, because Ravelry
 * takes one status: the note under "Show" says so, with a group chosen (the group's unread
 * topics, and the option and its chip name the group) and without one (all unread topics).
 * Known difference from the plain list: the unread view also keeps the rows of groups the user
 * is not in (the plain list drops only the sticky topics of those groups, #458), because the browse page has no pin flag.
 */
internal fun myPostsFilterSort(show: String?, group: String?, sort: String?, groups: List<Group>): FilterSortState {
    val chosen = group?.toLongOrNull()?.let { id -> groups.firstOrNull { it.forumId.value == id } }
    val unreadOption = if (chosen != null) {
        ChoiceOption(FEED_SHOW_UNREAD, UiStrings.UNREAD_IN_GROUP, UiStrings.UNREAD_IN_GROUP_CHIP)
    } else {
        ChoiceOption(FEED_SHOW_UNREAD, UiStrings.UNREAD_ONLY)
    }
    return FilterSortState(
        sort = ChoiceGroup(
            id = SORT_GROUP,
            title = UiStrings.SORT,
            options = MyPostsSort.entries.map { ChoiceOption(it.id, it.label()) },
            selectedId = MyPostsSort.fromId(sort).id,
            defaultId = MyPostsSort.DEFAULT.id,
        ),
        show = ChoiceGroup(
            id = FEED_SHOW_GROUP,
            title = UiStrings.SHOW,
            options = listOf(
                ChoiceOption(FEED_SHOW_ALL, UiStrings.ALL_POSTS),
                unreadOption,
            ),
            selectedId = if (show == FEED_SHOW_UNREAD) FEED_SHOW_UNREAD else FEED_SHOW_ALL,
            defaultId = FEED_SHOW_ALL,
            note = if (chosen != null) UiStrings.UNREAD_IN_GROUP_NOTE else UiStrings.UNREAD_ALL_NOTE,
        ),
        group = groups.takeIf { it.isNotEmpty() }?.let {
            ChoiceGroup(
                id = MY_POSTS_GROUP_SECTION,
                title = UiStrings.GROUP,
                options = listOf(ChoiceOption(MY_POSTS_ALL_GROUPS, UiStrings.ALL_GROUPS)) +
                    it.map { g -> ChoiceOption(g.forumId.toString(), g.name) },
                selectedId = chosen?.forumId?.toString() ?: MY_POSTS_ALL_GROUPS,
                defaultId = MY_POSTS_ALL_GROUPS,
            )
        },
    )
}

/**
 * The words of an empty My Posts list that came from Ravelry's browse page, for the view [view]
 * the list was built with. Null for the plain list and for a view that filters nothing, whose
 * empty list keeps the normal words.
 */
internal fun myPostsEmptyMessage(view: MyPostsView): String? = when {
    view.unreadOnly && view.forumId != null -> UiStrings.NO_UNREAD_TOPICS_IN_GROUP
    view.unreadOnly -> UiStrings.NO_UNREAD_TOPICS
    view.forumId != null -> "You have no posts in this group"
    else -> null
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

private fun DrawerSort.label() = when (this) {
    DrawerSort.CUSTOM -> UiStrings.CUSTOM_ORDER
    DrawerSort.NAME -> UiStrings.NAME_AZ
    DrawerSort.NEW_ACTIVITY -> UiStrings.NEW_ACTIVITY_FIRST
}

// The chip of "New activity first" is shorter: a chip is capped at CHIP_MAX_WIDTH.
private fun DrawerSort.chipLabel() = when (this) {
    DrawerSort.NEW_ACTIVITY -> UiStrings.NEW_ACTIVITY_CHIP
    else -> label()
}

/** The id of the drawer's "Show" choice of all groups. */
internal const val DRAWER_SHOW_ALL = "all"

/**
 * The drawer's view of the shared sheet (issue #779): "Sort by" (custom order, name, new
 * activity first) and "Show" (all groups, or unread only). [sort] and [show] are the saved ids;
 * an id that names no option counts as the default, so a stored id from another release is
 * harmless. The defaults get no chip. Both are views: the stored custom order is never changed.
 */
internal fun drawerFilterSort(sort: String?, show: String?) = FilterSortState(
    sort = ChoiceGroup(
        id = SORT_GROUP,
        title = UiStrings.SORT,
        options = DrawerSort.entries.map { ChoiceOption(it.id, it.label(), it.chipLabel()) },
        selectedId = DrawerSort.fromId(sort).id,
        defaultId = DrawerSort.DEFAULT.id,
        note = UiStrings.DRAWER_SORT_NOTE,
    ),
    show = ChoiceGroup(
        id = FEED_SHOW_GROUP,
        title = UiStrings.SHOW,
        options = listOf(
            ChoiceOption(DRAWER_SHOW_ALL, UiStrings.ALL_GROUPS),
            ChoiceOption(DRAWER_SHOW_UNREAD, UiStrings.UNREAD_ONLY),
        ),
        selectedId = if (show == DRAWER_SHOW_UNREAD) DRAWER_SHOW_UNREAD else DRAWER_SHOW_ALL,
        defaultId = DRAWER_SHOW_ALL,
        note = UiStrings.DRAWER_SHOW_NOTE,
    ),
)

/**
 * Sends a choice of the drawer's sheet to its saved value: the sort group to [onSort], any
 * other group (the show group) to [onShow].
 */
internal fun routeDrawerChoice(
    group: ChoiceGroup,
    optionId: String,
    onSort: (String) -> Unit,
    onShow: (String) -> Unit,
) {
    if (group.id == SORT_GROUP) onSort(optionId) else onShow(optionId)
}
