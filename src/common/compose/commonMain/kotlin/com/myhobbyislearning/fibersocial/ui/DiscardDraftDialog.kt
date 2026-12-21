package com.myhobbyislearning.fibersocial.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * "Discard this draft?" confirmation shared by the compose screens. Each screen gives its
 * own [title] and [message]; the buttons ("Discard" / "Keep editing") are the same
 * everywhere.
 *
 * @param onDiscard The user chose to throw the draft away.
 * @param onKeepEditing The user chose to go back to the draft (button or scrim tap).
 */
@Composable
fun DiscardDraftDialog(
    title: String,
    message: String,
    onDiscard: () -> Unit,
    onKeepEditing: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AlertDialog(
        onDismissRequest = onKeepEditing,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = { TextButton(onClick = onDiscard) { Text("Discard") } },
        dismissButton = { TextButton(onClick = onKeepEditing) { Text("Keep editing") } },
        modifier = modifier,
    )
}
