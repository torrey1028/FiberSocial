package com.myhobbyislearning.fibersocial.featureflags

import com.myhobbyislearning.fibersocial.debug.DebugFlags

/**
 * Compile-time gates for features still under development on `main`. Each flag is
 * backed by [DebugFlags], which each platform seeds once at startup from its own
 * debug/release constant (`BuildConfig.DEBUG`, `Platform.isDebugBinary`). Until that
 * call the flags are off, so a missed call fails closed. A feature ships to
 * dogfooders in debug builds while staying out of what App Review and public release
 * builds see, with no separate toggle, remote config, or user setting to keep in sync.
 */
object FeatureFlags {
    /** Direct messages (epic #365): drawer entry, deep links, and new-message notifications. */
    val messagesEnabled: Boolean
        get() = DebugFlags.debugToolsAvailable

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
}
