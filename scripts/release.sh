#!/bin/bash
# Cuts release branches and release tags. Each tag push triggers
# release-android.yml and/or release-ios.yml (see the printed instructions).
#
# Usage:
#   scripts/release.sh --branch 1.1        cut release/1.1 from main (run on main)
#   scripts/release.sh --rc 1.1.0          tag the next candidate v1.1.0-rc.N on release/1.1
#                                          (run on release/1.1) - both platforms
#   scripts/release.sh --rc-ios 1.1.0      tag the next iOS-only candidate v1.1.0-rc.N-ios
#                                          (run on release/1.1) - iOS only
#   scripts/release.sh 1.1.0               tag the final v1.1.0 on main (today's flow;
#                                          refused if v1.1.0 already has candidates)
#
# The "v" prefix on a version is optional. Tag forms, build numbers and
# their limits live in scripts/release_version.sh.
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
cd "$SCRIPT_DIR/.."

usage() {
    sed -n '5,14p' "$0" | sed 's/^# \{0,1\}//' >&2
    exit 1
}

MODE=final
case "${1:-}" in
    --branch) MODE=branch; shift ;;
    --rc) MODE=rc; shift ;;
    --rc-ios) MODE=rc-ios; shift ;;
    -*) usage ;;
esac
[ -n "${1:-}" ] || usage

VERSION="${1#v}"
if [ "$MODE" = branch ]; then
    if ! [[ "$VERSION" =~ ^[0-9]+\.[0-9]+$ ]]; then
        echo "ERROR: '$1' isn't a MAJOR.MINOR version (e.g. 1.1)" >&2
        exit 1
    fi
    IFS=. read -r MAJOR MINOR <<< "$VERSION"
    # Same limits as release_version.sh gives the version parts.
    if [ "$MAJOR" -gt 2099 ] || [ "$MINOR" -gt 99 ]; then
        echo "ERROR: $VERSION doesn't fit the build number scheme (MAJOR <= 2099, MINOR <= 99)." >&2
        exit 1
    fi
    BRANCH_NAME="release/$VERSION"
else
    if ! [[ "$VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
        echo "ERROR: '$1' isn't a MAJOR.MINOR.PATCH version (e.g. 1.2.0)" >&2
        exit 1
    fi
    IFS=. read -r MAJOR MINOR PATCH <<< "$VERSION"
    BRANCH_NAME="release/$MAJOR.$MINOR"
    # Range and "above v1.0.2" checks, before anything touches git.
    bash scripts/release_version.sh "v$VERSION" >/dev/null
fi

if [ -n "$(git status --porcelain)" ]; then
    echo "ERROR: working tree isn't clean. Commit, stash, or discard changes first." >&2
    exit 1
fi

CURRENT="$(git rev-parse --abbrev-ref HEAD)"
if [ "$MODE" = branch ] || [ "$MODE" = final ]; then
    WANT=main
else
    WANT="$BRANCH_NAME"
fi
if [ "$CURRENT" != "$WANT" ]; then
    echo "ERROR: you're on '$CURRENT', not $WANT. Switch to $WANT first." >&2
    exit 1
fi

git fetch origin "$WANT"
LOCAL="$(git rev-parse HEAD)"
REMOTE="$(git rev-parse "origin/$WANT")"
if [ "$LOCAL" != "$REMOTE" ]; then
    echo "ERROR: local $WANT ($LOCAL) doesn't match origin/$WANT ($REMOTE)." >&2
    echo "  Pull the latest $WANT before continuing." >&2
    exit 1
fi

if [ "$MODE" = branch ]; then
    if git ls-remote --exit-code --heads origin "refs/heads/$BRANCH_NAME" >/dev/null; then
        echo "ERROR: $BRANCH_NAME already exists on origin." >&2
        exit 1
    fi
    echo "Cutting $BRANCH_NAME from main at $(git rev-parse --short HEAD) and pushing..."
    git push origin "HEAD:refs/heads/$BRANCH_NAME"
    echo ""
    echo "Pushed $BRANCH_NAME. Next steps:"
    echo "  - Fix PRs for $VERSION target $BRANCH_NAME; the owner merges them."
    echo "  - Each fix also gets a forward-port PR into main."
    echo "  - Cut a candidate: git switch $BRANCH_NAME && git pull && scripts/release.sh --rc $VERSION.<patch>"
    echo "    (the patch is the version to ship, e.g. $VERSION.3; versions up to 1.0.2 are refused)"
    exit 0
fi

# Tags: refs/tags/ explicitly, because a plain `git rev-parse vX.Y.Z` also
# resolves branches named like the tag. `git fetch origin main` above does NOT
# fetch tags created from another machine, so ask the remote directly.
if [ "$MODE" = final ]; then
    TAG="v$VERSION"
    # Mirrors verify-release-tag: a version with candidates is released from
    # one of them, so a rebuilt final tag would carry a lower build number.
    if [ -n "$(git ls-remote --tags origin "refs/tags/$TAG-rc.*")" ]; then
        echo "ERROR: $TAG already has candidate tags on origin. Cut another candidate instead." >&2
        exit 1
    fi
else
    # A candidate for a version whose final tag exists would be a candidate
    # for a version that already shipped (or was tagged for shipping).
    if [ -n "$(git ls-remote --tags origin "refs/tags/v$VERSION")" ]; then
        echo "ERROR: v$VERSION already exists on origin. Cut a candidate for the next version instead." >&2
        exit 1
    fi
    # The next candidate number is one above the highest used in either form
    # (-rc.N and -rc.N-ios share one build number).
    LAST="$(git ls-remote --tags origin "refs/tags/v$VERSION-rc.*" \
        | sed -n 's|.*refs/tags/v[0-9.]*-rc\.\([0-9]*\)\(-ios\)\{0,1\}$|\1|p' | sort -n | tail -1)"
    NEXT=$(( ${LAST:-0} + 1 ))
    # NEXT is one above the highest number in use, so a candidate is always
    # above the earlier ones (verify-release-tag checks the same order in CI).
    TAG="v$VERSION-rc.$NEXT"
    if [ "$MODE" = rc-ios ]; then TAG="$TAG-ios"; fi
    bash scripts/release_version.sh "$TAG" >/dev/null
fi

# One release tag per commit: `git describe` has to resolve the commit to the
# tag a run was started for. A retry of an iOS-only candidate needs a new commit.
HEAD_SHA="$(git rev-parse HEAD)"
ON_COMMIT="$({ git tag --points-at HEAD 'v[0-9]*'
    git ls-remote --tags origin 'refs/tags/v[0-9]*^{}' | sed -n "s|^$HEAD_SHA[[:space:]]*refs/tags/\(.*\)^{}\$|\1|p"
} | sort -u | tr '\n' ' ')"
if [ -n "${ON_COMMIT// /}" ]; then
    echo "ERROR: commit $(git rev-parse --short HEAD) already carries release tag(s): $ON_COMMIT" >&2
    echo "  A commit takes one release tag. Add a new commit (even a small one) and tag that." >&2
    exit 1
