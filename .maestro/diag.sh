#!/usr/bin/env bash
set -uo pipefail
here="$(cd "$(dirname "$0")" && pwd)"; apk="$1"
. "$here/setup.sh"
cd "$here/nightly"
maestro --device "$device" test 06-before-random.yaml | tail -2
for stop in no yes; do
  adb logcat -c
  adb shell monkey -p "$app" -s 7 --throttle 250 --pct-syskeys 0 --pct-appswitch 0 --ignore-crashes --ignore-timeouts --ignore-native-crashes -v 300 > "$results/m.txt" 2>&1 &
  m=$!; sleep 8
  if [ $stop = yes ]; then pid=$(adb shell pidof "$app" | tr -d '\r'); adb shell "run-as $app kill -STOP $pid"; sleep 14; adb shell "run-as $app kill -CONT $pid"; fi
  wait $m; sleep 5
  echo "######## stopped: $stop"; grep -E "NOT RESP|CRASH" "$results/m.txt"
  if orbit_healthy "$results/$stop.log"; then echo "healthy"; else echo "NOT healthy"; fi
done
