#!/usr/bin/env bash
# The nightly checks, on one emulator:  bash .maestro/nightly/run.sh <app-debug.apk>
# 1. Android ends the app in the middle of a reply, with unsent words in the box, and in the middle of 200 photos.
# 2. 5,000 random taps and swipes. ORBIT_SEED repeats a run; the seed is printed.
set -euo pipefail
here="$(cd "$(dirname "$0")/.." && pwd)"
apk="${1:?Give the path of the debug APK}"
. "$here/setup.sh"
seed="${ORBIT_SEED:-$(date +%Y%m%d)}"
failed=()
cd "$here/nightly"

flow() {
  echo "== $1"
  if maestro --device "$device" test --debug-output "$results/$1" "$1.yaml" | tee "$results/$1.txt"; then return; fi
  # The page's own error is above. Maestro's own, such as a lost connection, is only in its log.
  find "$results/$1" -name maestro.log -exec grep -hE "ERROR|WARN|Exception" {} + | cut -c1-300 | tail -20 || true
  # A step that fails says FAILED. Without it Maestro itself broke off. This flow starts from a cleared app, so it can
  # start again, once.
  if [ "$1" = 06-before-random ] && [ -z "${2:-}" ] && ! grep -q "FAILED" "$results/$1.txt"; then
    echo "Maestro broke off. Starting $1 once more."
    flow "$1" again
  else
    failed+=("$1")
  fi
}

# While a reply is on its way a service keeps the app alive, and "am kill" spares it. Then end it the hard way.
end_process() {
  adb shell input keyevent KEYCODE_HOME
  sleep 2
  adb shell am kill "$app"
  sleep 1
  # Android 11 answers "unknown pid" to kill -9 through run-as. TERM ends the app there. The check below decides.
  local signal
  for signal in 9 TERM; do
    if adb shell pidof "$app" > /dev/null; then adb shell "run-as $app kill -$signal \$(pidof $app)" || true; sleep 1; fi
  done
  sleep 1
  if adb shell pidof "$app" > /dev/null; then echo "The app is still running" >&2; exit 1; fi
}

adb logcat -c || true
flow 01-stream-start
end_process
flow 02-stream-after
end_process
flow 03-draft-after
flow 04-upload-start
end_process
flow 05-upload-after
orbit_healthy "$results/process-death.log" || failed+=(process-death-log)

echo "== Random taps, seed $seed"
flow 06-before-random
adb logcat -c || true
# Four a second. The emulator draws about ten frames a second without a graphics card. Taps every 50 ms pile up faster
# than that, and Android 11 calls the queue a freeze, in the system's own apps too.
# Without the ignore options the run ends when any app crashes, such as the keyboard of Android 8.
adb shell monkey -p "$app" -s "$seed" --throttle 250 --pct-syskeys 0 \
  --ignore-crashes --ignore-timeouts --ignore-native-crashes -v 5000 > "$results/monkey.txt" 2>&1 || failed+=(random-taps)
grep -E "Events injected|CRASH|NOT RESPONDING|aborted" "$results/monkey.txt" || true
if grep -E "(CRASH|NOT RESPONDING): $app" "$results/monkey.txt"; then failed+=(random-taps-crash); fi
grep -q "Events injected: 5000" "$results/monkey.txt" || failed+=(random-taps-unfinished)
orbit_healthy "$results/random-taps.log" || failed+=(random-taps-log)

if [ ${#failed[@]} -gt 0 ]; then echo "Failed: ${failed[*]} (seed $seed)" >&2; exit 1; fi
echo "All nightly checks passed (seed $seed)."
