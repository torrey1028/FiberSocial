#!/usr/bin/env python3
"""Compare report-wide Jacoco coverage totals against a baseline report.

Single source of truth for the coverage gate: called by both CI
(.github/workflows/tests.yml) and the local runner (src/common/test.sh),
so the metrics and tolerance cannot drift between them.

Usage: compare_coverage.py LABEL REPORT_XML [BASELINE_XML]

Prints INSTRUCTION/BRANCH percentages and always checks each metric against
an absolute floor (COVERAGE_FLOORS_BY_LABEL), with or without a baseline.
With a baseline, it also marks each metric OK/REGRESSION, except a metric
listed in FLOOR_ONLY_METRICS: that one is checked against its floor only.
Below HIGH_COVERAGE_THRESHOLD, only a 0.1% rounding tolerance is allowed. Once baseline coverage is above that threshold,
PRs may regress it by up to (but not including) 1 point. A label in RATCHET_TOLERANCE_BY_LABEL
replaces both rules with one fixed tolerance at every level (a drop up to and including it passes) — past that
threshold we're into diminishing returns on squeezing out more coverage,
so a small regression there isn't worth blocking a PR over. On regression
it also prints exactly what to fix: how many more units must be covered
to pass, and a method-level diff of where coverage got worse relative to
the baseline — so the gap can be closed without re-running coverage
locally.

The floor stops the ratchet from sliding: without it, every merge may lose
up to 1 point, so coverage could erode far below today's level one merge at a
time. A missing baseline therefore skips only the relative check; the floor
still applies. Raise a floor when coverage rises. Never lower one to pass.

Exit codes: 0 = ok, 1 = regression or below floor,
2 = could not run (missing/corrupt report) — callers must not report 2 as
a coverage regression.
"""
import math
import sys
import xml.etree.ElementTree as ET

METRICS = ("INSTRUCTION", "BRANCH")
ROUNDING_TOLERANCE = 0.001  # 0.1 % rounding tolerance, always applied
HIGH_COVERAGE_THRESHOLD = 0.85
HIGH_COVERAGE_REGRESSION_ALLOWANCE = 0.01  # < 1 point regression allowed above the threshold
MAX_DIFF_ROWS = 25

# Absolute floors per report label, checked on every run. A new label needs an
# entry here: an unknown label is an error (exit 2), never a silent pass.
# JVM (:common): about 1.8 points below the main values measured on 2026-12-15
# (INSTRUCTION 93.8 %, BRANCH 86.9 %) so normal churn passes, but a slide of
# several merges does not.
# composeApp and app (TST-F4, WP15): the main values measured on 2026-12-17,
# minus 0.5 points, rounded down to a whole point.
#   composeApp: INSTRUCTION 87.2 %, BRANCH 70.9 %
#   app:        INSTRUCTION 70.1 %, BRANCH 50.8 % (126 branches: one branch is 0.8 points)
# The app BRANCH floor is 45 %, lower than measured minus 0.5: the metric is
# floor-only (see FLOOR_ONLY_METRICS), so the floor is its only guard.
COVERAGE_FLOORS_BY_LABEL = {
    "JVM": {"INSTRUCTION": 0.92, "BRANCH": 0.85},
    "composeApp": {"INSTRUCTION": 0.86, "BRANCH": 0.70},
    "app": {"INSTRUCTION": 0.69, "BRANCH": 0.45},
}

# Per-label ratchet tolerance, as a fraction. It replaces the 0.1 point / 1 point rule
# above for that label, at every coverage level: a drop up to and including it passes.
# :composeApp and :app report different coverage for identical code from run to run
# (about 0.3 points: 12 of 4291 branches on composeApp, 23 of 2733 instructions on app),
# so the 0.1 point rule fails unrelated PRs. 0.5 points is above that noise and still
# catches the loss of 20 or more branches. Floors are unchanged. JVM keeps the default rule.
# Not all of the :app INSTRUCTION gap between a PR run and a main run is noise: PR runs build
# with blank Ravelry credentials, so the blank-credential branch in
# `AuthAndroidViewModel`'s init block (login/AuthAndroidViewModel.kt) runs on PRs only. That
# is a fixed offset, not run-to-run variation.
RATCHET_TOLERANCE_BY_LABEL = {
    "composeApp": 0.005,
    "app": 0.005,
}

# Metrics that skip the baseline ratchet and are checked against the floor only.
# :app has only 126 branches, so the 0.1 point ratchet would fail a PR that adds
# one `if` or deletes one covered branch. Keep this list short.
FLOOR_ONLY_METRICS = {
    "app": {"BRANCH"},
}

# kotlinx.serialization's encoder-side codegen. Under Kotlin 2.0 this lived in the
# generated $$serializer class, already excluded from the report at the jacoco-config
# level (see common/build.gradle.kts). Kotlin 2.4/K2 moved it directly into the main
# data class instead, so it now shows up here by name. It's dead code for any DTO
# that's only ever deserialized (never re-encoded to JSON) — which is nearly all of
# them — so it's excluded here the same way, just at method instead of class
# granularity. See PR #139/#150 for the investigation that root-caused this.
EXCLUDED_METHOD_PREFIXES = ("write$Self",)


def is_excluded_method(name):
    return any(name.startswith(p) for p in EXCLUDED_METHOD_PREFIXES)


def allowed_drop(baseline, label=None):
    if label in RATCHET_TOLERANCE_BY_LABEL:
        return RATCHET_TOLERANCE_BY_LABEL[label]
    if baseline > HIGH_COVERAGE_THRESHOLD:
        return HIGH_COVERAGE_REGRESSION_ALLOWANCE
    return ROUNDING_TOLERANCE


