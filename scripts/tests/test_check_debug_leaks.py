import unittest
from scripts.check_debug_leaks import check


class DebugMonitorCheck(unittest.TestCase):
    def test_multiple_processes_can_start(self):
        check(["ready\n", "ready\n"])

    def test_other_logs_are_not_readiness(self):
        with self.assertRaisesRegex(ValueError, "readiness"):
            check(["prefix: ready", "unrelated"])

    def test_any_leak_survives_a_subsequent_restart(self):
        with self.assertRaisesRegex(ValueError, "VM leak"):
            check(["ready", "leak:LeakedClosableViolation", "ready"])
