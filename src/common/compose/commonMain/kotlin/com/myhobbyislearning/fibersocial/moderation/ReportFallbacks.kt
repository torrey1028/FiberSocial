package com.myhobbyislearning.fibersocial.moderation

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.myhobbyislearning.fibersocial.ui.UiStrings

/**
 * Ravelry's own public "report a violation of the community guidelines" contact form —
 * reachable signed out, and the only report route to Ravelry that doesn't depend on this
 * app's scraping of their login-walled flag form (issue #467). The app has no flag form
 * for a private message, so for a message it is the only route to Ravelry.
 */
internal const val RAVELRY_REPORT_VIOLATION_URL =
    "https://www.ravelry.com/contact?question=i_want_to_report_a_violation_of_the_ravelry_community_guidelines"

/**
 * The "Report to Ravelry on the web" link of the report dialogs (post and message).
 * [onClick] opens [RAVELRY_REPORT_VIOLATION_URL]; the caller does it, so it can also run
 * a step of its own first (the message dialog's "Also block this sender").
 */
@Composable
internal fun ReportOnRavelryWebButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    TextButton(
        onClick = onClick,
        contentPadding = PaddingValues(0.dp),
        modifier = modifier.testTag("ReportOnRavelryWeb"),
    ) {
        Text(UiStrings.REPORT_ON_RAVELRY_WEB)
    }
}

/**
 * The "report to app developer" link of the report dialogs (post and message). [onClick]
 * opens the pre-addressed draft (see `DeveloperContact.kt`), which the user sends themself.
 */
@Composable
internal fun ReportToDeveloperButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TextButton(
        onClick = onClick,
        contentPadding = PaddingValues(0.dp),
        modifier = modifier.testTag("ReportToDeveloper"),
    ) {
        Text(label)
    }
}
