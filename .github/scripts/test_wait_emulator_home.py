import unittest

from wait_emulator_home import wait_for_home


HOME = "org.example.launcher/.Home"
VISIBLE = "Window{abc123 u0 org.example.launcher/org.example.launcher.Home}"
ANR = "Window{bb22 u0 Application Not Responding: org.example.launcher}"


class HomeReadinessTest(unittest.TestCase):
    def wait(self, states):
        self.samples = 0
        def shell(*args):
            if args[0] == "cmd":
                return "priority=0\n" + HOME
            self.assertEqual(args, ("dumpsys", "window"))
            focus = states[min(self.samples, len(states) - 1)]
            self.samples += 1
            return f"  mCurrentFocus={focus}\n  mFocusedApp={HOME}\n"
        return wait_for_home(shell, lambda: self.samples, lambda _: None, timeout=8)

    def test_waits_for_two_consecutive_focused_home_samples(self):
        result = self.wait(["null", VISIBLE, "null", VISIBLE, VISIBLE])
        self.assertEqual(("org.example.launcher", "org.example.launcher.Home"), result)
        self.assertEqual(5, self.samples)

    def test_rejects_blocking_launcher_anr_without_advancing(self):
        with self.assertRaisesRegex(RuntimeError, "unresponsive"):
            self.wait(["null", ANR, VISIBLE])
        self.assertEqual(2, self.samples)

    def test_booted_with_no_focused_window_or_another_activity_times_out(self):
        for state in ["null", "Window{abc u0 org.example.launcher/.Settings}"]:
            with self.subTest(state=state), self.assertRaisesRegex(RuntimeError, "establish Home"):
                self.wait([state])
            self.assertEqual(8, self.samples)


if __name__ == "__main__":
    unittest.main()
