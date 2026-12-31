# Android release QA test plan

> Every PR that changes what the app does (feat, fix, perf, refactor, chore…) reviews these checks: it adds a new check, or names and updates the existing check that covers the change.
>
> Marks: `[agent]` = an agent can run it with the phone tools (adb/`uiautomator`/`dumpsys` on the OnePlus; `swipe X Y X Y MS` is a long-press on the iPhone, simulator and OnePlus; read notifications by opening the shade and using `elements`/`ui`). `[person: reason]` = needs a human, with the reason. Only these need a person: the iPhone network toggle, VoiceOver judgement, judging a browser page, and the reasons named on the check.

The full device test plan for an Android release candidate. It is longer than
the quick pass in [`android-release-qa-checklist.md`](android-release-qa-checklist.md):
that checklist is what to run before going live (approving the `go-live` job); this plan is the
exhaustive version, to run on a real device against the release-candidate APK
(release-signed, shrunk) and to expand over time. Each release re-uses it.

## Release-specific additions

Every release adds tests for what changed since the previous tag. List the
user-visible changes with:

```
git log --format=%s vPREV..vNEW | grep -E '^(feat|fix)'
```

Add a test (or a line in an existing test) for each one, with the PR number in
brackets as a note on why the test exists. A test that finds a real bug, or
that covers a risky area, becomes permanent: move it into the numbered sections
below. Tests that only covered one release's change can be dropped after that
release.

### v1.0.0 additions (first-time items)

Later releases decide which of these stay.

