package com.myhobbyislearning.fibersocial.feed

import com.myhobbyislearning.fibersocial.auth.ForbiddenException
import com.myhobbyislearning.fibersocial.auth.HttpException
import com.myhobbyislearning.fibersocial.auth.OAuthRejectedException
import com.myhobbyislearning.fibersocial.auth.MessageReadScopeRequiredException
import com.myhobbyislearning.fibersocial.auth.SessionExpiredException
import com.fleeksoft.ksoup.Ksoup
import com.myhobbyislearning.fibersocial.auth.TokenStorage
import com.myhobbyislearning.fibersocial.debug.DebugLog
import com.myhobbyislearning.fibersocial.debug.describeException
import com.myhobbyislearning.fibersocial.events.EventAttendee
import com.myhobbyislearning.fibersocial.events.EventDetail
import com.myhobbyislearning.fibersocial.events.EventPageParser
import com.myhobbyislearning.fibersocial.events.EventPeopleParser
import com.myhobbyislearning.fibersocial.events.EventSummary
import com.myhobbyislearning.fibersocial.events.EventCreateResponseParser
import com.myhobbyislearning.fibersocial.events.EventCreateResult
import com.myhobbyislearning.fibersocial.events.EventState
import com.myhobbyislearning.fibersocial.events.EventVenueException
import com.myhobbyislearning.fibersocial.events.EventVenueForm
import com.myhobbyislearning.fibersocial.events.GroupEventsParser
import com.myhobbyislearning.fibersocial.events.GroupPageInfo
import com.myhobbyislearning.fibersocial.events.NewEventForm
import com.myhobbyislearning.fibersocial.events.NewEventFormParser
import com.myhobbyislearning.fibersocial.events.NewEventInput
import com.myhobbyislearning.fibersocial.events.SavedEvent
import com.myhobbyislearning.fibersocial.events.SavedEventsParser
import com.myhobbyislearning.fibersocial.feed.models.ActivityType
import com.myhobbyislearning.fibersocial.feed.models.Group
import com.myhobbyislearning.fibersocial.feed.models.Post
import com.myhobbyislearning.fibersocial.feed.models.RavelryUser
import com.myhobbyislearning.fibersocial.feed.models.UserSearchResult
import com.myhobbyislearning.fibersocial.profile.UserProfile
import com.myhobbyislearning.fibersocial.feed.models.Topic
import com.myhobbyislearning.fibersocial.messages.Message
import com.myhobbyislearning.fibersocial.messages.MessageFolder
import com.myhobbyislearning.fibersocial.feed.models.VoteType
import com.myhobbyislearning.fibersocial.projects.PatternInfo
import com.myhobbyislearning.fibersocial.projects.ProjectComment
import com.myhobbyislearning.fibersocial.projects.ProjectDetail
import com.myhobbyislearning.fibersocial.projects.ProjectPhoto
import com.myhobbyislearning.fibersocial.projects.ProjectSummary
import com.myhobbyislearning.fibersocial.scrape.ScrapedForm
import io.ktor.client.HttpClient
import io.ktor.client.request.forms.FormDataContent
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.forms.submitForm
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.request
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.Url
import io.ktor.http.isSuccess
import io.ktor.http.parameters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Clock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

private const val BASE_URL = "https://api.ravelry.com"
private const val WWW_URL = "https://www.ravelry.com"

/**
 * Topics requested per [RavelryApiClient.getGroupTopics] page. Tunable knob for feed
 * responsiveness (issue #106) — a smaller value returns the first screenful faster, a
 * larger one means fewer round-trips while the user scrolls.
 */
const val DEFAULT_FEED_PAGE_SIZE = 25

/**
 * Posts requested per [RavelryApiClient.getTopicPosts] page (issue #202). Same trade-off
 * as [DEFAULT_FEED_PAGE_SIZE]: smaller pages show the thread faster and page in more
 * often; larger pages mean fewer round-trips as the user scrolls a long thread.
 */
const val DEFAULT_POSTS_PAGE_SIZE = 25

/**
 * Private messages requested per [RavelryApiClient.getMessages] page (issue #366).
 *
 * Deliberately 25, matching [DEFAULT_FEED_PAGE_SIZE], NOT Ravelry's server-side default
 * of 100. Two reasons: the docs explicitly recommend a smaller page when asking for the
 * `full` output format (bodies make each row far heavier than a topic row), and inboxes
 * are commonly enormous — the docs call out users with "very large numbers of messages
 * that have been marked as unread", so a 100-row first page would be the slowest screen
 * in the app for exactly the users who use messages most.
 */
const val DEFAULT_MESSAGES_PAGE_SIZE = 25

/**
 * Users requested per [RavelryApiClient.searchUsers] call (issue #367).
 *
 * Ravelry's own default is 50 and its documented maximum is 500. We ask for less because
 * this feeds a recipient PICKER, not a search results page: a user scanning for one person
 * either sees them in the first handful of hits or refines the term, so rows past ~25 are
 * paid for (bandwidth, avatar fetches) and never read.
 */
const val DEFAULT_USER_SEARCH_LIMIT = 25

/**
 * Every `/search.json` result type EXCEPT `User`, verbatim from the endpoint's own `types`
 * enumeration in the API docs.
 *
 * A deny-list, used by [RavelryApiClient.searchUsers] as a backstop to the server-side
 * `types=User` filter. It is spelled out this way — rather than as `type == "user"` — so
 * that an unfamiliar or re-spelled USER type still reaches the recipient picker. See the
 * fail-open reasoning on [RavelryApiClient.searchUsers].
 *
 * If Ravelry adds a new non-user result type, the worst that happens is one stray row in a
 * picker until this list is updated; nothing breaks.
 */
private val NON_USER_SEARCH_TYPES = listOf(
    "PatternAuthor", "PatternSource", "Pattern", "YarnCompany", "Yarn",
    "Group", "Event", "Project", "Page", "Topic", "Shop",
)
// coerceInputValues: a defensive safety net for when Ravelry returns an explicit JSON null
// for a field our model declares non-nullable-with-default. kotlinx.serialization applies a
// field default only when the key is ABSENT — an explicit null otherwise throws — so this
// coerces such nulls back to the default. (The known offender, forum_post.editable, is now
// modelled as nullable because its null carries meaning; see Post.editable. This flag stays
// on to guard the remaining non-null fields, e.g. a null body_html/body.)
private val lenientJson = Json { ignoreUnknownKeys = true; coerceInputValues = true }

