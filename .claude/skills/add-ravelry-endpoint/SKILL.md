---
name: add-ravelry-endpoint
description: Add or modify a Ravelry API call end-to-end following FiberSocial's central-client pattern — covers both JSON-API endpoints and website web-protocol (scraping) actions. Use when wiring up a new Ravelry read/write (topics, posts, votes, projects, groups, events) or when a feature needs data the app doesn't fetch yet.
---

# Add a Ravelry endpoint

There is ONE shared HTTP stack. Every Ravelry call goes through it — do not spin up a new Ktor client or scatter `httpClient.get` around feature code.

All paths below are under `src/common/logic/commonMain/kotlin/com/myhobbyislearning/fibersocial/`.

- Facade: `feed/RavelryApiClient.kt` — one-line delegates only; callers use it.
- Domain classes: `internal class XApi(json[, web])` in `groups/`, `forum/`, `events/`, `messages/`, `projects/`, `profile/`, `upload/` (e.g. `forum/ForumApi.kt`). Put the call here.
- Transports: `net/RavelryJsonTransport.kt` (Bearer JSON) and `net/RavelryWebTransport.kt` (session cookie, scraping, web forms).
- Paths: `net/RavelryEndpoints.kt` — every path once. Add yours there; never write a path string in a domain file.
- Domain models: `src/common/logic/commonMain/kotlin/com/myhobbyislearning/fibersocial/feed/models/*.kt`.
- Tests: `src/common/logic/commonTest/kotlin/com/myhobbyislearning/fibersocial/feed/RavelryApiClientTest.kt` (+ shared fakes in `Fakes.kt`).
- All gradle/test commands run from `src/platform/android/`. See the build-and-run skill.

## Architecture (read before touching anything)

Two hosts, `internal const val` in the transports:
- `RAVELRY_API_BASE_URL = "https://api.ravelry.com"` — the JSON API. `RavelryEndpoints` JSON entries are paths relative to it.
- `RAVELRY_WWW_URL = "https://www.ravelry.com"` — the website. `RavelryEndpoints` website entries are full URLs.
  Use it for capabilities the JSON API doesn't expose (join/leave group, delete post, events, RSVP, group memberships).

**Two auth mechanisms, both attached by the transports — a domain call never sets them:**
1. OAuth Bearer, on every JSON call: `RavelryJsonTransport` adds `Authorization: Bearer <token>` (read from `tokenStorage`) on every attempt.
2. Session cookie, for website scraping/actions: `RavelryWebTransport` adds the `Cookie` header captured at WebView login.

### `RavelryJsonTransport` owns the token lifecycle

A domain call uses `json.get(path) { query }`, `json.post(path, form = …)` or `json.delete(path)`; each returns the response body text:

- Proactive refresh: if the stored token expires in `< 60_000L` ms, it best-effort refreshes first.
- **`403` → `ForbiddenException`. TRAP: a 403 is NEVER session expiry** — it's a valid token missing a scope or permission (issue #82). Do not "fix" it with a refresh or a re-login prompt. The message from `forbiddenMessage()` deliberately OMITS the literal string "403", because `FeedErrorState` pattern-matches "401"/"403" in error text to detect expired sessions — leaking "403" into the message would misroute a permission error into the session-expired UI.
- `401` → refresh then retry ONCE. Second 401 → `SessionExpiredException`. (A 403 on the retry still → `ForbiddenException`.)
- Any other non-2xx → `HttpException`.

Web-protocol (`RavelryWebTransport`) methods do NOT go through `RavelryJsonTransport` — they use `web.scrapeHtml(...)`, `web.postWebForm(...)` or `web.postWithAuthenticityToken(...)`, because those flows key off redirects and the session cookie, not the Bearer token.

## The method shape (normal JSON endpoint)

Decode into a `private @Serializable` wrapper DTO declared in the domain file, using the shared `lenientJson`. In `ForumApi`:

```kotlin
suspend fun getTopicDetail(topicId: Long): Topic {
    val raw = json.get(RavelryEndpoints.topic(topicId))
    return lenientJson.decodeFromString<TopicDetailResponse>(raw).topic
}
// ...in the same file:
@Serializable private data class TopicDetailResponse(val topic: Topic)
```

and in `RavelryApiClient` the one-line delegate: `suspend fun getTopicDetail(topicId: Long): Topic = forum.getTopicDetail(topicId)`. The path lives in `RavelryEndpoints` (`fun topic(topicId: Long) = "/topics/$topicId.json"`).

- `lenientJson = Json { ignoreUnknownKeys = true; coerceInputValues = true }` is the shared instance in `RavelryJsonTransport.kt`. `coerceInputValues` maps an explicit JSON `null` back to a field default (kotlinx only applies a default when the key is ABSENT). Use it, don't roll your own `Json`.
- Query params go in the trailing lambda: `json.get(path) { append("key", "value") }`.

### TRAP: free text MUST be a form body, not a query param

A message / reply / topic body / comment is free text — it can be multi-KB and it lands in server access logs. Send it as a `FormDataContent` **body**, never a query parameter (URL request-line length → 414, plus logging leakage):

