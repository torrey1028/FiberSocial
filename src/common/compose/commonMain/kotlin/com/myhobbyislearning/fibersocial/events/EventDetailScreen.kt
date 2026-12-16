@file:OptIn(ExperimentalComposeUiApi::class)

package com.myhobbyislearning.fibersocial.events

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.backhandler.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.profile.UsernameLink
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myhobbyislearning.fibersocial.ui.Avatar
import com.myhobbyislearning.fibersocial.ui.PullToRefreshBox
import com.myhobbyislearning.fibersocial.feed.PostBody
import com.myhobbyislearning.fibersocial.feed.html.HtmlPostParser

/**
 * Full details of one event: when, where, the description (rendered like a forum post
 * body), and a save/unsave toggle (Ravelry's RSVP). The event page's "discussions"
 * table is deliberately not shown — it's just the hosting group's recent topics, which
 * the feed already covers.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventDetailScreen(
    eventPermalink: String,
    state: EventDetailState,
    attendees: List<EventAttendee>?,
    onBack: () -> Unit,
    onToggleAttendance: () -> Unit,
    onRefresh: () -> Unit = {},
) {
    // System back must mirror the top-bar back arrow instead of exiting the app
    // (same contract as TopicDetailScreen; see issue #38 / PR #56).
    BackHandler(onBack = onBack)

    // Pull-to-refresh calls onRefresh(), which re-triggers load(eventPermalink); that
    // synchronously resets both state and attendees, briefly reporting Loading/null
    // again. Falling back to the last good snapshots while isRefreshing is in flight
    // keeps the event on screen under the compact pull spinner instead of replacing it
    // with the full-screen loading indicator.
    var isRefreshing by remember(eventPermalink) { mutableStateOf(false) }
    var lastLoaded by remember(eventPermalink) { mutableStateOf<EventDetailState.Loaded?>(null) }
    var lastAttendees by remember(eventPermalink) { mutableStateOf<List<EventAttendee>?>(null) }
    LaunchedEffect(state) {
        if (state is EventDetailState.Loaded) lastLoaded = state
        if (state !is EventDetailState.Loading) isRefreshing = false
    }
    LaunchedEffect(attendees) {
        if (attendees != null) lastAttendees = attendees
    }
    val displayState = if (state is EventDetailState.Loading && lastLoaded != null) lastLoaded!! else state
    val displayAttendees = attendees ?: lastAttendees

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Event") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        when (displayState) {
            is EventDetailState.Loading -> Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }

            is EventDetailState.Error -> Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) { Text(displayState.message, color = MaterialTheme.colorScheme.error) }

            is EventDetailState.Loaded -> PullToRefreshBox(
                refreshing = isRefreshing,
                onRefresh = { isRefreshing = true; onRefresh() },
                modifier = Modifier.padding(padding),
            ) {
                EventDetailContent(
                    detail = displayState.detail,
                    attendees = displayAttendees,
                    onToggleAttendance = onToggleAttendance,
                )
            }
        }
    }
}

@Composable
internal fun EventDetailContent(
    detail: EventDetail,
    attendees: List<EventAttendee>?,
    onToggleAttendance: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    ) {
        item(key = "header") {
            Text(detail.title, style = MaterialTheme.typography.titleLarge)
            if (detail.eventType != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    detail.eventType!!,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (detail.whenText.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Default.DateRange,
                        contentDescription = null,
                        // 16sp: the icon grows with the text beside it, same size at scale 1.0.
                        modifier = Modifier.size(with(LocalDensity.current) { 16.sp.toDp() }),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(detail.whenText, style = MaterialTheme.typography.bodyMedium)
                }
            }
            // RSVP needs the page's authenticity token; without one the toggle can't work.
            if (detail.csrfToken != null) {
                Spacer(Modifier.height(12.dp))
                AttendButton(attending = detail.attending, onClick = onToggleAttendance)
            }
            Spacer(Modifier.height(12.dp))
        }

        if (detail.venue != null) {
            item(key = "venue") {
                VenueCard(detail.venue!!)
                Spacer(Modifier.height(16.dp))
            }
        }

        if (detail.descriptionHtml.isNotBlank()) {
            item(key = "description") {
                PostBody(
                    document = remember(detail.descriptionHtml) {
                        HtmlPostParser.parse(detail.descriptionHtml)
                    },
                )
            }
        }

        if (!attendees.isNullOrEmpty()) {
            item(key = "going_header") {
                Spacer(Modifier.height(16.dp))
                HorizontalDivider()
                Spacer(Modifier.height(12.dp))
                Text(
                    text = "Going (${attendees.size})",
                    style = MaterialTheme.typography.titleMedium,
                )
                Spacer(Modifier.height(4.dp))
            }
            // Namespaced so a username can never collide with the literal item
            // keys above ("header", "going_header", …); duplicate usernames are
            // already deduped by EventPeopleParser.
            items(attendees, key = { "attendee:${it.username}" }) { attendee ->
                AttendeeRow(attendee)
            }
        }
    }
}

@Composable
private fun AttendeeRow(attendee: EventAttendee) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
    ) {
        Avatar(url = attendee.avatarUrl, size = 36.dp)
        Spacer(Modifier.width(10.dp))
        UsernameLink(username = attendee.username, style = MaterialTheme.typography.bodyMedium)
    }
}

/** RSVP toggle — the site calls this saving an event ("save event" / "event saved"). */
@Composable
internal fun AttendButton(attending: Boolean, onClick: () -> Unit) {
    if (attending) {
        Button(onClick = onClick) {
            // 18sp: the old text check grew with the font. 18dp at scale 1.0 (the default icon size).
            Icon(
                Icons.Default.Check,
                contentDescription = null,
                modifier = Modifier
                    .size(with(LocalDensity.current) { 18.sp.toDp() })
                    .testTag("GoingCheck"),
            )
            Spacer(Modifier.width(6.dp))
            Text("Going")
        }
    } else {
        OutlinedButton(onClick = onClick) { Text("RSVP") }
    }
}

@Composable
private fun VenueCard(venue: EventVenue) {
    val mapsUrl = venue.mapsUrl()
    val uriHandler = LocalUriHandler.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .let { base ->
                if (mapsUrl != null) {
                    base.clickable(
                        onClickLabel = "Open in Maps",
                        role = Role.Button,
                    ) {
                        // A device with no browser/Maps handler throws instead of
                        // opening; a dead tap beats a crash.
                        runCatching { uriHandler.openUri(mapsUrl) }
                            .onFailure { AppLog.error("openUri failed", it) }
                    }
                } else {
                    base
                }
            }
            .padding(12.dp),
    ) {
        val rows = listOfNotNull(venue.name, venue.address, venue.cityState, venue.country)
        rows.forEachIndexed { index, row ->
            Text(
                text = row,
                style = if (index == 0) MaterialTheme.typography.titleSmall
                else MaterialTheme.typography.bodySmall,
                color = if (index == 0) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (mapsUrl != null) {
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Place,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "Open in Maps",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

