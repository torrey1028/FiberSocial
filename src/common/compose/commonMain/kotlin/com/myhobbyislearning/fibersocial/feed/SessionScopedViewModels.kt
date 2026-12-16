package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.auth.SessionScoped

/**
 * Every view model of the bundle, for [com.myhobbyislearning.fibersocial.auth.SessionResetter].
 * Android and iOS use this one list. A view model that is added to [FeedScreenModel] must be
 * added here; a test on Android checks that none is missing.
 */
fun FeedScreenModel.sessionScopedViewModels(): List<SessionScoped> = listOf(
    feed, groupSearch, groupPreview, topicDetail, newTopic, newTopicImage, replyImage,
    projectPicker, projectPage, userProfile, feedback, feedbackImage, events, messages,
    newEvent, eventDetail,
)