def total_counts(path):
    """Report-wide covered/missed per metric, summed from per-method counters
    (excluding EXCLUDED_METHOD_PREFIXES) rather than trusted from the report's own
    top-level <counter> aggregate, so the exclusion actually affects the totals."""
    root = ET.parse(path).getroot()
    totals = {}
    for pkg in root.iter("package"):
        for cls in pkg.iter("class"):
            for meth in cls.iter("method"):
                if is_excluded_method(meth.get("name", "")):
                    continue
                for c in meth.iter("counter"):
                    t = c.get("type")
                    if t in METRICS:
                        cur_c, cur_m = totals.get(t, (0, 0))
                        totals[t] = (cur_c + int(c.get("covered")), cur_m + int(c.get("missed")))
    return {t: v for t, v in totals.items() if v[0] + v[1] > 0}


def method_misses(path):
    """(class, method, line) -> {metric: missed} for methods missing anything."""
    root = ET.parse(path).getroot()
    out = {}
    for pkg in root.iter("package"):
        for cls in pkg.iter("class"):
            cname = cls.get("name", "?").split("/")[-1]
            for meth in cls.iter("method"):
                if is_excluded_method(meth.get("name", "?")):
                    continue
                key = (cname, meth.get("name", "?"), meth.get("line", "?"))
                missed = {}
                for c in meth.iter("counter"):
                    if c.get("type") in METRICS and int(c.get("missed")) > 0:
                        missed[c.get("type")] = int(c.get("missed"))
                if missed:
                    out[key] = missed
    return out


def print_regression_detail(report, baseline):
    """Method-level diff: where the PR is less covered than the baseline was.

    Keys are (class, method, declaration line); a method that merely moved
    shows as removed+added, which is noisy but still points at the right
    code. Sorted worst-first so the top row is the first thing to test.
    """
    current, base = method_misses(report), method_misses(baseline)
    worse = []
    for key, missed in current.items():
        base_missed = base.get(key, {})
        delta = {t: n - base_missed.get(t, 0) for t, n in missed.items() if n > base_missed.get(t, 0)}
        if delta:
            worse.append((key, missed, delta))
    if not worse:
        print(
            "  (no single method got worse — the drop comes from covered code shrinking\n"
            "   relative to new untested lines; see the uploaded coverage-report artifact)"
        )
        return
    worse.sort(key=lambda w: (-max(w[2].values()), w[0]))
    print(f"  Methods less covered than baseline (worst first, max {MAX_DIFF_ROWS}):")
    for (cls, meth, line), missed, delta in worse[:MAX_DIFF_ROWS]:
        parts = ", ".join(
            f"{t.lower()} missed {missed[t]} (+{delta[t]})" for t in METRICS if t in delta
        )
        print(f"    {cls}.{meth} (line {line}): {parts}")
    if len(worse) > MAX_DIFF_ROWS:
        print(f"    … and {len(worse) - MAX_DIFF_ROWS} more")


def check_floors(label, current):
    """Print each metric against its absolute floor; return the metrics below it."""
    floors = COVERAGE_FLOORS_BY_LABEL.get(label)
    if floors is None:
        raise ValueError(f"no coverage floors for label {label!r}; add it to COVERAGE_FLOORS_BY_LABEL")
    below = []
    for t in METRICS:
        cov, mis = current.get(t, (0, 0))
        pct = cov / (cov + mis) if cov + mis else 0
        floor = floors[t]
        ok = pct >= floor
        print(f"{label} {t}: {pct:.3%} ({cov}/{cov + mis})  floor {floor:.1%}  {'OK' if ok else 'BELOW FLOOR'}")
        if not ok:
            need = max(1, math.ceil(floor * (cov + mis)) - cov)
            unit = "branches" if t == "BRANCH" else "instructions"
            print(f"  -> cover at least {need} more {unit} to reach the floor")
            below.append(t)
    return below


def main():
    label, report = sys.argv[1], sys.argv[2]
    baseline = sys.argv[3] if len(sys.argv) > 3 else ""

    current = total_counts(report)
    below_floor = check_floors(label, current)
    if not baseline:
        print(f"{label}: no baseline given, only the absolute floor was checked")
        return 1 if below_floor else 0

    base = total_counts(baseline)
    failed = []
    for t in METRICS:
        if t in FLOOR_ONLY_METRICS.get(label, ()):
            print(f"{label} {t}: floor only, no ratchet")
            continue
        b_cov, b_mis = base.get(t, (0, 0))
        c_cov, c_mis = current.get(t, (0, 0))
        b = b_cov / (b_cov + b_mis) if b_cov + b_mis else 0
        c = c_cov / (c_cov + c_mis) if c_cov + c_mis else 0
        drop = allowed_drop(b, label)
        strict = label not in RATCHET_TOLERANCE_BY_LABEL and b > HIGH_COVERAGE_THRESHOLD
        ok = c > b - drop if strict else c >= b - drop
        print(
            f"{label} {t}: {c:.3%} ({c_cov}/{c_cov + c_mis}) vs baseline "
            f"{b:.3%} ({b_cov}/{b_cov + b_mis})  {'OK' if ok else 'REGRESSION'}"
        )
        if not ok:
            # Smallest n with (c_cov + n) / total >= floor.
            total = c_cov + c_mis
            floor = b - drop
            need = max(1, math.ceil(floor * total) - c_cov)
            unit = "branches" if t == "BRANCH" else "instructions"
            print(f"  -> cover at least {need} more {unit} to pass")
            failed.append(t)

    if failed:
        print_regression_detail(report, baseline)
    return 1 if failed or below_floor else 0


if __name__ == "__main__":
    try:
        sys.exit(main())
    except Exception as e:  # a missing/corrupt report must not read as a regression
        print(f"ERROR: coverage comparison could not run: {e}", file=sys.stderr)
        sys.exit(2)
