# Android release QA test plan

The full device test plan for an Android release candidate. It is longer than
the quick pass in [`android-release-qa-checklist.md`](android-release-qa-checklist.md):
that checklist is what to run before approving `promote`; this plan is the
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
  missing serializers or resources). The R8 mapping is the
  `release-android-mapping` artifact of the release run; use it with `retrace`
  on obfuscated stack traces. Covered by X1.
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
  device only through a secret-typing step of your device tooling. Never print,
  echo, log or commit them, and never put the password in a report, message or
  file. Do not take screenshots or UI dumps while the password field shows it.
  The username is not secret.
- The account may post, reply, delete, comment and create events **only in the
  "FiberSocial test app group"**, and may send direct messages **only to user
  torrey1028**.
- Anything else that writes to Ravelry (posting in other groups, messaging
  anyone else, blocking a real user on Ravelry's side, voting or flagging
  outside the test group, editing the profile, Feedback that posts outside the
  test group): test up to the final send, cancel, and list the step as "not
  run: needs owner OK".
- Messages sent to torrey1028 say they are automated QA for the release (for
  example "FiberSocial vX.Y.Z QA test message – please ignore"). Keep them to a
  few.
- Delete what you create in the test group at the end, where the app or the
  site allows it.

## Device rules

- Use your device tooling / `adb` for every phone action.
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
   release-android.yml --branch vX.Y.Z`) `build-rc` job to finish. If it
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
- The Play testing-track build is tested separately: Play re-signs it, so it
  cannot update or be updated by the GitHub APK.

## Test plan

For each test record: id, result (pass / fail / not run + why), and for a
failure: steps, expected, actual, logcat evidence, label. A test that could not
run is "not run" with the reason, never a pass.

### U — Upgrade path (do first)

- U0 Baseline: record state, then uninstall the release package if present.
  Install the previous release. Log in with the test account. Build up real
  state: reorder groups / choose a starting group, change every notification
  setting from its default, set an in-app theme override, turn on "New posts in
  subscribed groups" for the test group, open a topic so read markers exist,
  schedule an event reminder if the previous release can, leave a draft in a
  composer if it keeps drafts. Note every setting value you changed.
  Force-stop.
- U1 In-place upgrade: `adb install -r` the release candidate over it (no `-d`,
  no uninstall). Must succeed. Launch. Expected: no crash; where the release
  signs the user out once, the text "Please sign in again to turn on Messages."
  (or a clear sign-in prompt); after signing in, the same account is selected
  and Messages works.
- U2 State after upgrade: every setting from U0 survives (group order, starting
  group, notification toggles, theme override, subscribed-group bell, read
  markers, reminders). Any lost setting is a finding (label by impact).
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

### A — Auth and account

- A1 Login via the WebView; the redirect completes inside the app; no external
  browser opens.
- A2 Kill and relaunch: session kept. Reboot the phone (if your tooling allows):
  session kept, sync rescheduled.
- A3 Airplane mode at launch with a session: the app shows an offline/error
  state, keeps the session, recovers when the network returns (#543).
- A4 Sign out: all account state cleared (#557) — feed, Messages, unread dots,
  notifications, drawer. Sign back in: per-account settings come back (#704).
- A5 Sign out during the first feed load (#711) and right after a notification
  sync starts (#712): no account is re-selected.
- A6 Terms gate: decline/back behaviour; accept once.

### F — Feed, groups, topics

- F1 Feed loads, scrolls through several pages (load-more), pull-to-refresh
  (#703) works and shows its indicator.
- F2 Post previews: images (https only, #626), emoji, quotes, links, long posts
  truncated; no raw markup.
- F3 Switch groups from the drawer; group letters/icons; last destination is
  saved after a switch (#669); relaunch returns to it.
- F4 My Posts: pinned topics are not shown there (#735).
- F5 Open a topic: all posts render, images load, links open (LinkAnnotation,
  #694; WebPageScreen), jump-to-unread / read markers, mark-read updates
  counts.
- F6 Reply in a test-group topic; reply appears in the right place (#606); back
  while sending is ignored (#564); discard-draft confirmation (#671).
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

### M — Messages

- M1 Messages list loads, unread state right, pull-to-refresh (#714).
- M2 Open a conversation: it opens at the newest message (#714); the last
  message is not hidden by the reply button (#530).
- M3 Reply to torrey1028; the sent message styles as sent, also after rotation
  (#527); the body of the sent reply shows (#716).
- M4 New message to torrey1028 from the composer and from torrey1028's profile
  (#670 returns to the profile after sending).
- M5 Tap a username in a message → profile (#531).
- M6 New-message link / notification opens the thread (#659); leaving the
  screen drops a parked thread (#732, #662).
- M7 Mark-as-read updates the drawer and list dots; no dot that cannot be
  cleared.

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
  notification opens the thread.
- N5 Event reminder: set one; exact-alarm permission handling (#713) on this
  Android version; it fires at the time; tap opens the event.
- N6 Trigger background sync the way your tooling allows (or wait one cadence);
  no duplicate notifications across syncs; nothing notifies after sign-out.

### E — Events, profiles, projects, other screens

- E1 Events tab: lists across groups; one failing group page still shows the
  rest (#649) if you can provoke it (airplane mode mid-load), otherwise not
  run.
- E2 Event detail; add to calendar (if offered).
- E3 Create an event in the test group, including the venue step; venue failure
  keeps the created event (#634, #621) if you can provoke it; delete it at the
  end.
- E4 User profile (yours and torrey1028's): groups, projects; open a group from
  a profile (#707).
- E5 Project page: photos, comments, Back to the previous project page (#577),
  scroll kept (#618).
- E6 Settings: every row opens and works; About shows the release's version;
  Blocked users screen opens (block/unblock only if local-only, else not run);
  Feedback screen up to Send (send only if it posts to the test group); the
  debug panel is NOT present in release.
- E7 Photo upload in a test-group post (device photo; HEIC if available) — if
  the app offers uploads on Android.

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
- X7 Slow/flaky network (airplane mode toggled mid-load, mid-send): error
  states and retry; no duplicate posts/messages after a retry.
- X8 Cold-start time and scroll jank: note anything obviously slow
  (suggestion-level unless severe).
- X9 Exploratory: 20+ minutes using the app like a user would; record anything
  odd.

### C — Cleanup

- Delete test posts/topics/events you created in the test group where
  possible; list what remains.
- Leave the release candidate installed and signed in to the test account,
  restore phone settings, remove the temporary directory.

## Report format

1. Artifacts: both APKs' versionName/versionCode/signer digest/sha256; phone
   model and Android version; the phone's state before you started.
2. Results table: every test id with pass / fail / not run (+ reason).
3. Findings, grouped by label (launch blocker, fix in next release, new
   feature idea), each: id, title, steps, expected, actual, evidence (scrubbed
   logcat lines; retraced stack traces), and for upgrade findings which
   setting/state was lost.
4. What you created on Ravelry and whether it was deleted.
