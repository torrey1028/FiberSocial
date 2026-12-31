package com.myhobbyislearning.fibersocial.events

import com.myhobbyislearning.fibersocial.auth.RateLimitedException
import com.myhobbyislearning.fibersocial.auth.SessionScoped
import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.auth.SessionExpirySignal
import com.myhobbyislearning.fibersocial.feed.RavelryApiClient
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.net.FAN_OUT_CONCURRENCY
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** An upcoming event paired with the group whose page listed it. */
data class GroupEvent(val group: Group, val event: EventSummary)

/** Represents the events screen state emitted by [EventsViewModel]. */
sealed class EventsState {
    /** Events are being scraped from the group pages. */
    data object Loading : EventsState()

    /**
     * Events loaded across all groups.
     * @property events Soonest first; events with unparseable dates sort last.
     * @property moderatedGroupIds [com.myhobbyislearning.fibersocial.feed.models.Group.id]s
     *   the current user moderates, from the same group-page scrape as [events] — drives
     *   whether a group's [EventsScreen] offers an "Add Event" entry point.
     * @property failedGroupIds Groups whose page could not be read this load (issue #329).
     *   Their events are missing from [events]; the others still show.
     * @property chatIds The chat id of each group whose page showed a chat box, from the same
     *   group-page scrape as [events]. A group without an entry has no chat.
     * @property refreshing Whether a pull-to-refresh is in flight over this content: the
     *   events stay on screen under the pull spinner until the new result lands.
     */
    data class Loaded(
        val events: List<GroupEvent>,
        val moderatedGroupIds: Set<GroupId> = emptySet(),
        val failedGroupIds: Set<GroupId> = emptySet(),
        val chatIds: Map<GroupId, Long> = emptyMap(),
        val refreshing: Boolean = false,
    ) : EventsState()

    /**
     * Loading failed.
     * @property message Human-readable error description.
     * @property stale The events a failed refresh was showing, if it was one. The screen
     *   shows the error, not these; a retry puts them back on screen under the spinner.
     */
    // Not a data class: each failure must be a new value, so two failures never compare equal.
    class Error(val message: String, val stale: Loaded? = null) : EventsState()
}

/**
 * The chat ids of the last events load that finished: those of [EventsState.Loaded], or of
 * the load a failed refresh was showing. Empty while the first load runs or after a failed first load.
 */
val EventsState.knownChatIds: Map<GroupId, Long>
    get() = when (this) {
        is EventsState.Loaded -> chatIds
        is EventsState.Error -> stale?.chatIds ?: emptyMap()
        EventsState.Loading -> emptyMap()
    }

/**
 * Platform-agnostic ViewModel that drives the events screen.
 *
 * Aggregates the "upcoming events" boxes of the given groups (scraped in parallel via
 * [RavelryApiClient.getGroupEvents]) into one chronological list.
 *
 * @param apiClient Used to scrape group pages.
 * @param scope Coroutine scope tied to the host ViewModel's lifecycle.
 */
