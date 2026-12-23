"""Check the release workflow, its notes and the published commands without running a release."""
from pathlib import Path
import re

from release_notes import CHANGES, TEMPLATE, changes, release_notes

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
row = "0" * 64 + "  Orbit-Android-1.2.3.apk"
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
print("Release checks passed.")
