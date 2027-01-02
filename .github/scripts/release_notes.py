"""Fill in the release notes: release_notes.py VERSION SHA256SUMS.txt
Only check that the version has notes: release_notes.py --check VERSION"""
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parents[2]
TEMPLATE = ROOT / ".github/release-notes-template.md"
CHANGES = ROOT / "docs/RELEASE-NOTES.md"
LANGUAGES = {"": ("Added", "Fixed"), " 简体中文": ("新增", "修复")}


def changes(text, version):
    """The bullets for one version, English and Chinese. Fails if they are missing, too many or not the same in both."""
    found, shape = [], []
    for language, headings in LANGUAGES.items():
        part = re.search(rf"^## {re.escape(version + language)}\n(.*?)(?=^## |\Z)", text, re.M | re.S)
        if not part:
            raise ValueError(f"docs/RELEASE-NOTES.md has no part named \"{version}{language}\".")
        groups = re.findall(r"^### (.+)\n\n((?:- .+\n)+)", part[1], re.M)
        lines = [line for line in part[1].splitlines() if line]
        if len(lines) != sum(1 + bullets.count("\n") for _, bullets in groups):
            raise ValueError(f"{version}{language} may only hold headings with bullets under them.")
        names = [name for name, _ in groups]
        if names != [name for name in headings if name in names]:
            raise ValueError(f"{version}{language} may only have the headings {' and '.join(headings)}.")
        if not 3 <= sum(bullets.count("\n") for _, bullets in groups) <= 8:
            raise ValueError(f"{version}{language} needs 3 to 8 bullets.")
        shape.append([(headings.index(name), bullets.count("\n")) for name, bullets in groups])
        found.append("\n\n".join(f"## {name}\n\n{bullets.strip()}" for name, bullets in groups))
    if shape[0] != shape[1]:
        raise ValueError(f"The two languages of {version} don't have the same bullets.")
    return found


def release_notes(template, version, checksums, text):
    if not re.fullmatch(r"[0-9]+\.[0-9]+\.[0-9]+", version):
        raise ValueError("Use a version such as 1.2.3.")
    row = checksums.strip()
    if not re.fullmatch(r"[a-f0-9]{64}  Pagoda-Android-" + re.escape(version) + r"\.apk", row):
        raise ValueError("The checksum list must name exactly this version's APK.")
    english, chinese = changes(text, version)
    values = {"VERSION": version, "SHA256SUMS": row, "CHANGES": english, "CHANGES_ZH": chinese}
    # An unknown field raises KeyError instead of being published unfilled.
    return re.sub(r"\{\{(\w+)\}\}", lambda field: values[field[1]], template)


if __name__ == "__main__":
    sys.stdout.reconfigure(encoding="utf-8")
    notes = CHANGES.read_text(encoding="utf-8")
    if sys.argv[1] == "--check":
        try:
            changes(notes, sys.argv[2])
        except ValueError as error:
            sys.exit(f"::error title=Release notes::{error}")
    else:
        print(release_notes(TEMPLATE.read_text(encoding="utf-8"), sys.argv[1], Path(sys.argv[2]).read_text(encoding="utf-8"), notes), end="")
