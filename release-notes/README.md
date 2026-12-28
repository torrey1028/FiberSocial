# Release notes

One plain-text file per version: `release-notes/X.Y.Z.txt` (for example `release-notes/1.1.0.txt`).
The same text feeds every place users or testers read what changed.

## Rules

- **English, plain text, 500 characters at most.** 500 is Google Play's limit for release notes. The count is characters, not bytes. Line breaks are allowed (LF or CRLF; CRLF is changed to LF). No other control characters (tab and NUL included), the file must be UTF-8, no Markdown (the stores show it as typed).
- **One file per version `X.Y.Z`**, not per candidate. Every candidate (`vX.Y.Z-rc.N`, `vX.Y.Z-rc.N-ios`) and the final `vX.Y.Z` of that version use the same file.
- **Write what a user sees**, not what the code changed. Start with the most useful change.
- **Format (owner, 2026-12-27):** ONE text for all stores, at most 500 characters. A headline paragraph (one or two sentences: the main change), then a few bullets for the changes users will notice, then a line `Also new` with more bullets for the smaller ones. Do not call out expected behaviour (for example, blocking: a feature that works as its name says needs no line). The template below is the shape; the character limit counts all of it.
- **A candidate needs the file**, so testers see the notes. A missing, empty or too long file fails the tag's run before any build, and `scripts/release.sh` refuses to tag without it.
- **Who writes it:** an agent drafts it in a PR into the release branch `release/X.Y`; the owner edits it there. Do not write notes for a version that has no release branch yet.
- **The notes of a release are the file on the commit the final tag sits on.** Going live never rebuilds, and the final tag sits on a candidate's commit. When that candidate is iOS-only (`rc.N-ios`), Android ships an earlier candidate's build, but the GitHub release and Play production still get the notes of the `rc.N-ios` commit. Write the notes so they are true for both platforms. A note change after a candidate was cut needs a commit on the release branch and a new candidate; the candidate to ship is then the new one.

## Template

```
<Headline: one or two sentences about the main change.>

- <Change users will notice>
- <Change users will notice>
- <Change users will notice>

Also new
- <Smaller change>
- <Smaller change>
```

Example (227 characters):

```
Messages are here: read your Ravelry inbox and reply without leaving the app.

- New message notifications
- Start a conversation from a profile
- Search your messages

Also new
- Faster topic loading
- Fixes for reminder times
```

Bullets are `- ` lines, plain text: the stores show them as typed. Write the text so it is true
on both platforms (see the rule on iOS-only candidates above).

## Where the text goes

| Place | When | Field |
|---|---|---|
| GitHub prerelease body | candidate (`vX.Y.Z-rc.N`) | release body |
| Google Play open testing (`beta`) | candidate (`vX.Y.Z-rc.N`) | "What's new", `en-US` |
| TestFlight | any candidate (`-rc.N`, `-rc.N-ios`) | "What to Test", `en-US` (best effort: a failure does not fail the candidate) |
| Google Play `production` | go-live (`vX.Y.Z`) | "What's new", `en-US` |
| App Store Connect version `X.Y.Z` | go-live | "What's New in This Version", `en-US` |
| GitHub release `vX.Y.Z` | go-live | release body |

Check a file with `scripts/release_notes.sh X.Y.Z`.
