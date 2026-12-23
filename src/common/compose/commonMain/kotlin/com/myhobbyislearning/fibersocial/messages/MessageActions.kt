package com.myhobbyislearning.fibersocial.messages

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.myhobbyislearning.fibersocial.ui.UiStrings
import kotlinx.coroutines.flow.Flow

/** The menu item that opens [ReportMessageDialog]; the ellipsis says a dialog follows. */
internal const val REPORT_MESSAGE_MENU_ITEM = "${UiStrings.REPORT_MESSAGE}…"

/**
 * What the user can do with one conversation (issue #374 follow-up: Ravelry's archive and
 * delete). Handed to the list row menu and the thread overflow menu, so both offer the same
 * actions with the same wording.
 *
 * @property saved Whether the conversation is in the Saved view. Decides between "Save" and
 *   "Move to inbox".
 * @property onToggleSaved Saves the conversation, or moves it back to the inbox.
 * @property canToggleSaved Whether "Save" / "Move to inbox" applies. False hides the item: a
 *   conversation with only sent messages has nothing Ravelry can file.
 * @property canMarkUnread Whether "Mark unread" applies. False hides the item.
 * @property onMarkUnread Marks its received messages unread.
 * @property onDelete Deletes it. Only called after the user confirmed.
 * @property report What "Report message…" reports: the newest received message. Null hides
 *   the item: a conversation with only sent messages has nothing to report.
 */
class MessageThreadActions(
    val saved: Boolean,
    val onToggleSaved: () -> Unit,
    val canMarkUnread: Boolean,
    val onMarkUnread: () -> Unit,
    val onDelete: () -> Unit,
    val canToggleSaved: Boolean = true,
    val report: MessageReportTarget? = null,
)

/**
 * The action items of a conversation menu. Call from inside a `DropdownMenu`;
 * [onDismissMenu] closes it. Save and Mark unread close the menu and run. Delete calls
 * [onRequestDelete] only: the caller shows [ConfirmDeleteConversation] outside the menu,
 * which closes the menu once the dialog shows. Report works the same way with
 * [onRequestReport] and [ReportMessageFromMenu].
 */
@Composable
internal fun MessageThreadActionItems(
    actions: MessageThreadActions,
    onDismissMenu: () -> Unit,
    onRequestDelete: () -> Unit,
    onRequestReport: () -> Unit = {},
) {
    if (actions.canToggleSaved) {
        DropdownMenuItem(
            text = { Text(if (actions.saved) UiStrings.MOVE_TO_INBOX else UiStrings.SAVE) },
            modifier = Modifier.testTag("ThreadActionSave"),
            onClick = {
                onDismissMenu()
                actions.onToggleSaved()
            },
        )
    }
    if (actions.canMarkUnread) {
        DropdownMenuItem(
            text = { Text(UiStrings.MARK_UNREAD) },
            modifier = Modifier.testTag("ThreadActionMarkUnread"),
            onClick = {
                onDismissMenu()
                actions.onMarkUnread()
            },
        )
    }
    if (actions.report != null) {
        DropdownMenuItem(
            text = { Text(REPORT_MESSAGE_MENU_ITEM) },
            modifier = Modifier.testTag("ThreadActionReport"),
            onClick = onRequestReport,
        )
    }
    DropdownMenuItem(
        text = { Text(UiStrings.DELETE_CONVERSATION) },
        modifier = Modifier.testTag("ThreadActionDelete"),
        onClick = onRequestDelete,
    )
}

/**
 * The delete confirmation of a conversation menu. Shown outside the menu, it calls
 * [onShown] (which closes the menu) after the dialog is up. When the menu closed in the
 * same frame as the dialog opened, the tap on Delete also opened the profile link under
 * the menu (seen on a OnePlus 9 Pro).
 */
@Composable
internal fun ConfirmDeleteConversation(
    onShown: () -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    DeleteConversationDialog(onConfirm = onConfirm, onDismiss = onDismiss)
    LaunchedEffect(Unit) { onShown() }
}

/** Ravelry has no undelete, so the delete is confirmed first. */
@Composable
internal fun DeleteConversationDialog(onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("DeleteConversationDialog"),
        title = { Text("Delete this conversation?") },
        text = {
            Text(
                "Every message in it is deleted from your mailbox, the ones you received " +
                    "and the ones you sent. This can't be undone.",
            )
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                modifier = Modifier.testTag("ConfirmDeleteConversation"),
            ) {
                Text(UiStrings.DELETE)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(UiStrings.CANCEL) } },
    )
}

/**
 * Shows each finished thread action as a snackbar. A save offers Undo, which calls
 * [onUndoSave] with the saved message ids.
 */
@Composable
fun MessageActionSnackbars(
    events: Flow<MessageActionEvent>,
    hostState: SnackbarHostState,
    onUndoSave: (List<Long>) -> Unit,
) {
    LaunchedEffect(events) {
        events.collect { event ->
            val text = when (event.kind) {
                MessageActionKind.SAVED -> "Conversation saved"
                MessageActionKind.MOVED_TO_INBOX -> "Moved to inbox"
                MessageActionKind.DELETED -> "Conversation deleted"
                MessageActionKind.MARKED_UNREAD -> "Marked unread"
                MessageActionKind.FAILED -> "Couldn't update the conversation. Try again."
                MessageActionKind.PARTIALLY_FAILED -> "Some messages couldn't be updated."
            }
            val undo = event.kind == MessageActionKind.SAVED && event.undoIds.isNotEmpty()
            val result = hostState.showSnackbar(
                message = text,
                actionLabel = if (undo) UiStrings.UNDO else null,
                duration = if (undo) SnackbarDuration.Long else SnackbarDuration.Short,
            )
            if (undo && result == SnackbarResult.ActionPerformed) onUndoSave(event.undoIds)
        }
    }
}
