package com.myhobbyislearning.fibersocial.events

import com.myhobbyislearning.fibersocial.auth.SessionScoped

import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.auth.SessionExpirySignal
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/** A successfully applied RSVP change: [attending] is the new state for [permalink]. */
data class AttendanceChange(val permalink: String, val attending: Boolean)

/** Represents the event detail screen state emitted by [EventDetailViewModel]. */
sealed class EventDetailState {
    /** The event page is being scraped. */
    data object Loading : EventDetailState()

    /**
     * Event details loaded.
     * @property refreshing Whether a pull-to-refresh is in flight over this content: the
     *   event stays on screen under the pull spinner until the new result lands.
     */
    data class Loaded(val detail: EventDetail, val refreshing: Boolean = false) : EventDetailState()

    /**
     * Loading failed (including a permalink that no longer resolves to an event page).
     * @property message Human-readable error description.
     * @property stale The event a failed refresh was showing, if it was one. The screen
     *   shows the error, not this; a retry puts it back on screen under the spinner.
     */
    // Not a data class: each failure must be a new value, so two failures never compare equal.
    class Error(val message: String, val stale: Loaded? = null) : EventDetailState()
}

/**
 * Loads and exposes the details of a single event.
 *
 * @param apiClient Used to scrape the event page.
 * @param scope Coroutine scope tied to the host ViewModel's lifecycle.
 * @param onAttendanceChanged Invoked after the site accepts an RSVP change. The Android
 *   host uses it to trigger an immediate notification sync, so reminders for a fresh
 *   RSVP are scheduled — and pending reminders for a withdrawn one cancelled — right
 *   away instead of at the next background poll.
 */
