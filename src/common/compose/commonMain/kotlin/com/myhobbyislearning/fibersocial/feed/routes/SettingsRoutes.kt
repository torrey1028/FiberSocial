package com.myhobbyislearning.fibersocial.feed.routes

import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.ui.UiStrings
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.myhobbyislearning.fibersocial.about.AboutScreen
import com.myhobbyislearning.fibersocial.auth.isAllowedAccountDeletionNavigation
import com.myhobbyislearning.fibersocial.feed.FeedScreenModel
import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import com.myhobbyislearning.fibersocial.feedback.FeedbackScreen
import com.myhobbyislearning.fibersocial.feedback.SupportGroup
import com.myhobbyislearning.fibersocial.moderation.BlockedUsersScreen
import com.myhobbyislearning.fibersocial.moderation.BlockedUsersStore
import com.myhobbyislearning.fibersocial.moderation.ModerationViewModel
import com.myhobbyislearning.fibersocial.moderation.CHILD_SAFETY_REPORT_EMAIL_URI
import com.myhobbyislearning.fibersocial.notifications.NotificationSettings
import com.myhobbyislearning.fibersocial.notifications.PollCadence
import com.myhobbyislearning.fibersocial.settings.rememberExactAlarmAccess
import com.myhobbyislearning.fibersocial.settings.SettingsScreen
import com.myhobbyislearning.fibersocial.settings.ThemeMode
import com.myhobbyislearning.fibersocial.ui.WebPageScreen
import com.myhobbyislearning.fibersocial.ui.rememberLinkOpener

/** "Send feedback" (opened from Settings or the drawer). Shows over Settings. */
@Composable
internal fun FeedbackRoute(
    viewModel: FeedScreenModel,
    deviceInfo: String,
    onClose: () -> Unit,
) {
    val feedbackState by viewModel.feedback.state.collectAsState()
    val feedbackAttachment by viewModel.feedbackImage.state.collectAsState()
    val linkOpener = rememberLinkOpener()
    FeedbackScreen(
        state = feedbackState,
        deviceInfo = deviceInfo,
        onBack = {
            onClose()
            viewModel.feedback.reset()
            viewModel.feedbackImage.reset()
        },
        onSend = { title, description, details -> viewModel.feedback.send(title, description, details) },
        onSent = {
            onClose()
            viewModel.feedback.acknowledgeSent()
            viewModel.feedbackImage.reset()
        },
        onOpenSupportGroup = {
            linkOpener.openSafely("https://www.ravelry.com/groups/${SupportGroup.PERMALINK}")
        },
        attachment = feedbackAttachment,
        onImagePicked = { uri -> viewModel.attachFeedbackImage(uri) },
        onAttachmentInserted = { viewModel.feedbackImage.acknowledgeInserted() },
    )
}

/**
 * The in-app account-deletion page (issues #478, #481). [username] is the identity the page
 * was OPENED for, saved beside [url] by the caller (issue #406's lesson); the allowlist is
 * evaluated against it, never against the feed's live user.
 */
@Composable
internal fun DeleteAccountRoute(
    viewModel: FeedScreenModel,
    url: String,
    username: Username?,
    onClose: () -> Unit,
) {
    // The web view is created once, by the platform view's factory, and loads
    // immediately — so the cookie has to be in hand BEFORE the screen first composes.
    // Rendering it with a null cookie and filling it in from a LaunchedEffect would
    // land after that factory had already run, and the seeding would silently do
    // nothing. Hence: hold the render until the (local, fast) read completes.
    var deletionSessionCookie by remember { mutableStateOf<String?>(null) }
    var deletionSessionRead by remember { mutableStateOf(false) }
    LaunchedEffect(url) {
        deletionSessionCookie = viewModel.ravelrySessionCookie()
        deletionSessionRead = true
    }
    if (!deletionSessionRead) {
        Box(Modifier.fillMaxSize())
        return
    }
    WebPageScreen(
        url = url,
        title = UiStrings.DELETE_ACCOUNT,
        // Seeded so iOS doesn't ask the user to sign in to Ravelry a second time just
        // to delete their account (Android already inherits the session).
        sessionCookie = deletionSessionCookie,
        // Only the pages the deletion flow actually walks — NOT "anything on
        // ravelry.com". The 2.1(a) crash came from a reviewer roaming Ravelry inside
        // a web view we had opened for them (issue #425); staying on Ravelry was
        // never the safety property.
        isAllowedNavigation = { isAllowedAccountDeletionNavigation(it, username) },
        // The caller signs out as well as closing: returning from the deletion page
        // should land on the login screen, not in the settings of an account that may
        // no longer exist.
        onClose = onClose,
    )
}

/** "About FiberSocial" (opened from Settings, issue #289). */
@Composable
internal fun AboutRoute(appVersion: String, onBack: () -> Unit) {
    val linkOpener = rememberLinkOpener()
    AboutScreen(
        appVersion = appVersion,
        onBack = onBack,
        onOpenRepo = { linkOpener.openSafely("https://github.com/torrey1028/FiberSocial") },
        onOpenPrivacyPolicy = { linkOpener.openSafely("https://torrey1028.github.io/FiberSocial/") },
        onOpenTermsOfUse = { linkOpener.openSafely("https://torrey1028.github.io/FiberSocial/terms-of-use.html") },
        // Private mailto, deliberately not the public "Send feedback" flow — see the
        // param KDoc on AboutScreen. Also reported to NCMEC/Ravelry per
        // legal/child-safety-standards.html; this is just the in-app entry point.
        onReportChildSafetyConcern = {
            linkOpener.openSafely(CHILD_SAFETY_REPORT_EMAIL_URI)
        },
    )
}

