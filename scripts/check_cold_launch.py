"""Time a stopped application on the CI emulator; this never runs on a user's phone."""
import argparse
import json
from pathlib import Path
import statistics
import subprocess

# The release build: smaller code and other rules than the debug app, and what people install.
PACKAGE = "io.github.orcaonmars.orbit"
ACTIVITY = PACKAGE + "/com.hydrogen.ai.MainActivity"
BUDGET_MS = 8000


def duration(text):
    fields = dict(line.strip().split(": ", 1) for line in text.splitlines() if ": " in line)
    if fields.get("Status") != "ok" or fields.get("LaunchState") != "COLD" or fields.get("Activity") != ACTIVITY:
        raise ValueError("Expected a successful cold launch of the real main activity")
    value = int(fields["TotalTime"])
    if value <= 0:
        raise ValueError("Missing time to first display")
    return value


def summarize(samples):
    if len(samples) != 5 or any(not isinstance(x, int) or x <= 0 for x in samples):
        raise ValueError("Five positive cold-launch timings are required")
    return {"samples_ms": samples, "median_ms": statistics.median(samples), "budget_ms": BUDGET_MS}


def run(adb, apk, output):
    def command(*args):
        return subprocess.run([adb, *args], check=True, capture_output=True, text=True, timeout=65).stdout
    emulator = command("shell", "getprop", "ro.kernel.qemu").strip()
    if emulator != "1":
        raise RuntimeError("This check only runs on an emulator")
    command("install", "-r", str(apk))
    # Installed after device tests: never time their saved chats, or reuse a previous test's background process.
    if command("shell", "pm", "clear", PACKAGE).strip() != "Success":
        raise RuntimeError("Could not initialize the disposable test profile")
    samples = []
    for number in range(1, 6):
        value = command("shell", "am", "start", "-S", "-W", "-a", "android.intent.action.MAIN",
                        "-c", "android.intent.category.LAUNCHER", "-n", ACTIVITY)
        try:
            samples.append(duration(value))
        except (KeyError, ValueError):
            # Without Android's own answer, a failed launch in CI can't be explained afterwards.
            print(f"Launch {number} of 5 was not a cold launch. Android answered:\n{value}", flush=True)
            raise
    report = summarize(samples)
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
    print(report)
    if report["median_ms"] > BUDGET_MS:
        raise SystemExit("The median cold launch exceeded its time budget")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("adb")
    parser.add_argument("apk", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    run(args.adb, args.apk, args.output)
