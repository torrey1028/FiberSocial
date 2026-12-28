package com.myhobbyislearning.fibersocial.chat

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.messages.BlockSenderOption
import com.myhobbyislearning.fibersocial.moderation.RAVELRY_REPORT_VIOLATION_URL
import com.myhobbyislearning.fibersocial.moderation.ReportOnRavelryWebButton
import com.myhobbyislearning.fibersocial.moderation.ReportToDeveloperButton
import com.myhobbyislearning.fibersocial.moderation.reportChatLineEmailUri
import com.myhobbyislearning.fibersocial.ui.UiStrings
import com.myhobbyislearning.fibersocial.ui.rememberLinkOpener

/** Label of the chat report dialog's block option. */
internal const val ALSO_BLOCK_USER_LABEL = "Also block this user"

/** The name of the action that opens the line menu without a long press (TalkBack's actions list). */
internal const val CHAT_LINE_ACTIONS_LABEL = "Report or block"

/**
 * What the user can do with another member's chat line: report it, or block its author.
 *
 * @property groupName The group's name, for the developer email.
 * @property currentUsername The signed-in user. Their own lines have no menu. When it is null
 *   (not known yet) every member line has the menu, so that Report stays reachable, but Block
 *   (and "Also block this user") is left out, because a line could be the user's own.
 * @property onBlock Blocks the user. Called after the user confirmed the block dialog, or ticked
 *   "Also block this user" and chose a report route.
 */
class ChatLineActions(
    val groupName: String,
    val currentUsername: Username?,
    val onBlock: (Username) -> Unit,
)

/**
 * The "Report chat line" dialog. It offers the two routes of the private-message report
 * ([com.myhobbyislearning.fibersocial.messages.ReportMessageDialog]): Ravelry's public
 * guidelines-violation contact page, and a pre-addressed email to the app developer. Neither
 * sends anything by itself. The site has no report request for a chat line (see the chat plan,
 * "Moderation design"), and a member's line cannot be removed by the app, so the text says that.
 *
 * "Also block this user" uses the local block list. The block happens when the user picks a
 * route, before the route opens, as in the message dialog.
 */
@Composable
internal fun ReportChatLineDialog(
    line: ChatMessage,
    author: Username,
    groupName: String,
    chatId: Long,
    onBlock: (Username) -> Unit,
    onDismiss: () -> Unit,
    canBlock: Boolean = true,
) {
    val linkOpener = rememberLinkOpener()
    var alsoBlock by rememberSaveable(line.id) { mutableStateOf(false) }
    val report = { uri: String ->
        if (alsoBlock) onBlock(author)
        onDismiss()
        linkOpener.openSafely(uri)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("ReportChatLineDialog"),
        title = { Text("Report chat line") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            ) {
                Text(
                    "FiberSocial can't send a report for chat lines to Ravelry directly, and " +
                        "it can't remove a line. Report this line on Ravelry's contact page or " +
                        "by email to the app developer. You send the report yourself from there.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                ReportOnRavelryWebButton(onClick = { report(RAVELRY_REPORT_VIOLATION_URL) })
                ReportToDeveloperButton(
                    label = UiStrings.REPORT_TO_DEVELOPER,
                    onClick = { report(reportChatLineEmailUri(groupName, chatId, line)) },
                )
                if (canBlock) {
                    HorizontalDivider()
                    BlockSenderOption(
                        sender = author,
                        checked = alsoBlock,
                        onCheckedChange = { alsoBlock = it },
                        label = ALSO_BLOCK_USER_LABEL,
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(UiStrings.CANCEL) } },
    )
}
