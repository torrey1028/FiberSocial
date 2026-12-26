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

## Proposed step PRs into `feat/group-chat`

- **chat-1. Capture and fixtures** (docs + test fixtures only): the items above; update this note with facts.
  Gate: **settled for chat-2**: history comes from the chat page HTML (`GET /chats/<chatId>`; chat id from the link in the group page's `div#chat`), so chat-2 may start. Chat-4 still waits on the handshake-cookie answer (item 5, not checked) and on the engine decision (chat-4a).
- **chat-2. Read-only history**: `RavelryEndpoints` entries, `ChatApi.history`, parser into `ChatMessage` (reusing the flattener), MockEngine tests. No UI.
- **chat-3. Chat screen, history only**: group-screen entry shown when the group has chat, list UI, loading and error states, Android and iOS.
- **chat-4a. Engine decision** (see Fit with the app), then **chat-4. Live updates**: add the WebSocket dependency, `ChatLiveClient`, merge and dedupe, reconnect, close on leave. iOS check.
- **chat-5. Sending**: `ChatApi.send`, input field, own-line echo via `message_ts`, errors.
- **chat-6. Presence and polish**: who is here, join/leave lines, paused/scroll behaviour, accessibility.
- **chat-7. Notifications** (only if the owner says yes).

Each step is one PR, reviewed through GitHub into `feat/group-chat`.
