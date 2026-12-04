"""Account for JUnit failures and skips without treating external interop skips as passes."""

import argparse
import json
from pathlib import Path
import sys
import xml.etree.ElementTree as ET


# The real Companion implementation and throwaway harness are outside this repository.
ALLOWED_SKIPS = {
    "com.hydrogen.ai.companion.CompanionInteropTest.overUsbThePhonePairsAndTalksToTheRealCompanion",
    "com.hydrogen.ai.companion.CompanionInteropTest.overWifiThePhonePairsWithAProofOnlyAndTalksToTheRealCompanion",
}


def inspect_reports(directory):
    reports = sorted(Path(directory).glob("TEST-*.xml"))
    result = {"reports": len(reports), "tests": 0, "failures": 0, "errors": 0, "skipped": []}
    executed_companion = set()
    for report in reports:
        suite = ET.parse(report).getroot()
        if suite.tag != "testsuite":
            raise ValueError("Expected one JUnit testsuite per Gradle report")
        cases = list(suite.iter("testcase"))
        counts = {
            "tests": len(cases),
            "failures": sum(case.find("failure") is not None for case in cases),
            "errors": sum(case.find("error") is not None for case in cases),
            "skipped": sum(case.find("skipped") is not None for case in cases),
        }
        if any(counts[key] != int(suite.get(key, "0")) for key in counts):
            raise ValueError("JUnit case counts disagree with suite totals")
        for key in ("tests", "failures", "errors"):
            result[key] += counts[key]
        for case in cases:
            test_id = f"{case.get('classname')}.{case.get('name')}"
            skip = case.find("skipped")
            if skip is not None:
                result["skipped"].append({
                    "id": test_id,
                    "allowed": test_id in ALLOWED_SKIPS,
                    "reason": skip.get("message") or (skip.text or "").strip() or "JUnit assumption/skip",
                })
            elif test_id in ALLOWED_SKIPS and case.find("failure") is None and case.find("error") is None:
                executed_companion.add(test_id)
    result["passed"] = result["tests"] - result["failures"] - result["errors"] - len(result["skipped"])
    result["companion_cases_passed"] = sorted(executed_companion)
    result["complete_companion_verification"] = executed_companion == ALLOWED_SKIPS
    result["acceptable"] = (
        bool(reports)
        and result["tests"] > 0
        and result["failures"] == 0
        and result["errors"] == 0
        and all(case["allowed"] for case in result["skipped"])
    )
    return result


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("directory")
    parser.add_argument("--output", type=Path)
    args = parser.parse_args()
    try:
        result = inspect_reports(args.directory)
    except (ET.ParseError, OSError, ValueError) as error:
        print(f"Invalid JUnit reports: {type(error).__name__}", file=sys.stderr)
        return 1
    rendered = json.dumps(result, indent=2) + "\n"
    print(rendered, end="")
    if args.output:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(rendered, encoding="utf-8")
    return 0 if result["acceptable"] else 1


if __name__ == "__main__":
    sys.exit(main())
