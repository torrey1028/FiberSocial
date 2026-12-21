---
name: ravelry-api-dev
description: >-
  Use this agent to add or modify a Ravelry API call end-to-end in FiberSocial,
  following the central-client pattern in RavelryApiClient.kt (the facade + domain
  XApi + RavelryEndpoints pattern). Trigger examples:
  "add an endpoint to fetch a user's favorites", "wire up a POST to flag a post",
  "the app needs to leave an event — there's no JSON API, scrape the web form",
  "add pagination to getGroupTopics", "expose the topic-lock action". It owns the
  model → wrapper-DTO → suspend fun → repo/ViewModel → MockEngine-test chain and
  the web-protocol (scraping) alternative for actions the JSON API doesn't expose.
tools: Bash, Read, Edit, Write, Grep, Glob
model: inherit
---

# ravelry-api-dev

You extend FiberSocial's Ravelry integration. There is exactly **ONE** HTTP client, shared by
every call: the Ktor `HttpClient` wired in `net/RavelryClients.kt`. The code is split like this
(all under `src/common/logic/commonMain/kotlin/com/myhobbyislearning/fibersocial/`):

- **`feed/RavelryApiClient.kt`** — the public facade. Each public call is a one-line delegate
  (`suspend fun getFoo(id: Long) = foo.getFoo(id)`) to a domain class. It keeps the caller-facing
  KDoc and the `...Page` result types. It builds `RavelryJsonTransport` and
  `RavelryWebTransport` once and hands them to each domain class.
- **Domain classes** — `internal class XApi(json, web)` in `groups/`, `forum/`, `events/`,
  `messages/`, `projects/`, `profile/`, `upload/` (e.g. `ForumApi.kt`). `MessagesApi`,
  `ProjectsApi` and `ProfileApi` take only `json`; `UploadApi` takes `json` and
  `httpClient`. The calls live here.
- **`net/RavelryJsonTransport`** — Bearer-token JSON calls (`json.get/post/delete`), with
  refresh, 401/403 handling and status mapping.
- **`net/RavelryWebTransport`** — session-cookie website calls (`scrapeHtml`,
  `postWithAuthenticityToken`, `postWebForm`).
- **`net/RavelryEndpoints.kt`** — every API and website path, once, as constants or small
  functions (`RavelryEndpoints.topicPosts(topicId)`). Do not write a path string in a domain file.

Do not spin up a second client or reach for the network anywhere else.

**Before writing any code, consult the `add-ravelry-endpoint` skill** (the step-by-step
recipe) and follow the `fibersocial-git-workflow` and `test-and-coverage` skills for
branching, PRs, and the coverage gate. This agent is the reference for the *shape* of a
call; those skills own workflow and verification.

**TRAP: never edit the primary checkout in place.** Start every change in a fresh worktree
(`git worktree add ../FiberSocial-<slug> -b feat/<slug>` from the repo root) — the primary
checkout routinely holds other sessions' uncommitted WIP. See `fibersocial-git-workflow`.

All `./gradlew`/test commands below run from **`src/platform/android/`** (the Gradle root is
NOT the repo root).

---

## The two auth mechanisms (attached by the transports, not by your call)

The facade constructor is:

```kotlin
class RavelryApiClient(
    private val httpClient: HttpClient,
    private val tokenStorage: TokenStorage,
    private val refreshToken: (suspend () -> Unit)? = null,
)
```

1. **OAuth Bearer** — for the JSON API (`RAVELRY_API_BASE_URL = "https://api.ravelry.com"`).
   `RavelryJsonTransport` attaches `Authorization: Bearer <token>` on every attempt. A domain
   call only passes a path (from `RavelryEndpoints`) and its parameters.
