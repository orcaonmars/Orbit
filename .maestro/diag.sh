#!/usr/bin/env bash
set -uo pipefail
here="$(cd "$(dirname "$0")" && pwd)"; apk="$1"; mode="$2"; n="$3"
. "$here/setup.sh"
cd "$here/nightly"
if [ "$mode" = perf ]; then
  adb root > /dev/null; sleep 3; adb wait-for-device
  sp=$(ls -d "$ANDROID_HOME"/ndk/*/simpleperf/bin/android/x86_64/simpleperf | tail -1); adb push "$sp" /data/local/tmp/simpleperf; adb shell chmod 755 /data/local/tmp/simpleperf
  maestro --device "$device" test 06-before-random.yaml 2>&1 | grep -v COMPLETED
  seeds=(20270114 20270133 20270123); seed=${seeds[$n]}
  pid=$(adb shell pidof "$app" | tr -d '\r'); adb logcat -c; adb shell rm -f '/data/anr/*'; adb shell dumpsys gfxinfo "$app" reset > /dev/null
  adb shell "/data/local/tmp/simpleperf record -e cpu-clock -f 150 -t $pid --call-graph dwarf,16384 --duration 110 -o /data/local/tmp/p.data > /data/local/tmp/sp.txt 2>&1" &
  rec=$!
  adb shell monkey -p "$app" -s "$seed" --throttle 50 --pct-syskeys 0 --ignore-crashes --ignore-timeouts --ignore-native-crashes -v -v 5000 > "$results/m.txt" 2>&1
  wait $rec; adb shell cat /data/local/tmp/sp.txt | tail -5
  grep -E "NOT RESP|CRASH|Events inj" "$results/m.txt"; adb logcat -d | grep -E "ANR in|Reason:" | cut -c1-200
  adb shell cat "/proc/$pid/schedstat"; adb shell dumpsys gfxinfo "$app" | grep -E "Total frames|Janky|percentile"
  echo "######## self"; adb shell "/data/local/tmp/simpleperf report -i /data/local/tmp/p.data --sort symbol -n 2>/dev/null" | cut -c1-200 | head -45
  echo "######## children"; adb shell "/data/local/tmp/simpleperf report -i /data/local/tmp/p.data --children --sort symbol 2>/dev/null" | cut -c1-210 | grep -E "^[0-9]" | head -260
  exit 0
fi
if [ "$mode" = full ]; then
  for i in 1 2; do
    ORBIT_RESULTS="$results/full$i" bash "$here/nightly/run.sh" "$apk" > "$results/full$i.txt" 2>&1 || { echo "######## full $i failed"; grep -vE "COMPLETED" "$results/full$i.txt" | cut -c1-300 | tail -60
      for d in $(grep -oE "^Failed: .*" "$results/full$i.txt" | sed 's/Failed: //; s/(seed.*//'); do l=$(find "$results/full$i/$d" -name maestro.log 2>/dev/null | head -1); [ -n "$l" ] && { echo "---- $d"; grep -vE "^\s+at " "$l" | tail -60 | cut -c1-900; }; done; }
    echo "full $i done"
  done
  exit 0
fi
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
    adb shell monkey -p "$target" -s "$seed" --throttle "${4:-50}" --pct-syskeys 0 --ignore-crashes --ignore-timeouts --ignore-native-crashes -v 5000 > "$results/m$i.txt" 2>&1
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
