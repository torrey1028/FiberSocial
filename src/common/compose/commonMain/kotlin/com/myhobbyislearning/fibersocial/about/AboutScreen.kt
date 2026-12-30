package com.myhobbyislearning.fibersocial.about

import com.myhobbyislearning.fibersocial.ui.UiStrings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.myhobbyislearning.fibersocial.ui.BackScaffold

/**
 * "About FiberSocial" screen (issue #289), reachable from Settings. Carries the two
 * disclosures the Ravelry Application Developer and API License Agreement requires of
 * any app built on the API: a non-affiliation statement (Respect for Ravelry, clause e)
 * and a plain-language data-use disclosure (Respect for Ravelry's Users, clause a).
 *
 * The data-use copy is a description of what the app actually does, not a policy
 * decision — keep it in sync with [KeyValueTokenStorage][com.myhobbyislearning.fibersocial.auth.KeyValueTokenStorage]
 * (encrypted token/session storage), the plain [KeyValueStore][com.myhobbyislearning.fibersocial.storage.KeyValueStore]-backed
 * settings stores (theme, group order, notification settings), and
 * [NotificationState][com.myhobbyislearning.fibersocial.notifications.NotificationState] (the local
 * event/reminder record) if any of those change shape.
 *
 * @param appVersion Installed version line, from [formatAppVersion]. Plain text, shown as given.
 * @param onBack Return to Settings.
 * @param onOpenRepo Open the GitHub repo in the platform browser.
 * @param onOpenPrivacyPolicy Open the hosted privacy policy (legal/privacy-policy.html,
 *   published via GitHub Pages) in the platform browser.
 * @param onOpenTermsOfUse Open the hosted terms of use (legal/terms-of-use.html, published via
 *   GitHub Pages) in the platform browser — the same document the pre-login terms gate
 *   (issue #408) links to, surfaced here too so an already-logged-in user can re-read it.
 * @param onReportChildSafetyConcern Open a private, pre-addressed email to report a child
 *   safety concern. Deliberately separate from "Send feedback" (FeedbackScreen), which posts
 *   publicly to a Ravelry forum topic — wrong channel for something this sensitive. Satisfies
 *   Play Console's Child Safety Standards requirement for an in-app reporting path reachable
 *   without leaving the app; Google's own guidance explicitly allows a support email for this.
 */
@Composable
fun AboutScreen(
    appVersion: String,
    onBack: () -> Unit,
    onOpenRepo: () -> Unit,
    onOpenPrivacyPolicy: () -> Unit,
    onOpenTermsOfUse: () -> Unit,
    onReportChildSafetyConcern: () -> Unit,
) {
    BackScaffold(title = UiStrings.ABOUT_FIBERSOCIAL, onBack = onBack) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = "FiberSocial is an independent, unofficial app for Ravelry. It is not " +
                    "created by, operated by, affiliated with, or endorsed by Ravelry — it's a " +
                    "third-party client built by an outside developer using Ravelry's public API " +
                    "and website. \"Ravelry\" belongs to its own owners.",
                style = MaterialTheme.typography.bodyMedium,
            )

            HorizontalDivider()

            Text(
                text = "How FiberSocial uses your data",
                style = MaterialTheme.typography.titleMedium,
            )

            Text(
                text = "FiberSocial talks directly to Ravelry using your own Ravelry account — " +
                    "there is no FiberSocial server in between. Most requests use an OAuth token " +
                    "for Ravelry's API; a handful of actions Ravelry's API doesn't expose (like " +
                    "event pages) instead reuse your Ravelry website session, the same way your " +
                    "browser would.",
                style = MaterialTheme.typography.bodyMedium,
            )

            Text(
                text = "Your OAuth token and Ravelry session are stored on your device in " +
                    "encrypted storage (on Android, encrypted with a key held in the Android " +
                    "Keystore; on iOS, the Keychain) so you don't have to log in every time.",
                style = MaterialTheme.typography.bodyMedium,
            )

            Text(
                text = "App preferences — theme, group order, muted topics, and notification " +
                    "settings — and your block list are kept in ordinary on-device settings " +
                    "storage. They can be part of your own Google or iCloud backup. Your OAuth " +
                    "token stays on this device and is not copied to another phone.",
                style = MaterialTheme.typography.bodyMedium,
            )

            Text(
                text = "To detect new events, posts, and messages, and to remind you about the " +
                    "events you're attending, the app keeps a small local record on your device. " +
                    "It's used only to avoid re-notifying you and to schedule reminders. Your " +
                    "messages themselves are not saved on the device.",
                style = MaterialTheme.typography.bodyMedium,
            )

            Text(
                text = "When you open Messages, the app gets your Ravelry private messages " +
                    "from Ravelry and keeps them only in memory while it runs. Message " +
                    "notifications show the sender's username and the subject (or a count). " +
                    "Your block list is kept by the app, not by Ravelry.",
                style = MaterialTheme.typography.bodyMedium,
            )

            Text(
                text = "The app sends nothing to the developer or any third party on its own. " +
                    "Feedback you choose to send is posted publicly in the FiberSocial App " +
                    "Support group on Ravelry, with any picture you attach and your app " +
                    "version, device model and OS version unless you remove them. The app has " +
                    "no analytics or tracking.",
                style = MaterialTheme.typography.bodyMedium,
            )

            HorizontalDivider()

            Text(text = appVersion, style = MaterialTheme.typography.bodyMedium)

            TextButton(onClick = onOpenPrivacyPolicy, contentPadding = PaddingValues(0.dp)) {
                Text("Privacy Policy")
            }

            TextButton(onClick = onOpenTermsOfUse, contentPadding = PaddingValues(0.dp)) {
                Text("Terms of Use")
            }

            TextButton(onClick = onReportChildSafetyConcern, contentPadding = PaddingValues(0.dp)) {
                Text("Report a child safety concern")
            }

            TextButton(onClick = onOpenRepo, contentPadding = PaddingValues(0.dp)) {
                Text("View source on GitHub")
            }
        }
    }
}

/**
 * The About screen's version line. [versionName] and [build] come from the platform (Android
 * `BuildConfig`, iOS main bundle) and are shown as they are, so a dev build shows its own values.
 */
fun formatAppVersion(versionName: String, build: String): String = "Version $versionName (build $build)"
