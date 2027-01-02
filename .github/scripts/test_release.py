"""Check the release workflow, its notes and the published commands without running a release."""
from pathlib import Path
import re
import subprocess

from release_notes import CHANGES, TEMPLATE, changes, release_notes
from require_ci import REQUIRED, unfinished
from store_text import CHANGELOG_LIMIT, changelogs, problems, wanted

root = Path(__file__).resolve().parents[2]
workflow = (root / ".github/workflows/publish-release.yml").read_text(encoding="utf-8")
template = TEMPLATE.read_text(encoding="utf-8")
security = (root / "SECURITY.md").read_text(encoding="utf-8")


def job(name):
    return re.search(rf"^  {name}:\n(?:(?:    .*)?\n)+", workflow, re.M)[0]


# Nothing can be published before every file is attested.
assert "needs: build\n" in job("attest") and "needs: attest\n" in job("publish")
assert re.search(r"uses: actions/attest@[a-f0-9]{40} # v4\.", job("attest"))
assert "subject-path: release-files/*" in job("attest") and "name: attested-release" in job("publish")
# One job signs statements and runs no project code. Another one writes the release.
for permission in ("id-token: write", "attestations: write", "contents: write"):
    assert workflow.count(permission) == 1, permission
assert not re.search(r"actions/checkout|gradlew|python", job("attest"))
assert "permissions:\n      contents: write\n" in job("publish")
# Only by hand. A dry run publishes nothing and gets no signing secret.
trigger = re.search(r"^on:\n(.*?)^permissions:", workflow, re.M | re.S)[1]
assert re.fullmatch(r"  workflow_dispatch:\n(?:    .*\n|\n)+", trigger)
assert re.search(r"^    if: \$\{\{ !inputs\.dry_run \}\}$", job("publish"), re.M)
assert workflow.count("gh release create") == 1
secrets = [line for line in workflow.splitlines() if re.search(r"secrets\.\w", line)]
assert len(secrets) == 6
for line in secrets:
    # An empty string counts as false, so "dry_run && '' || secrets.X" would hand over the secret.
    assert re.search(r"\$\{\{ (secrets\.\w+ != ''|!inputs\.dry_run && secrets\.\w+ \|\| ''|inputs\.dry_run && '[\w-]+' \|\| secrets\.\w+) \}\}$", line), line

# The certificate is the same in the notes, the security page and the check before publishing.
certificate = re.search(r"\b[a-f0-9]{64}\b", template)[0]
command = "gh attestation verify <file> -R orcaonmars/Orbit"
assert f"EXPECTED: {certificate}\n" in workflow
for text in (template, security):
    assert certificate in text and command in text and "CN=Orcaonmars" in text

sample = """# Release notes

## 1.2.3

### Added

- One.
- Two.

### Fixed

- Three.

## 1.2.3 简体中文

### 新增

- 一。
- 二。

### 修复

- 三。
"""
row = "0" * 64 + "  Pagoda-Android-1.2.3.apk"
notes = release_notes(template, "1.2.3", row + "\n", sample)
assert "## Verify this download" in notes and row in notes and "{{" not in notes
assert notes.index("- One.") < notes.index("- Three.") < notes.index("# 简体中文") < notes.index("- 一。") < notes.index(row)
assert notes.count(command) == 2
for version, checksums, text, log in (
    ("1.2", row, template, sample), ("1.2.4", row, template, sample), ("1.2.3", "", template, sample),
    ("1.2.3", row + "\n" + row, template, sample), ("1.2.3", row, "{{DATE}}", sample),
    ("1.2.3", row, template, sample.replace("## 1.2.3\n", "## 1.2.2\n")),  # no notes for this version
    ("1.2.3", row, template, sample.replace("简体中文", "中文")),  # one language is missing
    ("1.2.3", row, template, sample.replace("- 三。", "- 三。\n- 四。")),  # the languages differ
    ("1.2.3", row, template, sample.replace("- Two.\n", "").replace("- 二。\n", "")),  # too few
    ("1.2.3", row, template, sample.replace("- Two.\n", "- Two.\n" * 7).replace("- 二。\n", "- 二。\n" * 7)),  # too many
    ("1.2.3", row, template, sample.replace("- Two.", "Two.")),
    ("1.2.3", row, template, sample.replace("### Fixed", "### Known gaps")),
):
    try:
        release_notes(text, version, checksums, log)
    except (ValueError, KeyError):
        continue
    raise AssertionError((version, checksums, text, log))

