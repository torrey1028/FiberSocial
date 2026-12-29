package com.myhobbyislearning.fibersocial.featureflags

import com.myhobbyislearning.fibersocial.debug.DebugFlags

/**
 * Gates for features still under development on `main`. A gated flag is
 * backed by [DebugFlags], which each platform seeds once at startup from its own
 * debug/release constant (`BuildConfig.DEBUG`, `Platform.isDebugBinary`). Until that
 * call such a flag is off, so a missed call fails closed. A feature ships to
 * dogfooders in debug builds while staying out of what App Review and public release
 * builds see, with no separate toggle, remote config, or user setting to keep in sync.
 *
 * Only [activityFeedEnabled] and [chatJoinEnabled] are gated that way now. [messagesEnabled] is the shipped
 * exception among these development gates: it is on in every build.
 */
object FeatureFlags {
    /**
     * Direct messages (epic #365): drawer entry, deep links, and new-message notifications.
     * On in every build, release included, whatever [DebugFlags] says.
     */
    val messagesEnabled: Boolean
        get() = true

    /**
     * Activity feed (epic #483): the group view's Topics/Activity tabs, the activity unread
     * dot and tab badge, and new-activity notifications.
     *
     * Gating the whole feature on one flag is what lets the tab row be *absent* rather than
     * merely empty in release builds — a release group view stays exactly as it is today,
     * with its topic list flush under the top bar.
     */
    val activityFeedEnabled: Boolean
        get() = DebugFlags.debugToolsAvailable

    /**
     * Join and Leave on the chat screen, and the "disconnected" mark on the group's chat button
     * (chat-7d of epic #754). On in debug builds, off in release until the service of chat-7e
     * (Android) and the live holder of chat-7f (iOS) give a joined room its notifications: until
     * then joining stores the room and does nothing else. The leave on sign-out does not read
     * this flag: a stored room must not outlive a sign-out.
     */
    val chatJoinEnabled: Boolean
        get() = DebugFlags.debugToolsAvailable
}
