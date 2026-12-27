#!/usr/bin/env python3
"""Moves an already-uploaded release from one Google Play track to another.

Used by release-android.yml (go-live job): the candidate's release leaves the
open testing track (`beta`) and goes to `production` with the release notes
from release-notes/X.Y.Z.txt. No binary is uploaded: Play rejects an upload of
a versionCode it has seen on any track.

Usage: play_go_live.py --package ID --version-code N --notes-file FILE [--name X.Y.Z]
                       [--source-track beta] [--target-track production]
Environment: PLAY_SERVICE_ACCOUNT_JSON (service account key, JSON text).

Managed publishing (Play Console > Publishing overview) is a setting of the
app, not of this call. With it on, the committed edit goes to review and then
waits under "Ready to publish" until someone clicks "Publish changes". With it
off, Play publishes the release itself once review passes.
https://developers.google.com/android-publisher/api-ref/rest/v3/edits.tracks/update
https://developers.google.com/android-publisher/api-ref/rest/v3/edits/commit
https://support.google.com/googleplay/android-developer/answer/9859654
"""
import argparse
import json
import os
import sys

NOTES_LANGUAGE = "en-US"


def find_release(releases, version_code):
    for release in releases:
        if version_code in [int(v) for v in release.get("versionCodes", [])]:
            return release
    return None


def move_release(service, package, version_code, notes, source_track, target_track, log=print, name=None):
    """Moves the release holding version_code. Returns "moved" or "already-live"."""
    edits = service.edits()
    edit_id = edits.insert(body={}, packageName=package).execute()["id"]
    try:
        target = edits.tracks().get(
            editId=edit_id, packageName=package, track=target_track
        ).execute().get("releases", [])
        log(f"{target_track} releases before the update: "
            f"{[(r.get('versionCodes'), r.get('status')) for r in target]}")
        live = find_release(target, version_code)
        if live is not None and live.get("status") == "completed":
            # A re-run after a later step failed: nothing left to move.
            log(f"versionCode {version_code} is already committed to {target_track}. With Managed publishing on, it may still wait for Publish changes in Play Console.")
            edits.delete(editId=edit_id, packageName=package).execute()
            return "already-live"

        source = edits.tracks().get(
            editId=edit_id, packageName=package, track=source_track
        ).execute().get("releases", [])
        release = find_release(source, version_code)
        if release is None:
            found = [r.get("versionCodes") for r in source]
            raise SystemExit(
                f"No release with versionCode {version_code} found on the {source_track!r} track "
                f"(found: {found}). The candidate may not have been uploaded, or it is on another track."
            )

        release = dict(release)
        release["status"] = "completed"
        release["releaseNotes"] = [{"language": NOTES_LANGUAGE, "text": notes}]
        if name:
            # The candidate's name is its candidate version; production shows the release version.
            release["name"] = name
        # Replacing the whole production track is intended: this flow has no staged rollouts.
        edits.tracks().update(
            editId=edit_id, packageName=package, track=target_track,
            body={"track": target_track, "releases": [release]},
        ).execute()
        edits.commit(editId=edit_id, packageName=package).execute()
    except BaseException:
        # Drop the open edit, then still exit non-zero.
        try:
            edits.delete(editId=edit_id, packageName=package).execute()
        except Exception as delete_error:
            log(f"Could not delete edit {edit_id}: {type(delete_error).__name__}")
        raise
    log(f"Moved versionCode {version_code} ({release.get('name', '?')}) "
        f"from {source_track!r} to {target_track!r}.")
    return "moved"


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    parser.add_argument("--package", required=True)
    parser.add_argument("--version-code", required=True, type=int)
    parser.add_argument("--notes-file", required=True)
    parser.add_argument("--name", help="release name on the target track (e.g. 1.1.0)")
    parser.add_argument("--source-track", default="beta")
    parser.add_argument("--target-track", default="production")
    args = parser.parse_args(argv)

    with open(args.notes_file, encoding="utf-8") as f:
        notes = f.read().replace("\r\n", "\n").strip()
    if not notes or len(notes) > 500:
        sys.exit(f"{args.notes_file}: release notes must be 1 to 500 characters (got {len(notes)}).")

    from google.oauth2 import service_account
    from googleapiclient.discovery import build

    credentials = service_account.Credentials.from_service_account_info(
        json.loads(os.environ["PLAY_SERVICE_ACCOUNT_JSON"]),
        scopes=["https://www.googleapis.com/auth/androidpublisher"],
    )
    service = build("androidpublisher", "v3", credentials=credentials)
    move_release(service, args.package, args.version_code, notes,
                 args.source_track, args.target_track, name=args.name)


if __name__ == "__main__":
    main()
