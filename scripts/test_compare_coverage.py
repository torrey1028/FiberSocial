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
    def run_script(self, current, baseline=None):
        with tempfile.TemporaryDirectory() as d:
            paths = []
            for name, xml in (("cur.xml", current), ("base.xml", baseline)):
                if xml is not None:
                    path = os.path.join(d, name)
                    with open(path, "w") as f:
                        f.write(xml)
                    paths.append(path)
            r = subprocess.run(
                [sys.executable, "-I", SCRIPT, "T", *paths], capture_output=True, text=True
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


if __name__ == "__main__":
    unittest.main()