# The version this commit would publish has its notes, and the workflow looks before it builds.
declared = re.search(r'versionName = "(.+)"', (root / "app/build.gradle.kts").read_text(encoding="utf-8"))[1]
changes(CHANGES.read_text(encoding="utf-8"), declared)
assert 'release_notes.py --check "$VERSION"' in job("build")

# Nothing is built before this commit's own checks passed, and those checks exist under these names.
gate = job("build").index("require_ci.py")
assert gate < job("build").index("gradlew") and gate < job("build").index("{ secrets.")
assert "environment: release\n" in job("build") and "testDebugUnitTest" not in workflow
workflows = {path.name: path.read_text(encoding="utf-8") for path in (root / ".github/workflows").glob("*.yml")}
for name in REQUIRED:
    assert sum(len(re.findall(rf"^  {name}:$", text, re.M)) for text in workflows.values()) == 1, name


def run(name, number, conclusion="success", status="completed", app="github-actions"):
    return {"name": name, "id": number, "status": status, "conclusion": conclusion, "app": {"slug": app}}


passed = [run(name, 1) for name in REQUIRED]
assert unfinished(passed) == []
assert unfinished([]) == [name + ": not run" for name in REQUIRED]
assert unfinished(passed + [run("verify", 2, "failure")]) == ["verify: failure"]
assert unfinished([run("verify", 0, "failure")] + passed) == []  # a rerun that passed counts
assert unfinished(passed + [run("emulator", 2, None, "in_progress")]) == ["emulator: still running"]
assert unfinished(passed + [run("emulator", 2, "skipped")]) == ["emulator: skipped"]
assert unfinished([run("verify", 1, app="someone-else")], ["verify"]) == ["verify: not run"]

# Only a pull request may skip the device tests, and only when nothing but text changed.
device = workflows["android-device.yml"]
assert "    if: github.event_name == 'pull_request'\n" in device
assert "    if: ${{ !cancelled() && needs.changes.outputs.docs_only != 'true' }}\n" in device
pattern = re.search(r"grep -qvE '([^']+)'", device)[1]
for path, text_only in (("docs/FAQ.md", True), ("README.md", True), ("fastlane/metadata/android/en-US/title.txt", True),
                        ("app/src/main/AndroidManifest.xml", False), ("app/README.md", False), ("scripts/docs/x.py", False)):
    assert bool(re.search(pattern, path)) == text_only, path

# Actions are pinned to a commit, and a checkout keeps no token.
for name, text in workflows.items():
    for action in re.findall(r"uses: (\S+)", text):
        assert re.search(r"@[a-f0-9]{40}$", action), (name, action)
    assert text.count("persist-credentials: false") == text.count("uses: actions/checkout@"), name

# The store texts fit and come from the release notes.
assert problems(wanted()) == []
long = sample.replace("- Three.", "- " + "x" * CHANGELOG_LIMIT)
assert changelogs(sample, "1.2.3") == ["- One.\n- Two.\n- Three.\n", "- 一。\n- 二。\n- 三。\n"]
assert changelogs(long, "1.2.3") == ["- One.\n- Two.\n", "- 一。\n- 二。\n"]

# The app links the privacy page, so the page has to be there.
about = (root / "app/src/main/java/com/hydrogen/ai/model/AboutOrbit.kt").read_text(encoding="utf-8")
policy = re.search(r'PRIVACY_POLICY_URL = "https://github\.com/orcaonmars/Orbit/blob/main/([^"]+)"', about)[1]
assert subprocess.run(["git", "ls-files", "--error-unmatch", policy], cwd=root, capture_output=True).returncode == 0, policy
assert not re.search(r"^\W*draft\b", (root / policy).read_text(encoding="utf-8"), re.M | re.I)
print("Release checks passed.")