class EventsViewModel(
    private val apiClient: RavelryApiClient,
    private val scope: CoroutineScope,
) : SessionScoped {
    private val _state = MutableStateFlow<EventsState>(EventsState.Loading)
    private val sessionExpirySignal = SessionExpirySignal()

    /** Counts account resets. A load that started before a reset is dropped when it ends. */
    private var sessionGeneration = 0

    /** Observable events state. */
    val state: StateFlow<EventsState> = _state.asStateFlow()

    /** @see SessionExpirySignal.flow */
    val sessionExpired: Flow<Unit> = sessionExpirySignal.flow

    /**
     * Scrapes upcoming events for every group in [groups], replacing any previous state.
     * The caller supplies the groups (the feed has already resolved them).
     *
     * @param refresh `true` for a pull-to-refresh: loaded events stay in the state with
     *   [EventsState.Loaded.refreshing] set while the scrape runs. Otherwise (or when
     *   nothing is loaded yet) the state is [EventsState.Loading]. A failed refresh ends in
     *   [EventsState.Error], which shows the error instead of the stale events but keeps them
     *   for a retry ([EventsState.Error.stale]).
     */
    fun load(groups: List<Group>, refresh: Boolean = false) {
        requestedGroupIds = groups.map { it.id }.toSet()
        start(groups, refresh)
    }

    // The group set of the last [load] or [loadOnce]; null before the first and after a reset.
    private var requestedGroupIds: Set<GroupId>? = null

    /**
     * Background scrape for the drawer's calendar badges (D19): loads when [groups] is a group
     * set this session has not asked for yet, or when the last scrape failed. A repeat with the
     * same set sends nothing, so an activity restart (which composes the feed screen again)
     * does not scrape every group page again. A join or a leave changes the set and loads.
     */
    fun loadOnce(groups: List<Group>) {
        val ids = groups.map { it.id }.toSet()
        if (ids == requestedGroupIds && _state.value !is EventsState.Error) return
        requestedGroupIds = ids
        start(groups, refresh = true)
    }

    private fun start(groups: List<Group>, refresh: Boolean) {
        val generation = sessionGeneration
        val expiryToken = sessionExpirySignal.token()
        val stale = if (refresh) {
            when (val current = _state.value) {
                is EventsState.Loaded -> current
                is EventsState.Error -> current.stale
                EventsState.Loading -> null
            }
        } else {
            null
        }
        // Synchronously, not inside the coroutine: a host whose scope dispatches later (iOS)
        // must not show one frame without the pull spinner.
        _state.value = stale?.copy(refreshing = true) ?: EventsState.Loading
        scope.launch {
            if (generation != sessionGeneration) return@launch
            AppLog.d("EventsViewModel.load(${groups.size} groups)")
            val result = try {
                // One group's failed page skips only that group (issue #329). Session expiry,
                // a 429 and cancellation still propagate: they are not a per-group failure.
                val permits = Semaphore(FAN_OUT_CONCURRENCY)
                val outcomes = coroutineScope {
                    groups.map { group ->
                        async {
                            group to try {
                                Result.success(permits.withPermit { apiClient.getGroupPage(group.permalink) })
                            } catch (e: SessionExpiredException) {
                                throw e
                            } catch (e: RateLimitedException) {
                                // Ravelry says stop: end the pass, do not skip one group.
                                throw e
                            } catch (e: CancellationException) {
                                throw e
                            } catch (e: Exception) {
                                AppLog.error("EventsViewModel: skipping a group", e)
                                Result.failure(e)
                            }
                        }
                    }.awaitAll()
                }
                // Every group failed: nothing to show, so keep the error state.
                if (outcomes.isNotEmpty() && outcomes.all { it.second.isFailure }) {
                    throw outcomes.first().second.exceptionOrNull()!!
                }
                val perGroup = outcomes.mapNotNull { (group, r) -> r.getOrNull()?.let { group to it } }
                val failedGroupIds = outcomes.filter { it.second.isFailure }.mapTo(mutableSetOf()) { it.first.id }
                val events = perGroup
                    .flatMap { (group, page) -> page.events.map { GroupEvent(group, it) } }
                    .distinctBy { it.event.permalink }
                    .sortedWith(compareBy(nullsLast()) { it.event.startsAt })
                val moderatedGroupIds = perGroup
                    .filter { (_, page) -> page.isModerator }
                    .mapTo(mutableSetOf()) { (group, _) -> group.id }
                val chatIds = perGroup
                    .mapNotNull { (group, page) -> page.chatId?.let { group.id to it } }
                    .toMap()
                AppLog.d("EventsViewModel loaded ${events.size} events, moderates ${moderatedGroupIds.size} groups")
                EventsState.Loaded(events, moderatedGroupIds, failedGroupIds, chatIds)
            } catch (e: SessionExpiredException) {
                if (generation != sessionGeneration) return@launch
                AppLog.d("EventsViewModel.load session expired")
                sessionExpirySignal.signal(expiryToken)
                EventsState.Loading
            } catch (e: Exception) {
                AppLog.error("EventsViewModel.load failed", e)
                EventsState.Error(e.message ?: "Couldn't load events", stale?.copy(refreshing = false))
            }
            if (generation != sessionGeneration) return@launch
            _state.value = result
        }
    }

    /**
     * Drops the loaded events. A load still in flight is not cancelled, but its result is
     * ignored. A [load] started after the reset is not affected.
     */
    override fun resetSession() {
        sessionGeneration++
        sessionExpirySignal.drain()
        requestedGroupIds = null
        _state.value = EventsState.Loading
    }

    /**
     * Locally adjusts the "N going" count for [permalink] after an RSVP change made
     * elsewhere in the app: +1 when the user now attends, -1 when they backed out.
     * The count came from a one-time scrape of the group pages, so without this the
     * list keeps showing the pre-RSVP number until a full reload. No-op while the
     * list isn't loaded or doesn't contain the event.
     */
    fun applyAttendanceChange(permalink: String, attending: Boolean) {
        val loaded = _state.value as? EventsState.Loaded ?: return
        val delta = if (attending) 1 else -1
        _state.value = loaded.copy(
            events = loaded.events.map { groupEvent ->
                if (groupEvent.event.permalink != permalink) groupEvent
                else groupEvent.copy(
                    event = groupEvent.event.copy(
                        attendeeCount = (groupEvent.event.attendeeCount + delta).coerceAtLeast(0),
                    ),
                )
            },
        )
    }
}
