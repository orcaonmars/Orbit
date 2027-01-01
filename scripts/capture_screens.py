#!/usr/bin/env python3
"""Draw the app pictures again from the real screens, with made-up chats and a fixed clock. Standard library only.

  python scripts/capture_screens.py           draws them and updates the README, page and store pictures
  python scripts/capture_screens.py --check   draws them and only compares; fails if a file would change
  python scripts/capture_screens.py --demo    draws only the README's ten-second fares demo; needs ffmpeg
  python scripts/capture_screens.py --export-fares FOLDER   saves the 200 made-up fares in a new folder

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


def draw(out, build, demo=False, fares=False):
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
        env = {**os.environ, "ORBIT_CAPTURE_DIR": str(out)}
        env.pop("ORBIT_CAPTURE_DEMO", None)
        env.pop("ORBIT_CAPTURE_FARES", None)
        if demo:
            env["ORBIT_CAPTURE_DEMO"] = "1"
        if fares:
            env["ORBIT_CAPTURE_FARES"] = "1"
        return subprocess.run(command, cwd=ROOT, env=env).returncode


# How long each step of the demo stays, in tenths of a second: the question, the check before sending, five parts,
# the answer and the photo it names.
STEPS = [20, 20, 4, 4, 4, 4, 4, 22, 18]


def animate(out):
    screens = out / "screens"
    brand = out / "publish/docs/brand"
    brand.mkdir(parents=True)
    lines = [f"file 'frame-{step}.png'\nduration 0.1\n" for step, tenths in enumerate(STEPS) for _ in range(tenths)]
    (screens / "frames.txt").write_text("".join(lines), encoding="utf-8")
    subprocess.run([
        "ffmpeg", "-v", "error", "-y", "-f", "concat", "-i", "frames.txt", "-vf",
        "fps=10,split[a][b];[a]palettegen=stats_mode=full[p];[b][p]paletteuse=dither=none:diff_mode=rectangle",
        "-loop", "0", str(brand / "photo-fares.gif")], cwd=screens, check=True)
    shutil.copyfile(screens / f"frame-{len(STEPS) - 2}.png", brand / "photo-fares.png")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--check", action="store_true", help="change nothing; fail if a picture is out of date")
    parser.add_argument("--demo", action="store_true", help="draw only the fares demo; needs ffmpeg")
    parser.add_argument("--export-fares", type=Path, metavar="FOLDER", help="save the 200 made-up fares in a new folder")
    options = parser.parse_args()
    check = options.check
    if options.export_fares and (check or options.demo or options.export_fares.exists()):
        sys.exit("Use --export-fares alone, with a folder that does not exist yet.")
    if options.demo and not shutil.which("ffmpeg"):
        sys.exit("Install ffmpeg first. It turns the drawn steps into the animation.")
    build = outside_folder() if " " in str(ROOT) else None
    out = (build or ROOT / "app/build") / "demo-captures"
    if out.exists():
        shutil.rmtree(out)
    if draw(out, build, options.demo, bool(options.export_fares)):
        sys.exit("The pictures were not finished, so nothing in the repository changed. See the test output above.")
    if options.export_fares:
        shutil.copytree(out / "fares", options.export_fares)
        print(f"Saved {len(list(options.export_fares.iterdir()))} fares in {options.export_fares}")
        return
    if options.demo:
        animate(out)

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
