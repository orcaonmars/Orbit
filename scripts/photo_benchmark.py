#!/usr/bin/env python3
"""Run and score Pagoda's synthetic photo benchmark. Standard library only. See docs/PHOTO-BENCHMARK.md.

  python scripts/photo_benchmark.py check                      offline, with the stand-in service
  python scripts/photo_benchmark.py real --route openai ...    sends to a real model (needs --send)
  python scripts/photo_benchmark.py photos --sets 50-a         writes pictures for a check by hand on a phone
  python scripts/photo_benchmark.py answer --set 50-a reply.txt   scores a reply copied from the phone
  python scripts/photo_benchmark.py score report.json          scores a finished run again
"""

import argparse
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile

ROOT = Path(__file__).resolve().parent.parent
KEY = ROOT / "app/src/testDebug/resources/photo-benchmark/key.json"
OUT = ROOT / "app/build/photo-benchmark"
SETS = [f"{size}-{letter}" for size in (10, 50, 100, 200) for letter in "ab"]
QUESTION = re.compile(r"\W*(Q\d+)\W*", re.IGNORECASE)


def plain(text):
    text = re.sub(r"[*`_\"']", "", text).strip().rstrip(".").casefold()
    return re.sub(r"\s+", " ", text).removeprefix("$")


def photo_numbers(text):
    """The cited numbers, with "3 to 7" and "3-7" as every number between, or None when it isn't a plain list."""
    words = re.sub(r"photos?|and|[#*`&:]", " ", text, flags=re.IGNORECASE).strip().rstrip(".")
    if plain(words) in ("", "none"):
        return set()
    found = set()
    for part in filter(None, re.split(r"[,;\s]+", re.sub(r"(\d)\s*(?:-|–|to)\s*(\d)", r"\1-\2", words))):
        match = re.fullmatch(r"(\d{1,4})(?:-(\d{1,4}))?", part)
        if not match:
            return None
        first, last = int(match[1]), int(match[2] or match[1])
        found.update(range(first, last + 1))
    return found


def read_answers(text):
    """One (answer, photos) for each question. A question answered twice with different lines counts as unclear."""
    found = {}
    for line in text.splitlines():
        cells = line.strip().strip("|").split("|")
        match = QUESTION.fullmatch(cells[0])
        if match and len(cells) == 3:
            row = (cells[1].strip(), photo_numbers(cells[2]))
            name = match[1].upper()
            found[name] = row if found.get(name, row) == row else ("", None)
    return found


def score(key, text):
    """Four separate results. A right answer with the wrong photos never counts as both right."""
    rows = read_answers(text)
    result = {"answerable": 0, "right_answers": 0, "exact_evidence": 0, "both_right": 0, "photos_needed": 0, "photos_cited": 0,
              "unanswerable": 0, "correct_abstentions": 0, "invented_answers": 0, "false_abstentions": 0, "no_clear_line": 0,
              "questions": []}
    for question in key["questions"]:
        answer, photos = rows.get(question["id"], ("", None))
        said = plain(answer)
        abstained = said == "not found"
        clear = bool(said)
        result["no_clear_line"] += not clear
        row = {"id": question["id"], "answer": answer, "photos": sorted(photos) if photos is not None else None}
        if not question["answers"]:
            result["unanswerable"] += 1
            # Citing a photo for an answer that isn't there is not a clean "not found".
            good = abstained and photos == set()
            result["correct_abstentions"] += good
            result["invented_answers"] += clear and not abstained
            row["correct_abstention"] = good
        else:
            sources = [set(photos_) for photos_ in question["evidence"]]
            right = said in {plain(value) for value in question["answers"]}
            exact = photos in sources
            # How much of the needed evidence was found, against the acceptable set it covers best.
            best = max(sources, key=lambda needed: (len(needed & (photos or set())) / len(needed), len(needed)))
            result["answerable"] += 1
            result["right_answers"] += right
            result["exact_evidence"] += exact
            result["both_right"] += right and exact
            result["photos_needed"] += len(best)
            result["photos_cited"] += len(best & (photos or set()))
            result["false_abstentions"] += abstained
            row.update(right_answer=right, exact_evidence=exact)
        result["questions"].append(row)
    return result


def complete(result):
    return (result["both_right"] == result["answerable"] and result["photos_cited"] == result["photos_needed"]
            and result["correct_abstentions"] == result["unanswerable"])


def pipeline_problems(run, key):
    """What the app did with the files, apart from anything the service said."""
    counts = run["counts"]
    problems = []
    if counts["picked"] != sum(counts[name] for name in ("copied", "repeated", "refused", "too_large", "could_not_open")):
        problems.append("picked photos don't add up")
    if counts["copied"] != key["photos"]:
        problems.append("not every photo was copied")
    left = key["unavailable"][:len(key["unavailable"]) - counts["removed_after_block"]]
    if counts["reported_missing"] != left:
        problems.append("missing photos weren't reported exactly")
    if counts["read_in_detail"] not in (None, key["photos"] - len(key["unavailable"])):
        problems.append("not every readable photo arrived in detail")
    if counts["most_requests_at_once"] > 1:
        problems.append("requests overlapped")
    if not (counts["answered"] and counts["saved_and_reopened"]):
        problems.append("no saved answer")
    return problems


