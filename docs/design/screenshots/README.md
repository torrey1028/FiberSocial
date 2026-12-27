# Play Store screenshots

Phone screenshots for the Google Play listing. Captured on 2026-12-26 from a
OnePlus 9 Pro (1080×2412, portrait) running the published release build v1.0.2,
dark theme, signed in as FiberSocialTester. The content is generic: topics and
replies in "FiberSocial App Test Group - super long name on purpose" (replies
from FiberSocialTester and testAccount12345) and messages with torrey1028 and
testAccount12345. The status bar shows the real clock, signal, Wi-Fi and
battery; notifications were cleared and Do Not Disturb was on.

| File | Screen |
|------|--------|
| `android-01-group-feed.png` | Group feed — topic list of the test group. |
| `android-02-topic-thread.png` | Topic thread "Casting on for a first sweater", with posts that alternate between FiberSocialTester and testAccount12345. |
| `android-03-drawer.png` | Side drawer — Posts, Messages and the group list. |
| `android-04-messages.png` | Messages — inbox list. |
| `android-05-conversation.png` | Three-message conversation "Yarn swap" between FiberSocialTester and testAccount12345. |
| `android-06-profile.png` | FiberSocialTester's own profile, with its groups. |

# iOS screenshots

App Store Connect 6.9" iPhone set. Captured on 2026-12-27 from the iPhone 6.9-inch
Simulator (iOS 26.5) at 1320×2868, running the v1.0.2 build from the tag, dark
appearance, signed in as FiberSocialTester. The simulator status bar shows 9:41 with
full signal and a charged battery. The content is the same as the Android set: topics and
replies in "FiberSocial App Test Group - super long name on purpose" and messages with
torrey1028 and testAccount12345.

| File | Screen |
|------|--------|
| `ios-01-group-feed.png` | Group feed — topic list of the test group. |
| `ios-02-topic-thread.png` | Topic thread "Casting on for a first sweater", with posts that alternate between FiberSocialTester and testAccount12345. |
| `ios-03-drawer.png` | Side drawer — Posts, Messages and the group list (scrolled so the test group shows). |
| `ios-04-messages.png` | Messages — inbox list. |
| `ios-05-conversation.png` | Three-message conversation "Yarn swap" between FiberSocialTester and testAccount12345. |
| `ios-06-profile.png` | FiberSocialTester's own profile, with its groups. |

# iPadOS screenshots

App Store Connect 13" iPad set (the app is universal — `TARGETED_DEVICE_FAMILY = "1,2"` — so
Connect requires iPad screenshots alongside the iPhone set). Captured on 2026-12-27 from the
iPad 13-inch Simulator (iOS 26.5) at 2064×2752, running the v1.0.2 build from the tag, dark
appearance, signed in as FiberSocialTester. The iPad status bar shows 9:41 AM and the
real date. The same six screens as the iPhone set. The files carry different
relative times ("4h ago" against "13h ago"), because the shots were taken at different
times.

| File | Screen |
|------|--------|
| `ipad-01-group-feed.png` | Group feed — topic list of the test group. The taller screen also shows older test topics at the bottom: "Notification test 1 - please ignore" and "Device-test-2026-12-18T0654Z" (Ravelry keeps a topic that has replies, even when its posts are deleted), and "Test Topic" and "[iOS] picture icon covers post field". Shipped as is, on the owner's decision. |
| `ipad-02-topic-thread.png` | Topic thread "Casting on for a first sweater". |
| `ipad-03-drawer.png` | Side drawer — Posts, Messages and the full group list. |
| `ipad-04-messages.png` | Messages — inbox list. The taller screen shows the last row, "re: testing" with torrey1028 (preview "FiberSocial v1.0.0 QA test message - please ignore (reply)"). |
| `ipad-05-conversation.png` | Three-message conversation "Yarn swap". |
| `ipad-06-profile.png` | FiberSocialTester's own profile, with its groups. |

# Uploading to App Store Connect

The `ios-*` and `ipad-*` files are uploaded by the `upload-screenshots.yml` workflow (run by hand
from `main`, behind the `ios-release` approval, on the owner's go-ahead). It checks each file's
pixel size (iPhone 1320×2868, iPad 2064×2752) before it uploads, so a replacement must keep
those sizes. The target is the editable App Store version: the run stops if its version is not the
`app_version` input. A version already submitted (waiting for review) is refused, because it is not editable. `overwrite` works only with `set` = both. Precheck is off and nothing is
submitted for review. Each run changes the live listing.