/** "Blocked users" (opened from Settings, issue #410). */
@Composable
internal fun BlockedUsersRoute(
    blockedUsersStore: BlockedUsersStore?,
    moderation: ModerationViewModel,
    onBack: () -> Unit,
) {
    val blockedUsernames by collectBlockedUsernames(blockedUsersStore)
    BlockedUsersScreen(
        // Sorted so the list has a stable, predictable order — a Set's iteration
        // order isn't guaranteed, and re-sorting on every recomposition (as opposed
        // to once when the set changes) would be wasted work.
        blockedUsernames = remember(blockedUsernames) { blockedUsernames.sortedBy { it.value } },
        onBack = onBack,
        onUnblock = { username ->
            moderation.unblock(username)
        },
    )
}

/**
 * Settings. [notificationSettings] and its one-shot load stay hoisted in FeedScreen (see
 * #360 there) so the optimistic value survives leaving and re-entering Settings;
 * [onUpdateSettings] applies a transform optimistically and persists it (null, i.e. still
 * loading, is a no-op).
 */
@Composable
internal fun SettingsRoute(
    user: RavelryUser?,
    notificationSettings: NotificationSettings?,
    onUpdateSettings: ((NotificationSettings) -> NotificationSettings) -> Unit,
    themeMode: ThemeMode?,
    onThemeModeSelected: (ThemeMode) -> Unit,
    onPollCadenceChanged: (PollCadence) -> Unit,
    onRunNotificationSync: () -> Unit,
    onLogout: () -> Unit,
    onSignOutAndErase: () -> Unit,
    signOutAndEraseEnabled: Boolean,
    onBack: () -> Unit,
    // Null hides the debug-panel row (release builds).
    onOpenDebugPanel: (() -> Unit)?,
    onOpenAbout: () -> Unit,
    onOpenBlockedUsers: () -> Unit,
    onDeleteAccount: () -> Unit,
) {
    SettingsScreen(
        user = user,
        onBack = onBack,
        onSignOut = onLogout,
        onSignOutAndErase = onSignOutAndErase,
        signOutAndEraseEnabled = signOutAndEraseEnabled,
        themeMode = themeMode,
        onThemeModeSelected = onThemeModeSelected,
        // effective: a legacy stored hours value migrates to a cadence bucket rather
        // than the dialog having nothing to render. Null while loading hides the row.
        pollCadence = notificationSettings?.effectivePollCadence,
        onPollCadenceSelected = { cadence ->
            onUpdateSettings { it.copy(pollCadence = cadence) }
            // The host re-registers the periodic sync at the new cadence.
            onPollCadenceChanged(cadence)
        },
        eventRemindersEnabled = notificationSettings?.eventRemindersEnabled ?: true,
        onEventRemindersEnabledChange = { enabled ->
            onUpdateSettings { it.copy(eventRemindersEnabled = enabled) }
            // Unlike the other kinds, reminders have already-scheduled OS alarms
            // that only get cancelled/rescheduled when a sync actually runs — and the
            // next periodic one could be up to a day away (ONCE_A_DAY cadence). Force
            // it now, the same way an RSVP change already does (issue #185), so turning
            // reminders off actually silences an imminent one instead of letting it
            // fire anyway.
            onRunNotificationSync()
        },
        exactAlarmAccess = rememberExactAlarmAccess(),
        newGroupEventsEnabled = notificationSettings?.newGroupEventsEnabled ?: true,
        onNewGroupEventsEnabledChange = { enabled ->
            onUpdateSettings { it.copy(newGroupEventsEnabled = enabled) }
        },
        topicRepliesEnabled = notificationSettings?.topicRepliesEnabled ?: true,
        onTopicRepliesEnabledChange = { enabled ->
            onUpdateSettings { it.copy(topicRepliesEnabled = enabled) }
        },
        newMessagesEnabled = notificationSettings?.newMessagesEnabled ?: true,
        onNewMessagesEnabledChange = { enabled ->
            // No onRunNotificationSync() here, unlike the reminders toggle above: messages
            // schedule no OS alarms, so there's nothing already queued that a forced
            // sync would have to cancel.
            onUpdateSettings { it.copy(newMessagesEnabled = enabled) }
        },
        groupPostsEnabled = notificationSettings?.groupPostsEnabled ?: true,
        onGroupPostsEnabledChange = { enabled ->
            // No onRunNotificationSync() here, same as the messages toggle. The per-group
            // subscriptions themselves are deliberately left alone, so turning it back on
            // restores the user's choices instead of asking them to pick every group again.
            onUpdateSettings { it.copy(groupPostsEnabled = enabled) }
        },
        chatMessagesEnabled = notificationSettings?.chatMessagesEnabled ?: true,
        onChatMessagesEnabledChange = { enabled ->
            // No onRunNotificationSync(): lines come from the live connection of a joined
            // room, not from the sync. Leaving or joining a room is left alone.
            onUpdateSettings { it.copy(chatMessagesEnabled = enabled) }
        },
        // Debug panel lives in Settings (debug builds only) instead of the top bar (#207).
        onOpenDebugPanel = onOpenDebugPanel,
        onOpenAbout = onOpenAbout,
        onOpenBlockedUsers = onOpenBlockedUsers,
        onDeleteAccount = onDeleteAccount,
    )
}
