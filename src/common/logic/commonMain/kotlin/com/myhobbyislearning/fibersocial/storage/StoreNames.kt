package com.myhobbyislearning.fibersocial.storage

/**
 * The names of the stores that both platforms open by name. Android uses a name as the
 * `SharedPreferences` file name. iOS uses it as the `NSUserDefaults` key namespace. One list
 * keeps the two platforms on the same layout, and keeps Android's data on disk where it was.
 */
object StoreNames {
    const val NOTIFICATION_STATE = "notification_state"
    const val BLOCKED_USERS = "blocked_users"
    const val LAST_DESTINATION = "last_destination"
    const val GROUP_ORDER = "group_order"
    const val GROUP_LAST_VIEWED = "group_last_viewed"

    /** The saved group map: permalink to group, shared by every account. See `GroupMapStore`. */
    const val GROUP_MAP = "group_map"

    /** The permalinks of the groups the signed-in account belongs to. See `GroupMembershipsStore`. */
    const val GROUP_MEMBERSHIPS = "group_memberships"

    /** The saved filter-and-sort choices of each screen, for each account. See `ViewStateStore`. */
    const val VIEW_STATE = "view_state"

    const val NOTIFICATION_SETTINGS = "notification_settings"
    const val THEME_SETTINGS = "theme_settings"
    const val TERMS_ACCEPTANCE = "terms_acceptance"

    /** Which account is signed in, and whether the one-time move of the old settings ran. See `AccountSettings`. */
    const val ACCOUNT_SETTINGS = "account_settings"
}
