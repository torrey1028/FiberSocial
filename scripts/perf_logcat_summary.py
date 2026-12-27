#!/usr/bin/env python3
"""Summarize the `perf` log lines of one cold start from a saved logcat (adb logcat -d).

The lines come from PerfLog and RequestTimingPlugin (debug and perf builds only; see
docs/planning/performance.md). Usage:

    perf_logcat_summary.py LOGCAT_FILE [PACKAGE]

Reads from the last process start of PACKAGE (default: the debug build) and prints the
start-up phases and one line per scenario mark. Times are seconds after the process start.
"""
import re
import sys

DEFAULT_PACKAGE = "com.myhobbyislearning.fibersocial.debug"
STAMP = re.compile(r"\d\d-\d\d (\d\d):(\d\d):(\d\d)\.(\d+)")
MARK = re.compile(r"FiberSocial: perf (start|end|event) (\S+)(?: (\d+)ms)?")
HTTP = re.compile(r"FiberSocial: perf http (\w+) (\S+) (\d+) (\d+)ms")


def seconds(line):
    m = STAMP.match(line)
    return int(m[1]) * 3600 + int(m[2]) * 60 + int(m[3]) + int(m[4]) / 1000 if m else None


def summarize(lines, package):
    starts = [i for i, l in enumerate(lines) if "Start proc" in l and package + "/" in l]
    if not starts:
        sys.exit("no process start of %s in the log" % package)
    lines = lines[starts[-1]:]
    t0 = seconds(lines[0])
    out = []
    day = 0  # logcat stamps have no date: add a day when the clock jumps back past midnight
    last = t0
    for line in lines:
        t = seconds(line)
        if t is None:
            continue
        # Lines of different buffers can be a few ms out of order: only a jump of half a day is a wrap.
        if t < last - 43200:
            day += 86400
        last = t
        t += day
        mark, http = MARK.search(line), HTTP.search(line)
        if mark:
            ms = " %sms" % mark[3] if mark[3] else ""
            out.append((t - t0, "%s %s%s" % (mark[1], mark[2], ms)))
        elif http:
            out.append((t - t0, "http %s %s -> %s in %sms" % http.groups()))
    requests = sum(1 for _, text in out if text.startswith("http"))
    for at, text in out:
        print("%7.3f  %s" % (at, text))
    print("requests: %d" % requests)


if __name__ == "__main__":
    if len(sys.argv) < 2:
        sys.exit(__doc__)
    with open(sys.argv[1], errors="replace") as handle:
        summarize(handle.read().splitlines(), sys.argv[2] if len(sys.argv) > 2 else DEFAULT_PACKAGE)
