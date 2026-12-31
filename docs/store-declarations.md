# Store declarations

A snapshot of what FiberSocial declares to Google Play and the App Store, built from the code
and `legal/`. Its purpose is the store-impact check: `scripts/store_impact.sh` lists the
sections of this file to re-check when a release changes something that a declaration depends
on (see "Release flow" below). The release flow does not promote a candidate until that list is
cleared.

**What this file can and cannot say.** It records what the repository shows. The answers in
Play Console and App Store Connect are not in the repository. Anything marked **Check in Play
Console** or **Check in App Store Connect** needs a person to open the console and compare. When
you change a store answer, change the matching line here in the same release.

Last checked against the code: v1.0.2 plus `main` of 2026-12-27, and `feat/group-chat` of
2026-12-29 for the chat rows (steps chat-8c and chat-7h: chat notifications, the foreground
service, the joined-room record, the privacy text). The console answers for chat are not
checked yet: see "Chat: console steps" below. Update this line when you clear a release's
store-impact list.

## Release flow

1. A candidate's `build-rc` job runs `scripts/store_impact.sh auto <candidate tag>` and puts the
   checklist in the job summary. `auto` compares with the last final tag (the version that last
   went live).
2. Before the owner approves the `go-live` job, every item is cleared: the code and the answers
   in the consoles agree, `legal/` agrees with both, and this file is up to date. A cleared item
   with no change is fine; say so in the release issue.
3. A change in a store answer is made in the console by the owner. This file records the
   result.

## Sections

### Identity

| Fact | Value | Source |
|---|---|---|
| Android application id | `com.myhobbyislearning.fibersocial` (debug builds add `.debug`) | `app/build.gradle.kts`, CLAUDE.md |
| iOS bundle id | `com.myhobbyislearning.fibersocial` | `project.pbxproj`, CLAUDE.md |
| Developer contact | published on the policy pages | `legal/privacy-policy.html` |
| Privacy policy URL | `https://torrey1028.github.io/FiberSocial/` (the page deployed from `legal/`) | `docs/design/screenshots/store-listing.md`, `pages.yml` |
| Account needed | an existing Ravelry account; the app has no sign-up | `legal/privacy-policy.html`, store listing text |
| Affiliation statement | independent, unofficial; not affiliated with Ravelry | `legal/privacy-policy.html`, store listing text |

### Network hosts

There is no FiberSocial server and no analytics or tracking SDK. The app's own requests go to
Ravelry. Hosts named in shipped code (tests excluded):

| Host | Use | Source |
|---|---|---|
| `api.ravelry.com` | OAuth-authenticated JSON API | `net/RavelryJsonTransport.kt` |
| `websocket2.ravelry.com` | Ravelry's chat server: live lines of an open or joined chat room (Android: held by the foreground service while joined; iOS: only while the app is open), with the session cookie. Chat adds no other host | `net/RavelryEndpoints.kt` (`CHAT_SOCKET_URL`), `chat/ChatLiveClient.kt` |
| `www.ravelry.com`, `ravelry.com` | login, web-session actions the API lacks (events, forum and message forms; chat page, chat send and the chat users list), Ravelry pages in the in-app web view | `net/RavelryWebTransport.kt`, `auth/RavelryOAuthClient.kt`, `scrape/` |
| `torrey1028.github.io`, `github.com` | links to the policy pages and the source, opened in the browser | `feed/routes/SettingsRoutes.kt`, `app/App.kt` |
| `www.google.com` (Android, JVM), `maps.apple.com` (iOS) | event directions link, opened in an outside maps app or browser; the event's address goes in the link | `events/EventDetail.android.kt`, `EventDetail.jvm.kt`, `EventDetail.ios.kt` |

