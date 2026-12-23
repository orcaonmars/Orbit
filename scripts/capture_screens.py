#!/usr/bin/env python3
"""Draw the app pictures again from the real screens, with made-up chats and a fixed clock. Standard library only.

  python scripts/capture_screens.py           draws them and updates the README, page and store pictures
  python scripts/capture_screens.py --check   draws them and only compares; fails if a file would change

You need the Android build setup in docs/BUILDING.md. No phone, emulator, account or internet service is used.
Every screen, in English and Chinese, dark and light, is also left in the folder printed at the end.
"""

import argparse
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parent.parent


def outside_folder():
    """The Android test runtime can't load from a path with a space, so build somewhere else."""
    folder = Path(os.environ.get("PUBLIC", tempfile.gettempdir())) / "orbit-captures"
    if " " in str(folder):
        sys.exit("Move the checkout to a folder whose path has no spaces, then try again.")
    return folder


def draw(out, build):
    wrapper = [str(ROOT / "gradlew.bat")] if os.name == "nt" else ["bash", "gradlew"]
    with tempfile.TemporaryDirectory() as folder:
        options = []
        if build:
            script = Path(folder) / "build-folder.gradle"
            place = build.as_posix().replace("'", "\\'")
            script.write_text(
                "allprojects {\n"
                f"    layout.buildDirectory.set(new File('{place}', path == ':' ? 'root' : name))\n"
                f"    tasks.withType(Test).configureEach {{ systemProperty('java.io.tmpdir', '{place}/tmp') }}\n"
                "}\n", encoding="utf-8")
            (build / "tmp").mkdir(parents=True, exist_ok=True)
            options = ["-I", str(script)]
        command = [*wrapper, *options, "--console=plain", ":app:testDebugUnitTest", "--rerun", "--tests", "*DemoCaptures*"]
        return subprocess.run(command, cwd=ROOT, env={**os.environ, "ORBIT_CAPTURE_DIR": str(out)}).returncode


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--check", action="store_true", help="change nothing; fail if a picture is out of date")
    check = parser.parse_args().check
    build = outside_folder() if " " in str(ROOT) else None
    out = (build or ROOT / "app/build") / "demo-captures"
    if out.exists():
        shutil.rmtree(out)
    if draw(out, build):
        sys.exit("The pictures were not finished, so nothing in the repository changed. See the test output above.")

    drawn = sorted(path for path in (out / "publish").rglob("*") if path.is_file())
    if not drawn:
        sys.exit("No pictures were drawn.")
    changed = []
    for path in drawn:
        target = ROOT / path.relative_to(out / "publish")
        if not target.is_file() or target.read_bytes() != path.read_bytes():
            changed.append(target.relative_to(ROOT).as_posix())
            if not check:
                target.parent.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(path, target)
    for name in changed:
        print(("Out of date: " if check else "Updated: ") + name)
    print(f"{len(drawn) - len(changed)} of {len(drawn)} pictures already matched. All screens: {out / 'screens'}")
    if check and changed:
        sys.exit(1)


if __name__ == "__main__":
    main()
