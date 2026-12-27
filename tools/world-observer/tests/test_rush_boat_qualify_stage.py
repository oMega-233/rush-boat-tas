from pathlib import Path
import runpy
import sys
import unittest
from unittest.mock import patch


EXAMPLE = Path(__file__).resolve().parents[1] / "examples/rush-boat"
with patch.object(sys, "path", [str(EXAMPLE), *sys.path]):
    measure = runpy.run_path(str(EXAMPLE / "qualify_stage.py"))["measure"]


def sample(seconds, stock):
    return {"kind": "sample", "tick": seconds * 60, "stock": f"titanium={stock}"}


class RushBoatStageQualificationTest(unittest.TestCase):
    def test_uses_both_net_windows_after_charging_the_stage(self):
        candidate = [
            {"kind": "finish", "step": "mine", "tick": 8 * 60},
            sample(8, 45), sample(10, 51), sample(12, 55), sample(14, 57),
        ]
        control = [sample(8, 50), sample(10, 52), sample(12, 54), sample(14, 56)]
        result = measure("mine", "titanium", {"materials": "titanium=5"},
                         candidate, control, ready_by=10, window=2)
        self.assertEqual(result["first_net_s"], 10)
        self.assertEqual(result["rate_1"], 1)
        self.assertEqual(result["rate_2"], 0)

    def test_pending_stage_has_no_delivery_verdict(self):
        self.assertEqual(measure("mine", "titanium", {"materials": ""}, [], [], 10, 2),
                         {"status": "build-pending"})
