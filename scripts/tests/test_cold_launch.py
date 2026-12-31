import sys
from pathlib import Path
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from check_cold_launch import ACTIVITY, duration, summarize


class ColdLaunchTest(unittest.TestCase):
    def setUp(self):
        self.result = f"Status: ok\nLaunchState: COLD\nActivity: {ACTIVITY}\nTotalTime: 3241\nWaitTime: 3519\n"

    def test_first_display_excludes_adb_wait(self):
        self.assertEqual(duration(self.result), 3241)

    def test_warm_other_screen_failed_and_empty_are_not_timings(self):
        for old, new in (("COLD", "WARM"), (ACTIVITY, "com.android.launcher/.Main"), ("ok", "timeout"),
                         ("3241", "0"), ("TotalTime:", "Missing:")):
            with self.subTest(new=new), self.assertRaises((KeyError, ValueError)):
                duration(self.result.replace(old, new))

    def test_one_sample_never_hides_a_slow_median_or_a_missing_run(self):
        self.assertEqual(summarize([3700, 3900, 4100, 4200, 9200])["median_ms"], 4100)
        result = summarize([5000, 7000, 8001, 8810, 9400])
        self.assertGreater(result["median_ms"], result["budget_ms"])
        with self.assertRaises(ValueError):
            summarize([40] * 4)
