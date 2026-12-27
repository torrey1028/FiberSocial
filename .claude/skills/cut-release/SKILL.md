---
name: cut-release
description: Cut a FiberSocial release branch, candidates and the go-live tag, and understand the versionCode packing scheme plus its dev-build "downgrade" trap. Use when asked to "cut a release", "tag a release", "publish a new version", or when a dev build won't install over a tagged one.
---

# Cut a release

> **Maintainer-only.** Cutting a release needs push rights for tags, the signing keys, store accounts and CI secrets that only the maintainer holds. Contributors: don't run this; open a PR and the maintainer releases.

Releases are **manual tags**, not per-commit. A version is stabilised on a `release/X.Y` branch and tested as **candidates** (`vX.Y.Z-rc.N`). Push a candidate tag — CI builds a signed build on each platform, runs the automated test suites against it, and pushes it to a QA testing channel. A candidate never goes live (issue #265). After manual QA the owner **goes live from one chosen candidate** with `scripts/release.sh --live vX.Y.Z-rc.N`, which tags the final `vX.Y.Z` on that candidate's commit; the final builds nothing and waits for a GitHub Environment approval. See root `CLAUDE.md`'s "Versioning & cutting a release" for the full flow.

## Release branches and candidates

```bash
scripts/release.sh --branch 1.1     # on main: cut release/1.1 (owner says X.Y is feature-complete)
scripts/release.sh --rc 1.1.0       # on release/1.1: tag the next v1.1.0-rc.N, both platforms
scripts/release.sh --rc-ios 1.1.0   # on release/1.1: next v1.1.0-rc.N-ios, iOS only (Apple-feedback fixes)
scripts/release.sh --live v1.1.0-rc.2   # any checkout: tag v1.1.0 on that candidate's commit, no rebuild
```

Every candidate and the final need `release-notes/X.Y.Z.txt` (English, ≤ 500 characters, one text for all stores: a headline paragraph, a few bullets, then "Also new" with more bullets, no line for expected behaviour; template in `release-notes/README.md`). An agent drafts it in a PR into `release/X.Y`, the owner edits it there. It is read from the commit that ships, so a change after a candidate means a new candidate.

- Fix PRs for a release go to `release/X.Y` (the owner merges them), and each gets a forward-port PR into `main`. Never commit to a release branch yourself.
- A candidate builds both platforms (`-rc.N`) or iOS only (`-rc.N-ios`), uploads to Play `beta` / TestFlight / a GitHub prerelease, and has no approval job. `verify-release-tag` requires the commit to be on `origin/release/X.Y`. `-rc.N` and `-rc.N-ios` share one number: `release.sh` picks the next one.
- Build number = `MAJOR*1_000_000 + MINOR*10_000 + PATCH*100 + RC` (Android `versionCode`, iOS `CFBundleVersion`); `versionName` stays `X.Y.Z`. MINOR, PATCH, RC ≤ 99; nothing at or below 1.0.2. `scripts/release_version.sh <tag>` prints the derivation; run it to check a tag.
- **Going live.** The final `vX.Y.Z` goes on the commit of exactly one candidate on `release/X.Y` (`release.sh --live` does it and refuses anything else; a final on `main` is refused). It never rebuilds: its own number (e.g. 1010000) is below its candidates'. A chosen `-rc.N` ships to both platforms. A chosen `-rc.N-ios` ships to iOS, and Android ships the newest both-platform candidate below it. Per platform: Android moves the candidate's release from Play `beta` to `production` (with Managed publishing on, the owner then clicks "Publish changes" in Play Console) and creates the GitHub release `--latest`; iOS creates the App Store version with the candidate's build and the notes, and the owner submits it by hand (screenshots are not automated). Both behind the `android-release` / `ios-release` approval. A candidate is refused once the final exists. **Android can go live only from the newest both-platform candidate**: each Android upload replaces the Play `beta` release, so `release.sh --live` and `plan` refuse an older one (cut a new candidate instead). `plan` also refuses a candidate whose build run did not succeed. The notes of the commit the final sits on go to the GitHub release and Play production, so for an iOS-only choice they must be true for both platforms.
- **A newer both-platform candidate, even a failed one, blocks the older ones.** Android can go live only from the newest both-platform candidate, so after a failed newer candidate cut a new one. If `plan` refuses a final tag, delete the final tag on `origin` too (`git push origin :refs/tags/vX.Y.Z`), not only locally. `plan` checks for a successful `build-rc` run on the candidate's own commit.
- **One candidate tag per commit** (the go-live final is the one exception: it shares its commit with its candidate). `release.sh` refuses to tag a commit that already has a `v*` release tag, annotated or lightweight, local or on origin (`git describe` must resolve to the tag that started the run). A retry of an iOS-only candidate needs a new commit. A release branch cut at an already-tagged commit needs a new commit before its first candidate.
- **One pending run per concurrency group.** Pushing several candidate tags within about 40 minutes (a macOS run takes about 37) can cancel a waiting run or make it fail the order check (a run that starts after a higher candidate tag exists is refused). Space the tags out, or push the next one after the earlier runs finish.
- **A release branch must contain the release scripts and workflows** (`scripts/release*.sh`, `release-android.yml`, `release-ios.yml`, `.github/actions/verify-release-tag`): a tag push runs the workflows from the tagged commit. `release/1.0` (cut at v1.0.2) has the old files, so a candidate tag there starts no run and gives no message. Bring the files in with their own PR first, and forward-port later changes to them to every open release branch.

## Store-impact check (before going live)

A candidate is not promoted until its store-impact list is cleared. Each `build-rc` run writes the list to its job summary (`scripts/store_impact.sh auto <candidate tag>`: the diff since the last final tag, as a checklist pointing at sections of `docs/store-declarations.md`). To run it by hand: `scripts/store_impact.sh v1.0.2 HEAD`. It never fails, and its checks are text searches, so read the diff behind each item.

For every item: compare the code with the section in `docs/store-declarations.md`, check the answer in Play Console / App Store Connect where the section says so, and check that `legal/` (privacy policy, child-safety page) still agrees. Fix a wrong page or answer first; a page change is a PR into `release/X.Y` and so a new candidate. Update `docs/store-declarations.md` (and its "last checked" line) when a fact changed. Only then tell the owner the candidate can be approved. The owner approves; you never approve the environment gates.

## Fast path: candidate, QA, go live

From a clean `release/1.4`, up to date with `origin` and holding `release-notes/1.4.0.txt`:

```bash
scripts/release.sh --rc 1.4.0          # tags v1.4.0-rc.1 and pushes it
```

Each candidate tag triggers `release-android.yml` and `release-ios.yml`: tests, signed build, and a QA channel (Android: a `--prerelease` GitHub Release plus Play's open testing track `beta`; iOS: App Store Connect/TestFlight, where the QA internal group gets it by automatic distribution). Run manual QA (`docs/android-release-qa-checklist.md` / `docs/ios-device-checklist.md`) on the build, and clear the store-impact list in the run summary (section above). Then:

```bash
scripts/release.sh --live v1.4.0-rc.1  # tags v1.4.0 on that commit; builds nothing
```

The final tag runs a `plan` job (checks the tag) and a `go-live` job per platform, paused on the `android-release` / `ios-release` approval. Approving them moves the Android release to Play `production` (then the owner's "Publish changes" click if Managed publishing is on) and publishes the GitHub release `--latest`, and prepares the App Store version with the candidate's build. iOS App Store submission stays a manual step.

### Preconditions

- `--branch`, `--rc`, `--rc-ios`: clean working tree, on the right branch (`main` for `--branch`, `release/X.Y` for the others), `HEAD` equal to `origin`'s branch, version fits the packing scheme and is above 1.0.2, the commit carries no release tag yet. A candidate also needs `release-notes/X.Y.Z.txt`.
- `--live`: the candidate tag exists on origin, its commit is on `origin/release/X.Y` and carries only that candidate tag, `release-notes/X.Y.Z.txt` is valid on it, and `vX.Y.Z` does not exist yet. It needs no particular checkout.

**GOTCHA:** pushing a *tag* is the one sanctioned exception to "never push to main"; the tag's commit already went through a PR into a release branch. All *code* lands via PRs first. See the **fibersocial-git-workflow** skill.

## Store listing (screenshots and description)

The screenshots, the feature graphic and the description in `docs/design/` reach the stores through the "Update store listing" workflow (`upload-screenshots.yml`; `workflow_dispatch` from `main` only). Inputs: `store` (`ios`, `android`, `both`), `part` (`screenshots`, `description`, `both`), `app_version` (iOS only), `overwrite` and `set` (iOS screenshots only; `overwrite` only with `set` = `all`, the run fails otherwise). iOS runs behind the `ios-release` approval, Android behind `android-release`. Run it on the owner's go-ahead; for iOS, after the `ios-release` go-live job has created the App Store version and before the owner submits it. **Each run changes a live listing; you never dispatch it yourself.**

- iOS: `fastlane deliver` 2.243.0. Targets the editable version and fails if that is not `app_version`. Sizes: iPhone 6.9" 1320x2868 (`ios-*`), medium iPhone 1206x2622 or 1179x2556 (`iphone-medium-*`), iPad 13" 2064x2752 (`ipad-*`). The description comes from the App Store block of `docs/design/screenshots/store-listing.md` and is set by one API PATCH (only `description`); deliver runs for screenshots only, with `--skip_metadata`, because its metadata upload would delete a phased release. Never submits for review.
- Android: `fastlane supply`. Six `android-0*.png` phone screenshots and `docs/design/logo/feature-graphic.png`, and the Google Play full description (short description only when recorded). No binary, release or track change. Managed publishing holds the change until the owner clicks "Publish changes" in Play Console. The service account may need "Manage store presence".
- Release notes are not part of it: the release workflows set them from `release-notes/X.Y.Z.txt`.
- Unverified until the first run per store: see CLAUDE.md. Check each listing after the first run.

## versionCode packing

`src/platform/android/app/build.gradle.kts` derives the version **only when HEAD sits exactly on a `vX.Y.Z` or `vX.Y.Z-rc.N` tag** (a final never builds, so in practice a candidate) (`git describe --tags --exact-match --match 'v[0-9]*.[0-9]*.[0-9]*'`), by calling `scripts/release_version.sh`:

```
versionCode = MAJOR * 1_000_000 + MINOR * 10_000 + PATCH * 100 + RC     (RC = 0 for a final tag)
versionName = "MAJOR.MINOR.PATCH"
```

Any non-tagged (ordinary dev) build gets `versionCode = 1` and the git-hash `versionName`.

**TRAP — versionCode must strictly increase release-over-release.** Android's in-place upgrade install refuses to install a lower `versionCode` over a higher one, and Play refuses a used one. **Never tag a lower version after a higher one has shipped.** The two-digit minor/patch/rc fields mean out-of-range components would collide (`v1.2.100` would equal `v1.3.0`); the script's range check exists to catch exactly this.

**TRAP — the dev-build downgrade.** The derivation keys off the **commit, not the build type**. If you run a debug `./deploy.sh` build while HEAD happens to sit on a release tag, that debug build inherits the big tag-derived `versionCode` (e.g. `1_004_000`). The **next** ordinary dev build drops back to `versionCode = 1`, so installing it looks like a downgrade to Android. This is why `deploy.sh` installs with `adb install -r -d` (allow version downgrade). If a plain `adb install` ever fails with an `INSTALL_FAILED_VERSION_DOWNGRADE`, this is why.

## Release signing

The signed APK needs a keystore plus the `release.*` keys in `src/platform/android/local.properties`:

- `release.store.file` (path **relative to `src/platform/android/`**)
- `release.store.password`
- `release.key.alias`
- `release.key.password`

**GOTCHA — no keys means UNSIGNED, not a failure.** `app/build.gradle.kts` only creates the `release` signing config when `release.store.file` is set and non-blank; otherwise `assembleRelease` still succeeds but emits `app-release-unsigned.apk` (unsigned) instead of `app-release.apk`. A missing signing config produces a silently-unsigned artifact, not an error.

**GOTCHA — the keystore file does NOT travel with a worktree.** Both `local.properties` and the `*.keystore`/`*.jks` file are gitignored, so a fresh `git worktree add` checkout has neither. **Copy** the keystore in from an existing checkout — **do not regenerate it.** A new keystore has a different signature and cannot upgrade-install over an app signed by the old key. To inspect `local.properties` for the `release.*` keys without dumping the secret into the transcript:

```bash
sed -n 's/=.*/=<redacted>/p' src/platform/android/local.properties
```

Never `cat`/`Read`/`echo` `local.properties` — it holds `ravelry.client_secret`. See the **build-and-run** skill for the full `local.properties`/keystore setup.

CI supplies all of this from repo secrets (`RELEASE_KEYSTORE_BASE64` + password/alias/key-password), so you rarely build a signed release by hand — the tag push does it. `release-android.yml` **hard-fails** if any required secret is missing (unlike `android-build.yml`, which soft-skips release signing).

## Public download link

```
https://github.com/torrey1028/FiberSocial/releases/latest/download/app-release.apk
```

GitHub resolves `releases/latest` to whichever release was most recently marked `--latest`. **This updates only when the Android `go-live` job runs** — not on a candidate push (a `--prerelease`) and not on ordinary pushes to `main`. The final's release carries the chosen candidate's APK and AAB.

## After tagging

`scripts/release.sh` pushes the tag and then hands off to CI — it does **not** wait for the build. After a candidate tag, hand the printed run URLs to the user: it only builds a candidate, and the owner decides whether to go live. After `--live`, remind the user that the `go-live` jobs wait for the `android-release` / `ios-release` approval, that Play needs the "Publish changes" click (Managed publishing) and that the App Store submission is manual. Do not merge, approve those environment gates, or manually publish anything yourself.
