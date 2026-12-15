package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.messages.MessagesViewModel

/**
 * Closes the two view-model-held destinations that out-rank the deep-link targets: the
 * group preview and an open message thread.
 *
 * Both render through early returns that sit above the topic and event ones in the feed
 * screen, so leaving either open swallows a notification tap (UI-F2). Lives here, not in
 * the screen, so the view-model half of the deep-link reset is testable without composing
 * the whole screen.
 */
fun closeOverlaysForDeepLink(groupPreview: GroupPreviewViewModel, messages: MessagesViewModel) {
    groupPreview.close()
    messages.closeThread()
}
