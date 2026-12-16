package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.auth.AuthToken
import com.myhobbyislearning.fibersocial.auth.TokenStorage
import com.myhobbyislearning.fibersocial.events.EventDetailViewModel
import com.myhobbyislearning.fibersocial.events.EventsViewModel
import com.myhobbyislearning.fibersocial.events.NewEventViewModel
import com.myhobbyislearning.fibersocial.feedback.FeedbackViewModel
import com.myhobbyislearning.fibersocial.messages.MessagesViewModel
import com.myhobbyislearning.fibersocial.profile.UserProfileViewModel
import com.myhobbyislearning.fibersocial.projects.ProjectPageViewModel
import com.myhobbyislearning.fibersocial.projects.ProjectPhotoPickerViewModel
import kotlinx.coroutines.CoroutineScope

/** Shared by the FeedScreen tests: real view models over one API client, no network. */
class MemoryTokens : TokenStorage {
    private var token: AuthToken? = AuthToken("t", "r", Long.MAX_VALUE, "sess=test")
    override suspend fun save(token: AuthToken) { this.token = token }
    override suspend fun load(): AuthToken? = token
    override suspend fun clear() { token = null }
}

class MemoryOrder : GroupOrderStore {
    private var order: List<Long>? = null
    override suspend fun load() = order
    override suspend fun save(order: List<Long>) { this.order = order }
}

class MemoryLastViewed : GroupLastViewedStore {
    private var map: Map<Long, Long>? = null
    override suspend fun load() = map
    override suspend fun save(lastViewed: Map<Long, Long>) { map = lastViewed }
}

class FakeFeedScreenModel(api: RavelryApiClient, scope: CoroutineScope) : FeedScreenModel {
    private val repository = FeedRepository(api)
    override val feed = FeedViewModel(repository, scope, MemoryOrder(), MemoryLastViewed())
    override val groupSearch = GroupSearchViewModel(repository, scope)
    override val groupPreview = GroupPreviewViewModel(repository, scope)
    override val topicDetail = TopicDetailViewModel(api, scope)
    override val newTopic = NewTopicViewModel(api, scope)
    override val newTopicImage = ImageAttachmentViewModel(api, scope)
    override val replyImage = ImageAttachmentViewModel(api, scope)
    override val projectPicker = ProjectPhotoPickerViewModel(api, scope)
    override val projectPage = ProjectPageViewModel(api, scope)
    override val userProfile = UserProfileViewModel(api, scope)
    override val feedback = FeedbackViewModel(api, scope)
    override val feedbackImage = ImageAttachmentViewModel(api, scope)
    override val events = EventsViewModel(api, scope)
    override val eventDetail = EventDetailViewModel(api, scope)
    override val newEvent = NewEventViewModel(api, scope)
    override val messages = MessagesViewModel(api, scope)

    override fun attachNewTopicImage(uri: String) = Unit
    override fun attachReplyImage(uri: String) = Unit
    override fun attachFeedbackImage(uri: String) = Unit
    override suspend fun ravelrySessionCookie(): String? = null
    override fun debugForceSessionExpiry() = Unit
    override fun debugForceFeedError() = Unit
}

