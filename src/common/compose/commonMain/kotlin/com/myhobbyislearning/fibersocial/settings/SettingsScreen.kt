package com.myhobbyislearning.fibersocial.settings

import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.ui.UiStrings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import com.myhobbyislearning.fibersocial.ui.BackScaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.materialIcon
import androidx.compose.material.icons.materialPath
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.myhobbyislearning.fibersocial.featureflags.FeatureFlags
import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import com.myhobbyislearning.fibersocial.moderation.BlockGlyph
import com.myhobbyislearning.fibersocial.notifications.PollCadence
import com.myhobbyislearning.fibersocial.notifications.pollCadenceLabel
import com.myhobbyislearning.fibersocial.ui.UserAvatar

/**
 * Settings page reached from the profile row at the bottom of the group
 * drawer (issue #9). Shows the signed-in account, the app theme, the
 * event-notification poll cadence, and lets the user sign out.
 *
 * @param pollCadence Current background-sync cadence; null while loading (the row is
 *   hidden until known to avoid flashing a wrong value).
 * @param onPollCadenceSelected Invoked with the chosen cadence.
 * @param themeMode Current theme override; null while loading (row hidden, same
 *   convention as [pollCadence]).
 * @param onThemeModeSelected Invoked with the chosen theme mode.
 * @param eventRemindersEnabled Whether reminders for RSVP'd events are on (issue #335).
 * @param onEventRemindersEnabledChange Invoked with the new value when toggled.
 * @param exactAlarmAccess Whether the app may set exact alarms. While it may not and event reminders are on, a line under
 *   the event reminders switch says reminders can arrive late, with a button to the system page.
 * @param newGroupEventsEnabled Whether "new group event" notifications are on.
 * @param onNewGroupEventsEnabledChange Invoked with the new value when toggled.
 * @param topicRepliesEnabled Whether reply notifications (My Posts) are on.
 * @param onTopicRepliesEnabledChange Invoked with the new value when toggled.
 * @param newMessagesEnabled Whether new private-message notifications are on (issue #376).
 * @param onNewMessagesEnabledChange Invoked with the new value when toggled.
 * @param groupPostsEnabled Whether group-posts notifications are on (issue #510).
 *   The master switch over the feed's per-group subscribe control — see
 *   [com.myhobbyislearning.fibersocial.notifications.SubscribedGroupsStore].
 * @param onGroupPostsEnabledChange Invoked with the new value when toggled.
 * @param chatMessagesEnabled Whether lines of a chat room you joined notify (chat-7). A master
 *   switch only: the opt-in is joining a room.
 * @param onChatMessagesEnabledChange Invoked with the new value when toggled.
 * @param onSignOut Signs out. The settings of every account stay on the device, so the
 *   same account gets them back at its next login.
 * @param onSignOutAndErase Signs out and deletes the stored settings of this account.
 * @param onOpenAbout Opens the "About FiberSocial" disclosure screen (issue #289).
 * @param onOpenBlockedUsers Opens the blocked-users manage/unblock list (issue #410).
 * @param onDeleteAccount Opens Ravelry's profile editor, where the account-deletion link
 *   lives, in the system browser, and signs out — returning from the browser should land
 *   on the login screen, not in the settings of an account that may no longer exist.
 *   Required by App Store guideline 5.1.1(v); see `ravelryAccountDeletionUrl` for why
 *   it's a link out rather than an in-app flow. The dialog in front of it says both.
 */
