#!/bin/bash
# Lists the store declarations to re-check for a release (store-impact check).
#
# Usage: scripts/store_impact.sh <prev-tag|auto> [<ref>]
#
#   <prev-tag>  the tag of the last release that went live (a final tag, for
#               example v1.0.2). `auto` picks the highest final vX.Y.Z tag whose
#               version is below the version of <ref> (a tag name like
#               vX.Y.Z-rc.N counts as X.Y.Z), on any branch, no ancestry needed.
#               A <ref> that is not a version tag (HEAD) takes the highest final.
#               A fix forward-ported to main that an older line's hotfix
#               already cleared is listed again; that only over-reports.
#   <ref>       what the release ships (default HEAD, for a candidate its tag).
#
# Compares <prev-tag>..<ref> for changes that can make a store declaration
# wrong: Google Play Data safety, content rating, App Store privacy labels,
# the privacy policy, the child-safety page, permissions and usage strings,
# screenshots. Prints a Markdown checklist, each item pointing at a section of
# docs/store-declarations.md. The checks are text searches, so they over-report
# (a match is a prompt to look, not a finding) and can miss a change that uses
# other words (for example a write sent through a helper not named post*/submit*).
# Read the diff of anything marked, and the release notes.
#
# It informs and never blocks: the exit status is 0 whether or not a trigger
# matched. A bad argument exits 2 (workflows run it with `|| true`).
set -uo pipefail

PREV="${1:-}"
REF="${2:-HEAD}"
if [ -z "$PREV" ]; then
    echo "Usage: scripts/store_impact.sh <prev-tag|auto> [<ref>]" >&2
    exit 2
fi
SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
cd "$SCRIPT_DIR/.." || exit 2

if ! git rev-parse --verify --quiet "$REF^{commit}" >/dev/null; then
    echo "ERROR: '$REF' is not a commit." >&2
    exit 2
