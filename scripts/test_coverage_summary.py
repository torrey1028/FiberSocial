#!/usr/bin/env python3
"""Tests for coverage_summary.py. Run: python3 -m unittest scripts/test_coverage_summary.py"""
import os
import subprocess
import sys
import tempfile
import unittest

SCRIPT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "coverage_summary.py")
XML = (
    '<report name="t"><counter type="INSTRUCTION" missed="5" covered="5"/>'
    '<counter type="BRANCH" missed="1" covered="3"/>'
    '<counter type="LINE" missed="1" covered="3"/></report>'
)


class CoverageSummaryTest(unittest.TestCase):
    def run_script(self, *args):
        return subprocess.run([sys.executable, "-I", SCRIPT, *args], capture_output=True, text=True)

    def test_totals_row(self):
        with tempfile.TemporaryDirectory() as d:
            path = os.path.join(d, "r.xml")
            with open(path, "w") as f:
                f.write(XML)
            r = self.run_script(f"composeApp={path}")
        self.assertEqual(r.returncode, 0)
        self.assertIn("| composeApp | 75.0 % (3/4) | 75.0 % (3/4) |", r.stdout)

    def test_missing_report_is_visible_and_not_a_failure(self):
        r = self.run_script("app=/nonexistent/report.xml")
        self.assertEqual(r.returncode, 0)
        self.assertIn("| app | MISSING | MISSING |", r.stdout)
        self.assertIn("::warning::", r.stderr)


if __name__ == "__main__":
    unittest.main()
