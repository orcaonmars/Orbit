"""Export the bilingual shot lists in docs/launch/CAPTURE.md as subtitle tracks."""
import argparse
from pathlib import Path
import re

GUIDE = Path(__file__).resolve().parents[1] / "docs/launch/CAPTURE.md"
CUTS = {"Desktop": (30, 45), "Android": (15, 30), "Walkthrough": (60, 90)}


def clock(second):
    return f"00:{second // 60:02}:{second % 60:02},000"


def captions(guide):
    tracks = {}
    for name, (low, high) in CUTS.items():
        section = guide.split(f"## {name}, ")[1].split("\n## ")[0]
        end = 0
        lines = {"en": [], "zh-CN": []}
        for row in section.splitlines():
            if not re.match(r"^\| \d", row):
                continue
            span, picture, english, chinese = [cell.strip() for cell in row.strip("|").split("|")]
            start, stop = map(int, span.split(" to "))
            if start != end or stop <= start or not picture or not english or not chinese:
                raise ValueError(f"Check the timing, shot and captions in {name} at {end}s.")
            for language, text in (("en", english), ("zh-CN", chinese)):
                track = lines[language]
                track.append(f"{len(track) + 1}\n{clock(start)} --> {clock(stop)}\n{text}\n")
            end = stop
        if not low <= end <= high or not section.startswith(f"{end} seconds\n"):
            raise ValueError(f"Check the duration of {name}.")
        for language, track in lines.items():
            tracks[f"{name.lower()}.{language}.srt"] = "\n".join(track)
    return tracks


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("output", type=Path, help="New folder for the subtitle tracks")
    output = parser.parse_args().output
    subtitles = captions(GUIDE.read_text(encoding="utf-8"))
    output.mkdir()
    for filename, track in subtitles.items():
        (output / filename).write_text(track, encoding="utf-8")
