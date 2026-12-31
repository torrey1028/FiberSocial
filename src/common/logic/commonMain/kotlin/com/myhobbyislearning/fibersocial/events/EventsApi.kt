package com.myhobbyislearning.fibersocial.events

import com.fleeksoft.ksoup.Ksoup
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.myhobbyislearning.fibersocial.auth.UnexpectedResponseException
import com.myhobbyislearning.fibersocial.debug.AppLog
import com.myhobbyislearning.fibersocial.feed.ActivityPage
import com.myhobbyislearning.fibersocial.feed.GroupActivityParser
import com.myhobbyislearning.fibersocial.feed.models.ActivityType
import com.myhobbyislearning.fibersocial.feed.models.GroupId
import com.myhobbyislearning.fibersocial.feed.unescapeRjsPayload
import com.myhobbyislearning.fibersocial.net.RavelryEndpoints
import com.myhobbyislearning.fibersocial.net.RavelryJsonTransport
import com.myhobbyislearning.fibersocial.net.RavelryWebTransport
import com.myhobbyislearning.fibersocial.net.WebFormOutcome
import com.myhobbyislearning.fibersocial.net.WebXhr
import com.myhobbyislearning.fibersocial.net.offMain
import com.myhobbyislearning.fibersocial.net.resolveFormAction
import com.myhobbyislearning.fibersocial.scrape.ScrapedForm
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import kotlinx.coroutines.CancellationException

/**
 * The events domain: the group page and activity scrape, event detail, attendance, saved
 * events, and event creation with its venue step.
 * [com.myhobbyislearning.fibersocial.feed.RavelryApiClient] delegates here and keeps the
 * caller-facing contract of each call in its KDoc.
 *
 * Takes the shared transports, so auth, refresh and 403 handling stay in one place.
 */
