#!/bin/bash
set -e
ANDROID_DIR="$(cd "$(dirname "$0")" && pwd)"
REPO_ROOT="$(cd "$ANDROID_DIR/../../.." && pwd)"
REPO="torrey1028/FiberSocial"
cd "$ANDROID_DIR"

# Runs the unit tests, then the Jacoco reports, then the same coverage gate CI runs
# (.github/workflows/android-build.yml): a floor and a ratchet against the baseline
# of the latest successful main run, for :composeApp and :app.
./gradlew :composeApp:testAndroidHostTest :app:testDebugUnitTest
./gradlew --continue :composeApp:debugUnitTestCoverageReport :app:debugUnitTestCoverageReport \
    -x :composeApp:testAndroidHostTest -x :app:testDebugUnitTest

# The gate cannot run without python3. Fail here: exiting 0 would pass it unchecked.
if ! command -v python3 >/dev/null 2>&1; then
    echo "ERROR: python3 not found — the coverage gate cannot run." >&2
    exit 1
fi

# Baseline: the artifacts of the latest successful main run of android-build.yml,
# cached per run ID. Skipped when gh is missing, offline or has no artifact yet;
# the absolute floor is still checked then.
BASELINE_DIR="$ANDROID_DIR/build/coverage-baseline"
LATEST=""
# On a release branch the baseline is skipped: a PR into release/* is floor-only in CI
# (the coverage-gate action skips the main baseline), so only the floors apply.
# Detected when the branch is release/*, when its upstream is origin/release/* (a fix/<slug>
# branch cut from a release branch), or when COVERAGE_BASE=release is set (explicit opt-in).
# The upstream rule holds only until the first `git push -u` (it then points at the branch's own
# origin/<branch>), so a release fix branch should export COVERAGE_BASE=release.
# main and feature branches never match, so their ratchet is unchanged.
ON_RELEASE_BRANCH=0
case "$(git rev-parse --abbrev-ref HEAD 2>/dev/null || true)" in release/*) ON_RELEASE_BRANCH=1 ;; esac
case "$(git rev-parse --abbrev-ref '@{upstream}' 2>/dev/null || true)" in origin/release/*) ON_RELEASE_BRANCH=1 ;; esac
[ "${COVERAGE_BASE:-}" = "release" ] && ON_RELEASE_BRANCH=1
if [ "$ON_RELEASE_BRANCH" -eq 1 ]; then
    echo "On a release/* branch: skipping the main coverage baseline, only the absolute floor is checked."
elif command -v gh >/dev/null 2>&1; then
    LATEST=$(gh run list --repo "$REPO" --branch main --event push --workflow android-build.yml --status success \
        --limit 1 --json databaseId --jq '.[0].databaseId // empty' 2>/dev/null || true)
    if [ -n "$LATEST" ] && [ "$(cat "$BASELINE_DIR/run-id" 2>/dev/null)" != "$LATEST" ]; then
        rm -rf "$BASELINE_DIR"
        mkdir -p "$BASELINE_DIR"
        gh run download "$LATEST" --repo "$REPO" --name composeapp-coverage-baseline \
            --dir "$BASELINE_DIR/composeApp" 2>/dev/null || true
        gh run download "$LATEST" --repo "$REPO" --name app-coverage-baseline \
            --dir "$BASELINE_DIR/app" 2>/dev/null || true
        echo "$LATEST" > "$BASELINE_DIR/run-id"
    fi
fi

# Same comparison script CI runs, so the metrics, floors and tolerance cannot drift.
COMPARE="$REPO_ROOT/scripts/compare_coverage.py"
REGRESSED=0
SCRIPT_ERROR=0
run_compare() {
    local label="$1" report="$2" baseline=""
    if [ "$ON_RELEASE_BRANCH" -ne 1 ] && [ -f "$BASELINE_DIR/$label/report.xml" ]; then
        baseline="$BASELINE_DIR/$label/report.xml"
    fi
    if [ -z "$baseline" ] && [ "$ON_RELEASE_BRANCH" -ne 1 ]; then
        echo "WARNING: no $label coverage baseline available. Only the absolute floor is checked." >&2
    fi
    local rc=0
    if [ ! -f "$report" ]; then
        echo "ERROR: expected coverage report not found: $report" >&2
        SCRIPT_ERROR=1
        return
    fi
    python3 "$COMPARE" "$label" "$report" $baseline || rc=$?
    if [ "$rc" -eq 1 ]; then
        REGRESSED=1
    elif [ "$rc" -ne 0 ]; then
        SCRIPT_ERROR=1
    fi
}
echo ""
echo "Coverage (composeApp and app modules):"
run_compare composeApp "$REPO_ROOT/src/common/compose/build/reports/jacoco/debugUnitTestCoverageReport/report.xml"
run_compare app "$ANDROID_DIR/app/build/reports/jacoco/debugUnitTestCoverageReport/report.xml"

if [ "$SCRIPT_ERROR" -ne 0 ]; then
    echo ""
    echo "Coverage comparison could not run (see ERROR above) — this is NOT a coverage regression." >&2
    exit 1
fi
if [ "$REGRESSED" -ne 0 ]; then
    echo ""
    echo "Coverage regressed vs the main baseline, or fell below the absolute floor. CI checks the same, except a PR into release/* (floor only)." >&2
    exit 1
fi
