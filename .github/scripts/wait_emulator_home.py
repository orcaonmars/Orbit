"""Wait for an API 35 emulator's actual Home window, without injecting any input."""
import re
import subprocess
import sys
import time

COMPONENT = re.compile(r"([\w.]+)/([\w.$]+)")


def component(value):
    match = COMPONENT.fullmatch(value)
    if not match:
        return None
    package, activity = match.groups()
    return (package, package + activity if activity.startswith(".") else activity)


def wait_for_home(shell, clock=time.monotonic, sleep=time.sleep, timeout=90):
    deadline = clock() + timeout
    previous = None
    last = "no focus"
    while clock() < deadline:
        try:
            home = shell("cmd", "package", "resolve-activity", "--brief", "--user", "0",
                         "-a", "android.intent.action.MAIN", "-c", "android.intent.category.HOME")
            home = component(home.strip().splitlines()[-1]) if home.strip() else None
            windows = shell("dumpsys", "window")
            focuses = re.findall(r"^\s*mCurrentFocus=(.*)$", windows, re.MULTILINE)
            if any("Application Not Responding:" in line for line in focuses):
                raise RuntimeError("An unresponsive application is blocking the emulator: " + str(focuses))
            last = ", ".join(focuses) or "no focus"
            focus = re.fullmatch(r"Window\{[\da-fA-F]+ u0 ([^ }]+)\}", last.strip())
            current = home if home and focus and component(focus[1]) == home else None
            if current and current == previous and clock() < deadline:
                return current
            previous = current
        except (subprocess.CalledProcessError, subprocess.TimeoutExpired) as error:
            previous = None
            last = str(error)
        sleep(1)
    raise RuntimeError("The emulator did not establish Home window focus: " + last)


if __name__ == "__main__":
    adb = sys.argv[1]

    def shell(*args):
        return subprocess.run([adb, "shell", *args], capture_output=True, text=True,
                              check=True, timeout=5).stdout

    # Do not inject a hardware key before the launcher's first window exists.
    shell("wm", "dismiss-keyguard")
    package, activity = wait_for_home(shell)
    print(f"Emulator Home window ready: {package}/{activity}")
