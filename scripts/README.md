# Scripts

Run each script from the repository root unless stated. `ios-sim-udid.sh` and `compare_coverage.py` do not depend on the working directory.

| Script | Purpose | Who runs it | Exit codes |
|---|---|---|---|
| `release.sh <version>` | Tag `main` as `vMAJOR.MINOR.PATCH` and push the tag. This starts the release-candidate workflows. | Maintainer, on a clean `main` | 0 = tag pushed; 1 = bad version, dirty tree, wrong branch or tag error |
| `compare_coverage.py LABEL REPORT_XML [BASELINE_XML]` | Compare Jacoco totals with the floors and the baseline. This is the coverage gate. | CI (`tests.yml`) and `src/common/test.sh` | 0 = pass; 1 = regression or below floor; 2 = could not run (missing or corrupt report) |
| `test_compare_coverage.py` | Unit tests for `compare_coverage.py`. Run: `python3 -m unittest scripts/test_compare_coverage.py` | Developer | 0 = pass |
| `check_module_collisions.py` | Fail on a fully-qualified top-level type name that two Android modules both declare. | CI and the release workflow | 0 = no collision; non-zero = collision found |
| `generate_launcher_icons.py` | Render the launcher icons from the SVG art in `docs/design/logo/`. Do not edit the PNGs by hand. | Developer, when the logo changes | 0 = done; non-zero = error |
| `ios-sim-udid.sh` | Print the UDID of an iPhone simulator. It waits for CoreSimulator and creates a device if none exists. | CI (iOS jobs) | 0 = UDID on stdout; 1 = no simulator |
| `ravelry_feedback_to_issues.py` | Copy in-app feedback topics from the Ravelry support group into GitHub issues. Optionally reply on each topic. | Maintainer, by hand. No workflow calls it. | 0 = done; 1 = an issue create or a reply failed; 2 = config, auth or setup error |

**Privacy note for `ravelry_feedback_to_issues.py`:** it copies forum posts and photo links
into **public** GitHub issues. Read the topics first. Do not run it on posts that hold personal data.
