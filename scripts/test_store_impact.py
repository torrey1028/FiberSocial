#!/usr/bin/env python3
"""Tests for store_impact.sh. Run: python3 -m unittest scripts/test_store_impact.py

Builds a small scratch git repository with a base commit tagged v1.0.0, changes
it, and runs a copy of the script there. Nothing leaves the scratch directory.
"""
import os
import shutil
import subprocess
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
SCRIPT = os.path.join(HERE, "store_impact.sh")
MANIFEST = "src/platform/android/app/src/main/AndroidManifest.xml"
PLIST = "src/platform/ios/FiberSocial/Info.plist"
TOML = "src/platform/android/gradle/libs.versions.toml"
KT = "src/common/logic/commonMain/kotlin/Api.kt"


class StoreImpactTest(unittest.TestCase):
    def setUp(self):
        self.dir = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, self.dir, True)
        os.makedirs(os.path.join(self.dir, "scripts"))
        shutil.copy(SCRIPT, os.path.join(self.dir, "scripts", "store_impact.sh"))
        self.git("init", "-q", "-b", "main")
        self.git("config", "user.email", "t@example.invalid")
        self.git("config", "user.name", "t")
        self.write(MANIFEST, '<uses-permission android:name="android.permission.INTERNET"/>\n')
        self.write(PLIST, "<key>CFBundleName</key>\n")
        self.write(TOML, '[libraries]\nktor = { module = "io.ktor:ktor-client-core" }\n')
        self.write(KT, 'val base = "https://api.ravelry.com"\nfun load() = client.get(base)\n')
        self.write("legal/privacy-policy.html", "<p>one</p>\n")
        self.commit("base")
        self.git("tag", "v1.0.0")

    def git(self, *args):
        return subprocess.run(["git", *args], cwd=self.dir, check=True, capture_output=True, text=True).stdout

    def write(self, path, text, append=False):
        full = os.path.join(self.dir, path)
        os.makedirs(os.path.dirname(full), exist_ok=True)
        with open(full, "a" if append else "w") as f:
            f.write(text)

    def commit(self, msg):
        self.git("add", "-A")
        self.git("commit", "-q", "-m", msg)

    def run_script(self, *args):
        return subprocess.run(
            ["bash", os.path.join(self.dir, "scripts", "store_impact.sh"), *args],
            cwd=self.dir, capture_output=True, text=True,
        )

    def test_no_change_prints_no_trigger_and_exits_0(self):
        self.write("README.md", "hello\n")
        self.commit("docs")
        r = self.run_script("v1.0.0")
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertIn("No trigger matched", r.stdout)
        self.assertNotIn("- [ ]", r.stdout)

    def test_each_trigger_is_reported_and_exit_stays_0(self):
        self.write(MANIFEST, '<uses-permission android:name="android.permission.CAMERA"/>\n', append=True)
        self.write(PLIST, "<key>NSContactsUsageDescription</key>\n", append=True)
        self.write(TOML, 'sdk = { module = "com.example:analytics" }\n', append=True)
        self.write(KT, 'val extra = "https://tracker.example.org/x"\nsuspend fun go() = client.post(url)\n', append=True)
        self.write("src/common/logic/commonMain/kotlin/chat/ChatApi.kt", "fun sendChatMessage() {}\n")
        self.write("src/platform/android/app/src/main/kotlin/notifications/N.kt", "b.setContentTitle(t)\n")
        self.write("src/platform/android/app/src/main/kotlin/Store.kt", "ctx.getSharedPreferences(n, 0)\n")
        self.write("legal/privacy-policy.html", "<p>two</p>\n", append=True)
        self.write("docs/design/screenshots/new.png", "x")
        self.commit("changes")
        r = self.run_script("v1.0.0", "HEAD")
        self.assertEqual(r.returncode, 0, r.stderr)
        out = r.stdout
        for needle in (
            "New network host", "tracker.example.org", "New or changed dependency",
            "com.example:analytics", "New or changed permission", "android.permission.CAMERA",
            "NSContactsUsageDescription", "sends data", "client.post(url)",
            "local storage or backup", "getSharedPreferences", "users send content to each other",
            "chat/ChatApi.kt", "Notification code", "setContentTitle", "legal/ changed",
            "legal/privacy-policy.html", "Screenshots or store listing", "new.png",
        ):
            self.assertIn(needle, out)
        self.assertIn("docs/store-declarations.md", out)

    def test_tests_and_known_hosts_do_not_trigger(self):
        self.write("src/common/logic/commonTest/kotlin/ApiTest.kt", 'val u = "https://other.example.org"\nclient.post(u)\n')
        self.commit("tests only")
        r = self.run_script("v1.0.0")
        self.assertIn("No trigger matched", r.stdout)

    def test_auto_picks_previous_final_tag(self):
        self.write("legal/terms-of-use.html", "x\n")
        self.commit("legal")
        self.git("tag", "v1.0.1-rc.1")
        r = self.run_script("auto", "refs/tags/v1.0.1-rc.1")
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertIn("v1.0.0", r.stdout.splitlines()[0])
        self.assertIn("legal/terms-of-use.html", r.stdout)

    def test_auto_uses_the_highest_lower_final_tag_on_a_diverged_branch(self):
        # v1.1.0 went live from release/1.1, which main never merged: not an ancestor of the
        # 1.2.0 candidate, but still the right base.
        self.git("checkout", "-q", "-b", "release/1.1")
        self.write("legal/a.html", "a\n")
        self.commit("release 1.1 fix")
        self.git("tag", "v1.1.0")
        self.git("checkout", "-q", "main")
        self.write("legal/b.html", "b\n")
        self.commit("main work")
        self.git("tag", "v1.2.0-rc.1")
        r = self.run_script("auto", "refs/tags/v1.2.0-rc.1")
        self.assertEqual(r.returncode, 0, r.stderr)
        self.assertIn("v1.1.0", r.stdout.splitlines()[0])
        # A final above the ref's version is not a base.
        self.git("tag", "v1.3.0", "release/1.1")
        r = self.run_script("auto", "refs/tags/v1.2.0-rc.1")
        self.assertIn("v1.1.0", r.stdout.splitlines()[0])

    def test_auto_for_head_takes_the_highest_final_tag(self):
        self.write("legal/terms-of-use.html", "x\n")
        self.commit("legal")
        r = self.run_script("auto")
        self.assertIn("v1.0.0", r.stdout.splitlines()[0])

    def test_helper_named_writes_and_backticks(self):
        self.write("src/common/logic/commonMain/kotlin/Msg.kt",
                   "suspend fun go() = api.postForm(url) // `tick`\nfun f() = submitMessage(m)\n")
        self.write("README-in-src.md", "")
        self.write("src/README.md", "we search for things; searchUsers(x)\n")
        self.commit("helpers")
        r = self.run_script("v1.0.0")
        self.assertIn("api.postForm(url)", r.stdout)
        self.assertIn("submitMessage(m)", r.stdout)
        self.assertNotIn("`tick`", r.stdout)
        self.assertNotIn("searchUsers", r.stdout)

    def test_auto_without_a_final_tag_says_so(self):
        self.git("tag", "-d", "v1.0.0")
        r = self.run_script("auto")
        self.assertEqual(r.returncode, 0)
        self.assertIn("nothing to compare", r.stdout)

    def test_bad_arguments_exit_2(self):
        self.assertEqual(self.run_script().returncode, 2)
        self.assertEqual(self.run_script("v9.9.9").returncode, 2)


if __name__ == "__main__":
    unittest.main()
