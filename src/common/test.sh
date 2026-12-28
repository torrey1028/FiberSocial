#!/bin/bash
set -e
COMMON_DIR="$(cd "$(dirname "$0")" && pwd)"
REPO_ROOT="$(cd "$COMMON_DIR/../.." && pwd)"
# Explicit --repo target: without it, gh infers the repo from git remotes and
# errors out (or picks a fork) in multi-remote clones — silently, since the
# baseline fetch below deliberately swallows stderr.
REPO="torrey1028/FiberSocial"

# The JVM report task depends on :common:jvmTest, so this runs those tests and
# produces the Jacoco report that the coverage gate reads. The Android unit
# tests run the same commonTest suite on the Android target; they are run here
# too, but only the JVM report is gated (the same split CI uses).
cd "$COMMON_DIR/../platform/android"
./gradlew :common:jvmCoverageReport :common:testAndroidHostTest

JVM_REPORT="$COMMON_DIR/logic/build/reports/jacoco/jvmCoverageReport/report.xml"

# The coverage gate cannot run without python3. Failing here (rather than
# exiting 0) keeps a missing interpreter from passing the gate unchecked.
if ! command -v python3 >/dev/null 2>&1; then
    echo "ERROR: python3 not found — the coverage gate cannot run." >&2
    exit 1
fi

if [ ! -f "$JVM_REPORT" ]; then
    echo "ERROR: expected coverage report not found: $JVM_REPORT" >&2
    echo "       (did a Gradle/AGP upgrade move the report output?)" >&2
    exit 1
fi

# Fetch the coverage baseline CI compares against (published by the latest
# successful main-branch run of tests.yml). Downloads are cached per run ID —
# the baseline only changes when a new main run succeeds. Skipped when gh is
# unavailable/unauthenticated/offline or the artifact doesn't exist yet; the
# absolute coverage floor is still checked then.
BASELINE_DIR="$COMMON_DIR/logic/build/coverage-baseline"
JVM_BASELINE=""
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
    LATEST=$(gh run list --repo "$REPO" --branch main --event push --workflow tests.yml --status success \
        --limit 1 --json databaseId --jq '.[0].databaseId // empty' 2>/dev/null || true)
    if [ -n "$LATEST" ]; then
        if [ "$(cat "$BASELINE_DIR/run-id" 2>/dev/null)" != "$LATEST" ]; then
            rm -rf "$BASELINE_DIR"
            mkdir -p "$BASELINE_DIR"
            gh run download "$LATEST" --repo "$REPO" --name jvm-coverage-baseline \
                --dir "$BASELINE_DIR/jvm" 2>/dev/null || true
            echo "$LATEST" > "$BASELINE_DIR/run-id"
        fi
        if [ -f "$BASELINE_DIR/jvm/report.xml" ]; then
            JVM_BASELINE="$BASELINE_DIR/jvm/report.xml"
        fi
    fi
fi
if [ -z "$JVM_BASELINE" ] && [ "$ON_RELEASE_BRANCH" -ne 1 ]; then
    echo "WARNING: no JVM coverage baseline available (gh missing/offline or no main run yet)." >&2
    echo "         Only the absolute coverage floor is checked." >&2
fi

echo ""
echo "Coverage (common module):"
# Same comparison script CI runs (.github/workflows/tests.yml), so the
# metrics and tolerance cannot drift between the local gate and CI.
COMPARE="$REPO_ROOT/scripts/compare_coverage.py"
REGRESSED=0
SCRIPT_ERROR=0
run_compare() {
    local rc=0
    python3 "$COMPARE" "$@" || rc=$?
    if [ "$rc" -eq 1 ]; then
        REGRESSED=1
    elif [ "$rc" -ne 0 ]; then
        SCRIPT_ERROR=1
    fi
}
run_compare "JVM" "$JVM_REPORT" "$JVM_BASELINE"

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
