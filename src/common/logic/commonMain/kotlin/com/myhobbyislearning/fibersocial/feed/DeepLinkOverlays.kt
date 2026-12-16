package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.messages.MessagesViewModel
import com.myhobbyislearning.fibersocial.projects.ProjectPageViewModel

/**
 * Closes the view-model-held destinations that out-rank the deep-link targets: the
 * group preview, an open message thread and the project page with every page stacked
 * under it (a plain `dismiss()` would only go back one page).
 *
 * Both render through early returns that sit above the topic and event ones in the feed
 * screen, so leaving either open swallows a notification tap (UI-F2). Lives here, not in
 * the screen, so the view-model half of the deep-link reset is testable without composing
 * the whole screen.
 */
fun closeOverlaysForDeepLink(
    groupPreview: GroupPreviewViewModel,
    messages: MessagesViewModel,
    projectPage: ProjectPageViewModel,
) {
    groupPreview.close()
    messages.closeThread()
    projectPage.close()
}