fi

if git rev-parse -q --verify "refs/tags/$TAG" >/dev/null; then
    echo "ERROR: tag $TAG already exists locally." >&2
    exit 1
fi
if git ls-remote --exit-code --tags origin "refs/tags/$TAG" >/dev/null; then
    echo "ERROR: tag $TAG already exists on origin." >&2
    exit 1
fi

echo "Tagging $(git rev-parse --short HEAD) as $TAG ($(bash scripts/release_version.sh "$TAG" | sed -n 's/^build_number=/build number /p')) and pushing..."
git tag -a "$TAG" -m "Release $TAG"
if ! git push origin "$TAG"; then
    # Don't leave a stale local tag behind: it would make every retry of this
    # script fail at the exists-locally check above until deleted by hand.
    git tag -d "$TAG" >/dev/null
    echo "ERROR: pushing $TAG failed; removed the local tag so a retry starts clean." >&2
    exit 1
fi

echo ""
case "$MODE" in
    final)
        echo "Pushed $TAG. This triggers the Release Android and Release iOS workflows,"
        echo "which build signed release-candidate builds, run the automated test suites"
        echo "against them, and push them to a QA testing channel:"
        echo "  https://github.com/torrey1028/FiberSocial/releases/tag/$TAG  (marked as a pre-release until promoted)"
        echo ""
        echo "This is NOT live yet. After manual QA passes against the release-candidate"
        echo "build (see docs/android-release-qa-checklist.md / docs/ios-device-checklist.md),"
        echo "approve the android-release / ios-release environment on each run's 'promote'"
        echo "job to push to production and flip the GitHub Release live. iOS App Store"
        echo "submission itself stays a manual App Store Connect step even after approval."
        ;;
    rc)
        echo "Pushed $TAG. This triggers the Release Android and Release iOS workflows:"
        echo "tests, signed builds, the Play open testing track (beta), TestFlight and a"
        echo "GitHub pre-release. A candidate never goes live by itself and has no"
        echo "approval step; going live is a separate owner step on one chosen candidate."
        ;;
    rc-ios)
        echo "Pushed $TAG. This triggers only the Release iOS workflow (tests, signed"
        echo "build, TestFlight upload). Android is not built or uploaded."
        ;;
esac
echo "  https://github.com/torrey1028/FiberSocial/actions/workflows/release-android.yml"
echo "  https://github.com/torrey1028/FiberSocial/actions/workflows/release-ios.yml"
