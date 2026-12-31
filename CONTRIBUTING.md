# Contributing to FiberSocial

Thanks for wanting to help! FiberSocial is an unofficial Ravelry client for
Android and iOS, written in Kotlin Multiplatform with Compose Multiplatform. It
is released under the [MIT License](LICENSE); by opening a pull request you agree
your contribution is licensed the same way.

Please also read the [Code of Conduct](CODE_OF_CONDUCT.md). For a map of the code
see [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md).

## What's welcome

- **Bug fixes** and issues labelled
  [`good first issue`](https://github.com/torrey1028/FiberSocial/labels/good%20first%20issue)
  or [`help wanted`](https://github.com/torrey1028/FiberSocial/labels/help%20wanted):
  open a PR any time (after claiming the issue, below).
- **New features**: please open an issue and discuss it first. A PR for a feature
  nobody agreed to is likely to be declined, and we'd hate for you to lose the effort.
- **Docs, tests and refactors** that make the code easier to work on are welcome too.
- Questions that aren't bugs or features: see the support email in the
  [README](README.md#support) (issue chooser links to it).
- Security problems: **don't** open a public issue — see [SECURITY.md](SECURITY.md).

### Claiming an issue

Several people (and the maintainer's AI coding agents) work from the same issue
list. To avoid duplicate work: comment "I'd like to take this" on the issue and
wait for a maintainer to assign it to you. **An assigned issue is taken** — pick
another, or ask in the issue if the assignee has gone quiet.

## Workflow

1. Fork the repo (or, if you have write access, branch directly).
2. Create a feature branch off `main` with a prefix matching the change type:
   `feat/…`, `fix/…`, `chore/…` or `docs/…`.
3. Commit, push the branch, open a pull request **against `main`**. Fill in the
   PR template.
4. **Never push directly to `main`.** Maintainers review and merge; don't merge
   your own PR.
5. Keep PRs focused: one change per PR.

If you use `git worktree` that's fine, but nothing here requires it.

## Setting up

You need:

- **JDK 17 or newer** (the build targets Java 17).
- **Android SDK** with platform **37.1** (`compileSdk` is 37 and `compileSdkMinor` is 1 for every module, set once in
  `gradle/libs.versions.toml`; `minSdk` is 26). Point Gradle at it
  with `ANDROID_HOME` or `sdk.dir=` in `local.properties`. Android Studio
  installs all of this for you.
- Gradle is provided by the wrapper (8.14.4); no separate install.
- For iOS: a Mac with **Xcode 26** (what CI uses; the Compose Multiplatform
  version needs its SDK) and an iOS 16+ simulator runtime.

**The Gradle root is `src/platform/android/`**, not the repo root — run every
`./gradlew` command from there.

```bash
cd src/platform/android
./gradlew assembleDebug        # -> app/build/outputs/apk/debug/app-debug.apk
```

See [`src/platform/android/README.md`](src/platform/android/README.md) and
[`src/platform/ios/README.md`](src/platform/ios/README.md) for installing on an
emulator/device and for the iOS project.

### Logging in with your own Ravelry app

You can build and run **all the unit tests without any credentials**. To actually
log in to the app you need a Ravelry OAuth app of your own (the maintainer's keys
are not shared):

1. Register an app at <https://www.ravelry.com/pro/developer>.
2. Set its redirect URI to exactly `fibersocial://auth/callback`.
3. Put the client id and secret in:
   - **Android:** `src/platform/android/local.properties` (gitignored):
     ```properties
     ravelry.client_id=YOUR_CLIENT_ID
     ravelry.client_secret=YOUR_CLIENT_SECRET
     ```
   - **iOS:** `src/platform/ios/Config.local.xcconfig` (gitignored):
     ```
     RAVELRY_CLIENT_ID = YOUR_CLIENT_ID
     RAVELRY_CLIENT_SECRET = YOUR_CLIENT_SECRET
     ```
4. Build and run. Without credentials the app still runs, but login fails with
   `invalid_client`.

> **Gotcha:** the credentials are compile-time constants that Kotlin inlines into
> call sites. If you add them to `local.properties` *after* an earlier build, run
> `./gradlew clean` before rebuilding, or the stale empty values can stick.

**Never commit your client secret** or any `local.properties` /
`Config.local.xcconfig`. On Android, debug builds install as a separate app
(`com.myhobbyislearning.fibersocial.debug`), so you'll log in again there.

## Tests

From `src/`:

```bash
./test.sh
```

`./test.sh` runs both module scripts. You can also run them one at a time:
`./common/test.sh` and `./platform/android/test.sh`. `common/test.sh` runs the
shared-logic tests (JVM and Android unit tests) and the coverage gate;
`platform/android/test.sh` runs the Compose UI tests (Robolectric) and the app
module's tests. They need `python3`; `gh` is optional (see below). Add tests for
new logic. Network code is tested with Ktor `MockEngine`; no test hits the real
Ravelry.

### The coverage gate

CI fails a PR if JVM coverage of the shared logic module drops against
the baseline from the latest successful `main` run, or falls below an absolute
floor (`scripts/compare_coverage.py`). The Android unit tests run the same
tests and are not coverage-gated. Locally, `common/test.sh` downloads that
baseline with `gh` if it's installed and authenticated; otherwise it warns and
checks only the floor. Two things look like regressions but aren't:

- A comment/KDoc-only diff can print a bogus "regressed" method (line numbers shift),
  but it can't change the totals. If a comment-only PR fails the gate, your branch is
  most likely behind `main` — merge or rebase `main` (PRs into `main` or a feature
  branch only; a `release/*` PR has no ratchet and never takes `main`).
- A few generated default-argument constructors are never executed and are
  uncovered in the baseline too. If a method is uncovered on `main` as well,
  it's pre-existing, not yours.

If the gate fails on a change you're sure can't affect coverage, say so in the PR
and a maintainer will look.

### Module-collision check

If you add or move a top-level class, also run `python3 scripts/check_module_collisions.py`
(CI does): the same class name must not exist in two Gradle modules.

## What CI does with your PR

Tests and Android builds run on pull requests, including from forks, but **with
blank Ravelry credentials** (the real ones are only injected on `main`). APKs from
PR runs therefore install but can't log in. A maintainer verifies login-dependent
changes. First-time contributors' workflows need a maintainer to click "Approve
and run" before CI starts. On PRs, a macOS job runs the shared code's iOS (Kotlin/Native)
tests, so CI can take a while. The full iOS app build and hosted XCTests run on PRs that change an iOS path
(see the `changes` job in `tests.yml`) and on every push to `main`.

Releases, signing keys and CI secrets are **maintainer-only**; contributors never
need them.

## Code conventions

- Logging: `println("FiberSocial: …")` in shared code. Login-flow diagnostics go
  through `DebugLog.log(...)` instead. **Never log a session cookie or token**
  — use `describeSessionCookie` / `describeUrlForLog` where the login code does.
- Keep platform-specific code under `src/platform/<platform>/`, never in
  `src/common/` (see the architecture doc).
- **Scrub personal data from samples and test fixtures.** If you capture a Ravelry
  page or API response as a fixture, replace real usernames, names, venues and
  anything personal with invented ones before committing.
- The changes in the PR description should say how you tested them (emulator,
  simulator, device, unit tests).

## Commit messages

This is a trial. We write commit messages in Simplified Technical English (ASD-STE100):

- Subject: one imperative instruction, under about 60 characters (20 words at most), with the
  conventional prefix (`feat:`, `fix:`, `chore:`, `docs:`).
- Body, only if needed: sentences of 25 words at most, one topic per paragraph. Say what
  changes and why. Use the active voice and simple tenses.
- Keep the articles ("the", "a"). Do not use idioms or phrasal verbs. Keep technical names as they are.
- Use a list for three or more items.

Example:

```
fix: stop the events list from failing on one timeout

The list loaded every group in one call. One slow group made the
whole call fail. Load each group on its own and show the groups that load.
```

## About `CLAUDE.md` and `.claude/`

`CLAUDE.md` and the `.claude/` directory configure the maintainer's AI coding
agents. They're optional reading; **humans can start and end with this file.**
Where the two differ, for contributors this file is what applies.
