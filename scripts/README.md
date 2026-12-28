# Scripts

Run each script from the repository root unless stated. `ios-sim-udid.sh` and `compare_coverage.py` do not depend on the working directory.

| Script | Purpose | Who runs it | Exit codes |
|---|---|---|---|
| `release.sh --branch X.Y \| --rc X.Y.Z \| --rc-ios X.Y.Z \| --live vX.Y.Z-rc.N` | Cut `release/X.Y`, tag the next candidate on it, or go live: tag `vX.Y.Z` on a chosen candidate's commit. Each tag push starts the release workflows. | Maintainer | 0 = pushed; 1 = bad version, dirty tree, wrong branch, missing notes or tag error |
| `release_version.sh <tag>` | Print the kind, version and build number of a release tag. The one source for tag forms. | `release.sh`, workflows, Gradle | 0 = printed; 1 = bad tag |
| `release_golive.sh <vX.Y.Z> [commit]` | Work out which candidate builds a final tag ships to Android and iOS, and refuse a commit that is not exactly one candidate on the release branch. | `release.sh --live`, `verify-release-tag` | 0 = printed; 1 = refused |
| `release_notes.sh <X.Y.Z> [commit]` | Check `release-notes/X.Y.Z.txt` (exists, 1 to 500 characters). | `release.sh`, `verify-release-tag` | 0 = ok; 1 = missing or invalid |
| `play_go_live.py` | Move a release from the Play `beta` track to `production` with the release notes. No upload. | `release-android.yml` go-live job | 0 = moved; non-zero = error |
| `asc_release.py go-live \| testflight-notes` | Prepare the App Store version with the candidate's build and "What's New" (never submits), or set TestFlight "What to Test". | `release-ios.yml` | 0 = done; 1 = error |
| `test_release_go_live.py` | Tests for the go-live scripts. Run: `python3 -m unittest scripts/test_release_go_live.py` | Developer, CI (`tests.yml`) | 0 = pass |
| `store_impact.sh <prev-tag\|auto> [<ref>]` | Print a checklist of store declarations (Play Data safety, App Store privacy labels, `legal/`, permissions, screenshots) to re-check for the range prev-tag..ref, pointing at sections of `docs/store-declarations.md`. Informs only. | `release-android.yml` and `release-ios.yml` (`build-rc`), maintainer | 0 = printed (even with items); 2 = bad argument |
| `test_store_impact.py` | Tests for `store_impact.sh` against a scratch repository. Run: `python3 -m unittest scripts/test_store_impact.py` | Developer, CI (`tests.yml`) | 0 = pass |
| `compare_coverage.py LABEL REPORT_XML [BASELINE_XML]` | Compare Jacoco totals with the floors and the baseline. This is the coverage gate. | CI (`tests.yml`) and `src/common/test.sh` | 0 = pass; 1 = regression or below floor; 2 = could not run (missing or corrupt report) |
| `test_compare_coverage.py` | Unit tests for `compare_coverage.py`. Run: `python3 -m unittest scripts/test_compare_coverage.py` | Developer | 0 = pass |
| `check_module_collisions.py` | Fail on a fully-qualified top-level type name that two Android modules both declare. | CI and the release workflow | 0 = no collision; non-zero = collision found |
| `generate_launcher_icons.py` | Render the launcher icons from the SVG art in `docs/design/logo/`. Do not edit the PNGs by hand. | Developer, when the logo changes | 0 = done; non-zero = error |
| `ios-sim-udid.sh` | Print the UDID of an iPhone simulator. It waits for CoreSimulator and creates a device if none exists. | CI (iOS jobs) | 0 = UDID on stdout; 1 = no simulator |
| `ravelry_feedback_to_issues.py` | Copy in-app feedback topics from the Ravelry support group into GitHub issues. Optionally reply on each topic. | Maintainer, by hand. No workflow calls it. | 0 = done; 1 = an issue create or a reply failed; 2 = config, auth or setup error |

**Privacy note for `ravelry_feedback_to_issues.py`:** it copies forum posts and photo links
into **public** GitHub issues. Read the topics first. Do not run it on posts that hold personal data.
