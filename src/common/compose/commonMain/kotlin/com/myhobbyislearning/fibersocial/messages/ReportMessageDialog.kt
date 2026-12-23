package com.myhobbyislearning.fibersocial.messages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.moderation.RAVELRY_REPORT_VIOLATION_URL
import com.myhobbyislearning.fibersocial.moderation.ReportOnRavelryWebButton
import com.myhobbyislearning.fibersocial.moderation.ReportToDeveloperButton
import com.myhobbyislearning.fibersocial.moderation.reportMessageEmailUri
import com.myhobbyislearning.fibersocial.ui.UiStrings
import com.myhobbyislearning.fibersocial.ui.rememberLinkOpener

/** Label of the dialog's block option. */
internal const val ALSO_BLOCK_SENDER_LABEL = "Also block this sender"

/**
 * What Report refers to in a conversation: its newest received message and who sent it.
 *
 * @property message The message being reported.
 * @property sender Who sent it, for the developer email and the block option. Null when
 *   Ravelry named nobody; the dialog then offers no block option.
 * @property onBlockSender Blocks [sender]. Called only when the user ticked the block
 *   option and then chose a report route.
 */
class MessageReportTarget(
    val message: Message,
    val sender: Username?,
    val onBlockSender: () -> Unit,
)

/**
 * The "Report message" dialog (Apple Guideline 1.2 / Play UGC policy: a way to flag
 * objectionable content, here in private messages). The message counterpart of
 * [com.myhobbyislearning.fibersocial.feed.ReportPostDialog].
 *
 * Ravelry has no flag form for a private message (its web messages UI offers save,
 * delete, mark read/unread and reply only; posts have `prepare_flag`), so this dialog
 * offers the post dialog's two fallback routes only: Ravelry's public guidelines-violation
 * contact page, and the pre-addressed email to the app developer. Neither sends anything
 * by itself: each opens a page or a draft that the user completes and sends.
 *
 * "Also block this sender" uses the app's local block list (the same as the post menu's
 * Block). The block happens when the user picks a route, before the route opens.
 */
@Composable
internal fun ReportMessageDialog(target: MessageReportTarget, onDismiss: () -> Unit) {
    val linkOpener = rememberLinkOpener()
    var blockSender by rememberSaveable(target.message.id) { mutableStateOf(false) }
    val report = { uri: String ->
        if (blockSender && target.sender != null) target.onBlockSender()
        onDismiss()
        linkOpener.openSafely(uri)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("ReportMessageDialog"),
        title = { Text(UiStrings.REPORT_MESSAGE) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                Text(
                    "Ravelry has no report form for private messages. Report this message " +
                        "on Ravelry's contact page or by email to the app developer. " +
                        "You send the report yourself from there.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                ReportOnRavelryWebButton(onClick = { report(RAVELRY_REPORT_VIOLATION_URL) })
                ReportToDeveloperButton(
                    label = UiStrings.REPORT_TO_DEVELOPER,
                    onClick = { report(reportMessageEmailUri(target.message, target.sender)) },
                )
                val sender = target.sender
                if (sender != null) {
                    HorizontalDivider()
                    BlockSenderOption(
                        sender = sender,
                        checked = blockSender,
                        onCheckedChange = { blockSender = it },
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(UiStrings.CANCEL) } },
    )
}

/**
 * The block option of [ReportMessageDialog]: one toggleable row, so a screen reader reads
 * the label and the checked state together.
 */
@Composable
private fun BlockSenderOption(
    sender: Username,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Checkbox, onValueChange = onCheckedChange)
            .testTag("ReportAlsoBlockSender"),
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Column {
            Text(ALSO_BLOCK_SENDER_LABEL)
            Text(
                "Hides @$sender's messages and posts. You can unblock them in " +
                    "Settings → ${UiStrings.BLOCKED_USERS}.",
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

/**
 * [ReportMessageDialog] opened from a conversation menu. Like [ConfirmDeleteConversation],
 * it calls [onShown] (which closes the menu) after the dialog is up, so the tap on Report
 * cannot also reach what lies under the menu.
 */
@Composable
internal fun ReportMessageFromMenu(
    target: MessageReportTarget,
    onShown: () -> Unit,
    onDismiss: () -> Unit,
) {
    ReportMessageDialog(target = target, onDismiss = onDismiss)
    LaunchedEffect(Unit) { onShown() }
}
