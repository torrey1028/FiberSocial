#!/usr/bin/env python3
"""Tests for the go-live scripts. Run: python3 -m unittest scripts/test_release_go_live.py

Covers play_go_live.py and asc_release.py with fake services, and
release_golive.sh, release_notes.sh and release.sh against a scratch clone with
a local bare origin. Nothing talks to Play, Apple or GitHub, and no tag is
pushed anywhere but the scratch origin.
"""
import os
import shutil
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.dirname(HERE)
sys.path.insert(0, HERE)

import asc_release  # noqa: E402
import play_go_live  # noqa: E402


class FakeCall:
    def __init__(self, result):
        self.result = result

    def execute(self):
        return self.result


class FakePlay:
    """Just enough of the androidpublisher service for move_release."""

    def __init__(self, tracks):
        self.tracks_data = tracks
        self.log = []

    def edits(self):
        return self

    def insert(self, body, packageName):
        return FakeCall({"id": "e1"})

    def tracks(self):
        return self

    def get(self, editId, packageName, track):
        return FakeCall({"track": track, "releases": self.tracks_data.get(track, [])})

    def update(self, editId, packageName, track, body):
        self.log.append(("update", track, body))
        return FakeCall({})

    def commit(self, editId, packageName):
        self.log.append(("commit",))
        return FakeCall({})

    def delete(self, editId, packageName):
        self.log.append(("delete",))
        return FakeCall({})


class PlayTest(unittest.TestCase):
    def test_moves_release_with_notes(self):
        beta = {"name": "1.1.0 rc.1", "versionCodes": ["1010001"], "status": "completed",
                "releaseNotes": [{"language": "en-US", "text": "old"}]}
        play = FakePlay({"beta": [beta], "production": [{"versionCodes": ["1000002"], "status": "completed"}]})
        result = play_go_live.move_release(play, "pkg", 1010001, "New notes", "beta", "production", log=lambda *_: None)
        self.assertEqual(result, "moved")
        update = next(e for e in play.log if e[0] == "update")
        self.assertEqual(update[1], "production")
        release = update[2]["releases"][0]
        self.assertEqual(release["versionCodes"], ["1010001"])
        self.assertEqual(release["releaseNotes"], [{"language": "en-US", "text": "New notes"}])
        self.assertIn(("commit",), play.log)
        self.assertEqual(beta["releaseNotes"][0]["text"], "old")  # input not mutated

    def test_missing_release_fails_and_drops_edit(self):
        play = FakePlay({"beta": [{"versionCodes": ["1"], "status": "completed"}]})
        with self.assertRaises(SystemExit):
            play_go_live.move_release(play, "pkg", 1010001, "n", "beta", "production", log=lambda *_: None)
        self.assertIn(("delete",), play.log)
        self.assertNotIn(("commit",), play.log)

    def test_already_on_production_is_a_no_op(self):
        play = FakePlay({"production": [{"versionCodes": ["1010001"], "status": "completed"}]})
        result = play_go_live.move_release(play, "pkg", 1010001, "n", "beta", "production", log=lambda *_: None)
        self.assertEqual(result, "already-live")
        self.assertNotIn(("commit",), play.log)


class FakeAsc:
    def __init__(self, versions=(), locs=(), build_state="VALID"):
        self.calls = []
        self.versions = list(versions)
        self.locs = list(locs)
        self.build_state = build_state

    def __call__(self, method, url, token, body):
        self.calls.append((method, url.split("?")[0].replace(asc_release.API, ""), body))
        path = url.split("?")[0].replace(asc_release.API, "")
        if path == "/v1/apps":
            return {"data": [{"id": "app1"}]}
        if path == "/v1/builds":
            return {"data": [{"id": "b1", "attributes": {"processingState": self.build_state, "expired": False}}]}
        if path == "/v1/apps/app1/appStoreVersions":
            return {"data": self.versions}
        if method == "POST" and path == "/v1/appStoreVersions":
            return {"data": {"id": "v1", "attributes": {"appVersionState": "PREPARE_FOR_SUBMISSION"}}}
        if path.endswith("/betaBuildLocalizations") and method == "GET":
            return {"data": []}
        if path.endswith("/appStoreVersionLocalizations") and method == "GET":
            return {"data": self.locs}
        return {}


