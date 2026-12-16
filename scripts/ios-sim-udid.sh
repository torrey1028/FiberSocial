#!/usr/bin/env bash
# Print the UDID of an iPhone simulator that exists on this machine.
# On a fresh CI runner CoreSimulator may not be ready when xcodebuild asks for
# its destinations. In failed runs xcodebuild listed no simulators at all, while
# the same Xcode listed iPhone 17 on a later run. The first "simctl list" call
# blocks until the service is up (96 s in one run). Wait for that call, log the
# wait, then pick the device: the newest iOS runtime, an "iPhone N Pro" first,
# then any iPhone. Create one if none exists.
# Each call has a watchdog (macOS has no "timeout"), so a hung CoreSimulator
# fails the step loudly instead of hanging until the job timeout.
# Diagnostics go to stderr; only the UDID goes to stdout.
set -euo pipefail

echo "--- waiting for CoreSimulator (xcrun simctl list devices available)" >&2
start=$SECONDS
ready=0
# Seconds one "simctl list" call may take. The slowest known start is 96 s.
ATTEMPT_LIMIT=240
for attempt in 1 2 3; do
  if perl -e 'alarm shift; exec @ARGV' "$ATTEMPT_LIMIT" xcrun simctl list devices available >&2; then
    ready=1
    break
  fi
  echo "simctl list failed or took over $ATTEMPT_LIMIT s (attempt $attempt of 3); retry in 10 s" >&2
  sleep 10
done
if [ "$ready" -ne 1 ]; then
  echo "ERROR: CoreSimulator did not answer after $((SECONDS - start)) s." >&2
  exit 1
fi
echo "CoreSimulator ready after $((SECONDS - start)) s" >&2

exec python3 -I - <<'PY'
import json, re, subprocess, sys

PRO = re.compile(r"^iPhone [0-9]+ Pro$")

def simctl(*args):
    return json.loads(subprocess.check_output(["xcrun", "simctl", *args, "-j"], timeout=240))

def version_key(runtime):
    return (tuple(int(p) for p in runtime["version"].split(".") if p.isdigit()),
            runtime.get("buildversion", ""))

def name_key(name):
    # Highest model number first, then name, so the choice is stable.
    m = re.match(r"iPhone ([0-9]+)", name)
    return (-(int(m.group(1)) if m else 0), name)

def pick(items, name_of):
    """Prefer an "iPhone N Pro", then any iPhone. Return None if none fits."""
    phones = sorted((i for i in items if name_of(i).startswith("iPhone")),
                    key=lambda i: name_key(name_of(i)))
    pros = [i for i in phones if PRO.match(name_of(i))]
    return (pros or phones or [None])[0]

runtimes = [r for r in simctl("list", "runtimes")["runtimes"]
            if r.get("isAvailable") and r.get("platform", "iOS") == "iOS"
            and r["identifier"].split(".")[-1].startswith("iOS")]
if not runtimes:
    sys.exit("ERROR: no available iOS simulator runtime is installed on this runner.")
runtimes.sort(key=version_key, reverse=True)

devices = simctl("list", "devices", "available")["devices"]
for rt in runtimes:
    d = pick([d for d in devices.get(rt["identifier"], []) if d.get("isAvailable", True)],
             lambda d: d["name"])
    if d:
        print("Chosen simulator: %s (%s, %s)" % (d["name"], rt["name"], d["udid"]), file=sys.stderr)
        print(d["udid"])
        sys.exit(0)

rt = runtimes[0]
t = pick(rt.get("supportedDeviceTypes", []), lambda t: t["name"])
if not t:
    sys.exit("ERROR: runtime %s has no iPhone device type; none created." % rt["name"])
udid = subprocess.check_output(
    ["xcrun", "simctl", "create", "FiberSocial CI " + t["name"],
     t["identifier"], rt["identifier"]], text=True, timeout=240).strip()
print("Created simulator: %s (%s, %s)" % (t["name"], rt["name"], udid), file=sys.stderr)
print(udid)
PY