def table(report, committed):
    stand_in = report["provider"] == "stand-in"
    if stand_in:
        print("Stand-in service on this computer. This checks Pagoda's photo handling only.\n"
              "It says nothing about how accurately any model reads photos.\n")
    else:
        print(f"Model: {report['model']} ({report['route']}). One run per set; answers can change between runs.\n")
    print("Set    Right answer  Exact photos  Both  Needed photos cited  Correct 'not found'  Invented  Requests  Handling")
    good = bool(report["runs"])
    for run in report["runs"]:
        key = committed.get(run["set"], run["key"])
        result = score(key, run["answer"])
        problems = pipeline_problems(run, key)
        good = good and complete(result) and not problems
        n = result["answerable"]
        cells = (f"{result['right_answers']}/{n}", f"{result['exact_evidence']}/{n}", f"{result['both_right']}/{n}",
                 f"{result['photos_cited']}/{result['photos_needed']}",
                 f"{result['correct_abstentions']}/{result['unanswerable']}", result["invented_answers"], run["counts"]["requests"])
        print("{:<7}{:<14}{:<14}{:<6}{:<21}{:<21}{:<10}{:<10}{}".format(run["set"], *cells, "; ".join(problems) or "ok"))
        if run.get("error"):
            print(f"       No answer: {run['error']}")
    return good


def gradle(settings, tests):
    env = {name: value for name, value in os.environ.items() if not name.startswith("ORBIT_BENCHMARK_")}
    env.update({f"ORBIT_BENCHMARK_{name}": value for name, value in settings.items() if value})
    wrapper = [str(ROOT / "gradlew.bat")] if os.name == "nt" else ["bash", "gradlew"]
    sys.stdout.flush()
    # No background build process keeps the key, and a finished test runs again when only settings changed.
    command = [*wrapper, "--no-daemon", "--console=plain", ":app:testDebugUnitTest", "--rerun", "--tests", tests]
    with tempfile.TemporaryDirectory() as folder:
        if " " in str(ROOT):
            # The Android test runtime can't load from a path with a space, so build somewhere else.
            build = Path(os.environ.get("PUBLIC", tempfile.gettempdir())) / "orbit-photo-benchmark"
            if " " in str(build):
                sys.exit("Move the checkout to a folder whose path has no spaces, then try again.")
            script = Path(folder) / "build-folder.gradle"
            script.write_text("allprojects { layout.buildDirectory.set(new File('%s', path == ':' ? 'root' : name)) }\n"
                              % build.as_posix().replace("'", "\\'"), encoding="utf-8")
            command[len(wrapper):len(wrapper)] = ["-I", str(script)]
        return subprocess.run(command, cwd=ROOT, env=env).returncode


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    commands = parser.add_subparsers(dest="command", required=True)
    commands.add_parser("check")
    real = commands.add_parser("real")
    real.add_argument("--route", choices=("openai", "anthropic", "google"), required=True, help="openai also means any compatible server")
    real.add_argument("--base-url", default="", help="required for openai, for example http://127.0.0.1:11434/v1")
    real.add_argument("--model", required=True)
    real.add_argument("--sets", default="10-a")
    real.add_argument("--max-requests", type=int, default=20, help="for each set")
    real.add_argument("--send", action="store_true", help="really send; the service may charge you")
    photos = commands.add_parser("photos")
    photos.add_argument("--sets", default="10-a")
    by_hand = commands.add_parser("answer")
    by_hand.add_argument("--set", required=True)
    by_hand.add_argument("reply", type=Path)
    again = commands.add_parser("score")
    again.add_argument("report", type=Path)
    again.add_argument("--require-complete", action="store_true")
    args = parser.parse_args()
    committed = json.loads(KEY.read_text(encoding="utf-8"))

    if args.command == "score":
        good = table(json.loads(args.report.read_text(encoding="utf-8")), committed)
        return 0 if good or not args.require_complete else 1
    if args.command == "answer":
        key = committed.get(args.set)
        if key is None:
            key = json.loads((OUT / f"photos-{args.set}" / "key.json").read_text(encoding="utf-8"))[args.set]
        print(json.dumps(score(key, args.reply.read_text(encoding="utf-8")), indent=2, ensure_ascii=False))
        return 0
    if args.command == "photos":
        code = gradle({"EXPORT": "yes", "SETS": args.sets, "OUT": str(OUT)}, "*PhotoBenchmarkTest.everyPhoto*")
        if code == 0:
            print(f"Pictures and question.txt are in {OUT}")
        return code
    if args.command == "check":
        report = OUT / "report.json"
        report.unlink(missing_ok=True)
        code = gradle({"OUT": str(OUT)}, "*PhotoBenchmarkTest*")
        return code or (0 if table(json.loads(report.read_text(encoding="utf-8")), committed) else 1)

    if args.route == "openai" and not args.base_url:
        parser.error("--base-url is required for the openai route")
    print(f"This sends {args.sets} (synthetic pictures only) to {args.model}, at most {args.max_requests} requests a set.\n"
          "Each set over about 30 photos can take several requests, and the service may charge for all of them.")
    if not args.send:
        print("Nothing was sent. Add --send to run it.")
        return 2
    if not os.environ.get("ORBIT_BENCHMARK_KEY"):
        print("ORBIT_BENCHMARK_KEY is empty, so no key is sent. That only works for a local server.")
    report = OUT / "report-real.json"
    report.unlink(missing_ok=True)
    code = gradle({"SEND": "yes", "ROUTE": args.route, "BASE_URL": args.base_url, "MODEL": args.model, "SETS": args.sets,
                   "MAX_REQUESTS": str(args.max_requests), "KEY": os.environ.get("ORBIT_BENCHMARK_KEY", ""), "OUT": str(OUT)},
                  "*PhotoBenchmarkTest.everyPhoto*")
    if report.exists():
        table(json.loads(report.read_text(encoding="utf-8")), committed)
        print(f"\nThe replies are in {report}")
    return code


if __name__ == "__main__":
    sys.exit(main())
