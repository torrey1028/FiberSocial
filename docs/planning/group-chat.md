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
| The test group's chat page, logged in | **Not checked.** Not captured on a device yet: the chat page HTML, the history markup and a live message were never captured. |
| Ravelry API terms of use, wording about chat | Not checked. |

Everything below about transport and endpoints comes from reading the JS. It is a description of the site's client code, not of captured traffic.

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

**History on load.** Not checked. The JS has no history request, so the initial log is probably rendered into the page HTML, and Nchan may also replay its buffer on subscribe. Both are open.

**Message shape.** Known from JS: an id (`chatMessageId`), a `timestamp` field (for own lines the echoed `message_ts`, see Sending), and an HTML fragment (`message`). Author, mentions, emoji, images, edits and deletes live inside the HTML or are absent; none was inspected. The blog says most forum formatting commands work in chat (bold, italics, strikeout, small), but not "definitions".

**Who can read and post.** Members only: non-members do not see the chat link (help blog). There is no one-on-one chat (help blog). Per-group settings beyond on/off are not checked.

## Fit with the app

- This is the **web-protocol path**, not the JSON API. A `ChatApi` would sit in a new `chat/` package behind the `RavelryApiClient` facade; paths go in `RavelryEndpoints` (website entries are full URLs); the HTTP calls use `RavelryWebTransport` (session cookie). See skill `add-ravelry-endpoint`.
- The one plain-text flattener rule (skill `feed-rendering`) applies: chat HTML goes through the existing post parser/flattener. No second flattener.
- The project has Ktor 3.6.3 but **no `ktor-client-websockets` dependency**. A WebSocket needs it added, with an engine that supports WebSockets on both targets (OkHttp/CIO on Android, Darwin on iOS). The WebSocket handshake also has to carry the session cookie if the server needs it. `RavelryWebTransport.sessionCookie()` reads the cookie from `TokenStorage` and the transport sets it as a header (no cookie jar), so adding it to a handshake is a known mechanism; the open question is only whether the server checks it.
- **Engine decision (own step, chat-4a).** The shared client is `HttpClient(Android)` (`RavelryHttpClient.android.kt:6`), and Ktor's Android engine has no WebSocket support. Before the live-updates step, decide: swap the shared engine (touches every call) or add a second client for the socket. This is its own decision and PR, not a mid-PR surprise.
- iOS parity: same shared Kotlin code if the WebSocket plugin works on Darwin (to be proven in the live-updates step).

## Proposed design

- **Where it lives.** A "Chat" entry on the group screen, shown only if the group has a chat (how to tell is open: probably a link on the group page HTML, as the help blog describes). It opens a chat screen: message list (newest at the bottom), input field, member count.
- **Data model.** `ChatRoom(id, groupId)`, `ChatMessage(id, timestamp, authorUsername, avatarUrl?, body: PostDocument, kind: Message|Presence)`. Body parsing reuses the post parser.
- **Layers.** `ChatApi` (history fetch, send, users) + `ChatLiveClient` (Nchan WebSocket) + `ChatRepository` (merges history and live frames, dedupes by `chatMessageId`) + `ChatViewModel`.
- **Refresh.** Live only while the chat screen is open, using the same WebSocket as the site. When the screen closes, close the socket. Reconnect with the same 5 to 10 s random delay. No background polling.
- **Notifications.** None in the first version (see questions).
- **Privacy.** Chat text is user content. Never log it in release builds; use `AppLog.d` only for debug, and `AppLog.error` with no text. The handshake URL goes through `describeUrlForLog` and any cookie header through `describeSessionCookie` (CLAUDE.md, Logging; issue #395).
- **Rate.** The site pushes; the only polling is the 60 s user-list call. Sending has no known limit (not checked); we should not send faster than the user types.

## Risks

- **Fragility.** The protocol is the website's private client, not a documented API. The WebSocket host, channel naming, frame shape and HTML can change without notice. Mitigation: parser tests on captured fixtures, and a clear "chat unavailable" state when the socket or parse fails.
- **Terms.** Ravelry API terms about chat or scraping: not checked. The app already uses web-protocol calls for other features, but a persistent socket is new.
- **Battery and data.** A live socket only while the screen is open is cheap. Background chat is not.
- **Auth.** If the WebSocket needs a cookie or token we cannot attach from Ktor on both platforms, live updates fall back to polling a page, which the site does not offer (not checked).

## Before building: questions for the owner

1. Notifications for chat lines, or none? Anything while the app is closed needs a background connection or polling; this is costly and may be disallowed by the Ravelry terms. Suggest: none in v1.
2. Read-only first, or read and send together?
3. OK to depend on the website's private WebSocket host (`websocket2.ravelry.com`)?
4. Should we ask Ravelry (support or the API group) whether they accept third-party chat clients?
5. May we do the next discovery step on a device? It needs the test account logged in on the debug app and the WebView's page HTML captured.

## Next discovery items (before chat-2)

Capture, with the test account in the test group, only test lines marked "FiberSocial QA – please ignore": the chat page HTML (history markup, how the group page shows the chat link), one pushed frame, the `/talk` request and response shape (headers needed), the `/users` response, whether the WebSocket handshake needs a cookie, whether Nchan replays its buffer on subscribe or with `last_event_id`, and where a line's time comes from. Store only redacted fixtures.

## Proposed step PRs into `feat/group-chat`

- **chat-1. Capture and fixtures** (docs + test fixtures only): the items above; update this note with facts.
  Gate: chat-2 does not start until chat-1 has settled where history comes from; chat-4 waits on the handshake-cookie answer.
- **chat-2. Read-only history**: `RavelryEndpoints` entries, `ChatApi.history`, parser into `ChatMessage` (reusing the flattener), MockEngine tests. No UI.
- **chat-3. Chat screen, history only**: group-screen entry shown when the group has chat, list UI, loading and error states, Android and iOS.
- **chat-4a. Engine decision** (see Fit with the app), then **chat-4. Live updates**: add the WebSocket dependency, `ChatLiveClient`, merge and dedupe, reconnect, close on leave. iOS check.
- **chat-5. Sending**: `ChatApi.send`, input field, own-line echo via `message_ts`, errors.
- **chat-6. Presence and polish**: who is here, join/leave lines, paused/scroll behaviour, accessibility.
- **chat-7. Notifications** (only if the owner says yes).

Each step is one PR, reviewed through GitHub into `feat/group-chat`.