@Composable
fun SettingsScreen(
    user: RavelryUser?,
    onBack: () -> Unit,
    onSignOut: () -> Unit,
    // Signs out AND deletes the stored settings of this account (queue item 8). The other
    // accounts on the device keep theirs.
    onSignOutAndErase: () -> Unit = {},
    // False while no account is selected (the feed has not loaded yet): the erase would find
    // nothing to delete, so the row is off.
    signOutAndEraseEnabled: Boolean = true,
    pollCadence: PollCadence? = null,
    onPollCadenceSelected: (PollCadence) -> Unit = {},
    themeMode: ThemeMode? = null,
    onThemeModeSelected: (ThemeMode) -> Unit = {},
    eventRemindersEnabled: Boolean = true,
    onEventRemindersEnabledChange: (Boolean) -> Unit = {},
    exactAlarmAccess: ExactAlarmAccess = ExactAlarmAccess.Allowed,
    newGroupEventsEnabled: Boolean = true,
    onNewGroupEventsEnabledChange: (Boolean) -> Unit = {},
    topicRepliesEnabled: Boolean = true,
    onTopicRepliesEnabledChange: (Boolean) -> Unit = {},
    newMessagesEnabled: Boolean = true,
    onNewMessagesEnabledChange: (Boolean) -> Unit = {},
    groupPostsEnabled: Boolean = true,
    onGroupPostsEnabledChange: (Boolean) -> Unit = {},
    chatMessagesEnabled: Boolean = true,
    onChatMessagesEnabledChange: (Boolean) -> Unit = {},
    // Non-null on debug builds only: shows a "Debug panel" entry (issue #207).
    onOpenDebugPanel: (() -> Unit)? = null,
    onOpenAbout: () -> Unit = {},
    onOpenBlockedUsers: () -> Unit = {},
    onDeleteAccount: () -> Unit = {},
) {
    // Sign out is the only other tappable row on this screen and fires on a single tap
    // with no undo (issue #262) — a fat-finger tap wipes the OAuth session and, via the
    // login WebView's cookie clear, the Ravelry web session too. Confirm first, matching
    // the leave-group dialog's pattern in FeedScreen.kt.
    var confirmingSignOut by rememberSaveable { mutableStateOf(false) }
    // Same reasoning as confirmingSignOut, plus one of its own: the row hands the user
    // off to an external browser, and guideline 5.1.1(v) explicitly permits (and this
    // being irreversible, invites) a confirmation step in front of that.
    var confirmingDeleteAccount by rememberSaveable { mutableStateOf(false) }
    // The erase also has no undo: it deletes the group order, the subscriptions, the mutes and
    // the blocked users of this account from the device. Confirmed first, like the others.
    var confirmingSignOutAndErase by rememberSaveable { mutableStateOf(false) }
    // BackScaffold's backEnabled is off while a dialog is up: a back press otherwise would
    // navigate out of Settings with the dialog left dangling open, instead of the dialog's
    // own dismiss-on-back consuming it. The dialogs are composed after the scaffold so their
    // back handling registers later and wins.
    BackScaffold(
        title = UiStrings.SETTINGS,
        onBack = onBack,
        backEnabled = !confirmingSignOut && !confirmingDeleteAccount && !confirmingSignOutAndErase,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                // The Blocked users row (issue #410) pushed the bottom rows past a phone
                // screen's height, and a non-scrolling Column just cuts them off.
                .verticalScroll(rememberScrollState()),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                UserAvatar(user, size = 48.dp)
                Spacer(Modifier.width(16.dp))
                Column {
                    Text(
                        text = user?.username?.value ?: "Signed in",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = "Ravelry account",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            HorizontalDivider()
            if (themeMode != null) {
                ChoiceSettingRow(
                    icon = DarkModeIcon,
                    title = "App theme",
                    clickLabel = "Change app theme",
                    options = ThemeMode.entries,
                    selected = themeMode,
                    optionLabel = ::themeModeLabel,
                    onSelected = onThemeModeSelected,
                )
                HorizontalDivider()
            }
            if (pollCadence != null) {
                ChoiceSettingRow(
                    icon = Icons.Default.Notifications,
                    title = "Check for new events",
                    clickLabel = "Change event check frequency",
                    options = PollCadence.entries,
                    selected = pollCadence,
                    optionLabel = ::pollCadenceLabel,
                    onSelected = onPollCadenceSelected,
                )
                Text(
                    text = pollCadencePlatformNote,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    // Aligns with the row title (icon 24 + spacing 16 + padding 16).
                    modifier = Modifier.padding(start = 56.dp, end = 16.dp, bottom = 12.dp),
                )
                // Per-kind toggles (issue #335): which kinds to notify about. Orthogonal
                // to the cadence above (that's how often to check), and gated on the same
                // settings load, so they surface together once known.
                SwitchSettingRow(
                    title = "Event reminders",
                    subtitle = "Before events you've RSVP'd to",
                    checked = eventRemindersEnabled,
                    onCheckedChange = onEventRemindersEnabledChange,
                )
                if (eventRemindersEnabled && exactAlarmAccess.blocked) {
                    Column(modifier = Modifier.padding(start = 56.dp, end = 16.dp, bottom = 8.dp)) {
                        Text(
                            text = "Reminders may arrive a few minutes late. Allow \"Alarms & reminders\" for FiberSocial to get them on time.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        TextButton(onClick = exactAlarmAccess.openSettings) {
                            Text("Open alarm settings")
                        }
                    }
                }
                SwitchSettingRow(
                    title = "New group events",
                    subtitle = "When one of your groups adds an event",
                    checked = newGroupEventsEnabled,
                    onCheckedChange = onNewGroupEventsEnabledChange,
                )
                SwitchSettingRow(
                    title = "Replies to your topics",
                    subtitle = "New replies in topics you've posted in",
                    checked = topicRepliesEnabled,
                    onCheckedChange = onTopicRepliesEnabledChange,
                )
                // Unlike its siblings, this switch notifies about nothing on its own: it
                // decides whether the feed offers the per-group subscribe control at all,
                // and the subscription itself is opt-in per group (issue #510). Hence the
                // subtitle naming where the opt-in lives, rather than describing an effect
                // flipping this alone would have.
                SwitchSettingRow(
                    title = "New posts in subscribed groups",
                    subtitle = "For groups you subscribe to from the group's feed",
                    checked = groupPostsEnabled,
                    onCheckedChange = onGroupPostsEnabledChange,
                )
                // Gated by FeatureFlags.messagesEnabled (on in every build) — when off, this
                // toggle would control notifications for a destination the user cannot open.
                if (FeatureFlags.messagesEnabled) {
                    SwitchSettingRow(
                        title = UiStrings.NEW_MESSAGES,
                        subtitle = "When someone sends you a private message",
                        checked = newMessagesEnabled,
                        onCheckedChange = onNewMessagesEnabledChange,
                    )
                }
                // Like the group-posts switch, a master switch only: joining a room is the opt-in.
                SwitchSettingRow(
                    title = "Chat messages",
                    subtitle = "Lines in a chat room you joined",
                    checked = chatMessagesEnabled,
                    onCheckedChange = onChatMessagesEnabledChange,
                )
                HorizontalDivider()
            }
            onOpenDebugPanel?.let { openDebug ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = openDebug, onClickLabel = "Open debug panel", role = Role.Button)
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.Build, contentDescription = null)
                    Spacer(Modifier.width(16.dp))
                    Text(text = "Debug panel", style = MaterialTheme.typography.bodyLarge)
                }
                HorizontalDivider()
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenBlockedUsers, onClickLabel = UiStrings.BLOCKED_USERS, role = Role.Button)
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BlockGlyph()
                Spacer(Modifier.width(16.dp))
                Text(text = UiStrings.BLOCKED_USERS, style = MaterialTheme.typography.bodyLarge)
            }
            HorizontalDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenAbout, onClickLabel = UiStrings.ABOUT_FIBERSOCIAL, role = Role.Button)
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.Info, contentDescription = null)
                Spacer(Modifier.width(16.dp))
                Text(text = UiStrings.ABOUT_FIBERSOCIAL, style = MaterialTheme.typography.bodyLarge)
            }
            HorizontalDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        onClick = { confirmingSignOut = true },
                        onClickLabel = UiStrings.SIGN_OUT,
                        role = Role.Button,
                    )
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.AutoMirrored.Filled.ExitToApp,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.width(16.dp))
                Text(
                    text = UiStrings.SIGN_OUT,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            HorizontalDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        enabled = signOutAndEraseEnabled,
                        onClick = { confirmingSignOutAndErase = true },
                        onClickLabel = UiStrings.SIGN_OUT_AND_ERASE_SETTINGS,
                        role = Role.Button,
                    )
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Default.Clear,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error.copy(alpha = if (signOutAndEraseEnabled) 1f else 0.38f),
                )
                Spacer(Modifier.width(16.dp))
                Text(
                    text = UiStrings.SIGN_OUT_AND_ERASE_SETTINGS,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.error.copy(alpha = if (signOutAndEraseEnabled) 1f else 0.38f),
                )
            }
            HorizontalDivider()
            // App Store guideline 5.1.1(v) — the 2026-08-07 rejection of 1.0 (3001).
            // Last row on the screen and directly under the two Sign out rows, where the destructive
            // account actions belong together and a reviewer looking for it will find it.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        onClick = { confirmingDeleteAccount = true },
                        onClickLabel = UiStrings.DELETE_ACCOUNT,
                        role = Role.Button,
                    )
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.width(16.dp))
                Text(
                    text = UiStrings.DELETE_ACCOUNT,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }

    if (confirmingDeleteAccount) {
        AlertDialog(
            onDismissRequest = { confirmingDeleteAccount = false },
            title = { Text("Delete your Ravelry account?") },
            text = {
                // Spells out all three surprises before the hand-off: that this deletes
                // the Ravelry account itself (FiberSocial has no separate account to
                // delete), that the last step happens on Ravelry's site — including
                // *where* on that page to look, since Ravelry has no deeper URL to link
                // to — and that the app signs itself out on the way (see onDeleteAccount's
                // call site), which would otherwise read as having been logged out at
                // random by a tap that "only" opened a browser.
                Text(
                    "FiberSocial doesn't have its own accounts — you sign in with Ravelry, " +
                        "so deleting your account means deleting your Ravelry account and " +
                        "everything in it. This can't be undone.\n\n" +
                        "We'll open your Ravelry profile settings. Sign in if you're asked " +
                        "to, then use the \"delete Ravelry account\" link at the bottom of " +
                        "that page to finish.\n\n" +
                        "You'll be signed out of FiberSocial here. If you change your mind, " +
                        "nothing is deleted until you finish on Ravelry — just sign back in.",
                )
            },
            confirmButton = {
                // Tagged for the same reason as ConfirmSignOut: the row that opened this
                // dialog stays in the semantics tree behind it, so a text match on
                // "Delete account" alone would be ambiguous.
                TextButton(
                    onClick = {
                        confirmingDeleteAccount = false
                        onDeleteAccount()
                    },
                    modifier = Modifier.testTag("ConfirmDeleteAccount"),
                ) { Text("Continue to Ravelry") }
            },
            dismissButton = {
                TextButton(onClick = { confirmingDeleteAccount = false }) { Text(UiStrings.CANCEL) }
            },
        )
    }

    if (confirmingSignOutAndErase) {
        AlertDialog(
            onDismissRequest = { confirmingSignOutAndErase = false },
            title = { Text("Sign out and erase settings?") },
            text = {
                Text(
                    "This signs you out and deletes this account's settings from this device: " +
                        "your group order, group notifications, muted topics, blocked users and " +
                        "last viewed times. This can't be undone. Settings of other accounts on " +
                        "this device and the app's theme and notification options stay.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmingSignOutAndErase = false
                        onSignOutAndErase()
                    },
                    modifier = Modifier.testTag("ConfirmSignOutAndErase"),
                ) { Text("Sign out and erase") }
            },
            dismissButton = {
                TextButton(onClick = { confirmingSignOutAndErase = false }) { Text(UiStrings.CANCEL) }
            },
        )
    }

    if (confirmingSignOut) {
        AlertDialog(
            onDismissRequest = { confirmingSignOut = false },
            title = { Text("Sign out of FiberSocial?") },
            text = {
                Text(
                    "You'll need to log in again to use the app. Your settings stay on this " +
                        "device: your group order, group notifications, muted topics and blocked " +
                        "users come back when you log in again.",
                )
            },
            confirmButton = {
                // Tagged (rather than matched by its "Sign out" text alone) since the row
                // that opened this dialog shares the same label and stays in the semantics
                // tree behind the dialog, which would otherwise make the two ambiguous.
                TextButton(
                    onClick = {
                        confirmingSignOut = false
                        onSignOut()
                    },
                    modifier = Modifier.testTag("ConfirmSignOut"),
                ) { Text(UiStrings.SIGN_OUT) }
            },
            dismissButton = {
                TextButton(onClick = { confirmingSignOut = false }) { Text(UiStrings.CANCEL) }
            },
        )
    }
}


