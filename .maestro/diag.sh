#!/usr/bin/env bash
set -uo pipefail
here="$(cd "$(dirname "$0")" && pwd)"; apk="$1"
. "$here/setup.sh"
cd "$here/nightly"
maestro --device "$device" test 06-before-random.yaml | tail -2
for seed in 20270101 20270133 20270123; do
  adb logcat -c
  adb shell monkey -p "$app" -s $seed --throttle 50 --pct-syskeys 0 --ignore-crashes --ignore-timeouts --ignore-native-crashes -v 5000 > /dev/null 2>&1
  echo "######## seed $seed"; if orbit_healthy "$results/$seed.log"; then echo healthy; else echo "NOT healthy"; fi
done
