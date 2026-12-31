package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.ui.UiStrings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.myhobbyislearning.fibersocial.ui.AppBranding
import com.myhobbyislearning.fibersocial.ui.PullToRefreshBox
import kotlinx.coroutines.launch

/**
 * Full-page loading screen shown while the initial feed (groups) loads (issue #233).
 * Mirrors the login screen — logo, name, tagline — with a spinner in place of the button,
 * so the launch experience is a deliberate loading page rather than half-built chrome.
 */
@Composable
internal fun LaunchLoadingScreen() {
    // The theme sets colors but no background (FiberSocialTheme has no Surface), and this
    // screen renders before the feed's Scaffold — so it needs its own themed surface, or
    // it falls through to the raw window background (wrong in both light and dark). #233
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            AppBranding()
            Spacer(modifier = Modifier.height(48.dp))
            CircularProgressIndicator()
        }
    }
}

/**
 * Full-screen feed error with a working way out: a Retry button (and, via the
 * surrounding [PullToRefreshBox], pull-to-refresh) that re-runs the initial load.
 * The scroll modifier exists for the pull gesture — pull-to-refresh only engages on
 * a nested-scrolling child, and this content never fills a screen on its own.
 */
@Composable
internal fun FeedErrorState(
    rawMessage: String,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val message = if (rawMessage.contains("403") || rawMessage.contains("401")) {
        UiStrings.SESSION_EXPIRED
    } else {
        "Couldn't load the feed. Check your connection and try again."
    }
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = message,
            color = MaterialTheme.colorScheme.error,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 32.dp),
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = onRetry) { Text(UiStrings.RETRY) }
    }
}

/**
 * Shown in place of the topic list when the "unread only" filter (issue #210) has
 * nothing to show — every topic currently loaded for this group has already been read.
 * Scrollable (like [FeedErrorState]) so the surrounding [PullToRefreshBox] still has a
 * nested-scrolling child to engage pull-to-refresh on.
 *
 * Replacing [FeedList] here means its own scroll-triggered pagination never mounts, so
 * when [hasMore] is true this offers an explicit "Check more topics" affordance instead
 * — otherwise a group whose loaded page(s) happen to be fully read would report "No
 * unread topics" with no way to reach further, unfetched pages that might have some.
 */
@Composable
internal fun UnreadFilterEmptyState(
    message: String = UiStrings.NO_UNREAD_TOPICS,
    hasMore: Boolean = false,
    loadingMore: Boolean = false,
    onLoadMore: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = if (hasMore) "$message in what's loaded so far" else message,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 32.dp),
        )
        if (hasMore) {
            Spacer(modifier = Modifier.height(12.dp))
            if (loadingMore) {
                CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
            } else {
                TextButton(onClick = onLoadMore) { Text("Check more topics") }
            }
        }
    }
}

/**
 * The note above a group feed that fell back to the plain list because the sort or filter
 * could not be read from Ravelry (issue #779). Plain words, so state is not only a colour.
 */
@Composable
internal fun FeedFallbackNote(note: String, modifier: Modifier = Modifier) {
    Text(
        text = note,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

/**
 * Onboarding empty state shown in place of the topic list when the user belongs to no
 * groups at all (issue #431) — a brand-new Ravelry account would otherwise see a blank
 * page with no hint of what the app is for or what to do next.
 *
 * [onFindGroups] must be the same in-app group browser the drawer's "Find groups" row
 * opens: issue #232 was originally answered by linking out to Ravelry's website and is
 * now built natively, so nothing here leaves the app. Scrollable (like [FeedErrorState])
 * so the surrounding [PullToRefreshBox] still has a nested-scrolling child — the browser
 * refreshes the feed itself after a join, but pull-to-refresh is still how a group joined
 * on the website (outside the app entirely) gets picked up.
 */
@Composable
internal fun NoGroupsOnboarding(
    onFindGroups: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "Welcome to FiberSocial",
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 32.dp),
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = "FiberSocial shows the discussions from your Ravelry groups, " +
                "and you aren't in any groups yet. Find a group or two " +
                "to get started.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 32.dp),
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = onFindGroups) { Text(UiStrings.FIND_GROUPS) }
        Spacer(Modifier.height(12.dp))
        Text(
            text = "Groups you join appear in the menu automatically. " +
                "Joined one on Ravelry's website instead? Pull down to refresh here.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 32.dp),
        )
    }
}
