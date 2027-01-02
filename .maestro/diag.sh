#!/usr/bin/env bash
set -uo pipefail
here="$(cd "$(dirname "$0")" && pwd)"; apk="$1"; mode="$2"; n="$3"
. "$here/setup.sh"
cd "$here/nightly"
if [ "$mode" = setup ]; then
  for i in 1 2 3 4 5 6 7 8 9 10 11 12; do
    if ! maestro --device "$device" test --debug-output "$results/$i" 06-before-random.yaml > "$results/$i.txt" 2>&1; then
      echo "######## round $i failed"; grep -v COMPLETED "$results/$i.txt"
      adb shell uiautomator dump /sdcard/u.xml > /dev/null; adb shell cat /sdcard/u.xml | grep -oE '(text|content-desc|resource-id)="[^"]+"|bounds="[^"]+"' | paste -sd' ' | cut -c1-6000
      adb shell dumpsys input_method | grep -E "mInputShown|mCurFocusedWindow" ; adb shell dumpsys window | grep -E "mCurrentFocus"
      find "$results/$i" -name maestro.log | xargs -r tail -120 | grep -vE "^\s+at " | cut -c1-500
    else echo "round $i ok"; fi
  done
else
  adb root > /dev/null; sleep 3; adb wait-for-device
  for i in 1 2 3; do
    seed=20270101; [ "$i" = 1 ] || seed=$((20270101 + n * 10 + i))
    adb shell am force-stop "$app"; adb shell rm -f '/data/anr/*'
    maestro --device "$device" test 06-before-random.yaml 2>&1 | grep -v COMPLETED
    target="$app"; [ "$mode" = control ] && target=com.android.settings
    adb shell nproc; adb logcat -c
    adb shell monkey -p "$target" -s "$seed" --throttle 50 --pct-syskeys 0 --ignore-crashes --ignore-timeouts --ignore-native-crashes -v 5000 > "$results/m$i.txt" 2>&1
    echo "######## seed $seed"; grep -E "NOT RESP|CRASH|Events inj" "$results/m$i.txt" | sort | uniq -c
    adb logcat -d | grep -E "Skipped [0-9]{2,} frames|ANR in|Davey|Slow (Looper|dispatch)|Process: $app" | cut -c1-260 | tail -45
    pid=$(adb shell pidof "$target" | tr -d '\r'); echo "pid $pid $(adb shell cat /proc/${pid%% *}/schedstat)"
    for f in $(adb shell ls /data/anr | tr -d '\r'); do
      echo "---- trace $f"; adb shell cat "/data/anr/$f" > "$results/t.txt"
      grep -m1 -A3 "Cmd line: $app" "$results/t.txt"; awk '/^"main"/{p=1} p{print} p&&/^$/{exit}' "$results/t.txt" | cut -c1-200 | head -120
      grep -A25 -E '^"RenderThread"' "$results/t.txt" | head -28
    done
  done
fi
exit 0
