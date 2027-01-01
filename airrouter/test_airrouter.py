import unittest
from datetime import date, timedelta

if __package__:
    from .gateway import gateway_mode
    from .traffic import Traffic
else:
    from gateway import gateway_mode
    from traffic import Traffic


DAY = date(2025, 1, 1)


class TrafficTests(unittest.TestCase):
    def test_existing_interface_starts_at_first_snapshot(self):
        traffic = Traffic("wan")
        rows = {"uplink": (1000, 400)}
        traffic.observe(DAY, rows)
        self.assertEqual(traffic.days[DAY]["uplink"], (0, 0))
        rows["uplink"] = (1200, 420)
        traffic.observe(DAY, rows)
        traffic.observe(DAY, rows)
        self.assertEqual(traffic.days[DAY]["uplink"], (200, 20))

    def test_receive_counter_resets_independently(self):
        traffic = Traffic("clients")
        traffic.observe(DAY, {"tablet": (100, 40)})
        traffic.observe(DAY, {"tablet": (160, 55)})
        traffic.observe(DAY, {"tablet": (12, 60)})
        self.assertEqual(traffic.days[DAY]["tablet"], (172, 60))

    def test_rule_rebuild_preserves_totals_even_if_new_counter_is_larger(self):
        traffic = Traffic("clients")
        traffic.observe(DAY, {"tablet": (100, 40)}, reset_after=True)
        traffic.observe(DAY, {"tablet": (150, 70), "tv": (20, 10)})
        self.assertEqual(traffic.days[DAY], {"tablet": (250, 110), "tv": (20, 10)})

    def test_midnight_keeps_previous_sample(self):
        traffic = Traffic("clients")
        tomorrow = DAY + timedelta(days=1)
        traffic.observe(DAY, {"tv": (100, 5)})
        traffic.observe(tomorrow, {"tv": (120, 6)})
        self.assertEqual(traffic.days[DAY]["tv"], (100, 5))
        self.assertEqual(traffic.days[tomorrow]["tv"], (20, 1))

    def test_retention(self):
        traffic = Traffic("wan")
        for offset in range(401):
            traffic.observe(DAY + timedelta(days=offset), {"uplink": (offset, 0)})
        self.assertEqual(len(traffic.days), 400)
        self.assertNotIn(DAY, traffic.days)


class GatewayTests(unittest.TestCase):
    def read(self, **overrides):
        status = {"pid": 7, "stamp": 99.0, "mode": "serving", **overrides}
        return gateway_mode(status, now=100.0, main_pid=7, max_age=5.0)

    def test_standby_is_a_valid_state(self):
        self.assertEqual(self.read(mode="standby"), "standby")
        self.assertEqual(self.read(stamp=100.0), "serving")

    def test_old_process_is_rejected_even_with_fresh_timestamp(self):
        self.assertIsNone(self.read(pid=6))

    def test_expired_future_and_malformed_timestamps(self):
        for stamp in (95, 101, None, "99", float("nan")):
            with self.subTest(stamp=stamp):
                self.assertIsNone(self.read(stamp=stamp))

    def test_missing_mode(self):
        self.assertIsNone(self.read(mode=None))