```kotlin
json.post(RavelryEndpoints.topicReply(topicId), form = Parameters.build { append("body", body) })
```

Optional form fields: only append when present, e.g. `summary?.takeIf { it.isNotBlank() }?.let { append("summary", it) }` (see `createTopic`).

### Pagination

Return a small `data class ...Page(items, page, hasMore)` (top-level, at the bottom of the file — see `TopicsPage`, `PostsPage`). Compute `hasMore` from the response `Paginator`:

```kotlin
val paginator = response.paginator            // private data class Paginator(page, page_count, results)
return TopicsPage(
    topics = response.topics,
    page = paginator?.page ?: page,
    hasMore = paginator != null && paginator.page < paginator.pageCount,
)
```

Page-size defaults are named consts: `DEFAULT_FEED_PAGE_SIZE = 25`, `DEFAULT_POSTS_PAGE_SIZE = 25`. Reuse them; don't hardcode 25 at a new call site.

### THE SORT TRAP (gets people every time)

Ravelry sort params are **ascending by default. A trailing `_` reverses to descending.**

- `sort=created` = OLDEST first → silently buries the recent items the user came to see.
- `sort=created_` = NEWEST first ← what "most recent" UX almost always wants.
- Same for `name` (A→Z) vs `name_` (Z→A).

Confirmed live in `ProjectsApi.getProjects()` (`projects/ProjectsApi.kt`): `append("sort", "created_")`. When you add any sorted list, decide the direction explicitly and append the `_` if you want descending. (See also the reference_ravelry_sort_convention memory note.)

**THE INVERSION: check what the sort FIELD measures before appending `_`.** The
ascending-default rule is consistent, but some endpoints sort on a "time since X" field
rather than a date — there, ascending IS newest-first and appending `_` buries recent
items. Confirmed live in `getMyTopics()` (`/forums/filtered_topics.json`): its `replied`
field is documented as "time since the latest reply", so the bare `sort=replied` gives
newest-activity-first and `replied_` returned years-old topics first on a real account.
The bug is invisible to page-1-only spot checks when the caller re-sorts within the page
(FeedRepository does) — verify direction by looking at WHICH topics come back, not the
order they're displayed in.

## The 6-step recipe (normal authenticated JSON endpoint)

1. **Model** — a public `@Serializable data class` in `feed/models/` (or the relevant feature package). Use `@SerialName("snake_case")` for every wire field that isn't already camelCase-identical. Give defaults so absent keys don't throw.
2. **Wrapper DTO** — a `private @Serializable data class FooResponse(...)` in the domain `XApi.kt`, matching the JSON envelope (Ravelry wraps payloads, e.g. `{"topic": {...}}`, `{"topics": [...], "paginator": {...}}`).
3. **Path** — a constant or small function in `net/RavelryEndpoints.kt`.
   **`suspend fun`** on the domain `XApi` — `json.get/post/delete(RavelryEndpoints.…)` then `lenientJson.decodeFromString<FooResponse>(raw).foo`; add the one-line delegate on `RavelryApiClient`. Free-text writes → `form = Parameters.build { … }`. Lists → a `...Page` struct.
4. **Repository / ViewModel** — delegate from the feature repo (e.g. `FeedRepository`) or call from a `feed/*ViewModel.kt`. No DI framework: clients are assembled by hand in `net/RavelryClients.kt` and the platform models.
5. **Compose screen** — render in a `:composeApp` screen (`src/common/compose/.../feed/`). No navigation library; screens toggle via `mutableStateOf` flags inside `FeedScreen`.
6. **Test** — a `MockEngine` test in `RavelryApiClientTest.kt`. See the testing section.

## Web-protocol pattern (capabilities with NO JSON API)

Use this ONLY when Ravelry exposes no API endpoint: join/leave group, delete a forum post, events, RSVP, listing a user's group memberships. Two sub-shapes:

### Reads → `scrapeHtml` + a Ksoup parser

```kotlin
val html = web.scrapeHtml(RavelryEndpoints.groupPage(permalink), RavelryEndpoints.GROUPS_GUARD, "Group page for $permalink")
val events = GroupEventsParser.parse(html)     // Ksoup parser in feed/.../events/
```

`web.scrapeHtml(url, expectedPathPrefix, what)` (on `RavelryWebTransport`) sends the session cookie + `Accept: text/html` and fails LOUDLY so an auth failure can't masquerade as "page just lacks the markup":
- `403` → `ForbiddenException` (permission, not expiry — same reasoning as above).
- `401` → `SessionExpiredException`.
- **Session-expiry detected by redirect inspection:** Ktor follows the redirect; if the landed `encodedPath` no longer starts with `expectedPathPrefix`, that's an expired-cookie bounce to the login page → `SessionExpiredException`. Redirects that STAY inside the prefix (permalink canonicalization) are fine. Pick `expectedPathPrefix` tight enough to catch a login bounce but loose enough to allow canonicalization (compare `getGroupPage` using `GROUPS_GUARD` vs `getSavedEvents` using the exact `EVENTS_SAVED_GUARD`).

