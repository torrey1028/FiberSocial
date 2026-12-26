---
name: fibersocial-orient
description: Entry-point map of the FiberSocial Kotlin Multiplatform (Android+iOS) Ravelry client — its layout, module wiring, and architecture — plus a router to the right sibling skill. Load this FIRST when starting any task here and you are unsure where code lives or which skill to use.
---

# FiberSocial — orientation & router

Kotlin Multiplatform (Android + iOS) Ravelry client. Package root everywhere:
`com.myhobbyislearning.fibersocial`. App id: `com.myhobbyislearning.fibersocial`. GitHub repo:
`torrey1028/FiberSocial`. No npm / Node / TypeScript. No version catalog.

**Android package ids differ by build type:** release is `com.myhobbyislearning.fibersocial` (the published app), debug is `com.myhobbyislearning.fibersocial.debug`. Before `adb shell pm clear` or `adb uninstall`, use the debug id unless you mean the published app — clearing the release id wipes its data.

## The one structural fact that trips everyone

**The Gradle root is NOT the repo root.** Run every `./gradlew`, `./deploy.sh`,
and test script from `src/platform/android/` (repo root has no `gradlew`).

`src/platform/android/settings.gradle.kts` declares 3 modules and repaths two of
them out of the android dir:

| Gradle module | Actual directory | What it is |
|---|---|---|
| `:app` | `src/platform/android/app/` | Android application shell (`MainActivity`) |
| `:common` | `src/common/logic/` (repathed) | Shared non-UI Kotlin (net, auth, feed API, models, html parsing) |
| `:composeApp` | `src/common/compose/` (repathed) | Shared Compose Multiplatform UI |

KMP targets & source sets (both shared modules):
- `:common`: `jvm()`, `androidTarget()`, `iosArm64()`, `iosSimulatorArm64()`;
  source sets `commonMain / androidMain / iosMain / jvmMain` (per-target test
  source sets exist in the KMP hierarchy, but only `commonTest` holds test code).
  Exports XCFramework `FiberSocialCommon`.
- `:composeApp`: `commonMain / androidMain / iosMain`; tests in `commonTest`,
  `androidHostTest` (Robolectric Compose UI), `iosTest`.

## Folder-structure convention (issue #217)

The repo-relative directory tree groups code by **what it is** (shared logic vs
shared UI) at the top, then by **platform** underneath — never the other way
round:

```
src/
  common/
    logic/    <- :common module: commonMain, commonTest, jvmMain
    compose/  <- :composeApp module: commonMain, commonTest
  platform/
    android/
      app/                 <- :app module (Android-only, no KMP)
      common/androidMain/       <- :common's Android actuals
      composeApp/androidMain/   <- :composeApp's Android actuals
      composeApp/androidUnitTest/
    ios/
      common/iosMain/          <- :common's iOS actuals
      composeApp/iosMain/       <- :composeApp's iOS actuals
      composeApp/iosTest/
      FiberSocial.xcodeproj/, FiberSocialTests/  <- native iOS project (unchanged)
```

**Placement rules for new code:**
- Shared, non-UI Kotlin (models, API calls, parsing, storage interfaces) that
  both platforms use unchanged → `src/common/logic/commonMain/`.
- Shared Compose UI (screens, composables) that both platforms render →
  `src/common/compose/commonMain/`.
- Kotlin behind `expect`/`actual` that's genuinely Android-only → `src/platform/android/common/androidMain/`
  (non-UI) or `src/platform/android/composeApp/androidMain/` (UI). Same pattern
  for iOS under `src/platform/ios/`.
- Code specific to the `:app` shell (Android application/manifest wiring, not
  KMP) → `src/platform/android/app/`.
- **Never add platform-specific code back into `src/common/`** — if it needs an
  `actual` declaration or a platform API, it belongs under `src/platform/<platform>/`.

Each Gradle module's `build.gradle.kts` lives inside its own `projectDir` (a
Gradle requirement — see `src/common/logic/build.gradle.kts` /
`src/common/compose/build.gradle.kts`). None of these locations match Kotlin's
`<projectDir>/src/<sourceSetName>/kotlin` convention, so **every source root is listed once, in
`src/platform/android/gradle/source-roots.properties`** (`<module>.<sourceSet>=<path from the
repo root>`). To add or move a source root, change that file only. Three things read it:
the `fibersocial.kmp-library` convention plugin (`src/platform/android/build-logic`) adds each
root with `kotlin.srcDir(...)`; `:common`'s Jacoco report; and `scripts/check_module_collisions.py`.
Do not call `kotlin.setSrcDirs(...)` in a module: it replaces the whole source-dir list and
silently wipes generated directories other plugins register (this broke `:composeApp`'s Compose
Resources `Res` accessors once). The default `src/<set>/kotlin` stays on the list and stays empty.

The same `build-logic` included build holds the shared Android/Kotlin settings (compileSdk,
minSdk, Java 17, iOS framework targets, Robolectric resources). Add a setting there, not in a module.

**TRAP:** most `git worktree add` traps, secret handling, and background-build
rules live in the sibling skills below and in `CLAUDE.md` — read them, don't guess.

## Deliberately no-framework architecture

This project hand-rolls things a bigger app would pull a library for. Do not go
looking for the library — it isn't there.

