#!/usr/bin/env python3
"""Print an Android lint XML report as plain lines, so the job log shows every issue without the artifact."""
import collections
import sys
import xml.etree.ElementTree as ElementTree


def main(path: str) -> int:
    try:
        root = ElementTree.parse(path).getroot()
    except (OSError, ElementTree.ParseError) as error:
        print(f"No readable lint report at {path}: {error}")
        return 0
    issues = root.findall("issue")
    counts = collections.Counter((issue.get("severity", "?"), issue.get("id", "?")) for issue in issues)
    print(f"Lint: {len(issues)} issues")
    for (severity, issue_id), count in sorted(counts.items()):
        print(f"  {count:3d}  {severity:<13} {issue_id}")
    for issue in issues:
        location = issue.find("location")
        where = "?"
        if location is not None:
            where = location.get("file", "?").split("/app/", 1)[-1]
            if location.get("line"):
                where += f":{location.get('line')}"
        print(f"{issue.get('severity', '?')} {issue.get('id', '?')} {where}: {issue.get('message', '')}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1] if len(sys.argv) > 1 else "app/build/reports/lint-results-debug.xml"))
