#!/bin/bash
# Works out what going live ships, for the final tag vX.Y.Z on a commit.
#
# Usage: scripts/release_golive.sh <vX.Y.Z> [<commit>]
#
# <commit> defaults to HEAD. The final tag names no build: it sits on the
# commit of the candidate the owner chose, and that candidate is what ships.
# Needs the tags and origin/release/X.Y (a CI checkout uses fetch-depth: 0).
#
# Rules (each failure prints an ERROR line and exits 1):
#   - the commit is on origin/release/X.Y;
#   - the commit carries exactly one candidate tag of this version, either
#     vX.Y.Z-rc.N or vX.Y.Z-rc.N-ios (the chosen candidate), and no other
#     release tag besides the final tag itself;
#   - a chosen vX.Y.Z-rc.N (both platforms) ships to Android and iOS;
#   - a chosen vX.Y.Z-rc.N-ios (iOS only) ships to iOS, and Android ships the
#     highest both-platform candidate vX.Y.Z-rc.M below N (it must exist);
#   - Android's candidate must be the newest both-platform candidate of the
#     version. Every Android candidate upload replaces the Play `beta` release,
#     and go-live moves a release that is still on `beta`. Play's documentation
#     does not say that a release can reference a bundle that left every track,
#     so a replaced candidate is refused here, before anyone approves.
#
# Prints KEY=VALUE lines (safe to append to $GITHUB_OUTPUT):
#   marketing_version, release_branch, chosen_candidate,
#   android_candidate, android_build_number, ios_candidate, ios_build_number
set -euo pipefail

TAG="${1:-}"
SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
cd "$SCRIPT_DIR/.."
COMMIT="$(git rev-parse --verify "${2:-HEAD}^{commit}")"

derived="$(bash scripts/release_version.sh "$TAG")"
kind="$(sed -n 's/^kind=//p' <<<"$derived")"
if [ "$kind" != final ]; then
    echo "ERROR: $TAG is not a final tag (vX.Y.Z)." >&2
    exit 1
fi
marketing="$(sed -n 's/^marketing_version=//p' <<<"$derived")"
release_branch="$(sed -n 's/^release_branch=//p' <<<"$derived")"

if ! git rev-parse -q --verify "refs/remotes/origin/$release_branch" >/dev/null; then
    echo "ERROR: Branch origin/$release_branch does not exist." >&2
    exit 1
fi
if ! git merge-base --is-ancestor "$COMMIT" "origin/$release_branch"; then
    echo "ERROR: $TAG points at $COMMIT, which is not on origin/$release_branch. Going live uses the commit of a candidate on the release branch." >&2
    exit 1
fi

on_commit="$(git tag --points-at "$COMMIT" 'v[0-9]*' | grep -vxF "$TAG" || true)"
chosen_list="$(grep -E "^v${marketing//./\\.}-rc\.[0-9]+(-ios)?\$" <<<"$on_commit" || true)"
stray="$(grep -vxF -f <(printf '%s\n' "$chosen_list") <<<"$on_commit" | grep -v '^$' || true)"
if [ -n "$stray" ]; then
    echo "ERROR: commit $COMMIT also carries release tag(s) that are not a candidate of $marketing: $(echo $stray). Going live needs a commit that carries exactly one candidate of this version." >&2
    exit 1
fi
count="$(grep -c . <<<"$chosen_list" || true)"
if [ "$count" -ne 1 ]; then
    echo "ERROR: commit $COMMIT carries $count candidate tag(s) of $marketing ($(echo $chosen_list)). $TAG goes on the commit of exactly one candidate (vX.Y.Z-rc.N or vX.Y.Z-rc.N-ios), so the candidate to ship is unambiguous." >&2
    exit 1
fi
chosen="$chosen_list"

if [[ "$chosen" == *-ios ]]; then
    n="${chosen#v$marketing-rc.}"
    n="${n%-ios}"
    android=""
    best=0
    while read -r t; do
        [ -n "$t" ] || continue
        m="${t#v$marketing-rc.}"
        if [[ "$m" =~ ^[0-9]+$ ]] && [ "$m" -lt "$n" ] && [ "$m" -gt "$best" ]; then best="$m"; android="$t"; fi
    done < <(git tag --list "v$marketing-rc.*")
    if [ -z "$android" ]; then
        echo "ERROR: $chosen is iOS only, and $marketing has no both-platform candidate (vX.Y.Z-rc.M) below it for Android to ship. Cut a both-platform candidate first." >&2
        exit 1
    fi
    ios="$chosen"
else
    android="$chosen"
    ios="$chosen"
fi

newest=0
while read -r t; do
    [ -n "$t" ] || continue
    m="${t#v$marketing-rc.}"
    if [[ "$m" =~ ^[0-9]+$ ]] && [ "$m" -gt "$newest" ]; then newest="$m"; fi
done < <(git tag --list "v$marketing-rc.*")
android_n="${android#v$marketing-rc.}"
if [ "$android_n" -lt "$newest" ]; then
    echo "ERROR: Android would ship $android, but v$marketing-rc.$newest (both platforms) is newer. Each Android candidate replaces the earlier one on the Play beta track, so only the newest both-platform candidate can go live on Android. Go live from v$marketing-rc.$newest, or from an iOS-only candidate above it, or cut a new candidate." >&2
    exit 1
fi

bn() { bash scripts/release_version.sh "$1" | sed -n 's/^build_number=//p'; }
echo "marketing_version=$marketing"
echo "release_branch=$release_branch"
echo "chosen_candidate=$chosen"
echo "android_candidate=$android"
echo "android_build_number=$(bn "$android")"
echo "ios_candidate=$ios"
echo "ios_build_number=$(bn "$ios")"
