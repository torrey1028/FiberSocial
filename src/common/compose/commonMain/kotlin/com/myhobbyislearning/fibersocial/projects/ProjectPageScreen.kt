package com.myhobbyislearning.fibersocial.projects

import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.feed.models.sameUsername
import com.myhobbyislearning.fibersocial.ui.UiStrings
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.border
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.unit.IntSize
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.myhobbyislearning.fibersocial.ui.LoadingBox
import com.myhobbyislearning.fibersocial.ui.ErrorState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil3.compose.AsyncImage
import com.myhobbyislearning.fibersocial.feed.PostBody
import com.myhobbyislearning.fibersocial.feed.html.HtmlPostParser
import com.myhobbyislearning.fibersocial.feed.html.MarkdownPostParser
import com.myhobbyislearning.fibersocial.feed.html.safeImageUrl
import com.myhobbyislearning.fibersocial.feed.relativeTimeOf
import com.myhobbyislearning.fibersocial.moderation.containsUsername
import com.myhobbyislearning.fibersocial.ui.Avatar
import com.myhobbyislearning.fibersocial.ui.DeleteConfirmDialog
import com.myhobbyislearning.fibersocial.ui.DiscardDraftDialog
import com.myhobbyislearning.fibersocial.ui.MessageComposer
import com.myhobbyislearning.fibersocial.ui.BackScaffold
import com.myhobbyislearning.fibersocial.ui.rememberLinkOpener

/**
 * In-app page for a Ravelry project (issue #103): opened when a
 * `ravelry.com/projects/{user}/{permalink}` link is tapped in a post, instead of
 * bouncing to the browser. Photos (tap for full-screen), the key facts, the owner's
 * notes, and the comment thread with a composer; an open-on-Ravelry escape hatch
 * covers everything the page doesn't show.
 */
@Composable
fun ProjectPageScreen(
    state: ProjectPageState,
    commentsState: ProjectCommentsState,
    postState: CommentPostState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onPostComment: (String) -> Unit,
    onPostErrorShown: () -> Unit,
    pattern: PatternInfo? = null,
    currentUsername: Username? = null,
    onDeleteComment: (ProjectComment) -> Unit = {},
    onPostAcknowledged: () -> Unit = {},
    blockedUsernames: Set<Username> = emptySet(),
    onScrollChanged: (ProjectLink, Int) -> Unit = { _, _ -> },
) {
    if (state is ProjectPageState.Hidden) return
    val link = when (state) {
        is ProjectPageState.Loading -> state.link
        is ProjectPageState.Loaded -> state.link
        is ProjectPageState.Error -> state.link
        is ProjectPageState.Hidden -> return
    }
    val linkOpener = rememberLinkOpener()
    // The comment draft lives here, not in the composer, so Back can see it. Keyed by link: a
    // draft belongs to one project page.
    var commentDraft by rememberSaveable(link) { mutableStateOf("") }
    var showDiscardConfirm by rememberSaveable { mutableStateOf(false) }
    // A comment that is going out or has gone out (Posted is the frame before the composer
    // clears its text) is not a draft to lose; a failed one is, and it asks.
    val attemptBack = {
        if (commentDraft.isNotBlank() &&
            postState !is CommentPostState.Sending && postState !is CommentPostState.Posted
        ) {
            showDiscardConfirm = true
        } else {
            onBack()
        }
    }

    BackScaffold(
        title = (state as? ProjectPageState.Loaded)?.project?.name ?: "Project",
        onBack = attemptBack,
    ) { padding ->
        when (state) {
            is ProjectPageState.Loading -> LoadingBox(Modifier.padding(padding))

            is ProjectPageState.Error -> ErrorState(
                message = state.message.ifBlank { "Couldn't load the project." },
                onRetry = onRetry,
                modifier = Modifier.padding(padding),
                secondaryAction = {
                    TextButton(onClick = { linkOpener.openSafely(link.webUrl) }) { Text(UiStrings.OPEN_ON_RAVELRY) }
                },
            )

            // Keyed by link: Back swaps one Loaded page for another with no Loading between,
            // so without it the previous page's scroll, photo and comment draft would carry over.
            is ProjectPageState.Loaded -> key(state.link) {
                ProjectContent(
                loaded = state,
                pattern = pattern,
                commentsState = commentsState,
                postState = postState,
                commentDraft = commentDraft,
                onCommentDraftChange = { commentDraft = it },
                currentUsername = currentUsername,
                onOpenOnRavelry = { linkOpener.openSafely(link.webUrl) },
                onPostComment = onPostComment,
                onPostErrorShown = onPostErrorShown,
                onDeleteComment = onDeleteComment,
                onPostAcknowledged = onPostAcknowledged,
                blockedUsernames = blockedUsernames,
                onScrollChanged = { onScrollChanged(state.link, it) },
                modifier = Modifier.padding(padding),
                )
            }

            is ProjectPageState.Hidden -> Unit
        }
    }

    if (showDiscardConfirm) {
        DiscardDraftDialog(
            title = "Discard this comment?",
            message = UiStrings.DRAFT_WILL_BE_LOST,
            onDiscard = { showDiscardConfirm = false; onBack() },
            onKeepEditing = { showDiscardConfirm = false },
            modifier = Modifier.testTag("CommentDiscardConfirm"),
        )
    }
}

