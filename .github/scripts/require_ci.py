"""Stop a release unless this commit passed its checks. Reads GITHUB_REPOSITORY, GITHUB_SHA and GH_TOKEN."""
import json
import os
import sys
import urllib.request

REQUIRED = ("verify", "reproducible-release", "emulator")


def unfinished(runs, names=REQUIRED):
    """The checks that are missing or whose newest run did not pass. Only GitHub Actions may vouch for a commit."""
    found = []
    for name in names:
        own = [run for run in runs if run["name"] == name and (run.get("app") or {}).get("slug") == "github-actions"]
        last = max(own, key=lambda run: run["id"], default=None)
        if last is None:
            found.append(f"{name}: not run")
        elif last["status"] != "completed":
            found.append(f"{name}: still running")
        elif last["conclusion"] != "success":
            found.append(f"{name}: {last['conclusion']}")
    return found


def check_runs():
    api = os.environ.get("GITHUB_API_URL", "https://api.github.com")
    runs = []
    for page in range(1, 11):
        request = urllib.request.Request(
            f"{api}/repos/{os.environ['GITHUB_REPOSITORY']}/commits/{os.environ['GITHUB_SHA']}/check-runs?per_page=100&page={page}",
            headers={"Authorization": "Bearer " + os.environ["GH_TOKEN"], "Accept": "application/vnd.github+json"})
        with urllib.request.urlopen(request, timeout=30) as response:
            found = json.load(response)["check_runs"]
        runs += found
        if len(found) < 100:
            break
    return runs


if __name__ == "__main__":
    missing = unfinished(check_runs())
    if missing:
        sys.exit("::error title=Run CI on this commit first::" + ", ".join(missing))
    print("Every required check passed on " + os.environ["GITHUB_SHA"] + ".")