internal class EventsApi(
    private val json: RavelryJsonTransport,
    private val web: RavelryWebTransport,
) {

    suspend fun getGroupActivityPage(groupPermalink: String, page: Int): ActivityPage {
        val types = ActivityType.allQueryKeys.joinToString("&") { "$it=1" }
        val html = web.scrapeHtml(
            RavelryEndpoints.groupActivity(groupPermalink, page, types),
            RavelryEndpoints.GROUPS_GUARD,
            "Activity page $page for $groupPermalink",
        )
        val activityPage = offMain { GroupActivityParser.parse(html) }
        AppLog.d(
            "getGroupActivityPage(page=$page) -> " +
                "${activityPage.items.size} items, hasMore=${activityPage.hasMore}",
        )
        return activityPage
    }

    suspend fun getGroupPage(groupPermalink: String): GroupPageInfo {
        val html = web.scrapeHtml(RavelryEndpoints.groupPage(groupPermalink), RavelryEndpoints.GROUPS_GUARD,
            "Group page for $groupPermalink")
        // One parse of the page, off the main thread: the events, the moderator marker and the
        // chat id all come from the same document.
        val info = offMain { GroupEventsParser.parsePage(html) }
        AppLog.d(
            "getGroupPage -> ${info.events.size} events, isModerator=${info.isModerator}, " +
                "hasChat=${info.chatId != null}",
        )
        return info
    }

    suspend fun getEvent(eventPermalink: String): EventDetail? {
        val html = web.scrapeHtml(RavelryEndpoints.eventPage(eventPermalink), RavelryEndpoints.EVENTS_GUARD,
            "Event page for $eventPermalink")
        val detail = offMain { EventPageParser.parse(html) }
        AppLog.d("getEvent -> ${if (detail != null) "found" else "NOT AN EVENT PAGE"}")
        return detail
    }

    suspend fun getEventAttendees(eventPermalink: String): List<EventAttendee> {
        val html = web.scrapeHtml(RavelryEndpoints.eventPeople(eventPermalink), RavelryEndpoints.EVENTS_GUARD,
            "Event people page for $eventPermalink")
        val attendees = offMain { EventPeopleParser.parse(html) }
        AppLog.d("getEventAttendees -> ${attendees.size} attendees")
        return attendees
    }

    suspend fun getSavedEvents(): List<SavedEvent> {
        // Exact prefix, unlike the permalink scrapers: there is no canonicalization
        // to tolerate for this fixed page, and a session-limited redirect to another
        // /events/* page (search, landing) renders similar markup that would
        // otherwise parse as a bogus RSVP list.
        val html = web.scrapeHtml(RavelryEndpoints.EVENTS_SAVED, RavelryEndpoints.EVENTS_SAVED_GUARD,
            "Saved events page")
        val saved = offMain { SavedEventsParser.parse(html) }
        AppLog.d("getSavedEvents -> ${saved.size} saved events")
        return saved
    }

    suspend fun getNewEventForm(groupId: GroupId): NewEventForm {
        val html = web.scrapeHtml(RavelryEndpoints.eventsNewForGroup(groupId), RavelryEndpoints.EVENTS_NEW_GUARD,
            "New event form for group $groupId")
        return offMain { NewEventFormParser.parse(html) }
            ?: error("New event form for group $groupId didn't contain the expected form")
    }

    suspend fun createEvent(form: NewEventForm, input: NewEventInput): String {
        val outcome = web.postWebForm(
            RavelryEndpoints.EVENTS,
            buildEventFormParameters(form, input),
            what = "Event creation",
        )
        // Ravelry answers a creation, accepted or rejected, with a page; a stray redirect
        // has no page to parse and reads as a failed creation.
        val result = EventCreateResponseParser.parse(
            when (outcome) {
                is WebFormOutcome.Ok -> outcome.body
                is WebFormOutcome.Rejected -> outcome.body
                is WebFormOutcome.Redirected -> ""
            },
        )
        // Never print $result: Success.venueForm.hiddenFields carries the CSRF authenticity_token.
        AppLog.d(
            "createEvent(groupId=${input.groupId}) -> " + when (result) {
                is EventCreateResult.Success ->
                    "created, venueForm=${result.venueForm != null}"
                is EventCreateResult.ValidationFailed -> "rejected, ${result.errors.size} errors"
            },
        )
        val success = when (result) {
            is EventCreateResult.Success -> result
            is EventCreateResult.ValidationFailed -> error(result.errors.joinToString("; "))
        }
        if (!input.online) {
            // Replay the venue form exactly as the creation response served it (action +
            // hidden fields, including step=venue), falling back to the documented shape
            // if the response somehow lacked the embedded form.
            val venueForm = success.venueForm ?: EventVenueForm(
                action = RavelryEndpoints.eventPath(success.permalink),
                hiddenFields = listOf(
                    "_method" to "put",
                    "authenticity_token" to form.authenticityToken,
                    "step" to "venue",
                ),
            )
            try {
                setEventVenue(success.permalink, venueForm, input)
            } catch (e: SessionExpiredException) {
                throw EventVenueSessionExpiredException(success.permalink, e.message ?: "Session expired", e)
            } catch (e: EventVenueException) {
                throw e
            } catch (e: CancellationException) {
                throw e
            } catch (e: UnexpectedResponseException) {
                // The venue form action was refused. The event already exists, so do not
                // let the caller show the filled form again: a second submit would
                // create a duplicate event.
                throw EventVenueException(
                    success.permalink,
                    "The event was created, but the app did not send its venue details. " +
                        "Edit the event on ravelry.com to add a venue.",
                    e,
                )
            } catch (e: Exception) {
                // Any other failure (403, network error, timeout). The event exists, so a
                // resubmit would duplicate it. A 403 is never a session expiry, so it
                // lands here and not in the branch above. The app may not know if Ravelry
                // saved the venue, so the text says "could not confirm".
                AppLog.error("createEvent venue step failed", e)
                throw EventVenueException(
                    success.permalink,
                    "The event was created, but the app could not confirm that its venue was saved. " +
                        "Check the event on ravelry.com and add a venue if it has none.",
                    e,
                )
            }
        }
        return success.permalink
    }

    /**
     * Completes an in-person event's venue details — the step Ravelry's own "Add Event"
     * flow shows immediately after creation. [createEvent] found a venue name specifically
     * to be required for the event to actually appear in the group's "upcoming events"
     * listing (a bare creation without one is a real, loadable event page that never
     * surfaces there; confirmed both through this client and manually on ravelry.com).
     *
     * Replays the website's own request — the [venueForm] embedded in the creation
     * response: a POST to its `action` with its hidden fields (a Rails `_method=put`
     * override plus `step=venue`) and the location fields. Success is a 302 back to the
     * event page (captured in a browser HAR of the real flow); a rejected submission
     * re-renders the venue form inline with a `ul.brief_error_messages` banner instead.
     */
    private suspend fun setEventVenue(
        eventPermalink: String,
        venueForm: EventVenueForm,
        input: NewEventInput,
    ) {
        // The venue form came back in the response to the POST to /events.
        val url = resolveFormAction(venueForm.action, RavelryEndpoints.EVENTS)
        val params = Parameters.build {
            venueForm.hiddenFields.forEach { (name, value) -> append(name, value) }
            input.venueName?.let { append("event[venue_name]", it) }
            input.countryId?.let { append("event[country_id]", it.toString()) }
            input.stateId?.let { append("event[state_id]", it.toString()) }
            input.city?.let { append("event[city]", it) }
            input.address?.let { append("event[address]", it) }
        }
        val outcome = web.postWebForm(url, params, what = "Venue step for event $eventPermalink")
        // Success is a redirect back to the event page; anything else means the venue was
        // NOT saved and the event won't be listed in the group — surface it rather than
        // silently returning as if the whole creation worked.
        val (status, body) = when (outcome) {
            is WebFormOutcome.Redirected -> {
                AppLog.d("setEventVenue -> ${outcome.status}")
                return
            }
            is WebFormOutcome.Ok -> outcome.status to outcome.body
            is WebFormOutcome.Rejected -> outcome.status to outcome.body
        }
        AppLog.d("setEventVenue -> $status")
        val errors = EventCreateResponseParser.parseErrors(body)
        // Shape only: the re-rendered venue form embeds the CSRF authenticity_token.
        AppLog.d(
            "setEventVenue rejected ($status), " +
                "errors=$errors, bodyLength=${body.length}",
        )
        val detail = if (errors.isNotEmpty()) errors.joinToString("; ") else "HTTP ${status.value}"
        throw EventVenueException(
            eventPermalink,
            "The event was created, but Ravelry didn't accept its venue details ($detail). " +
                "Until a venue is saved (e.g. by editing the event on ravelry.com) it won't " +
                "appear in the group's upcoming events.",
        )
    }

    private fun buildEventFormParameters(form: NewEventForm, input: NewEventInput) = Parameters.build {
        append("authenticity_token", form.authenticityToken)
        append("event[creation_id]", form.creationId)
        append("event[group_id]", input.groupId.toString())
        append("event[name]", input.name)
        append("event[event_setting_id]", if (input.online) "2" else "1")
        if (input.online) {
            input.categoryId?.let { append("event[online_event_type_id]", it.toString()) }
            input.startTimezone?.let { append("event[start_timezone]", it) }
            input.endTimezone?.let { append("event[end_timezone]", it) }
        } else {
            input.categoryId?.let { append("event[in_person_event_type_id]", it.toString()) }
            input.estimatedAttendance?.let { append("event[estimated_attendance]", it.toString()) }
            input.countryId?.let { append("event[country_id]", it.toString()) }
            input.stateId?.let { append("event[state_id]", it.toString()) }
            input.city?.let { append("event[city]", it) }
        }
        input.url?.takeIf { it.isNotBlank() }?.let { append("event[url]", it) }
        append("event[start_date]", input.startDate)
        append("event[start_time]", input.startTime)
        input.endDate?.takeIf { it.isNotBlank() }?.let { append("event[end_date]", it) }
        input.endTime?.takeIf { it.isNotBlank() }?.let { append("event[end_time]", it) }
        input.description?.takeIf { it.isNotBlank() }?.let { append("event[description]", it) }
        input.editorList?.takeIf { it.isNotBlank() }?.let { append("event[editor_list]", it) }
    }

    suspend fun getStatesForCountry(countryId: Long, authenticityToken: String): List<EventState> {
        val outcome = web.postWebForm(
            RavelryEndpoints.LOCATIONS_STATES,
            Parameters.build {
                append("authenticity_token", authenticityToken)
                append("from", "event")
                append("country_id", countryId.toString())
            },
            what = "States lookup for country $countryId",
            xhr = WebXhr(referer = RavelryEndpoints.EVENTS_NEW, csrfToken = authenticityToken),
        )
        // An expired session 302s this POST to the login page; web.postWebForm turns that
        // into SessionExpiredException. Without it the login page's body fed
        // parseStateOptions and rendered as "this country has no states" — a silent
        // dead-end in a form the user has already typed into.
        // (NewEventViewModel.loadStates signals re-login on a session expiry and softens
        // any other failure to an empty list.)
        val rawBody = when (outcome) {
            is WebFormOutcome.Ok -> outcome.body
            is WebFormOutcome.Rejected -> outcome.body
            is WebFormOutcome.Redirected -> ""
        }
        // Shape only: the page body can carry the CSRF authenticity_token.
        AppLog.d(
            "getStatesForCountry($countryId) raw; status=${outcome.status} bodyLength=${rawBody.length}",
        )
        val states = parseStateOptions(rawBody)
        AppLog.d("getStatesForCountry($countryId) -> ${states.size} states")
        return states
    }

    /**
     * Extracts the state `<option>`s from the states response — an
     * `Element.update("state_options", "...")` script whose HTML payload is a JS string
     * literal with its markup escaped: angle brackets as JS unicode escapes (backslash-u003C
     * / -u003E) and quotes as backslash-quote, confirmed on-device. It must be unescaped
     * ([unescapeRjsPayload]) before it parses as HTML at all.
     */
    private fun parseStateOptions(raw: String): List<EventState> {
        val html = unescapeRjsPayload(raw)
        return ScrapedForm.options(Ksoup.parse(html)).mapNotNull { option ->
            val id = option.value.toLongOrNull() ?: return@mapNotNull null
            if (option.label.isEmpty()) null else EventState(id, option.label)
        }
    }

    suspend fun setEventAttendance(
        eventPermalink: String,
        attending: Boolean,
        csrfToken: String,
    ): Boolean {
        val url = if (attending) {
            RavelryEndpoints.eventAttend(eventPermalink)
        } else {
            RavelryEndpoints.eventUnattend(eventPermalink)
        }
        // An expired cookie throws SessionExpiredException (same shape as the other
        // cookie-authed POSTs): read as a plain `false`, the caller's expiry branch was dead
        // code and the RSVP toggle just snapped back with no re-login prompt, forever.
        val outcome = web.postWebForm(
            url,
            Parameters.build { append("authenticity_token", csrfToken) },
            what = "Attendance change for event $eventPermalink",
        )
        val accepted = outcome is WebFormOutcome.Ok && outcome.status == HttpStatusCode.OK
        AppLog.d("setEventAttendance(attending=$attending) -> status=${outcome.status} accepted=$accepted")
        return accepted
    }
}