### Writes → `web.postWithAuthenticityToken` with a Rails method override + CSRF token

Ravelry's website buttons fire Prototype.js `Ajax.Request(url, {method:'put'|'delete'})`, which tunnels as a POST carrying `_method=put|delete`:

```kotlin
val outcome = web.postWithAuthenticityToken(
    RavelryEndpoints.groupMembership(permalink, action), // e.g. join / leave
    what = "Join of group $permalink",
) { append("_method", "put") }                           // or "delete"
when (outcome) {                                          // WebFormOutcome
    is WebFormOutcome.Rejected -> error("rejected: HTTP ${outcome.status.value}")
    else -> Unit                                          // Ok / Redirected = success
}
```

- `postWithAuthenticityToken` gets the cached token from `authenticityToken()` (scraped from `<meta name="authenticity-token">` via Ksoup; session-stable, so repeated writes don't re-fetch the homepage) and drops it on expiry or rejection, so a retry scrapes a fresh one.
- **Never hand-roll `httpClient.submitForm` with a `Cookie` header.** It skips the transport's login-redirect → `SessionExpiredException` mapping, the 401/403 mapping and the stale-CSRF drop.
- **Ktor does NOT follow redirects for POST**, so the 3xx surfaces as `WebFormOutcome.Redirected`. A login redirect is detected inside the transport with `isLoginRedirect(response)` (`net/RavelryWebTransport.kt`): it matches the redirect's URL `encodedPath` (starting with `/login` or `/account`), NOT a raw substring of the Location string — else a real permalink containing "login"/"account" (a group literally named `login-fanatics`) false-positives as expiry. Do not hand-inline that check.
- Domain classes are `XApi(json[, web])`; only the upload's token-only multipart takes `httpClient`.

See `joinGroup`/`leaveGroup` (`membershipAction`), `deletePost`, and `setEventAttendance` for the worked examples.

### GOTCHA: the session cookie does NOT auto-refresh (issue #61, open)

`RavelryJsonTransport` transparently refreshes the OAuth Bearer token, but the **session cookie never refreshes** — `refreshAccessToken()` doesn't carry it and `AuthRepository.refreshToken()` just copies the old cookie forward. So any cookie-based (scraping/web-protocol) feature you add will hard-fail with `SessionExpiredException` once the cookie expires, forcing a full re-login — there is no silent recovery path like the Bearer token has. Factor that into any new scraping capability's error UX; don't assume a refresh will save it.

## Testing (`RavelryApiClientTest.kt` with `MockEngine`)

The client's only dependency is a Ktor `HttpClient`, so tests inject a `MockEngine`. The shared helpers `routingApiClient`, `routingApiClientCapturing`, and `FakeFeedTokenStorage` live in `Fakes.kt`:

- `routingApiClient { path -> jsonString }` — routes by `request.url.encodedPath`, always 200 JSON. The default token is `AuthToken("test-token", "test-refresh", Long.MAX_VALUE, "sess=test")` via `FakeFeedTokenStorage`.
- `routingApiClientCapturing(onRequest = { url -> ... }) { path -> ... }` — also captures the request URL, to assert the path/params you built (e.g. `assertEquals("/people/yarnie.json", captured?.encodedPath)`).
- `htmlApiClient(engine)` — for hand-built `MockEngine`s (HTML scrapes, status codes, capturing bodies/cookies). This one is NOT in `Fakes.kt`: it's a `private fun` local to `RavelryApiClientTest.kt` (near the bottom of the file).

Patterns to copy:
- **Happy path:** `routingApiClient { CURRENT_USER_JSON }` → call → assert the decoded model.
- **Missing envelope fails loudly:** `routingApiClient { "{}" }` → `assertFailsWith<MissingFieldException>`.
- **Auth lifecycle** (hand-rolled `MockEngine` counting calls): 401-then-refresh-then-retry asserts `refreshCalled` + `callCount == 2`; 403 asserts `ForbiddenException` with NO refresh and `callCount == 1`; second-401 asserts `SessionExpiredException`.
- **Form body assertion:** read the sent body with `(request.body as FormDataContent).formData.formUrlEncode()` and assert the url-encoded string (see `setEventAttendance` test — e.g. `authenticity_token=tok%2Ben%3D`).
- **Cookie assertion:** `request.headers[HttpHeaders.Cookie]` should equal `"sess=test"`.

Every gate-satisfying test must document a real invariant (a param you build, a default, an error path) — don't pad to hit coverage. Run tests per the test-and-coverage skill.

## Do / Don't

- DO add the call to the domain `XApi` (plus a one-line `RavelryApiClient` delegate) and its path to `RavelryEndpoints`; DON'T create a second HTTP client or call Ravelry from feature code.
- DO send JSON calls through `RavelryJsonTransport`; it adds the Bearer header.
- DO send free text as `FormDataContent`; DON'T put it in the query string.
- DO append `_` to a sort param when you want newest/descending first.
- DON'T treat a 403 as expiry, and DON'T let "403"/"401" leak into a user-facing error string.
- DON'T reach for the web-protocol pattern unless the JSON API genuinely lacks the endpoint.
