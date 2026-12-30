package com.myhobbyislearning.fibersocial.ui

/**
 * User-visible text that more than one screen shows. The app is English-only (owner decision,
 * 2026-12-20), so text is plain Kotlin and not Android string resources. A string used in one
 * place stays inline at that place; it moves here when a second place needs the same words, so
 * the wording cannot drift.
 */
object UiStrings {
    // --- Buttons and actions ---

    const val CANCEL = "Cancel"
    const val OK = "OK"
    const val RETRY = "Retry"
    const val DISMISS = "Dismiss"
    const val CLOSE = "Close"
    const val BACK = "Back"
    const val JOIN = "Join"
    const val JOINED = "Joined"
    const val LOAD_MORE = "Load more"
    const val OPEN_ON_RAVELRY = "Open on Ravelry"
    const val OPEN_PATTERN_ON_RAVELRY = "Open pattern on Ravelry"
    const val OPEN_IN_MAPS = "Open in Maps"
    const val MORE_OPTIONS = "More options"
    const val MUTE_NOTIFICATIONS = "Mute notifications"
    const val UNMUTE_NOTIFICATIONS = "Unmute notifications"
    const val BLOCK = "Block"
    const val UNBLOCK = "Unblock"
    const val REPLY = "Reply"
    const val EDIT_POST = "Edit post"
    const val SEND_FEEDBACK = "Send feedback"
    const val SIGN_OUT = "Sign out"
    const val SIGN_OUT_AND_ERASE_SETTINGS = "Sign out and erase settings"
    const val DELETE_ACCOUNT = "Delete account"
    const val DELETE = "Delete"
    const val SAVE = "Save"
    const val MOVE_TO_INBOX = "Move to inbox"
    const val MARK_UNREAD = "Mark unread"
    const val DELETE_CONVERSATION = "Delete conversation…"
    const val UNDO = "Undo"
    const val REPORT_ON_RAVELRY_WEB = "Report to Ravelry on the web"
    const val REPORT_TO_DEVELOPER = "Report to app developer"

    // --- Screen, section and field names ---

    const val SETTINGS = "Settings"
    const val INBOX = "Inbox"
    const val SAVED = "Saved"
    const val ABOUT_FIBERSOCIAL = "About FiberSocial"
    const val BLOCKED_USERS = "Blocked users"
    const val POSTS = "Posts"
    const val MESSAGES = "Messages"
    const val GROUPS = "Groups"
    const val FIND_GROUPS = "Find groups"
    const val NEW_TOPIC = "New topic"
    const val NEW_MESSAGE = "New message"
    const val NEW_MESSAGES = "New messages"
    const val REPORT_POST = "Report post"
    const val REPORT_MESSAGE = "Report message"
    const val TITLE = "Title"

    // --- Messages and descriptions ---

    /** Body of the "discard this draft?" dialog on every composer. */
    /** Title of the "discard this reply?" dialog (topic reply, message reply). */
    const val DISCARD_REPLY_TITLE = "Discard this reply?"
    const val DRAFT_WILL_BE_LOST = "What you've written will be lost."
    const val SESSION_EXPIRED = "Session expired. Please log out and sign in again."
    const val UNREAD_POSTS = "Unread posts"
    const val UNREAD_MESSAGES = "Unread messages"
    const val ALL_CAUGHT_UP = "You're all caught up"
    const val FILTER_AND_SORT = "Filter and sort"
    const val SORT = "Sort by"
    const val SHOW = "Show"

    // Words of the shared filter-and-sort sheet; the My Posts, Messages and drawer steps
    // (#779 steps 3, 4 and 6) reuse them.
    const val UNREAD_ONLY = "Unread only"
    const val NEWEST_ACTIVITY = "Newest activity"
    const val NEWEST_STARTED = "Newest started"
    const val OLDEST_STARTED = "Oldest started"
    const val STARTED_BY_ME = "Started by me"
    const val GROUP = "Group"
    const val ALL_GROUPS = "All groups"
    const val ALL_POSTS = "All posts"
    const val UNREAD_IN_GROUP = "Unread topics in this group"

    /** The chip for [UNREAD_IN_GROUP]: short, so the group chip beside it stays on screen. */
    const val UNREAD_IN_GROUP_CHIP = "Unread in group"
    const val UNREAD_IN_GROUP_NOTE =
        "Ravelry lists the unread topics of the group, not only the ones you posted in."
    const val UNREAD_ALL_NOTE =
        "Ravelry lists all your unread topics, not only the ones you posted in."
    const val NO_UNREAD_TOPICS = "No unread topics"
    const val NO_UNREAD_TOPICS_IN_GROUP = "No unread topics in this group"
    const val CUSTOM_ORDER = "Custom order"
    const val NAME_AZ = "Name A to Z"
    const val NEW_ACTIVITY_FIRST = "New activity first"

    /** The chip for [NEW_ACTIVITY_FIRST]: short enough for the chip cap, so no ellipsis cuts it. */
    const val NEW_ACTIVITY_CHIP = "New activity"
    const val DRAWER_SORT_NOTE =
        "Only changes how the list looks. Your custom order is kept, and the first group in it " +
            "stays your default group."
    const val DRAWER_SHOW_NOTE = "The group you are in stays in the list."
    const val EDIT_CUSTOM_ORDER_ONLY = "Edit works in custom order with all groups shown."
    const val NO_GROUPS_WITH_ACTIVITY = "No groups with new activity"
    const val CLEAR = "Clear"
    const val SEARCH = "Search"
    const val CLEAR_SEARCH_TEXT = "Clear search text"

    /** Shown when nothing on the device can open a link (no browser, no mail app). */
    const val NO_APP_FOR_LINK_MESSAGE = "No app found to open this link"

    /**
     * Shown where a person is expected but Ravelry named none (a deleted account, a system
     * notice). One spelling for every screen, with no "@", because it is not a username.
     */
    const val UNKNOWN_USER_LABEL = "(unknown user)"
}
