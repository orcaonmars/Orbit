"""Fail if any of the 27 expected Robolectric cases disappeared or did not pass."""
from pathlib import Path
from sys import argv
from xml.etree import ElementTree

FLOWS = {
    "aFirstLaunchCanAddAKeylessProvider", "aSentMessageAppearsWithItsProvidersReply",
    "aSharedBatchOpensForReviewWithoutSending", "aShareCodePreviewsBeforeItWritesHistory",
    "interruptedDictationKeepsDraftAndCanListenAgain", "aColdStartLoadsTheSavedProvider",
    "pairingRejectsAnIncompleteCodeBeforeConnecting",
    "leavingTheAppWhileDictatingKeepsTheWordsInTheDraft",
    "openingAnotherChatWhileDictatingKeepsTheWordsWithTheirOwnChat",
}
expected = {(f"com.hydrogen.ai.ui.OrbitUserFlowsPass{n}Test", case)
            for n in ("One", "Two", "Three") for case in FLOWS}
passed = set()
failed = {}
for report in Path(argv[1]).glob("TEST-*OrbitUserFlowsPass*Test.xml"):
    for case in ElementTree.parse(report).iter("testcase"):
        key = (case.get("classname"), case.get("name"))
        if key in passed or key in failed:
            raise SystemExit(f"Duplicate UI flow: {key}")
        problem = next((case.find(tag) for tag in ("failure", "error", "skipped") if case.find(tag) is not None), None)
        if problem is None:
            passed.add(key)
        else:
            frames = (problem.text or "").splitlines()
            flow_lines = [line.strip() for line in frames if "OrbitUserFlowsTest.kt:" in line][:2]
            failed[key] = (problem.tag, flow_lines)
if failed:
    for key, (reason, lines) in sorted(failed.items()):
        print(f"{key[0]}.{key[1]}: {reason}: {'; '.join(lines)}")
    raise SystemExit(f"Failed or skipped {len(failed)} UI-flow executions.")
if expected != passed:
    raise SystemExit(f"User-flow coverage changed: {sorted(expected ^ passed)}")
print(f"All {len(passed)} UI flow executions passed.")
