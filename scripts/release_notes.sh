#!/bin/bash
# Checks the release notes file of a version.
#
# Usage: scripts/release_notes.sh <X.Y.Z> [<commit>]
#
# Checks release-notes/X.Y.Z.txt in the working tree, or in <commit> when one
# is given (the go-live check reads the file from the commit it ships). The
# file has to exist, hold text, stay within 500 characters and use no control
# characters other than line breaks. Prints the character count on success.
# The rules are in release-notes/README.md.
set -euo pipefail

VERSION="${1:-}"
COMMIT="${2:-}"
if ! [[ "$VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
    echo "ERROR: '$VERSION' isn't a MAJOR.MINOR.PATCH version (e.g. 1.2.0)" >&2
    exit 1
fi
FILE="release-notes/$VERSION.txt"
SCRIPT_DIR="$(cd "$(dirname "$0")" && pwd)"
cd "$SCRIPT_DIR/.."

TMP="$(mktemp)"
trap 'rm -f "$TMP"' EXIT
if [ -n "$COMMIT" ]; then
    if ! git show "$COMMIT:$FILE" >"$TMP" 2>/dev/null; then
        echo "ERROR: $FILE is missing in commit $COMMIT. Add the release notes for $VERSION (see release-notes/README.md)." >&2
        exit 1
    fi
elif [ -f "$FILE" ]; then
    cp "$FILE" "$TMP"
else
    echo "ERROR: $FILE is missing. Add the release notes for $VERSION (see release-notes/README.md)." >&2
    exit 1
fi

# Reads the raw bytes (a shell variable would drop NUL bytes). Counts
# characters (code points), not bytes: Play's limit is in characters. A CRLF
# line break counts as one line break, like LF.
python3 -I -c '
import re, sys
version = sys.argv[1]
raw = open(sys.argv[2], "rb").read()
try:
    text = raw.decode("utf-8")
except UnicodeDecodeError as e:
    sys.exit(f"ERROR: release-notes/{version}.txt is not valid UTF-8 (byte {e.start}). Save it as UTF-8.")
text = text.replace("\r\n", "\n").strip()
if not text:
    sys.exit(f"ERROR: release-notes/{version}.txt is empty.")
if len(text) > 500:
    sys.exit(f"ERROR: release-notes/{version}.txt has {len(text)} characters; the limit is 500 (Google Play).")
if re.search(r"[\x00-\x09\x0b-\x1f\x7f]", text):
    sys.exit(f"ERROR: release-notes/{version}.txt has a control character (a tab, a NUL byte or a carriage return not followed by a line feed). Use plain text with line breaks only.")
print(f"release-notes/{version}.txt: {len(text)} characters (limit 500)")
' "$VERSION" "$TMP"
