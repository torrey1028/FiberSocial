# iOS physical-device verification checklist (#119)

> Every PR that changes what the app does (feat, fix, perf, refactor, chore…) reviews these checks: it adds a new check, or names and updates the existing check that covers the change.
>
> Marks: `[agent]` = an agent can run it with the phone tools (adb/`uiautomator`/`dumpsys` on the OnePlus; `swipe X Y X Y MS` is a long-press on the iPhone, simulator and OnePlus; read notifications by opening the shade and using `elements`/`ui`). `[person: reason]` = needs a human, with the reason. Only these need a person: the iPhone network toggle, VoiceOver judgement, judging a browser page, and the reasons named on the check.

The simulator can't exercise everything. Run these on a real iPhone once, after
installing via Xcode or TestFlight. Items marked ✅(sim) already passed on the
simulator during #118/#119 and just need a device re-run; 📱 items are
device-only.

## Setup
- [ ] Build to device from Xcode (needs a development team selected — see
      "TestFlight & signing" in `src/platform/ios/README.md`)
- [ ] Log in with Ravelry; browse feed/topics/events ✅(sim). Also after the speed
      changes (#798, #803): My Posts, the Messages list and a conversation load as
      before; edit one of your posts and send a reply. The risk of #798 is a stale
      token after an account change: sign out, sign in as the other test account, and
      open Messages and My Posts: they show the new account's data. Then force a token
      refresh (or wait for one): requests still work `[agent]`
- [ ] Feed pull-to-refresh (performance note D7): a pull on a group's feed reloads its topics
      fast, with no group list read. A group joined on the website shows after the drawer's
      pull or a restart, not after a feed pull, and a group left on the website stays selected
      until then (expected).
- [ ] Edit a post: the field fills the screen between the top bar and the keyboard;
      selecting text puts the Copy toolbar below the top bar; Back closes the editor
      and keeps the reply draft and the scroll position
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

- [ ] 📱 **Upgrade test (mandatory, #392/#700):** the App Store's first version
      ("1.0.0") is the same build as GitHub v0.3.3. On a device with that build
      installed from the store or TestFlight (or a v0.3.3 build), sign in to Ravelry,
      then update to the release candidate over it. Never delete the app in between:
      that makes it a fresh install and the test proves nothing. Pass = the app signs
      you out exactly once and shows the notice "Please sign in again to turn on
      Messages."; sign in again works and the same account is selected; force-quit
      and launch twice more, and there is no second sign-out and no notice. Also
      check that group order, theme and notification settings survived the update.
      Fail: crash on launch, still signed in without Messages scope (the Messages
      screen says "Your sign-in predates FiberSocial's permission to read your Ravelry
      messages. Sign out and back in to fix it."), or a second sign-out
      `[person: installing the old store/TestFlight build on the iPhone]`

## Events & notifications (the Android live-test matrix)
- [ ] Notification permission prompt appears after login; Allow ✅(sim)
- [ ] RSVP to a future event → within seconds, Settings→Notifications shows the
      app has pending notifications (or use Xcode's console to see
      "reminders to schedule") ✅(sim)
- [ ] Un-RSVP → reminders cancel ("2 to cancel" in console) ✅(sim)
- [ ] 📱 Leave the app backgrounded across a reminder's fire time (T-24h or
      T-15m before an RSVP'd event) → the local notification fires with the
      shared copy ("Tomorrow" / "Starting in 15 minutes")
- [ ] Notification tap → opens the event detail screen ✅(sim, via test push)
- [ ] 📱 Background App Refresh: with the app backgrounded a few hours (device
      on Wi-Fi/charger helps iOS grant slots), a new event added to one of your
      groups produces a "New event in <group>" notification without opening
      the app. iOS decides the timing; don't expect the exact cadence.
- [ ] 📱 Force-quit the app → confirm background refresh stops (iOS behavior,
      matches the documented limitation) and resumes after next manual open
- [ ] New-event banner while the app is open (foreground presentation) —
      trigger: have another account add an event, then reopen the app
- [ ] Group-posts subscriptions (#510): with "New posts in subscribed groups" on in
      Settings, the bell FAB shows above the calendar on a group's feed; tap to
      subscribe (it fills in). The first sync after subscribing only SEEDS state
      and posts nothing (no backlog); after a new post lands in that group
      following that sync, the next foreground sync posts "New posts in <group>",
      and tapping it selects that
      group's feed. Subscription survives a relaunch; the bell disappears when
      the settings toggle is turned off.

## Messages (TestFlight build)
- [ ] The drawer has a "Messages" entry, with an unread dot while the inbox holds
      anything unread
- [ ] Open a conversation: it lands on the newest message; send a reply
- [ ] Message previews (#797): a Messages list row with several paragraphs shows them
      separated by a space; a reply that quotes an earlier message shows its own
      text, and a message that is only a quote still shows the quote `[agent]`
- [ ] Unread only (#779): the Messages filter icon opens a sheet with "Show" (All
      messages / Unread only) and "Search messages". "Unread only" reloads the list with
      the inbox's unread messages grouped into conversations, shows a chip, and tints the
      icon; with none unread the list says "No unread messages". It survives a
      force-quit and relaunch. The Saved view has no "Show" section, and with Unread
      only on a saved conversation still shows the replies you sent `[agent]`
- [ ] Search (#779): a word, a word with a space or "&", and an accented letter reload
      the list after a pause or the keyboard's search key (inbox and Saved), with a
      "Search: ..." chip. No match says so; the chip clears it; it is not kept after a
      force-quit. With a search or Unread only on, Reply goes to the newest message you
      received in the conversation, and Delete conversation, Save and Move to
      Inbox act on all of it, but only on the messages that are among the newest page
      of each folder (an older conversation is acted on only in part; known limit,
      #821). With VoiceOver the icon names the active choice `[person:
      VoiceOver judgement]`
- [ ] Compose a new message and send it
- [ ] Send message from a user's profile opens the composer addressed to that user
- [ ] 📱 A new private message produces a "New messages" notification after the next
      foreground sync (or background refresh), with the reply's own text when it
      opens with a quote (#797); tapping it opens that conversation `[agent]` (open
      the shade with a swipe, read it with `elements`/`ui`)
- [ ] Settings → "New messages" switch: off stops those notifications, on restores them

## Feed filter

- [ ] Filter and sort (#789, #779): on a group's feed the filter icon opens a sheet with
      "Sort by" (Newest activity / Newest started / Oldest started) and "Show" (All
      topics / Unread only / Started by me). The sheet stays open after a choice. A
      non-default choice shows a chip under the top bar and tints the icon. Tapping a
      chip restores that choice's default `[agent]`. With VoiceOver, the icon names the
      active choices and the chip reads as a button `[person: VoiceOver judgement]`
- [ ] Group feed sort and Show choices (#779), in a group with more than 50 topics:
      "Newest started" lists the newest original post first, "Oldest started" the exact
      reverse, and the next page continues the order with no repeated topic. "Unread
      only" and "Started by me" list only those topics. The pinned section stays above
      the list for every choice, and a pinned topic is not repeated below `[agent]`
- [ ] Empty results and fallback note (#779): "Started by me" in a group where you
      started nothing says "You have not started a topic here" with no note, under the
      pinned section if the group has one. The note "That sort or filter is not available
      right now. Showing the normal list." needs a browse read that fails while the list
      read works, which a tester cannot make; the automated tests cover it. With the
      network cut, picking a sort waits for the request, then the old list and old choice
      are back `[agent]`
- [ ] My Posts group filter and unread only (#779): the My Posts sheet has "Sort by",
      "Show" (All posts / Unread only) and "Group" (All groups, then each of your groups).
      A group lists the topics you posted in there, in the chosen sort, with a chip.
      "Unread only" lists all your unread topics, also those you did not post in, and the
      sheet says so. Both together read "Unread in group" on the chip (both chips show their
      clear icon on a narrow screen, also with a long group name; with a third chip the row
      scrolls), and the sheet says Ravelry lists the unread topics of the group, not
      only the ones you posted in. The next page continues the order with no repeated topic.
      Each chip clears its own choice `[agent]`
- [ ] Drawer sort and unread only (#779): in the drawer, the filter icon next to "Edit"
      opens a sheet with "Sort by" (Custom order, Name A to Z, New activity first) and "Show"
      (All groups, Unread only). Name A to Z lists by name, New activity first puts the groups
      with the unread dot first, Unread only lists the groups with a dot and keeps the group
      you are in. A chip clears a choice. Back to Custom order: your own order is back. With
      another sort or Unread only, "Edit" is greyed out with a line that says why. The first
      group in your custom order stays the default group. The choices survive a force-quit
      and relaunch, per account `[agent]`
- [ ] My Posts empty results and fallback (#779): a group where you have not posted says
      "You have no posts in this group"; "Unread only" with nothing unread says "No unread
      topics" ("No unread topics in this group" with a group). No note shows. The fallback
      note needs a failing browse read, which a tester cannot make; the automated tests
      cover it. With the network cut, picking a group waits, then the old list and old
      choices are back. The choices survive a force-quit and relaunch, per account `[agent]`
- [ ] Saved choice (#799, #779): the sort and Show choices survive a force-quit and
      relaunch, and they apply to every group. A second account starts at "All topics" (or its own
      saved choice); switching back restores the first account's choice. A plain
      sign-out and back in as the same account keeps it. Sign out with "erase
      settings", then sign in: back to "All topics" `[agent]`

## Two phones (needs two accounts)
The iPhone is account B (testAccount12345); the Android phone is account A. Full steps
are in section T of [`android-release-qa-plan.md`](android-release-qa-plan.md).
- [ ] 📱 A message sent from the Android phone arrives with an unread dot and a
      "New messages" notification (T1) `[agent]`
- [ ] 📱 A reply in a test-group topic shows after refresh, with its unread count and
      notification (T2) `[agent]`
- [ ] 📱 Block the other account (a post's "More post options" → "Block user" →
      confirm): its posts and conversation vanish here only; Settings → Blocked users
      lists it; Unblock brings them back (T4). A message from it then gives no
      notification and no row dot (T5). With its message unread, the drawer "Messages"
      dot goes dark on the block, also after a restart, and lights again on Unblock
      (#814) `[agent]`

## Composers & uploads
- [ ] Attach image from your projects ✅(sim)
- [ ] Device photo upload: attach → Upload from device → pick a *camera* photo
      (HEIC) → verify the inserted image renders after posting (transcodes to
      JPEG on upload) — sim verified with a JPEG sample ✅(sim)
- [ ] Back from a reply with text asks before discarding: in a topic type a reply and press
      Back (the top-bar arrow and the edge swipe): "Discard this reply?" shows. Keep editing keeps the
      text; Discard leaves. Back with an empty reply leaves at once. The same for editing your
      own post (change the text, then Back: "Discard this edit?") and for a project comment
      ("Discard this comment?"); a conversation reply already asked
- [ ] A typed reply survives opening a profile or project page from the topic: type a reply (do not
      send), tap the author's name (or a project link in a post), then Back: the text is still there.
      Back out of the topic with Discard, and open it again: the reply is empty
- [ ] Keyboard behavior in reply/new-topic composers (IME insets, no clipped
      send button)

## Look & feel
- [ ] About shows the installed version and build
- [ ] 📱 With VoiceOver on, a link in a post can be found and opened
- [ ] A post over a year old shows its month and year (for example "Mar 2024"), not "104w ago"
- [ ] App icon on the home screen ✅(sim)
- [ ] Light/dark theme + in-app override ✅(sim)
- [ ] Safe areas on the notch/Dynamic Island device (top bar, drawer, FABs)
- [ ] 📱 ProMotion smoothness on 120Hz devices (CADisableMinimumFrameDurationOnPhone is set)
