#!/bin/bash
# Cuts release branches, candidate tags and the go-live tag. Each tag push
# triggers release-android.yml and/or release-ios.yml (see the printed text).
#
# Usage:
#   scripts/release.sh --branch 1.1        cut release/1.1 from main (run on main)
#   scripts/release.sh --rc 1.1.0          tag the next candidate v1.1.0-rc.N on release/1.1
#                                          (run on release/1.1) - both platforms
#   scripts/release.sh --rc-ios 1.1.0      tag the next iOS-only candidate v1.1.0-rc.N-ios
#                                          (run on release/1.1) - iOS only
#   scripts/release.sh --live v1.1.0-rc.2  go live from that candidate: tag v1.1.0 on its commit
#                                          (any checkout; no rebuild)
#
# The "v" prefix on a version is optional. Tag forms, build numbers and
# their limits live in scripts/release_version.sh. A candidate and the final
# need release-notes/X.Y.Z.txt (see release-notes/README.md).
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
cd "$SCRIPT_DIR/.."

usage() {
    sed -n '5,16p' "$0" | sed 's/^# \{0,1\}//' >&2
    exit 1
}

MODE=""
case "${1:-}" in
    --branch) MODE=branch; shift ;;
    --rc) MODE=rc; shift ;;
    --rc-ios) MODE=rc-ios; shift ;;
    --live) MODE=live; shift ;;
    -*) usage ;;
esac
[ -n "$MODE" ] || usage
[ -n "${1:-}" ] || usage

if [ "$MODE" = live ]; then
    # The argument names the candidate to ship, not the final tag.
    CANDIDATE="v${1#v}"
    if ! [[ "$CANDIDATE" =~ ^v([0-9]+\.[0-9]+\.[0-9]+)-rc\.[0-9]+(-ios)?$ ]]; then
        echo "ERROR: '$1' isn't a candidate tag (vX.Y.Z-rc.N or vX.Y.Z-rc.N-ios)." >&2
        exit 1
    fi
    VERSION="${BASH_REMATCH[1]}"
    FINAL="v$VERSION"
    bash scripts/release_version.sh "$CANDIDATE" >/dev/null
    bash scripts/release_version.sh "$FINAL" >/dev/null
    IFS=. read -r MAJOR MINOR PATCH <<< "$VERSION"
    BRANCH_NAME="release/$MAJOR.$MINOR"

    git fetch -q origin "+refs/heads/$BRANCH_NAME:refs/remotes/origin/$BRANCH_NAME"
    git fetch -q --tags origin
    if ! git ls-remote --exit-code --tags origin "refs/tags/$CANDIDATE" >/dev/null; then
        echo "ERROR: candidate tag $CANDIDATE does not exist on origin." >&2
        exit 1
    fi
    if git ls-remote --exit-code --tags origin "refs/tags/$FINAL" >/dev/null \
        || git rev-parse -q --verify "refs/tags/$FINAL" >/dev/null; then
        echo "ERROR: $FINAL already exists. A version goes live once." >&2
        exit 1
    fi
    SHA="$(git rev-parse --verify "refs/tags/$CANDIDATE^{commit}")"
    # Same checks the Release workflows run on the pushed final tag.
    PLAN="$(bash scripts/release_golive.sh "$FINAL" "$SHA")" || exit 1
    bash scripts/release_notes.sh "$VERSION" "$SHA"
    echo ""
    echo "Going live with $FINAL on commit ${SHA:0:8} (candidate $CANDIDATE). No rebuild:"
    echo "  Android ships $(sed -n 's/^android_candidate=//p' <<<"$PLAN") (versionCode $(sed -n 's/^android_build_number=//p' <<<"$PLAN"))"
    echo "  iOS ships     $(sed -n 's/^ios_candidate=//p' <<<"$PLAN") (build $(sed -n 's/^ios_build_number=//p' <<<"$PLAN"))"
    echo "Tagging and pushing..."
    git tag -a "$FINAL" "$SHA" -m "Release $FINAL (live from $CANDIDATE)"
    if ! git push origin "$FINAL"; then
        git tag -d "$FINAL" >/dev/null
        echo "ERROR: pushing $FINAL failed; removed the local tag so a retry starts clean." >&2
        exit 1
    fi
    echo ""
    echo "Pushed $FINAL. This triggers the Release Android and Release iOS workflows. They build"
    echo "nothing: each runs a go-live job that waits for approval of the android-release /"
    echo "ios-release environment. After you approve:"
    echo "  Android: the candidate's release moves from Play beta to production (with Managed"
    echo "           publishing it then waits for your 'Publish changes' click) and the GitHub"
    echo "           release $FINAL is created and marked latest."
    echo "  iOS:     App Store Connect gets version $VERSION with the candidate's build and its"
    echo "           What's New text. You submit it for review yourself."
    echo "  https://github.com/torrey1028/FiberSocial/actions/workflows/release-android.yml"
    echo "  https://github.com/torrey1028/FiberSocial/actions/workflows/release-ios.yml"
    exit 0
