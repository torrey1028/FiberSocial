#!/usr/bin/env bash
# Print the UDID of an iPhone simulator that exists on this machine.
# CI runners do not all ship the same named simulator, so a hard-coded
# "name=iPhone 17" destination fails on some of them. Pick the first available
# iPhone on the newest installed iOS runtime. Create one if none exists.
# Diagnostics go to stderr; only the UDID goes to stdout.
set -euo pipefail

echo "--- xcrun simctl list devices available" >&2
xcrun simctl list devices available >&2

exec python3 -I - <<'PY'
import json, subprocess, sys

def simctl(*args):
    return json.loads(subprocess.check_output(["xcrun", "simctl", *args, "-j"]))

def version_key(runtime):
    return tuple(int(p) for p in runtime["version"].split(".") if p.isdigit())

runtimes = [r for r in simctl("list", "runtimes")["runtimes"]
            if r.get("isAvailable") and r.get("platform", "iOS") == "iOS"
            and r["identifier"].split(".")[-1].startswith("iOS")]
if not runtimes:
    sys.exit("ERROR: no available iOS simulator runtime is installed on this runner.")
runtimes.sort(key=version_key, reverse=True)

devices = simctl("list", "devices", "available")["devices"]
for rt in runtimes:
    phones = [d for d in devices.get(rt["identifier"], [])
              if d.get("isAvailable", True) and d["name"].startswith("iPhone")]
    if phones:
        d = phones[0]
        print("Chosen simulator: %s (%s, %s)" % (d["name"], rt["name"], d["udid"]), file=sys.stderr)
        print(d["udid"])
        sys.exit(0)

rt = runtimes[0]
types = [t for t in rt.get("supportedDeviceTypes", []) if t["name"].startswith("iPhone")]
if not types:
    sys.exit("ERROR: runtime %s supports no iPhone device type." % rt["name"])
udid = subprocess.check_output(
    ["xcrun", "simctl", "create", "FiberSocial CI " + types[-1]["name"],
     types[-1]["identifier"], rt["identifier"]], text=True).strip()
print("Created simulator: %s (%s, %s)" % (types[-1]["name"], rt["name"], udid), file=sys.stderr)
print(udid)
PY