/**
 * A settings row that shows the current choice and opens a radio dialog to change it.
 * Shared by the "App theme" and "Check for new events" rows so their layout, click
 * semantics, and dialog behavior stay identical and can't drift apart in a later edit.
 * Selection is applied on radio-row tap; the dialog's only button dismisses.
 */
@Composable
private fun <T> ChoiceSettingRow(
    icon: ImageVector,
    title: String,
    clickLabel: String,
    options: List<T>,
    selected: T,
    optionLabel: (T) -> String,
    onSelected: (T) -> Unit,
) {
    var showDialog by rememberSaveable { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                onClick = { showDialog = true },
                onClickLabel = clickLabel,
                role = Role.Button,
            )
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null)
        Spacer(Modifier.width(16.dp))
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text = optionLabel(selected),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (showDialog) {
        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text(title) },
            text = {
                Column {
                    options.forEach { option ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(
                                    role = Role.RadioButton,
                                    onClick = {
                                        showDialog = false
                                        onSelected(option)
                                    },
                                )
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = option == selected,
                                onClick = null,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(optionLabel(option))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showDialog = false }) { Text(UiStrings.CANCEL) }
            },
        )
    }
}

/**
 * A settings row with a title, optional subtitle, and a trailing [Switch]. Used for the
 * per-kind notification toggles (issue #335). The whole row is [toggleable] with the
 * `Switch` role so a tap anywhere flips it and screen readers announce it as one switch;
 * the `Switch` itself takes `onCheckedChange = null` to avoid a duplicate target.
 *
 * Indented to align under the "Check for new events" section (no leading icon), reading
 * as sub-settings of the notification section rather than top-level rows.
 */
