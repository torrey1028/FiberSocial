package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.feed.models.ForumId
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.GroupId

/**
 * How the drawer lists the user's groups (issue #779). Every sort is a view over the stored
 * custom order ([GroupOrder]): none of them writes the order back.
 */
enum class DrawerSort(val id: String) {
    /** The order the user set with Edit. This is the default. */
    CUSTOM("custom"),

    /** By name, A to Z, ignoring case. Groups with the same name keep their custom order. */
    NAME("name"),

    /**
     * Groups with the unread dot first, then the others. That is activity since the group was
     * last opened, not a Ravelry read state. Both parts keep their custom order.
     */
    NEW_ACTIVITY("activity"),
    ;

    companion object {
        val DEFAULT = CUSTOM

        /** The sort that has [id]. A missing id, or one that no sort has, gives [DEFAULT]. */
        fun fromId(id: String?): DrawerSort = entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}

/** The drawer's Show choice that lists only the groups with the unread dot. */
const val DRAWER_SHOW_UNREAD = "unread"

/**
 * The groups the drawer lists: [groups] (in custom order) in the [sort] order, and with
 * [unreadOnly] only those whose forum is in [unreadForumIds]. The group [selectedId] stays in
 * the list even when it has no dot, so the user does not lose their place.
 *
 * The first group of [groups] stays the default group whatever the view is: this function
 * returns a list for display and never changes [groups].
 */
fun drawerGroups(
    groups: List<Group>,
    sort: DrawerSort,
    unreadOnly: Boolean,
    unreadForumIds: Set<ForumId>,
    selectedId: GroupId?,
): List<Group> {
    val shown = if (unreadOnly) groups.filter { it.forumId in unreadForumIds || it.id == selectedId } else groups
    return when (sort) {
        DrawerSort.CUSTOM -> shown
        DrawerSort.NAME -> shown.sortedBy { it.name.lowercase() }
        DrawerSort.NEW_ACTIVITY -> shown.sortedBy { if (it.forumId in unreadForumIds) 0 else 1 }
    }
}