fi
if [ "$PREV" = auto ]; then
    # Version of the ref: from the tag name when REF is a tag (vX.Y.Z or vX.Y.Z-rc.N). Any
    # other ref (HEAD, a branch) has no version, so every final tag counts.
    REF_VER="$(echo "${REF#refs/tags/}" | sed -nE 's/^v([0-9]+\.[0-9]+\.[0-9]+).*/\1/p')"
    PREV=""
    while read -r t; do
        if [ -z "$REF_VER" ] ||
            { [ "${t#v}" != "$REF_VER" ] &&
              [ "$(printf '%s\n%s\n' "${t#v}" "$REF_VER" | sort -V | head -1)" = "${t#v}" ]; }; then
            PREV="$t"
            break
        fi
    done < <(git tag --list 'v[0-9]*.[0-9]*.[0-9]*' --sort=-v:refname | grep -E '^v[0-9]+\.[0-9]+\.[0-9]+$')
    if [ -z "$PREV" ]; then
        echo "## Store-impact check"
        echo ""
        echo "No earlier final tag found below the version of $REF, so there is nothing to compare."
        echo "Go through every section of docs/store-declarations.md by hand."
        exit 0
    fi
fi
if ! git rev-parse --verify --quiet "$PREV^{commit}" >/dev/null; then
    echo "ERROR: '$PREV' is not a commit." >&2
    exit 2
fi

DOC="docs/store-declarations.md"
SHORT_REF="$(git rev-parse --short "$REF^{commit}")"
SHORT_PREV="$(git rev-parse --short "$PREV^{commit}")"

# Source files that ship (tests, fixtures and build output do not).
SHIP=(':(exclude)*Test*' ':(exclude)*/test/*' ':(exclude)*/build/*' ':(exclude)docs/*')
SRC=('src/*.kt' 'src/*.swift' 'src/*.xml' 'src/*.plist')

# added_lines <pathspec...>: added lines of PREV..REF in those paths, without the diff marker.
added_lines() {
    git diff -U0 --no-color "$PREV" "$REF" -- "$@" | grep -E '^\+[^+]' | sed 's/^+//; s/^[[:space:]]*//'
}
# added_files <pathspec...>: files added between PREV and REF.
added_files() {
    git diff --name-only --diff-filter=A "$PREV" "$REF" -- "$@"
}
changed_files() {
    git diff --name-only "$PREV" "$REF" -- "$@"
}
# hosts <commit>: web hosts named in shipped source files at that commit.
hosts() {
    git grep -hoE 'https?://[A-Za-z0-9.-]+' "$1" -- 'src/*.kt' 'src/*.swift' 'src/*.xml' 'src/*.plist' \
        ':(exclude)*Test*' ':(exclude)*/test/*' ':(exclude)*/build/*' 2>/dev/null |
        sed -E 's#^https?://##' | grep -Ev '^(schemas\.android\.com|www\.w3\.org|ns\.adobe\.com|example\.|.*\.example$|.*\.invalid$)' | sort -u
}

FOUND=0
# item <section> <title> <detail-lines...>: prints one checklist entry with up to 8 evidence lines.
item() {
    local section="$1" title="$2" evidence="$3"
    FOUND=$((FOUND + 1))
    echo "- [ ] **$title** → $DOC, $section"
    if [ -n "$evidence" ]; then
        echo "$evidence" | head -8 | tr -d '`' | sed 's/^/  - `/; s/$/`/'
        n="$(echo "$evidence" | wc -l)"
        [ "$n" -gt 8 ] && echo "  - … and $((n - 8)) more (git diff $SHORT_PREV $SHORT_REF)"
    fi
}

echo "## Store-impact check: $PREV ($SHORT_PREV) .. $REF ($SHORT_REF)"
echo ""
echo "Clear every item below (in Play Console, App Store Connect and legal/) before a candidate goes live."
echo "A match is a prompt to look, not a finding. Sections refer to $DOC."
echo ""

# 1. New network host.
new_hosts="$(comm -13 <(hosts "$PREV") <(hosts "$REF"))"
[ -n "$new_hosts" ] && item "Network hosts; Play Data safety; App Store privacy labels" "New network host in the code" "$new_hosts"

# 2. New dependency.
deps="$( { added_lines 'src/platform/android/gradle/libs.versions.toml' | grep -E 'module *=|group *=|"[A-Za-z0-9_.-]+:[A-Za-z0-9_.-]+:' ;
           added_lines 'src/*build.gradle.kts' | grep -E '^(implementation|api|runtimeOnly)\(' ;
           added_lines 'src/platform/ios/*Package.resolved' 'src/platform/ios/*.pbxproj' | grep -Ei 'repositoryURL|package|location' ; } 2>/dev/null)"
[ -n "$deps" ] && item "Dependencies and SDKs; Play Data safety; App Store privacy labels" "New or changed dependency (a third-party SDK can collect data)" "$deps"

# 3. Permissions, usage strings, background modes.
perms="$( { added_lines 'src/platform/android/app/src/main/AndroidManifest.xml' | grep -E 'uses-permission|uses-feature|<service|<provider|<receiver|foregroundServiceType' ;
            added_lines 'src/platform/ios/*Info.plist' 'src/platform/ios/*.entitlements' | grep -E 'Usage|UIBackgroundModes|BGTask|<string>(fetch|processing|remote-notification)|aps-environment|com\.apple\.' ; } 2>/dev/null)"
[ -n "$perms" ] && item "Permissions and usage strings; Play permissions declaration; App Store privacy labels" "New or changed permission, component, usage string or background mode" "$perms"

# 4. New data sent to Ravelry: a write request, an upload or a search.
sends="$(added_lines "${SRC[@]}" "${SHIP[@]}" | grep -E 'HttpMethod\.(Post|Put|Delete|Patch)|\.(post|put|delete|patch)\(|submitForm|MultiPartFormDataContent|formData|uploadImage|/search|search[A-Z][A-Za-z]*\(|post[A-Z][A-Za-z]*\(|submit[A-Za-z]*\(' | grep -Ev '^(//|\*|import )')"
[ -n "$sends" ] && item "Data sent to Ravelry; Play Data safety; App Store privacy labels; privacy policy" "New or changed request that sends data (write, upload or search)" "$sends"

