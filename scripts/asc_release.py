#!/usr/bin/env python3
"""App Store Connect steps of the release flow (App Store Connect API, JWT auth).

  go-live         Create (or update) the App Store version X.Y.Z, attach the
                  candidate's already-uploaded build and set "What's New" from
                  release-notes/X.Y.Z.txt. It never submits for review and
                  uploads no binary: the owner submits in App Store Connect.
  testflight-notes  Set "What to Test" of a candidate's build from the same file
                  (waits for the uploaded build to finish processing).

Usage:
  asc_release.py go-live --bundle-id ID --version X.Y.Z --build-number N --notes-file F
  asc_release.py testflight-notes --bundle-id ID --version X.Y.Z --build-number N --notes-file F
Environment: ASC_KEY_PATH (the .p8 key file), ASC_KEY_ID, ASC_ISSUER_ID.
The API key needs at least the App Manager role.

API pages (Apple's pages render with JavaScript; the endpoint paths below are
the ones they document):
  https://developer.apple.com/documentation/appstoreconnectapi/post-v1-appstoreversions
  https://developer.apple.com/documentation/appstoreconnectapi/patch-v1-appstoreversions-_id_-relationships-build
  https://developer.apple.com/documentation/appstoreconnectapi/get-v1-appstoreversions-_id_-appstoreversionlocalizations
  https://developer.apple.com/documentation/appstoreconnectapi/patch-v1-appstoreversionlocalizations-_id_
  https://developer.apple.com/documentation/appstoreconnectapi/get-v1-builds
  https://developer.apple.com/documentation/appstoreconnectapi/post-v1-betabuildlocalizations
  https://developer.apple.com/documentation/appstoreconnectapi/generating-tokens-for-api-requests
"""
import argparse
import json
import os
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

API = "https://api.appstoreconnect.apple.com"
LOCALE = "en-US"
# App Store version states in which the version can still take a new build and
# new text. Anything else (in review, ready for sale, ...) is left alone.
EDITABLE_STATES = {
    "PREPARE_FOR_SUBMISSION",
    "DEVELOPER_REJECTED",
    "REJECTED",
    "METADATA_REJECTED",
    "INVALID_BINARY",
}


def make_token(key_path, key_id, issuer_id, now=None):
    import jwt  # PyJWT with the cryptography backend

    now = int(now if now is not None else time.time())
    with open(key_path, "rb") as f:
        key = f.read()
    return jwt.encode(
        {"iss": issuer_id, "iat": now, "exp": now + 15 * 60, "aud": "appstoreconnect-v1"},
        key, algorithm="ES256", headers={"kid": key_id, "typ": "JWT"},
    )


class AscError(Exception):
    pass


class Client:
    """Thin JSON client. `transport(method, url, token, body)` is replaceable in tests."""

    # A token lives 15 minutes (make_token). The TestFlight wait can run 25, so
    # a factory-made token is replaced once it is older than this.
    TOKEN_MAX_AGE_S = 10 * 60

    def __init__(self, token, transport=None, token_factory=None, clock=time.monotonic):
        self.token_factory = token_factory
        self.clock = clock
        self.token = token if token is not None else token_factory()
        self.token_made_at = clock()
        self.transport = transport or self._http

    @staticmethod
    def _http(method, url, token, body):
        data = None if body is None else json.dumps(body).encode()
        request = urllib.request.Request(url, data=data, method=method, headers={
            "Authorization": f"Bearer {token}", "Content-Type": "application/json"})
        try:
            with urllib.request.urlopen(request, timeout=60) as response:
                raw = response.read()
        except urllib.error.HTTPError as e:
            raise AscError(f"{method} {url.split('?')[0]} -> HTTP {e.code}: {e.read().decode()[:800]}") from None
        return json.loads(raw) if raw else {}

    def call(self, method, path, params=None, body=None):
        url = API + path
        if params:
            url += "?" + urllib.parse.urlencode(params)
        if self.token_factory and self.clock() - self.token_made_at > self.TOKEN_MAX_AGE_S:
            self.token = self.token_factory()
            self.token_made_at = self.clock()
        return self.transport(method, url, self.token, body)


def find_app(client, bundle_id):
    apps = client.call("GET", "/v1/apps", {"filter[bundleId]": bundle_id})["data"]
    if len(apps) != 1:
        raise AscError(f"expected one app with bundle id {bundle_id}, found {len(apps)}")
    return apps[0]["id"]


def find_build(client, app_id, version, build_number):
    """Returns the build record, or None if App Store Connect has not listed it yet."""
    builds = client.call("GET", "/v1/builds", {
        "filter[app]": app_id,
        "filter[preReleaseVersion.version]": version,
        "filter[version]": str(build_number),
        "limit": "5",
    })["data"]
    return builds[0] if builds else None


def wait_for_valid_build(client, app_id, version, build_number, timeout_s, sleep=time.sleep, log=print):
    deadline = time.monotonic() + timeout_s
    while True:
        build = find_build(client, app_id, version, build_number)
        state = build["attributes"].get("processingState") if build else "NOT LISTED"
        if build and state == "VALID":
            if build["attributes"].get("expired"):
                raise AscError(f"build {version} ({build_number}) has expired in App Store Connect")
            return build
        if state in ("FAILED", "INVALID"):
            raise AscError(f"build {version} ({build_number}) is {state} in App Store Connect")
        if time.monotonic() >= deadline:
            raise AscError(f"build {version} ({build_number}) is not VALID in time (state: {state})")
        log(f"build {version} ({build_number}): {state}; waiting...")
        sleep(30)


