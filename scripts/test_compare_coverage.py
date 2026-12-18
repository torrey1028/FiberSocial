#!/usr/bin/env python3
"""Tests for compare_coverage.py. Run: python3 -m unittest scripts/test_compare_coverage.py"""
import os
import subprocess
import sys
import tempfile
import unittest

SCRIPT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "compare_coverage.py")


def report(instr, branch):
    """A minimal Jacoco XML. Each argument is a (covered, missed) pair."""
    return (
        '<report name="t"><package name="p"><class name="p/C"><method name="m" desc="()V" line="1">'
        f'<counter type="INSTRUCTION" missed="{instr[1]}" covered="{instr[0]}"/>'
        f'<counter type="BRANCH" missed="{branch[1]}" covered="{branch[0]}"/>'
        "</method></class></package></report>"
    )


class CompareCoverageTest(unittest.TestCase):
    def run_script(self, current, baseline=None, label="JVM"):
        with tempfile.TemporaryDirectory() as d:
            paths = []
            for name, xml in (("cur.xml", current), ("base.xml", baseline)):
                if xml is not None:
                    path = os.path.join(d, name)
                    with open(path, "w") as f:
                        f.write(xml)
                    paths.append(path)
            r = subprocess.run(
                [sys.executable, "-I", SCRIPT, label, *paths], capture_output=True, text=True
            )
            return r.returncode, r.stdout

    GOOD = report((938, 62), (869, 131))  # 93.8 % / 86.9 %

    def test_good_report_without_baseline_passes(self):
        rc, _ = self.run_script(self.GOOD)
        self.assertEqual(rc, 0)

    def test_below_instruction_floor_fails_without_baseline(self):
        rc, out = self.run_script(report((910, 90), (869, 131)))
        self.assertEqual(rc, 1)
        self.assertIn("INSTRUCTION", out)
        self.assertIn("BELOW FLOOR", out)

    def test_below_branch_floor_fails_without_baseline(self):
        rc, out = self.run_script(report((938, 62), (840, 160)))
        self.assertEqual(rc, 1)
        self.assertIn("BELOW FLOOR", out)

    def test_small_drop_above_floor_passes_with_baseline(self):
        # 0.5 point drop from the baseline: inside the 1 point allowance.
        rc, _ = self.run_script(report((933, 67), (864, 136)), self.GOOD)
        self.assertEqual(rc, 0)

    def test_drop_above_allowance_fails_with_baseline(self):
        rc, out = self.run_script(report((925, 75), (869, 131)), self.GOOD)
        self.assertEqual(rc, 1)
        self.assertIn("REGRESSION", out)

    def test_floor_applies_even_when_relative_check_passes(self):
        # The baseline is already below the floor, so the relative check passes
        # but the floor must still fail the run.
        low = report((900, 100), (869, 131))
        rc, out = self.run_script(low, low)
        self.assertEqual(rc, 1)
        self.assertIn("BELOW FLOOR", out)

    def test_empty_report_fails(self):
        rc, _ = self.run_script("<report/>")
        self.assertEqual(rc, 1)

    def test_corrupt_report_is_exit_2(self):
        rc, _ = self.run_script("not xml")
        self.assertEqual(rc, 2)

    def test_unknown_label_is_exit_2(self):
        rc, _ = self.run_script(self.GOOD, label="nope")
        self.assertEqual(rc, 2)

    def test_compose_app_floor(self):
        # 87.2 % / 70.9 % (measured): passes. 85.9 % instruction: below its 86 % floor.
        ok = report((872, 128), (709, 291))
        self.assertEqual(self.run_script(ok, label="composeApp")[0], 0)
        rc, out = self.run_script(report((859, 141), (709, 291)), label="composeApp")
        self.assertEqual(rc, 1)
        self.assertIn("BELOW FLOOR", out)

    def test_app_floor(self):
        # 70.1 % / 50.8 % (measured): passes. 44 % branch: below its 45 % floor.
        ok = report((701, 299), (508, 492))
        self.assertEqual(self.run_script(ok, label="app")[0], 0)
        rc, out = self.run_script(report((701, 299), (440, 560)), label="app")
        self.assertEqual(rc, 1)
        self.assertIn("BELOW FLOOR", out)

    def test_app_ratchet_drop_fails_below_85_percent(self):
        # app tolerates 0.5 points (run-to-run noise); a 0.6 point drop fails.
        base = report((701, 299), (508, 492))
        rc, out = self.run_script(report((695, 305), (508, 492)), base, label="app")
        self.assertEqual(rc, 1)
        self.assertIn("REGRESSION", out)
        self.assertEqual(self.run_script(report((720, 280), (520, 480)), base, label="app")[0], 0)

    def test_app_branch_is_floor_only(self):
        # One covered branch lost: ratcheted it would fail, but BRANCH is floor-only for app.
        base = report((701, 299), (508, 492))
        rc, out = self.run_script(report((701, 299), (500, 500)), base, label="app")
        self.assertEqual(rc, 0)
        self.assertIn("floor only", out)
        # The floor still applies to a floor-only metric.
        rc, out = self.run_script(report((701, 299), (440, 560)), base, label="app")
        self.assertEqual(rc, 1)
        self.assertIn("BELOW FLOOR", out)
        # INSTRUCTION is still ratcheted for app.
        rc, out = self.run_script(report((695, 305), (508, 492)), base, label="app")
        self.assertEqual(rc, 1)
        self.assertIn("REGRESSION", out)

    def test_compose_app_branch_is_ratcheted(self):
        base = report((872, 128), (709, 291))
        rc, out = self.run_script(report((872, 128), (700, 300)), base, label="composeApp")
        self.assertEqual(rc, 1)
        self.assertIn("REGRESSION", out)

    def test_app_tolerates_04_point_drop(self):
        base = report((701, 299), (508, 492))
        rc, out = self.run_script(report((697, 303), (508, 492)), base, label="app")
        self.assertEqual(rc, 0, out)

    def test_compose_app_tolerates_04_point_drop(self):
        base = report((872, 128), (709, 291))
        # 0.4 point drop on both metrics, above and below 85 %.
        rc, out = self.run_script(report((868, 132), (705, 295)), base, label="composeApp")
        self.assertEqual(rc, 0, out)

    def test_compose_app_fails_06_point_drop(self):
        base = report((872, 128), (709, 291))
        rc, out = self.run_script(report((872, 128), (703, 297)), base, label="composeApp")
        self.assertEqual(rc, 1)
        self.assertIn("REGRESSION", out)
        rc, out = self.run_script(report((866, 134), (709, 291)), base, label="composeApp")
        self.assertEqual(rc, 1)
        self.assertIn("REGRESSION", out)

    def test_tolerance_does_not_lift_the_floor(self):
        # 0.4 point drop passes the ratchet but lands below the 70 % branch floor.
        base = report((872, 128), (702, 298))
        rc, out = self.run_script(report((872, 128), (698, 302)), base, label="composeApp")
        self.assertEqual(rc, 1)
        self.assertIn("BELOW FLOOR", out)

    def test_jvm_keeps_default_tolerance(self):
        # JVM is not in RATCHET_TOLERANCE_BY_LABEL: above 85 % it allows under 1 point.
        rc, _ = self.run_script(report((930, 70), (869, 131)), self.GOOD)
        self.assertEqual(rc, 0)
        rc, out = self.run_script(report((925, 75), (869, 131)), self.GOOD)
        self.assertEqual(rc, 1)
        self.assertIn("REGRESSION", out)

    def test_allowed_drop_default_rule(self):
        sys.path.insert(0, os.path.dirname(SCRIPT))
        import compare_coverage as cc
        self.assertEqual(cc.allowed_drop(0.7, "JVM"), 0.001)
        self.assertEqual(cc.allowed_drop(0.9, "JVM"), 0.01)
        self.assertEqual(cc.allowed_drop(0.7, "composeApp"), 0.005)
        self.assertEqual(cc.allowed_drop(0.9, "app"), 0.005)


if __name__ == "__main__":
    unittest.main()
