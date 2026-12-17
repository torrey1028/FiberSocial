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
    const val NOTIFICATION_SETTINGS = "notification_settings"
    const val THEME_SETTINGS = "theme_settings"
    const val TERMS_ACCEPTANCE = "terms_acceptance"
}
