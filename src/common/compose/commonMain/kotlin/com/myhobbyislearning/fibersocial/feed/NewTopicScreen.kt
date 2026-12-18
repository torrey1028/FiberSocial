package com.myhobbyislearning.fibersocial.feed

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.Topic
import com.myhobbyislearning.fibersocial.ui.ErrorText
import com.myhobbyislearning.fibersocial.ui.SendingSpinner
import com.myhobbyislearning.fibersocial.ui.BackScaffold

/**
 * Floor for the post body field inside the scrollable form (issue #432) — same role
 * as NewMessageScreen's body floor; keep the two composers' floors in step.
 */
private val BODY_MIN_HEIGHT = 200.dp

/**
 * Full-screen composer for starting a new topic in one of the user's groups.
 *
 * The group picker defaults to [initialGroup] (the feed's current drawer filter);
 * with no filter active the user must pick a group before Post enables. Fields keep
 * their text on failure and the screen only navigates away once the topic is
 * confirmed created ([NewTopicState.Created]), mirroring the reply composer.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewTopicScreen(
    groups: List<Group>,
    initialGroup: Group?,
    state: NewTopicState,
    onBack: () -> Unit,
    onPost: (Group, String, String, String) -> Unit,
    onCreated: (Topic, Group) -> Unit,
    attachment: ImageAttachmentState = ImageAttachmentState.Idle,
    onImagePicked: (String) -> Unit = {},
    onAttachmentInserted: () -> Unit = {},
    onPickFromProjects: (() -> Unit)? = null,
) {
    // Group is not Saveable; survives recomposition, not process death — acceptable
    // for a modal composer, and title/summary/body (the real typing effort) do survive.
    var group by remember { mutableStateOf(initialGroup) }
    var title by rememberSaveable { mutableStateOf("") }
    var summary by rememberSaveable { mutableStateOf("") }
    var body by rememberSaveable { mutableStateOf("") }
    val sending = state is NewTopicState.Sending
    var showDiscardConfirm by rememberSaveable { mutableStateOf(false) }
    // Only typed text is a draft. The group is not: it often comes from the feed's drawer
    // filter, not from the user's effort, so leaving with it alone should not ask.
    val hasDraft = title.isNotBlank() || summary.isNotBlank() || body.isNotBlank()
    val attemptBack = { if (hasDraft) showDiscardConfirm = true else onBack() }

    // BackScaffold ignores Back while sending (and swallows it, so Back does not fall through
    // to the Activity and background the app): leaving now would unmount this screen's collector on
    // NewTopicViewModel.state, so a Created/Error result that lands after navigating
    // away would never trigger onCreated or surface an error (reset() is a no-op
    // mid-send, but that only protects the ViewModel's state — not whether anyone's
    // still observing it).

    InsertAttachmentEffect(
        attachment = attachment,
        onInsert = { body = appendImageMarkdown(body, it) },
        onInserted = onAttachmentInserted,
    )

    LaunchedEffect(state) {
        if (state is NewTopicState.Created) {
            // group is remembered, not saveable — an activity recreation between
            // posting and this effect firing can reset it to initialGroup (possibly
            // null). Recover it from the created topic's forumId in that case.
            val created = group ?: groups.firstOrNull { it.forumId == state.topic.forumId }
            created?.let { onCreated(state.topic, it) }
        }
    }

    BackScaffold(
        title = "New topic",
        onBack = attemptBack,
        backEnabled = !sending,
        actions = {
            if (sending) {
                SendingSpinner()
            } else {
                TextButton(
                    onClick = { group?.let { onPost(it, title, body, summary) } },
                    // Gated on the upload too: posting mid-upload would create the
                    // topic without the image, and the markdown would land in a
                    // draft that no longer exists.
                    enabled = group != null && title.isNotBlank() && body.isNotBlank() &&
                        attachment !is ImageAttachmentState.Uploading,
                ) { Text("Post") }
            }
        },
    ) { padding ->
        // Scrollable so the form degrades gracefully when the keyboard halves the screen
        // (issue #432): without it the weighted body field collapsed to zero height and
        // the attach row sat where the field should be.
        val scrollState = rememberScrollState()
        // The error renders at the top of the scrollable form, but typing auto-scrolls
        // down to the body cursor — without this a failed post can surface entirely
        // above the fold, looking like the Post button did nothing.
        LaunchedEffect(state) {
            if (state is NewTopicState.Error) scrollState.animateScrollTo(0)
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            if (state is NewTopicState.Error) {
                ErrorText(
                    text = state.message.ifBlank { "Couldn't create the topic. Try again." },
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }

            var groupMenuExpanded by remember { mutableStateOf(false) }
            ExposedDropdownMenuBox(
                expanded = groupMenuExpanded,
                onExpandedChange = { if (!sending) groupMenuExpanded = it },
            ) {
                OutlinedTextField(
                    value = group?.name.orEmpty(),
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Group") },
                    placeholder = { Text("Choose a group") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = groupMenuExpanded) },
                    enabled = !sending,
                    modifier = Modifier.fillMaxWidth().menuAnchor(),
                )
                ExposedDropdownMenu(
                    expanded = groupMenuExpanded,
                    onDismissRequest = { groupMenuExpanded = false },
                ) {
                    groups.forEach { candidate ->
                        DropdownMenuItem(
                            text = { Text(candidate.name) },
                            onClick = {
                                group = candidate
                                groupMenuExpanded = false
                            },
                        )
                    }
                }
            }

            OutlinedTextField(
                value = title,
                // Hard clamp rather than error state: Ravelry rejects longer titles anyway.
                onValueChange = { title = it.take(NewTopicViewModel.MAX_TITLE_LENGTH) },
                label = { Text("Title") },
                singleLine = true,
                enabled = !sending,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )

            OutlinedTextField(
                value = summary,
                onValueChange = { summary = it },
                label = { Text("Summary (optional)") },
                placeholder = { Text("A short blurb shown in the topic list") },
                singleLine = true,
                enabled = !sending,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )

            OutlinedTextField(
                value = body,
                onValueChange = { body = it },
                label = { Text("Your post") },
                placeholder = { Text("Write your post…") },
                enabled = !sending,
                // A minimum rather than weight(1f): weight is illegal inside a scrollable
                // column (unbounded height), and a fixed floor keeps the field usable
                // however little room the keyboard leaves. The field grows with its text.
                // padding before heightIn so the floor bounds the field itself, not
                // field-plus-padding (the other order silently shaves 8.dp off it).
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .heightIn(min = BODY_MIN_HEIGHT),
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                AttachImageButton(
                    attachment = attachment,
                    enabled = !sending,
                    onImagePicked = onImagePicked,
                    onPickFromProjects = onPickFromProjects,
                )
                if (attachment is ImageAttachmentState.Error) {
                    Text(
                        text = attachment.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
    }

    if (showDiscardConfirm) {
        AlertDialog(
            onDismissRequest = { showDiscardConfirm = false },
            title = { Text("Discard this topic?") },
            text = { Text("What you've written will be lost.") },
            confirmButton = {
                TextButton(onClick = { showDiscardConfirm = false; onBack() }) { Text("Discard") }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardConfirm = false }) { Text("Keep editing") }
            },
            modifier = Modifier.testTag("TopicDiscardConfirm"),
        )
    }
}
