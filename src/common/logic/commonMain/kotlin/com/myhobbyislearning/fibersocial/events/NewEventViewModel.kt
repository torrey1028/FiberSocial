package com.myhobbyislearning.fibersocial.events

import com.myhobbyislearning.fibersocial.auth.SessionScoped
import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.auth.SessionExpirySignal
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.notifications.NotificationStateStore
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** State of the new-event composer, driven by [NewEventViewModel]. */
sealed class NewEventState {
    /** The form's dropdown option lists (and CSRF token) are being fetched. */
    data object Loading : NewEventState()

    /**
     * Form context loaded; the composer is usable.
     * @property form Dropdown options plus the CSRF token/draft ID [NewEventViewModel.create] needs.
     * @property sending Whether a submission is in flight — fields stay editable-looking but disabled.
     * @property error A rejected submission's message, e.g. "City is required". Cleared on retry.
     */
    data class Ready(
        val form: NewEventForm,
        val sending: Boolean = false,
        val error: String? = null,
    ) : NewEventState()

    /**
     * Event created; UI should navigate into it.
     * @property permalink The new event's slug.
     * @property venueWarning Set when the event exists but its venue step failed, either
     *   rejected ([EventVenueException]) or cut short by a session expiry
     *   ([EventVenueSessionExpiredException]) — worth showing before navigating, because
     *   without a venue the event will not appear in the group's upcoming-events list.
     *   Deliberately not an [Ready.error]: re-submitting the form would create a duplicate event.
     * @property reloginRequired Set when the session expired. The re-login signal is held
     *   back until [NewEventViewModel.acknowledgeCreated], because the signal resets this
     *   view model and would wipe the warning before the user could read it.
     */
    data class Created(
        val permalink: String,
        val venueWarning: String? = null,
        val reloginRequired: Boolean = false,
    ) : NewEventState()

    /** Couldn't load the form context at all (e.g. no longer a moderator). */
    data class LoadError(val message: String) : NewEventState()
}

/**
 * Drives the new-event composer: loads the "New Event" form context for a group (a
 * moderator-only page — see [RavelryApiClient.getNewEventForm]), then submits it via
 * [RavelryApiClient.createEvent].
 *
 * @param apiClient Used to load the form context, look up states for a chosen country,
 *   and create the event.
 * @param scope Coroutine scope tied to the host ViewModel's lifecycle.
 * @param notificationStateStore The event-notification sync's state store, used to
 *   pre-seed a just-created event as already-known so the next sync doesn't pop a
 *   "new event" notification at the very person who created it. Optional: without it
 *   creation still works, at the cost of that redundant notification.
 * @param nowEpochMs Clock for the known-event seen-timestamp; injectable for tests.
 */
