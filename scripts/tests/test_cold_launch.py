import contextlib
import io
import sys
from pathlib import Path
from types import SimpleNamespace
import unittest
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import check_cold_launch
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

    def test_a_failed_launch_still_fails_and_shows_what_android_answered(self):
        launches = iter([self.result, self.result.replace("COLD", "WARM")])

        def adb(args, **_):
            if "getprop" in args:
                return SimpleNamespace(stdout="1\n")
            if "clear" in args:
                return SimpleNamespace(stdout="Success\n")
            return SimpleNamespace(stdout=next(launches) if "start" in args else "")

        output, log = mock.Mock(), io.StringIO()
        with mock.patch.object(check_cold_launch.subprocess, "run", adb), contextlib.redirect_stdout(log):
            with self.assertRaises(ValueError):
                check_cold_launch.run("adb", "app.apk", output)
        self.assertIn("Launch 2 of 5", log.getvalue())
        self.assertIn("LaunchState: WARM", log.getvalue())
        output.write_text.assert_not_called()