@Composable
private fun ProjectContent(
    loaded: ProjectPageState.Loaded,
    pattern: PatternInfo?,
    commentsState: ProjectCommentsState,
    postState: CommentPostState,
    commentDraft: String,
    onCommentDraftChange: (String) -> Unit,
    currentUsername: Username?,
    onOpenOnRavelry: () -> Unit,
    onPostComment: (String) -> Unit,
    onPostErrorShown: () -> Unit,
    onDeleteComment: (ProjectComment) -> Unit,
    onPostAcknowledged: () -> Unit,
    blockedUsernames: Set<Username> = emptySet(),
    onScrollChanged: (Int) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val project = loaded.project
    // The host keeps the offset per stack entry (issue #580) and hands it back in
    // loaded.scroll when Back returns here.
    val scrollState = rememberScrollState(loaded.scroll)
    LaunchedEffect(scrollState) { snapshotFlow { scrollState.value }.collect(onScrollChanged) }
    val linkOpener = rememberLinkOpener()
    // rememberSaveable so an open full-screen photo survives rotation, matching the
    // composer text below (which is also saveable).
    var fullScreenPhoto by rememberSaveable { mutableStateOf<Int?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(16.dp),
    ) {
        if (project.photos.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Positional keys: ProjectPhoto.id defaults to 0, and two id-less
                // photos would collide as LazyRow keys.
                items(project.photos.size) { index ->
                    val photo = project.photos[index]
                    AsyncImage(
                        model = safeImageUrl(photo.mediumUrl) ?: safeImageUrl(photo.gridUrl),
                        contentDescription = "Project photo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(220.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(
                                onClickLabel = "Open photo",
                                role = Role.Button,
                            ) { fullScreenPhoto = index },
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
        }

        Text("by ${loaded.link.username}", style = MaterialTheme.typography.labelLarge)
        Spacer(Modifier.height(8.dp))

        PatternRow(project = project, pattern = pattern, onOpenPattern = { linkOpener.openSafely(it) })
        FactRow("Status", listOfNotNull(project.statusName, project.progress?.let { "$it%" }).joinToString(" · ").ifBlank { null })
        FactRow("Craft", project.craftName)
        FactRow("Started", project.started)
        FactRow("Completed", project.completed)
        FactRow("Made for", project.madeFor)
        FactRow("Size", project.size)

        if (project.tagNames.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                project.tagNames.take(4).forEach { tag ->
                    // A tag is a label, not a control: a disabled chip announced as a
                    // dimmed button the user can never activate.
                    Text(
                        text = tag,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }

        val notes = project.notes.orEmpty()
        val notesHtml = project.notesHtml.orEmpty()
        if (notes.isNotBlank() || notesHtml.isNotBlank()) {
            Spacer(Modifier.height(16.dp))
            HorizontalDivider()
            Spacer(Modifier.height(12.dp))
            Text("Notes", style = MaterialTheme.typography.titleSmall)
            Spacer(Modifier.height(8.dp))
            // Same contract as post bodies: the Markdown source is canonical, the
            // rendering resolves emoji / is the fallback (issues #102/#144).
            val document = remember(project) {
                if (notes.isNotBlank()) MarkdownPostParser.parse(notes, renderedHtml = notesHtml)
                else HtmlPostParser.parse(notesHtml)
            }
            PostBody(document = document)
        }

        Spacer(Modifier.height(16.dp))
        HorizontalDivider()
        Spacer(Modifier.height(12.dp))
        CommentsSection(
            commentsState = commentsState,
            postState = postState,
            commentDraft = commentDraft,
            onCommentDraftChange = onCommentDraftChange,
            currentUsername = currentUsername,
            onPostComment = onPostComment,
            onPostErrorShown = onPostErrorShown,
            onDeleteComment = onDeleteComment,
            onPostAcknowledged = onPostAcknowledged,
            blockedUsernames = blockedUsernames,
        )

        Spacer(Modifier.height(16.dp))
        TextButton(onClick = onOpenOnRavelry) { Text(UiStrings.OPEN_ON_RAVELRY) }
    }

    fullScreenPhoto?.let { index ->
        FullScreenPhoto(
            photos = project.photos,
            initialIndex = index,
            onDismiss = { fullScreenPhoto = null },
        )
    }
}

@Composable
private fun PatternRow(project: ProjectDetail, pattern: PatternInfo?, onOpenPattern: (String) -> Unit) {
    val name = project.patternName ?: pattern?.name
    if (name.isNullOrBlank()) return
    val author = pattern?.author?.name?.takeIf { it.isNotBlank() }
    val linkColor = MaterialTheme.colorScheme.primary
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(
            text = "Pattern",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(90.dp),
        )
        Column {
            if (pattern != null && pattern.permalink.isNotBlank()) {
                // Linked to a Ravelry database pattern → open its library page. No
                // in-app pattern screen yet, so this deliberately goes to the browser.
                val styled = buildAnnotatedString {
                    withStyle(SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)) {
                        append(name)
                    }
                }
                Text(
                    text = styled,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.clickable(
                        onClickLabel = UiStrings.OPEN_PATTERN_ON_RAVELRY,
                        role = Role.Button,
                    ) { onOpenPattern(pattern.webUrl) },
                )
            } else {
                Text(text = name, style = MaterialTheme.typography.bodyMedium)
            }
            if (author != null) {
                Text(
                    text = "by $author",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun FactRow(label: String, value: String?) {
    if (value.isNullOrBlank()) return
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(90.dp),
        )
        Text(text = value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun CommentsSection(
    commentsState: ProjectCommentsState,
    postState: CommentPostState,
    commentDraft: String,
    onCommentDraftChange: (String) -> Unit,
    currentUsername: Username?,
    onPostComment: (String) -> Unit,
    onPostErrorShown: () -> Unit,
    onDeleteComment: (ProjectComment) -> Unit,
    onPostAcknowledged: () -> Unit,
    blockedUsernames: Set<Username> = emptySet(),
) {
    Text("Comments", style = MaterialTheme.typography.titleSmall)
    Spacer(Modifier.height(8.dp))
    when (commentsState) {
        is ProjectCommentsState.Loading -> CircularProgressIndicator(modifier = Modifier.size(28.dp))
        is ProjectCommentsState.Error -> Text(
            text = commentsState.message.ifBlank { "Couldn't load comments." },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
        is ProjectCommentsState.Loaded -> {
            // Blocked authors' comments are filtered out here too — fully hidden, not
            // greyed or collapsed, same as feed cards/topic replies/messages (issue #410).
            val visibleComments = commentsState.comments.filterNot { comment ->
                blockedUsernames.containsUsername(comment.user?.username)
            }
            if (visibleComments.isEmpty()) {
                Text(
                    text = "No comments yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    visibleComments.forEach { comment ->
                        val deletable = currentUsername != null &&
                            sameUsername(comment.user?.username, currentUsername)
                        CommentRow(
                            comment = comment,
                            onDelete = if (deletable) ({ onDeleteComment(comment) }) else null,
                        )
                    }
                }
            }
        }
    }

    Spacer(Modifier.height(12.dp))
    CommentComposer(
        text = commentDraft,
        onTextChange = onCommentDraftChange,
        postState = postState,
        onPost = onPostComment,
        onErrorShown = onPostErrorShown,
        onPosted = onPostAcknowledged,
    )
}

@Composable
private fun CommentRow(comment: ProjectComment, onDelete: (() -> Unit)?) {
    var confirming by remember { mutableStateOf(false) }
    if (confirming) {
        DeleteConfirmDialog(
            itemLabel = "comment",
            container = "project",
            onConfirm = { onDelete?.invoke() },
            onDismiss = { confirming = false },
        )
    }
    Row(verticalAlignment = Alignment.Top) {
        Avatar(url = comment.user?.avatarUrl, size = 32.dp)
        Spacer(Modifier.width(8.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = comment.user?.username?.let { "@$it" } ?: UiStrings.UNKNOWN_USER_LABEL,
                    style = MaterialTheme.typography.labelMedium,
                )
                comment.createdAt?.let {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = relativeTimeOf(it),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            // Comments have no Markdown source field, only the rendered HTML.
            val document = remember(comment.id) { HtmlPostParser.parse(comment.commentHtml) }
            PostBody(document = document)
        }
        if (onDelete != null) {
            IconButton(onClick = { confirming = true }) {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = "Delete comment",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun CommentComposer(
    // Hoisted to the screen so Back can ask before a typed comment is thrown away.
    text: String,
    onTextChange: (String) -> Unit,
    postState: CommentPostState,
    onPost: (String) -> Unit,
    onErrorShown: () -> Unit,
    onPosted: () -> Unit,
) {
    val sending = postState is CommentPostState.Sending

    // Clear the field only once the comment actually posts — not eagerly on tap — so a
    // failed post keeps the user's text (which CommentPostState.Error documents).
    LaunchedEffect(postState) {
        if (postState is CommentPostState.Posted) {
            onTextChange("")
            onPosted()
        }
    }

    MessageComposer(
        text = text,
        onTextChange = {
            onTextChange(it)
            if (postState is CommentPostState.Error) onErrorShown()
        },
        sending = sending,
        placeholder = "Add a comment…",
        sendContentDescription = "Post comment",
        onSend = { onPost(text) },
        modifier = Modifier.fillMaxWidth().imePadding(),
        errorTexts = listOfNotNull((postState as? CommentPostState.Error)?.message),
    )
}

/**
 * Next zoom [scale] (clamped 1x–4x) and pan [offset] for the full-screen photo after a
 * pinch [zoom] and [pan] over a view of [size] (issue #192). Pan is clamped so the image
 * can't be dragged past its edges; zooming back to 1x recenters it.
 */
internal fun computeZoomTransform(
    scale: Float,
    offset: Offset,
    zoom: Float,
    pan: Offset,
    size: IntSize,
): Pair<Float, Offset> {
    val newScale = (scale * zoom).coerceIn(1f, 4f)
    if (newScale <= 1f) return 1f to Offset.Zero
    val maxX = size.width * (newScale - 1f) / 2f
    val maxY = size.height * (newScale - 1f) / 2f
    val newOffset = Offset(
        (offset.x + pan.x).coerceIn(-maxX, maxX),
        (offset.y + pan.y).coerceIn(-maxY, maxY),
    )
    return newScale to newOffset
}

/**
 * Full-screen photo viewer: tapping a project photo opens it large over a scrim, with a
 * horizontal pager to swipe through all of the project's photos. Tap a photo (or system
 * back / the close button) to dismiss. Shows the largest available size.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FullScreenPhoto(photos: List<ProjectPhoto>, initialIndex: Int, onDismiss: () -> Unit) {
    if (photos.isEmpty()) return
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        val pagerState = rememberPagerState(
            initialPage = initialIndex.coerceIn(0, photos.size - 1),
            pageCount = { photos.size },
        )
        // Pinch-to-zoom state for the photo on screen (issue #192). Hoisted so the pager
        // can lock horizontal paging while zoomed (handing drags to panning instead); reset
        // whenever the visible page changes so each photo opens fit-to-screen.
        var scale by remember { mutableFloatStateOf(1f) }
        var offset by remember { mutableStateOf(Offset.Zero) }
        LaunchedEffect(pagerState.currentPage) {
            scale = 1f
            offset = Offset.Zero
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.92f)),
            contentAlignment = Alignment.Center,
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier.fillMaxSize(),
                // While zoomed, a horizontal drag pans the image instead of flipping pages.
                userScrollEnabled = scale <= 1f,
            ) { page ->
                val photo = photos[page]
                val isCurrent = page == pagerState.currentPage
                val pageScale = if (isCurrent) scale else 1f
                val pageOffset = if (isCurrent) offset else Offset.Zero
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    AsyncImage(
                        model = listOf(photo.medium2Url, photo.mediumUrl, photo.smallUrl).firstNotNullOfOrNull(::safeImageUrl),
                        contentDescription = "Project photo ${page + 1}",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                scaleX = pageScale
                                scaleY = pageScale
                                translationX = pageOffset.x
                                translationY = pageOffset.y
                            }
                            .pointerInput(isCurrent) {
                                if (!isCurrent) return@pointerInput
                                // Tap while fit-to-screen dismisses; double-tap toggles 2x.
                                detectTapGestures(
                                    onTap = { if (scale <= 1f) onDismiss() },
                                    onDoubleTap = {
                                        if (scale > 1f) {
                                            scale = 1f
                                            offset = Offset.Zero
                                        } else {
                                            scale = 2f
                                        }
                                    },
                                )
                            }
                            .pointerInput(isCurrent) {
                                if (!isCurrent) return@pointerInput
                                // Consume gestures only for a pinch (2+ pointers) or once
                                // zoomed, so a plain one-finger swipe at 1x still reaches the
                                // pager and flips pages (the #192 gesture-coexistence catch).
                                awaitEachGesture {
                                    awaitFirstDown(requireUnconsumed = false)
                                    do {
                                        val event = awaitPointerEvent()
                                        val pressed = event.changes.count { it.pressed }
                                        if (pressed >= 2 || scale > 1f) {
                                            val (newScale, newOffset) = computeZoomTransform(
                                                scale = scale,
                                                offset = offset,
                                                zoom = event.calculateZoom(),
                                                pan = event.calculatePan(),
                                                size = size,
                                            )
                                            scale = newScale
                                            offset = newOffset
                                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                                        }
                                    } while (event.changes.any { it.pressed })
                                }
                            },
                    )
                }
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
            ) {
                Icon(Icons.Default.Close, contentDescription = UiStrings.CLOSE, tint = Color.White)
            }
            if (photos.size > 1) {
                Text(
                    text = "${pagerState.currentPage + 1} / ${photos.size}",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
                )
            }
        }
    }
}