Dependencies and SDKs (chat): the chat epic added `ktor-client-websockets` and
`ktor-client-okhttp` (the Android engine; iOS uses `ktor-client-darwin`, the system's own networking) and
`jetbrains-lifecycle-runtime-compose`. They are libraries that run inside the app: none sends
data to a host of its own, none collects data, none is an analytics, advertising or tracking SDK
(source: `src/platform/android/gradle/libs.versions.toml`, Network hosts above). The Data safety and privacy-label
answers about third-party SDKs do not change. A store-impact list item for these dependencies is
cleared by this paragraph.

Images are the one load that is not tied to a fixed host. Post and message images load from
whatever URL the post names (`AsyncImage(model = segment.image.url)` in `feed/PostBody.kt`),
usually Ravelry's own image hosts. A poster can name any host, and that host then sees the
device's IP address and user agent. The session cookie goes only to `ravelry.com` and its
subdomains: `isRavelryHost` in `net/SessionCookieCache.kt`, used by the image request hook in
`FiberSocialApplication.kt` (Android) and `MainViewController.kt` (iOS). **Check in Play
Console** and **in App Store Connect** whether an image fetch from a host the poster chose
counts as "sharing with third parties" in the Data safety and privacy answers. The code does
not decide that.

Encryption in transit: all hosts are `https`. iOS declares `ITSAppUsesNonExemptEncryption =
false` (`Info.plist`): the app uses only the system's TLS. **Check in App Store Connect** that
the export-compliance answer is the same.

### Permissions and usage strings

Android (`AndroidManifest.xml`):

| Permission | Why | Play note |
|---|---|---|
| `INTERNET` | talk to Ravelry | none |
| `POST_NOTIFICATIONS` | message, reply, group and event notifications | runtime prompt after login |
| `SCHEDULE_EXACT_ALARM` | event reminders at the chosen time; falls back to an inexact alarm when not granted | chosen over `USE_EXACT_ALARM`, which needs a Play declaration (comment in the manifest). **Check in Play Console** that no exact-alarm declaration is pending |
| `RECEIVE_BOOT_COMPLETED` | re-arm reminders and the notification check after a restart or app update | none |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` (chat, step chat-7e) | the foreground service of type `specialUse` (`chat/ChatRoomService.kt`, subtype text "Live group chat room the user joined") that holds the connection to the chat room the user joined, with an ongoing notification and a Leave action; started by the user's Join, never by boot, stopped on any leave | Play asks for the foreground-service declaration and a video for `specialUse`. **Today both permissions and the `<service>` are in `src/debug/AndroidManifest.xml` only**, so a release build does not declare them while `FeatureFlags.chatJoinEnabled` is debug-only. **When the flag goes on in release: do the Play Console declaration (with its video) first, then move both permissions and the `<service>` into the main manifest.** This is an owner step. **Check in Play Console** that the declaration is accepted before that upload |

The app asks for no camera, microphone, location or contacts permission. Photos are chosen
with the system photo picker, so the app reads only the file the user picks.

iOS (`Info.plist`): `NSCameraUsageDescription` and `NSMicrophoneUsageDescription` exist only
because Ravelry's own web pages inside the in-app web view can ask for them; both strings say
FiberSocial itself never uses them. `UIBackgroundModes = fetch` and the
`BGTaskSchedulerPermittedIdentifiers` entry `com.myhobbyislearning.fibersocial.refresh` back
the opportunistic background refresh for new messages and events. The photo picker needs no
usage string. Chat adds no usage string, no background mode and no task identifier on iOS: the
iOS chat connection is open only while the app is open, and the background notice rides on the
same `BGAppRefreshTask` as the message check. **Check in App Store Connect** that the privacy
answers and the usage strings say the same thing.

### Data sent to Ravelry (Play Data safety, App Store privacy labels)

Everything the user types or picks goes to Ravelry on the user's own account. The developer
receives nothing automatically.

| Data | Sent when | Where it goes |
|---|---|---|
| OAuth token, session cookie | login, every request | Ravelry only |
| Forum replies, new topics, votes, event RSVPs | the user sends or taps | Ravelry |
| Post report: flag reason, escalate choice, optional comment (`feed/ReportPostDialog.kt`) | the user sends the report | Ravelry |
| Private messages (read, send, reply, archive, delete) | the user opens Messages or acts; an unread check runs in the background when message notifications are on | Ravelry |
| Group chat: the user's own lines (`POST /chats/<id>/talk`, `chat/ChatApi.kt`); reads of the room's history, live lines (a WebSocket to `websocket2.ravelry.com`, `net/RavelryEndpoints.kt`) and the "here now" list; opening a room can let Ravelry show other members that the user joined, and lists the user as in the room while it is open | the user opens a group's chat or sends a line | Ravelry |
| Group chat, joined room: the connection stays open while the user is joined (Android: the foreground service; iOS: while the app is open); a leave request (`GET /chats/<id>/leave_onunload`) when the user leaves, signs out, joins another room, or the 8 hour idle limit ends the room (on iOS the limit is checked while the app is open, so the request goes at the next open after 8 hours); Ravelry shows other members that the user left | the user taps Join, Leave or signs out; the app leaves by itself after 8 hours with no line sent and the room not opened | Ravelry |
| Group chat, iOS background notice: a read of the group's page (the chat box shows when the last message was) from the opportunistic background refresh, while a room is joined in that run of the app | the system runs the refresh (the same page the new-events check reads; with event notifications off it is read for chat alone) | Ravelry |
| Photos | the user attaches one; uploaded to the user's Ravelry account when picked | Ravelry |
| Searches (groups, users) | the user searches | Ravelry |
| Feedback report: text, app version and build, device model, OS version, optional screenshot | the user presses send, after the form fills in the details (editable) | Ravelry, as a topic in the FiberSocial App Support group; anyone who can read that forum can see it |
| Feedback or concern by email | the user chooses it; sent from the user's own mail app | the developer |

How the Data safety form should read, as far as the code shows (the form itself is **Check in
Play Console**): data is collected and transmitted to Ravelry only, not to the developer and not
to any other third party (see Network hosts for image fetches and the maps link); messages, photos and posts are user-generated content that Ravelry
stores; no analytics, no advertising id, no location. Sharing with Ravelry is the app's
function and happens with the user's action. Deletion: the app holds no server copy; the user
signs out to clear the device, and deletes content and account on Ravelry (the account deletion
page opens in the in-app web view). App Store privacy labels: **Check in App Store Connect**
against the same list; the policy says no tracking.

### Data stored on the device and backups

| Data | Where | In backup? | Source |
|---|---|---|---|
| OAuth token, session cookie | Android Keystore-encrypted store (`fibersocial_auth_ks`); iOS Keychain | no | `data_extraction_rules.xml`, `backup_rules.xml`, policy "Device backups" |
| Account pointer, "asked for notification permission" flag | Android preferences (`account_settings`, `notification_permission`) | no | same |
| Web view cookies | Android `app_webview/`; iOS web view storage | Android: no. iOS: can be in a backup until sign-out | policy "Device backups" |
| Theme, group order, notification settings, muted topics, last screen, block list | ordinary preferences | yes, if the user's backup is on | policy "What's stored" |
| Notification state: newest message number seen, topics and groups already checked, reminder times, event links and titles | local records | yes | policy "What's stored" |
| Messages | memory only while the app runs | not saved | policy "Direct messages" |
| Chat lines (text) | memory only while the app runs; no chat store in the code | not saved | policy "Group chat" |
| Joined chat room: chat id, group id and name, the user's username as of the join, join time, last activity time, id of the newest line and live frame seen, and the estimated time of the newest activity seen (written by every live frame and by the iOS background check; the iOS background notice reads it) (`JoinedChat`, `KeyValueJoinedChatsStore`) | the per-account notification-state preferences (`StoreNames.NOTIFICATION_STATE`); no line text | yes, like the rest of the notification state (no backup rule excludes it); the app clears the stored room at its next start when no service or connection holds it, and sign-out removes it | policy "What's stored", "Chat rooms you join" |
| Images | temporary image cache | not part of the claims | policy "Direct messages" |

The Android manifest sets `dataExtractionRules` and `fullBackupContent`; both exclude the same
files. A change to either file, or a new stored value, changes the policy sections named above.
Deletion: sign-out clears the token and session; "sign out and erase settings" also clears that
account's settings, local records and block list; uninstall removes local data (on iOS the
Keychain login can outlive the app, and the policy says so).

### User-to-user surfaces

| Surface | What users can do | Where it is moderated | Source |
|---|---|---|---|
| Forum topics and replies in Ravelry groups | read, reply, start topics, vote, attach photos | Ravelry (its Community Guidelines) | `forum/` |
| Private messages | read and send to other Ravelry users | Ravelry | `messages/` |
| Events | read, RSVP, create | Ravelry | `events/` |
| Project comments | read, comment | Ravelry | `projects/` |
| In-app group chat (on `feat/group-chat`, epic #754; not on `main` yet) | read a group's chat room and its history; send a line; join a room and get notifications of new lines; open a member's profile from the line; report a line; block its author | Ravelry's chat server and Ravelry's Community Guidelines. The app cannot delete a line: the site offers no delete or report request for a member, as far as captured (`docs/planning/group-chat.md`, "Moderation design"). Local block list: the author's lines and notices leave the room | `chat/` |

Safeguards in the app: block a user (hides the conversations, hides the user's posts and chat
lines, and stops that user's notifications; the list is local, Ravelry does not know), report a post
(`feed/ReportPostDialog.kt`: sends Ravelry's own flag form with an optional comment, and offers
Ravelry's contact page or a pre-addressed email to the developer as fallbacks), report a message
(`messages/ReportMessageDialog.kt`: Ravelry's contact page or a pre-addressed email to the
developer), report a chat line (`chat/ChatLineActions.kt`: a long press on another member's
line opens "Report" and "Block @name"; "Report" offers Ravelry's contact page or a pre-addressed
email to the developer, and "Also block this user"; the email names the group, the chat link, the
line id, the author and the time, and has **no line text**), and a "Report a child safety
concern" entry in Settings, About. A Terms of Use gate
is shown on first use. Source: `moderation/`, `feed/ReportPostDialog.kt`, `messages/`,
`about/AboutScreen.kt`, `legal/child-safety-standards.html`.

Chat limits to state in every answer: a member cannot delete a line, and the app cannot remove
one (the report dialog says so). A line has no menu on the user's own lines, on join and leave
notices, or on a line with no author name. A blocked member's lines do not notify. The iOS
background notice ("New activity", no text and no names) cannot tell whose activity it is, so it
can appear for a blocked member's line: say so where a store asks how blocking works (known gap,
`docs/planning/group-chat.md` section 10). Chat is treated like direct messages in every answer
(owner decision, 2026-12-29).

**Check in Play Console:** the user-generated-content declaration and the content rating answers
(the questionnaire asks about user interaction, shared user content and sharing of the user's
information, among other things). **Check in App Store Connect:** the age rating answers and
the Guideline 1.2 information (report, block, contact). Chat is new user-to-user text, so
re-answer both questionnaires for it (user interaction, shared user content) before v1.1.0 goes
live; the repository cannot show what the consoles hold now.

#### Chat: console steps

All of these are owner steps in the consoles. The repository shows only what the code does.

| Console | What to check or answer for chat | What the code shows |
|---|---|---|
| Play Console, App content, **Foreground service** | the `specialUse` declaration with its video, before the release that has the service in its manifest (see Permissions; the debug manifest holds it until `chatJoinEnabled` is on in release) | a user-started service for a joined room, an ongoing notification with Leave, a stop on any leave, 8 hour idle limit |
| Play Console, **Data safety** | re-check; no change expected | no new host, nothing to a third party, nothing beyond Ravelry; chat lines are user content that Ravelry stores (already declared for messages and posts); the joined-room record stays on the phone |
| Play Console, **Content rating** and **User generated content** | re-answer for live text chat with other members (user interaction, shared user content) | report line, block author, no delete by the app, Ravelry moderates |
| App Store Connect, **App Privacy** labels | re-check; no change expected | same as Data safety; no tracking |
| App Store Connect, **Age rating** and Guideline 1.2 | re-answer for chat; Guideline 1.2 needs a report route, a block route and contact details: chat has all three (long press: Report, Block; the developer's contact on the pages) | see "Safeguards in the app" |
| App Store Connect, review notes | the review account must be in a group with a chat room if the reviewer is to see chat | nothing to check in the repository |

### Notifications

Content (Android `SyncNotifier.kt`; iOS `IosSyncNotifier.kt`):

| Kind | Shows |
|---|---|
| Message | title: the sender's Ravelry username. Body: when Ravelry gives a preview, the first 140 characters of the reply's own text when the message quotes an earlier one, otherwise of the message; otherwise the subject; "N new messages" (a count) when one conversation has several new messages at the same check |
| Reply to the user's post | text built by `MyPostsNotificationContent` |
| New posts in followed groups | text built by `GroupPostsNotificationContent`, grouped by count |
| Event reminder | event title and the kind of reminder |
| Chat message (Android foreground service; iOS while the app is open) | title: "<author> in #<group name>". Body: the line's text, flattened by the one plain-text flattener and cut to 140 characters (`PREVIEW_MAX_CHARS`). Not for the user's own lines, join and leave notices, blocked users, the room on screen, or when Settings "Chat messages" is off. Source: `notifications/ChatLineNotifications.kt`, `chat/ChatNotifier.kt` (Android), `IosSyncNotifier.showChatLine` |
| In a chat room (Android, ongoing) | "In #<group name>", "Live notifications on. Leaves after 8 hours with no activity.", and a Leave action; low importance, no sound. Source: `chat/ChatNotifier.kt` |
| Chat activity (iOS background) | "New activity in #<group name>": the group name only, no line text, no names; one banner per room, replaced. Source: `notifications/ChatActivityPlanner.kt`, `IosSyncNotifier.kt` |

Source for the message row: `MessageNotificationContent` and `previewOf` in
`notifications/MessageNotifications.kt` (`PREVIEW_MAX_CHARS = 140`), used by `SyncNotifier.kt`
(Android) and `IosSyncNotifier.kt` (iOS). The background sync (`fetchInbox` in `NotificationSyncRunner.kt`) asks for the list shape, which
carries no body, so today the subject shows; the code shows the preview whenever one is there.
`fetchInbox` with `full = true` would be the switch that makes every notification show message text.

The privacy policy ("Direct messages") still says a notification shows the sender's username
and the subject. That is narrower than the code. The owner decided (2026-12-27) to keep the
preview and change the policy; the policy update is a separate change to `legal/`. Until it is
published, the policy and this section disagree. The phone's settings decide the lock-screen
text. If a notification starts to show more than this, the policy "Direct messages" section
changes first.

### Privacy policy and child-safety claims

`legal/privacy-policy.html` and `legal/child-safety-standards.html` are the pages the stores
link to. The claims a store answer must agree with:

- no FiberSocial server, no analytics or tracking SDK, no data shared with a third party other
  than Ravelry;
- messages and the text of chat lines are kept in memory only; the notification state is a
  number and a time; the joined-chat record holds ids, the group name, the username and times,
  never line text;
- chat notifications: Android shows line text (author, group name, 140 characters) while the user is joined; the iPhone shows line text only while the app is open and, from the background, "New activity in #group" with no text; nothing goes to anyone but Ravelry;
- tokens never move through a backup; preferences and the block list can;
- no access to contacts, camera, microphone or location (the web view can ask on iOS);
- feedback is posted publicly to a Ravelry group, with device details the user can edit;
- not directed at children under 13; access needs a Ravelry account;
- the child-safety page: zero tolerance for CSAE, reports to NCMEC and Ravelry, the in-app
  and message report routes, the developer's contact address.

The policy's effective date is on the page. **Check in Play Console** (Policy and programs: the
privacy policy URL, the child-safety standards URL under "Child safety standards") and
**check in App Store Connect** (App Privacy: the privacy policy URL) that both URLs still open
the current pages.

### Sign-in details for reviewers

Both stores ask for access details because the app needs a Ravelry account. The credentials of
the review account are not in this repository and never will be. They are entered in Play
Console (App access) and App Store Connect (App Review Information, Sign-in required) by the
owner. **Check in Play Console / App Store Connect** that the account still logs in, still
belongs to the groups the screenshots show, and that the review notes still describe the
current screens (for example the Messages entry and the Terms gate).

The test accounts that appear in the screenshots are listed in `docs/design/screenshots/README.md`.

### Screenshots in use

Source files: `docs/design/screenshots/` (`README.md` there lists each file and how it was
captured). Android phone set: `android-01` to `android-06`, captured from the published
v1.0.2 build. iPhone, iPad and older sets: the other files, to be refreshed separately.
Listing text (descriptions): `docs/design/screenshots/store-listing.md`. A screenshot that
shows a feature or text the declarations do not cover (a new screen, a notification) is a
reason to re-check the sections above. **Check in Play Console / App Store Connect** which
files are actually uploaded; the repository only holds the sources.

### Content rating inputs

What the app lets a user do, for the rating questionnaires: read and post text in public
forums; send and receive private messages; attach photos that other users see; view photos and
text posted by other users; no purchases, no ads, no location sharing, no gambling, no
violence content of its own. Chat adds live text conversation with other Ravelry members in a
group's chat room (unfiltered by the app; Ravelry moderates), with notifications of new lines for
a room the user joined. Answer for chat as for direct messages (owner, 2026-12-29). All content is Ravelry's. The
rating answers themselves are
**Check in Play Console / App Store Connect**.
