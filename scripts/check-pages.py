"""Offline checks for the Android project page. Run from any directory with Python 3.9+."""

import json
import re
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
        self.primaries = 0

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
        if tag in ("video", "audio"):
            self.videos.append(tag)
        if "primary" in a.get("class", "").split():
            self.primaries += 1


page = Page()
page.feed((DOCS / "index.html").read_text(encoding="utf-8"))
page.close()
check((DOCS / ".nojekyll").exists(), "plain static hosting")
icons = json.loads((DOCS / "site/manifest.webmanifest").read_text(encoding="utf-8"))["icons"]
for icon in icons:
    local(DOCS / "site", icon["src"], DOCS)
check(any(icon.get("purpose") == "maskable" for icon in icons), "an icon that phones may crop")
check(not page.videos, "real screens, not a promo clip")
check(page.primaries == 1, "one primary action")
check(len(page.screens) >= 3 and page.screens.issubset(page.links), "full-size screenshots")
check(GITHUB + "/releases/latest" in page.links, "latest release")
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
check(not re.search(r"gradient|box-shadow|text-shadow|blur\(", css), "no glow or gradients")
for asset in re.findall(r"""url\(\s*['"]?([^'")]+)""", css):
    local(DOCS / "site", asset, DOCS)
app = ROOT / "app/src/main"
palette = (app / "java/com/hydrogen/ai/ui/theme/OrbitPalette.kt").read_text(encoding="utf-8")
night = palette[palette.index("val Night = "):]
for name, token in {"bg": "bg", "text": "text", "muted": "muted", "line": "line", "field-line": "fieldLine"}.items():
    color = re.search(rf"\b{token} = Color\(0xFF([0-9A-F]{{6}})\)", night)[1].lower()
    check(f"--{name}: #{color};" in css, f"--{name} is the color of the app")
accent, label = re.search(r'OrbitAccent\("Signal", Color\(0xFF(\w{6})\), Color\(\w+\), Color\(0xFF(\w{6})\)', palette).groups()
check(f"--accent: #{accent.lower()};" in css and f"--on-accent: #{label.lower()};" in css, "the accent of the app")
fonts = DOCS / "site/fonts"
check((fonts / "schibsted_grotesk_variable.ttf").read_bytes() == (app / "res/font/schibsted_grotesk_variable.ttf").read_bytes(), "Schibsted Grotesk")
check(sorted(file.name for file in fonts.iterdir()) == ["OFL-SchibstedGrotesk.txt", "schibsted_grotesk_variable.ttf"], "one typeface, like the app")


def lines(file):
    return [line.rstrip() for line in file.read_text(encoding="utf-8").strip().splitlines()]


check(lines(fonts / "OFL-SchibstedGrotesk.txt") == lines(app / "assets/licenses/OFL-SchibstedGrotesk.txt"), "Schibsted Grotesk license")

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

print("Android page and local links verified.")
