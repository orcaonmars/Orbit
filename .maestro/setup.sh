# Shared by run.sh and nightly/run.sh, which set "here" (this folder) and "apk" first.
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
# A frozen or crashed Pagoda is still caught in the log below.
adb shell settings put global hide_error_dialogs 1
# Room for the whole run, so a crash early on is still in the log at the end.
adb logcat -G 16M || true
adb install -r "$apk" > /dev/null
# The very first start after an install can take longer than Maestro waits.
adb shell am start -W -n "$app/com.hydrogen.ai.MainActivity" > /dev/null
adb shell am force-stop "$app"
python3 "$here/make_photos.py" "$photos" 200
adb shell rm -rf /sdcard/Pictures/OrbitTest
(cd "$photos" && adb push . /sdcard/Pictures/OrbitTest/ > /dev/null)
# Tell Android about the new pictures. Versions before 11 take them one at a time.
if [ "$(adb shell getprop ro.build.version.sdk | tr -d '\r')" -ge 30 ]; then
  adb shell content call --uri content://media --method scan_volume --arg external_primary > /dev/null
else
  adb shell 'for f in /sdcard/Pictures/OrbitTest/*; do am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file://$f"; done' > /dev/null
fi

# Prints a crash or freeze of Pagoda from the device log and fails if there was one. Crashes of other apps don't count.
orbit_healthy() {
  adb logcat -d > "$1" 2>&1 || true
  if ! grep -E -A 12 "Process: $app|ANR in $app|>>> $app <<<" "$1"; then return 0; fi
  if grep -q "ANR in $app" "$1"; then
    # The report holds several apps, so take Pagoda's part: what it was doing when Android called it frozen, and how long it
    # had the processor or waited for it.
    echo "-- Main thread at the last freeze"
    adb shell dumpsys dropbox --print data_app_anr 2> /dev/null | tr -d '\r' |
      awk -v app="$app" '/^Cmd line: /{ours=($3==app)} /^"main"/&&ours{p=1; t=""} p{t=t $0 "\n"} p&&/^$/{p=0} END{printf "%s", t}' | cut -c1-200 | head -60
  fi
  return 1
}