- **No DI framework.** Manual factory functions in
  `src/common/logic/.../net/RavelryClients.kt` (`ravelryAuthRepository(...)`,
  `ravelryApiClient(...)`), assembled per platform (Android `FeedAndroidViewModel`,
  iOS `app/IosModels.kt`).
- **No navigation library.** Navigation is hand-rolled `remember { mutableStateOf(...) }`
  flags inside `FeedScreen` (e.g. `selectedTopic`, `showSettings`, `composingTopic`,
  `eventsGroup`) switched with `when`. No NavHost, no routes.
- **One post-auth root: `App()`.** `app/App.kt` in `src/common/compose` holds the theme, the
  terms gate, the login web view, session expiry and `FeedScreen`, for both platforms. The
  platform files (`MainActivity.kt`, `MainViewController.kt`) only build the `AppHost` and
  the models (`FeedScreenModels` and `AppStores`, from #638). Change post-login wiring in
  `App.kt`; change a platform file only for a platform seam.

## Two headline API truths

1. **Half real JSON API, half HTML scraping.** The single central client
   `src/common/logic/.../feed/RavelryApiClient.kt` (a thin facade of one-line
   delegates to the per-domain `*Api` classes) talks to TWO hosts:
   `RAVELRY_API_BASE_URL = https://api.ravelry.com` (JSON API, most reads) and
   `RAVELRY_WWW_URL = https://www.ravelry.com` (website HTML scraped with Ksoup, plus
   Rails "web-protocol" form POSTs with `_method=put|delete` + scraped
   `authenticity_token` for actions the JSON API doesn't expose — joins, leaves,
   deletes, events).
2. **Every request carries BOTH a Bearer token AND a session cookie.** There is
   no Ktor Auth plugin — each call hand-attaches `Authorization: Bearer <token>`
   (OAuth, from `TokenStorage`) *and* a `Cookie:` header (session cookie captured
   at WebView login). The two are refreshed independently; **the cookie does NOT
   auto-refresh** (issue #61) — cookie expiry forces a full re-login.

## Key files (quick reference)

| Path (under repo root) | What |
|---|---|
| `src/platform/android/settings.gradle.kts` | module→dir repathing; start here to understand layout |
| `src/platform/android/{build.gradle.kts, app/build.gradle.kts}` | Android build + versionCode/versionName derivation |
| `src/common/logic/build.gradle.kts` | KMP targets, coverage report tasks |
| `src/common/compose/build.gradle.kts` | Compose MP source sets |
| `src/common/logic/.../net/RavelryClients.kt` | manual DI factories |
| `src/common/logic/.../feed/RavelryApiClient.kt` | Public API facade: one-line delegates to the domain `internal class XApi` (`groups/`, `forum/`, `events/`, `messages/`, `projects/`, `profile/`, `upload/`) |
| `src/common/logic/.../net/` | Shared transports (`RavelryJsonTransport`, `RavelryWebTransport`) and `RavelryEndpoints` (every path, once) |
| `src/common/logic/.../feed/models/` | `@Serializable` domain models (`Topic`, `Post`, `Group`, ...) |
| `src/common/logic/.../feed/html/` | `PostDocument` + `HtmlPostParser` / `MarkdownPostParser` |
| `src/common/logic/.../auth/` | OAuth PKCE, `AuthRepository`, token storage |
| `src/common/compose/.../feed/FeedScreen.kt` | shared feed UI + hand-rolled nav (inside `App()`) |
| `src/common/compose/.../feed/PostBody.kt` | rich renderer for card + full post |
| `src/platform/android/app/.../MainActivity.kt` | Android entry: builds the `AppHost` and models, calls `App()` |
| `src/platform/ios/composeApp/iosMain/.../app/MainViewController.kt` | iOS entry: builds `IosAppHost` and models, calls `App()` |
| `src/platform/android/{deploy.sh, test.sh}` | device deploy / test entry points |
| `scripts/compare_coverage.py`, `scripts/release.sh` | coverage gate / release tagging |

## Router — pick your next skill

- **Build / install / run on device or simulator** (gradle from
  `src/platform/android`, `local.properties`, BuildConfig-inlining trap,
  background builds) → the **build-and-run** skill.
- **Run tests / satisfy the coverage gate** (from `src/`: `./common/test.sh &&
  ./platform/android/test.sh`, Jacoco baseline, false
  positives) → the **test-and-coverage** skill.
- **Add a Ravelry endpoint or scraping action** (JSON recipe vs web-protocol
  pattern, models, `RavelryJsonTransport` / `RavelryEndpoints`, `MockEngine` tests) → the
  **add-ravelry-endpoint** skill.
- **Work on feed/post rendering** (`PostDocument`, the single `toPlainText()`
  flattener, `PostBody`, which HTML/Markdown source wins) → the
  **feed-rendering** skill.
- **Cut a versioned release** (`scripts/release.sh`, tag→CI, versionCode rules)
  → the **cut-release** skill.
- **Any git action — branch, worktree, PR, update-a-PR** (never push to `main`,
  never merge into `main`, worktree-first) → the **fibersocial-git-workflow** skill.
- **Secrets, signing, deploy gotchas, logging conventions** not covered above →
  the project **`CLAUDE.md`** (source of truth for policy).

Keep this skill as the hub. Depth lives in the sibling skills — jump there rather
than expecting full detail here.