@Composable
private fun SwitchSettingRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(start = 56.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(16.dp))
        Switch(checked = checked, onCheckedChange = null)
    }
}

/**
 * Material's "Dark Mode" (crescent moon) glyph, defined inline because the app only
 * ships material-icons-core, which doesn't include it.
 */
private val DarkModeIcon: ImageVector by lazy {
    materialIcon(name = "Outlined.DarkMode") {
        materialPath {
            moveTo(12.0f, 3.0f)
            curveToRelative(-4.97f, 0.0f, -9.0f, 4.03f, -9.0f, 9.0f)
            reflectiveCurveToRelative(4.03f, 9.0f, 9.0f, 9.0f)
            reflectiveCurveToRelative(9.0f, -4.03f, 9.0f, -9.0f)
            curveToRelative(0.0f, -0.46f, -0.04f, -0.92f, -0.1f, -1.36f)
            curveToRelative(-0.98f, 1.37f, -2.58f, 2.26f, -4.4f, 2.26f)
            curveToRelative(-2.98f, 0.0f, -5.4f, -2.42f, -5.4f, -5.4f)
            curveToRelative(0.0f, -1.81f, 0.89f, -3.42f, 2.26f, -4.4f)
            curveTo(12.92f, 3.04f, 12.46f, 3.0f, 12.0f, 3.0f)
            close()
        }
    }
}

