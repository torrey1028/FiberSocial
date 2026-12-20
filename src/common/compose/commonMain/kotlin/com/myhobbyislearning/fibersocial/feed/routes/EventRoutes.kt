package com.myhobbyislearning.fibersocial.feed.routes

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.myhobbyislearning.fibersocial.events.EventDetailScreen
import com.myhobbyislearning.fibersocial.events.EventsScreen
import com.myhobbyislearning.fibersocial.events.NewEventScreen
import com.myhobbyislearning.fibersocial.feed.FeedScreenModel
import com.myhobbyislearning.fibersocial.feed.models.Group

/** One event's detail page. */
@Composable
internal fun EventRoute(
    viewModel: FeedScreenModel,
    permalink: String,
    onBack: () -> Unit,
) {
    val eventDetailState by viewModel.eventDetail.state.collectAsState()
    val attendees by viewModel.eventDetail.attendees.collectAsState()
    EventDetailScreen(
        eventPermalink = permalink,
        state = eventDetailState,
        attendees = attendees,
        onBack = onBack,
        onToggleAttendance = { viewModel.eventDetail.toggleAttendance() },
        onRefresh = { viewModel.eventDetail.load(permalink, refresh = true) },
    )
}

/** The new-event form for [group]. [onCreated] receives the new event's permalink. */
@Composable
internal fun NewEventRoute(
    viewModel: FeedScreenModel,
    group: Group,
    groups: List<Group>,
    onClose: () -> Unit,
    onCreated: (permalink: String) -> Unit,
) {
    val newEventState by viewModel.newEvent.state.collectAsState()
    val newEventStates by viewModel.newEvent.states.collectAsState()
    NewEventScreen(
        group = group,
        state = newEventState,
        statesForCountry = newEventStates,
        onBack = {
            onClose()
            viewModel.newEvent.reset()
        },
        onCountrySelected = { countryId -> viewModel.newEvent.loadStates(countryId) },
        onCreate = { input -> viewModel.newEvent.create(input) },
        onCreated = { permalink ->
            // First: signals the held-back re-login, if the session expired (see
            // NewEventState.Created.reloginRequired). The user has read the warning by now.
            val signalled = viewModel.newEvent.acknowledgeCreated()
            onClose()
            viewModel.newEvent.reset()
            // The session is dead and the app resets everything on the signal: a request or
            // a navigation now would only be undone, or signal a second logout after login.
            if (signalled) return@NewEventScreen
            // Land the moderator inside their new event, and refresh the events
            // list so it shows up once they navigate back.
            viewModel.eventDetail.load(permalink)
            viewModel.events.load(groups, refresh = true)
            onCreated(permalink)
        },
    )
}

/** A group's events list. */
@Composable
internal fun EventsRoute(
    viewModel: FeedScreenModel,
    group: Group,
    groups: List<Group>,
    onBack: () -> Unit,
    onEventClick: (permalink: String) -> Unit,
    onAddEvent: (Group) -> Unit,
) {
    val eventsState by viewModel.events.state.collectAsState()
    EventsScreen(
        state = eventsState,
        group = group,
        onBack = onBack,
        onEventClick = { groupEvent ->
            viewModel.eventDetail.load(groupEvent.event.permalink)
            onEventClick(groupEvent.event.permalink)
        },
        onRefresh = { viewModel.events.load(groups, refresh = true) },
        onAddEvent = {
            onAddEvent(group)
            viewModel.newEvent.loadForm(group.id)
        },
    )
}
