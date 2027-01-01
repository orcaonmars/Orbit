"""Require one tested screenshot per phone screen, theme and text size."""
from pathlib import Path
import re
import sys
from xml.etree import ElementTree

SCREENS = {
    "emptyChat": "empty-chat", "chatReply": "chat-reply", "firstRun": "first-run",
    "settings": "settings", "models": "models", "providers": "providers", "remoteFleet": "remote-fleet",
}
CASES = {
    f"{method}[dark={dark} scale={scale}]": f"{screen}-{theme}-{scale}"
    for method, screen in SCREENS.items()
    for dark, theme in (("true", "dark"), ("false", "light"))
    for scale in (100, 130)
}


def check(root):
    reports = root / "build/test-results/testDebugUnitTest"
    cases = [case for report in reports.glob("TEST-*ScreenGoldenTest*.xml")
             for case in ElementTree.parse(report).iter("testcase")]
    if sorted(case.get("name", "") for case in cases) != sorted(CASES):
        raise ValueError(f"Expected {len(CASES)} distinct screen tests. Inspect the JVM results.")
    for case in cases:
        if any(case.find(tag) is not None for tag in ("error", "failure", "skipped")):
            raise ValueError(f"Review the capture for {CASES[case.get('name')]} in the Android verification artifact.")
    folder = root / "build/reports/screen-goldens"
    manifest = (root / "src/testDebug/resources/screen-goldens.sha256").read_text(encoding="utf-8").splitlines()
    actual = []
    for name in sorted(CASES.values()):
        png = folder / f"{name}.png"
        with png.open("rb") as image:
            if image.read(8) != b"\x89PNG\r\n\x1a\n":
                raise ValueError(f"Invalid capture for {name}")
        line = (folder / f"{name}.sha256").read_text(encoding="utf-8").strip()
        if not re.fullmatch(r"[0-9a-f]{64}  " + name, line):
            raise ValueError(f"Invalid pixel digest for {name}")
        actual.append(line)
    if sorted(actual) != sorted(manifest):
        raise ValueError("The captured screens and the reviewed golden list differ.")


if __name__ == "__main__":
    try:
        check(Path(sys.argv[1]))
    except (OSError, ElementTree.ParseError, ValueError) as error:
        raise SystemExit(str(error)) from error
    print(f"Verified {len(CASES)} screen goldens.")
