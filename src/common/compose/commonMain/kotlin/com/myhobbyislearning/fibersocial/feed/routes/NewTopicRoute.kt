package com.myhobbyislearning.fibersocial.feed.routes

import com.myhobbyislearning.fibersocial.messages.ravelryTimestamp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.myhobbyislearning.fibersocial.feed.FeedScreenModel
import com.myhobbyislearning.fibersocial.feed.NewTopicScreen
import com.myhobbyislearning.fibersocial.feed.ProjectPhotoPickerHost
import com.myhobbyislearning.fibersocial.feed.models.FeedItem
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.RavelryUser

/**
 * The new-topic composer. [onClose] clears the caller's composing flag. [onCreated]
 * receives the item to land the author in; it runs after [onClose].
 */
@Composable
internal fun NewTopicRoute(
    viewModel: FeedScreenModel,
    groups: List<Group>,
    initialGroup: Group?,
    user: RavelryUser?,
    onClose: () -> Unit,
    onCreated: (FeedItem) -> Unit,
) {
    val newTopicState by viewModel.newTopic.state.collectAsState()
    val newTopicAttachment by viewModel.newTopicImage.state.collectAsState()
    NewTopicScreen(
        groups = groups,
        initialGroup = initialGroup,
        state = newTopicState,
        attachment = newTopicAttachment,
        onImagePicked = { uri -> viewModel.attachNewTopicImage(uri) },
        onAttachmentInserted = { viewModel.newTopicImage.acknowledgeInserted() },
        onPickFromProjects = user?.username?.let { u -> { viewModel.projectPicker.open(u) } },
        onBack = {
            onClose()
            viewModel.newTopic.reset()
            viewModel.newTopicImage.reset()
            viewModel.projectPicker.dismiss()
        },
        onPost = { group, title, body, summary ->
            viewModel.newTopic.create(group.forumId, title, body, summary)
        },
        onCreated = { topic, group ->
            viewModel.newTopic.acknowledgeCreated()
            viewModel.newTopicImage.reset()
            viewModel.projectPicker.dismiss()
            // Land the author inside their new topic, and refresh so the feed
            // shows it once they navigate back.
            viewModel.topicDetail.load(topic.id)
            val item = FeedItem(
                id = topic.id,
                groupId = group.id,
                groupName = group.name,
                lastPostAt = (topic.repliedAt ?: topic.createdAt)
                    ?.let { ravelryTimestamp(it.toEpochMilliseconds()) },
                // The create response includes created_by_user; the signed-in user
                // is the same person if it ever doesn't.
                author = topic.createdByUser ?: user ?: RavelryUser(username = "unknown"),
                title = topic.title,
                bodySummary = topic.summary.orEmpty(),
                bodySummaryHtml = topic.summaryHtml.orEmpty(),
                // A just-created topic has only the opening post and the author has,
                // by definition, read it — nothing unread to scroll to.
                postCount = topic.postsCount,
            )
            viewModel.feed.refresh()
            onClose()
            onCreated(item)
        },
    )
    ProjectPhotoPickerHost(viewModel, target = viewModel.newTopicImage)
}
