# Architecture

A short map of the code for new contributors. FiberSocial is a Kotlin
Multiplatform app (Android + iOS) with a shared Compose Multiplatform UI.
Package root everywhere: `com.myhobbyislearning.fibersocial`.

## Layout

```
src/
  common/
    logic/     shared non-UI Kotlin: networking, auth, models, parsing, ViewModels, storage interfaces
    compose/   shared Compose Multiplatform UI (screens, composables)
  platform/
    android/   Gradle root; :app (the Android shell) plus Android-only `actual`s
    ios/       Xcode project, SwiftUI host, iOS-only `actual`s
```

**The Gradle root is `src/platform/android/`, not the repo root.** Its
`settings.gradle.kts` declares three modules and points two of them at directories
outside it:

| Gradle module | Directory | Contents |
|---|---|---|
| `:app` | `src/platform/android/app/` | Android application shell (`MainActivity`, WorkManager, notification receivers) |
| `:common` | `src/common/logic/` | shared logic |
| `:composeApp` | `src/common/compose/` | shared UI |

Platform-specific implementations (`actual` declarations) live next to each
platform, not in `src/common/`: e.g. `src/platform/android/common/androidMain/`,
`src/platform/android/composeApp/androidMain/`, `src/platform/ios/common/iosMain/`,
`src/platform/ios/composeApp/iosMain/`. **Don't add platform-specific code under
`src/common/`.**

## Deliberately simple structure

- **No DI framework.** Plain factory functions in `net/RavelryClients.kt`, assembled
  per platform.
- **No navigation library.** `FeedScreen` (the shared post-login root, in the
  `feed` package of `:composeApp`) switches screens with hand-rolled state.
- **No single shared `App()`.** The post-login root is set up once in Android's
  `MainActivity` and once in iOS's `MainViewController.kt`; both lead to `FeedScreen`.
  If you change wiring in one, check the other.

## Talking to Ravelry

All Ravelry access goes through one class, **`RavelryApiClient`**
(`feed/RavelryApiClient.kt` in `:common`). If you need a new call, add it there
rather than creating another client. It mixes two kinds of access:

- **JSON API** on `https://api.ravelry.com` for most reads and writes.
- **Website pages** on `https://www.ravelry.com`: HTML parsed with Ksoup, plus Rails-style
  form posts (`_method=put|delete` with a scraped `authenticity_token`) for actions
  the JSON API doesn't offer, such as events.

Requests carry an OAuth bearer token (PKCE login, see `auth/`) and, for website
calls, the session cookie captured when the user logs in via the in-app WebView.
The two expire independently, and the cookie can't be refreshed silently, so cookie
expiry means logging in again. Parsers live next to what they parse (e.g.
`events/`, `feed/html/`); network code is tested with Ktor `MockEngine` against
fixtures, never the live site.

## Posts: `PostDocument` and plain-text previews

Post bodies parse into a `PostDocument` (`feed/html/`), a tree of `PostBlock`s and
`Inline`s. `HtmlPostParser` is the single HTML-to-document converter;
`MarkdownPostParser` renders Markdown to HTML and reuses it, so new tag support
belongs in `HtmlPostParser`. `PostBody` (in `:composeApp`) renders the document, for feed
cards and for full topics.

**One function turns inlines into plain text:** `List<Inline>.toPlainText()`
(`feed/html/PlainText.kt`). `previewInlines()` shortens a `PostDocument` to a styled
run, and `messagePreviewText()` (message rows and message notifications) composes it
with `toPlainText()`. Do not write a second flattener. `previewInlines()` runs first on every
preview path, so a change to how `HardBreak`, inline emoji or photos flatten goes in both
`previewInlines()` and `toPlainText()`. A new `Inline` variant is a compile error in
`toPlainText()`, but it must also be handled in `PreviewCollector.transform`, `PostBody`'s
builder and `substituteEmoji`.

## Feature flags

`featureflags/FeatureFlags` is an `expect object` of compile-time switches for
unfinished features (direct messages, the group activity feed). Each is backed by
the platform's debug-build constant (`BuildConfig.DEBUG` on Android,
`Platform.isDebugBinary` on iOS), so those features are present in debug builds and
absent from release/store builds. If a feature seems to be missing, check whether
you're running a release build before "fixing" it.

## Storage and auth

Persistence goes through a small `KeyValueStore` interface (`storage/`) with
per-platform implementations: encrypted SharedPreferences on Android, Keychain and
NSUserDefaults on iOS. Tokens and the session cookie are stored this way
(`auth/KeyValueTokenStorage`). Secrets must never be written to logs.

## Notifications and background sync

The shared logic decides *what* to notify about (`notifications/`: planners, state,
deep links); each platform owns scheduling and delivery. On Android, a WorkManager
periodic worker (`EventSyncWorker` in `:app`) polls for new events and new group
posts and posts the notifications, and alarms drive reminders. On iOS, reminders are OS-scheduled local
notifications, and polling for new events and new group posts runs on every foreground activation plus an
opportunistic background refresh task (`NotificationSync.kt`).

## Tests

Shared logic is tested in `src/common/logic/commonTest/`, UI via Robolectric in
`src/platform/android/composeApp/androidUnitTest/`. iOS-specific code is tested in
`src/platform/ios/composeApp/iosTest/` (Kotlin/Native) and by the hosted XCTests in
`src/platform/ios/FiberSocialTests/`. See
[CONTRIBUTING.md](../CONTRIBUTING.md#tests) for how to run them and the coverage gate.
