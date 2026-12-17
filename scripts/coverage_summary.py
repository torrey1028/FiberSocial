#!/usr/bin/env python3
"""Print a Markdown table of Jacoco line and branch totals, for $GITHUB_STEP_SUMMARY.

Usage: coverage_summary.py LABEL=REPORT_XML [LABEL=REPORT_XML ...]

This is not a gate. It always exits 0. A report that is missing or cannot be
read gets a MISSING row and a ::warning:: line, so a failed report step
shows in the summary and does not fail the job.
"""
import sys
import xml.etree.ElementTree as ET


def totals(path):
    """(covered, missed) per metric, from the top-level counters of the report."""
    root = ET.parse(path).getroot()
    out = {}
    for c in root.findall("counter"):
        out[c.get("type")] = (int(c.get("covered")), int(c.get("missed")))
    return out


def cell(counts):
    if counts is None or sum(counts) == 0:
        return "n/a"
    covered, missed = counts
    return f"{100 * covered / (covered + missed):.1f} % ({covered}/{covered + missed})"


def main(argv):
    print("| Module | Line | Branch |")
    print("| --- | --- | --- |")
    for arg in argv:
        label, _, path = arg.partition("=")
        try:
            t = totals(path)
            if "LINE" not in t:
                raise ValueError("no LINE counter")
        except (OSError, ET.ParseError, ValueError) as e:
            print(f"| {label} | MISSING | MISSING |")
            print(f"::warning::No coverage report for {label} ({path}): {e}", file=sys.stderr)
            continue
        print(f"| {label} | {cell(t.get('LINE'))} | {cell(t.get('BRANCH'))} |")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
