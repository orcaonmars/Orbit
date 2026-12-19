"""Fail if any of the 21 expected Robolectric cases disappeared or did not pass."""
from pathlib import Path
from sys import argv
from xml.etree import ElementTree

FLOWS = {
    "aFirstLaunchCanAddAKeylessProvider", "aSentMessageAppearsWithItsProvidersReply",
    "aSharedBatchOpensForReviewWithoutSending", "aShareCodePreviewsBeforeItWritesHistory",
    "interruptedDictationKeepsDraftAndCanListenAgain", "aColdStartLoadsTheSavedProvider",
    "pairingRejectsAnIncompleteCodeBeforeConnecting",
}
expected = {(f"com.hydrogen.ai.ui.OrbitUserFlowsPass{n}Test", case)
            for n in ("One", "Two", "Three") for case in FLOWS}
passed = set()
for report in Path(argv[1]).glob("TEST-*OrbitUserFlowsPass*Test.xml"):
    for case in ElementTree.parse(report).iter("testcase"):
        key = (case.get("classname"), case.get("name"))
        if key in passed or any(case.find(tag) is not None for tag in ("failure", "error", "skipped")):
            raise SystemExit(f"User flow failed, skipped or duplicated: {key}")
        passed.add(key)
if expected != passed:
    raise SystemExit(f"User-flow coverage changed: {sorted(expected ^ passed)}")
print(f"All {len(passed)} UI flow executions passed.")
