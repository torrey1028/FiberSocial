package com.myhobbyislearning.fibersocial.feedback

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.myhobbyislearning.fibersocial.feed.AttachImageButton
import com.myhobbyislearning.fibersocial.feed.ImageAttachmentState
import com.myhobbyislearning.fibersocial.feed.InsertAttachmentEffect
import com.myhobbyislearning.fibersocial.feed.appendImageMarkdown
import com.myhobbyislearning.fibersocial.ui.BackScaffold

/**
 * "Send feedback" screen (issue #57, reduced scope): posts the user's report as a topic in
 * the FiberSocial App Support group's forum. A title field, a description box, and an
 * editable app/device info block.
 *
 * @param state Current submission state from `FeedbackViewModel`.
 * @param deviceInfo Pre-filled app/device context (see [deviceContext]); editable.
 * @param onBack Dismiss without sending.
 * @param onSend Submit (title, description, details).
 * @param onSent Acknowledge a successful send and close.
 * @param onOpenSupportGroup Open the group on Ravelry — shown when posting needs membership
 *   (stopgap until in-app join lands; see PR A / issue #57).
 * @param attachment State of the attach-screenshot upload (issue #429); its markdown is
 *   appended to the description via [InsertAttachmentEffect], same as the topic composers.
 * @param onImagePicked A device image was picked; receives the platform URI string.
 * @param onAttachmentInserted The ready markdown landed in the draft (acknowledge upstream).
 */
@Composable
fun FeedbackScreen(
    state: FeedbackState,
    deviceInfo: String,
    onBack: () -> Unit,
    onSend: (title: String, description: String, details: String) -> Unit,
    onSent: () -> Unit,
    onOpenSupportGroup: () -> Unit,
    attachment: ImageAttachmentState = ImageAttachmentState.Idle,
    onImagePicked: (String) -> Unit = {},
    onAttachmentInserted: () -> Unit = {},
) {
    var title by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var details by rememberSaveable { mutableStateOf(deviceInfo) }
    val sending = state is FeedbackState.Sending
    var showDiscardConfirm by rememberSaveable { mutableStateOf(false) }
    // Title and description are the draft. The device-info block is pre-filled, so editing it
    // is not effort worth guarding. After a send the text is posted, so there is nothing to lose.
    val hasDraft = state !is FeedbackState.Sent && (title.isNotBlank() || description.isNotBlank())
    val attemptBack = { if (hasDraft) showDiscardConfirm = true else onBack() }

    // BackScaffold ignores Back while sending (and swallows it, so Back does not fall through
    // to the Activity and background the app): leaving now would unmount this screen's collector on
    // FeedbackViewModel.state, so a Sent/Error result that lands after navigating
    // away would never surface (reset() is a no-op mid-send, but that only protects
    // the ViewModel's state — not whether anyone's still observing it).

    InsertAttachmentEffect(
        attachment = attachment,
        onInsert = { description = appendImageMarkdown(description, it) },
        onInserted = onAttachmentInserted,
    )

    BackScaffold(
        title = "Send feedback",
        onBack = attemptBack,
        backEnabled = !sending,
    ) { padding ->
        if (state is FeedbackState.Sent) {
            SentConfirmation(modifier = Modifier.padding(padding), onDone = onSent)
            return@BackScaffold
        }

        val focusManager = LocalFocusManager.current
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                // Tapping the background (anywhere outside a text field) dismisses the
                // keyboard; the fields themselves consume their own taps first.
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { focusManager.clearFocus() })
                }
                // imePadding before verticalScroll so the keyboard shrinks the scroll
                // viewport instead of covering it — keeps "Send feedback" reachable
                // while typing (issue #428).
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = "Feedback is posted as a topic in the FiberSocial App Support group on " +
                    "Ravelry. Give it a short title and describe the issue or idea — the more " +
                    "detail, the better.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // The "[App Feedback]" prefix is added silently at send time (see
            // feedbackTitle), so the field shows only what the user types.
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Title") },
                singleLine = true,
                enabled = !sending,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text("Describe the issue or idea") },
                enabled = !sending,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 160.dp),
            )

            // Screenshot uploads reuse the topic composers' attach-image flow (issue
            // #429). Device-only — no "From your projects" leg here, since feedback
            // wants screenshots, not project photos.
            Row(verticalAlignment = Alignment.CenterVertically) {
                AttachImageButton(
                    attachment = attachment,
                    enabled = !sending,
                    onImagePicked = onImagePicked,
                )
                Text(
                    text = when (attachment) {
                        is ImageAttachmentState.Error -> attachment.message
                        is ImageAttachmentState.Uploading -> "Uploading screenshot…"
                        else -> "Attach a screenshot"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (attachment is ImageAttachmentState.Error) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }

            OutlinedTextField(
                value = details,
                onValueChange = { details = it },
                label = { Text("App & device info") },
                supportingText = { Text("Included to help us reproduce it — edit or clear if you like.") },
                enabled = !sending,
                modifier = Modifier.fillMaxWidth(),
            )

            when (state) {
                is FeedbackState.NeedsMembership -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "You need to join the FiberSocial App Support group before you can " +
                            "post. Open it on Ravelry to join, then try again.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    TextButton(onClick = onOpenSupportGroup, contentPadding = PaddingValues(0.dp)) {
                        Text("Open the support group")
                    }
                }
                is FeedbackState.Error -> Text(
                    text = state.message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                else -> Unit
            }

            Button(
                onClick = { onSend(title, description, details) },
                // Gated on the upload too: sending mid-upload would post the feedback
                // without the screenshot, and the markdown would land in a draft that
                // no longer exists (mirrors NewTopicScreen's Post gate).
                enabled = !sending && title.isNotBlank() && description.isNotBlank() &&
                    attachment !is ImageAttachmentState.Uploading,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (sending) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Sending…")
                } else {
                    Text("Send feedback")
                }
            }
        }
    }

    if (showDiscardConfirm) {
        AlertDialog(
            onDismissRequest = { showDiscardConfirm = false },
            title = { Text("Discard this feedback?") },
            text = { Text("What you've written will be lost.") },
            confirmButton = {
                TextButton(onClick = { showDiscardConfirm = false; onBack() }) { Text("Discard") }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardConfirm = false }) { Text("Keep editing") }
            },
            modifier = Modifier.testTag("FeedbackDiscardConfirm"),
        )
    }
}


@Composable
private fun SentConfirmation(modifier: Modifier = Modifier, onDone: () -> Unit) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        Icon(
            Icons.Default.Check,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(56.dp),
        )
        Text(
            text = "Thanks for the feedback!",
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
        )
        Text(
            text = "Your report was posted to the FiberSocial App Support group.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Button(onClick = onDone) { Text("Done") }
    }
}
