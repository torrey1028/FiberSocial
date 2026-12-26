# Group chat: discovery and design note

Status: discovery only (epic #754, step 1). No app code. Date: 2026-12-26.

Every claim about Ravelry names its source. "Not checked" means we did not see it.

## What we looked at

| Source | Result |
| --- | --- |
| Ravelry API reference (`docs/api/RavelryApiDocumentation.html`, copy of https://www.ravelry.com/api) | No chat endpoint. The only "chat" text is the `no_chat` topic flag ("does not accept replies to individual posts"), which is unrelated. |
| Site JS, public, no login: `https://style-cdn.ravelrycache.com/javascripts/ravelry_2612240949.js` | Contains the whole chat client: `R.chat`, `R.chatListener`, `R.pushstream`. This is the main evidence. |
| Site JS: `https://style-cdn.ravelrycache.com/javascripts/base11_2604101327.js` | Contains the `NchanSubscriber` client library (Nchan WebSocket/long-poll/EventSource client). |
| Ravelry help search for "Chat": https://www.ravelry.com/help/search?query=Chat (public) | Blog tips "Group Chat" and "Ravelry Chat and Some Related Notes" (2013 to 2015). |
| The test group's chat page, logged in | **Not checked.** The test phone was on its lock screen and we have no unlock method, so the debug app could not be opened. We did not try to get past the lock. The chat page HTML, the history markup and a live message were never captured. |
| Ravelry API terms of use, wording about chat | Not checked. |

Everything below about transport and endpoints comes from reading the JS. It is a description of the site's client code, not of captured traffic.

## How chat works (from the site's JS)

**No JSON API.** Chat exists only as a website feature. The OAuth Bearer API cannot read or send chat.

**Page.** The room belongs to a chat id (`R.chat.initialize(chatId, client)`). The page has DOM ids `talk_messages` (the log), `chat_message` (the input textarea), `chat_sidebar`, `chat_title`, and status blocks `connecting`, `errors`, `interactive`, `paused`. The page URL is **not checked**. The help blog says the entrance is a box on the group page below "leave group" and "invite a friend", only for members, and that an administrator turns chat on in the group's edit page (help search result above; the chat is off by default per the blog).

**Receiving (push, not polling).**
- `R.chatListener.listen(chatId)` subscribes to the Nchan channel `chat<chatId>`.
- `R.pushstream.nchanClient` builds `https://websocket2.ravelry.com/nchan/sub?id=<channel>` and uses an `NchanSubscriber` with `subscriber: 'websocket'`.
- On disconnect it reconnects after a random 5000 to 9999 ms (`reconnectDelay`).
- Each frame is JSON `{timestamp, chatMessageId, message, options}`. `message` is an HTML fragment that the page inserts at the bottom of `talk_messages`; `options.messageType == 1` means a join/leave notice (the client then refreshes the user list). `R.pushstream.safeEvalJson` also accepts a few unquoted keys (`message_type`, `forum_post_id`, `forum_marker_type`, `forum_marker_text`), which are used by other channels.
- The subscribe URL carries no token in the JS we read. Whether the server checks a cookie on the WebSocket handshake, or the channel id is the only secret, is **not checked**.

**Sending.** `R.chat.talk` posts `message` and `message_ts` to `/chats/<chatId>/talk` with Prototype's `Ajax.Request` (default method POST; Enter key sends). `message_ts` is `<userId>-<Date>` and is echoed back in the pushed frame so the sender's own input clears. Auth is therefore the website session cookie; whether a CSRF token header is needed is **not checked** (the site's Ajax layer may add it).

**Other endpoints in the same file.**
- `GET /chats/<chatId>/users?compare=<ids>`: who is in the room. The page polls it every 60 s while connected, and on every join/leave frame. The response format is not checked (the call is an Ajax request, so likely a script/HTML update).
- `GET /chats/<chatId>/leave_onunload`: sent when the page unloads (presence).
- `GET /chats/<chatId>/chat_users`: the "who is here" dialog.

**Presence and focus.** The page marks the user "away" 10 s after the window loses focus and "paused" (stops auto-scrolling) at the same time. The client keeps at most 1000 messages in the DOM.

**History on load.** Not checked. The JS has no history request, so the initial log is probably rendered into the page HTML, and Nchan may also replay its buffer on subscribe. Both are open.

**Message shape.** Known from JS: an id (`chatMessageId`), a server timestamp, and an HTML fragment (`message`). Author, mentions, emoji, images, edits and deletes live inside the HTML or are absent; none was inspected. The blog says most forum formatting commands work in chat (bold, italics, strikeout, small), but not "definitions".

**Who can read and post.** Members only: non-members do not see the chat link (help blog). There is no one-on-one chat (help blog). Per-group settings beyond on/off are not checked.

## Fit with the app

- This is the **web-protocol path**, not the JSON API. A `ChatApi` would sit in a new `chat/` package behind the `RavelryApiClient` facade; paths go in `RavelryEndpoints` (website entries are full URLs); the HTTP calls use `RavelryWebTransport` (session cookie). See skill `add-ravelry-endpoint`.
- The one plain-text flattener rule (skill `feed-rendering`) applies: chat HTML goes through the existing post parser/flattener. No second flattener.
- The project has Ktor 3.6.3 but **no `ktor-client-websockets` dependency**. A WebSocket needs it added, with an engine that supports WebSockets on both targets (OkHttp/CIO on Android, Darwin on iOS). The WebSocket handshake also has to carry the session cookie if the server needs it (open question).
- iOS parity: same shared Kotlin code if the WebSocket plugin works on Darwin (to be proven in the live-updates step).

## Proposed design

- **Where it lives.** A "Chat" entry on the group screen, shown only if the group has a chat (how to tell is open: probably a link on the group page HTML, as the help blog describes). It opens a chat screen: message list (newest at the bottom), input field, member count.
- **Data model.** `ChatRoom(id, groupId)`, `ChatMessage(id, timestamp, authorUsername, avatarUrl?, body: PostDocument, kind: Message|Presence)`. Body parsing reuses the post parser.
- **Layers.** `ChatApi` (history fetch, send, users) + `ChatLiveClient` (Nchan WebSocket) + `ChatRepository` (merges history and live frames, dedupes by `chatMessageId`) + `ChatViewModel`.
- **Refresh.** Live only while the chat screen is open, using the same WebSocket as the site. When the screen closes, close the socket. Reconnect with the same 5 to 10 s random delay. No background polling.
- **Notifications.** None in the first version (see questions).
- **Privacy.** Chat text is user content. Never log it in release builds; use `AppLog.d` only for debug, and `AppLog.error` with no text.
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
5. May the phone be unlocked for the next discovery step? It needs the test account logged in on the debug app and the chat page captured with `webview-html`.

## Next discovery items (before step 2)

Capture, with the test account in the test group, only test lines marked "FiberSocial QA – please ignore": the chat page HTML (history markup, how the group page shows the chat link), one pushed frame, the `/talk` request and response shape (headers needed), the `/users` response, and whether the WebSocket handshake needs a cookie. Store only redacted fixtures.

## Proposed step PRs into `feat/group-chat`

1. **Capture and fixtures** (docs + test fixtures only): the items above; update this note with facts.
2. **Read-only history**: `RavelryEndpoints` entries, `ChatApi.history`, parser into `ChatMessage` (reusing the flattener), MockEngine tests. No UI.
3. **Chat screen, history only**: group-screen entry shown when the group has chat, list UI, loading and error states, Android and iOS.
4. **Live updates**: add the WebSocket dependency, `ChatLiveClient`, merge and dedupe, reconnect, close on leave. iOS check.
5. **Sending**: `ChatApi.send`, input field, own-line echo via `message_ts`, errors.
6. **Presence and polish**: who is here, join/leave lines, paused/scroll behaviour, accessibility.
7. **Notifications** (only if the owner says yes).

Each step is one PR, reviewed through GitHub into `feat/group-chat`.
