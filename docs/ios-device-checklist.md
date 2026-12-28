# iOS physical-device verification checklist (#119)

> Every feature or bug-fix PR reviews these checks: it adds a new check, or names and updates the existing check that covers the change.

The simulator can't exercise everything. Run these on a real iPhone once, after
installing via Xcode or TestFlight. Items marked ✅(sim) already passed on the
simulator during #118/#119 and just need a device re-run; 📱 items are
device-only.

## Setup
- [ ] Build to device from Xcode (needs a development team selected — see
      "TestFlight & signing" in `src/platform/ios/README.md`)
- [ ] Log in with Ravelry; browse feed/topics/events ✅(sim). Also after the speed
      changes (#798, #803): My Posts, the Messages list and a conversation load as
      before; edit one of your posts and send a reply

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
      text, and a message that is only a quote still shows the quote
- [ ] Compose a new message and send it
- [ ] Send message from a user's profile opens the composer addressed to that user
- [ ] 📱 A new private message produces a "New messages" notification after the next
      foreground sync (or background refresh), with the reply's own text when it
      opens with a quote (#797); tapping it opens that conversation
- [ ] Settings → "New messages" switch: off stops those notifications, on restores them

## Feed filter

- [ ] Filter and sort (#789): on a group's feed the filter icon opens a sheet with a
      "Show" section (All topics / Unread only). "Unread only" closes the sheet, hides
      read topics and shows a chip under the top bar. Tapping the chip restores all
      topics. With VoiceOver, the icon names the active choice and the chip reads as
      a button
- [ ] Saved choice (#799): "Unread only" survives a force-quit and relaunch. A second
      account starts at its own choice; switching back restores the first. Sign out
      with "erase settings", then sign in: back to "All topics"

## Two phones (needs two accounts)
The iPhone is account B (testAccount12345); the Android phone is account A. Full steps
are in section T of [`android-release-qa-plan.md`](android-release-qa-plan.md).
- [ ] 📱 A message sent from the Android phone arrives with an unread dot and a
      "New messages" notification (T1)
- [ ] 📱 A reply in a test-group topic shows after refresh, with its unread count and
      notification (T2)
- [ ] 📱 Block the other account (long-press a post): its posts and conversation
      vanish here only; Settings → Blocked users lists it; Unblock brings them back
      (T4)

## Composers & uploads
- [ ] Attach image from your projects ✅(sim)
- [ ] Device photo upload: attach → Upload from device → pick a *camera* photo
      (HEIC) → verify the inserted image renders after posting (transcodes to
      JPEG on upload) — sim verified with a JPEG sample ✅(sim)
- [ ] Keyboard behavior in reply/new-topic composers (IME insets, no clipped
      send button)

## Look & feel
- [ ] 📱 With VoiceOver on, a link in a post can be found and opened
- [ ] App icon on the home screen ✅(sim)
- [ ] Light/dark theme + in-app override ✅(sim)
- [ ] Safe areas on the notch/Dynamic Island device (top bar, drawer, FABs)
- [ ] 📱 ProMotion smoothness on 120Hz devices (CADisableMinimumFrameDurationOnPhone is set)
