# Group chat: discovery and design note

Status: discovery only (epic #754, step 2: discovery). No app code. Step PRs of this note are labelled chat-1 to chat-7 (below) to keep them apart from the epic's own step numbers. Date: 2026-12-26.

Every claim about Ravelry names its source. "Not checked" means we did not see it.

## What we looked at

| Source | Result |
| --- | --- |
| Ravelry API reference (`docs/api/RavelryApiDocumentation.html`, copy of https://www.ravelry.com/api) | No chat endpoint. The only "chat" text is the `no_chat` topic flag ("does not accept replies to individual posts"), which is unrelated. |
| Site JS, public, no login: `https://style-cdn.ravelrycache.com/javascripts/ravelry_2612240949.js` | Contains the whole chat client: `R.chat`, `R.chatListener`, `R.pushstream`. This is the main evidence. |
| Site JS: `https://style-cdn.ravelrycache.com/javascripts/base11_2604101327.js` | Contains the `NchanSubscriber` client library (Nchan WebSocket/long-poll/EventSource client). |
| Ravelry help search for "Chat": https://www.ravelry.com/help/search?query=Chat (public) | Blog tips "Group Chat" and "Ravelry Chat and Some Related Notes" (2013 to 2015). |
| The test group's page and chat page, logged in (headless browser capture, 2026-12-26, step chat-1) | Captured: see "Capture results (chat-1)" below. Fixtures: `src/common/logic/commonTest/.../chat/ChatPageFixture.kt`, `ChatLiveFixture.kt`. |
| Ravelry API terms of use, wording about chat | Not checked. |

Everything in "How chat works" comes from reading the JS. The section "Capture results (chat-1)" holds what a real capture showed; where the two differ, the capture wins.

## How chat works (from the site's JS)

**No JSON API.** Chat exists only as a website feature. The OAuth Bearer API cannot read or send chat.

**Page.** The room belongs to a chat id (`R.chat.initialize(chatId, client)`). The page has DOM ids `talk_messages` (the log), `chat_message` (the input textarea), `chat_sidebar`, `chat_title`, and status blocks `connecting`, `errors`, `interactive`, `paused`. The page URL is **not checked**. The help blog says the entrance is a box on the group page below "leave group" and "invite a friend", only for members, and that an administrator turns chat on in the group's edit page (help search result above; the chat is off by default per the blog).

**Receiving (push, not polling).**
- `R.chatListener.listen(chatId)` subscribes to the Nchan channel `chat<chatId>`.
- `R.pushstream.nchanClient` builds `https://websocket2.ravelry.com/nchan/sub?id=<channel>` and uses an `NchanSubscriber` with `subscriber: 'websocket'`.
- On disconnect it reconnects after a random 5000 to 9999 ms (`reconnectDelay`).
- The WebSocket uses the Nchan subprotocol `ws+meta.nchan` (`WSWrapper.listen` in `base11_2604101327.js` opens `new WebSocket(url, 'ws+meta.nchan')`). Each raw frame is a header, then the payload: `id: <msgid>\n[content-type: <type>\n]\n<payload>`. The wrapper strips the header with the regex `/^id: (.*)\n(content-type: (.*)\n)?\n/m` and keeps the id before the JSON reaches `R.pushstream`. A client that parses raw frames as JSON fails, and one that omits the subprotocol gets no message ids.
- Resume: the wrapper appends `last_event_id=<msgid>` to the URL on reconnect (`addLastMsgIdToQueryString`, from `lastMessageId`). Whether the server replays missed messages on subscribe or with `last_event_id` is **not checked**; it is the lead for the history question below.
- The payload is JSON `{timestamp, chatMessageId, message, options}`. `message` is an HTML fragment that the page inserts at the bottom of `talk_messages`; `options.messageType == 1` means a join/leave notice (the client then refreshes the user list). `R.pushstream.safeEvalJson` also accepts a few unquoted keys (`message_type`, `forum_post_id`, `forum_marker_type`, `forum_marker_text`), which are used by other channels.
- The subscribe URL carries no token in the JS we read. Whether the server checks a cookie on the WebSocket handshake, or the channel id is the only secret, is **not checked**.

**Sending.** `R.chat.talk` calls `Ajax.Request('/chats/<chatId>/talk', {parameters: {message, message_ts}})` with no method set, so Prototype's default POST applies (Enter key sends).
- `message_ts` is `userId + "-" + (new Date())`. In `R.chat`, `userId` is initialised to `0` and no other assignment to it was found in that closure, so the value looks like `0-<Date.toString()>`. Two sends in the same second therefore share one echo token.
- The frame's `timestamp` is compared with this `message_ts` in `talkReceived` (a match clears the input). So for the sender's own lines the frame `timestamp` is the echoed client string, **not** a server time. It is in the sender's local zone and browser format, so it cannot be parsed or ordered across senders. Where a line's time comes from (page HTML? the Nchan message id?) is **open** and part of the capture step.
- CSRF: `Prototype.injectAuthenticityToken` (`base11_2604101327.js`) wraps `Ajax.Request` and `Ajax.Updater` and adds `authenticity_token` to the parameters of every non-GET call. So `/talk` is a POST with form fields `message`, `message_ts` and `authenticity_token`. This is confirmed from the JS only; confirm it live in the capture step. The send step reuses the `RavelryWebTransport` token cache. Chat text goes in the form body, never in a query parameter.
- Auth is the website session cookie.

**Other endpoints in the same file.**
- `GET /chats/<chatId>/users?compare=<ids>`: who is in the room. The page polls it every 60 s (a `PeriodicalExecuter` whose guard `if(R.chat.online)` is a function reference that is always truthy, so the poll runs whether connected or not), and on every join/leave frame. The response format is not checked (the call is an Ajax request, so likely a script/HTML update).
- `GET /chats/<chatId>/leave_onunload`: a synchronous call from `R.chat.leave`. No caller of `R.chat.leave` is in `ravelry_2612240949.js`, so "sent when the page unloads" is inferred from the name (the caller is probably in the page HTML; not checked).
- `GET /chats/<chatId>/chat_users`: the "who is here" dialog.

**Presence and focus.** The page marks the user "away" 10 s after the window loses focus and "paused" (stops auto-scrolling) at the same time. The client keeps at most 1000 messages in the DOM.

**History on load.** Captured: the initial log is rendered into the page HTML; a plain Nchan subscribe replayed nothing (see Capture results, items 1 and 6).

**Message shape.** Known from JS: an id (`chatMessageId`), a `timestamp` field (for own lines the echoed `message_ts`, see Sending), and an HTML fragment (`message`). Author, mentions, emoji, images, edits and deletes live inside the HTML or are absent; none was inspected. The blog says most forum formatting commands work in chat (bold, italics, strikeout, small), but not "definitions".

**Who can read and post.** Members only: non-members do not see the chat link (help blog). There is no one-on-one chat (help blog). Per-group settings beyond on/off are not checked.

## Fit with the app

- This is the **web-protocol path**, not the JSON API. A `ChatApi` would sit in a new `chat/` package behind the `RavelryApiClient` facade; paths go in `RavelryEndpoints` (website entries are full URLs); the HTTP calls use `RavelryWebTransport` (session cookie). See skill `add-ravelry-endpoint`.
- The one plain-text flattener rule (skill `feed-rendering`) applies: chat HTML goes through the existing post parser/flattener. No second flattener.
- The project has Ktor 3.6.3 but **no `ktor-client-websockets` dependency**. A WebSocket needs it added, with an engine that supports WebSockets on both targets (OkHttp/CIO on Android, Darwin on iOS). The WebSocket handshake also has to carry the session cookie if the server needs it. `RavelryWebTransport.sessionCookie()` reads the cookie from `TokenStorage` and the transport sets it as a header (no cookie jar), so adding it to a handshake is a known mechanism; the open question is only whether the server checks it.
- **Engine decision (own step, chat-4a): decided, see "Engine decision (chat-4a)" below.** Android moves to OkHttp, iOS keeps Darwin, the socket uses a client derived from the shared one. The shared client was `HttpClient(Android)` (`RavelryHttpClient.android.kt:6`), and Ktor's Android engine has no WebSocket support.
- iOS parity: same shared Kotlin code if the WebSocket plugin works on Darwin (to be proven in the live-updates step).

## Engine decision (chat-4a)

Status: decided for chat-4, with two things chat-4 must still prove (below). No app code in this step. Date: 2026-12-26.

**Recommendation.**
- **Android: swap the shared engine from `Android` to `OkHttp`** (`ktor-client-okhttp`). One `HttpClient` stays the only client; it is not duplicated for the socket.
- **iOS: keep `Darwin`.** It already supports WebSockets, so iOS needs no engine change.
- **JVM tests: keep `CIO`.** It supports WebSockets, so a fake-server test can run on the JVM.
- Add `ktor-client-websockets` (3.6.3) to `:common:logic` `commonMain` and install `WebSockets` on the **socket client only** (see "One client or two" below).

### 1. Which engines support WebSockets (evidence)

| Engine | WebSockets | Source |
| --- | --- | --- |
| Android (now on Android) | **No** | Ktor engine table: https://ktor.io/docs/client-engines.html ("Limitations > HTTP/2 and WebSockets": Android ✖ for HTTP/2 and WebSockets). |
| OkHttp | Yes | same table. |
| CIO | Yes | same table. |
| Darwin | Yes | same table; Ktor's `DarwinClientEngine` lists `WebSocketCapability` and `DarwinSession` opens a socket with `session.webSocketTaskWithRequest(nativeRequest)` (source, tag 3.3.0). |

Custom request headers and the subprotocol:
- The Ktor WebSockets page (https://ktor.io/docs/client-websockets.html) says nothing about request headers or subprotocols. The API is in the source: `HttpClient.webSocket(...)` and `webSocketSession(...)` take a `request: HttpRequestBuilder.() -> Unit` block (`builders.kt`, tag 3.3.0), so `header(HttpHeaders.Cookie, ...)`, `header(HttpHeaders.UserAgent, ...)` and `header(HttpHeaders.SecWebSocketProtocol, "ws+meta.nchan")` are ordinary request headers. There is no separate subprotocol parameter.
- **OkHttp:** `convertToOkHttpRequest` copies every request header with `forEachHeader(::addHeader)` (`OkHttpEngine.kt`, tag 3.3.0), and `executeWebSocketRequest` builds the socket from that request. So the Cookie, User-Agent and `Sec-WebSocket-Protocol` headers reach the handshake. Read from source only; not run.
- **CIO:** not read, because it is not a shipped engine for this app.
- **Darwin: not proven.** Ktor passes the headers into an `NSURLRequest` and calls `webSocketTaskWithRequest`. Whether Apple's `NSURLSession` sends a `Sec-WebSocket-Protocol` header that is set on the request (Apple's API has a separate `webSocketTask(with:protocols:)`), and whether it leaves a hand-set `Cookie` header alone, is **not checked**: Apple's pages need JavaScript and no iOS device or simulator was used. Ktor's `didOpen(protocol:)` reads the negotiated protocol back from the task, which shows Ktor knows the protocol only through Apple's API. This is the main risk (see "What chat-4 must still prove").
- The `ws+meta.nchan` subprotocol matters: without it the server sends no message ids (see "How chat works").

Ping: the `pingInterval` setting of the `WebSockets` plugin is **not applicable to OkHttp**; the Ktor page says to set it on the engine (`preconfigured = OkHttpClient.Builder().pingInterval(...)`). Because the engine is shared, a `preconfigured` ping interval applies to the whole shared client, not only to the socket. Whether Nchan needs client pings is not checked (the site's client sends none that we saw).

### 2. Swap the shared engine, or a second client for the socket

What the app relies on from the HTTP client (source read in this repo):
- `installRavelryDefaults()` (`RavelryHttpClient.kt`): `UserAgent`, `ContentNegotiation` (JSON), `HttpTimeout` (request 30 s, connect 10 s, socket 30 s). These plugins are engine independent.
- Redirects: no code sets `followRedirects`; the Ktor plugin default (follow) applies. `RavelryWebTransport.scrapeHtml` relies on a followed redirect landing on a login path (`response.request.url`), and `postWebForm` relies on Ktor **not** following a POST redirect. These rules live in Ktor's `HttpRedirect` plugin, above the engine, **but only because Ktor's OkHttp default config calls `followRedirects(false)` and `followSslRedirects(false)`** (confirmed in the 3.6.3 bytecode, `OkHttpConfig.config$lambda$0`, by the round 1 review). If OkHttp followed redirects itself, `postWebForm` would never see the 302 to `/login` and `isLoginRedirect` → `SessionExpiredException` would turn into a 200 login page classified as `Ok`. So no `engine { }` block, `preconfigured` builder or `config { }` may set `followRedirects(true)` or `followSslRedirects(true)`. `RedirectCookieTest` pins the cross-host cookie rule on a `MockEngine`.
- Cookies: no `HttpCookies` plugin and no cookie jar. The session cookie is a per-request header (`header(HttpHeaders.Cookie, sessionCookie())`). OkHttp has no cookie jar unless one is configured, and Ktor's engine does not add one, so this does not change. **Not run:** this is read from the code and the OkHttp source, with no side-by-side request.
- No engine configuration (`engine { }`) exists in the repo today.

| | A. Swap Android to OkHttp, one client | B. Keep `Android`, a second client (OkHttp or CIO) for the socket only |
| --- | --- | --- |
| Behaviour change | All Android HTTP moves from `HttpURLConnection` to OkHttp: HTTP/2, a different connection pool and timeout mapping (`socketTimeoutMillis` becomes OkHttp read and write timeout), different TLS and proxy handling. OkHttp's default `retryOnConnectionFailure(true)` (set by Ktor's OkHttp default config, 3.6.3 bytecode) retries a request on a stale pooled connection, which could post a chat message twice; whether the current `Android` engine (`HttpURLConnection`) retries the same way was **not checked**. Risk: regressions in untouched calls. | None for existing calls. |
| Size | `ktor-client-okhttp-jvm` 3.6.3 is 68 KB, replacing `ktor-client-android-jvm` 3.6.3 at 29 KB (jar sizes in the local Gradle cache; the APK effect after R8 was not measured). **OkHttp is in the app, but at another version**: `:app` depends on `coil-network-okhttp` 3.7.0, which depends on `okhttp` 4.12.1 (`coil-network-okhttp-android-3.7.0.pom`), while `ktor-client-okhttp-jvm` 3.6.3 requires `okhttp` 5.5.1 (`ktor-client-okhttp-jvm-3.6.3.module`; both from the local Gradle cache metadata, read by the round 1 review). Gradle resolves to the higher version, so the swap **moves the whole app's OkHttp from 4.12.1 to 5.5.1**, including Coil's image loading (`FiberSocialApplication.kt`, `RavelrySessionCookieInterceptor`). The size effect of that bump was not measured. | B with OkHttp: the same bump (4.12.1 → 5.5.1 for Coil too), plus the 68 KB glue next to the 29 KB one (B keeps `Android`). B with CIO: no OkHttp bump, and `ktor-client-cio` is already in the project for the JVM tests. |
| Code | One client, one config. `actual` for Android changes by one line. | Two clients to configure, two sets of timeouts, `expect` needs a second factory or a different function. |
| Tests | `MockEngine` tests are engine independent and unaffected. Tests build either a `MockEngine` client or, in `RavelryHttpClientTest`, `ravelryHttpClient()` on the JVM, which is `CIO`; before chat-4b **no test ran the Android engine `actual`** (grep of `HttpClient(` and `ravelryHttpClient()`); `RavelryOkHttpEngineTest` now runs real OkHttp. The real client is built in `AuthAndroidViewModel`, `FeedAndroidViewModel` and the background sync (`NotificationSyncExecution`), so login, feed and notifications are the paths to check by hand. | Unaffected. |

**Choice: A, with the socket on a derived client.** The shared client does not get the `WebSockets` plugin globally. Ktor's `HttpClient.config { install(WebSockets) }` makes a second client that shares the engine, so there is one engine and no second connection pool, and it can carry its own `HttpTimeout`. The derived client keeps the parent's `manageEngine` flag (3.6.3 bytecode), so closing it closes the shared OkHttp engine and every later Ravelry call would fail. **Never close the socket client**: `ChatLiveClient` cancels only its own session and coroutine and leaves the client to GC. Reasons:
1. The engine swap is the only way to have WebSockets on Android with a Ktor engine; option B keeps two HTTP stacks on Android for the same host.
2. The size cost is the 68 KB glue plus the OkHttp 4.12.1 → 5.5.1 bump for the whole app (not measured). It is not the glue alone.
3. The behaviour risk of A is real but small. The existing suites do **not** cover the swap: they run `MockEngine` or CIO and never OkHttp. What covers it is the new `RavelryOkHttpEngineTest` (real OkHttp against a local server; see "What chat-4b proved") and the device check.
4. Timeouts: the Ktor `HttpTimeout` source says the **request timeout is not applied to WebSocket requests** (`supportsRequestTimeout`, `HttpTimeout.kt`, tag 3.3.0). The 30 s **socket** timeout maps to the OkHttp read timeout. Whether OkHttp applies that read timeout after the upgrade (a quiet room would then drop the socket every 30 s) is **not checked**. The socket client therefore sets its own `socketTimeoutMillis` (infinite or longer than the server's idle period; the Nchan idle period is not known) and chat-4 tests it with a quiet fake server.

If chat-4 finds a regression from A in an unrelated call that it cannot fix cheaply, the fallback is B with CIO for the socket only, or a newer Coil if the regression is in Coil on OkHttp 5. B with OkHttp keeps the same bump, so it does not help. The `ChatLiveClient` interface hides this.

### 3. Design for chat-4 (no implementation here)

- **Where.** `ChatLiveClient` in `chat/` takes the socket `HttpClient` (derived from the shared one) and `RavelryWebTransport`. It never calls `close()` on that client (it shares the engine, see section 2); screen close cancels the session only. Common code only; the platform differences stay in the engine choice.
- **Cookie and User-Agent.** The handshake is `GET` with `header(HttpHeaders.Cookie, transport.sessionCookie())` read per connect (so a re-login is picked up), the same `RAVELRY_USER_AGENT` (the `UserAgent` plugin sits on the shared config and is inherited by `config {}`), and `header(HttpHeaders.SecWebSocketProtocol, "ws+meta.nchan")`. Whether the server checks the cookie at all is still open (capture item 5); sending it is harmless and matches the browser, but if the server accepts a request with no cookie, a cookie-less handshake is preferred (nothing to leak into a log).
- **URL.** `wss://websocket2.ravelry.com/nchan/sub?id=chat<chatId>`; for a reconnect add `last_event_id=<id>` the way the site's wrapper does (`addLastMsgIdToQueryString`). Whether Nchan replays from `last_event_id` is not checked (capture item 6); until it is, the repository, on reconnect, refetches the page history (`GET /chats/<chatId>`) and merges by `chatMessageId`, which makes the socket gap-safe whether or not replay works.
- **Frames.** Text frames. Strip the header with the same rule as the site: regex `^id: (.*)\n(content-type: (.*)\n)?\n` (multiline, as in `WSWrapper`), keep the id (`<seconds>:<tag>`) as `lastEventId` and the seconds as the line time, parse the rest as the JSON `{timestamp, chatMessageId, message, options}` with `options` a JSON **string**. Treat an unparsable frame as "skip and log the shape", never as a crash. Fixture: `ChatLiveFixture.kt`.
- **Reconnect.** Random 5000 to 9999 ms like the site, only while the chat screen is open, stop on screen close; no reconnect after `SessionExpiredException`/close code that means auth failure (the handshake status decides: 401/403 vs 5xx).
- **Logging.** Handshake URL via `describeUrlForLog`, cookie never logged (`describeSessionCookie`), chat text never logged in release builds (CLAUDE.md, Logging).
- **Tests.** Frame parser and header strip: pure unit tests on fixtures. Session behaviour (reconnect, merge, close): a fake `ChatLiveClient` interface in `commonTest`, because `MockEngine` does not implement WebSockets (not checked in 3.6.3; the repo's tests would need a fake server on CIO, which does support WebSockets, in `:common:jvmTest`).

### 4. What chat-4 must still prove

1. **Darwin handshake** (the main doubt; simulator run 2026-12-27 in "Darwin run on a simulator (item 1, 2026-12-27)": history, send and reconnect after resume were seen; the header details and live delivery were not observed). Two checks remain, listed separately. **Live delivery on iOS** is to be proven in the owner's planned 3-way live test (owner account, iPhone and OnePlus): a line sent from another account must appear on the iPhone while the iPhone does nothing (no pull, no send and no resume), so that only the socket can have delivered it. **Header level:** on an iOS simulator or device, with a test server that logs the handshake headers (or a device log), check that `Sec-WebSocket-Protocol: ws+meta.nchan` is sent and negotiated, and that the hand-set `Cookie` header and the `User-Agent` header (from the inherited `UserAgent` plugin) arrive. If Darwin cannot send the subprotocol through the request header, the fallback is a small `expect/actual` using `NSURLSessionWebSocketTask` with `protocols`, only for iOS. A JVM spike cannot settle this; it was not run, because no Darwin target can run on this machine and the order forbids connecting to Ravelry's socket from a script.
2. **Quiet-socket timeout** on OkHttp (read timeout after the upgrade) and on Darwin (`timeoutIntervalForRequest` of the session is 60 s by default for `NSURLSession`; Ktor's Darwin `TimeoutUtils.kt` maps the plugin values; not read).
3. **Capture items 5 and 6** (handshake without cookie; `last_event_id` replay): needs a tool that can open the socket and set the URL. Until then the repository refetches history on reconnect.
4. **Behaviour after the engine swap**: the existing `:common` JVM tests run on `MockEngine` or `CIO`, never OkHttp, so a green suite proves nothing about the swap. chat-4b added one JVM test (`RavelryOkHttpEngineTest`, in `:common` `androidHostTest`) that builds `HttpClient(OkHttp)` with the same engine function as the app (`installRavelryEngine()`) and `installRavelryDefaults()` against a local server: a 302 to `/login` on a POST is not followed, and the hand-set `Cookie` header arrives. On a debug build, check by hand: login, feed and notifications; redirects (login redirect detection) and the 30 s timeouts; **image loading through Coil on OkHttp 5** (a gated image with the session cookie via `RavelrySessionCookieInterceptor`, and a redirect to the CDN), including whether Coil 3.7.0 is supported on OkHttp 5 at runtime. Status after chat-4b: images load through Coil on OkHttp 5 (CDN group icons and avatars, on a device); the gated image with the session cookie and the notification sync are **not checked**. A chat send does not double-post on a dropped connection (`retryOnConnectionFailure` is off, pinned by the test).
5. **R8 and APK**: measure the release APK size before and after the swap (this note has jar sizes only). R8 run: `:app:minifyReleaseWithR8` and `assembleRelease` passed in CI on the chat-4b PR (OkHttp ships its own consumer rules); a release build that starts and loads an image is not checked. The resolved OkHttp version is known from the metadata (5.5.1 wins over Coil's 4.12.1); confirm it in the Gradle dependency tree.

Sources read for this section (checked 2026-12-26):
- https://ktor.io/docs/client-engines.html (engine table)
- https://ktor.io/docs/client-websockets.html (plugin config; says OkHttp ping interval goes in the engine)
- The round 1 review confirmed in the 3.6.3 bytecode: `HttpClient.config {}` (shared engine, `manageEngine`), `forEachHeader` in `convertToOkHttpRequest`, `clientCache`, `supportsRequestTimeout`, and the OkHttp default config (`followRedirects(false)`, `retryOnConnectionFailure(true)`). The remaining 3.3.0-only claims are the Darwin ones.
- Ktor source at tag 3.3.0 (not 3.6.3; the project uses 3.6.3, so the files may differ): `ktor-client-core` `plugins/websocket/builders.kt`, `plugins/HttpTimeout.kt`, `ktor-client-okhttp` `OkHttpEngine.kt`, `ktor-client-darwin` `DarwinClientEngine.kt` and `internal/DarwinSession.kt`.

### What chat-4b proved (engine swap, 2026-12-26)

- The shared Android client is `HttpClient(OkHttp)`. Engine settings live in one function, `installRavelryEngine()` (`RavelryHttpClient.android.kt`), used by the app and by the test. The Gradle dependency tree resolves `okhttp` 5.5.1 (Coil's 4.12.1 is raised to it).
- `RavelryOkHttpEngineTest` (real OkHttp, local JDK HTTP server): a POST answered with 302 is not followed; a GET answered with 302 is followed once by Ktor's plugin; a hand-set `Cookie` header and the `User-Agent` arrive. Checked that it fails when `followRedirects(true)` and `followSslRedirects(true)` are set in the engine function.
- **`retryOnConnectionFailure`:** with OkHttp's default (on), a POST on a dropped pooled connection was sent again and the second attempt succeeded without the caller knowing (the test saw 3 POSTs for 2 calls). The function now turns it off, and the test pins that: the dropped POST fails and is not repeated. The old `Android` engine (`HttpURLConnection`, backed by the platform's bundled OkHttp copy) very likely also retried a POST; this was **not verified** (it cannot run on the JVM here), so the risk may not be new. Turning retry off is the safe setting for POST. It is client-wide, so GETs also lose OkHttp's silent retry on a connection the server closed while idle. The engine function therefore installs Ktor `HttpRequestRetry`: one more try for GET only, after an `IOException` that is not a timeout, never after a status code and never for POST, PUT or DELETE. It sits in the Android engine function, not in `installRavelryDefaults()`: the iOS Darwin engine does not take this OkHttp setting, and common `MockEngine` tests would see retries.
- Not covered by this test: Coil on OkHttp 5 and the real server. The device check covers those (see the PR).

### What chat-4c proved (live updates, 2026-12-27)

- **Code.** `KtorChatLiveClient` (`chat/ChatLiveClient.kt`) opens `wss://websocket2.ravelry.com/nchan/sub?id=chat<chatId>` (with `&last_event_id=<id>` on a reconnect) on a socket client derived from the shared one: `httpClient.config { install(WebSockets); install(HttpTimeout) }`. It sends `Sec-WebSocket-Protocol: ws+meta.nchan`, the session cookie (read for every connect) and the User-Agent that the shared client's plugin already adds. The derived client is never closed. `ChatLiveFrameParser` (`chat/ChatLiveFrame.kt`) strips the header with the site's regular expression and reads the JSON, where `options` is a JSON string. A frame that does not parse is skipped, and the log line holds its shape (length, header present, first payload character), never its text.
- **Screen.** `ChatViewModel.startLive(chatId)` and `stopLive()` are called from `ChatRoute` with a `LifecycleStartEffect`, so the socket lives only while the chat screen is open and the app is in the foreground: it closes on stop (home, lock) and on leaving the route, and opens again on start with a reconnect read. Live lines are merged into the loaded history by line id (`mergeChatMessages`), so a line the user sent (which the site echoes with the same id as the page shows) appears once. After every reconnect the page is read again and merged, so the room is right whether or not the server replays. `ChatViewModel` waits a random 5 to 10 s between tries. Before the first socket has failed the status is `Connecting` and no notice shows. A failed socket leaves the lines as they are and shows "Live updates paused" above them (`ChatLiveStatus.Paused`). After five failed tries in a row the room is read once (that read runs the expiry detection, which a socket that never opens cannot) and the waits double, up to a cap of one minute. A 401, a redirect to the login page, or a 200 page where a socket was expected (a followed redirect) follows the normal re-login path. A 403 is not expiry: it stops the retries and shows its own notice (`ChatLiveStatus.Refused`, "Live updates aren't available for this chat"). The refetch after a reconnect keeps the lines on screen, so a line the room removed meanwhile stays until the next load (intended). The handshake is a GET, so the inherited `HttpRequestRetry` may repeat it once.
- **Quiet socket (item 2, JVM part).** `ChatLiveSocketTest` (CIO) and `ChatLiveOkHttpSocketTest` (OkHttp, the app's engine; both against a local RFC 6455 server) show that a socket with nothing on it for three times the shared socket timeout (100 ms scaled down) stays open and then delivers its frame. A control with the short timeout on the socket client itself was **not** dropped on either engine, so neither applies the socket timeout to an open WebSocket: the socket client's own infinite timeout is a safeguard, and the tests guard the behaviour but would pass without it. Dead-connection detection is the 30 s OkHttp `pingInterval` (an engine setting, so it applies to every OkHttp HTTP/2 connection and WebSocket); a missing pong ends a half-open socket. The OkHttp ping was seen ending a half-open socket on a device (the engine settings test pins the 30 s interval); the Darwin timeout (`timeoutIntervalForRequest`) is open.
- **Handshake (item 2/3, JVM part).** The same test shows the subprotocol, the cookie and the User-Agent arrive at the server. Capture items 5 and 6 (cookie-less handshake, replay on `last_event_id`) are still open: the repository does not depend on either.
- **Darwin run on a simulator (item 1, 2026-12-27).** `feat/group-chat` at 7ac5195c (chat-4c) was built for the iPhone 6.9" simulator (iOS 26.5) and signed in as the test account. In the test group's chat room: (a) the room opened with its history and no paused or offline notice (the screen draws nothing for `Off`, `Connecting` and `Live`, so this does not show that the socket opened); (b) one line, tagged "ios live check 21:31" (the tag is free text; the shown time comes from the site), was sent and showed once; (c) after the home button, 60 s by hand (not visible in the screenshots) and a return by the app icon, the room was current (history, the sent line once, no notice), and the screenshot was taken an unknown time after the return. Screenshots: `pr-assets/docs/chat-ios-socket-proof` (`ios-chat-a-open.png`, `ios-chat-b-sent.png`, `ios-chat-c-return.png`). Each run added one "has joined the chat" line to the room, so every return from the background posts a join line that the whole room sees (note for chat-6, join and leave lines).
  - **Inference from (c).** On return, `startLive` runs with `refetchOnOpen = true`, so the page is read again on `ChatLiveEvent.Open`, or after five failed tries (which leaves `Paused` showing). Screenshot (c) shows a new "FiberSocialTester has joined the chat" line and no notice. That points to `Open` having fired, meaning the 101 upgrade succeeded on Darwin. It rests on two assumptions: the join line is written by a page GET (capture item 1), and nothing else reads the page on resume. It is an inference, not a log.
  - **What this does not prove.** The simulator gate has no app log (`launch --console` is refused on a simulator) and no server that logs headers, so the handshake itself was not seen: the subprotocol `ws+meta.nchan`, the hand-set `Cookie` and the `User-Agent` on Darwin are not seen: the room loads over a plain HTTP GET, which says nothing about the socket's subprotocol, `Cookie` or `User-Agent`, and whether the socket needs the cookie at all is unknown (capture item 5). The sent line cannot tell a message that came back over the socket from one that came from a refetch after the POST, because one account sent and read it. A proof of the live path needs a second sender while the room stays open: the owner's planned 3-way live test (item 1) is where it is proven. The quiet-socket timeout on Darwin (item 2) was not tested beyond the 60 s background period, which is not a quiet foreground socket. The wording of a failed Darwin handshake (401 or login page) was not checked.
  - **Result for item 1:** undecided whether an `expect/actual` is needed. Nothing seen needs it, but the run cannot show whether it is needed: a subprotocol that was not negotiated would look the same on every screenshot. The header-level check and the live-delivery check remain open.

## Proposed design

- **Where it lives.** A "Chat" entry on the group screen, shown only if the group has a chat (how to tell is open: probably a link on the group page HTML, as the help blog describes). It opens a chat screen: message list (newest at the bottom), input field, member count.
- **Data model.** `ChatRoom(id, groupId)`, `ChatMessage(id, timestamp, authorUsername, avatarUrl?, body: PostDocument, kind: Message|Presence)`. Body parsing reuses the post parser.
- **Layers.** `ChatApi` (history fetch, send, users) + `ChatLiveClient` (Nchan WebSocket) + `ChatRepository` (merges history and live frames, dedupes by `chatMessageId`) + `ChatViewModel`.
- **Refresh.** Live only while the chat screen is open, using the same WebSocket as the site. When the screen closes, close the socket. Reconnect with the same 5 to 10 s random delay. No background polling.
- **Notifications.** Chat ships in v1.1.0 with chat-7 notifications and with moderation (owner decisions, 2026-12-27/28). See "Notifications design (chat-7)" and "Moderation design" below.
- **Privacy.** Chat text is user content. Never log it in release builds; use `AppLog.d` only for debug, and `AppLog.error` with no text. The handshake URL goes through `describeUrlForLog` and any cookie header through `describeSessionCookie` (CLAUDE.md, Logging; issue #395).
- **Rate.** The site pushes; the only polling is the 60 s user-list call. Sending has no known limit (not checked); we should not send faster than the user types.

## Risks

- **Fragility.** The protocol is the website's private client, not a documented API. The WebSocket host, channel naming, frame shape and HTML can change without notice. Mitigation: parser tests on captured fixtures, and a clear "chat unavailable" state when the socket or parse fails.
- **Terms.** Ravelry API terms about chat or scraping: not checked. The app already uses web-protocol calls for other features, but a persistent socket is new.
- **Battery and data.** A live socket only while the screen is open is cheap. Background chat is not.
- **Auth.** If the WebSocket needs a cookie or token we cannot attach from Ktor on both platforms, live updates fall back to polling a page, which the site does not offer (not checked).

## Before building: questions for the owner

1. ~~Notifications for chat lines, or none?~~ Answered (2026-12-27/28): yes, chat-7 ships in v1.1.0, with moderation. The design is in "Notifications design (chat-7)"; it has its own open decisions.
2. Read-only first, or read and send together?
3. OK to depend on the website's private WebSocket host (`websocket2.ravelry.com`)?
4. Should we ask Ravelry (support or the API group) whether they accept third-party chat clients?
5. ~~May we do the next discovery step on a device?~~ Answered: chat-1 used a headless browser instead. Only items 5 and 6 of the capture results (handshake with no cookie, `last_event_id`) need other tooling that can open the socket and set its URL.

## Capture results (chat-1)

Source: a headless Chromium run, logged in as the test account, on the test group's page and chat page, 2026-12-26 (4 runs; header values, cookies and tokens were never recorded). Only one chat line was posted: "FiberSocial QA - please ignore". Redacted samples are in the fixtures named above (the tool replaced the account's username and the chat client id with `[REDACTED]`).

1. **Chat page HTML: captured.**
   - The group page has a box `div#chat` (title "chat room") with a link `https://www.ravelry.com/chats/<chatId>` whose text is the room state (seen: "chat room is empty") and a line "last message: about 5 hours ago". The chat id (here 25058) is the number in that link. Only the empty-room text was seen; the text with users present was not.
   - The chat page is `GET /chats/<chatId>` (200, HTML). History is rendered into the page: `#talk_messages` holds one `div.chat_message#chat_message_<chatMessageId>` per entry, in time order, oldest first. A normal line is `div.message` with `span.message_title > div.name` (username), an optional `img.user_image` (avatar; the test account had none), `div.time` (local clock time such as "4:55 PM", no date) and `div.message_body.markdown` (HTML paragraphs). A join notice is `div.status_message.entry_message` with `<strong>username</strong> has joined the chat`. Message ids are numeric and increase.
   - A logged-out `GET /chats/<chatId>` redirects (302) to the login page.
   - The page calls `R.chat.initialize(<chatId>, '<client>')` in an inline script; the second argument is a per-page value (redacted by the tool). The sidebar `#chat_users` lists the users present as links to `/people/<username>`.
   - How many lines the page shows (a limit or a date cut-off) was not checked: the room had only a few lines.
2. **Pushed frame: captured.** The own line came back as a frame on `wss://websocket2.ravelry.com/nchan/sub?id=chat<chatId>`: `id: 1798322158:0`, then `content-type: application/x-www-form-urlencoded`, a blank line, then JSON `{timestamp, chatMessageId, message, options}`. `message` is the same `div.chat_message` markup as in the page history (with `div.time`). `options` is a JSON string: `{"user_id": <number>, "message": "<html>", "messageType": 0}` (so `options` is a string, not an object). The `user_id` in it is a numeric Ravelry user id. In the capture it was not the same number as the one in the `/users` response (item 4), and which account each number belongs to was not checked. The fixtures use invented placeholder ids (1000001, 1000002). The `timestamp` was the sender's echoed `message_ts` string. The join notice for the sender (message 17076843) came with the page and was not seen as a frame (the browser had not yet subscribed).
3. **`/talk`: captured (from the capture log only; there is no fixture for it).** `POST https://www.ravelry.com/chats/<chatId>/talk`, form fields `message`, `message_ts`, `authenticity_token` and one more field `_` (redacted by the tool; its purpose is not known). `message_ts` was `0-Sat Dec 26 2026 21:55:57 GMT+0000 (Coordinated Universal Time)`, as the JS reading predicted. Request header names: accept, content-type, cookie, origin, referer, user-agent, x-prototype-version, x-requested-with (and sec-ch-ua*). Response: 200, a body of one space, content type not recorded as a value; the line arrived as the frame in item 2, not in the response. Whether the server rejects a request without `authenticity_token` was **not checked** (the browser always sent it). Whether an `x-requested-with` or `x-prototype-version` header is needed was not checked.
4. **`/users`: captured.** `GET /chats/<chatId>/users?compare=<ids>` returns a JavaScript snippet, not JSON or HTML: `R.chat.setActiveUsers([<userIds>]);` then `Element.update("chat_users", "<ul><li><a href=\".../people/<username>\">name</a></li></ul>");`. The page called it with an empty `compare` at 60 s and with `compare=<userId>` at 120 s (the 60 s poll; a join/leave frame was not seen). A client has to parse the id list and the HTML out of the script text, or take the list from the page's `#chat_users`.
5. **Does the WebSocket handshake need the session cookie? Not checked.** A run without `--login` is redirected (302) to the login page, so the chat page never loaded and the socket was never opened. The tool does not record the handshake's headers (URL only), and it cannot open the socket alone. The subscribe URL has no token. Still open for chat-4.
6. **Does Nchan replay its buffer? Partly checked.** A second logged-in run, a few minutes after the first line, opened the socket and received 0 frames for 20 s, although the room held that line. So a plain subscribe replays nothing, at least once the line is minutes old; the Nchan buffer length is not known. Subscribing with `last_event_id` was **not checked** (the tool cannot set the URL).
7. **Where a line's time comes from: captured.** Three sources, none a full date and zone in the page:
   - the page and the frame carry `div.time` as a clock time 5 hours behind UTC (UTC-5; the capture browser ran in UTC and the line showed "4:55 PM" for 21:55 UTC); the account's time-zone setting is the likely source, not checked; there is no date;
   - the Nchan frame id `id: <seconds>:<tag>` is Unix time in seconds (1798322158 is 2026-12-26 21:55:58 UTC, one second after the client's `message_ts`) followed by a tag. This is the only full time seen, but only for live frames;
   - the frame's `timestamp` is the sender's own string (item 2), not usable.
   History lines have only the clock time. A date for them would need the join notice or the "last message" text on the group page, which are not exact. Chat-2 can show a clock time only. It must not assume device-local time or today's date.

## Next discovery items (still open after chat-1)

- Handshake with no cookie (item 5): needs a tool that can open the socket logged out and record its handshake result.
- Subscribe with `last_event_id` (item 6) and the buffer length.
- Whether `/talk` needs `authenticity_token`, and its error responses (for example a line over a length limit or a non-member).
- The group page's chat box text with users present; the history length limit; avatars, images and mentions inside lines.
- Where the history `div.time` zone comes from: the Ravelry account's time-zone setting is the guess (not the device zone); not checked.
- How a line older than today renders: still a bare clock time, or with a date; not checked. Chat-2 must not assume device-local time or today's date.
- Which account the frame's `options.user_id` and the `/users` id list belong to (the two numbers differed in the capture); needed for chat-4 to find the user's own lines.
- The login-less state of the Nchan channel (is the channel id the only secret).
- What a stale chat id, a non-member or a chat-less group returns for `GET /chats/<chatId>`: not checked. The transport treats any redirect to a path outside `/chats/` as session expiry (`SessionExpiredException`), so a redirect to the group page or the home page would log the user out. Chat-3 must check this before a UI depends on it.
- Avatars: the `img.user_image` selector was never captured (the test account had no avatar), so the parser reads none and `ChatMessage.avatarUrl` is always null until a capture shows one.

Note for chat-3 callers: `ChatUnavailableException` is not a `RavelryException` (that class is sealed). Catch it next to `RavelryException` when loading history.

## Moderation design

Status: design only, 2026-12-28. No new capture, no Ravelry request. Sources: the code on `feat/group-chat`, the open chat-6 PR (#807), the chat-1 fixtures and the sections above. Both stores expect report and block for user content (Apple guideline 1.2, Play's user-generated-content policy); the app already has both for posts and messages (#409, #410, #748, #750).

### 1. Block

**What exists (code).**
- `BlockedUsersStore` (`moderation/BlockedUsersStore.kt`) is a local list of usernames, one list per account. Ravelry has no block API, so the list is only on the device. `blockedUsernames` is a `StateFlow`, so a block hides content at once (Apple asks for that, see the KDoc).
- The one compare rule is `Set<Username>.containsUsername` (`BlockedUsersStore.kt:84`): case-insensitive, and a null name is never blocked.
- Filtering happens in the screen layer, not in the view models: `filterBlocked` (feed cards, `FeedList.kt:67`), `filterBlockedPosts` (topic replies, `TopicDetailScreen.kt:553`), `filterBlockedThreads` (conversations, `FeedScreen.kt:971`). Each route collects the flow with `collectBlockedUsernames(store)` (`routes/RouteSupport.kt:20`). Each filter removes the item: no "hidden" placeholder.
- The background sync reads the list too and drops a blocked author's notifications (`GroupPostNotifications.kt:193`, `NotificationSyncRunner.kt:350`).

**What chat has today.** `FeedScreen` has `blockedUsersStore`, but the `ChatRoute` call (`FeedScreen.kt:886`) does not pass it, and `ChatViewModel` is built with `(apiClient, scope)` only (`app/FeedScreenModels.kt:115`). So the list is available one level above the chat route and nothing in chat uses it.

**Design.**
- Follow the existing rule: filter in the route, not in `ChatViewModel`. `ChatRoute` takes `blockedUsersStore`, collects it with `collectBlockedUsernames`, and `ChatScreen` filters before it builds its rows.
- A new `filterBlockedChatMessages(messages, blocked)` next to the other filters removes every `ChatMessage` whose `authorUsername` is blocked. It runs **before** `groupChatRows` (#807), so a run of join notices is counted without the blocked user's notices, and a blocked user's line between two runs does not split them.
- **Member lines:** removed. **Join and leave notices:** removed too. The parser sets `authorUsername` for a notice (the `<strong>` name, `ChatMessage.kt` KDoc, `ChatPageFixture.kt:35-69`), so the same filter covers them. **"N here now" and its sheet (#807):** the blocked names are removed from the list and from the count. This is a choice, not a store rule (inference: Apple asks for the blocked user's *content* to go; a name in a presence list is not clearly content). It keeps the screen consistent: no name of a blocked user shows anywhere in the room. The owner can veto it in review.
- **Look of a hidden line:** gone, with no "hidden line" row. This is what the feed, the topic and the messages do; a placeholder would show that the blocked user is talking.
- **Not hidden:** a line of another member that names the blocked user (`@name` in the text). The forum does the same. A line with no name in its markup (`authorUsername` null) is never hidden.
- **Scroll and chip (#807):** a new line of a blocked user must not raise the "New messages" chip and must not move the list. The chip logic counts rows after the filter.
- **Names.** The fixtures show the username in `div.name` and in the notice's `<strong>` (the capture tool redacted the account's *username* in both places, `ChatPageFixture.kt`). So the chat name and the store's name are the same kind of value. A display name in place of the username was not seen; if a later capture shows one, the filter needs the username from the profile link instead.
- **Block from chat.** The author of a line is a `UsernameLink` to the profile (#807), and the profile has Block/Unblock (`profile/UserProfileScreen.kt`, #410). That is a working path today. Step chat-8b adds a direct "Block @name" action on the line (see Report), so the user does not have to leave the room.

### 2. Report

**Does the site offer report, flag or delete for a chat line? Not in what we captured.**
- **Markup (proven for what was captured).** A history line is `div.chat_message > div.message` with `span.message_title > div.name`, `div.time` and `div.message_body.markdown` (`ChatPageFixture.kt:35-69`). A live line has the same markup (`ChatLiveFixture.kt`, the `message` field of `CHAT_NCHAN_FRAME`). Neither has a link, a button or an `onclick`. The only actions on the page are "Send message" (`onclick="R.chat.talk(25058, ...)"`, `ChatPageFixture.kt:76`) and the profile links of `#chat_users`.
- **Script (proven for `R.chat` in `ravelry_2612240949.js`).** The requests the chat script makes are `GET /chats/<id>/users`, `GET /chats/<id>/leave_onunload`, `POST /chats/<id>/talk` (chat-6 re-read, "What chat-6 found", item 1) and `GET /chats/<id>/chat_users` ("How chat works"). No flag, report, delete or moderate request is in it.
- **Not proven.** The capture is the test account's own line, seen by an ordinary member. A group moderator or admin, or a line of another member, may render more controls, and a moderator-only script may exist outside `R.chat` (the page's inline scripts were read only for `R.chat.initialize`). **Needs a capture:** the test group's chat page, logged in as the group's admin or a moderator, with at least one line from another account in the log; record each `div.chat_message` markup and every request or `onclick` that a line control calls. Do not press any control.

**What the app can offer (no site action needed).** The same three routes as the private-message report (`messages/ReportMessageDialog.kt`), which has no Ravelry form either:
1. **"Report to Ravelry on the web":** Ravelry's public "report a violation of the community guidelines" contact form (`RAVELRY_REPORT_VIOLATION_URL`, `moderation/ReportFallbacks.kt:18`). It works signed out and needs no scrape.
2. **"Report to app developer":** a pre-addressed email draft, as `reportMessageEmailUri` (`moderation/DeveloperContact.kt:67`). A new `reportChatLineEmailUri` holds the group name, the chat page link (`https://www.ravelry.com/chats/<chatId>`), the line id, the author and the clock time as shown. Like the message draft, it leaves the line's text out; the user adds what they want. The user sends it themselves (the About screen's "nothing is sent to the developer" stays true).
3. **"Also block this user":** the same check box as `ALSO_BLOCK_SENDER_LABEL` in the message dialog, using the local block list.
- A report to the group's moderators (for example a private message to them) is possible later but needs the moderator list, which the app does not read. Not proposed for v1.1.0.

**What the stores need at minimum** (from the guideline wording as the project used it for #409/#410 and `docs/store-declarations.md` on `main`; the store pages were not read again in this step, so read them again before submission):
- **Apple 1.2** (apps with user-generated content): a way to filter objectionable material, a way to report offensive content with a timely response, a way to block abusive users, and published contact information.
- **Play user-generated-content policy:** an in-app way to report objectionable content and users, a way to block users, and terms the user accepts (the app has the Terms of Use gate).
- **Inference:** the three routes above plus the block meet the same bar the app already passes for private messages, which also have no Ravelry report form. The gap is the same as for messages: the developer cannot remove a line, only forward a report and offer the block. The "timely response" duty falls on the developer's inbox.
- `docs/store-declarations.md` (on `main`, not yet on this branch) has the row "In-app group chat: not shipped ... When it ships, this row, the content-rating answers and the child-safety page need a full re-check". That re-check is step chat-8c.

### 3. Own lines

- **Delete own line: not offered, as far as captured.** The own line in the capture has no control (`ChatPageFixture.kt:35-69`), and `R.chat` has no delete request (above). So the app cannot offer delete, and the "send" box should not suggest that a line can be taken back.
- **Not proven** for moderators and admins (same capture as in Report). If a capture shows a delete for moderators only, it is a moderator feature, not a store requirement; a later step.
- **Inference:** chat lines are permanent for an ordinary member. The send confirmation needs no new text, but the step chat-8b help text for Report says that the app cannot remove a line.

## Notifications design (chat-7)

Status: design only, 2026-12-28. Facts come from the code and the sections above; every live behaviour that is not proven is marked.

### 4. The core problem: a source that posts nothing

A chat page GET can post a "has joined the chat" line ("What chat-6 found", item 1: the read after the socket closed and 60 s passed posted one; the reads while the user was in the room did not). A background poll of the chat page would post a join line into the room on every poll. The candidates:

| Source | Posts a line? | What it gives | Cost | Evidence |
| --- | --- | --- | --- | --- |
| Chat page `GET /chats/<id>` | **Yes**, when the server does not count the reader as in the room | full history (text, names, clock times) | 1 HTML page per room per poll | chat-6, item 1 (iOS screenshots; inference from them, no log) |
| Socket subscribe, plain | **Unproven** ("What chat-6 found", "Unproven: whether a socket subscribe can also post a join line") | nothing in the background: a plain subscribe replays nothing (capture item 6) | 1 TLS + WebSocket handshake per room | capture item 6 |
| Socket subscribe with `last_event_id` | **Unproven** (same) | the lines after the id, with text, **if** Nchan replays (unproven, pre-release check (b)); the buffer length is not known | 1 handshake + a few seconds open per room per poll | chat-6 risk list; `RavelryEndpoints.chatSocket` |
| `GET /chats/<id>/users?compare=` | **No line** seen: the site calls it every 60 s while a user is in the room. Whether a call from *outside* the room adds the user back (and so posts a join line later) is **not known** | presence only (ids, names); no lines | small script answer | capture item 4, `ChatLiveFixture.kt` (`CHAT_USERS_RESPONSE`) |
| `GET /chats/<id>/chat_users` | not known (never captured) | presence only ("who is here" dialog) | small | "How chat works" |
| `GET /chats/<id>/leave_onunload` | writes a leave (by its name; inference) | nothing | small | "How chat works" |
| **Group page chat box** `div#chat` on `GET /groups/<permalink>` | **No line, by inference**: it is the group page, not a `/chats/` page, and the background sync's new-event leg has read group pages for every sync since before chat existed in the app. Not proven by a watched room | the room state text (seen only: "chat room is empty") and **"last message: about 5 hours ago"** (relative, coarse) | **0 extra requests** for a group whose page the new-event leg already reads (`NotificationSyncRunner.kt:176-182` → `getGroupEvents` → `EventsApi.getGroupPage`, `RavelryEndpoints.groupPage`), else 1 HTML page per room per poll | `GROUP_PAGE_CHAT_BOX_HTML`, `ChatPageFixture.kt:11-26`; `GroupPageInfo` today keeps only `chatId` |
| Ravelry JSON API | n/a | no chat endpoint | n/a | "What we looked at" |

No other chat endpoint is in `R.chat`. Mentions or line text are only in the chat page (posts a line) and the socket (unproven both ways). The chat box gives activity, not content.

### 5. Platform limits (code, plus platform facts not re-read here)

- **Android.** `EventSyncWorker.schedulePeriodic` (`app/.../notifications/EventSyncWorker.kt:106-120`) enqueues one `PeriodicWorkRequest` with a `CONNECTED` network constraint, every 1, 6 or 24 hours from `PollCadence.pollIntervalHours()` (`NotificationState.kt:97`; default "A few times a day" = 6 h). WorkManager's minimum period is 15 minutes and Doze can defer a run (platform facts, not re-read in this step). One sync = `runNotificationSync` (`NotificationSyncExecution.kt:63`) with a fresh HTTP client that it closes at the end, so no socket outlives a sync.
- **iOS.** `BGAppRefreshTaskRequest` with `earliestBeginDate` = the same cadence hours (`composeApp/iosMain/.../NotificationSync.kt:188-189`). It is a floor; the OS decides when, from usage. A foreground activation syncs too, at most once per 15 minutes (`ForegroundSyncThrottle.kt`, `DEFAULT_FOREGROUND_SYNC_INTERVAL`). The run time of a refresh task is short (Apple says about 30 s; not re-read here).
- **A socket in the background.** iOS: no. The app is suspended; there is no background mode for a third-party socket of this kind, and the app has no push server ("there is no FiberSocial server in between", `legal/privacy-policy.html`, "How the app talks to Ravelry"). Android: only from a foreground service, which needs a visible, persistent notification, a `FOREGROUND_SERVICE` permission with a service type in the manifest (none today), and a foreground-service declaration in Play Console. Which service type Play accepts for a chat socket was **not checked** (candidates: `remoteMessaging`, `specialUse`; read Play's foreground-service page before choosing).
- **Server push** (FCM/APNs) needs a server that holds the user's Ravelry session. That breaks the privacy policy's "no FiberSocial server" statement. Ruled out.

### 6. Options

| | A. Chat activity from the group page box (recommended) | B. Catch-up over the socket in the background sync | C. Android foreground service while a room is followed |
| --- | --- | --- | --- |
| What the user gets | "New messages in <group> chat" for a room the user follows, no names and no text, at most once per room per sync, at the sync cadence (Android hourly at best with the current choices; iOS when the OS runs it). Tap opens the chat screen. | The lines missed since the last sync, with text: a mention ("@you"), or every line, for a followed room. Same cadence as A. | Lines in real time with text, while the room is followed. Android only. |
| Requests per hour (hourly cadence, 1 room) | 0 extra if new-event notifications read that group's page; else 1 group page GET | 1 socket handshake + a few seconds open (+ 1 handshake each reconnect) | 1 socket open all the time + `/users` every 60 s (60 per hour) if it must keep the user "in the room" |
| Battery | none beyond the existing sync | small: a short socket per room per sync | high: a socket and a 60 s timer all day; a persistent notification |
| Store policy | no new permission; a privacy line (item 7) | no new permission; line text in a notification needs a privacy paragraph and a store-declarations row | foreground-service type and Play declaration (type not checked); a persistent notification; iOS cannot match |
| iOS / Android parity | same on both | same on both (if replay works; the Darwin socket is already in use) | none |
| Risk of join lines | none by inference (group page, not `/chats/`); live check 1 below | **high if a subscribe posts a join line**: one join line per room per sync, seen by the whole room. Useless if Nchan does not replay | high: a join line on every reconnect (network change, Doze), and the user shows in "here now" all day while not reading, which misleads the room |
| Main weakness | coarse: no content, no mentions; "about N hours" is approximate; join lines may count as "last message" (unknown, check 2) | two unproven server behaviours | Android only, battery, policy, false presence |

**Recommendation: A for v1.1.0.** It is the only design that has the same behaviour on both platforms, needs no unproven socket behaviour, posts nothing by the best evidence we have, and costs nothing beyond the existing sync for most groups. It gives the user "something happened in a room I follow" with the same delay as the other notification kinds. B is the upgrade path for mentions, and is built only if the live checks show a subscribe never posts a join line and Nchan replays after `last_event_id`. C is not recommended.

**How A decides "new".** The sync parses "last message: <text> ago" into an approximate time (`now - <text>`; the wording ladder is Rails-like "less than a minute", "N minutes", "about N hours", "N days": inference from one sample, check 3). It notifies when that time is later than the last activity it recorded for the room by more than the text's own resolution, and later than the user's last visit to that room (recorded when the chat screen closes), so the user's own lines and visits do not notify. The first sync after a follow records a baseline and posts nothing (the same "re-seeds silently" rule as the other kinds, `NotificationSettings` KDoc in `NotificationState.kt`).

**Live checks before building A** (owner's 3-way test; a browser on the group page is enough, no extra tooling):
1. Reload the group page from one account while a second account watches the room: does a join line appear? (Expected: no.)
2. After a join line only (no member line), does the group page's "last message" change? If yes, A must not count it, and A cannot tell the two apart from the box alone (then A needs a "joins only" caveat in the notification text, or B).
3. Record the chat box text with users in the room, and "last message" at several ages (under a minute, minutes, about an hour, hours, a day or more).

**Live checks before B** (in addition): pre-release checks (a) and (b) of "What chat-6 found", done as a background-style subscribe: subscribe with `last_event_id` after 10+ minutes away with no page read, record whether a join line appears and whether the missed lines are replayed; and what the server answers to an id it no longer has.

### 7. Settings and privacy

- **Settings.** A new per-kind switch `chatActivityEnabled` in `NotificationSettings`, a defaulted field (default on) that, like `groupPostsEnabled`, is only a master switch: it notifies about nothing by itself. The real opt-in is **per room**: a new `FollowedChatsStore` (like `SubscribedGroupsStore`, `NotificationState.kt:237`, starts empty), set by a bell on the chat screen's top bar. Per-room opt-in is recommended because a busy room would otherwise notify every sync. Owner decision: per-room opt-in (recommended) or all rooms of the user's groups.
- **Block list.** A shows no author, so the block list cannot filter it: a room whose only new lines come from a blocked user still notifies. State this in the settings help text, or accept it. B must drop lines of blocked authors before it notifies (as `GroupPostNotifications.kt:193` does).
- **Privacy, A.** The notification holds the group name only, no user content. The sync reads a page it already reads. New local data: per followed room, the chat id, the last activity time seen and the last visit time. Needed: one sentence in the privacy policy ("If chat notifications are on, the app reads the chat box on your group's page in the background and stores, per room you follow, when it last saw activity"), and rows in `docs/store-declarations.md` (Notifications table, and "What's stored"). Inference: no Data safety or App privacy change, because nothing leaves the device and no new host is contacted.
- **Privacy, B.** Line text in a notification is new user content on the lock screen. The owner's 2026-12-27 decision covers message previews in message notifications; whether chat text may show the same way is a **new owner decision**. If yes: a privacy paragraph like the one for messages (the phone's settings decide the lock screen) and a store-declarations row.
- The chat feature itself (not only its notifications) needs the store-declarations re-check named in Report: the "In-app group chat" row, the content-rating answers (users interact and share content) and the child-safety page.

## Proposed step PRs into `feat/group-chat`

- **chat-1. Capture and fixtures** (docs + test fixtures only): the items above; update this note with facts.
  Gate: **settled for chat-2**: history comes from the chat page HTML (`GET /chats/<chatId>`; chat id from the link in the group page's `div#chat`), so chat-2 may start. Chat-4 still waits on the handshake-cookie answer (item 5, not checked) and on the engine decision (chat-4a).
- **chat-2. Read-only history**: `RavelryEndpoints` entries, `ChatApi.history`, parser into `ChatMessage` (reusing the flattener), MockEngine tests. No UI.
- **chat-3. Chat screen, history only**: group-screen entry shown when the group has chat, list UI, loading and error states, Android and iOS.
- **chat-4a. Engine decision** (see Fit with the app), then **chat-4. Live updates**: add the WebSocket dependency, `ChatLiveClient`, merge and dedupe, reconnect, close on leave. iOS check.
- **chat-5. Sending**: `ChatApi.send`, input field, own-line echo via `message_ts`, errors.
- **chat-6. Presence and polish**: who is here, join/leave lines, paused/scroll behaviour, accessibility (#807).

Moderation (before chat-7; both stores expect it, see "Moderation design"):
- **chat-8a. Block in chat.** `ChatRoute` takes `blockedUsersStore`; `filterBlockedChatMessages` removes a blocked author's lines and notices before `groupChatRows`; the "here now" names and count drop blocked names; a blocked user's line raises no chip. Common tests for the filter and the rows. Needs #807 merged. **Owner:** may veto hiding blocked names from "here now" (default: hide).
- **chat-8b. Line actions and report.** A long-press menu on a member's line: "Report" (dialog with "Report to Ravelry on the web", "Report to app developer" with a new `reportChatLineEmailUri`, and "Also block this user") and "Block @name" (the existing confirm dialog). Not on the user's own lines or on notices. Tests for the mailto builder; Compose tests for the menu. **Owner:** confirm the draft's fields (no line text, as for messages).
- **chat-8c. Store and policy re-check (docs).** After `main` is merged into `feat/group-chat` (`docs/store-declarations.md` exists only on `main`, and `legal/` on `main` is newer): `docs/store-declarations.md` ("In-app group chat" row, safeguards, content rating notes), the privacy policy (chat: what the app reads and sends, that lines cannot be deleted, local block list) and `legal/child-safety-standards.html`. **Owner:** the content-rating and UGC answers in Play Console and App Store Connect.
- **Capture (any time, not a gate for 8a/8b):** the chat page as the group's admin or a moderator with another account's line in it, for moderator-only controls (see "Report").

Notifications (chat-7, design A, see "Notifications design (chat-7)"):
- **chat-7a. Live checks (owner's 3-way test).** Checks 1 to 3 of "Live checks before building A". Gate for chat-7b. **Owner:** runs them; then confirms A (recommended) or asks for B.
- **chat-7b. Chat box parser.** `GroupPageInfo` gains the chat box's state text and "last message" text; a pure parser from text to an approximate age, with fixtures from the check 3 capture. No UI, no notification.
- **chat-7c. Follow a room.** `FollowedChatsStore` (per account, cleared with the account data), the bell on the chat screen, the `chatActivityEnabled` switch in Settings, and recording the last visit per room. **Owner:** per-room opt-in (recommended) or all rooms.
- **chat-7d. Notification leg.** A chat leg in `NotificationSyncRunner` that reuses the group pages of the event leg (and reads the page of a followed room's group only when the event leg did not), the "new" rule from section 6, the notifier on Android and iOS, and the deep link to the chat screen. MockEngine tests for the leg.
- **chat-7e. Privacy and declarations (docs).** The privacy sentence and the store-declarations rows of section 7, A. Can merge with chat-8c if both are open at once.
- **chat-7f (later, only if the B checks pass).** Mention or line notifications over a short background socket with `last_event_id`. **Owner:** whether chat text may show in a notification.

Each step is one PR, reviewed through GitHub into `feat/group-chat`.
