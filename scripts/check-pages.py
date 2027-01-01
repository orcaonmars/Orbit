"""Offline checks for the Android project page. Run from any directory with Python 3.9+."""

import json
import re
from html.parser import HTMLParser
from pathlib import Path
from urllib.parse import unquote, urlsplit

from demo_captions import GUIDE, captions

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


for name, other in (("index.html", "index.zh-CN.html"), ("index.zh-CN.html", "index.html")):
    html = (DOCS / name).read_text(encoding="utf-8")
    check(f'href="{other}"' in html, f"{name} language link")
    release = f'href="{GITHUB}/releases/latest"'
    check(f'class="primary" {release}' in html, f"{name} primary download")
    download = html.partition('<section id="download"')[2].partition("</section>")[0]
    check(release in download and "<strong>Assets</strong>" in download, f"{name} APK in release assets")
    check('class="note"' not in download, f"{name} download instructions in one place")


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

def png(path):
    """The size of a picture and the kinds of data in it, straight from the file."""
    data = path.read_bytes()
    kinds, at = set(), 8
    while at < len(data):
        length = int.from_bytes(data[at:at + 4], "big")
        kinds.add(data[at + 4:at + 8].decode("ascii"))
        at += 12 + length
    return int.from_bytes(data[16:20], "big"), int.from_bytes(data[20:24], "big"), kinds


NAMES = ["fleet-remote", "hero-1-answer", "hero-2-photos", "hero-3-compare", "hero-4-models", "import", "light", "receipts"]
readme = DOCS / "screenshots/readme"
check(sorted(file.stem for file in readme.iterdir()) == NAMES, "one set of app pictures")
store = ROOT / "fastlane/metadata/android"
for language in ("en-US", "zh-CN"):
    check(sorted(file.name for file in (store / language / "images/phoneScreenshots").iterdir()) == ["1.png", "2.png", "3.png", "4.png"],
          f"four store pictures in {language}")
for file in [*readme.iterdir(), *store.glob("*/images/phoneScreenshots/*.png")]:
    width, height, kinds = png(file)
    check((width, height) == (1080, 2160), f"{file.name} is 1080 by 2160")
    check(file.stat().st_size <= 250_000, f"{file.name} is at most 250 KB")
    check(kinds <= {"IHDR", "PLTE", "sRGB", "sBIT", "IDAT", "IEND"}, f"{file.name} holds no notes about who made it")
width, height, kinds = png(DOCS / "brand/social-preview.png")
check((width, height) == (1280, 640) and kinds <= {"IHDR", "sRGB", "sBIT", "IDAT", "IEND"}, "the social preview is 1280 by 640")
check((DOCS / "brand/social-preview.png").stat().st_size < 1_000_000, "the social preview is under 1 MB")
for readme_file in ("README.md", "README.zh-CN.md"):
    for name in ("logo-on-dark.svg", "logo-on-light.svg"):
        check(f"docs/brand/{name}" in (ROOT / readme_file).read_text(encoding="utf-8"), f"{readme_file} shows {name}")
for number, name in enumerate([name for name in NAMES if name.startswith("hero")], 1):
    check((readme / f"{name}.png").read_bytes() == (store / f"en-US/images/phoneScreenshots/{number}.png").read_bytes(),
          f"store picture {number} is {name}")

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

install = (DOCS / "INSTALL.md").read_text(encoding="utf-8")
for step in ("Settings > Security and privacy > Auto Blocker", "turn it back on",
             "Google Play Protect", "Scan this app", "new version"):
    check(step in install, step)

guide = (DOCS / "PROVIDERS.md").read_text(encoding="utf-8")
cards = (app / "java/com/hydrogen/ai/model/ProviderPresets.kt").read_text(encoding="utf-8")
titles = re.findall(r'^\s+title = "([^"]+)"', cards, re.M)
check(titles, "provider cards")
for title in titles:
    check(f"| {title} |" in guide or f"**{title}:**" in guide, title)

tracks = captions(GUIDE.read_text(encoding="utf-8"))
for cut in ("desktop", "android", "walkthrough"):
    english = tracks[f"{cut}.en.srt"]
    chinese = tracks[f"{cut}.zh-CN.srt"]
    check("Waits are shortened" in english and "等待时间已缩短" in chinese, cut)
    check(re.findall(r".+ --> .+", english) == re.findall(r".+ --> .+", chinese), cut)
    check(english.startswith("1\n00:00:00,000 --> "), cut)
check("00:01:15,000" in tracks["walkthrough.en.srt"], "walkthrough crosses the minute")
facts = (DOCS / "launch/FACTS.md").read_text(encoding="utf-8")
security = (ROOT / "SECURITY.md").read_text(encoding="utf-8")
for command in ("Get-FileHash <file>", "sha256sum <file>", "apksigner verify --print-certs <file>",
                "gh attestation verify <file> -R orcaonmars/Orbit"):
    check(command in facts and command in security, command)
faq = (DOCS / "FAQ.md").read_text(encoding="utf-8")
for setting in ("Never auto sleeping apps", "Orbit > Battery > Unrestricted", "Permissions > Background autostart", "Orbit > No restrictions"):
    check(setting in faq, setting)

for file in (GUIDE, DOCS / "launch/FACTS.md", DOCS / "README.md", DOCS / "INSTALL.md",
             ROOT / "CONTRIBUTING.md", DOCS / "FAQ.md", DOCS / "PROVIDERS.md", DOCS / "OLLAMA.md",
             DOCS / "DESKTOP-PREVIEW.md", DOCS / "GOOD-FIRST-ISSUES.md"):
    text = file.read_text(encoding="utf-8")
    for link in re.findall(r"\]\(([^)]+)\)", text):
        if link.startswith("#"):
            local(file.parent, file.name + link, ROOT)
        elif not link.startswith("https://"):
            local(file.parent, link, ROOT)

print("Android page and local links verified.")