fi

if [ "$MODE" = branch ]; then
    VERSION="${1#v}"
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
    VERSION="${1#v}"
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
if [ "$MODE" = branch ]; then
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
    echo "  - Add release-notes/$VERSION.<patch>.txt for the version to ship (release-notes/README.md)."
    echo "  - Cut a candidate: git switch $BRANCH_NAME && git pull && scripts/release.sh --rc $VERSION.<patch>"
    echo "    (the patch is the version to ship, e.g. $VERSION.3; versions up to 1.0.2 are refused)."
    echo "    If the branch tip already carries a release tag (main was tagged there), the first"
    echo "    candidate needs a new commit on the branch first: a commit takes one candidate tag."
    exit 0
fi

# Candidates. Tags: refs/tags/ explicitly, because a plain `git rev-parse vX.Y.Z`
# also resolves branches named like the tag. `git fetch origin main` above does
# NOT fetch tags created from another machine, so ask the remote directly.
# A candidate for a version whose final tag exists would be a candidate for a
# version that already shipped (or was tagged for shipping).
if [ -n "$(git ls-remote --tags origin "refs/tags/v$VERSION")" ]; then
    echo "ERROR: v$VERSION already exists on origin. Cut a candidate for the next version instead." >&2
    exit 1
fi
bash scripts/release_notes.sh "$VERSION"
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

# One release tag per commit: `git describe` has to resolve the commit to the
# tag a run was started for. A retry of an iOS-only candidate needs a new commit.
# On origin, any tag line at this commit counts: a lightweight tag points at the
# commit itself, an annotated one shows up as a peeled `^{}` line.
HEAD_SHA="$(git rev-parse HEAD)"
ON_COMMIT="$({ git tag --points-at HEAD 'v[0-9]*'
    git ls-remote --tags origin 'refs/tags/v[0-9]*' | sed -n "s|^$HEAD_SHA[[:space:]]*refs/tags/\(.*\)\$|\1|p" | sed 's/\^{}$//'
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
    rc)
        echo "Pushed $TAG. This triggers the Release Android and Release iOS workflows:"
        echo "tests, signed builds, the Play open testing track (beta), TestFlight and a"
        echo "GitHub pre-release. A candidate never goes live by itself and has no"
        echo "approval step. To go live from a candidate after QA:"
        echo "  scripts/release.sh --live $TAG"
        ;;
    rc-ios)
        echo "Pushed $TAG. This triggers only the Release iOS workflow (tests, signed"
        echo "build, TestFlight upload). Android is not built or uploaded."
        echo "To go live from this candidate after QA: scripts/release.sh --live $TAG"
        echo "(Android then ships the newest both-platform candidate below it)."
        ;;
esac
echo "  https://github.com/torrey1028/FiberSocial/actions/workflows/release-android.yml"
echo "  https://github.com/torrey1028/FiberSocial/actions/workflows/release-ios.yml"