class EventDetailViewModel(
    private val apiClient: RavelryApiClient,
    private val scope: CoroutineScope,
    private val onAttendanceChanged: (() -> Unit)? = null,
) : SessionScoped {
    private val _state = MutableStateFlow<EventDetailState>(EventDetailState.Loading)
    private val sessionExpirySignal = SessionExpirySignal()

    private val _attendees = MutableStateFlow<List<EventAttendee>?>(null)

    /** Observable event detail state. */
    val state: StateFlow<EventDetailState> = _state.asStateFlow()

    /**
     * People attending the loaded event, scraped from the people page in parallel with
     * [load] and refreshed after a successful RSVP toggle. `null` while loading;
     * attendees are decorative, so a failed scrape degrades to an empty list.
     */
    val attendees: StateFlow<List<EventAttendee>?> = _attendees.asStateFlow()

    /** @see SessionExpirySignal.flow */
    val sessionExpired: Flow<Unit> = sessionExpirySignal.flow

    private val _attendanceChanged = Channel<AttendanceChange>(Channel.BUFFERED)

    /**
     * Emits after the site accepts an RSVP change, so other screens (the events list's
     * "N going" chips) can update their counts without a re-scrape. Each emission is
     * consumed exactly once.
     */
    val attendanceChanged: Flow<AttendanceChange> = _attendanceChanged.receiveAsFlow()

    /** Permalink of the currently loaded (or loading) event; used by [toggleAttendance]. */
    private var loadedPermalink: String? = null

    /**
     * Scrapes the event page for [eventPermalink], replacing any previous state.
     *
     * @param refresh `true` for a pull-to-refresh of the event already loaded: that event
     *   stays in the state with [EventDetailState.Loaded.refreshing] set while the scrape
     *   runs. Otherwise (a different event, or nothing loaded) the state is
     *   [EventDetailState.Loading]. A failed refresh ends in [EventDetailState.Error],
     *   which shows the error instead of the stale event but keeps it for a retry
     *   ([EventDetailState.Error.stale]).
     */
    fun load(eventPermalink: String, refresh: Boolean = false) {
        // A reload of the SAME event (e.g. pull-to-refresh) must not wipe the attendee
        // list up front: refreshAttendees()'s own "keep the last good list on failure"
        // fallback reads _attendees.value, and if this already nulled it out, a failed
        // refresh would degrade to an empty list instead of preserving what's on screen.
        // Navigating to a DIFFERENT event still clears it immediately, so the previous
        // event's people never flash while the new one's fetch is in flight.
        val isSameEvent = loadedPermalink == eventPermalink
        loadedPermalink = eventPermalink
        // Synchronously, not inside the coroutine: navigating to another event must not
        // flash the previous event's detail while the launch waits its turn.
        val stale = if (refresh && isSameEvent) {
            when (val current = _state.value) {
                is EventDetailState.Loaded -> current
                is EventDetailState.Error -> current.stale
                EventDetailState.Loading -> null
            }
        } else {
            null
        }
        _state.value = stale?.copy(refreshing = true) ?: EventDetailState.Loading
        if (!isSameEvent) _attendees.value = null
        scope.launch { refreshAttendees(eventPermalink) }
        val loadId = ++detailLoadId
        val expiryToken = sessionExpirySignal.token()
        scope.launch {
            AppLog.d("EventDetailViewModel.load($eventPermalink)")
            val result = try {
                val detail = apiClient.getEvent(eventPermalink)
                if (detail == null) {
                    EventDetailState.Error("This event page no longer exists.")
                } else {
                    EventDetailState.Loaded(detail)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: SessionExpiredException) {
                // A reset or newer load() made this fetch stale: signalling now would log
                // the user out again after the next login.
                if (loadId != detailLoadId) {
                    AppLog.d("EventDetailViewModel.load session expired (stale, ignored)")
                    return@launch
                }
                AppLog.d("EventDetailViewModel.load session expired")
                sessionExpirySignal.signal(expiryToken)
                EventDetailState.Loading
            } catch (e: Exception) {
                AppLog.error("EventDetailViewModel.load failed", e)
                EventDetailState.Error(
                    "Couldn't load this event. Check your connection and try again.",
                    stale?.copy(refreshing = false),
                )
            }
            // A newer load() (another event, or a refresh) owns the state now; landing this
            // older result would show the wrong event while RSVP targets loadedPermalink.
            if (loadId == detailLoadId) _state.value = result
        }
    }

    /** Forgets the loaded event. Bumping both tokens makes a fetch in flight drop its result. */
    override fun resetSession() {
        detailLoadId++
        attendeesFetchId++
        loadedPermalink = null
        _state.value = EventDetailState.Loading
        _attendees.value = null
        sessionExpirySignal.drain()
    }

    /** Monotonic token: only the newest detail fetch may publish its result. */
    private var detailLoadId = 0

    /**
     * Saves or un-saves the loaded event with an optimistic update: the button state
     * flips immediately and reverts if the site rejects the change. No-ops when no
     * event is loaded or the page carried no authenticity token.
     */
    fun toggleAttendance() {
        val permalink = loadedPermalink ?: return
        val current = _state.value as? EventDetailState.Loaded ?: return
        // The refresh's GET may carry the old RSVP and would undo this tap.
        if (current.refreshing) return
        val token = current.detail.csrfToken
        if (token == null) {
            AppLog.d("EventDetailViewModel.toggleAttendance no csrf token — skipping")
            return
        }
        val original = current.detail
        val target = !original.attending
        val optimistic = current.copy(detail = original.copy(attending = target))
        _state.value = optimistic

        val expiryToken = sessionExpirySignal.token()
        scope.launch {
            val accepted = try {
                apiClient.setEventAttendance(permalink, attending = target, csrfToken = token)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SessionExpiredException) {
                AppLog.d("EventDetailViewModel.toggleAttendance session expired")
                sessionExpirySignal.signal(expiryToken)
                false
            } catch (e: Exception) {
                AppLog.error("EventDetailViewModel.toggleAttendance error", e)
                false
            }
            if (!accepted) {
                // Restore the pre-toggle snapshot — but only if this toggle's optimistic
                // state is still showing. If a newer load() or toggle has replaced it,
                // reverting would clobber that newer state with a stale event.
                _state.compareAndSet(optimistic, current)
            } else {
                _attendanceChanged.trySend(AttendanceChange(permalink, attending = target))
                // The user just joined or left; the people page is the source of truth.
                refreshAttendees(permalink)
                onAttendanceChanged?.invoke()
            }
        }
    }

    /** Monotonic token: only the newest attendees fetch may publish its result. */
    private var attendeesFetchId = 0

    private suspend fun refreshAttendees(eventPermalink: String) {
        val fetchId = ++attendeesFetchId
        val result: List<EventAttendee>? = try {
            apiClient.getEventAttendees(eventPermalink)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Attendees are decorative: every failure — including session expiry,
            // whose signal the event-page fetch and the RSVP POST already own —
            // degrades quietly instead of double-emitting sessionExpired or
            // bouncing the user to login over a side list.
            AppLog.error("EventDetailViewModel attendees failed", e)
            null
        }
        // Publish only if no newer load()/toggle refresh superseded this fetch and
        // this event is still on screen: an older fetch resolving late (e.g. the
        // load-time fetch finishing after a post-toggle refresh of the same event)
        // must not overwrite the newer list.
        if (fetchId != attendeesFetchId || loadedPermalink != eventPermalink) return
        // A failed refresh keeps the last good list; degrade to empty only when
        // nothing has loaded yet (the UI hides the section for null/empty).
        _attendees.value = result ?: _attendees.value ?: emptyList()
    }
}
