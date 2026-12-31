# Android release-candidate QA checklist

> Every PR that changes what the app does (feat, fix, perf, refactor, chore…) reviews these checks: it adds a new check, or names and updates the existing check that covers the change.
>
> Marks: `[agent]` = an agent can run it with the phone tools (adb/`uiautomator`/`dumpsys` on the OnePlus; `swipe X Y X Y MS` is a long-press on the iPhone, simulator and OnePlus; read notifications by opening the shade and using `elements`/`ui`). `[person: reason]` = needs a human, with the reason. Only these need a person: the iPhone network toggle, VoiceOver judgement, judging a browser page, and the reasons named on the check.

Run this against the release-candidate build (the Play Console open testing track,
or the prerelease APK attached to the tag's GitHub Release) before approving
going live with `scripts/release.sh --live <candidate tag>`, and before approving
the `android-release` environment on the final tag's `release-android.yml` run.
Approve the go-live only once the Play open testing (`beta`) release has passed
Play review and is live. A go-live during review can fail at the edit commit.
Automated tests already ran as part of building the candidate — this is what
they can't cover: does it actually behave right on a device.

The exhaustive device test plan (upgrade path, R8 checks, per-screen tests)
is in [`android-release-qa-plan.md`](android-release-qa-plan.md); this checklist
is the quick pass.

## Setup
- [ ] Install the release-candidate build (Play open testing track install, or
      sideload the prerelease APK — `adb install -d` if it needs to go over an
      existing debug/older build)
- [ ] Fresh login with Ravelry works; existing session survives a relaunch

## Core browsing
- [ ] Feed loads and scrolls; post previews render (images, embedded content). Also
      after the speed changes (#798 token kept in memory, #803 parsing off the main
      thread): My Posts, a topic, the Messages list and a conversation load as before.
      The risk of #798 is a stale token after an account change: sign out, sign in as
      the other test account, and open Messages and My Posts: they show the new
      account's data. Then force a token refresh (or wait for one): requests still
      work (see the saved-choice account switch below) `[agent]`
- [ ] Open a topic; posts render fully, reply composer works
- [ ] Back from a reply with text asks before discarding: in a topic type a reply and press
      Back (system Back and the top-bar arrow): "Discard this reply?" shows. Keep editing keeps the
      text; Discard leaves. Back with an empty reply leaves at once. The same for editing your
      own post (change the text, then Back: "Discard this edit?") and for a project comment
      ("Discard this comment?"); a conversation reply already asked `[agent]`
- [ ] A typed reply survives opening a profile or project page from the topic: type a reply (do not
      send), tap the author's name (or a project link in a post), then Back: the text is still there.
      Back out of the topic with Discard, and open it again: the reply is empty `[agent]`
- [ ] Groups list and a group's events/forum load
- [ ] Feed pull-to-refresh (performance note D7): a pull on a group's feed reloads its topics
      fast, with no group list read. A group joined on the website shows after the drawer's
      pull or a restart, not after a feed pull, and a group left on the website stays selected
      until then (expected).
- [ ] Rotation on the feed (performance note D19): rotate the phone (or switch dark mode)
      on a loaded feed. The feed shows no spinner and the app sends no Ravelry requests (watch
      logcat). A sign-out and a new login still load the new account's feed `[agent]`
      Also: put the app in the background, switch dark mode in system Settings, and return
      to the app. The drawer dots refresh on the return (the dots requests appear in logcat)
- [ ] Filter and sort (#789, #779): on a group's feed, the filter icon in the top bar opens
      a bottom sheet with "Sort by" (Newest activity / Newest started / Oldest started)
      and "Show" (All topics / Unread only / Started by me). The sheet stays open after a
      choice, so both can be set. A choice other than the defaults shows a chip under the
      top bar and tints the icon. Tap the chip: that choice is back to its default `[agent]`
- [ ] Group feed sort and Show choices (#779), on a group with more than one page of
      topics (more than 50): choose "Newest started": the list reloads from the top,
      newest original post first (compare with the same group on the Ravelry website,
      Sort "started"). "Oldest started" is the exact reverse. Scroll to the end: the
      next 50 continue the order with no repeated topic. "Newest activity" is the
      normal list again. "Unread only" lists only topics with unread posts, and "Started
      by me" only topics you started. Each shows the unread count and post count on the
      card, and tapping a card opens that topic `[agent]`
- [ ] Pinned topics (#779): in a group that has a pinned topic, the pinned section stays
      above the list for every sort and Show choice, also with "Unread only" and "Started
      by me", and the pinned topic is not repeated in the list below `[agent]`
- [ ] Empty results (#779): "Started by me" in a group where you started no topic, and
      "Unread only" in a group with nothing unread, say so ("You have not started a
      topic here", "No unread topics"), under the pinned section if the group has one.
      They show no note about an unavailable filter `[agent]`
- [ ] Fallback note (#779): a tester cannot make only the browse read fail, so the line
      "That sort or filter is not available right now. Showing the normal list." is
      covered by the automated tests (a 500, a 403, a changed page and a row that cannot
      be read). By hand: with a sort chosen, cut the network for the app and pick another
      sort: the screen waits for the request, then the old list is back with the old
      choice, and no note shows. After the network is back, the sort works. If the
      session had expired, you are asked to sign in instead and no note shows `[agent]`
- [ ] My Posts group filter and unread only (#779): in My Posts, the filter icon opens a
      sheet with "Sort by", "Show" (All posts / Unread only) and "Group" (All groups, then
      each of your groups). Choose a group: the list is that group's topics you posted in,
      the same as Ravelry's "posting" view of that group, in the chosen sort, and the group
      shows as a chip. Choose "Unread only" with all groups: only unread topics, with an
      "Unread only" chip; the sheet says Ravelry lists all your unread topics, not only the
      ones you posted in, so topics of groups you never posted in can show. Choose both: the
      chip reads "Unread in group" (the sheet option reads "Unread topics in this group"),
      both chips show their clear icon on a 360 dp screen, also with a long group name
      (the name is cut with an ellipsis; with a third chip the row scrolls), and the sheet
      says Ravelry lists the unread topics of the group, not only the ones you posted in.
      Scroll to the end of a long view: the next 50 continue the order with no repeated
      topic. Each chip clears its own choice. These choices are apart from the group feed's
      `[agent]`
- [ ] Drawer sort and unread only (#779): in the drawer, the filter icon next to "Edit"
      opens a sheet with "Sort by" (Custom order, Name A to Z, New activity first) and "Show"
      (All groups, Unread only). Name A to Z lists the groups by name, ignoring case. New
      activity first puts the groups with the unread dot first, the others after them, each
      part in your custom order. Unread only lists the groups with a dot, and the group you
      are in stays in the list even without a dot. A choice other than the default shows as
      a chip that clears it. Back to Custom order: the list is the order you had before, not
      the name order. With another sort or Unread only, "Edit" is greyed out and a line says
      it works in custom order with all groups shown; the filter icon is greyed out while
      you edit. The first group in your custom order is still the default group (Back from
      another group goes to it) whatever the view. The choices survive a force-quit and
      relaunch, per account, and a plain sign-out keeps them `[agent]`
- [ ] My Posts empty results and fallback (#779): a group where you have not posted shows
      "You have no posts in this group"; "Unread only" with nothing unread shows "No unread
      topics", and with a group "No unread topics in this group". They show no note about an
      unavailable filter. The note "That sort or filter is not available right now. Showing
      the normal list." needs a browse read that fails while the list read works, which a
      tester cannot make; the automated tests cover it. With the network cut, picking a
      group waits for the request, then the old list and the old choices are back `[agent]`
- [ ] My Posts saved choices (#779): the group and Show choices survive a force-stop and
      relaunch, the first page already shows that view, and a second account has its own.
      A saved group you have left counts as "All groups" `[agent]`
- [ ] Saved choice (#799, #779): choose "Unread only" and "Oldest started", force-stop and
      reopen the app: both choices and their chips are still set, the first page already
      shows that view, and they apply to every group. Switch to a second
      account: it starts at "All topics" (or its own saved choice), and switching back
      restores the first account's choice. Plain sign-out then sign back in as the
      same account: the choice is still set. Sign out with "erase settings" and sign
      in again: back to "All topics" `[agent]`
- [ ] Saved group list (performance note D6): the drawer's groups are kept on the phone.
      After one earlier start with the account signed in, force-stop and reopen: the
      drawer lists the same groups in the same order as soon as the feed shows.
      Join a group on the Ravelry website with the test account (a group the test plan
      allows), then pull the drawer's group list down or force-stop and reopen: after about a second
      the drawer adds it at the end. Leave it on the website: it drops out the same
      way. If it was the selected group, it stays selected until the drawer's pull or a restart,
      not a feed pull (expected; the drawer no longer lists it). Leaving every group on the website shows after the drawer's pull, not after a force-stop alone (the first empty page is not believed) (expected).
      A group renamed on the website shows its new name within a few starts (one
      saved group is checked per start, the oldest first, at most once an hour) `[agent]`

## Messages
- [ ] Conversation list loads and shows unread state correctly
- [ ] Open a conversation, send a reply, mark-as-read updates
- [ ] Compose a new message and send it
- [ ] Messages is on in release builds: the drawer has a "Messages" entry, with an
      unread dot while the inbox holds anything unread
- [ ] Opening a conversation lands on the newest message; its body spinner stays on
      while bodies load and goes off once they have, also after a failed load and a
      retry (#778) `[agent]` (make the failed load by cutting the app's network, see
      the plan's "Device capabilities")
- [ ] Message previews (#797): in the Messages list, a message made of several
      paragraphs shows its parts separated by a space, not run together. A reply that
      quotes an earlier message shows the reply's own text, also in its "New
      messages" notification. A message that is only a quote still shows the quote
      `[agent]`
- [ ] Unread only (#779): in Messages the filter icon opens the "Filter and sort" sheet
      with "Show" (All messages / Unread only) and "Search". Choose "Unread only": the
      list reloads from the top and shows only the inbox's unread messages grouped into
      conversations (a conversation can show fewer messages than the full thread), an
      "Unread only" chip shows and the icon is tinted. With nothing unread the list says
      "No unread messages". The chip clears it. Force-stop and reopen: still set; a second
      account has its own choice. In "Saved" the sheet has no "Show" section, and with
      Unread only on a saved conversation still shows the replies you sent `[agent]`
- [ ] Search (#779): type a word from a message in the sheet's "Search messages" field:
      after a short pause (or the keyboard's search key) the list reloads with the
      messages Ravelry finds, in the inbox and in Saved, and a "Search: word" chip shows.
      A word with a space, "&" or an accented letter works. No match says "No messages
      match ...". The chip clears the search. Blank text lists everything. The search
      is not kept after a force-stop. A blocked sender stays hidden in the results. With
      a search or Unread only on, a conversation shows only the matching messages, but
      Reply goes to the newest message you received in the conversation, and
      Delete conversation, Save and Move to Inbox act on all of it, but only on the
      messages that are among the newest page of each folder (an older conversation
      is acted on only in part; known limit, #821) `[agent]`
- [ ] Send message from a user's profile opens the composer addressed to that user
- [ ] A new private message produces a "New messages" notification, and tapping it
      opens that conversation (message deep link)
- [ ] Settings notification switches ("New messages", "Replies to your topics", "New
      group events", event reminders, "New posts in subscribed groups"): off stops
      that kind of notification, on restores it `[agent]`
- [ ] Settings → "Chat messages" switch ("Lines in a chat room you joined") is shown, starts
      on, and keeps its state after leaving and reopening Settings. It notifies about
      nothing by itself: the opt-in is joining a room (chat-7) `[agent]`

## Group chat
Details are in sections G and T of
[`android-release-qa-plan.md`](android-release-qa-plan.md).
- [ ] The chat button on a group's feed opens the room with its history (a group with no chat
      has no button) (G1) `[agent]`
- [ ] Send a line: it shows with your name and the box clears; a failed send keeps the text (G2)
      `[agent]`
- [ ] Long-press another member's line, its author name and a link inside its text: the menu
      opens; a plain tap on the link still opens it. No menu on your own line or on a join or
      leave notice (G3) `[agent]`
- [ ] Report: both routes open (the Ravelry page, a mail draft without the line text; do not send
      it); "Also block this user" hides the author (G4) `[agent]` `[person: judging the browser page]`
- [ ] Block: the line leaves with no "New messages" chip; Settings → Blocked users → Unblock
      brings it back (G5) `[agent]`
- [ ] Two phones: a line from the other account shows within a few seconds; "here now" follows
      who is in the room (T7, T8) `[agent]`
- [ ] Line times: with the phone in a zone that is not the Ravelry account's zone, a
      line that arrives while the room is open shows its time in the phone's zone. A
      line read from the room's history shows the clock time the Ravelry website shows
      (the account's zone, no date), so history and live lines can differ by the zone
      offset, and a line's time can change when the room is opened again (G7) `[agent]`
- [ ] Join and Leave (G10, a debug build): the chat button shows a "disconnected"
      mark until the room is joined; Join posts no line; with the notification permission
      refused Join says so and does not join; with "Chat messages" off Join joins and says so;
      Leave posts "<name> has left" and "here now" drops (one pass rule: expected about 34 s, also when
      you stay on the chat screen after any leave (the tap, also tapped while the service is still starting, or the notification's Leave): logcat shows no `chat live socket open` and no
      `/users` request after the leave (opening a joined room after 8 h with no activity shows the auto-left notice and stays quiet until Join); a drop later than about 1 minute means the leave request did not work, so record the time;
      still listed after 3 minutes is a hard fail) and logcat shows one "chat leave -> sent for
      room" line; Back and Home while joined do not leave (no chat leave line, neither "-> sent
      for room" nor "request failed"; "here now" still lists the user after the first minute);
      sign-out while joined leaves `[agent]`
- [ ] Chat notifications (G11, a debug build): while joined, a low-importance "In #<group name>"
      notification shows "Live notifications on. Leaves after 8 hours with no activity." with
      a Leave action and no sound; tapping it opens the room; Leave leaves and the notification
      goes `[agent]`
- [ ] A line from another account notifies with the title "<author> in #<group name>" and the
      text; lines stack under one summary; tapping opens the room. Your own lines, join and leave
      notices, blocked users, the room on screen and Settings → "Chat messages" off do not notify
      (with "Chat messages" off the chat button still counts the lines) `[agent]`
- [ ] Chat notifications (G11 (c)): the summary says "N new lines" with N every line posted since
      the room was last opened (three lines, open the room, one more: "1 new line"); five lines in
      a row cause no stall on screen `[agent]`
- [ ] Chat notifications (G11 (k)): a Join refused by the system (notification permission not
      granted yet: tap Join, press Home while the dialog is open, then allow; Android 12 or
      later). Search logcat for `start refused` (the launcher logs `chat room service start
      refused`, the service logs `chat room service foreground start refused`). With either line:
      "Join room" on the screen and no room notification. Without a line: record "not reproduced"
      `[agent]`
- [ ] The group's chat button shows the count of missed lines while joined and the room is not
      on screen (no joins, leaves, own or blocked lines); opening the room clears it `[agent]`
- [ ] The room open on screen uses the one socket of the service: a line shows once and the user
      is listed once in "here now" `[agent]`
- [ ] 8 hours with no activity leave the room by themselves (debug clock or the phone's clock set
      forward 8 h); the notification goes `[agent]`
- [ ] Force-stop from Settings and a reboot do not rejoin: the next start shows "Join room" and
      the "Not joined" mark `[agent]`
- [ ] Wi-Fi off, a line sent by the other account, Wi-Fi on: the line arrives on reconnect and
      notifies once (replay) `[agent]`
- [ ] Swipe the persistent notification away (Android 14 and later) and record whether it goes and
      whether the service keeps running (D1); screen off and `adb shell dumpsys deviceidle
      force-idle`, then a line: record whether it notifies and how late (D2) `[agent]`
- [ ] Return to the room: Back and in again, Home and back (a few seconds and about 2 minutes),
      the screen off and on, and another app on top. A line a second account sent while the
      phone was away shows with no pull to refresh, and the list is at the newest line (or keeps
      your place with "New messages" when scrolled up). Do it once before any live line has
      arrived and once after one has (G9) `[agent]`
- [ ] "Here now" after a quiet period: with the room open for 5 minutes and no line sent, the
      list does not empty and a debug build logs no "unexpected format" line for the users
      call (G8) `[agent]`

## Notifications
- [ ] New-post/reply notification arrives and tapping it opens the right topic
- [ ] With "New posts in subscribed groups" on, the bell FAB appears on a group's feed;
      the first sync after subscribing only seeds state and posts nothing (no
      backlog). Once a new post lands after that sync, the next sync produces a
      "New posts in <group>" notification, and tapping it selects that group.
      Turning the setting
      off hides the bell again.

## Two phones (needs two accounts)
Details, steps and who can run each are in section T of
[`android-release-qa-plan.md`](android-release-qa-plan.md).
- [ ] A message sent from the other phone arrives with an unread dot and a
      "New messages" notification (T1) `[agent]`
- [ ] A reply in a test-group topic shows on the other phone, with its unread count
      and notification (T2) `[agent]`
- [ ] Blocking the other account hides its posts, its messages and their
      notification here only; unblocking brings them back (T4, T5). The drawer
      "Messages" dot still shows while its message is unread (known gap, #814) `[agent]`

## R8 / minified build
The release build is minified (R8) and resource-shrunk. CI only tests the debug
build, so no automated job runs against minified code.
- [ ] Login WebView: Ravelry login page loads, and the OAuth callback
      (`fibersocial://auth/callback`) completes sign-in (fresh install, signed out)
- [ ] Feed and topic parsing: the feed, a topic with several post types (images,
      quotes, emoji, links) and a long topic render; no blank or missing posts
- [ ] Posting works: reply to a topic and start a new topic (the post shows after reload)
- [ ] **Upgrade test (mandatory):** install the **v0.3.3 release build** (not the
      `.debug` app), sign in to Ravelry, then install this candidate over it
      (`adb install -r`, no uninstall). Use the same channel for both installs:
      either v0.3.3's `app-release.apk` from its GitHub Release, then the
      candidate APK; or v0.3.3 from Play, then the update from the Play testing
      track. Never uninstall in between: that makes it a fresh install and the
      test proves nothing. If the install fails with
      `INSTALL_FAILED_UPDATE_INCOMPATIBLE`, stop: the two builds come from
      different channels. The upgrade runs
      `LegacyEncryptedPrefsMigration` under R8 (added in v1.0.0; this candidate
      upgrades from v0.3.3). Pass = the app signs you out
      exactly once and shows the notice "Please sign in again to turn on Messages."
      (#392/#700): a v0.3.3 token always predates the Messages scope, so the sign-out
      is expected, and the notice is the evidence that the migration read the old
      token. Sign in again works with the same account; force-stop and launch twice
      more: no second sign-out and no notice. Fail: a plain login screen without the
      notice (the old token was lost), a crash, still signed in without Messages scope
      (the Messages screen says "Your sign-in predates FiberSocial's permission to
      read your Ravelry messages. Sign out and back in to fix it."), or a second
      sign-out. `[agent]` (adb install over the old build)
- [ ] After that upgrade, stored data written by the old build reads back:
  - [ ] The last destination reopens (group / My Posts / Messages)
  - [ ] No new terms prompt
  - [ ] Blocked users are still listed
  - [ ] No duplicate notifications for events already notified
  - [ ] The theme setting survives
  - [ ] Group order and notification settings survive
- [ ] The logo renders on the login screen and the feed top bar, in light and dark
- [ ] With the app killed, a notification still arrives (WorkManager worker runs
      under R8)
- [ ] Tapping a notification opens the right screen (event, topic, group posts and
      a message notification) from a cold start and with the app open
- [ ] An event reminder fires at its set time (`ReminderReceiver` under R8)
- [ ] After a phone reboot, reminders are rescheduled and still fire
      (`BootReceiver` under R8)
- [ ] After the app update (the upgrade test), reminders set before the update
      still fire
- [ ] Exact alarms (`SCHEDULE_EXACT_ALARM`), on Android 14+, upgrading from v0.3.3:
  - [ ] After the update, "Alarms & reminders" for FiberSocial is OFF (expected)
  - [ ] An event reminder still arrives, possibly a few minutes late
  - [ ] Settings (drawer → Settings) → "Event reminders" shows "Reminders may arrive a few minutes late…"
        with "Open alarm settings"
  - [ ] Tap "Open alarm settings" and allow it. Come back: the line is gone and the
        next reminder fires on time
  - [ ] Revoke it again in system settings (the system stops the app), then open
        the app again: reminders are re-armed (the app re-arms on start), the line
        comes back, and a reminder set before the revoke still fires
  - [ ] With event reminders switched off (drawer → Settings → "Event
        reminders"), the line does not show
- [ ] A photo upload works (pick a photo, post it, it shows in the post)
- [ ] Editing one of your existing posts works and saves the change
- [ ] Edit a post: the field fills the screen between the top bar and the keyboard;
      selecting text puts the Copy toolbar below the top bar; Back closes the editor
      and keeps the reply draft and the scroll position
- [ ] Logcat (`adb logcat`) shows no `ClassNotFoundException`,
      `NoSuchMethodException` or `SerializationException`. Exception names are kept
      readable in release logs, so a miss shows up by name.

## Anything changed since the last release
- [ ] Skim the GitHub Release's auto-generated notes for this tag and spot
      check each listed change/fix actually works as described

## Look & feel
- [ ] About shows the installed version and build
- [ ] With TalkBack on, a link in a post can be found and opened
- [ ] A post over a year old shows its month and year (for example "Mar 2024"), not "104w ago"
- [ ] App icon, light/dark theme (and in-app override) look right
- [ ] No obvious layout breakage on a phone and a tablet/large-screen size, if
      available
