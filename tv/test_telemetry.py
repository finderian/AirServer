import unittest
from telemetry import Counters, point


class TelemetryTests(unittest.TestCase):
    def setUp(self):
        self.base = Counters(200, 80, 500, 300, 10)

    def test_scale_by_actual_elapsed_time(self):
        end = Counters(300, 155, 250500, 500300, 12)
        self.assertEqual(point(self.base, end, None, 2, 8), [25, None, 25, 1, 2])

    def test_no_interval(self):
        self.assertIsNone(point(self.base, self.base, 43, 3, 8))

    def test_interface_reset(self):
        end = Counters(300, 155, 0, 1000, 12)
        self.assertIsNone(point(self.base, end, 43, 3, 8))

    def test_invalid_memory(self):
        end = Counters(300, 155, 600, 400, 12)
        self.assertIsNone(point(self.base, end, 43, 3, 0))