def read_notes(path):
    with open(path, encoding="utf-8") as f:
        notes = f.read().replace("\r\n", "\n").strip()
    if not notes or len(notes) > 500:
        raise AscError(f"{path}: release notes must be 1 to 500 characters (got {len(notes)})")
    return notes


def go_live(client, bundle_id, version, build_number, notes, log=print):
    app_id = find_app(client, bundle_id)
    build = wait_for_valid_build(client, app_id, version, build_number, timeout_s=0)

    versions = client.call("GET", f"/v1/apps/{app_id}/appStoreVersions", {
        "filter[versionString]": version, "filter[platform]": "IOS"})["data"]
    if versions:
        store_version = versions[0]
        attrs = store_version["attributes"]
        state = attrs.get("appVersionState") or attrs.get("appStoreState")
        if state not in EDITABLE_STATES:
            raise AscError(f"App Store version {version} exists in state {state}, which this script does not "
                           f"treat as editable (known editable states: {', '.join(sorted(EDITABLE_STATES))}). "
                           f"Nothing was changed. In App Store Connect, open the version: if it can still take a "
                           f"build, set the build and What's New there by hand; if it is in review or live, "
                           f"cancel the submission or use the next version number.")
        log(f"App Store version {version} exists ({state}); updating it.")
    else:
        try:
            store_version = client.call("POST", "/v1/appStoreVersions", body={"data": {
                "type": "appStoreVersions",
                "attributes": {"platform": "IOS", "versionString": version},
                "relationships": {"app": {"data": {"type": "apps", "id": app_id}}},
            }})["data"]
        except AscError as e:
            if "HTTP 409" not in str(e):
                raise
            raise AscError(
                f"App Store Connect refused to create version {version} (HTTP 409). It usually means another "
                f"App Store version of this app is still editable or waiting for review (for example an older "
                f"one in Prepare for Submission). In App Store Connect, open the app's iOS versions, and "
                f"either delete that version or finish it, then run the go-live job again. "
                f"Nothing was changed. Apple's answer: {str(e)[:400]}") from None
        log(f"Created App Store version {version}.")
    version_id = store_version["id"]

    client.call("PATCH", f"/v1/appStoreVersions/{version_id}/relationships/build",
                body={"data": {"type": "builds", "id": build["id"]}})
    log(f"Attached build {build_number}.")

    locs = client.call("GET", f"/v1/appStoreVersions/{version_id}/appStoreVersionLocalizations")["data"]
    existing = next((loc for loc in locs if loc["attributes"].get("locale") == LOCALE), None)
    if existing:
        client.call("PATCH", f"/v1/appStoreVersionLocalizations/{existing['id']}", body={"data": {
            "type": "appStoreVersionLocalizations", "id": existing["id"],
            "attributes": {"whatsNew": notes}}})
    else:
        client.call("POST", "/v1/appStoreVersionLocalizations", body={"data": {
            "type": "appStoreVersionLocalizations",
            "attributes": {"locale": LOCALE, "whatsNew": notes},
            "relationships": {"appStoreVersion": {"data": {"type": "appStoreVersions", "id": version_id}}}}})
    log(f"Set What's New ({LOCALE}). Not submitted for review.")
    return version_id


def testflight_notes(client, bundle_id, version, build_number, notes, timeout_s=1500, sleep=time.sleep, log=print):
    app_id = find_app(client, bundle_id)
    build = wait_for_valid_build(client, app_id, version, build_number, timeout_s, sleep, log)
    locs = client.call("GET", f"/v1/builds/{build['id']}/betaBuildLocalizations")["data"]
    existing = next((loc for loc in locs if loc["attributes"].get("locale") == LOCALE), None)
    if existing:
        client.call("PATCH", f"/v1/betaBuildLocalizations/{existing['id']}", body={"data": {
            "type": "betaBuildLocalizations", "id": existing["id"], "attributes": {"whatsNew": notes}}})
    else:
        client.call("POST", "/v1/betaBuildLocalizations", body={"data": {
            "type": "betaBuildLocalizations",
            "attributes": {"locale": LOCALE, "whatsNew": notes},
            "relationships": {"build": {"data": {"type": "builds", "id": build["id"]}}}}})
    log(f"Set TestFlight What to Test for build {build_number} ({LOCALE}).")


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    parser.add_argument("command", choices=["go-live", "testflight-notes"])
    parser.add_argument("--bundle-id", required=True)
    parser.add_argument("--version", required=True)
    parser.add_argument("--build-number", required=True)
    parser.add_argument("--notes-file", required=True)
    args = parser.parse_args(argv)
    try:
        notes = read_notes(args.notes_file)
        client = Client(None, token_factory=lambda: make_token(
            os.environ["ASC_KEY_PATH"], os.environ["ASC_KEY_ID"], os.environ["ASC_ISSUER_ID"]))
        if args.command == "go-live":
            go_live(client, args.bundle_id, args.version, args.build_number, notes)
        else:
            testflight_notes(client, args.bundle_id, args.version, args.build_number, notes)
    except AscError as e:
        sys.exit(f"ERROR: {e}")


if __name__ == "__main__":
    main()
