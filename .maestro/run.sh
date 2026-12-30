#!/usr/bin/env bash
# Runs the journeys against a debug build on one emulator:
#   bash .maestro/run.sh <app-debug.apk> [journey.yaml ...]
# Needs adb, Maestro and Python 3. ORBIT_DEVICE picks the emulator, ORBIT_RESULTS the results folder.
set -euo pipefail
here="$(cd "$(dirname "$0")" && pwd)"
apk="${1:?Give the path of the debug APK}"; shift
device="${ORBIT_DEVICE:-emulator-5554}"
results="${ORBIT_RESULTS:-$here/../build/journeys}"
app=io.github.orcaonmars.orbit.debug
port=18790
# These journeys clear the app's data, so they never run on a real phone.
case "$device" in emulator-*) ;; *) echo "Only an emulator, not $device" >&2; exit 1 ;; esac
export MAESTRO_CLI_NO_ANALYTICS=1 PYTHONDONTWRITEBYTECODE=1
adb() { MSYS_NO_PATHCONV=1 command adb -s "$device" "$@"; }

mkdir -p "$results"
photos="$(mktemp -d)"
python3 "$here/fake_provider.py" "$port" > "$results/provider.txt" 2>&1 &
provider=$!
trap 'kill "$provider" 2> /dev/null || true; rm -rf "$photos"' EXIT

# A slow emulator can report its own home screen as frozen, and that message would cover the app.
# A frozen or crashed Orbit is still caught in the log below.
adb shell settings put global hide_error_dialogs 1
adb install -r "$apk" > /dev/null
python3 "$here/make_photos.py" "$photos" 200
adb shell rm -rf /sdcard/Pictures/OrbitTest
(cd "$photos" && adb push . /sdcard/Pictures/OrbitTest/ > /dev/null)
adb shell content call --uri content://media --method scan_volume --arg external_primary > /dev/null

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
  adb logcat -d > "$results/$name.log" 2>&1 || true
  # A crash fails the journey even when its last step passed.
  if grep -E "FATAL EXCEPTION|ANR in $app|Fatal signal" "$results/$name.log" | grep -v grep; then ok=no; fi
  [ "$ok" = yes ] || failed+=("$name")
done
adb shell settings put system accelerometer_rotation 1 || true
if [ ${#failed[@]} -gt 0 ]; then echo "Failed: ${failed[*]}" >&2; exit 1; fi
echo "All journeys passed."
