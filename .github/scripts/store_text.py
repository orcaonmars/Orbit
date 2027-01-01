"""Write the store's "what's new" text from docs/RELEASE-NOTES.md: store_text.py
Change nothing and fail if it is out of date or a store text is too long: store_text.py --check"""
import re
import sys

from release_notes import CHANGES, ROOT, changes

STORE = ROOT / "fastlane/metadata/android"
LOCALES = ("en-US", "zh-CN")
LIMITS = {"title.txt": 30, "short_description.txt": 80, "full_description.txt": 4000}
CHANGELOG_LIMIT = 500


def changelogs(text, version):
    """The first bullets that fit in both languages."""
    languages = [re.findall(r"^- .+", part, re.M) for part in changes(text, version)]
    count = min(next((n for n in range(len(bullets), 0, -1) if len("\n".join(bullets[:n])) <= CHANGELOG_LIMIT), 0) for bullets in languages)
    if count == 0:
        raise ValueError(f"The first bullet of {version} is too long for the stores.")
    return ["\n".join(bullets[:count]) + "\n" for bullets in languages]


def problems(wanted, store=STORE):
    found = []
    for path, text in wanted.items():
        if not path.is_file() or path.read_text(encoding="utf-8") != text:
            found.append(f"{path.relative_to(store)} is out of date. Run python .github/scripts/store_text.py")
    for locale in LOCALES:
        for name, limit in LIMITS.items():
            length = len((store / locale / name).read_text(encoding="utf-8").strip())
            if not 0 < length <= limit:
                found.append(f"{locale}/{name} has {length} characters. It may have {limit}.")
    return found


def wanted():
    build = (ROOT / "app/build.gradle.kts").read_text(encoding="utf-8")
    code = re.search(r"versionCode = (\d+)", build)[1]
    version = re.search(r'versionName = "(.+)"', build)[1]
    texts = changelogs(CHANGES.read_text(encoding="utf-8"), version)
    return {STORE / locale / f"changelogs/{code}.txt": text for locale, text in zip(LOCALES, texts)}


if __name__ == "__main__":
    texts = wanted()
    if "--check" not in sys.argv:
        for path, text in texts.items():
            path.write_bytes(text.encode("utf-8"))
    found = problems(texts)
    if found:
        sys.exit("\n".join(found))
    print("Store texts are up to date.")
