"""Fill in the release notes: release_notes.py VERSION SHA256SUMS.txt"""
from pathlib import Path
import re
import sys

TEMPLATE = Path(__file__).resolve().parents[1] / "release-notes-template.md"


def release_notes(template, version, checksums):
    if not re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+", version):
        raise ValueError("Use a version such as 1.2.3.")
    row = checksums.strip()
    if not re.fullmatch(r"[a-f0-9]{64}  Orbit-Android-" + re.escape(version) + r"\.apk", row):
        raise ValueError("The checksum list must name exactly this version's APK.")
    values = {"VERSION": version, "SHA256SUMS": row}
    # An unknown field raises KeyError instead of being published unfilled.
    return re.sub(r"\{\{(\w+)\}\}", lambda field: values[field[1]], template)


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    print(release_notes(TEMPLATE.read_text(encoding="utf-8"), sys.argv[1], Path(sys.argv[2]).read_text(encoding="utf-8")), end="")