class AscTest(unittest.TestCase):
    def run_go_live(self, fake):
        return asc_release.go_live(asc_release.Client("t", fake), "bundle", "1.1.0", "1010001", "Notes",
                                   log=lambda *_: None)

    def test_creates_version_attaches_build_and_notes_without_submitting(self):
        fake = FakeAsc()
        self.run_go_live(fake)
        paths = [(m, p) for m, p, _ in fake.calls]
        self.assertIn(("POST", "/v1/appStoreVersions"), paths)
        self.assertIn(("PATCH", "/v1/appStoreVersions/v1/relationships/build"), paths)
        self.assertIn(("POST", "/v1/appStoreVersionLocalizations"), paths)
        self.assertFalse([p for _, p in paths if "Submission" in p or "submit" in p.lower()])

    def test_updates_existing_editable_version_and_localization(self):
        fake = FakeAsc(
            versions=[{"id": "v9", "attributes": {"appVersionState": "PREPARE_FOR_SUBMISSION"}}],
            locs=[{"id": "l9", "attributes": {"locale": "en-US"}}])
        self.run_go_live(fake)
        paths = [(m, p) for m, p, _ in fake.calls]
        self.assertNotIn(("POST", "/v1/appStoreVersions"), paths)
        self.assertIn(("PATCH", "/v1/appStoreVersionLocalizations/l9"), paths)

    def test_refuses_a_version_that_is_in_review(self):
        fake = FakeAsc(versions=[{"id": "v9", "attributes": {"appVersionState": "WAITING_FOR_REVIEW"}}])
        with self.assertRaises(asc_release.AscError):
            self.run_go_live(fake)
        self.assertFalse([c for c in fake.calls if c[0] in ("POST", "PATCH")])

    def test_unprocessed_build_fails(self):
        with self.assertRaises(asc_release.AscError):
            self.run_go_live(FakeAsc(build_state="PROCESSING"))

    def test_testflight_notes_creates_localization(self):
        fake = FakeAsc()
        asc_release.testflight_notes(asc_release.Client("t", fake), "bundle", "1.1.0", "1010001", "N",
                                     sleep=lambda _: None, log=lambda *_: None)
        self.assertIn(("POST", "/v1/betaBuildLocalizations"), [(m, p) for m, p, _ in fake.calls])


GIT_ENV = {**os.environ, "GIT_AUTHOR_NAME": "t", "GIT_AUTHOR_EMAIL": "t@t",
           "GIT_COMMITTER_NAME": "t", "GIT_COMMITTER_EMAIL": "t@t"}


def git(cwd, *args, check=True):
    return subprocess.run(["git", *args], cwd=cwd, check=check, capture_output=True, text=True, env=GIT_ENV)


