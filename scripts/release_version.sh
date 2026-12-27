#!/bin/bash
# Single source of truth for release tag forms and build numbers. Used by
# release.sh, the release workflows, the verify-release-tag action and
# app/build.gradle.kts, so the scheme cannot drift between them.
#
# Usage: scripts/release_version.sh <tag>
#
# Tag forms:
#   vX.Y.Z               final tag   (kind=final)
#   vX.Y.Z-rc.N          candidate   (kind=rc)      builds both platforms
#   vX.Y.Z-rc.N-ios      iOS-only candidate (kind=rc-ios)  builds iOS only
#
# Prints KEY=VALUE lines (safe to append to $GITHUB_OUTPUT):
#   kind, marketing_version, build_number, release_branch, rc
#
# build_number = MAJOR*1_000_000 + MINOR*10_000 + PATCH*100 + RC
# (RC is 0 for a final tag). The user-visible version stays X.Y.Z.
set -euo pipefail

TAG="${1:-}"
if [[ "$TAG" =~ ^v([0-9]+)\.([0-9]+)\.([0-9]+)$ ]]; then
    KIND=final
    RC=0
elif [[ "$TAG" =~ ^v([0-9]+)\.([0-9]+)\.([0-9]+)-rc\.([0-9]+)$ ]]; then
    KIND=rc
    RC="${BASH_REMATCH[4]}"
elif [[ "$TAG" =~ ^v([0-9]+)\.([0-9]+)\.([0-9]+)-rc\.([0-9]+)-ios$ ]]; then
    KIND=rc-ios
    RC="${BASH_REMATCH[4]}"
else
    echo "ERROR: '$TAG' is not vX.Y.Z, vX.Y.Z-rc.N or vX.Y.Z-rc.N-ios" >&2
    exit 1
fi
MAJOR="${BASH_REMATCH[1]}"
MINOR="${BASH_REMATCH[2]}"
PATCH="${BASH_REMATCH[3]}"

# Leading zeros would be read as octal by $(( )); a tag like v1.02.0 is also
# a different string for the same version.
for part in "$MAJOR" "$MINOR" "$PATCH" "$RC"; do
    if [[ "$part" =~ ^0[0-9] ]] || [ "${#part}" -gt 4 ]; then
        echo "ERROR: '$TAG' has a number with a leading zero or too many digits." >&2
        exit 1
    fi
done

# Limits: Play's versionCode is an integer of at most 2100000000, so MAJOR
# stays at or below 2099 (2099.99.99-rc.99 packs to 2099999999). MINOR, PATCH
# and RC get two digits each, so any of them above 99 would collide with a
# neighbouring version.
if [ "$MAJOR" -gt 2099 ] || [ "$MINOR" -gt 99 ] || [ "$PATCH" -gt 99 ] || [ "$RC" -gt 99 ]; then
    echo "ERROR: $TAG doesn't fit the build number scheme (MAJOR <= 2099, MINOR, PATCH and RC <= 99)." >&2
    exit 1
fi
if [ "$KIND" != final ] && [ "$RC" -lt 1 ]; then
    echo "ERROR: $TAG: candidate numbers start at 1 (-rc.0 would collide with the final tag's build number)." >&2
    exit 1
fi

BUILD_NUMBER=$((MAJOR * 1000000 + MINOR * 10000 + PATCH * 100 + RC))

# The new scheme starts at 1.0.3. v1.0.2 (build number 1000002, the old
# MAJOR*1_000_000 + MINOR*1_000 + PATCH scheme) is the last number Play and
# Apple have seen, and both need numbers to rise release over release. Any
# version up to 1.0.2 is refused: it was released under the old scheme (or never
# released), and the new scheme would give it a number that looks valid.
if [ $((BUILD_NUMBER - RC)) -le 1000200 ]; then
    echo "ERROR: $TAG is not above v1.0.2. The build number scheme starts at 1.0.3 (1.0.3-rc.1 is 1000301, above v1.0.2's 1000002)." >&2
    exit 1
fi

echo "kind=$KIND"
echo "marketing_version=$MAJOR.$MINOR.$PATCH"
echo "build_number=$BUILD_NUMBER"
echo "release_branch=release/$MAJOR.$MINOR"
echo "rc=$RC"
