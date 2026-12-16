package com.myhobbyislearning.fibersocial.feed.routes

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalUriHandler
import com.myhobbyislearning.fibersocial.feed.FeedScreenModel
import com.myhobbyislearning.fibersocial.feed.models.UserSearchResult
import com.myhobbyislearning.fibersocial.moderation.BlockedUsersStore
import com.myhobbyislearning.fibersocial.moderation.blockUserEmailUri
import com.myhobbyislearning.fibersocial.moderation.containsUsername
import com.myhobbyislearning.fibersocial.profile.UserProfileScreen
import com.myhobbyislearning.fibersocial.profile.UserProfileState
import com.myhobbyislearning.fibersocial.projects.ProjectPageScreen
import com.myhobbyislearning.fibersocial.projects.ProjectPageState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * A project page, shown over whichever screen opened it — backing out returns there
 * untouched. [state] is the non-Hidden state FeedScreen already read to decide to show this.
 */
@Composable
internal fun ProjectRoute(
    viewModel: FeedScreenModel,
    state: ProjectPageState,
    currentUsername: String?,
    blockedUsersStore: BlockedUsersStore?,
) {
    val commentsState by viewModel.projectPage.commentsState.collectAsState()
    val postState by viewModel.projectPage.postState.collectAsState()
    val pattern by viewModel.projectPage.pattern.collectAsState()
    val blockedUsernames by collectBlockedUsernames(blockedUsersStore)
    ProjectPageScreen(
        state = state,
        commentsState = commentsState,
        postState = postState,
        pattern = pattern,
        currentUsername = currentUsername,
        onBack = { viewModel.projectPage.dismiss() },
        onRetry = { viewModel.projectPage.retry() },
        onPostComment = { viewModel.projectPage.postComment(it) },
        onPostErrorShown = { viewModel.projectPage.acknowledgePostError() },
        onDeleteComment = { viewModel.projectPage.deleteComment(it) },
        onPostAcknowledged = { viewModel.projectPage.acknowledgePosted() },
        blockedUsernames = blockedUsernames,
        onScrollChanged = { link, offset -> viewModel.projectPage.saveScroll(link, offset) },
    )
}

/**
 * A user profile, shown over whichever screen opened it. [onSendMessage] receives the
 * recipient to address and opens the composer; the profile is already dismissed and the
 * compose state reset by then.
 */
@Composable
internal fun ProfileRoute(
    viewModel: FeedScreenModel,
    state: UserProfileState,
    currentUsername: String?,
    blockedUsersStore: BlockedUsersStore?,
    blockScope: CoroutineScope,
    onSendMessage: (UserSearchResult) -> Unit,
) {
    val blockedUsernames by collectBlockedUsernames(blockedUsersStore)
    val profileUriHandler = LocalUriHandler.current
    val profileUsername = (state as? UserProfileState.Loaded)?.profile?.username
    UserProfileScreen(
        state = state,
        onBack = { viewModel.userProfile.dismiss() },
        onRetry = { viewModel.userProfile.retry() },
        onOpenProject = { project -> viewModel.projectPage.open(project) },
        onGroupClick = { group ->
            viewModel.userProfile.dismiss()
            viewModel.feed.selectGroup(group)
        },
        // Block a user (issue #410) from their own profile page. Stays open after
        // blocking — blocking is complete in itself, and the header's action flips to
        // "Unblock" immediately from the same reactive blockedUsernames read.
        isBlocked = blockedUsernames.containsUsername(profileUsername),
        onBlockUser = { notifyDeveloper ->
            if (profileUsername != null) {
                blockScope.launch {
                    withContext(NonCancellable) { blockedUsersStore?.block(profileUsername) }
                }
                if (notifyDeveloper) {
                    profileUriHandler.openUri(blockUserEmailUri(profileUsername))
                }
            }
        },
        onUnblockUser = {
            if (profileUsername != null) {
                blockScope.launch {
                    withContext(NonCancellable) { blockedUsersStore?.unblock(profileUsername) }
                }
            }
        },
        // Opens the composer addressed to this person (issue #373). The profile is
        // DISMISSED rather than left underneath because the profile check in FeedScreen sits
        // above the composer's — leaving it open would swallow the composer and the button
        // would visibly do nothing.
        onSendMessage = { username ->
            val profile = (state as? UserProfileState.Loaded)?.profile
            val recipient = UserSearchResult(
                // UserProfile.id defaults to 0, which is "not supplied", not user 0.
                id = profile?.id?.takeIf { it != 0L },
                username = username,
                // Falls back to the handle so the "To:" row is never blank for a user
                // who has set no first name.
                displayName = profile?.firstName?.takeIf { it.isNotBlank() } ?: username,
                avatarUrl = profile?.avatarUrl,
            )
            viewModel.userProfile.dismiss()
            // Clears any error or stale picker state left by a previous compose, so the
            // composer opens blank exactly as the FAB entry does.
            viewModel.messages.resetCompose()
            onSendMessage(recipient)
        },
        currentUsername = currentUsername,
    )
}
