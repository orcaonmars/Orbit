"""Offline checks for the Android project page. Run from any directory with Python 3.9+."""

import json
import re
import shutil
import subprocess
from html.parser import HTMLParser
from pathlib import Path
from urllib.parse import unquote, urlsplit

ROOT = Path(__file__).resolve().parents[1]
DOCS = ROOT / "docs"
GITHUB = "https://github.com/orcaonmars/Orbit"
REPO_PATH = "/orcaonmars/Orbit/blob/main/"


def check(ok, what):
    if not ok:
        raise SystemExit(f"Page check failed: {what}")


def local(base, ref, root):
    path = urlsplit(ref)
    check(not path.scheme and not path.netloc and not path.path.startswith("/"), ref)
    target = (base / unquote(path.path)).resolve()
    check(root in target.parents and target.is_file(), ref)
    if path.fragment and target.suffix == ".md":
        headings = re.findall(r"^#+ (.+)$", target.read_text(encoding="utf-8"), re.M)
        check(unquote(path.fragment) in (h.lower().replace(" ", "-") for h in headings), ref)
    return target


class Page(HTMLParser):
    def __init__(self):
        super().__init__()
        self.ids = set()
        self.links = []
        self.screens = set()
        self.videos = []
        self.descriptions = []

    def handle_starttag(self, tag, attrs):
        a = dict(attrs)
        check(tag not in ("script", "iframe", "form", "object", "embed"), tag)
        check(not any(name.startswith("on") for name in a), tag)
        if "id" in a:
            check(a["id"] not in self.ids, a["id"])
            self.ids.add(a["id"])
        if tag == "a":
            self.links.append(a["href"])
        else:
            for key in ("src", "poster", "href"):
                if key in a:
                    local(DOCS, a[key], DOCS)
        if tag == "img":
            check("alt" in a, a["src"])
            if a["src"].startswith("screenshots/"):
                check(a["alt"].strip(), a["src"])
                self.screens.add(a["src"])
        if tag == "video":
            check("controls" in a and "autoplay" not in a and "loop" not in a, "manual playback")
            check(a.get("poster") and a.get("aria-label") and a.get("aria-describedby"), "video text")
            self.descriptions.extend(a["aria-describedby"].split())
        if tag == "source" and a.get("type") == "video/mp4":
            self.videos.append(a["src"])


page = Page()
page.feed((DOCS / "index.html").read_text(encoding="utf-8"))
page.close()
check((DOCS / ".nojekyll").exists(), "plain static hosting")
check(len(page.videos) == 1 and page.descriptions, "one described MP4")
check(len(page.screens) >= 2 and page.screens.issubset(page.links), "full-size screenshots")
check(GITHUB + "/releases/latest" in page.links, "latest release")
for item in page.descriptions:
    check(item in page.ids, item)
for link in page.links:
    url = urlsplit(link)
    if url.scheme:
        check(url.scheme == "https" and url.netloc == "github.com", link)
        if url.path.startswith(REPO_PATH):
            local(ROOT, link[len("https://github.com" + REPO_PATH):], ROOT)
    elif link.startswith("#"):
        check(url.fragment in page.ids, link)
    else:
        local(DOCS, link, DOCS)

css = (DOCS / "site/android.css").read_text(encoding="utf-8")
check("@import" not in css, "self-contained CSS")
for asset in re.findall(r"""url\(\s*['"]?([^'")]+)""", css):
    local(DOCS / "site", asset, DOCS)
app = ROOT / "app/src/main"
fonts = DOCS / "site/fonts"
for name in ("geist_variable.ttf", "instrument_serif_regular.ttf"):
    check((fonts / name).read_bytes() == (app / "res/font" / name).read_bytes(), name)


def lines(file):
    return [line.rstrip() for line in file.read_text(encoding="utf-8").strip().splitlines()]


for name in ("OFL-Geist.txt", "OFL-InstrumentSerif.txt"):
    check(lines(fonts / name) == lines(app / "assets/licenses" / name), name)

guide = (DOCS / "PROVIDERS.md").read_text(encoding="utf-8")
cards = (app / "java/com/hydrogen/ai/model/ProviderPresets.kt").read_text(encoding="utf-8")
titles = re.findall(r'^\s+title = "([^"]+)"', cards, re.M)
check(titles, "provider cards")
for title in titles:
    check(f"| {title} |" in guide or f"**{title}:**" in guide, title)

for file in (ROOT / "CONTRIBUTING.md", DOCS / "FAQ.md", DOCS / "PROVIDERS.md", DOCS / "OLLAMA.md",
             DOCS / "DESKTOP-PREVIEW.md", DOCS / "GOOD-FIRST-ISSUES.md"):
    text = file.read_text(encoding="utf-8")
    for link in re.findall(r"\]\(([^)]+)\)", text):
        if link.startswith("#"):
            local(file.parent, file.name + link, ROOT)
        elif not link.startswith("https://"):
            local(file.parent, link, ROOT)

if shutil.which("ffprobe"):
    probe = subprocess.check_output([
        "ffprobe", "-v", "error", "-show_entries", "stream=codec_type,duration",
        "-of", "json", str(DOCS / page.videos[0]),
    ])
    streams = json.loads(probe)["streams"]
    check(len(streams) == 1 and streams[0]["codec_type"] == "video", "silent video")
    check(abs(float(streams[0]["duration"]) - 10) < 0.05, "ten-second clip")
else:
    print("Install ffprobe to check the video duration and audio tracks.")
print("Android page and local links verified.")
