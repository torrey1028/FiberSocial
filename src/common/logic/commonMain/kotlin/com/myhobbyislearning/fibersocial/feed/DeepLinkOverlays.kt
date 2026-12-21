package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.messages.MessagesViewModel
import com.myhobbyislearning.fibersocial.projects.ProjectPageViewModel

/**
 * Closes the view-model-held destinations that out-rank the deep-link targets: the
 * group preview, an open message thread and the project page with every page stacked
 * under it (a plain `dismiss()` would only go back one page).
 *
 * The message thread (layer 70) and the project page (an early return above every stack
 * screen) draw over the topic and event screens. The group preview (layer 50) draws over
 * event detail and the feed, but under a topic. So leaving any of them open swallows a
 * notification tap for at least one link kind (UI-F2). Lives here, not in the screen, so
 * the view-model half of the deep-link reset is testable without composing the whole
 * screen.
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
