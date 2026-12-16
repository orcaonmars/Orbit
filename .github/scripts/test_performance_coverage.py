"""Check the Android verification gate against synthetic Gradle reports."""

from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
import xml.etree.ElementTree as ET

from check_test_results import PERFORMANCE_CASES, inspect_reports


class PerformanceCoverageTest(unittest.TestCase):
    def inspect(self, *, omit=None, mark=None, required=True):
        with TemporaryDirectory() as directory:
            suite = ET.Element("testsuite")
            for i, case_id in enumerate(sorted(PERFORMANCE_CASES)):
                if case_id == omit:
                    continue
                name, method = case_id.rsplit(".", 1)
                case = ET.SubElement(suite, "testcase", classname=name, name=method)
                if i == 0 and mark:
                    ET.SubElement(case, mark)
            suite.set("tests", str(len(suite)))
            for tag, key in (("failure", "failures"), ("error", "errors"), ("skipped", "skipped")):
                suite.set(key, str(len(suite.findall("testcase/" + tag))))
            ET.ElementTree(suite).write(Path(directory, "TEST-budgets.xml"))
            return inspect_reports(directory, require_performance=required)

    def test_missing_budget_fails_full_ci_but_local_filter_is_allowed(self):
        self.assertEqual(4, len(PERFORMANCE_CASES))
        self.assertTrue(self.inspect()["acceptable"])
        for omitted in PERFORMANCE_CASES:
            result = self.inspect(omit=omitted)
            self.assertFalse(result["acceptable"])
            self.assertEqual([omitted], result["missing_performance_budgets"])
            self.assertTrue(self.inspect(omit=omitted, required=False)["acceptable"])

    def test_skipped_or_failed_budget_is_not_a_pass(self):
        for tag in ("skipped", "failure", "error"):
            result = self.inspect(mark=tag)
            self.assertFalse(result["acceptable"])
            self.assertEqual([min(PERFORMANCE_CASES)], result["missing_performance_budgets"])


if __name__ == "__main__":
    unittest.main()