// Ravelry has no API endpoint for "groups this user is a member of".
// We scrape the memberships page on www.ravelry.com using the session cookie
// captured during WebView OAuth login, then resolve each group's forum_id via the API.
private val GROUP_PERMALINK_REGEX = Regex("""href="https://www\.ravelry\.com/groups/([^"]+)"""")

// Ravelry appends "-2", "-3", etc. to a group's permalink when its base slug is already
// taken by another group (e.g. "example-fiber-circle-2"). That trailing digit isn't
// part of the group's actual name, so including it in a search query pollutes the match
// and can push small/niche groups out of the top page_size=25 results.
private val TRAILING_DISAMBIGUATOR_REGEX = Regex("""-\d+$""")

/**
 * Low-level HTTP client for the Ravelry API and Ravelry web scraping.
 *
 * All API calls use the Bearer token from [TokenStorage]. On a 401/403 response,
 * [refreshToken] is invoked (if provided) and the request is retried once. If the
 * token endpoint rejects the refresh, or [refreshToken] is null, [SessionExpiredException]
 * is thrown. Any other refresh failure (network error, timeout, 5xx) is rethrown as is.
 * Group membership data is obtained by scraping `www.ravelry.com` with the session
 * cookie (also from [TokenStorage]), because Ravelry exposes no API endpoint for
 * listing a user's group memberships.
 *
 * @param httpClient Ktor client with JSON content negotiation configured.
 * @param tokenStorage Source of the Bearer token and session cookie.
 * @param refreshToken Suspend callback that refreshes the access token and saves the
 *   new token to [tokenStorage]. Called on 401 responses, on a 403 whose body identifies
 *   an invalid/expired/revoked OAuth token (see [isInvalidOAuthTokenBody]), and proactively
 *   when the token is within 60 seconds of expiry. Pass `null` to disable auto-refresh.
 *   Any other 403 is a valid token without permission, which refreshing cannot fix, and
 *   surfaces as [ForbiddenException] instead.
 */
class RavelryApiClient(
    private val httpClient: HttpClient,
    private val tokenStorage: TokenStorage,
    private val refreshToken: (suspend () -> Unit)? = null,
) {
    private suspend fun accessToken(): String =
        tokenStorage.load()?.accessToken ?: throw SessionExpiredException("Not authenticated")

    private suspend fun sessionCookie(): String =
        tokenStorage.load()?.sessionCookie ?: throw SessionExpiredException("No session cookie — re-login required")

    private suspend fun authenticatedRequest(block: suspend () -> HttpResponse): String {
        // Proactive: refresh if token expires within 60 seconds (best-effort; 401 path handles failures)
        tokenStorage.load()?.let { token ->
            val now = Clock.System.now().toEpochMilliseconds()
            if (token.refreshToken.isNotEmpty() && token.expiresAt - now < 60_000L) {
                try {
                    tryRefresh(token.accessToken)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Best-effort: the request below runs anyway; a 401 retries the refresh.
                }
            }
        }

        val response = block()
        if (response.status == HttpStatusCode.Forbidden) {
            val bodyText = response.bodyAsText()
            // Logged unconditionally (both branches below) so a future 403 that doesn't
            // match isInvalidOAuthTokenBody's known phrasing is diagnosable straight from
            // device logcat instead of needing a fresh live API probe like the one that
            // root-caused this (see isInvalidOAuthTokenBody's doc). Bodies here are Ravelry
            // server error text, never request/response auth headers, so this is safe to log.
            println("FiberSocial: 403 for ${redactedPath(response.request.url.encodedPath)} (${bodyText.length} chars)")
            // Most 403s mean the token is valid but lacks permission (e.g. missing OAuth
            // scope, moderator-only action) — refreshing or re-logging-in cannot fix that,
            // so it must not be classified as session expiry (issue #82). But Ravelry's
            // OAuth gateway itself also answers an invalid/expired/revoked Bearer token
            // with a 403 (not the 401 the OAuth spec would suggest), distinguishable by a
            // plain-text "OAuth 2 token is not valid" body instead of the JSON `errors` body
            // a genuine in-app permission 403 returns. That flavor of 403 is exactly a
            // session expiry, so it's routed through the same refresh-and-retry path as 401.
            if (!isInvalidOAuthTokenBody(bodyText)) {
                throw ForbiddenException(forbiddenMessage(response), bodyText.take(200))
            }
            return retryAfterAuthFailure(response, block)
        }
        if (response.status == HttpStatusCode.Unauthorized) {
            return retryAfterAuthFailure(response, block)
        }
        return successBody(response)
    }

    /**
     * The body of [response], or an [HttpException] when the status is not a success. This
     * stops a JSON error body from decoding to an empty page, and an HTML error page from
     * reaching the JSON decoder.
     */
    private suspend fun successBody(response: HttpResponse): String {
        if (!response.status.isSuccess()) {
            val path = redactedPath(response.request.url.encodedPath)
            println("FiberSocial: HTTP ${response.status.value} for $path")
            throw HttpException(response.status.value, path)
        }
        return response.bodyAsText()
    }

    private suspend fun retryAfterAuthFailure(
        response: HttpResponse,
        block: suspend () -> HttpResponse,
    ): String {
        val tokenUsedForFailedRequest = response.request.headers[HttpHeaders.Authorization]
            ?.removePrefix("Bearer ")
            ?.takeIf { it.isNotBlank() }
            ?: (tokenStorage.load()?.accessToken ?: throw SessionExpiredException("Session expired"))
        tryRefresh(tokenUsedForFailedRequest)
        val retried = block()
        if (retried.status == HttpStatusCode.Unauthorized) {
            throw SessionExpiredException("Session expired")
        }
        if (retried.status == HttpStatusCode.Forbidden) {
            val retriedBody = retried.bodyAsText()
            println("FiberSocial: 403 on retry for ${redactedPath(retried.request.url.encodedPath)} (${retriedBody.length} chars)")
            if (isInvalidOAuthTokenBody(retriedBody)) {
                throw SessionExpiredException("Session expired")
            }
            throw ForbiddenException(forbiddenMessage(retried), retriedBody.take(200))
        }
        return successBody(retried)
    }

    // Deliberately avoids the literal status code: parts of the UI pattern-match
    // "401"/"403" in error messages to detect expired sessions.
    private fun forbiddenMessage(response: HttpResponse): String =
        "Permission denied for ${redactedPath(response.request.url.encodedPath)}"

    /**
     * Whether [response] is a redirect to Ravelry's login/account pages — how the website
     * signals an expired session on its form POSTs. Ktor doesn't follow redirects for
     * POST, so the 3xx surfaces directly, and the Location header is the only thing that
     * distinguishes an expired session from a successful write's own redirect. Matched
     * against the redirect's URL PATH, not a raw substring of the whole Location string —
     * a real permalink containing "account"/"login" elsewhere (e.g. a group named
     * "login-fanatics") must not false-positive as a session-expiry redirect.
     */
    private fun isLoginRedirect(response: HttpResponse): Boolean {
        val redirectPath = response.headers[HttpHeaders.Location]
            ?.let { runCatching { Url(it).encodedPath }.getOrDefault(it) }
            .orEmpty()
        return redirectPath.startsWith("/login") || redirectPath.startsWith("/account")
    }

    // Confirmed against the live API: a request with a garbage Bearer token comes back
    // as `403` with this exact plain-text body (content-type text/html), issued by
    // Ravelry's OAuth gateway before the request ever reaches the JSON API layer — unlike
    // a genuine in-app permission 403, which returns a JSON `errors` body instead.
    //
    // Matches the full "oauth 2 token is not valid" phrase, not just "oauth 2 token":
    // a genuine permission 403 for a stale token *scope* (issue #367's
    // withMessagingForbiddenMessage cause (b) — a token minted before message-write was
    // added to SCOPE) is exactly the kind of body that could plausibly also mention
    // "OAuth 2 token" (e.g. "this OAuth 2 token doesn't have the required scope") without
    // being the gateway's invalid-token case. Refreshing can't fix a scope problem, so
    // misclassifying that as session expiry would route it into the full forced-logout
    // flow instead of withMessagingForbiddenMessage's friendly in-context message. The
    // narrower phrase is what the live-confirmed gateway body actually contains, so it
    // stays a precise match rather than a broader, riskier one.
    private fun isInvalidOAuthTokenBody(bodyText: String): Boolean =
        bodyText.contains("oauth 2 token is not valid", ignoreCase = true)

    private suspend fun tryRefresh(tokenUsedForRequest: String) {
        val doRefresh = refreshToken ?: throw SessionExpiredException("Session expired")
        refreshMutex.withLock {
            // If some other caller already refreshed away from the token that was used by
            // the request that triggered this path, nothing more to do here.
            val currentToken = tokenStorage.load()?.accessToken
            if (currentToken != null && currentToken != tokenUsedForRequest) return
            try {
                doRefresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: SessionExpiredException) {
                throw e
            } catch (e: OAuthRejectedException) {
                // The token endpoint refused the refresh token: the session is really over.
                // Any other failure (network, timeout, 5xx) is transient and propagates as is,
                // so a network blip does not log the user out.
                throw SessionExpiredException("Token refresh rejected: ${e.message}")
            }
        }
    }

    /**
     * Returns the currently authenticated Ravelry user.
     *
     * @return [RavelryUser] for the owner of the stored Bearer token.
     */
    suspend fun getCurrentUser(): RavelryUser {
        val raw = authenticatedRequest {
            httpClient.get("$BASE_URL/current_user.json") {
                header(HttpHeaders.Authorization, "Bearer ${accessToken()}")
            }
        }
        return lenientJson.decodeFromString<CurrentUserResponse>(raw).user
    }

    /**
     * Returns [username]'s public profile (issue #194).
     *
     * @param username Ravelry username; the profile endpoint accepts it as the `{id}`.
     */
    suspend fun getUserProfile(username: String): UserProfile {
        val raw = authenticatedRequest {
            httpClient.get("$BASE_URL/people/$username.json") {
                header(HttpHeaders.Authorization, "Bearer ${accessToken()}")
            }
        }
        return lenientJson.decodeFromString<UserProfileResponse>(raw).user
    }

    /**
     * Returns the list of groups [username] is a member of.
     *
     * Scrapes `www.ravelry.com/people/{username}/groups/memberships` using the session cookie,
     * extracts group permalinks, then resolves each via a search call to get the [Group]
     * (including `forum_id`). The search calls are made in parallel.
     *
     * @param username Ravelry username whose memberships to fetch.
     * @return Groups the user belongs to. Groups not found via search are silently omitted.
     * @throws ForbiddenException on 403 — valid session, but no permission for this page.
     * @throws SessionExpiredException per [scrapeHtml]. This must throw rather than return
     *   an empty list for a dead session cookie: `Loaded.groups.isEmpty()` is what the feed
     *   trusts to mean "this user belongs to no groups" (it drives the no-groups
     *   onboarding, issue #431), and before this guard an expired cookie's login-page
     *   redirect scraped as zero permalinks and reported a long-time member as group-less.
     */
    suspend fun getUserGroups(username: String): List<Group> =
        getUserGroupsResult(username).groups

    /**
     * Like [getUserGroups], but also reports whether every membership the page listed
     * resolved to a [Group]. [getGroup] swallows search failures (a 429/500 and a genuine
     * "no such group" both come back null), so a short list is ambiguous: callers that
     * would act on a group's ABSENCE (the sync pruning subscriptions, issue #510) must
     * check [UserGroupsResult.complete] first.
     */
    suspend fun getUserGroupsResult(username: String): UserGroupsResult = coroutineScope {
        val html = scrapeHtml(
            "https://www.ravelry.com/people/$username/groups/memberships",
            "/people/",
            "Group memberships",
        )

        val permalinks = GROUP_PERMALINK_REGEX.findAll(html)
            .map { it.groupValues[1] }
            .distinct()
            .toList()

        // Count only: the permalinks are the user's group memberships.
        DebugLog.log("getUserGroups scraped ${permalinks.size} groups")

        val resolved = permalinks.map { permalink ->
            async { getGroup(permalink) }
        }.awaitAll().filterNotNull()
        UserGroupsResult(groups = resolved, complete = resolved.size == permalinks.size)
    }

    /**
     * Returns the upcoming events listed on a group's page.
     *
     * Ravelry has no events API, so this scrapes `www.ravelry.com/groups/{permalink}`
     * with the session cookie and parses the "upcoming events" box (see
     * [GroupEventsParser]). Groups without the box yield an empty list.
     *
     * A thin wrapper over [getGroupPage] for callers (e.g. the notification sync
     * runner) that only need the events, not moderator status.
     *
     * @param groupPermalink The group's permalink, e.g. `example-fiber-circle-2`.
     * @throws ForbiddenException on 403 — valid session, but no permission for this page.
     * @throws SessionExpiredException if the session cookie is rejected (401, or a
     *   redirect off the group page — Ravelry sends expired sessions to the login page).
     * @throws IllegalStateException on any other non-2xx response.
     */
    suspend fun getGroupEvents(groupPermalink: String): List<EventSummary> =
        getGroupPage(groupPermalink).events

    /**
     * Fetches one page of a group's member activity — project photos, stash, favorites and
     * the rest (epic #483).
     *
     * Ravelry has no group-activity JSON API (its whole `groups` namespace is
     * `groups/search.json`, and `/people/{username}/friends/activity.json` is scoped to
     * friends rather than group members), so this scrapes the website with the session
     * cookie and parses it with [GroupActivityParser].
     *
     * **Deliberately requests `/groups/browse/activity/{permalink}` rather than the prettier
     * `/groups/{permalink}/activity`.** The pretty URL renders whatever type filter the user
     * last chose on the Ravelry *website* — that selection is sticky server-side and appears
     * nowhere in the URL, so requesting it would silently inherit a browser-side preference
     * and could drop up to seven of the eight activity types, with nothing in the response
     * indicating anything was missing. The `browse` route takes the types as explicit query
     * parameters; it is also the route Ravelry's own paginator links to.
     *
     * All eight types are always requested ([ActivityType.allQueryKeys]) — per-type
     * filtering is not a product requirement, and an omitted type is content silently gone.
     *
     * **Naming:** not `getGroupActivity`. [FeedRepository] already has a private helper by
     * that name meaning "newest reply timestamp per group", which feeds the drawer's dots
     * and is unrelated to this feature.
     *
     * @param groupPermalink The group's permalink, e.g. `example-fiber-circle`.
     * @param page 1-based page number. Ravelry serves [GroupActivityParser.PAGE_SIZE] items
     *   per page over a rolling ~30-day window.
     * @throws ForbiddenException on 403 — valid session, but no permission for this group.
     * @throws SessionExpiredException if the session cookie is rejected (401, or a redirect
     *   off the groups path — Ravelry sends expired sessions to the login page).
     * @throws IllegalStateException on any other non-2xx response.
     */
    suspend fun getGroupActivityPage(groupPermalink: String, page: Int): ActivityPage {
        val types = ActivityType.allQueryKeys.joinToString("&") { "$it=1" }
        val html = scrapeHtml(
            "$WWW_URL/groups/browse/activity/$groupPermalink?page=$page&$types",
            "/groups/",
            "Activity page $page for $groupPermalink",
        )
        val activityPage = GroupActivityParser.parse(html)
        println(
            "FiberSocial: getGroupActivityPage(page=$page) -> " +
                "${activityPage.items.size} items, hasMore=${activityPage.hasMore}",
        )
        return activityPage
    }

    /**
     * Scrapes a group's page once for both its upcoming events and whether the current
     * user moderates the group — the two things [EventsViewModel] needs, both found on
     * the same page, so callers wanting both should use this instead of a separate
     * [getGroupEvents] call plus a second fetch (see [GroupEventsParser.parseIsModerator]).
     *
     * @param groupPermalink The group's permalink, e.g. `example-fiber-circle-2`.
     * @throws ForbiddenException on 403 — valid session, but no permission for this page.
     * @throws SessionExpiredException if the session cookie is rejected (401, or a
     *   redirect off the group page — Ravelry sends expired sessions to the login page).
     * @throws IllegalStateException on any other non-2xx response.
     */
    suspend fun getGroupPage(groupPermalink: String): GroupPageInfo {
        val html = scrapeHtml("https://www.ravelry.com/groups/$groupPermalink", "/groups/",
            "Group page for $groupPermalink")
        val info = GroupPageInfo(
            events = GroupEventsParser.parse(html),
            isModerator = GroupEventsParser.parseIsModerator(html),
        )
        println("FiberSocial: getGroupPage -> ${info.events.size} events, isModerator=${info.isModerator}")
        return info
    }

    /**
     * Returns the full details of an event, or null when [eventPermalink] doesn't
     * resolve to an event page.
     *
     * Ravelry has no events API, so this scrapes `www.ravelry.com/events/{permalink}`
     * with the session cookie (see [EventPageParser]).
     *
     * @param eventPermalink The event's slug, e.g. `wednesday-hh-at-example-taproom-39`
     *   (from [EventSummary.permalink]).
     * @throws ForbiddenException on 403 — valid session, but no permission for this page.
     * @throws SessionExpiredException if the session cookie is rejected (401, or a
     *   redirect off the event page — Ravelry sends expired sessions to the login page).
     * @throws IllegalStateException on any other non-2xx response.
     */
    suspend fun getEvent(eventPermalink: String): EventDetail? {
        val html = scrapeHtml("https://www.ravelry.com/events/$eventPermalink", "/events/",
            "Event page for $eventPermalink")
        val detail = EventPageParser.parse(html)
        println("FiberSocial: getEvent -> ${if (detail != null) "found" else "NOT AN EVENT PAGE"}")
        return detail
    }

    /**
     * Returns the people attending an event, in the order the people page lists them.
     *
     * Ravelry has no events API, so this scrapes
     * `www.ravelry.com/events/{permalink}/people` with the session cookie (see
     * [EventPeopleParser]). An event with no attendees yields an empty list.
     *
     * @throws ForbiddenException on 403 — valid session, but no permission for this page.
     * @throws SessionExpiredException if the session cookie is rejected (401, or a
     *   redirect off the events path — Ravelry sends expired sessions to the login page).
     * @throws IllegalStateException on any other non-2xx response.
     */
    suspend fun getEventAttendees(eventPermalink: String): List<EventAttendee> {
        val html = scrapeHtml("https://www.ravelry.com/events/$eventPermalink/people", "/events/",
            "Event people page for $eventPermalink")
        val attendees = EventPeopleParser.parse(html)
        println("FiberSocial: getEventAttendees -> ${attendees.size} attendees")
        return attendees
    }

    /**
     * Returns the events the current user has saved (RSVP'd to), in the order the
     * "My Saved Events" page lists them.
     *
     * Ravelry has no events API, so this scrapes `www.ravelry.com/events/saved` with
     * the session cookie (see [SavedEventsParser]). The listing carries dates but no
     * times — call [getEvent] for a saved event's exact start time. It may include
     * past events and repeats recurring events once per occurrence; filtering is the
     * consumer's job.
     *
     * @throws ForbiddenException on 403 — valid session, but no permission for this page.
     * @throws SessionExpiredException per [scrapeHtml].
     */
    suspend fun getSavedEvents(): List<SavedEvent> {
        // Exact prefix, unlike the permalink scrapers: there is no canonicalization
        // to tolerate for this fixed page, and a session-limited redirect to another
        // /events/* page (search, landing) renders similar markup that would
        // otherwise parse as a bogus RSVP list.
        val html = scrapeHtml("https://www.ravelry.com/events/saved", "/events/saved",
            "Saved events page")
        val saved = SavedEventsParser.parse(html)
        println("FiberSocial: getSavedEvents -> ${saved.size} saved events")
        return saved
    }

    /**
     * Scrapes the "New Event" form for a group — a moderator-only page listing every
     * field (and each dropdown's current option list: countries, event categories, time
     * zones) needed to create an event, plus the CSRF token and draft ID [createEvent]
     * needs (see [NewEventFormParser]).
     *
     * @param groupId The group's numeric [com.myhobbyislearning.fibersocial.feed.models.Group.id].
     * @throws ForbiddenException on 403 — valid session, but no permission for this page.
     * @throws SessionExpiredException if the session cookie is rejected (401, or a
     *   redirect off the new-event path — Ravelry sends expired sessions to the login
     *   page). A non-moderator with a valid session may also redirect elsewhere and
     *   surface here, since Ravelry's own response doesn't distinguish the two cases.
     * @throws IllegalStateException on any other non-2xx response, or when the page
     *   loaded but didn't contain the expected form.
     */
    suspend fun getNewEventForm(groupId: Long): NewEventForm {
        val html = scrapeHtml("https://www.ravelry.com/events/new?group=$groupId", "/events/new",
            "New event form for group $groupId")
        return NewEventFormParser.parse(html)
            ?: error("New event form for group $groupId didn't contain the expected form")
    }

    /**
     * Creates a new event, moderator-only. There is no events API, so this replays the
     * website's own "New Event" form submission — `POST www.ravelry.com/events` with the
     * CSRF token and draft ID from [form] (call [getNewEventForm] first) plus [input]'s
     * fields (see [EventCreateResponseParser]).
     *
     * Unlike other website writes in this client, a successful creation responds with
     * HTTP 200 (not a redirect) and shows a follow-up "choose a venue" step for the new
     * event. For in-person events this call completes that step too — the event doesn't
     * appear in its group's "upcoming events" box until the venue (name and address)
     * is saved, confirmed on-device and on ravelry.com. Online events have no venue step.
     *
     * @return The new event's permalink.
     * @throws IllegalStateException wrapping Ravelry's own validation messages (e.g.
     *   "City is required") when [input] is rejected.
     * @throws EventVenueException when the event was created but the venue step was
     *   rejected — the event exists, so callers must not blindly retry the whole call.
     */
    suspend fun createEvent(form: NewEventForm, input: NewEventInput): String {
        val response = httpClient.post("$WWW_URL/events") {
            header(HttpHeaders.Cookie, sessionCookie())
            setBody(FormDataContent(buildEventFormParameters(form, input)))
        }
        if (isLoginRedirect(response)) {
            throw SessionExpiredException("Event creation redirected to login")
        }
        if (response.status == HttpStatusCode.Forbidden) {
            throw ForbiddenException(forbiddenMessage(response))
        }
        val result = EventCreateResponseParser.parse(response.bodyAsText())
        // Never print $result: Success.venueForm.hiddenFields carries the CSRF authenticity_token.
        println(
            "FiberSocial: createEvent(groupId=${input.groupId}) -> " + when (result) {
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
                action = "/events/${success.permalink}",
                hiddenFields = listOf(
                    "_method" to "put",
                    "authenticity_token" to form.authenticityToken,
                    "step" to "venue",
                ),
            )
            setEventVenue(success.permalink, venueForm, input)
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
        val url = if (venueForm.action.startsWith("http")) venueForm.action else WWW_URL + venueForm.action
        val response = httpClient.post(url) {
            header(HttpHeaders.Cookie, sessionCookie())
            setBody(
                FormDataContent(
                    Parameters.build {
                        venueForm.hiddenFields.forEach { (name, value) -> append(name, value) }
                        input.venueName?.let { append("event[venue_name]", it) }
                        input.countryId?.let { append("event[country_id]", it.toString()) }
                        input.stateId?.let { append("event[state_id]", it.toString()) }
                        input.city?.let { append("event[city]", it) }
                        input.address?.let { append("event[address]", it) }
                    },
                ),
            )
        }
        println("FiberSocial: setEventVenue -> ${response.status}")
        if (isLoginRedirect(response)) {
            throw SessionExpiredException("Venue step for event $eventPermalink redirected to login")
        }
        if (response.status == HttpStatusCode.Forbidden) {
            throw ForbiddenException(forbiddenMessage(response))
        }
        // Success is a redirect back to the event page; anything else means the venue was
        // NOT saved and the event won't be listed in the group — surface it rather than
        // silently returning as if the whole creation worked.
        if (response.status.value in 300..399) return
        val body = response.bodyAsText()
        val errors = EventCreateResponseParser.parseErrors(body)
        // Shape only: the re-rendered venue form embeds the CSRF authenticity_token.
        println(
            "FiberSocial: setEventVenue rejected (${response.status}), " +
                "errors=$errors, bodyLength=${body.length}",
        )
        val detail = if (errors.isNotEmpty()) errors.joinToString("; ") else "HTTP ${response.status.value}"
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

    /**
     * Returns the state/region options for [countryId], for the "State/Region" dropdown
     * that appears after choosing a country on the new-event form.
     *
     * Ravelry has no JSON endpoint for this — the form's own JavaScript triggers a
     * Prototype.js `Ajax.Request('.../locations/states', {parameters:'from=event&country_id=' + id})`.
     * Prototype's `Ajax.Request` defaults to POST with `parameters` as the form body (not
     * a GET query string, which 404s — confirmed on-device), and `evalScripts:true` means
     * the response is an inline `<script>` that rewrites the state `<select>` rather than
     * a documented JSON/HTML body. This extracts `<option value="id">name</option>` pairs
     * from the raw response text wherever they appear, tolerating whatever wrapper script
     * Ravelry sends them in; a country with no state list (or an unrecognized response)
     * yields an empty list.
     *
     * @param countryId A [NewEventForm.countries] ID.
     * @param authenticityToken The CSRF token from the new-event form
     *   ([NewEventForm.authenticityToken]). Without a token this POST is bounced with a
     *   302 back to its own URL (Rails' unverified-request handling — reproduced
     *   on-device AND with plain curl regardless of `X-Requested-With`/`Accept`
     *   headers); the browser succeeds because Ravelry's JS attaches the page token to
     *   every Ajax request. Sent both as the `authenticity_token` param and the
     *   `X-CSRF-Token` header to cover either verification path.
     */
    suspend fun getStatesForCountry(countryId: Long, authenticityToken: String): List<EventState> {
        val response = httpClient.post("$WWW_URL/locations/states") {
            header(HttpHeaders.Cookie, sessionCookie())
            // request.xhr? gating: Prototype.js's own Ajax.Request sets this header
            // automatically, and Rails renders the evalScripts response only for AJAX.
            header("X-Requested-With", "XMLHttpRequest")
            // Prototype's default Accept — text/javascript first, so Rails' format
            // negotiation picks the JS (inline <script>) response over HTML.
            header(HttpHeaders.Accept, "text/javascript, text/html, application/xml, text/xml, */*")
            header("X-CSRF-Token", authenticityToken)
            header(HttpHeaders.Origin, WWW_URL)
            header(HttpHeaders.Referrer, "$WWW_URL/events/new")
            setBody(
                FormDataContent(
                    Parameters.build {
                        append("authenticity_token", authenticityToken)
                        append("from", "event")
                        append("country_id", countryId.toString())
                    },
                ),
            )
        }
        // An expired session 302s this POST to the login page; without the check the
        // login page's body fed parseStateOptions and rendered as "this country has
        // no states" — a silent dead-end in a form the user has already typed into.
        // (NewEventViewModel.loadStates currently softens any failure to an empty
        // list, but the client must still tell the truth about why.)
        if (isLoginRedirect(response)) {
            throw SessionExpiredException("States lookup for country $countryId redirected to login")
        }
        val rawBody = response.bodyAsText()
        // Shape only: the page body can carry the CSRF authenticity_token.
        println(
            "FiberSocial: getStatesForCountry($countryId) raw (${response.status}); " +
                "Location=${response.headers[HttpHeaders.Location]}; " +
                "final path=${response.request.url.encodedPath}; bodyLength=${rawBody.length}",
        )
        val states = parseStateOptions(rawBody)
        println("FiberSocial: getStatesForCountry($countryId) -> ${states.size} states")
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

    /**
     * Fetches a `www.ravelry.com` page with the session cookie, failing loudly when the
     * response is not an authenticated 200 — otherwise auth failures would be
     * indistinguishable from a page that merely lacks the scraped markup.
     *
     * @throws ForbiddenException on 403 — the session is valid but lacks permission for
     *   this page (e.g. a members-only group). Re-authenticating can't fix it, so callers
     *   must surface an error instead of bouncing the user to login (issue #82).
     * @throws SessionExpiredException on 401, or when the (Ktor-followed) redirect chain
     *   lands outside [expectedPathPrefix] — an expired session cookie surfaces as a 302
     *   to the login page, not an error status. Redirects within the prefix (permalink
     *   canonicalization) are fine.
     * @throws IllegalStateException on any other non-2xx response.
     *
     * @param ajax Requests the endpoint the way Ravelry's own Prototype.js
     *   `Ajax.Request` would — `X-Requested-With` plus Prototype's `Accept` — for routes
     *   that only render for XHR (Rails `request.xhr?` gating). The response is then a
     *   JavaScript payload rather than a page; see [unescapeRjsPayload].
     */
    private suspend fun scrapeHtml(
        url: String,
        expectedPathPrefix: String,
        what: String,
        ajax: Boolean = false,
    ): String {
        val response = httpClient.get(url) {
            header(HttpHeaders.Cookie, sessionCookie())
            if (ajax) {
                header("X-Requested-With", "XMLHttpRequest")
                header(HttpHeaders.Accept, "text/javascript, text/html, application/xml, text/xml, */*")
            } else {
                header(HttpHeaders.Accept, "text/html")
            }
        }
        when {
            // 403 means the cookie is valid but this page is off-limits (permission), not
            // an expired session — distinguish it so it doesn't force a needless re-login.
            // forbiddenMessage() deliberately omits the literal status code: FeedErrorState
            // pattern-matches "401"/"403" in error text to detect expired sessions, and a
            // message containing "403" here would make this route back to that same
            // session-expired UI text despite being classified as ForbiddenException.
            response.status == HttpStatusCode.Forbidden ->
                throw ForbiddenException(forbiddenMessage(response))
            response.status == HttpStatusCode.Unauthorized ->
                throw SessionExpiredException("$what returned ${response.status}")
            !response.request.url.encodedPath.startsWith(expectedPathPrefix) ->
                throw SessionExpiredException(
                    "$what redirected to ${response.request.url.encodedPath}"
                )
            !response.status.isSuccess() ->
                error("$what returned ${response.status}")
        }
        return response.bodyAsText()
    }

    /**
     * Saves or un-saves an event on the current user's calendar (Ravelry's RSVP).
     *
     * There is no events API: this posts to the website's own endpoints
     * (`/events/{permalink}/attend?attending=1` or `/events/{permalink}/unattend`),
     * authenticated by the session cookie plus the page's Rails authenticity token
     * (see [EventDetail.csrfToken]).
     *
     * @param eventPermalink The event's slug.
     * @param attending `true` to save the event, `false` to remove it.
     * @param csrfToken Authenticity token scraped from the event page.
     * @return `true` when the site accepted the change.
     */
    suspend fun setEventAttendance(
        eventPermalink: String,
        attending: Boolean,
        csrfToken: String,
    ): Boolean {
        val url = if (attending) {
            "https://www.ravelry.com/events/$eventPermalink/attend?attending=1"
        } else {
            "https://www.ravelry.com/events/$eventPermalink/unattend"
        }
        val response = httpClient.post(url) {
            header(HttpHeaders.Cookie, sessionCookie())
            setBody(FormDataContent(Parameters.build { append("authenticity_token", csrfToken) }))
        }
        println("FiberSocial: setEventAttendance(attending=$attending) -> ${response.status}")
        // Same expired-session shape as the other cookie-authed POSTs (deletePost,
        // membershipAction, …): without this, an expired cookie read as a plain
        // `false` and the caller's SessionExpiredException branch was dead code —
        // the RSVP toggle just snapped back with no re-login prompt, forever.
        if (isLoginRedirect(response)) {
            throw SessionExpiredException(
                "Attendance change for event $eventPermalink redirected to login",
            )
        }
        return response.status == HttpStatusCode.OK
    }

    /**
     * Joins the current user to a group. The API exposes no join endpoint, so this replays
     * the website's own request: the group page's "Join" button fires a Prototype.js
     * `Ajax.Request('/groups/{permalink}/join', {method:'put'})`, which tunnels as a POST
     * with a Rails `_method=put` override plus the session-stable `authenticity_token`
     * (the same token [deletePost] uses). Only works for open ("anyone can join") groups;
     * a moderated group would instead create a pending request.
     *
     * @param permalink The group's permalink, e.g. `fibersocial-app-support`.
     * @throws SessionExpiredException if the session cookie is rejected (redirect to login).
     * @throws ForbiddenException if Ravelry refuses the join (403).
     * @throws IllegalStateException on any other rejection.
     */
    suspend fun joinGroup(permalink: String) =
        membershipAction(permalink, action = "join", verb = "Join")

    /**
     * Leaves the group with [permalink] (issue #231). The mirror image of [joinGroup]: the
     * same membership web form on www.ravelry.com and the same Rails `_method=put` tunnel,
     * but posted to the group's `/leave` action instead of `/join` (per the group page's
     * own "Leave group" control).
     *
     * @param permalink The group's permalink, e.g. `fibersocial-app-support`.
     * @throws SessionExpiredException if the session cookie is rejected (redirect to login).
     * @throws ForbiddenException if Ravelry refuses the leave (403).
     * @throws IllegalStateException on any other rejection.
     */
    suspend fun leaveGroup(permalink: String) =
        membershipAction(permalink, action = "leave", verb = "Leave")

    /**
     * Shared membership web form: PUT (tunneled via `_method=put`) to the group's [action]
     * (`join` or `leave`). [verb] labels logs/errors.
     */
    private suspend fun membershipAction(permalink: String, action: String, verb: String) {
        val token = fetchAuthenticityToken()
        val cookie = sessionCookie()
        val response = httpClient.submitForm(
            url = "$WWW_URL/groups/$permalink/$action",
            formParameters = parameters {
                append("_method", "put")
                append("authenticity_token", token)
            },
        ) {
            header(HttpHeaders.Cookie, cookie)
        }
        println("FiberSocial: ${verb}Group -> ${response.status}")
        when {
            isLoginRedirect(response) -> {
                invalidateAuthenticityToken()
                throw SessionExpiredException("$verb of group $permalink redirected to login")
            }
            response.status == HttpStatusCode.Forbidden -> throw ForbiddenException(forbiddenMessage(response))
            response.status.isSuccess() || response.status.value in 300..399 -> Unit
            else -> {
                invalidateAuthenticityToken()
                error("$verb of group $permalink rejected: HTTP ${response.status.value}")
            }
        }
    }

    /**
     * Resolves [permalink] to a [Group] by searching, trying progressively narrower
     * queries until a match is found. The full permalink-derived query misses for small
     * or local groups that rank low in Ravelry's search index (see [searchQueriesFor]).
     */
    private suspend fun getGroup(permalink: String): Group? {
        for (query in searchQueriesFor(permalink)) {
            val match = searchGroupByQuery(query, permalink)
            if (match != null) {
                println("FiberSocial: getGroup -> found")
                return match
            }
        }
        println("FiberSocial: getGroup -> NOT FOUND")
        return null
    }

    /**
     * Builds an ordered list of search queries to try for [permalink], from most to
     * least specific: the full permalink, then the permalink with any trailing
     * Ravelry disambiguation number (e.g. "-2") stripped, then progressively fewer
     * leading words of that stripped form.
     */
    private fun searchQueriesFor(permalink: String): List<String> {
        val withoutSuffix = permalink.replace(TRAILING_DISAMBIGUATOR_REGEX, "")
        val words = withoutSuffix.split("-").filter { it.isNotEmpty() }
        return buildList {
            add(permalink.replace("-", " "))
            add(words.joinToString(" "))
            if (words.size > 3) add(words.take(3).joinToString(" "))
            if (words.size > 2) add(words.take(2).joinToString(" "))
        }.distinct()
    }

    private suspend fun searchGroupByQuery(query: String, permalink: String): Group? = try {
        searchGroups(query = query, pageSize = 25).groups.find { it.permalink == permalink }
    } catch (e: SessionExpiredException) {
        throw e
    } catch (e: Exception) {
        println("FiberSocial: getGroup search failed: ${e::class.simpleName}")
        null
    }

    /**
     * Searches Ravelry's group directory — `/groups/search.json`, the same endpoint
     * [getGroup] already resolves permalinks through, exposed for the in-app group
     * browser (issue #232, which the app previously answered by linking out to Ravelry's
     * website).
     *
     * [query] is optional in the API as well as here: with none, Ravelry returns the
     * directory itself, which is what makes a browsable "popular groups" list possible
     * before the user has typed anything.
     *
     * @param query Fulltext search term, or blank to browse the directory.
     * @param sort Ravelry's own sort keys — `best` (relevance), `added` (newest),
     *   `favorites` (most favorited). Blank leaves it to Ravelry's default.
     * @param page 1-based page number.
     * @param pageSize Results per page; Ravelry defaults to 50.
     */
    suspend fun searchGroups(
        query: String = "",
        sort: String = "",
        page: Int = 1,
        pageSize: Int = DEFAULT_FEED_PAGE_SIZE,
    ): GroupsPage {
        val raw = authenticatedRequest {
            httpClient.get("$BASE_URL/groups/search.json") {
                header(HttpHeaders.Authorization, "Bearer ${accessToken()}")
                url.parameters.apply {
                    // Ravelry treats an empty query as "no filter", but sending the
                    // parameter at all with an empty value has no upside — omit it.
                    if (query.isNotBlank()) append("query", query)
                    if (sort.isNotBlank()) append("sort", sort)
                    append("page", page.toString())
                    append("page_size", pageSize.toString())
                }
            }
        }
        val response = lenientJson.decodeFromString<GroupsSearchResponse>(raw)
        val paginator = response.paginator
        return GroupsPage(
            groups = response.groups,
            page = paginator?.page ?: page,
            hasMore = paginator != null && paginator.page < paginator.pageCount,
        )
    }

    /**
     * Returns a page of topics for the given forum.
     *
     * @param forumId The `forum_id` from a [Group].
     * @param page 1-based page number.
     * @param pageSize Number of topics per page.
     * @return Topics for [page] (most-recently-replied first, Ravelry default) plus
     *   whether any further pages remain.
     */
    suspend fun getGroupTopics(
        forumId: Long,
        page: Int = 1,
        pageSize: Int = DEFAULT_FEED_PAGE_SIZE,
    ): TopicsPage {
        val raw = authenticatedRequest {
            httpClient.get("$BASE_URL/forums/$forumId/topics.json") {
                header(HttpHeaders.Authorization, "Bearer ${accessToken()}")
                url.parameters.apply {
                    append("page", page.toString())
                    append("page_size", pageSize.toString())
                }
            }
        }
        val response = lenientJson.decodeFromString<TopicsResponse>(raw)
        val paginator = response.paginator
        return TopicsPage(
            topics = response.topics,
            page = paginator?.page ?: page,
            hasMore = paginator != null && paginator.page < paginator.pageCount,
        )
    }

    /**
     * Returns a page of topics the authenticated user has posted in, across ALL
     * forums/groups — `/forums/filtered_topics.json?status=posting`, the API twin of the
     * website's `/discuss/browse` page. Backs the drawer's "My Posts" feed.
     *
     * `status=posting` covers both topics the user replied to AND topics they started
     * (the opening post counts as a post — confirmed on-device against a live account),
     * so no second `status=mine` call is needed.
     *
     * SORT TRAP INVERSION: the sort is a bare `replied`, deliberately WITHOUT the
     * trailing `_` that `getProjects`' `created_` needs for newest-first. Ravelry sorts
     * ascending by default, but this endpoint's `replied` field is documented as "time
     * since the latest reply" — ascending time-since IS newest-activity-first. Passing
     * `replied_` here returns oldest-activity-first (confirmed on-device: the first page
     * led with years-old topics), which page-1-only consumers then silently mistake for
     * a complete recent view since the repository re-sorts within each page.
     *
     * The response reuses [TopicsResponse]: same `{topics, paginator}` envelope as a
     * forum's topic list, just without the `forum` object (which that DTO doesn't map
     * anyway). Unlike [getGroupTopics] the topics span many forums, so each list entry's
     * [Topic.forumId] is meaningful here — callers map it back to a [Group].
     *
     * @param page 1-based page number.
     * @param pageSize Number of topics per page (Ravelry caps this endpoint at 100).
     */
    suspend fun getMyTopics(
        page: Int = 1,
        pageSize: Int = DEFAULT_FEED_PAGE_SIZE,
    ): TopicsPage {
        val raw = authenticatedRequest {
            httpClient.get("$BASE_URL/forums/filtered_topics.json") {
                header(HttpHeaders.Authorization, "Bearer ${accessToken()}")
                url.parameters.apply {
                    append("status", "posting")
                    append("sort", "replied")
                    append("page", page.toString())
                    append("page_size", pageSize.toString())
                }
            }
        }
        val response = lenientJson.decodeFromString<TopicsResponse>(raw)
        val paginator = response.paginator
        return TopicsPage(
            topics = response.topics,
            page = paginator?.page ?: page,
            hasMore = paginator != null && paginator.page < paginator.pageCount,
        )
    }

    /**
     * Returns one page of a topic's posts (replies), ordered oldest-first, so post
     * position within the accumulated list matches Ravelry's 1-based post number (which
     * [Topic.lastRead] indexes into). Each post's [Post.voteTotals] and [Post.userVotes]
     * are populated with its current reaction state.
     *
     * Paginated (issue #202/#205): long threads load a page at a time as the user scrolls
     * rather than all at once, and the returned [PostsPage.hasMore] drives the "all caught
     * up" end marker. Page [page] with size [pageSize] contains post numbers
     * `((page-1)*pageSize, page*pageSize]`, so the page holding a given post number `n` is
     * `ceil(n / pageSize)`.
     *
     * @param topicId Ravelry topic ID.
     * @param page 1-based page number.
     * @param pageSize Posts per page.
     */
    suspend fun getTopicPosts(
        topicId: Long,
        page: Int = 1,
        pageSize: Int = DEFAULT_POSTS_PAGE_SIZE,
    ): PostsPage {
        val raw = authenticatedRequest {
            httpClient.get("$BASE_URL/topics/$topicId/posts.json") {
                header(HttpHeaders.Authorization, "Bearer ${accessToken()}")
                url.parameters.apply {
                    append("include", "vote_totals user_votes")
                    append("page", page.toString())
                    append("page_size", pageSize.toString())
                }
            }
        }
        val response = lenientJson.decodeFromString<PostsResponse>(raw)
        // Unlike forum_posts/vote, this endpoint doesn't nest vote_totals/user_votes inside
        // each post — it returns them as separate maps keyed by post ID (as a string),
        // alongside the posts array. Merge them onto their matching post here.
        val posts = response.posts.map { post ->
            val postKey = post.id.toString()
            post.copy(
                voteTotals = response.voteTotals[postKey] ?: emptyMap(),
                userVotes = response.userVotes[postKey] ?: emptyList(),
            )
        }
        val paginator = response.paginator
        return PostsPage(
            posts = posts,
            page = paginator?.page ?: page,
            hasMore = paginator != null && paginator.page < paginator.pageCount,
        )
    }

    /**
     * Casts or clears the current user's vote of [type] on a forum post.
     *
     * @param postId Ravelry forum post ID.
     * @param type Which reaction to cast (interesting, educational, funny, agree, disagree, love).
     * @param voted `true` to cast the vote, `false` to clear it.
     * @return The post's updated vote totals and the current user's vote types.
     */
    suspend fun voteOnPost(postId: Long, type: VoteType, voted: Boolean): VoteResult {
        val raw = authenticatedRequest {
            httpClient.post("$BASE_URL/forum_posts/$postId/vote.json") {
                header(HttpHeaders.Authorization, "Bearer ${accessToken()}")
                url.parameters.apply {
                    append("type", type.wireValue)
                    append("vote", if (voted) "1" else "0")
                }
            }
        }
        val response = lenientJson.decodeFromString<VoteResponse>(raw)
        return VoteResult(voteTotals = response.voteTotals, userVotes = response.userVotes)
    }

    /**
     * Posts a plain-text reply to a topic.
     *
     * @param topicId Topic being replied to.
     * @param body Reply content.
     * @return The newly created post as returned by Ravelry.
     */
    suspend fun postReply(topicId: Long, body: String): Post {
        val raw = authenticatedRequest {
            httpClient.post("$BASE_URL/topics/$topicId/reply.json") {
                header(HttpHeaders.Authorization, "Bearer ${accessToken()}")
                // Form body, not a query parameter: free text can be multi-KB (URLs
                // have request-line limits, 414s) and would land in server logs.
                setBody(FormDataContent(Parameters.build { append("body", body) }))
            }
        }
        return try {
            lenientJson.decodeFromString<ForumPostResponse>(raw).forumPost
        } catch (e: Exception) {
            println("FiberSocial: postReply($topicId) unexpected response (${raw.length} chars)")
            error("Unexpected Ravelry response — check the thread before retrying, the reply may have posted.")
        }
    }

    /**
     * Creates a new topic, with [body] as its opening post, in a forum.
     *
     * @param forumId Forum to create the topic in ([Group.forumId]).
     * @param title Topic title. Ravelry caps titles at 250 characters.
     * @param body Plain-text content of the opening post.
     * @param summary Optional short topic summary shown in the forum's topic list.
     *   Omitted from the request when null or blank.
     * @return The newly created topic as returned by Ravelry.
     */
    suspend fun createTopic(forumId: Long, title: String, body: String, summary: String? = null): Topic {
        val raw = authenticatedRequest {
            httpClient.post("$BASE_URL/topics/create.json") {
                header(HttpHeaders.Authorization, "Bearer ${accessToken()}")
                // Form body, not query parameters — same reasoning as postReply.
                setBody(
                    FormDataContent(
                        Parameters.build {
                            append("forum_id", forumId.toString())
                            append("title", title)
                            append("body", body)
                            // Optional: only sent when the author wrote one.
                            summary?.takeIf { it.isNotBlank() }?.let { append("summary", it) }
                        },
                    ),
                )
            }
        }
        return try {
            lenientJson.decodeFromString<TopicCreateResponse>(raw).topic
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            println("FiberSocial: createTopic(forumId=$forumId) unexpected response (${raw.length} chars)")
            error("Unexpected Ravelry response — check the forum before retrying, the topic may have been created.")
        }
    }

    /**
     * Deletes the current user's own forum post.
     *
     * The API exposes no delete endpoint for forum posts (only `forum_posts/update`), so
     * this uses the website protocol: fetch the session-stable `authenticity_token` from
     * `meta#authenticity-token`, then replay Ravelry's own delete request — Prototype.js
     * `Ajax.Request('/forum_posts/ID', {method:'delete'})`, i.e. a POST with a Rails
     * `_method=delete` override plus the CSRF token.
     *
     * @param postId Ravelry forum post ID; must belong to the signed-in user.
     * @throws IllegalStateException if Ravelry rejects the deletion (non-2xx/3xx response).
     */
    suspend fun deletePost(postId: Long) {
        val token = fetchAuthenticityToken()
        val cookie = sessionCookie()
        val response = httpClient.submitForm(
            url = "$WWW_URL/forum_posts/$postId",
            formParameters = parameters {
                append("_method", "delete")
                append("authenticity_token", token)
            },
        ) {
            header(HttpHeaders.Cookie, cookie)
        }
        println("FiberSocial: deletePost($postId) -> ${response.status}")
        // A redirect is how BOTH outcomes look: success bounces back to the topic, an
        // expired session bounces to the login page (see isLoginRedirect). Treating a
        // login redirect as success would remove the post locally while it lives on at
        // Ravelry.
        when {
            isLoginRedirect(response) -> {
                invalidateAuthenticityToken()
                throw SessionExpiredException("Delete of post $postId redirected to login")
            }
            response.status == HttpStatusCode.Forbidden -> throw ForbiddenException(forbiddenMessage(response))
            response.status.isSuccess() || response.status.value in 300..399 -> Unit
            else -> {
                // The stale-token case rejects with 4xx; drop the cache so a retry
                // re-scrapes a fresh one.
                invalidateAuthenticityToken()
                error("Delete rejected: HTTP ${response.status.value}")
            }
        }
    }

    /**
     * Fetches Ravelry's "report a post" flag form for [postId] (issue #409 — Apple
     * Guideline 1.2's required "flag objectionable content" mechanism). There is no
     * flag/report API — this replays what Ravelry's own "report" link does:
     * `R.forums.prepareFlag(id)` in its JS bundle issues
     * `new Ajax.Request('/forum_posts/'+id+'/prepare_flag', {method:'get'})`, so the
     * request must look like an XHR (`ajax = true`) and the response is a JavaScript
     * payload carrying the form's markup rather than a page.
     *
     * Issue #467: this previously requested `/forum_posts/{postId}/flag`, which exists
     * only as a POST target — the GET 404s, so every report died on "returned 404 Not
     * Found" before the user could pick a reason. The form's own action/field names are
     * now read off the fetched markup ([FlagPostFormParser]) instead of guessed;
     * device-verified against a real session (see [FlagPostFormParser] for the observed
     * shape).
     *
     * @throws ForbiddenException on 403 — valid session, but no permission for this page.
     * @throws SessionExpiredException if the session cookie is rejected (401, or a
     *   redirect off the expected path — Ravelry sends expired sessions to the login page).
     * @throws IllegalStateException on any other non-2xx response, or when the page
     *   loaded but didn't contain the expected form.
     */
    suspend fun getFlagPostForm(postId: Long): FlagPostForm {
        val body = scrapeHtml(
            "$WWW_URL/forum_posts/$postId/prepare_flag",
            "/forum_posts/",
            "Flag form for post $postId",
            ajax = true,
        )
        val form = FlagPostFormParser.parse(postId, WWW_URL, body)
            ?: error("Flag form for post $postId didn't contain the expected form")
        // What the parse *decided*, not the raw payload. Which control was taken as the
        // reason picker is the thing that drifts silently (it's matched by shape, not by a
        // fixed name — issue #470), so it's the diagnostic worth having, while the payload
        // itself must not go to logcat: it carries the CSRF token, and for a post the user
        // already reported Ravelry pre-fills the textarea with their own earlier comment.
        println(
            "FiberSocial: getFlagPostForm($postId) -> ${form.submitUrl} " +
                "reason=${form.reasonFieldName} options=${form.reasons.size} " +
                "grouped=${form.hasGroupedReasons} comment=${form.commentFieldName} " +
                "escalate=${form.escalateField?.name} hidden=${form.fields.keys}",
        )
        // Rails embeds the CSRF token in every form, but if this one relies on the
        // page-level `meta[name=authenticity-token]` instead (as the delete flow does),
        // fill it in rather than posting a request Rails will bounce.
        return if (form.authenticityToken.isNullOrEmpty()) {
            form.copy(fields = form.fields + ("authenticity_token" to fetchAuthenticityToken()))
        } else {
            form
        }
    }

    /**
     * Submits a report ("flag") of the post [form] was fetched for, reaching the post's
     * group's volunteer moderators (and, when [escalate] is set and the form offers it,
     * Ravelry staff too). Issue #409's primary reporting channel.
     *
     * The request is a verbatim replay of the fetched form — its own [FlagPostForm.submitUrl],
     * its own hidden [FlagPostForm.fields] (CSRF token, any `_method` verb tunnel), its own
     * control names — sent with the XHR headers Ravelry's Prototype.js UI would send, since
     * that's the shape the route rendered its form for. Nothing about Rails' field naming is
     * assumed here; that assumption is what issue #467 was. (For the record, the observed
     * form posts back to `/forum_posts/{id}/flag` with `flagging[flag_id]` and
     * `flagging[comment]` — but the app reads that off the form rather than encoding it.)
     *
     * Success/failure detection mirrors [deletePost] — Ktor doesn't follow redirects for
     * POST, so an accepted report's redirect and a login-page redirect (expired session)
     * both surface as a 3xx, matched on the redirect path — plus one extra check for the
     * XHR shape: Rails re-renders a rejected form with its error banner at HTTP 200, so a
     * 2xx response carrying `ul.brief_error_messages` is a rejection, not a success. A 2xx
     * carrying *neither* is still read as success, which is an inference rather than
     * evidence — see issue #469, which the response-shape line logged below exists to
     * settle from a device trace.
     *
     * @param comment Optional free-text detail for the moderators; sent only when the
     *   form has a comment field ([FlagPostForm.commentFieldName]).
     * @throws ForbiddenException on 403.
     * @throws SessionExpiredException if the session cookie is rejected.
     */
    suspend fun flagPost(
        form: FlagPostForm,
        reasonId: String,
        escalate: Boolean,
        comment: String = "",
    ): FlagPostResult {
        val cookie = sessionCookie()
        val response = httpClient.submitForm(
            url = form.submitUrl,
            formParameters = parameters {
                form.fields.forEach { (name, value) -> append(name, value) }
                append(form.reasonFieldName, reasonId)
                form.commentFieldName?.let { append(it, comment) }
                // A checkbox is simply omitted when unchecked, as a browser does; a radio
                // pair always submits one side, so send its off-value instead of nothing.
                form.escalateField?.let { field ->
                    val value = if (escalate) field.value else field.offValue
                    value?.let { append(field.name, it) }
                }
            },
        ) {
            header(HttpHeaders.Cookie, cookie)
            header("X-Requested-With", "XMLHttpRequest")
            header(HttpHeaders.Accept, "text/javascript, text/html, application/xml, text/xml, */*")
            form.authenticityToken?.let { header("X-CSRF-Token", it) }
            header(HttpHeaders.Origin, WWW_URL)
            header(HttpHeaders.Referrer, "$WWW_URL/forum_posts/${form.postId}")
        }
        if (isLoginRedirect(response)) {
            throw SessionExpiredException("Flag of post ${form.postId} redirected to login")
        }
        if (response.status == HttpStatusCode.Forbidden) {
            throw ForbiddenException(forbiddenMessage(response))
        }
        if (response.status.value in 300..399) {
            println("FiberSocial: flagPost(postId=${form.postId}, reason=$reasonId, escalate=$escalate) -> ${response.status}")
            return FlagPostResult.Success
        }
        val body = unescapeRjsPayload(response.bodyAsText())
        val errors = EventCreateResponseParser.parseErrors(body)
        // Shape of the 2xx body, not its content: a success here is inferred from the
        // *absence* of Ravelry's error banner, and whether an accepted report also
        // re-renders the form is still unobserved (issue #469). These booleans answer that
        // from a device trace without logging the body, which can carry the user's own
        // free-text report back to them pre-filled.
        println(
            "FiberSocial: flagPost(postId=${form.postId}, reason=$reasonId, escalate=$escalate) -> " +
                "${response.status} (${body.length} chars, errorBanner=${errors.isNotEmpty()}, " +
                "redisplaysForm=${body.contains(form.reasonFieldName)})",
        )
        if (response.status.isSuccess() && errors.isEmpty()) return FlagPostResult.Success
        return FlagPostResult.ValidationFailed(
            errors.ifEmpty { listOf("Ravelry rejected the report (HTTP ${response.status.value}).") },
        )
    }

    /** A scraped CSRF token together with the session cookie it was scraped under. */
    private class CachedAuthenticityToken(val cookie: String, val token: String)

    private val authenticityMutex = Mutex()
    private var cachedAuthenticityToken: CachedAuthenticityToken? = null

    private suspend fun invalidateAuthenticityToken() {
        authenticityMutex.withLock { cachedAuthenticityToken = null }
    }

    /** Forgets the scraped CSRF token. Call when the account logs out. */
    suspend fun clearSessionCache() = invalidateAuthenticityToken()

    /**
     * Reads the session-stable CSRF token Ravelry embeds on every page as
     * `<meta name="authenticity-token" content="...">`, cached per client so repeated
     * deletes don't re-download the homepage. The cache is keyed on the session cookie, so
     * a logout and re-login on the same client never reuses the old session's token.
     * Extraction goes through [ScrapedForm.csrfToken], the same helper [EventPageParser]'s
     * RSVP token scrape uses, so the two cannot differ.
     */
    private suspend fun fetchAuthenticityToken(): String = authenticityMutex.withLock {
        val cookie = sessionCookie()
        cachedAuthenticityToken?.takeIf { it.cookie == cookie }?.let { return@withLock it.token }
        val html = httpClient.get(WWW_URL) {
            header(HttpHeaders.Cookie, cookie)
            header(HttpHeaders.Accept, "text/html")
        }.bodyAsText()
        val token = ScrapedForm.csrfToken(Ksoup.parse(html))
        if (token.isNullOrEmpty()) error("No authenticity token found — re-login required")
        cachedAuthenticityToken = CachedAuthenticityToken(cookie, token)
        token
    }

    /**
     * Edits the current user's own forum post via the documented `forum_posts/update` endpoint.
     *
     * @param postId Ravelry forum post ID; must be editable by the signed-in user.
     * @param body New plain-text/markdown post body.
     * @return The updated post as returned by Ravelry.
     */
    suspend fun editPost(postId: Long, body: String): Post {
        val raw = authenticatedRequest {
            httpClient.post("$BASE_URL/forum_posts/$postId.json") {
                header(HttpHeaders.Authorization, "Bearer ${accessToken()}")
                // Form body for the same reasons as postReply: multi-KB free text
                // breaks URL length limits and leaks into server logs.
                setBody(FormDataContent(Parameters.build { append("body", body) }))
            }
        }
        return try {
            lenientJson.decodeFromString<ForumPostResponse>(raw).forumPost
        } catch (e: Exception) {
            println("FiberSocial: editPost($postId) unexpected response (${raw.length} chars)")
            error("Unexpected Ravelry response — check the thread before retrying, the edit may have applied.")
        }
    }

    /**
     * Returns the full detail for a single topic, including [Topic.createdByUser] and [Topic.summary].
     *
     * @param topicId Ravelry topic ID.
     */
    suspend fun getTopicDetail(topicId: Long): Topic {
        val raw = authenticatedRequest {
            httpClient.get("$BASE_URL/topics/$topicId.json") {
                header(HttpHeaders.Authorization, "Bearer ${accessToken()}")
            }
        }
        return lenientJson.decodeFromString<TopicDetailResponse>(raw).topic
    }

    /**
     * Advances the current user's read marker for a topic to [lastRead] (issue #185).
     * Ravelry only moves the marker forward unless `force` is set, so this is safe to
     * call with the newest post number on every view; the change syncs to the website
     * (and the website's reads sync back via [Topic.lastRead]).
     *
     * @param topicId Ravelry topic ID.
     * @param lastRead Post number to mark read up to (typically the topic's latest post).
     */
    suspend fun markTopicRead(topicId: Long, lastRead: Int) {
        authenticatedRequest {
            httpClient.post("$BASE_URL/topics/$topicId/read.json") {
                header(HttpHeaders.Authorization, "Bearer ${accessToken()}")
                setBody(FormDataContent(Parameters.build { append("last_read", lastRead.toString()) }))
            }
        }
    }

    /**
     * Returns one page of the signed-in user's private messages from [folder]
     * (`/messages/list.json`, issue #366, epic #365).
     *
     * NEEDS THE `message-read` SCOPE (issue #396). Ravelry's docs say message reads need
     * no scope. They are wrong: without it the API answers 403
     * `{"error":"message-read scope is required for this action"}`. The scope is in
     * `RavelryAuthManager.SCOPE`. A token minted before that lacks it. For that token this
     * throws [MessageReadScopeRequiredException], whose message tells the user to sign out
     * and back in. (The write half, issue #367, needs `message-write`.)
     *
     * `folder` is REQUIRED by Ravelry; there is no "all messages" listing, so a caller
     * wanting the full picture pages [MessageFolder.INBOX] and [MessageFolder.SENT]
     * separately and merges. That is also why conversation grouping (#368) is a
     * client-side reconstruction: Ravelry has no thread object at all.
     *
     * SORT: `time_` — WITH the trailing underscore. Ravelry sorts ascending by default
     * and `_` reverses it, and this endpoint's `time` genuinely measures the send date
     * (unlike `/forums/filtered_topics.json`'s "time since latest reply", where the
     * underscore inverts to the WRONG direction — see [getMyTopics]). So bare `time` is
     * oldest-first and buries new mail; `time_` is newest-first. Ravelry documents
     * `time_` as this endpoint's default too, but we send it explicitly rather than
     * trusting an undefaulted server-side default to stay put.
     *
     * `output_format=full` IS THE REAL PARAMETER, NOT `format` (#366). The docs contradict
     * themselves: the parameter table says `output_format` (`list` / `full`) while the
     * worked example uses `format=full`. A live check against a real account on 2026-08-06
     * (documented in closed PR #474; not re-verifiable until the message-read scope is
     * requested) found `?output_format=full` returns `content_html` on every message,
     * while `?format=full` is silently ignored — bodies absent, identical to no parameter.
     * So we send only `output_format`; `format` is also Rails' reserved response-format
     * selector (paths end in `.json`), so sending it as a hedge is pointless and risky.
     *
     * @param folder Which box to list. Required by Ravelry; see [MessageFolder].
     * @param page 1-based page number.
     * @param pageSize Messages per page; see [DEFAULT_MESSAGES_PAGE_SIZE] for why this
     *   is 25 and not Ravelry's server-side default of 100.
     * @param unreadOnly When true, ask Ravelry for unread messages only. Sent as `1`
     *   (the documented truthy value) and OMITTED entirely when false, rather than sent
     *   as `0` — an absent param is unambiguously "no filter" whatever the server's
     *   boolean parsing does with "0"/"false".
     * @param full When true, request bodies inline with the list via `output_format=full`.
     */
    suspend fun getMessages(
        folder: MessageFolder,
        page: Int = 1,
        pageSize: Int = DEFAULT_MESSAGES_PAGE_SIZE,
        unreadOnly: Boolean = false,
        full: Boolean = false,
    ): MessagesPage {
        val raw = withMessageReadScopeMessage {
            authenticatedRequest {
                httpClient.get("$BASE_URL/messages/list.json") {
                    header(HttpHeaders.Authorization, "Bearer ${accessToken()}")
                    url.parameters.apply {
                        append("folder", folder.wireName)
                        append("sort", "time_")
                        append("page", page.toString())
                        append("page_size", pageSize.toString())
                        if (unreadOnly) append("unread_only", "1")
                        // Only `output_format` — NOT `format`, which is Rails-reserved. See KDoc.
                        if (full) append("output_format", "full")
                    }
                }
            }
        }
        val response = lenientJson.decodeFromString<MessagesResponse>(raw)
        val paginator = response.paginator
        return MessagesPage(
            messages = response.messages,
            page = paginator?.page ?: page,
            hasMore = paginator != null && paginator.page < paginator.pageCount,
        )
    }

    /**
     * Returns a single private message in its full shape — the only call guaranteed to
     * carry a body ([Message.contentHtml]), with no `output_format` parameter needed;
     * the per-message backfill for anything [getMessages] returned body-less.
     *
     * @param messageId Ravelry message ID.
     */
    suspend fun getMessage(messageId: Long): Message {
        val raw = withMessageReadScopeMessage {
            authenticatedRequest {
                httpClient.get("$BASE_URL/messages/$messageId.json") {
                    header(HttpHeaders.Authorization, "Bearer ${accessToken()}")
                }
            }
        }
        return lenientJson.decodeFromString<MessageResponse>(raw).message
    }

    /**
     * Marks a message read (`/messages/{id}/mark_read.json`).
     *
     * BEWARE THE MARK-READ RACE (already documented for topics at FeedViewModel.kt:409):
     * an unread-count GET issued concurrently with this POST can observe the pre-POST
     * state and re-light the dot. Sequence the refresh after this call completes.
     *
     * Ravelry returns the updated message; the response is intentionally discarded
     * because every caller already holds the message and only needs the side effect.
     *
     * @param messageId Ravelry message ID.
     */
    suspend fun markMessageRead(messageId: Long) {
        withMessageReadScopeMessage {
            authenticatedRequest {
                httpClient.post("$BASE_URL/messages/$messageId/mark_read.json") {
                    header(HttpHeaders.Authorization, "Bearer ${accessToken()}")
                }
            }
        }
    }

    /**
     * Marks a message unread (`/messages/{id}/mark_unread.json`) — the manual
     * "keep this in my face" affordance, and the undo for [markMessageRead].
     *
     * @param messageId Ravelry message ID.
     */
    suspend fun markMessageUnread(messageId: Long) {
        withMessageReadScopeMessage {
            authenticatedRequest {
                httpClient.post("$BASE_URL/messages/$messageId/mark_unread.json") {
                    header(HttpHeaders.Authorization, "Bearer ${accessToken()}")
                }
            }
        }
    }

    /**
     * Sends a NEW private message, starting a new conversation (`/messages/create.json`,
     * issue #367).
     *
     * USE [replyToMessage] INSTEAD WHENEVER THE USER IS ANSWERING AN EXISTING MESSAGE.
     * This endpoint always produces a message with a null `parent_message_id`, and that
     * pointer is the ONLY thing Ravelry gives us to hold a conversation together — see
     * [replyToMessage] for why routing a reply through here corrupts threading silently.
     *
     * Messages CANNOT be edited or deleted-from-the-recipient after sending; Ravelry
     * delivers immediately. There is deliberately no `editMessage` in this client because
     * there is no such endpoint to call.
     *
     * @param recipientUsername Ravelry handle to deliver to — e.g. [UserSearchResult.username]
     *   from [searchUsers]. Sent as `recipient_username`; see [messageBody] for the
     *   `recipient_user_id` alternative we do not use.
     * @param subject Subject line, user-authored.
     * @param content Message body, user-authored. Markdown and limited HTML are supported.
     * @return The newly created message in its full shape, as Ravelry stored it. The body
     *   may differ from [content] because Markdown is rendered and unsafe HTML stripped.
     * @throws ForbiddenException for BOTH messaging-disabled and stale-scope — the two are
     *   indistinguishable by status code. See [messagingForbiddenMessage].
     */
    suspend fun sendMessage(recipientUsername: String, subject: String, content: String): Message {
        val raw = withMessagingForbiddenMessage {
            authenticatedRequest {
                httpClient.post("$BASE_URL/messages/create.json") {
                    header(HttpHeaders.Authorization, "Bearer ${accessToken()}")
                    setBody(messageBody(subject, content, recipientUsername))
                }
            }
        }
        return lenientJson.decodeFromString<MessageResponse>(raw).message
    }

    /**
     * Replies to an existing message (`/messages/{id}/reply.json`, issue #367).
     *
     * THIS METHOD IS NOT INTERCHANGEABLE WITH [sendMessage]. Ravelry documents reply as
     * "same as create but links the messages together as a conversation", and that link is
     * the `parent_message_id` this endpoint — and ONLY this endpoint — sets.
     *
     * Ravelry PMs are a flat inbox: there is no conversation object, no thread ID and no
     * thread endpoint anywhere in the API. Our threading (#368) is a client-side
     * reconstruction that walks `parent_message_id`. So a reply sent through
     * `create.json` still delivers, still shows the right subject, and still looks
     * completely correct in the inbox — it just has a null parent, so the grouping pass
     * drops it into a conversation of its own. The damage is invisible at send time,
     * invisible in the sent folder, unfixable afterwards (messages cannot be edited), and
     * only shows up later as a thread that mysteriously split in half.
     *
     * @param messageId The message being replied to. Ravelry requires the signed-in user
     *   to be that message's RECIPIENT — replying to your own sent message is rejected.
     * @param subject Subject line. Convention is to carry the parent's subject forward;
     *   Ravelry does not do this for you.
     * @param content Reply body, user-authored.
     * @return The newly created reply, whose `parentMessageId` should echo [messageId].
     * @throws ForbiddenException see [messagingForbiddenMessage].
     */
    suspend fun replyToMessage(messageId: Long, subject: String, content: String): Message {
        val raw = withMessagingForbiddenMessage {
            authenticatedRequest {
                // reply.json, NOT create.json — this path is what sets parent_message_id.
                httpClient.post("$BASE_URL/messages/$messageId/reply.json") {
                    header(HttpHeaders.Authorization, "Bearer ${accessToken()}")
                    // No recipient: the endpoint derives it from the parent message.
                    setBody(messageBody(subject, content, recipientUsername = null))
                }
            }
        }
        return lenientJson.decodeFromString<MessageResponse>(raw).message
    }

    /**
     * Builds the request body for [sendMessage] / [replyToMessage].
     *
     * UNRESOLVED DOC AMBIGUITY (#367) — form-encoded body vs raw JSON body. Ravelry's
     * parameter table for create/reply lists a single parameter, `data`, of type
     * `Message (POST)`, described as "Message JSON object". Taken literally that could
     * mean three different requests, and we had no live token to try them.
     *
     * We send a FORM-ENCODED body with the `Message (POST)` fields FLAT at the top level
     * (`subject`, `content`, `recipient_username`). Reasoning, in the order it actually
     * decided the question:
     *
     *  1. The one worked example the docs give for ANY `data`-typed endpoint —
     *     `bundles/create`, likewise documented as `data / Bundle (POST)` — is written as
     *     `/people/username/bundles/create.json { "name": "...", "notes": "..." }`. The
     *     object's keys sit at the TOP LEVEL of the request body; nothing is nested under
     *     a key literally named `data`. So `data` is the doc generator's label for "the
     *     request body", not a parameter name to send. That rules out the third reading
     *     (`data={"subject":...}`), which was the most likely thing to get wrong.
     *  2. Between the remaining two — a JSON body vs a form body — Rails makes them
     *     equivalent at the point that matters. Both a `application/json` body and an
     *     `application/x-www-form-urlencoded` body are parsed into the SAME `params` hash,
     *     so a controller reading `params[:subject]` cannot tell them apart. The docs'
     *     top-level-keys example tells us the controller reads top-level params, and form
     *     encoding delivers exactly those.
     *  3. Given the two are equivalent, form encoding is what every other write on this
     *     client already sends ([postReply], [createTopic], [postProjectComment]), so it
     *     is the shape with production evidence behind it — `postProjectComment` posts
     *     flat form fields to `comments/create.json` and works today.
     *
     * WHAT IS NOT UNCERTAIN: [subject] and [content] are user-authored free text and go in
     * the BODY, never in `url.parameters`. Bodies run to multiple KB (request-line 414s)
     * and query strings are recorded in server access logs. That constraint holds for
     * either encoding and is the recurring bug this comment exists to prevent.
     *
     * RESIDUAL RISK, and it is small and safe: the only way form encoding loses is if the
     * controller ignores `params` and parses `request.raw_post` as JSON itself. That fails
     * LOUDLY — a validation error or a 4xx on the send — not silently, so no message can
     * be delivered blank or to the wrong person by this choice.
     *
     * TO SETTLE IT: one authenticated `POST /messages/create.json` with a form body. If it
     * returns the created message, this is right and this comment can shrink to a line. If
     * it errors, switch [setBody] to a JSON body of the same three keys and
     * `contentType(ContentType.Application.Json)` — a two-line change, deliberately kept
     * that small by building the body here in one place instead of at both call sites.
     *
     * @param recipientUsername Omitted entirely for a reply, where the endpoint derives the
     *   recipient from the parent. NOTE the docs name this field inconsistently: the field
     *   row says `recipient_username` while its own description says "one of
     *   recipient_user_id or recipient_login". We send `recipient_username`, the name in
     *   the row itself and the one third-party clients use.
     */
    private fun messageBody(subject: String, content: String, recipientUsername: String?) =
        FormDataContent(
            Parameters.build {
                recipientUsername?.let { append("recipient_username", it) }
                append("subject", subject)
                append("content", content)
            },
        )

    /**
     * Replaces the generic "Permission denied for /path" text on a messaging 403 with copy
     * that names both things it can actually mean (issue #367).
     *
     * THE TWO 403s CANNOT BE TOLD APART, and conflating them is the trap this exists for:
     *
     *  (a) MESSAGING DISABLED — Ravelry documents create and reply as returning 403 "if
     *      either the sender or the recipient has Ravelry messaging disabled in their
     *      profile". Nothing the user can do in this app fixes it, and re-authenticating
     *      certainly does not.
     *  (b) STALE TOKEN SCOPE — `message-write` is in `SCOPE` (`RavelryAuthManager.kt:23`)
     *      and must NOT be changed, but tokens minted before it was added lack it and 403
     *      until the user signs out and back in. Here re-authenticating is the ONLY fix.
     *
     * Both arrive as a bare 403. Ravelry sends explanatory `errors` in the body for (a),
     * but [authenticatedRequest] discards the body when it throws, so the client genuinely
     * cannot classify these — hence copy that names both rather than guessing one and
     * being confidently wrong half the time.
     *
     * A HEURISTIC FOR #374 IF IT EVER NEEDS TO DISAMBIGUATE: cause (b) is per-TOKEN, so it
     * fails EVERY `message-write` call — [archiveMessage] and [deleteMessage] included.
     * Cause (a) is per-CONVERSATION, so it fails only create/reply while archive still
     * succeeds. A silent archive of any message the user already has distinguishes them
     * without asking the user anything.
     *
     * WHAT MUST NOT HAPPEN: neither cause is session expiry. [authenticatedRequest] already
     * gets this right — 403 becomes [ForbiddenException] and is never retried or refreshed
     * into [SessionExpiredException] (issue #82) — and the message below deliberately
     * contains no "403"/"401" digits, because `FeedErrorState` pattern-matches those in
     * error text to route to the session-expired UI. Leaking the digits here would drop
     * the user into a forced logout for a permission problem.
     */
    private suspend fun <T> withMessagingForbiddenMessage(block: suspend () -> T): T =
        try {
            block()
        } catch (e: ForbiddenException) {
            // ForbiddenException carries only a message, so replacing it drops the path
            // the generic text named. Log it rather than lose it — that path is what tells
            // a bug report whether create or reply was refused.
            println("FiberSocial: messaging forbidden — ${e.message}")
            throw ForbiddenException(messagingForbiddenMessage())
        }

    /**
     * Turns Ravelry's "message-read scope is required" 403 into
     * [MessageReadScopeRequiredException], whose copy tells the user to sign out and back in
     * (#396). Used by every message call that reads or marks: list, show, mark_read,
     * mark_unread.
     *
     * Only that exact refusal is translated. The 403 body names the missing scope, so a
     * 403 for another reason (for example an ownership refusal) stays a plain
     * [ForbiddenException]. Sign-in advice would be wrong for it.
     *
     * The fix is a new sign-in, not a refresh. Ravelry fixes the scopes when it issues a
     * token. The copy has no "403"/"401" digits, because `FeedErrorState` matches those to
     * show the session-expired UI. A dead token is a different failure. It arrives as
     * [SessionExpiredException], which this catch does not touch.
     */
    private suspend fun <T> withMessageReadScopeMessage(block: suspend () -> T): T =
        try {
            block()
        } catch (e: ForbiddenException) {
            if (e.responseBody?.contains("message-read scope", ignoreCase = true) != true) throw e
            println("FiberSocial: message read needs message-read scope — ${e.message}")
            throw MessageReadScopeRequiredException(
                "Your sign-in predates FiberSocial's permission to read your Ravelry " +
                    "messages. Sign out and back in to fix it.",
            )
        }

    private fun messagingForbiddenMessage(): String =
        "Ravelry wouldn't deliver this message. Either this person isn't accepting " +
            "private messages, or your sign-in predates messaging permission — signing " +
            "out and back in fixes that second case."

    /**
     * Archives a message (`/messages/{id}/archive.json`, issue #367) — moves it out of the
     * inbox into the box Ravelry's `folder` parameter calls `archived` and its own prose
     * calls "saved". See [MessageFolder] for that naming trap.
     *
     * This is Ravelry's ONLY per-message filing affordance. In particular it is NOT a mute:
     * archiving does not stop future messages, and a new reply on an archived conversation
     * lands back in the inbox. Per-thread muting (#377) has to be local state, because the
     * server has no concept of it.
     *
     * Ravelry returns the updated message; discarded like [markMessageRead], since callers
     * hold the message already and want only the side effect.
     *
     * @param messageId Ravelry message ID.
     * @throws ForbiddenException when the token lacks `message-write` (stale-token case
     *   (b) in [messagingForbiddenMessage]; the messaging-disabled case does not apply to
     *   filing your own mail).
     */
    suspend fun archiveMessage(messageId: Long) {
        authenticatedRequest {
            httpClient.post("$BASE_URL/messages/$messageId/archive.json") {
                header(HttpHeaders.Authorization, "Bearer ${accessToken()}")
            }
        }
    }

    /**
     * Moves an archived message back to the inbox (`/messages/{id}/unarchive.json`) — the
     * undo for [archiveMessage].
     *
     * @param messageId Ravelry message ID.
     * @throws ForbiddenException when the token lacks `message-write`.
     */
    suspend fun unarchiveMessage(messageId: Long) {
        authenticatedRequest {
            httpClient.post("$BASE_URL/messages/$messageId/unarchive.json") {
                header(HttpHeaders.Authorization, "Bearer ${accessToken()}")
            }
        }
    }

    /**
     * Deletes a message (`DELETE /messages/{id}.json`, issue #367).
     *
     * DELETE, not POST — the only message endpoint that is not a POST, and the only one
     * whose path has no verb segment. `POST /messages/{id}.json` is a different (or
     * nonexistent) route, so the HTTP method here is load-bearing.
     *
     * Deletes only the signed-in user's copy; it does not unsend anything. There is no
     * undelete endpoint, so a confirmation belongs in the UI (#374) rather than here.
     *
     * @param messageId Ravelry message ID.
     * @throws ForbiddenException when the token lacks `message-write`, or the message
     *   isn't the user's to delete.
     */
    suspend fun deleteMessage(messageId: Long) {
        authenticatedRequest {
            httpClient.delete("$BASE_URL/messages/$messageId.json") {
                header(HttpHeaders.Authorization, "Bearer ${accessToken()}")
            }
        }
    }

    /**
     * Searches Ravelry users by name, for picking a message recipient (issue #367).
     *
     * THERE IS NO `/people/search.json`, despite how obvious a guess it is. The generic
     * global search with `types=User` is the only user search the API offers, which is why
     * this decodes a generic result envelope and flattens it into [UserSearchResult]
     * instead of returning `RavelryUser`s.
     *
     * Needs no special scope — this is an ordinary read, unlike the rest of #367.
     *
     * TYPE FILTERING IS BELT-AND-BRACES, AND DELIBERATELY FAILS OPEN. `types=User` should
     * already restrict results server-side, so the local filter exists only in case it
     * doesn't. Crucially it is a DENY-list ([NON_USER_SEARCH_TYPES]) rather than an
     * allow-list of "user": it drops a hit only when `record.type` names one of the OTHER
     * documented result types.
     *
     * That asymmetry is the whole point. An allow-list keyed on the string "user" breaks
     * catastrophically if Ravelry ever spells the type differently than we guessed — every
     * search would return an empty list, and an empty picker reads to the user as "no such
     * person" rather than as a bug, so nobody would report it. A deny-list's failure mode
     * is a stray non-user row appearing in the picker: visible, obviously wrong, harmless
     * (picking it just fails to send). Fail toward the noisy error, not the silent one.
     *
     * No blank-[query] guard and no debounce here on purpose: this client stays a thin
     * transport, and per-keystroke throttling is the composer's concern (#374).
     *
     * @param query Free-text search term. Sent as a query parameter, which is correct here
     *   and NOT a violation of the free-text-goes-in-the-body rule that governs
     *   [messageBody] — this is a GET whose search term IS the resource identity, it is a
     *   short term rather than a multi-KB body, and GET has no body to put it in.
     * @param limit Maximum results. Ravelry's own default is 50 and its cap is 500; we ask
     *   for [DEFAULT_USER_SEARCH_LIMIT] because this feeds a picker list, not a results page.
     * @return Users in Ravelry's relevance order, preserved as returned. Results with no
     *   usable username are dropped — an unaddressable row is worse than a missing one.
     */
    suspend fun searchUsers(query: String, limit: Int = DEFAULT_USER_SEARCH_LIMIT): List<UserSearchResult> {
        val raw = authenticatedRequest {
            httpClient.get("$BASE_URL/search.json") {
                header(HttpHeaders.Authorization, "Bearer ${accessToken()}")
                url.parameters.apply {
                    append("query", query)
                    append("types", "User")
                    append("limit", limit.toString())
                }
            }
        }
        return lenientJson.decodeFromString<SearchResponse>(raw).results
            .filterNot { result ->
                val type = result.record?.type ?: return@filterNot false
                NON_USER_SEARCH_TYPES.any { it.equals(type, ignoreCase = true) }
            }
            .mapNotNull { result ->
                // record.permalink is the username (it addresses /people/{username}). A
                // PRESENT record with a blank/absent permalink is dropped, not fallen back
                // to the display title — a title is free text, not necessarily a valid
                // handle, and this function's own contract (below) is that an
                // unaddressable row is worse than a missing one. The title fallback is
                // only for when the record is missing ENTIRELY, where the record's own
                // (permalink-shaped) identity was never available to check in the first
                // place — a genuinely different case from "the record said no".
                val username = if (result.record != null) {
                    result.record.permalink?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                } else {
                    result.title.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                }
                UserSearchResult(
                    id = result.record?.id,
                    username = username,
                    displayName = result.title.takeIf { it.isNotBlank() } ?: username,
                    avatarUrl = result.tinyImageUrl ?: result.imageUrl,
                )
            }
    }

    /**
     * Returns [username]'s projects (the small list representation: name, permalink,
     * first photo, photo count). The whole list comes back in one page — the endpoint's
     * `page_size` defaults to the entire result set.
     *
     * @param username Ravelry username whose projects to list.
     */
    suspend fun getProjects(username: String): List<ProjectSummary> {
        val raw = authenticatedRequest {
            httpClient.get("$BASE_URL/projects/$username/list.json") {
                header(HttpHeaders.Authorization, "Bearer ${accessToken()}")
                // Newest first: the photo someone wants to share is usually on a
                // recent project. Ravelry reverses a sort with a trailing "_", so
                // "created_" is descending (newest first); plain "created" is oldest first.
                url.parameters.append("sort", "created_")
            }
        }
        return lenientJson.decodeFromString<ProjectsListResponse>(raw).projects
    }

    /**
     * Returns all photos on one of [username]'s projects, via the project-detail
     * endpoint (the list endpoint only carries each project's first photo).
     *
     * @param username Ravelry username who owns the project.
     * @param projectId Ravelry project ID.
     */
    suspend fun getProjectPhotos(username: String, projectId: Long): List<ProjectPhoto> =
        getProjectDetail(username, projectId.toString()).photos

    /**
     * Returns a project's full detail for the in-app project page (issue #103).
     *
     * @param username Ravelry username who owns the project.
     * @param idOrPermalink Ravelry project ID or its URL permalink — the endpoint
     *   accepts either, which lets a tapped `/projects/{user}/{permalink}` link be
     *   resolved without a search round-trip.
     */
    suspend fun getProjectDetail(username: String, idOrPermalink: String): ProjectDetail {
        val raw = authenticatedRequest {
            httpClient.get("$BASE_URL/projects/$username/$idOrPermalink.json") {
                header(HttpHeaders.Authorization, "Bearer ${accessToken()}")
            }
        }
        return lenientJson.decodeFromString<ProjectDetailResponse>(raw).project
    }

    /**
     * Returns the comments on one of [username]'s projects, oldest first (issue #103).
     *
     * @param username Ravelry username who owns the project.
     * @param projectId Ravelry project ID.
     */
    suspend fun getProjectComments(username: String, projectId: Long): List<ProjectComment> {
        val raw = authenticatedRequest {
            httpClient.get("$BASE_URL/projects/$username/$projectId/comments.json") {
                header(HttpHeaders.Authorization, "Bearer ${accessToken()}")
                url.parameters.append("sort", "time")
                // Ravelry paginates comments at page_size=25 (max 100). Only the first
                // page is fetched, so ask for the max — a project with >100 comments
                // would still truncate; full pagination is a follow-up.
                url.parameters.append("page_size", "100")
            }
        }
        return lenientJson.decodeFromString<ProjectCommentsResponse>(raw).comments
    }

    /**
     * Posts a comment on a project (issue #103).
     *
     * @param projectId Ravelry project ID being commented on.
     * @param body Comment content (Markdown accepted).
     * @return The newly created comment as returned by Ravelry (its body may be
     *   reprocessed — Markdown rendered, unsafe HTML stripped).
     * @throws ForbiddenException when the token lacks `message-write` — older tokens
     *   predate the scope, so the caller surfaces a re-login prompt.
     */
    suspend fun postProjectComment(projectId: Long, body: String): ProjectComment {
        val raw = authenticatedRequest {
            httpClient.post("$BASE_URL/comments/create.json") {
                header(HttpHeaders.Authorization, "Bearer ${accessToken()}")
                setBody(
                    FormDataContent(
                        Parameters.build {
                            append("type", "project")
                            append("commented_id", projectId.toString())
                            append("body", body)
                        },
                    ),
                )
            }
        }
        return try {
            lenientJson.decodeFromString<ProjectCommentResponse>(raw).comment
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            println("FiberSocial: postProjectComment($projectId) unexpected response (${raw.length} chars)")
            error("Unexpected Ravelry response — check the project before retrying, the comment may have posted.")
        }
    }

    /**
     * Deletes a comment the signed-in user authored (issue #103). Ravelry enforces
     * ownership server-side; a delete of someone else's comment 403s.
     *
     * @param commentId Ravelry comment ID.
     * @throws ForbiddenException when the token lacks `message-write`, or the comment
     *   isn't the user's to delete.
     */
    suspend fun deleteComment(commentId: Long) {
        authenticatedRequest {
            httpClient.delete("$BASE_URL/comments/$commentId.json") {
                header(HttpHeaders.Authorization, "Bearer ${accessToken()}")
            }
        }
    }

    /**
     * Returns display info for a Ravelry database pattern, used to link a project's
     * pattern to its library page and show the designer (issue #103). Best-effort:
     * a project may reference a pattern the caller can't see, so failures are the
     * caller's to swallow.
     *
     * @param patternId Ravelry pattern ID (from [ProjectDetail.patternId]).
     */
    suspend fun getPatternInfo(patternId: Long): PatternInfo {
        val raw = authenticatedRequest {
            httpClient.get("$BASE_URL/patterns/$patternId.json") {
                header(HttpHeaders.Authorization, "Bearer ${accessToken()}")
            }
        }
        return lenientJson.decodeFromString<PatternResponse>(raw).patternOrThrow
    }

    /**
     * Uploads an image and converts it into an attachment that can be referenced from a
     * forum post body (or any other markdown field).
     *
     * Ravelry's documented three-step flow: `upload/request_token` issues a one-time
     * token, `upload/image` takes the multipart file data, and `extras/create_attachment`
     * turns the uploaded image into a hosted attachment.
     *
     * @param fileName Display name of the picked file, sent as the multipart filename.
     * @param contentType MIME type of the image (Ravelry accepts PNG, JPEG and HEIF/HEIC).
     * @param bytes Raw image data; a single upload POST is capped at 50 MB by Ravelry.
     * @return Site-relative image URL (e.g. `/attached/...`) to embed as markdown `![](url)`.
     * @throws ForbiddenException if the account has no Ravelry Extras subscription —
     *   attachment hosting is an Extras feature, per the `extras/create_attachment` docs.
     */
    suspend fun uploadForumImage(fileName: String, contentType: String, bytes: ByteArray): String {
        val tokenRaw = try {
            authenticatedRequest {
                httpClient.post("$BASE_URL/upload/request_token.json") {
                    header(HttpHeaders.Authorization, "Bearer ${accessToken()}")
                }
            }
        } catch (e: ForbiddenException) {
            // Only create_attachment's 403 means "no Extras subscription" (which callers
            // map to an upsell message); a 403 here is some other authorization problem
            // and must not masquerade as one.
            error("Ravelry denied the upload token request (HTTP 403).")
        }
        val uploadToken = runCatching { lenientJson.decodeFromString<UploadTokenResponse>(tokenRaw).uploadToken }
            .getOrElse {
                // authenticatedRequest throws HttpException for non-2xx statuses, so this is
                // a 2xx body of the wrong shape; the raw SerializationException text must
                // not reach the composer.
                //
                // tokenRaw is a raw upload_token response body — never log it directly
                // (issue #395's sweep for credential-shaped values in logs). A decode
                // failure here is usually an HTML error page or a differently-shaped JSON
                // error, but "usually" isn't a guarantee the real token isn't present under
                // an unexpected key, so this stays to shape/length diagnostics only.
                val looksLikeHtml = tokenRaw.trimStart().startsWith("<")
                println(
                    "FiberSocial: uploadForumImage unexpected token response " +
                        "(${tokenRaw.length} chars, looks like ${if (looksLikeHtml) "HTML" else "JSON/other"})",
                )
                error("Unexpected Ravelry response requesting an upload token.")
            }

        // Deliberately NOT via authenticatedRequest: the docs state upload/image takes no
        // OAuth headers — the one-time upload_token alone authorizes it — so a 401/403
        // here can't be fixed by a token refresh and must not be treated as one.
        val uploadResponse = httpClient.post("$BASE_URL/upload/image.json") {
            setBody(
                MultiPartFormDataContent(
                    formData {
                        append("upload_token", uploadToken)
                        append(
                            "file0",
                            bytes,
                            Headers.build {
                                append(HttpHeaders.ContentType, contentType)
                                // Stripped rather than escaped: a quote or backslash inside a
                                // filename would terminate/escape the header parameter early,
                                // and control characters (CR/LF from a hostile provider's
                                // DISPLAY_NAME) make Ktor's header validation throw.
                                val safeName = fileName.filter { it.code >= 0x20 && it != '"' && it != '\\' }
                                append(HttpHeaders.ContentDisposition, "filename=\"$safeName\"")
                            },
                        )
                    },
                ),
            )
        }
        if (!uploadResponse.status.isSuccess()) {
            error("Image upload failed: HTTP ${uploadResponse.status.value}")
        }
        val imageId = parseUploadedImageId(uploadResponse.bodyAsText())

        val attachmentRaw = authenticatedRequest {
            httpClient.post("$BASE_URL/extras/create_attachment.json") {
                header(HttpHeaders.Authorization, "Bearer ${accessToken()}")
                setBody(FormDataContent(Parameters.build { append("image_id", imageId.toString()) }))
            }
        }
        return runCatching { lenientJson.decodeFromString<AttachmentResponse>(attachmentRaw).imagePath }
            .getOrElse {
                println("FiberSocial: uploadForumImage unexpected attachment response (${attachmentRaw.length} chars)")
                error("Unexpected Ravelry response creating the attachment.")
            }
    }

    /**
     * Extracts `file0`'s `image_id` from an `upload/image` response. The docs' prose says
     * the result is keyed by file parameter (`{"uploads": {"file0": {"image_id": 16}}}`)
     * while their example wraps each key in an array element
     * (`{"uploads": [{"file0": {"image_id": 16}}]}`) — accept both shapes.
     */
    private fun parseUploadedImageId(raw: String): Long {
        val uploads = runCatching { lenientJson.parseToJsonElement(raw).jsonObject["uploads"] }.getOrNull()
        val entry = when (uploads) {
            is JsonObject -> uploads["file0"]
            is JsonArray -> uploads.filterIsInstance<JsonObject>().firstNotNullOfOrNull { it["file0"] }
            else -> null
        }
        return (entry as? JsonObject)?.get("image_id")?.jsonPrimitive?.longOrNull
            ?: run {
                println("FiberSocial: uploadForumImage unexpected upload response (${raw.length} chars)")
                error("Unexpected Ravelry response — the image may not have uploaded.")
            }
    }

    @Serializable private data class PostsResponse(
        val posts: List<Post> = emptyList(),
        @SerialName("vote_totals") val voteTotals: Map<String, Map<String, Int>> = emptyMap(),
        @SerialName("user_votes") val userVotes: Map<String, List<String>> = emptyMap(),
        val paginator: Paginator? = null,
    )
    @Serializable private data class ForumPostResponse(@SerialName("forum_post") val forumPost: Post)
    @Serializable private data class TopicCreateResponse(val topic: Topic)
    @Serializable private data class CurrentUserResponse(val user: RavelryUser)
    @Serializable private data class UserProfileResponse(val user: UserProfile)
    @Serializable private data class GroupsSearchResponse(
        val groups: List<Group> = emptyList(),
        val paginator: Paginator? = null,
    )
    @Serializable private data class TopicsResponse(
        val topics: List<Topic> = emptyList(),
        val paginator: Paginator? = null,
    )
    @Serializable private data class TopicDetailResponse(val topic: Topic)
    @Serializable private data class MessagesResponse(
        val messages: List<Message> = emptyList(),
        val paginator: Paginator? = null,
    )
    @Serializable private data class MessageResponse(val message: Message)

    // Global search (/search.json) — a GENERIC envelope, not a user-specific one: the same
    // shape comes back for patterns, yarns, groups and everything else, with the identity
    // of the hit buried in the nested `record`. Every field is optional because only
    // `title` and `record` are documented as always-present and this DTO must survive a hit
    // of any type without throwing (see the lenient filtering in searchUsers).
    @Serializable private data class SearchResponse(val results: List<SearchResult> = emptyList())
    @Serializable private data class SearchResult(
        val title: String = "",
        @SerialName("type_name") val typeName: String? = null,
        val caption: String? = null,
        @SerialName("tiny_image_url") val tinyImageUrl: String? = null,
        @SerialName("image_url") val imageUrl: String? = null,
        val record: SearchRecord? = null,
    )
    @Serializable private data class SearchRecord(
        val type: String? = null,
        val id: Long? = null,
        val permalink: String? = null,
        val uri: String? = null,
    )
    @Serializable private data class Paginator(
        val page: Int = 1,
        @SerialName("page_count") val pageCount: Int = 1,
        @SerialName("results") val totalResults: Int = 0,
    )
    @Serializable private data class VoteResponse(
        @SerialName("vote_totals") val voteTotals: Map<String, Int> = emptyMap(),
        @SerialName("user_votes") val userVotes: List<String> = emptyList(),
    )
    @Serializable private data class UploadTokenResponse(@SerialName("upload_token") val uploadToken: String)
    @Serializable private data class AttachmentResponse(@SerialName("image_path") val imagePath: String)
    @Serializable private data class ProjectsListResponse(val projects: List<ProjectSummary> = emptyList())
    @Serializable private data class ProjectDetailResponse(val project: ProjectDetail)
    @Serializable private data class ProjectCommentsResponse(val comments: List<ProjectComment> = emptyList())
    @Serializable private data class ProjectCommentResponse(val comment: ProjectComment)
    // Ravelry's patterns/show nests the pattern under "pattern"; some doc revisions say
    // "patterns" — accept either so a wording drift can't blank the pattern link.
    @Serializable private data class PatternResponse(
        val pattern: PatternInfo? = null,
        val patterns: PatternInfo? = null,
    ) {
        val patternOrThrow: PatternInfo get() = pattern ?: patterns ?: error("No pattern in response")
    }

    companion object {
        // Process-wide, not per-instance: the foreground UI and a background sync
        // (EventSyncWorker/EventSync) each construct their OWN RavelryApiClient against
        // the SAME underlying token storage — e.g. toggling event attendance in the
        // foreground UI deliberately spins up a concurrent background sync while the
        // foreground client is still in active use. A per-instance mutex only serializes
        // refreshes within one instance, so two instances could still race doRefresh()
        // against each other with the same (possibly single-use/rotating) refresh token.
        // Sharing one mutex across every instance is what actually delivers "only one
        // refresh runs" app-wide, not just within whichever client happened to originate it.
        private val refreshMutex = Mutex()
    }
}

/**
 * Result of casting or clearing a vote on a forum post.
 *
 * @property voteTotals Vote-type name to total vote count on the post, after the vote.
 * @property userVotes Vote-type names the current user has cast on the post, after the vote.
 */
data class VoteResult(
    val voteTotals: Map<String, Int>,
    val userVotes: List<String>,
)

/**
 * One page of a forum's topics, as returned by [RavelryApiClient.getGroupTopics].
 *
 * @property hasMore Whether requesting `page + 1` would return further topics.
 */
data class TopicsPage(
    val topics: List<Topic>,
    val page: Int,
    val hasMore: Boolean,
)

/**
 * One page of group-directory results, as returned by [RavelryApiClient.searchGroups].
 *
 * @property groups This page's groups.
 * @property page The 1-based page number these came from.
 * @property hasMore Whether requesting `page + 1` would return further groups.
 */
data class GroupsPage(
    val groups: List<Group>,
    val page: Int,
    val hasMore: Boolean,
)

/**
 * One page of a topic's posts, as returned by [RavelryApiClient.getTopicPosts].
 *
 * @property posts This page's posts, oldest-first.
 * @property page The 1-based page number these posts came from.
 * @property hasMore Whether requesting `page + 1` would return further posts.
 */
data class PostsPage(
    val posts: List<Post>,
    val page: Int,
    val hasMore: Boolean,
)

/**
 * One page of private messages, as returned by [RavelryApiClient.getMessages].
 *
 * @property messages This page's messages, newest-first (the call sorts `time_`).
 * @property page The 1-based page number these messages came from.
 * @property hasMore Whether requesting `page + 1` would return further messages.
 */
data class MessagesPage(
    val messages: List<Message>,
    val page: Int,
    val hasMore: Boolean,
)

/**
 * The groups a user belongs to, plus whether the list is trustworthy as a membership
 * snapshot.
 *
 * @property groups Every membership that resolved to a [Group].
 * @property complete False when at least one listed membership failed to resolve
 *   (transient error or search miss), so a group missing from [groups] may still be
 *   joined.
 */
data class UserGroupsResult(val groups: List<Group>, val complete: Boolean)

/**
 * Replaces the username in a `/people/<name>/...` or `/projects/<name>/...` path so a log
 * line never carries it.
 */
internal fun redactedPath(path: String): String =
    path.replace(Regex("^/people/[^/]+"), "/people/<user>")
        .replace(Regex("^/projects/[^/]+"), "/projects/<user>")
