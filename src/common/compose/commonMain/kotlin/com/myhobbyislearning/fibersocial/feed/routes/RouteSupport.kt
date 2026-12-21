package com.myhobbyislearning.fibersocial.feed.routes

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.myhobbyislearning.fibersocial.feed.models.Username
import com.myhobbyislearning.fibersocial.moderation.BlockedUsersStore

/**
 * The reactive blocked-username set (issue #410), collected straight from the store's
 * StateFlow so a block or unblock recomposes whichever route reads it, at once.
 *
 * Each route collects this for itself instead of FeedScreen collecting it once for all of
 * them: only the route that is on screen recomposes on a block change. No host wires the
 * store in previews and tests, hence the empty fallback.
 */
@Composable
internal fun collectBlockedUsernames(store: BlockedUsersStore?): State<Set<Username>> =
    store?.blockedUsernames?.collectAsState() ?: remember { mutableStateOf(emptySet<Username>()) }
