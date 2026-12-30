#!/usr/bin/env bash
# Runs the journeys against a debug build on one emulator:
#   bash .maestro/run.sh <app-debug.apk> [journey.yaml ...]
# Needs adb, Maestro and Python 3. ORBIT_DEVICE picks the emulator, ORBIT_RESULTS the results folder.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
apk="${1:?Give the path of the debug APK}"; shift
. "$here/setup.sh"

cd "$here"
if [ $# -eq 0 ]; then set -- [0-9]*.yaml; fi
failed=()
for flow in "$@"; do
  name="$(basename "$flow" .yaml)"
  echo "== $name"
  adb logcat -c || true
  if [ "$name" = 06-share-in ]; then
    adb shell pm clear "$app" > /dev/null
    adb shell "am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT 'Shared words from another app' -p $app" > /dev/null
  fi
  ok=yes
  maestro --device "$device" test --debug-output "$results/$name" "$flow" || ok=no
  # A crash fails the journey even when its last step passed.
  orbit_healthy "$results/$name.log" || ok=no
  [ "$ok" = yes ] || failed+=("$name")
done
adb shell settings put system accelerometer_rotation 1 || true
if [ ${#failed[@]} -gt 0 ]; then echo "Failed: ${failed[*]}" >&2; exit 1; fi
echo "All journeys passed."
