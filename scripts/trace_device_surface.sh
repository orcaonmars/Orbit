#!/usr/bin/env bash
# Optional diagnostic after a real gate failure. Re-run just the synthetic share/import group.
set -euo pipefail
adb="${ANDROID_HOME:?}/platform-tools/adb"
package=io.github.orcaonmars.orbit.debug
runner=com.hydrogen.ai.SecurityDeviceInstrumentation
case "$("$adb" shell getprop ro.hardware | tr -d '\r')" in ranchu|goldfish) ;; *) exit 1 ;; esac
[[ "$("$adb" shell getprop ro.build.version.sdk | tr -d '\r')" == 35 ]]
dir=$(mktemp -d)
javac --add-modules jdk.jdi -d "$dir" scripts/SurfaceLifetime.java
bash gradlew --console=plain --max-workers=2 "-Porbit.testRunner=$runner" :app:installDebug :app:installDebugAndroidTest
"$adb" shell pm clear "$package" | grep -q Success
port=""
test_pid=""
cleanup() {
  "$adb" shell am clear-debug-app >/dev/null
  if [[ -n $port ]]; then "$adb" forward --remove "tcp:$port" >/dev/null; fi
  if [[ -n $test_pid ]]; then kill "$test_pid" 2>/dev/null || true; fi
}
trap cleanup EXIT
"$adb" shell am set-debug-app -w "$package"
timeout 180 "$adb" shell am instrument -w -e disposableSynthetic true "$package.test/$runner" > "$dir/result" &
test_pid=$!
pid=""
for _ in $(seq 1 100); do
  pid=$("$adb" shell pidof -s "$package" 2>/dev/null | tr -d '\r' || true)
  if [[ $pid =~ ^[0-9]+$ ]] && grep -qw "$pid" < <(timeout 1 "$adb" jdwp); then break; fi
  pid=""
  sleep .2
done
[[ $pid =~ ^[0-9]+$ ]]
port=$("$adb" forward tcp:0 "jdwp:$pid")
timeout 180 java --add-modules jdk.jdi -cp "$dir" SurfaceLifetime "$port"
wait "$test_pid"
test_pid=""
grep -q ORBIT_SECURITY_DEVICE_PASS "$dir/result"
