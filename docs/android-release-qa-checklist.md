# Android release-candidate QA checklist

> Every feature or bug-fix PR reviews these checks: it adds a new check, or names and updates the existing check that covers the change.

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
      thread): My Posts, a topic, the Messages list and a conversation load as before
- [ ] Open a topic; posts render fully, reply composer works
- [ ] Groups list and a group's events/forum load
- [ ] Filter and sort (#789): on a group's feed, the filter icon in the top bar opens
      a bottom sheet with a "Show" section (All topics / Unread only) and no "Sort by"
      section. Choose "Unread only": the sheet closes, read topics disappear, an
      "Unread only" chip shows under the top bar, and the icon is tinted. Tap the chip:
      all topics are back and the chip is gone
- [ ] Saved choice (#799): choose "Unread only", force-stop and reopen the app: the
      choice and chip are still set, and it applies to every group. Switch to a second
      account: it starts at "All topics" (or its own saved choice), and switching back
      restores the first account's choice. Plain sign-out then sign back in as the
      same account: the choice is still set. Sign out with "erase settings" and sign
      in again: back to "All topics"

## Messages
- [ ] Conversation list loads and shows unread state correctly
- [ ] Open a conversation, send a reply, mark-as-read updates
- [ ] Compose a new message and send it
- [ ] Messages is on in release builds: the drawer has a "Messages" entry, with an
      unread dot while the inbox holds anything unread
- [ ] Opening a conversation lands on the newest message; its body spinner stays on
      while bodies load and goes off once they have, also after a failed load and a
      retry (#778)
- [ ] Message previews (#797): in the Messages list, a message made of several
      paragraphs shows its parts separated by a space, not run together. A reply that
      quotes an earlier message shows the reply's own text, also in its "New
      messages" notification. A message that is only a quote still shows the quote
- [ ] Send message from a user's profile opens the composer addressed to that user
- [ ] A new private message produces a "New messages" notification, and tapping it
      opens that conversation (message deep link)
- [ ] Settings → "New messages" switch: off stops those notifications, on restores them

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
      "New messages" notification (T1)
- [ ] A reply in a test-group topic shows on the other phone, with its unread count
      and notification (T2)
- [ ] Blocking the other account hides its posts and messages here only; unblocking
      brings them back (T4, T5)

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
      different channels. This is the first release that runs
      `LegacyEncryptedPrefsMigration`, and it runs under R8. Pass = **still signed
      in** after the upgrade. A run without a crash proves nothing: a failed
      migration wipes the old file and silently signs the user out. One exception
      is expected once (#392/#700): the app may show the notice "Please sign in again
      to turn on Messages." That prompt must appear at most once. After signing in,
      it must not come back: force-stop and launch twice more, and there is no second
      sign-out. After the notice, signing in again works and the same account is
      selected. If the Messages screen instead shows "Your sign-in
      predates FiberSocial's permission to read your Ravelry messages. Sign out and
      back in to fix it.", that is a failure: report it.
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
- [ ] Logcat (`adb logcat`) shows no `ClassNotFoundException`,
      `NoSuchMethodException` or `SerializationException`. Exception names are kept
      readable in release logs, so a miss shows up by name.

## Anything changed since the last release
- [ ] Skim the GitHub Release's auto-generated notes for this tag and spot
      check each listed change/fix actually works as described

## Look & feel
- [ ] With TalkBack on, a link in a post can be found and opened
- [ ] App icon, light/dark theme (and in-app override) look right
- [ ] No obvious layout breakage on a phone and a tablet/large-screen size, if
      available