class NewEventViewModel(
    private val apiClient: RavelryApiClient,
    private val scope: CoroutineScope,
    private val notificationStateStore: NotificationStateStore? = null,
    private val nowEpochMs: () -> Long = { Clock.System.now().toEpochMilliseconds() },
) : SessionScoped {
    private val _state = MutableStateFlow<NewEventState>(NewEventState.Loading)
    private val sessionExpirySignal = SessionExpirySignal()

    /** Counts account resets. A request that started before a reset is dropped when it ends. */
    private var sessionGeneration = 0

    /** Observable composer state. */
    val state: StateFlow<NewEventState> = _state.asStateFlow()

    /** @see SessionExpirySignal.flow */
    val sessionExpired: Flow<Unit> = sessionExpirySignal.flow

    private val stateCache = mutableMapOf<Long, List<EventState>>()
    private val _states = MutableStateFlow<List<EventState>>(emptyList())

    /**
     * State/region options for the country most recently passed to [loadStates], for the
     * in-person location fields. Empty until a country with states is chosen.
     */
    val states: StateFlow<List<EventState>> = _states.asStateFlow()

    /** Loads the form context for [groupId]'s "New Event" form, replacing any previous state. */
    fun loadForm(groupId: GroupId) {
        _state.value = NewEventState.Loading
        _states.value = emptyList()
        val generation = sessionGeneration
        val expiryToken = sessionExpirySignal.token()
        scope.launch {
            AppLog.d("NewEventViewModel.loadForm($groupId)")
            val result = try {
                NewEventState.Ready(apiClient.getNewEventForm(groupId))
            } catch (e: CancellationException) {
                throw e
            } catch (e: SessionExpiredException) {
                if (generation != sessionGeneration) return@launch
                AppLog.d("NewEventViewModel.loadForm session expired")
                sessionExpirySignal.signal(expiryToken)
                NewEventState.Loading
            } catch (e: Exception) {
                AppLog.error("NewEventViewModel.loadForm failed", e)
                NewEventState.LoadError(e.message ?: "Couldn't load the new event form")
            }
            if (generation != sessionGeneration) return@launch
            _state.value = result
        }
    }

    /**
     * Fetches the state/region options for [countryId], caching by country so re-picking
     * a previously chosen country doesn't re-fetch. A session expiry signals re-login; any
     * other failed lookup degrades to an empty list — states are an optional refinement of
     * [NewEventInput.city]/[NewEventInput.countryId], never worth blocking submission over.
     */
    fun loadStates(countryId: Long) {
        val cached = stateCache[countryId]
        if (cached != null) {
            _states.value = cached
            return
        }
        // The states endpoint needs the form's CSRF token (see getStatesForCountry);
        // states are only loadable once the form context is.
        val form = (_state.value as? NewEventState.Ready)?.form ?: return
        val generation = sessionGeneration
        val expiryToken = sessionExpirySignal.token()
        scope.launch {
            val result = try {
                apiClient.getStatesForCountry(countryId, form.authenticityToken)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SessionExpiredException) {
                if (generation != sessionGeneration) return@launch
                AppLog.d("NewEventViewModel.loadStates session expired")
                sessionExpirySignal.signal(expiryToken)
                null
            } catch (e: Exception) {
                AppLog.error("NewEventViewModel.loadStates($countryId) failed", e)
                null
            }
            if (generation != sessionGeneration) return@launch
            if (result != null) stateCache[countryId] = result
            _states.value = result ?: emptyList()
        }
    }

    /** Submits [input] using the currently loaded form context. No-op if the form isn't loaded or a submission is already in flight. */
    fun create(input: NewEventInput) {
        val ready = _state.value as? NewEventState.Ready ?: return
        if (ready.sending) return
        _state.value = ready.copy(sending = true, error = null)
        val generation = sessionGeneration
        val expiryToken = sessionExpirySignal.token()
        scope.launch {
            val result = try {
                val permalink = apiClient.createEvent(ready.form, input)
                if (generation != sessionGeneration) return@launch
                AppLog.d("NewEventViewModel created event $permalink")
                markEventKnown(permalink)
                NewEventState.Created(permalink)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SessionExpiredException) {
                if (generation != sessionGeneration) return@launch
                AppLog.d("NewEventViewModel.create session expired")
                sessionExpirySignal.signal(expiryToken)
                ready.copy(sending = false)
            } catch (e: EventVenueSessionExpiredException) {
                if (generation != sessionGeneration) return@launch
                // The event exists but the session died before the venue was saved. Show
                // it as created, with a warning. Landing back on the form would invite a
                // duplicate submission. Do not signal now: the signal resets this view
                // model and would wipe the warning. acknowledgeCreated() signals later.
                AppLog.d("NewEventViewModel.create session expired at the venue step")
                markEventKnown(e.permalink)
                NewEventState.Created(
                    e.permalink,
                    venueWarning = "The event was created, but your Ravelry session expired before " +
                        "its venue was saved. The event will not show in the group's upcoming " +
                        "events until you save a venue. To do this, edit the event on " +
                        "ravelry.com. You need to log in again.",
                    reloginRequired = true,
                )
            } catch (e: EventVenueException) {
                if (generation != sessionGeneration) return@launch
                // The event exists — landing back on the form would invite a duplicate
                // submission, so navigate into it but carry the warning along.
                AppLog.error("NewEventViewModel.create venue step failed", e)
                markEventKnown(e.permalink)
                NewEventState.Created(e.permalink, venueWarning = e.message)
            } catch (e: Exception) {
                AppLog.error("NewEventViewModel.create failed", e)
                ready.copy(sending = false, error = e.message ?: "Failed to create event")
            }
            if (generation != sessionGeneration) return@launch
            _state.value = result
        }
    }

    /**
     * Call when the user has read the [NewEventState.Created] warning (OK or dismiss).
     * If the session expired, this sends the held-back re-login signal, once, and returns
     * true: the caller must then not start more requests, because the session is dead.
     * Returns false and does nothing in any other state, and after a [resetSession].
     */
    fun acknowledgeCreated(): Boolean {
        val created = _state.value as? NewEventState.Created ?: return false
        if (!created.reloginRequired) return false
        _state.value = created.copy(reloginRequired = false)
        // The state check above already ties this to the current session: resetSession
        // clears the Created state, so a stale acknowledge returns before this line.
        sessionExpirySignal.signal(sessionExpirySignal.token())
        return true
    }

    /**
     * Records a just-created event in the notification sync's known-events map so the
     * next sync doesn't notify this user about their own event. Skipped before the
     * first-ever sync (null stored state — that sync treats everything as known and
     * doesn't notify anyway, and fabricating a state here would masquerade as a
     * completed sync). Best-effort: a failure costs one redundant notification, never
     * the creation itself.
     */
    private suspend fun markEventKnown(permalink: String) {
        val store = notificationStateStore ?: return
        try {
            val state = store.load() ?: return
            store.save(state.copy(knownEvents = state.knownEvents + (permalink to nowEpochMs())))
            AppLog.d("NewEventViewModel marked $permalink as known to notification sync")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.error("NewEventViewModel.markEventKnown failed", e)
        }
    }

    /**
     * Resets to [NewEventState.Loading] when the composer closes, so the next open's
     * (fresh [loadForm] call) result isn't briefly preceded by a stale [NewEventState.Created]
     * or [NewEventState.LoadError] flash. No-op mid-send — the in-flight result still
     * needs somewhere to land.
     */
    fun reset() {
        val current = _state.value
        if (current is NewEventState.Ready && current.sending) return
        _state.value = NewEventState.Loading
        _states.value = emptyList()
    }

    /**
     * Unlike [reset], also drops a request that is still in flight, and the state cache.
     * The request itself is not cancelled. Its result is ignored, and a late event is not
     * written to the notification state.
     */
    override fun resetSession() {
        sessionGeneration++
        sessionExpirySignal.drain()
        _state.value = NewEventState.Loading
        _states.value = emptyList()
        stateCache.clear()
    }
}