class ScriptsTest(unittest.TestCase):
    """Runs the shell scripts in a scratch clone whose origin is a local bare repo."""

    def setUp(self):
        self.tmp = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.tmp, True)
        self.origin = os.path.join(self.tmp, "origin.git")
        self.work = os.path.join(self.tmp, "work")
        git(self.tmp, "init", "--bare", "-b", "main", self.origin)
        git(self.tmp, "clone", "-q", self.origin, self.work)
        os.makedirs(os.path.join(self.work, "scripts"))
        for name in ("release.sh", "release_version.sh", "release_golive.sh", "release_notes.sh"):
            shutil.copy(os.path.join(HERE, name), os.path.join(self.work, "scripts", name))
        os.makedirs(os.path.join(self.work, "release-notes"))
        self.notes("1.1.0", "Fixes and small improvements.")
        git(self.work, "add", "-A")
        git(self.work, "commit", "-qm", "base")
        git(self.work, "push", "-q", "origin", "main")
        git(self.work, "switch", "-qc", "release/1.1")
        git(self.work, "push", "-q", "origin", "release/1.1")

    def notes(self, version, text):
        with open(os.path.join(self.work, "release-notes", f"{version}.txt"), "w", encoding="utf-8") as f:
            f.write(text)

    def commit(self, msg):
        git(self.work, "commit", "-qam", msg, "--allow-empty")
        git(self.work, "push", "-q", "origin", "release/1.1")

    def sh(self, script, *args):
        return subprocess.run(["bash", f"scripts/{script}", *args], cwd=self.work, capture_output=True, text=True,
                              env=GIT_ENV)

    def origin_tags(self):
        return git(self.work, "ls-remote", "--tags", "origin").stdout

    def test_notes_rules(self):
        self.assertEqual(self.sh("release_notes.sh", "1.1.0").returncode, 0)
        self.assertNotEqual(self.sh("release_notes.sh", "1.1.1").returncode, 0)  # missing
        self.notes("1.1.0", "x" * 501)
        self.assertIn("501 characters", self.sh("release_notes.sh", "1.1.0").stderr)
        self.notes("1.1.0", "é" * 500)  # characters, not bytes
        self.assertEqual(self.sh("release_notes.sh", "1.1.0").returncode, 0)
        self.notes("1.1.0", "  \n")
        self.assertNotEqual(self.sh("release_notes.sh", "1.1.0").returncode, 0)
        self.notes("1.1.0", "bad\x07bell")
        self.assertNotEqual(self.sh("release_notes.sh", "1.1.0").returncode, 0)

    def test_rc_needs_notes_and_live_goes_on_the_candidate_commit(self):
        self.assertNotEqual(self.sh("release.sh", "--rc", "1.1.1").returncode, 0)  # no notes file
        self.assertEqual(self.sh("release.sh", "--rc", "1.1.0").returncode, 0)  # rc.1
        sha1 = git(self.work, "rev-parse", "HEAD").stdout.strip()
        self.commit("fix")
        self.assertEqual(self.sh("release.sh", "--rc-ios", "1.1.0").returncode, 0)  # rc.2-ios
        self.commit("fix 2")
        self.assertEqual(self.sh("release.sh", "--rc", "1.1.0").returncode, 0)  # rc.3
        # Going live from the iOS-only candidate: Android ships the newest both-platform one below it.
        plan = self.sh("release_golive.sh", "v1.1.0", git(self.work, "rev-parse", "v1.1.0-rc.2-ios^{commit}").stdout.strip())
        self.assertEqual(plan.returncode, 0, plan.stderr)
        self.assertIn("android_candidate=v1.1.0-rc.1\n", plan.stdout)
        self.assertIn("ios_candidate=v1.1.0-rc.2-ios\n", plan.stdout)
        self.assertIn("android_build_number=1010001\n", plan.stdout)
        self.assertIn("ios_build_number=1010002\n", plan.stdout)
        live = self.sh("release.sh", "--live", "v1.1.0-rc.1")
        self.assertEqual(live.returncode, 0, live.stdout + live.stderr)
        self.assertIn("refs/tags/v1.1.0\n", self.origin_tags())
        self.assertEqual(git(self.work, "rev-parse", "v1.1.0^{commit}").stdout.strip(), sha1)
        # A second go-live, and a candidate after the final, are refused.
        self.assertNotEqual(self.sh("release.sh", "--live", "v1.1.0-rc.3").returncode, 0)
        self.commit("later")
        self.assertNotEqual(self.sh("release.sh", "--rc", "1.1.0").returncode, 0)

    def test_golive_plan_for_both_platform_candidate(self):
        self.sh("release.sh", "--rc", "1.1.0")
        plan = self.sh("release_golive.sh", "v1.1.0")
        self.assertEqual(plan.returncode, 0, plan.stderr)
        self.assertIn("android_candidate=v1.1.0-rc.1\n", plan.stdout)
        self.assertIn("ios_candidate=v1.1.0-rc.1\n", plan.stdout)

    def test_golive_refusals(self):
        # No candidate on the commit.
        self.assertIn("carries 0 candidate", self.sh("release_golive.sh", "v1.1.0").stderr)
        # iOS-only candidate with no both-platform candidate below it.
        git(self.work, "tag", "-a", "v1.1.0-rc.1-ios", "-m", "x")
        self.assertIn("no both-platform candidate", self.sh("release_golive.sh", "v1.1.0").stderr)
        # A commit that carries a different release tag too.
        git(self.work, "tag", "-a", "v1.0.3-rc.1", "-m", "x")
        self.assertIn("not a candidate of 1.1.0", self.sh("release_golive.sh", "v1.1.0").stderr)
        # A commit that is not on the release branch.
        git(self.work, "switch", "-q", "main")
        git(self.work, "commit", "-q", "--allow-empty", "-m", "main only")
        self.assertIn("not on origin/release/1.1", self.sh("release_golive.sh", "v1.1.0").stderr)

    def test_final_on_main_style_tags_are_not_a_release_mode(self):
        r = self.sh("release.sh", "1.1.0")
        self.assertNotEqual(r.returncode, 0)

    def test_lightweight_tag_on_origin_blocks_a_second_tag(self):
        self.commit("tip")
        sha = git(self.work, "rev-parse", "HEAD").stdout.strip()
        git(self.work, "tag", "v1.1.0-rc.7", sha)  # lightweight
        git(self.work, "push", "-q", "origin", "v1.1.0-rc.7")
        git(self.work, "tag", "-d", "v1.1.0-rc.7")  # origin only
        r = self.sh("release.sh", "--rc-ios", "1.1.0")
        self.assertNotEqual(r.returncode, 0)
        self.assertIn("already carries release tag", r.stderr)


if __name__ == "__main__":
    unittest.main()