# 5. Local storage and backup rules.
store_files="$(changed_files 'src/platform/android/app/src/main/res/xml/backup_rules.xml' 'src/platform/android/app/src/main/res/xml/data_extraction_rules.xml')"
store_lines="$(added_lines "${SRC[@]}" "${SHIP[@]}" | grep -E 'getSharedPreferences|NSUserDefaults|Keychain|SecItem|Room\.|SQLDelight|DataStore|openFileOutput|writeText|filesDir|cacheDir|allowBackup' | grep -Ev '^(//|\*|import )')"
manifest_backup="$(added_lines 'src/platform/android/app/src/main/AndroidManifest.xml' | grep -E 'allowBackup|dataExtractionRules|fullBackupContent')"
store_all="$( { [ -n "$store_files" ] && echo "$store_files" | sed 's/^/changed: /'; [ -n "$manifest_backup" ] && echo "$manifest_backup"; [ -n "$store_lines" ] && echo "$store_lines"; } )"
[ -n "$store_all" ] && item "Data stored on the device and backups; privacy policy (What's stored, Device backups, Retention)" "New or changed local storage or backup rule" "$store_all"

# 6. New user-to-user surface.
surf_files="$(added_files "${SRC[@]}" "${SHIP[@]}" | grep -Ei '/(messages?|chat|forum|comments?|conversations?|moderation|feedback|friends?|profile)/')"
surf_lines="$(added_lines "${SRC[@]}" "${SHIP[@]}" | grep -E '(send|post|create|reply)(Message|Reply|Topic|Comment|Chat|Post)\b|fun (send|post|create|reply)[A-Z]' | grep -Ev '^(//|\*|import )')"
surf_all="$( { [ -n "$surf_files" ] && echo "$surf_files" | sed 's/^/new file: /'; [ -n "$surf_lines" ] && echo "$surf_lines"; } )"
[ -n "$surf_all" ] && item "User-to-user surfaces; Play content rating and UGC policy; App Store age rating; child-safety page" "New or changed way users send content to each other" "$surf_all"

# 7. Notification content.
notif_files="$(changed_files 'src/*notifications/*' ':(exclude)*Test*' ':(exclude)*/test/*')"
notif_lines="$(added_lines "${SRC[@]}" "${SHIP[@]}" | grep -E 'setContentTitle|setContentText|UNMutableNotificationContent|\.title *=|\.body *=|NotificationChannel\(' | grep -Ev '^(//|\*|import )')"
notif_all="$( { [ -n "$notif_files" ] && echo "$notif_files" | sed 's/^/changed: /'; [ -n "$notif_lines" ] && echo "$notif_lines"; } )"
[ -n "$notif_all" ] && item "Notifications; privacy policy (Direct messages: what a notification shows)" "Notification code or content changed" "$notif_all"

# 8. Legal pages.
legal="$(changed_files 'legal/')"
[ -n "$legal" ] && item "Privacy policy and child-safety claims; Play and App Store policy URLs" "legal/ changed (check the store answers still match the pages)" "$legal"

# 9. Screenshots and store listing text.
shots="$(changed_files 'docs/design/screenshots/')"
[ -n "$shots" ] && item "Screenshots in use; store listing text" "Screenshots or store listing text changed (upload them to the stores)" "$shots"

# 10. The snapshot itself.
snap="$(changed_files "$DOC")"
[ -n "$snap" ] && item "Whole file" "$DOC changed in this range (confirm the stores were updated to match)" ""

if [ "$FOUND" -eq 0 ]; then
    echo "No trigger matched. Nothing in this range suggests a store declaration changed."
    echo "Still skim the release notes against docs/store-declarations.md (the checks are text searches)."
else
    echo ""
    echo "$FOUND item(s) to clear. For each, compare the code with $DOC, update the stores or the"
    echo "legal pages if they are wrong, and update $DOC if a fact changed."
fi
exit 0