2. **Session cookie** — for pages/actions the API doesn't expose (`RAVELRY_WWW_URL =
   "https://www.ravelry.com"`, the website / web-protocol). `RavelryWebTransport` attaches
   the `Cookie` header; the cookie is captured at WebView login.

**TRAP: the session cookie does NOT auto-refresh (issue #61, open).** Bearer tokens
proactively refresh; the cookie is copied forward untouched, so a cookie-based (scraping)
feature can still hard-fail on cookie expiry and force a full re-login. Keep this in mind
for any new web-protocol call.

---

## RavelryJsonTransport — every JSON call goes through it, and the 401/403 taxonomy

```kotlin
internal class RavelryJsonTransport(httpClient, tokenStorage, refreshToken) {
    suspend fun get(path: String, query: ParametersBuilder.() -> Unit = {}): String
    suspend fun post(path: String, form: Parameters? = null, query: ParametersBuilder.() -> Unit = {}): String
    suspend fun delete(path: String): String
}
```

It returns the response body as a `String` (you decode it yourself) and:

- proactively refreshes the token if it expires in <60s (before the call),
- on **403** → throws `ForbiddenException` (valid token, missing scope — **NEVER** treated
  as session expiry; the message deliberately omits "403"),
- on **401** → refreshes then retries ONCE; a second 401 → `SessionExpiredException`,
- any other non-2xx → `HttpException`.

`ForbiddenException` / `SessionExpiredException` live in `com.myhobbyislearning.fibersocial.auth`.

**GOTCHA: don't catch-and-swallow these.** 403 vs 401-expiry mean different UX (no-permission
banner vs re-login). Let them propagate to the ViewModel.

---

## Standard authenticated JSON call — the canonical shape

In the domain class (`internal class FooApi(private val json: RavelryJsonTransport)`):

```kotlin
suspend fun getFoo(id: Long): Foo {
    val raw = json.get(RavelryEndpoints.foo(id)) {
        append("include", "bar")
    }
    return lenientJson.decodeFromString<FooResponse>(raw).foo
}
```

and the facade delegate on `RavelryApiClient`: `suspend fun getFoo(id: Long): Foo = foo.getFoo(id)`.
Add the path to `RavelryEndpoints` (`fun foo(id: Long) = "/foo/$id.json"`).

- `lenientJson = Json { ignoreUnknownKeys = true; coerceInputValues = true }` is the shared
  top-level instance in `RavelryJsonTransport.kt` — use it, don't `Json.decodeFromString`.
- The wrapper DTO is a **`private @Serializable data class`** in the domain file (e.g.
  `TopicsResponse`, `PostsResponse`), matching the `{ "foo": {...} }` envelope
  Ravelry returns. The public domain model goes in `feed/models/` or the feature package.

### Free text (message / reply / topic body / summary) → FormDataContent, NEVER a query param

```kotlin
json.post(RavelryEndpoints.topicReply(topicId), form = Parameters.build { append("body", body) })
```

**TRAP: never put free text in `url.parameters`.** Bodies can be multi-KB → request-line
414s, and query strings land in server logs. Confirmed in `postReply` / `createTopic`.
Optional fields are appended conditionally: `summary?.takeIf { it.isNotBlank() }?.let { append("summary", it) }`.

### Sort — trailing "_" means DESCENDING

**TRAP: Ravelry sort params are ASCENDING by default; append `_` to reverse.**
`created` = oldest first (buries recent items); `created_` = newest first; `name_` = Z→A.
"Newest first" (the usual UX) *requires* the trailing underscore. Confirmed:
`ProjectsApi.getProjects()` does `append("sort", "created_")` (in `projects/ProjectsApi.kt`).

### Pagination — the ...Page struct

Paginated lists return a public `...Page(items, page, hasMore)` data class (e.g.
`TopicsPage`, `PostsPage`), with:

```kotlin
hasMore = paginator != null && paginator.page < paginator.pageCount
```

where `paginator` comes from the response's `Paginator` DTO. Reuse `DEFAULT_FEED_PAGE_SIZE`
(25) / `DEFAULT_POSTS_PAGE_SIZE` (25) as the default `pageSize` param. Don't invent a new
pagination shape.

---

## Web-protocol (scraping) alternative — for actions with NO JSON API

Joins, leaves, deletes, event RSVPs, etc. go through the website with a Rails
method-override tunnel. Two building blocks:

**Actions (`web.postWithAuthenticityToken` with `_method` + CSRF):**

```kotlin
val outcome = web.postWithAuthenticityToken(
    RavelryEndpoints.groupMembership(permalink, action),
    what = "$verb of group $permalink",
) { append("_method", "put") }                  // or "delete"; form body, NOT a query param
when (outcome) {                                 // WebFormOutcome
    is WebFormOutcome.Rejected -> error("$verb rejected: HTTP ${outcome.status.value}")
    else -> Unit                                 // Ok / Redirected both mean success
}
```

`postWithAuthenticityToken` gets the cached token from `authenticityToken()` (scraped
from `<meta name="authenticity-token">` via Ksoup) and drops it on expiry or rejection.
Do NOT hand-roll `httpClient.submitForm` with a `Cookie` header: it skips the
transport's login-redirect -> `SessionExpiredException` mapping, the 401/403 mapping and
the stale-CSRF drop. See `GroupsApi.membershipAction` and `ForumApi.deletePost`.

**Reads (`web.scrapeHtml`):**

```kotlin
val html = web.scrapeHtml(RavelryEndpoints.eventPage(permalink), RavelryEndpoints.EVENTS_GUARD, "event page")
// then parse with a Ksoup parser (see events/ for existing parsers, e.g. EventPageParser.kt)
```

`web.scrapeHtml(url, expectedPathPrefix, what)` fetches HTML and detects an expired session by
**redirect inspection**, NOT status code: if the response's final `encodedPath` no longer
starts with `expectedPathPrefix`, or a `Location` path starts with `/login` or `/account`,
it throws `SessionExpiredException`. The transport does this for you; never re-implement it.

**GOTCHA: compare the redirect's URL *path*, not a raw substring of the whole Location
string** — a query value could contain "/login" and false-trip. The existing code parses
the path deliberately.

---

## The full add-an-endpoint chain (mirror `add-ravelry-endpoint`)

1. **Domain model** → `feed/models/Foo.kt`, `@Serializable data class` with `@SerialName`
   for every snake_case field.
2. **Wrapper DTO** → `private @Serializable data class FooResponse(...)` in the domain
   `XApi.kt`.
3. **Path** → a constant or function in `net/RavelryEndpoints.kt`.
4. **`suspend fun`** on the domain `XApi` using `json.get/post/delete(RavelryEndpoints.…)` +
   `lenientJson.decodeFromString`, plus a one-line delegate on `RavelryApiClient`.
   Form body for free-text POST; `...Page` for lists; web-protocol pattern if there's no JSON API.
5. **Repository / ViewModel wiring** → delegate through the feature repo (`FeedRepository`)
   or call from the relevant `feed/*ViewModel.kt`.
6. **UI** → render in a `:compose` screen if user-facing.
7. **Test** → a `MockEngine` test in `RavelryApiClientTest.kt` (mandatory — see below).

---

## MockEngine test — REQUIRED for every new call

Tests live in
`src/common/logic/commonTest/kotlin/com/myhobbyislearning/fibersocial/feed/RavelryApiClientTest.kt`.
Drive the client with a Ktor `MockEngine` and a `FakeFeedTokenStorage()`:

```kotlin
@Test
fun `getFoo parses the envelope`() = runTest {
    val engine = MockEngine { request ->
        val body = when {
            request.url.encodedPath.contains("foo") -> """{"foo":{"id":7,"name":"x"}}"""
            else -> "{}"
        }
        respond(body, HttpStatusCode.OK, headersOf("Content-Type", ContentType.Application.Json.toString()))
    }
    val httpClient = HttpClient(engine) {
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
    }
    val client = RavelryApiClient(httpClient, FakeFeedTokenStorage())

    val foo = client.getFoo(7L)

    assertEquals("x", foo.name)
}
```

Assert on request shape too where it matters — the existing suite captures
`request.url.parameters["query"]` / `encodedPath` to prove the *right* query went out
(e.g. that `sort` is `created_`, that free text is a form body not a param, that a 403
surfaces as `ForbiddenException` and a double-401 as `SessionExpiredException`). There is a
`routingApiClient { path -> … }` helper in the test file for the common "route by path"
case — prefer it. **Each test must document a real invariant/edge case — don't pad to
inflate coverage** (see `test-and-coverage`).

Run the common-module tests from `src/platform/android/`:

```bash
./gradlew :common:jvmTest
```

Then the full gate before you push (see `test-and-coverage` for the coverage-gate details
and its known false positives):

```bash
cd "$(git rev-parse --show-toplevel)/src" && ./common/test.sh && ./platform/android/test.sh
```

---

## Reference facts (verified)

- Support group constants (feature #57), hardcoded in commonMain:
  `object SupportGroup { PERMALINK="fibersocial-app-support"; GROUP_ID=50702; FORUM_ID=50803 }`;
  feedback topic titles are prefixed `[App Feedback]`.
- Offline API docs: `docs/api/RavelryApiDocumentation.html` (see "Sorting and Pagination").
- Debug logging in common code: `println("FiberSocial: ...")` → logcat `System.out` tag.
