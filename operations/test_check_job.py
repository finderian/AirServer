import unittest

from check_job import evaluate


class JobTests(unittest.TestCase):
    def setUp(self):
        self.timer = {"ActiveState": "active"}
        self.service = {
            "ActiveState": "inactive",
            "Result": "success",
            "ExecMainExitTimestampMonotonic": "1000000",
        }

    def check(self, now_us=61_000_000):
        return evaluate(self.timer, self.service, now_us, 60)

    def test_inactive_after_success_is_expected(self):
        self.assertEqual(self.check(), ("ok", 0))

    def test_expired_by_one_microsecond(self):
        self.assertEqual(self.check(61_000_001), ("stale", 2))

    def test_timer_stopped_despite_recent_success(self):
        self.timer["ActiveState"] = "inactive"
        self.assertEqual(self.check(), ("timer-off", 2))

    def test_running_oneshot(self):
        self.service["ActiveState"] = "activating"
        self.assertEqual(self.check(), ("running", 1))

    def test_failed_start_pre(self):
        self.service.update(ActiveState="failed", Result="exit-code")
        self.assertEqual(self.check(), ("failed", 2))

    def test_missing_or_unusable_completion_time(self):
        for value in ("0", "", "invalid", "62000000"):
            with self.subTest(value=value):
                self.service["ExecMainExitTimestampMonotonic"] = value
                self.assertEqual(self.check(), ("unknown", 1))


if __name__ == "__main__":
    unittest.main()
