package com.myhobbyislearning.fibersocial.feed.routes

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.myhobbyislearning.fibersocial.feed.FeedScreenModel
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.UserSearchResult
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.moderation.BlockedUsersStore
import com.myhobbyislearning.fibersocial.moderation.ModerationViewModel
import com.myhobbyislearning.fibersocial.moderation.blockUserEmailUri
import com.myhobbyislearning.fibersocial.moderation.containsUsername
import com.myhobbyislearning.fibersocial.profile.UserProfileScreen
import com.myhobbyislearning.fibersocial.profile.UserProfileState
import com.myhobbyislearning.fibersocial.projects.ProjectPageScreen
import com.myhobbyislearning.fibersocial.projects.ProjectPageState
import com.myhobbyislearning.fibersocial.ui.rememberLinkOpener

/**
 * A project page, shown over whichever screen opened it — backing out returns there
 * untouched. [state] is the non-Hidden state FeedScreen already read to decide to show this.
 */
@Composable
internal fun ProjectRoute(
    viewModel: FeedScreenModel,
    state: ProjectPageState,
    currentUsername: Username?,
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
 * recipient to address and opens the composer. The profile stays open under the composer
 * (issue #393), so Back and a send return to it; only the compose state is reset by then.
 */
@Composable
internal fun ProfileRoute(
    viewModel: FeedScreenModel,
    state: UserProfileState,
    currentUsername: Username?,
    blockedUsersStore: BlockedUsersStore?,
    moderation: ModerationViewModel,
    onSendMessage: (UserSearchResult) -> Unit,
    onOpenGroup: (Group) -> Unit,
) {
    val blockedUsernames by collectBlockedUsernames(blockedUsersStore)
    val profileLinkOpener = rememberLinkOpener()
    val profileUsername = (state as? UserProfileState.Loaded)?.profile?.username
    UserProfileScreen(
        state = state,
        onBack = { viewModel.userProfile.dismiss() },
        onRetry = { viewModel.userProfile.retry() },
        onOpenProject = { project -> viewModel.projectPage.open(project) },
        onGroupClick = onOpenGroup,
        // Block a user (issue #410) from their own profile page. Stays open after
        // blocking — blocking is complete in itself, and the header's action flips to
        // "Unblock" immediately from the same reactive blockedUsernames read.
        isBlocked = blockedUsernames.containsUsername(profileUsername),
        onBlockUser = { notifyDeveloper ->
            if (profileUsername != null) {
                moderation.block(profileUsername)
                if (notifyDeveloper) {
                    profileLinkOpener.openSafely(blockUserEmailUri(profileUsername))
                }
            }
        },
        onUnblockUser = {
            if (profileUsername != null) {
                moderation.unblock(profileUsername)
            }
        },
        // Opens the composer addressed to this person (issue #373). The profile stays open
        // underneath: FeedScreen draws the composer over it, and Back returns here (#393).
        onSendMessage = { username ->
            val profile = (state as? UserProfileState.Loaded)?.profile
            val recipient = UserSearchResult(
                // UserProfile.id defaults to 0, which is "not supplied", not user 0.
                id = profile?.id?.takeIf { it != 0L },
                username = username,
                // Falls back to the handle so the "To:" row is never blank for a user
                // who has set no first name.
                displayName = profile?.firstName?.takeIf { it.isNotBlank() } ?: username.value,
                avatarUrl = profile?.avatarUrl,
            )
            // Clears any error or stale picker state left by a previous compose, so the
            // composer opens blank exactly as the FAB entry does.
            viewModel.messages.resetCompose()
            onSendMessage(recipient)
        },
        currentUsername = currentUsername,
    )
}