- R8 and resource shrinking in release builds for the first time (#708).
  Problems show as crashes or empty screens (`ClassNotFoundException`,
  `NoSuchMethodError`, `SerializationException`, `MissingFieldException`,
  missing serializers or resources). The R8 mapping is a release asset
  (`gh release download vNEW --pattern mapping.txt`) and also the
  `release-android-mapping` artifact of the release run
  (`gh run download <run-id> -n release-android-mapping`); use it with
  `retrace` on obfuscated stack traces. Covered by X1.
- Messages turned on in release builds (#734). An upgrade from an older build
  signs the user out once so Messages gets its scope (#700). Expected text:
  "Please sign in again to turn on Messages." Covered by U1.
- Tokens moved to an Android Keystore-held key (#695). The first start after an
  upgrade moves the values from the old `EncryptedSharedPreferences` file; an
  undecryptable value reads as missing (re-login), never a crash. Covered by
  U1 and U3.
- Settings kept per account (#704); sign-out resets all account state (#557).
- Notification permission asked after login (#680); event reminders use
  `SCHEDULE_EXACT_ALARM` (#713).
- Other user-visible changes: open conversations at newest + pull to refresh
  (#714), new-message link opens thread (#659), username tap opens profile
  (#531), group from profile opens on its own screen (#707), discard-draft
  confirmation (#671), Back from project pages (#577, #618), Back before exit
  goes to the first group (#565), back while sending is ignored (#564), events
  show when one group page fails (#649), created event kept when the venue step
  fails (#634, #621), group search load-more (#611), screen-reader roles and
  labels (#692), large-font group letters (#532), https-only images (#626),
  pinned topics kept out of My Posts (#735), Material 3 pull-to-refresh (#703),
  WebView hardening (#663), sent-message styling after rotation (#527), saved
  back stack across recreation (#647).

### v1.1.0 additions (changes since v1.0.2)

- Filter-and-sort sheet and chip row on the group feed (#789); the "Show" choice
  saved per account (#799). Covered by F11 and A4b.
- Group feed sort by original post date, "Unread only" and "Started by me" on Ravelry's
  browse page, with the pinned section and the fallback note (#779). Covered by F11 and F12.
- My Posts group filter and unread only on the browse page (#779). Covered by F13.
- Message previews keep blocks apart and skip quotes when there is a reply
  (#797); also used by the "New messages" notification. Covered by M1 and N4.
- Login token kept in memory (#798); decoding and parsing moved off the main
  thread (#803). No visible change. Covered by F1, F4, F5, F6 and M1.
- Message body spinner stays on while another backfill runs (#778). Covered by M2.
- Group chat (epic #754): read a group's chat room, send a line, report and block a
  member's line. Covered by G1 to G6 and T7 to T9. Chat notifications (chat-7) are not
  built yet and have no checks.
- Saved group list: the drawer and the last group show from a list kept on the phone, the
  memberships page is read behind it, and a group is searched for only when it is new.
  Covered by F12.
- Upgrade from the store's first version: GitHub v0.3.3 is the same build as the
  App Store's "1.0.0" (#392/#700). Covered by U1 and U3 here, and by the iOS device
  checklist.

## Finding labels

Give each finding exactly one label:

- **launch blocker**: crash, data loss, lost login without the expected
  one-time re-login, a broken core flow (login, feed, topic, reply, Messages,
  notifications), a privacy or secret leak, or an upgrade from the previous
  release that fails or loses user data.
- **fix in next release**: a real bug or rough edge that does not block launch.
- **new feature idea**: a suggestion for something the app does not do yet.

## Rules for the test account

- The test account's credentials are kept outside the repo. Enter them on the
  device only by typing the password with `adb` without echoing it to the
  terminal or a log. Never print, echo, log or commit them, and never put the
  password in a report, message or file. Do not take screenshots or UI dumps
  while the password field shows it. The username is not secret.
- The account may post, reply, delete, comment and create events **only in the
  "FiberSocial test app group"**, and may send direct messages **only to user
  torrey1028**.
- Anything else that writes to Ravelry (posting in other groups, messaging
  anyone else, blocking a real user on Ravelry's side, voting or flagging
  outside the test group, editing the profile, and Feedback, which always
  posts publicly to the App Support group): never send it. Test up to the
  final send, cancel, and list the step as "not run: needs owner OK".
- Messages sent to torrey1028 say they are automated QA for the release (for
  example "FiberSocial vNEW QA test message – please ignore"). Keep them to a
  few.
- Delete what you create in the test group at the end, where the app or the
  site allows it.

## Device rules

- Use `adb` for every phone action. See "Device capabilities a run needs".
- **First, before installing anything**, record the phone's state: Android
  version, installed `com.myhobbyislearning.fibersocial*` packages with
  versionName/versionCode and signer digests (`dumpsys package`,
  `pm list packages`), font scale, dark mode, animation scales. Restore font
  scale, dark mode, airplane mode, date/time and any developer option you
  change, at the end.
- You may uninstall and reinstall `com.myhobbyislearning.fibersocial` (the
  release package) on the test phone; it holds only the test account. Do not
  touch `com.myhobbyislearning.fibersocial.debug` except to confirm the release
  install leaves it untouched (U5). Never `pm clear` either package unless a
  test step says so.
- Install CI-built artifacts only; no local Gradle builds.
- Rely on logcat: capture `adb logcat` for the app's pid around every test.
  Screenshots are supporting evidence only. Keep screenshots and logs in a
  temporary directory outside the repo; never upload them. Before quoting a log
  line in a report, check it carries no token, cookie, password or session id.

## Artifacts

1. Wait for the tag's Release Android run (`gh run list --workflow
   release-android.yml --branch vNEW`) `build-rc` job to finish. If it
   failed, stop and report the failing step.
2. Download into a fresh temporary directory: the release candidate
   (`gh release download vNEW --pattern 'app-release.apk'`, the GitHub
   pre-release), the `release-android-mapping` artifact from that run, and the
   previous release (`gh release download vPREV --pattern 'app-release.apk'`).
   Rename the two APKs so they cannot be confused.
3. For both: `aapt2 dump badging` (versionName/versionCode; versionCode =
   MAJOR*1_000_000 + MINOR*1_000 + PATCH, so 1.0.0 is 1000000 and 0.3.3 is
   3003), `apksigner verify --print-certs` (both must carry the same release
   signer; if not, that is a launch blocker: report it and run only the
   fresh-install tests), and sha256.
- The Play testing-track build is tested separately (section P): Play re-signs
  it, so it cannot update or be updated by the GitHub APK.

## Device capabilities a run needs

Generic commands. Run the ones below inside `adb shell`, except `adb push`,
which runs on the host. Change nothing you do not restore
at the end.

- Process death (F10): press Home, then `am kill <package>`, then
  relaunch.
- Rotation (F10, M3, X6): turn auto-rotate off
  (`settings put system accelerometer_rotation 0`), then
  `settings put system user_rotation 0|1|2|3`.
- Font scale (X4): `settings put system font_scale 1.3`.
- Dark mode (X3): `cmd uimode night yes|no`.
- Network cut for one app (A3, X7, E1): airplane mode and Wi-Fi or mobile data
  off drop `adb` over Wi-Fi. On Android 14 and later cut only the app's
  network with the `cmd connectivity` firewall chain. First record the chain
  state (`cmd connectivity get-chain3-enabled`), then
  `cmd connectivity set-chain3-enabled true` and
  `cmd connectivity set-package-networking-enabled false <package>`. Afterwards
  set the package back to `true` and put chain 3 back to the recorded value.
  Or use USB `adb` with airplane mode.
- Force a sync (N3, N4, N6, U4): find the job id with
  `dumpsys jobscheduler <package>`, then
  `cmd jobscheduler run -f <package> <jobId>`.
- Inspect alarms and notifications (U4, N2–N6): `dumpsys alarm`,
  `dumpsys notification`.
- Test image (E7): `adb push` a JPEG (and a HEIC if possible) to
  `/sdcard/Pictures/`, then run a media scan:
  `am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d file:///sdcard/Pictures/<name>`
- Needs a person: reboot (A2) and split-screen (X6).
- UI dumps (`uiautomator dump`) show astral emoji and CR/LF as `&#…;`
  entities. That is a dump artifact; check the text visually before reporting
  it.

## Test data the plan needs

- A test group with enough topics for load-more (F1, F8).
- At least one upcoming event, and a moderator role in the test group (E1–E3,
  N5 firing).
- A second account, or a person, to post in the test group and message the
  tester (N3, N4, M6, M7). Section T has the two test phones and who runs each check.
- A test photo (E7).

Without these, list the test as "not run" with the missing item as the reason.

## Test plan

For each test record: id, result (pass / fail / not run + why), and for a
failure: steps, expected, actual, logcat evidence, label. A test that could not
run is "not run" with the reason, never a pass.

### U — Upgrade path (do first)

- U0 Baseline: record state, then uninstall the release package if present.
  Install the previous release. Log in with the test account. Build up real
  state: reorder groups (the first one is the default group), change every
  notification setting from its default, set an in-app theme override, turn on "New posts in
  subscribed groups" for the test group, open a topic so read markers exist,
  schedule an event reminder if the previous release can, leave a draft in a
  composer if it keeps drafts. Note every setting value you changed.
  Force-stop.
- U1 In-place upgrade: `adb install -r` the release candidate over it (no `-d`,
  no uninstall). Must succeed. Launch. Expected: no crash; the app signs out
  exactly once, with the text "Please sign in again to turn on Messages." (a plain
  login screen without that notice is a fail); after signing in, the same account is selected
  and Messages works. `[agent]`
  Check all of it: the notice shows exactly once, signing in again works with the
  same account, and the notice does not return (U3).
- U2 State after upgrade: every setting from U0 survives (group order including
  the default group, notification toggles, theme override, subscribed-group
  bell, read markers, reminders). Any lost setting is a finding (label by impact).
- U3 Second start after upgrade: force-stop and relaunch twice: still signed
  in, no second sign-out, no migration errors in logcat (Tink,
  `AndroidKeysetManager`, Keystore).
- U4 Background after upgrade: the WorkManager notification sync is still
  scheduled (`dumpsys jobscheduler`, `dumpsys activity service WorkManager` or
  equivalent) and a reminder scheduled before the upgrade still fires or was
  rescheduled.
- U5 Debug build untouched: if `.debug` was installed at the start, it is still
  installed with the same versionCode and its data dir is untouched.
- U6 Upgrade with notification permission denied in the previous release
  (Android 13+): repeat U0–U1 with notifications denied; the app asks after
  login (#680) and does not crash if denied again.
- U7 Upgrade while signed out: previous release installed but signed out →
  install the candidate → normal login works, Terms gate (if shown) appears
  once.
- U8 Fresh install: uninstall, install the candidate only: Terms gate, login
  WebView, notification permission prompt after login, first feed load.

Note on sideloading: a GitHub APK replaces a Play-installed copy only if the
signer matches. Once replaced, Play cannot update that copy until it is
uninstalled. Record which copy (Play or GitHub) the phone had first, and
restore that if the owner wants it.

### A — Auth and account

- A1 Login via the WebView; the redirect completes inside the app; no external
  browser opens.
- A2 Kill and relaunch: session kept. Reboot the phone (needs a person; see "Device
  capabilities a run needs"): session kept, sync rescheduled.
- A3 App network cut at launch (see "Device capabilities a run needs") with a
  session: the app shows an offline/error
  state, keeps the session, recovers when the network returns (#543).
- A4 Sign out: all account state cleared (#557) — feed, Messages, unread dots,
  notifications, drawer. Sign back in: per-account settings come back (#704).
- A4b Sign out and erase settings: choose the erase option. After signing in
  again every per-account setting is back at its default (unlike plain sign out
  in A4), and nothing of the old account remains in the app.
- A5 Sign out during the first feed load (#711) and right after a notification
  sync starts (#712): no account is re-selected.
- A6 Terms gate: it has no decline button. Back does not skip the gate; agree
  once; it is not shown again on relaunch.

### F — Feed, groups, topics

- F1 Feed loads, scrolls through several pages (load-more), pull-to-refresh
  (#703) works and shows its indicator. A pull on the feed reloads the topics fast (one
  topic list request and its details; no `current_user`, memberships or `/groups/search`).
  A group joined on the website shows after the drawer's pull or a restart, not after a
  feed pull, and a group left on the website stays selected until then (expected). After the speed changes (#798, #803) text,
  quotes, images and links render as before here and in F4, F5 and M1. #798 keeps
  the token in memory: sign out, sign in as the other test account, and open
  Messages and My Posts: they show the new account's data; after a token refresh
  requests still work. `[agent]`
- F2 Post previews: images (https only, #626), emoji, quotes, links, long posts
  truncated; no raw markup.
- F3 Switch groups from the drawer; group letters/icons; last destination is
  saved after a switch (#669); relaunch returns to it.
- F4 My Posts: pinned topics are not shown there (#735).
- F5 Open a topic: all posts render, images load, links open (LinkAnnotation,
  #694; WebPageScreen), jump-to-unread / read markers, mark-read updates
  counts.
- F6 Reply in a test-group topic (and edit one of your own posts, #803); reply appears in the right place (#606); back
  while sending is ignored (#564; rapid-Back timing must run in one
  uninterrupted `adb` sequence and never return Home in between);
  discard-draft confirmation (#671). The edit saves, and the post shows the new text
  after a reload. The editor is a full screen: the field fills the space between the top
  bar and the keyboard, the Copy toolbar opens below the top bar, and system Back closes
  only the editor and keeps the reply draft and the scroll position (ignored while the
  save runs). `[agent]`
- F7 New topic in the test group; draft discard dialog; post appears in the
  feed; delete it at the end.
- F8 Group search: search, load more (#611), open a group preview, join/leave
  only for the test group (otherwise not run).
- F9 Back behaviour: Back from a topic → feed; Back in another group goes to
  the first group before exiting (#565); Back from profile/project pages
  returns where you came from (#577, #618, #670, #707).
- F10 Process death / recreation: with a topic open (and with the reply
  composer open over a thread), rotate, toggle dark mode, and kill the process
  in the background (`am kill` after Home); the back stack and screen come back
  (#647).
- F11 Filter and sort (#789, #799, #779): the filter icon opens a sheet with "Sort by"
  (Newest activity / Newest started / Oldest started) and "Show" (All topics /
  Unread only / Started by me). The sheet stays open after a choice. A non-default choice
  shows a chip and tints the icon (its description names the choices). The chip clears
  its choice. The choices apply to every group. Force-stop and relaunch: still set.
  Switch account: the other account has its own choices; switching back restores the
  first. Plain sign-out and back in as the same account: kept. Sign out with erase:
  back to the defaults. `[agent]`
- F12 Group feed on Ravelry's browse page (#779): in a group with more than one page of
  topics (more than 50), each of "Newest started", "Oldest started", "Unread only" and
  "Started by me" lists the topics in the order of the same view on the Ravelry website;
  "Oldest started" is the reverse of "Newest started"; scrolling to the end continues the
  order with no repeated topic; the card shows title, starter, post count and unread
  count, no summary, and tapping it opens the topic. The pinned section stays above the
  list for every choice and its topic is not repeated below. "Started by me" in a group
  where nothing was started, and "Unread only" with nothing unread, show their empty
  words and no note, under the pinned section if the group has one. Fallback note: it
  needs a browse read that fails while the list read works, which a tester cannot make;
  the automated tests cover it. With the network cut for the app, picking a sort waits
  for the request, then the old list and the old choice are back. An expired session
  asks to sign in and shows no note. `[agent]`
- F13 My Posts on Ravelry's browse page (#779): the My Posts sheet has "Sort by", "Show"
  (All posts / Unread only) and "Group" (All groups, then each of your groups). A group
  lists your topics there ("posting" on the website), "Unread only" the unread topics of
  all groups, including topics you did not post in (the sheet says so: "Ravelry lists all
  your unread topics, not only the ones you posted in"), and both together the unread topics
  of that group, also including topics you did not post in: the chip reads "Unread in
  group", the sheet option "Unread topics in this group", and the sheet says so. Both chips
  show their clear icon on a 360 dp screen, also with a long group name (cut with an
  ellipsis; with a third chip the row scrolls). Each view lists the topics in the order of the same view on the Ravelry website; the next 50
  continue the order with no repeated topic; the card shows title, group, starter, post
  count and unread count, no summary. Empty results say "You have no posts in this group",
  "No unread topics" or "No unread topics in this group", with no note. The fallback note
  needs a failing browse read, which a tester cannot make; the automated tests cover it.
  With the network cut, picking a group waits for the request, then the old list and the
  old choices are back. The choices are apart from the group feed's, saved per account,
  and a saved group you left counts as "All groups". `[agent]`
- F14 Drawer sort and unread only (#779): the drawer's filter icon (next to "Edit") opens a
  sheet with "Sort by" (Custom order, Name A to Z, New activity first) and "Show" (All
  groups, Unread only). Name A to Z lists the groups by name, ignoring case. New activity
  first lists the groups with the unread dot first, then the rest, each part in the custom
  order. Unread only lists the groups with a dot; the group you are in stays in the list.
  Each choice other than the default shows as a chip that clears it. Back to Custom order:
  the order you set is back, unchanged by the other views. "Edit" works only in custom order
  with all groups shown: otherwise it is greyed out with a line that says so, and the filter
  icon is greyed out while editing. The first group in the custom order stays the default
  group (Back from another group goes to it) in every view. The choices survive a
  force-quit, are per account and are erased with "erase settings". `[agent]`
- F15 Saved group list (D6): after one start with the account signed in, force-stop and
  start twice. From logcat (debug build) count the requests that begin before the topic list
  request: `current_user` and the memberships page (the page begins before the topic list
  request but does not block it), and no `/groups/search`. The drawer lists the same groups in
  the same order as soon as the feed shows. Join a group on the website (test account, only a
  group the plan allows), then start or pull the drawer's group list down: the group is added at the end of
  the drawer after about a second, with one search for it. Leave it on the website: it
  drops out the same way; if it was the selected group, it stays selected until the drawer's pull or a restart,
  not a feed pull (expected). Leaving every group on the website shows after the drawer's pull, not after a force-stop alone (the first empty page is not believed) (expected). A group the page still lists never drops out when a search fails. A
  failed memberships read (airplane mode during the background read) keeps the drawer's
  groups. Sign out with erase settings and sign in again: the first start searches again for
  every group that the shared map does not know (the map is kept; the account's list is
  not). `[agent]`

### G — Group chat (only on a build that has chat)

Needs a test group whose page has a chat room (the chat button shows on the group's feed), with
at least one line from another account in its log. Never press Report's email route to the end:
the report goes to the developer (see E6).

- G1 Open the chat from the chat button on the group feed: the room shows its recent lines,
  oldest at the top and newest at the bottom, with the author, the time and the text of each line,
  and the group's join and leave notices as small centred text. A group with no chat has no
  button. Rotate (Android), or press Home and `am kill` the app and come back: the room comes
  back. `[agent]`
- G2 Send a line from the box at the bottom: the line shows in the room with the account's own
  name and the box clears. With the network cut, the send fails with a message and the typed text
  stays in the box; retry after the network is back sends once. `[agent]` (the cut: on the iPhone
  `[person: the iPhone network toggle]`)
- G3 Line menu: long-press another member's line, then its author name, then a link inside its
  text (post a line with a link from the other account first). Each opens a menu with "Report" and
  "Block @name". A plain tap on the link still opens the link, and a plain tap on the author name
  still opens that member's profile. A long press on the account's own line, on a join or leave
  notice shows no menu. `[agent]` (long-press: `swipe X Y X Y MS`)
- G4 Report: "Report" opens "Report chat line" with a text that says the app cannot remove a
  line, "Report to Ravelry on the web" and "Report to app developer", and "Also block this user".
  Ravelry's website choice opens its contact page (stop there). The developer choice opens a
  mail draft with the group, chat link, line ID, author and time, and no text of the line (do
  not send it). With "Also block this user" ticked, the author's lines leave the room. `[agent]`
  up to the browser and the draft; `[person: judging the browser page and the mail draft]`
- G5 Block: "Block @name" asks to confirm; after Confirm the member's lines and notices leave the
  room, the room shows no "New messages" chip for it, and the name is gone from the "here now"
  sheet. The posts and messages of that member are hidden as well (T4). Settings → Blocked
  users lists the name; Unblock brings the lines back without leaving the room. `[agent]`
- G6 "Here now": the count opens a sheet with the names; each name opens a profile. `[agent]`
- G7 Line times: set the phone to a zone other than the Ravelry account's and open the test
  group's chat room. A live line (send "FiberSocial QA - please ignore" in the test group's chat
  only) shows its time in the phone's zone. History lines show the clock time the website shows
  (account zone, no date), so they can differ from live lines by the zone offset, and a line's
  time can change when the room is opened again (a history line that also arrived live shows
  the live time). Report the phone's zone and both times. `[agent]`
- G8 "Here now" after a quiet period: leave the room open for 5 minutes with no line sent. The
  "here now" list does not empty and keeps the names that are in the room, and a debug build's
  logcat has no "chat users" "unexpected format" line. A second account joining or leaving
  still changes the list. `[agent]`
- G9 Return to the room (each kind): open the room and send nothing. Leave it by (a) Back to
  the group and in again, (b) Home and back after a few seconds, (c) Home and back after about
  2 minutes, (d) the screen off and on, (e) another app on top and back. For (b) to (e) a second
  account sends "FiberSocial QA - please ignore" while the phone is away. Each time the list
  shows the line sent in the gap (no pull to refresh) and is at the newest line when you were at
  the bottom. Repeat (b) with the list scrolled up: it stays at your place and "New messages"
  shows. Do (b) once before any line has arrived since you opened the room, and once after a
  live line has arrived. `[agent]`
- G10 Join and Leave (chat-7d and chat-7e; a debug build only, because the buttons, the mark and
  the service are behind `FeatureFlags.chatJoinEnabled`). In the test group's chat, with a second account that
  has the room open:
  (a) the group's chat button shows a small "disconnected" mark, and a screen reader says "Group
  chat, Not joined"; the room shows "Join room". After Join the room shows "Leave chat" and, back
  on the group's feed, the chat button has no mark.
  (b) Join posts no line: the second account sees no "has joined" line from the join, and the
  Join tap makes no leave request (logcat has no chat leave line: neither "-> sent for room" nor
  "request failed"). The service starts its socket and the 60 s users poll, which post no line.
  (c) Permission: on Android 13 and later, with the notification permission not granted, Join
  asks for it; when you refuse, the room shows "Not joined: allow notifications to join this
  room." and stays on "Join room". With the permission granted and Settings → "Chat messages"
  off, Join joins and shows "Joined. Chat notifications are off in Settings."
  (d) Leave: tap "Leave chat". The second account sees "<name> has left", and the leaver drops
  from its "here now". Record both times. One pass rule: the line within about 12 s and the drop
  within about 34 s (L1, with the request). A drop later than about 1 minute means the leave
  request did not work (record the time): that is a fail for the request, because the server's
  own timeout, without the request, is 1.5 to 2.6 minutes. Still listed after 3 minutes is a
  hard fail. This holds when the tester stays on the chat screen after any leave (the tap or the
  notification's Leave, also after a rotation, also a tap while the service is still starting): the screen
  stays open with its lines but opens no socket and polls no `/users` (logcat shows neither
  after the leave). Opening a joined room after 8 h with no activity shows the auto-left notice
  and stays quiet until Join. Logcat shows one "chat leave -> sent for room" line. "Leave chat" is gone and "Join
  room" is back.
  (e) Back or Home while joined makes no leave: the room stays joined, logcat shows no chat
  leave line (neither "-> sent for room" nor "request failed"), and the second account sees no
  "has left" line. With the service of chat-7e the user stays under "here now" for as long as the
  room is joined, also after the first minute.
  (f) Joining a second group's room leaves the first (a "has left" line in the first room, and
  one "chat leave -> sent for room" line for the first room).
  (g) Sign out while joined: the second account sees "has left" for the room (one "chat leave ->
  sent for room" line), and after the next sign-in the room is not joined.
  (h) After 8 hours with no activity, opening the room shows "Join room" and "You left this room
  after 8 hours with no activity." (set the phone's clock forward, or use the unit test).
  This debug build can test (a) to (h) (chat-7e added the service, so the user also stays listed
  under "here now" after the first minute of a Back or Home). `[agent]`
- G11 Chat notifications (chat-7e, Android, a debug build only). Join the test room, with a
  second account that sends the lines (at most five, only in the test group):
  (a) Persistent notification: while joined, a low-importance "In a chat room" notification
  titled "In #<group name>" shows with the text "Live notifications on. Leaves after 8 hours
  with no activity." and one action, Leave. It makes no sound. Tapping it opens the room.
  (b) Leave action: tap Leave on it. The notification goes, "Leave chat" turns back to "Join
  room", the second account sees "<name> has left", and logcat shows one "chat leave -> sent for
  room" line. (Same timing rule as G10 (d).) With no network the notification stays until the
  leave request fails (up to 30 s); the room is already left: that is not a failure.
  (c) A line from the second account, with the app in the background, posts a notification titled
  "<author> in #<group name>" with the line's text (cut to 140 characters). Lines stack under one
  summary and do not replace each other; the summary says "N new lines" and N counts every line
  posted since the room was last opened, also one that was swiped away. Opening the room starts
  the count again: three lines, open the room, one more line: the summary says "1 new line".
  Tapping a line opens the room, and the
  count on the chat button is gone. A burst of lines (the second account sends five in a row)
  shows no stall of the app on screen: the per-frame work runs off the main thread.
  (d) These do not notify: your own line (send one from the website or another device), a
  join or leave notice, a line from a blocked user, a line while the room is on screen, and any
  line with Settings → "Chat messages" off (the persistent notification stays then). With
  "Chat messages" off the chat button still counts the lines (see (e)): that is not a bug.
  (e) The chat button of the joined group shows a count of the lines missed while the room was not
  on screen. Joins and leaves, your own lines and blocked users do not count. Opening the room
  clears the count. A group that is not joined shows the "Not joined" mark and no count.
  (f) One socket: with the room open on screen, the second account's line shows once, and a
  joined room shows "here now" with you listed once (the screen opens no second socket; logcat
  shows one "joined room socket open" and no "chat live socket open" for it).
  (g) 8 h auto-leave: with a debug clock, or the phone's clock set forward 8 h (the service checks
  on every frame and every 5 minutes), the room leaves by itself: the notification goes, the
  second account sees "<name> has left". Opening the room shows "You left this room after 8
  hours with no activity."
  (h) Kill and reboot do not rejoin: force-stop the app from Settings. The notification goes and
  nothing rejoins. The next start shows "Join room" and the "Not joined" mark. The same after a
  reboot (the boot receiver starts nothing).
  (i) A network switch replays: turn Wi-Fi off, have the second account send a line, turn Wi-Fi
  on. The service socket reconnects and the line arrives (it notifies once; the replay does not
  notify older lines again).
  (j) D1: swipe the persistent notification away (Android 14 and later). Record whether it goes
  and whether the service keeps running (a second line still notifies). D2: screen off and
  `adb shell dumpsys deviceidle force-idle`, then a line: record whether it notifies and how
  late. `[agent]`
  (k) A Join that the system refuses, on Android 12 or later, on a device where the notification
  permission is not granted yet: tap Join, press Home while the permission dialog is open, then
  allow the permission (the start of a foreground service from the background is refused when the
  app is no longer in front). Evidence: logcat (debug build) shows `chat room service start
  refused`; the service itself logs `chat room service foreground start refused`, so search for
  `start refused`. With either line: the app shows "Join room" when opened again, and no room
  notification was posted (the stored room was cleared, nothing is joined). Without that line
  the start was not refused: record "not reproduced" (not a pass, not a failure). `[agent]`

### M — Messages

- M1 Messages list loads, unread state right, pull-to-refresh (#714). Previews
  (#797): a multi-paragraph message shows its parts separated by a space; a reply
  that quotes an earlier message shows only the reply's text; a message that is
  only a quote shows the quote. Feed previews still show their quotes. `[agent]`
- M2 Open a conversation: it opens at the newest message (#714); the last
  message is not hidden by the reply button (#530).
  While bodies load the spinner stays on; after a failed load and a retry it goes
  off once all bodies are there (#778). `[agent]` (cut the app's network for the
  failed load; on the iPhone that needs `[person: the iPhone network toggle]`)
- M3 Reply to torrey1028; the sent message styles as sent, also after rotation
  (#527); the body of the sent reply shows (#716).
- M4 New message to torrey1028 from the composer and from torrey1028's profile
  (#670 returns to the profile after sending).
- M5 Tap a username in a message → profile (#531).
- M6 New-message link / notification opens the thread (#659); leaving the
  screen drops a parked thread (#732, #662).
- M7 Mark-as-read updates the drawer and list dots; no dot that cannot be
  cleared.
- M8 Messages thread overflow: Mute is shown disabled (#377). Topic reply
  mute: mute a test-group topic; no reply notification arrives for it; the
  mute survives a relaunch; Unmute restores notifications.

- M9 Unread only and Search (#779): the Messages filter icon opens the sheet with
  "Show" (All messages / Unread only) and "Search messages". "Unread only" reloads
  from the top with the inbox's unread messages grouped into conversations (a
  conversation can be shorter than the full thread), shows a chip and tints the
  icon; with none unread: "No unread messages". The choice survives a relaunch and
  is per account; the Saved view has no "Show" section, and with Unread only on a
  saved conversation still shows the replies you sent. Search: a word, a word
  with a space or "&", and an accented letter each reload the list after a pause
  or the search key, in the inbox and in Saved, with a "Search: ..." chip; no match
  says so; the chip and blank text clear it; it is not saved. A blocked sender
  stays hidden. With a search or Unread only on, Reply goes to the newest message
  you received in the conversation, and Delete conversation, Save and Move to
  Inbox act on all of it, but only on the messages that are among the newest page of
  each folder (an older conversation is acted on only in part; known limit, #821). `[agent]`

### N — Notifications and background sync

- N1 Notification permission flow after login (#680); denied → app still
  usable, settings explain it.
- N2 Each notification setting toggle takes effect (including "New messages").
- N3 Subscribed-group bell: turn on for the test group; the first sync seeds
  only (no backlog); after a new post in the test group (a post by yourself may
  not be enough if the app suppresses own posts — note what happens), the next
  sync notifies "New posts in <group>", tap selects the group. Off hides the
  bell.
- N4 Reply/new-post notification tap opens the right topic; message
  notification opens the thread. A message notification for a reply that opens
  with a quote shows the reply's own text (#797). `[agent]`
- N5 Event reminder: set one; exact-alarm permission handling (#713) on this
  Android version; it fires at the time; tap opens the event.
- N6 Force a background sync (see "Device capabilities a run needs") or wait
  one cadence; no duplicate notifications across syncs; nothing notifies after sign-out.

### E — Events, profiles, projects, other screens

- E1 Events tab: lists across groups; one failing group page still shows the
  rest (#649) if you can provoke it (cut the app's network mid-load, see
  "Device capabilities a run needs"), otherwise not run.
- E2 Event detail; add to calendar (if offered).
- E3 Create an event in the test group, including the venue step; venue failure
  keeps the created event (#634, #621) if you can provoke it; delete it at the
  end.
- E4 User profile (yours and torrey1028's): groups, projects; open a group from
  a profile (#707).
- E5 Project page: photos, comments, Back to the previous project page (#577),
  scroll kept (#618).
- E6 Settings: every row opens and works (the "Chat messages" switch is shown, on by default,
  and keeps its state; it notifies about nothing until a room is joined); About shows the release's version;
  Blocked users screen opens (block/unblock only if local-only, else not run;
  the 'Also notify the developer' option opens an email draft (nothing is sent
  automatically); check the draft opens, then discard it without sending);
  Feedback screen up to Send: never send it in QA, because it always posts
  publicly to the FiberSocial App Support group (list as "not run: needs
  owner OK"); the debug panel is NOT present in release.
- E7 Photo upload in a test-group post (device photo; HEIC if available) — if
  the app offers uploads on Android. Device photo upload needs Ravelry Extras on
  the account; without it the API answers 403, so check that the 403 message is
  clear instead of a generic failure. A HEIC upload succeeds or fails with a
  clear message. Needs a test image on the phone (see "Device capabilities a
  run needs").

### X — Cross-cutting

- X1 R8: walk every screen above once more with logcat filtered for `FATAL`,
  `AndroidRuntime`, `Serialization`, `ClassNotFound`, `NoSuchMethod`,
  `NoSuchField`, `Resources$NotFoundException`. Any hit is a launch blocker
  until shown otherwise (#708).
- X2 Release logging: logcat must show no `FiberSocial:` debug lines with
  usernames, group names, search terms, tokens, cookies or URLs with session
  data (release builds print only exception classes).
- X3 Dark/light theme and in-app override on every main screen; app icon and
  label ("FiberSocial", lavender icon) on the home screen.
- X4 Font scale 1.3 and 2.0 (`settings put system font_scale`): no clipped
  group letters/icons (#532), no unreachable buttons; restore afterwards.
- X5 TalkBack-style check via UI dumps: main controls have content descriptions
  and roles (#692); list anything unlabeled.
- X6 Rotation and split-screen on feed, topic, composer, Messages thread: no
  lost input, no crash.
- X7 Slow/flaky network (cut the app's network mid-load, mid-send, see
  "Device capabilities a run needs"): error
  states and retry; no duplicate posts/messages after a retry.
- X8 Cold-start time and scroll jank: note anything obviously slow
  (suggestion-level unless severe).
- X9 Exploratory: 20+ minutes using the app like a user would; record anything
  odd.

### T — Two phones (two accounts)

Needs both test phones, each signed in to its own test account: the OnePlus
(Android) as A (FiberSocialTester) and the iPhone 15 as B (testAccount12345).
Both accounts are members of the test group. Run each check in both directions
(A sends, B receives; then B sends, A receives) when one phone runs the
candidate and the other the matching iOS build. Each check is marked `[agent]` or
`[person: reason]`, as in the note at the top: only the iPhone network toggle, VoiceOver
judgement and judging a browser page need a person.

- T1 Private message: A sends B a message from the composer. B: within one
  foreground sync the Messages list shows it at the top with an unread dot, the
  drawer "Messages" entry has its unread dot, and the "New messages" notification
  shows the message text. B opens the conversation: the dot and the drawer dot
  clear on B's side after B reads it; A shows no unread state.
  `[agent]`: send, list, dots, the notification on either phone (Android:
  `dumpsys notification`; iPhone: open the shade with a swipe, read it with
  `elements`/`ui`) and tapping it.
- T2 Topic reply: A replies in a test-group topic. B: after pull-to-refresh the
  reply shows in the right place, the topic's unread count rises by one on the
  feed card, and the "Replies to your topics" notification ("New replies in topics
  you've posted in") shows and opens that topic. Setup: B has posted in that topic
  and has the setting on; without both, no notification is expected. B then opens
  the topic: the count clears. `[agent]`
- T3 New topic: A starts a topic in the test group. B: after refresh it appears
  on the group feed with an unread mark; with "New posts in subscribed groups"
  on and the bell set, the next sync posts "New posts in <group>" and tapping it
  selects the group. `[agent]`
- T4 Block (local only, no Ravelry call): on A, open the "More post options"
  overflow menu on one of B's posts, choose "Block user" and confirm (or Block on
  B's profile; a post has no long-press). A: B's
  posts leave the feed and topic replies, and B's conversation leaves the
  Messages list; Settings → Blocked users lists B. B: nothing changes on B's
  phone (the block is only on A). On A, Unblock from the Blocked users screen:
  B's posts, replies and conversation come back. `[agent]` on both phones (a
  long-press, where a check needs one, is `swipe X Y X Y MS`; only the Messages
  list row has one, for the thread menu).
- T5 Block and message: with B blocked on A, B sends A a message. Expected on A
  (blocked senders are filtered from the notification planner and from the Messages
  list): no "New messages" notification for it, and the conversation is not in the
  list, so there is no row dot. The drawer "Messages" dot does show while B's message
  is unread (a known gap, see #814; not a fail for this release). After Unblock, the conversation and its
  message come back in the list with the unread dot. The unblock does not replay a
  notification for a message that was skipped while blocked; a notification arrives
  only for a message sent after the unblock. `[agent]`
- T6 Report: on A, "Report post" on one of B's test-group posts and "Report
  message" on one of B's messages: each opens its report dialog with the
  Ravelry-on-the-web and "Report to app developer" choices. Choose only the
  Ravelry web option and stop at the browser; never send the developer report
  (it is public, see E6). `[agent]` up to the dialog; `[person: judging the browser
  page]` after the Ravelry web option opens it. Restored dialog (#753): open "Report
  message" from a conversation, rotate (Android) or press Home and `am kill` the app,
  come back: the dialog is still open with its target, not empty or closed.
  `[agent]`
- T7 Chat line, both ways: A sends a line in the test group's chat room. B has the room open:
  the line shows within a few seconds with no refresh, and does not raise a "New messages" chip
  when B is at the bottom (it does when B has scrolled up). Then B sends a line and A sees it the
  same way.
  `[agent]`
- T8 Chat presence: B opens the room: A's "here now" count rises by one within a few seconds
  after the join notice shows (the 60 s heartbeat is the fallback) and the sheet lists B; B
  leaves the room: the count drops again.
  `[agent]`
- T9 Chat block: A blocks B from a line in the room (G5). B sends a line: it does not show on A (no
  chip), and B's phone is unchanged. A unblocks in Settings → Blocked users: B's earlier lines
  show again. `[agent]`

### P — Play open-testing build (owner-run)

Run by the owner on a phone with Play access, after the release candidate has
reached the open testing track.

- P1 Fresh install from the open testing track: Terms gate, login, first feed
  load.
- P2 Play update over the previous Play-installed release (the real user
  path): install the previous release from Play, build up state as in U0,
  let Play update it. Same checks as U1–U4.
- P3 About and Feedback show the release's version line.

### C — Cleanup

- Delete test posts/topics/events you created in the test group where
  possible; list what remains.
- Leave the release candidate installed and signed in to the test account,
  restore phone settings, remove the temporary directory.

## Approving the release

Approve the `android-release` go-live only after the Play open-testing release
has passed Play review and is live. A go-live while it is still in review can
fail at the edit commit. With Managed publishing on, the approval does not
publish: the owner still clicks "Publish changes" in Play Console.

## Report format

1. Artifacts: both APKs' versionName/versionCode/signer digest/sha256; phone
   model and Android version; the phone's state before you started.
2. Results table: every test id with pass / fail / not run (+ reason).
3. Findings, grouped by label (launch blocker, fix in next release, new
   feature idea), each: id, title, steps, expected, actual, evidence (scrubbed
   logcat lines; retraced stack traces), and for upgrade findings which
   setting/state was lost.
4. What you created on Ravelry and whether it was deleted.
