from pathlib import Path
import runpy
import sys
import tempfile
import unittest


COMPARE = runpy.run_path(str(Path(__file__).resolve().parents[1]
                            / "examples/rush-boat/economy_compare.py"))


class RushBoatEconomyCompareTest(unittest.TestCase):
    def test_summarizes_only_definitive_results_and_retains_receipts(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            cases = [
                (450, "raise SystemExit(3)"),
                (460, "print('delivery\toverdrive-dome\tpoly=none\tinfeasible at 460s')"),
                (470, "print('delivery\toverdrive-dome\tpoly=none\t470s'); "
                      "print('construction-paid\tcopper=7200.1,lead=4365.0'); "
                      "print('minimum-peak-return\ttitanium\t53.23/s'); "
                      "print('external-delivery\tsilicon\t30.0\t125.00\t130.00')"),
                (480, "print('delivery\toverdrive-dome\tpoly=none\t480s'); "
                      "print('delivery\toverdrive-dome\tpoly=120\t480s'); "
                      "print('construction-paid\tcopper=4700.0')"),
            ]
            rows = [COMPARE["run_one"](COMPARE["Run"]("north", seconds, [sys.executable, "-c", source]),
                                       root, root, 5) for seconds, source in cases]
            self.assertEqual([row[2] for row in rows],
                             ["solver-limit", "infeasible", "feasible", "invalid-receipt"])
            self.assertEqual(rows[2][4:8], ("7200.1", "titanium", "53.23", "silicon=30.0@125.00..130.00"))
            self.assertTrue((root / rows[2][-1]).is_file())
            self.assertIn("-c", (root / "north/470/command.txt").read_text())
            self.assertEqual(list(COMPARE["summarize"](rows, 390)), [("north", 470, 80, 460, "450,480")])

    def test_wall_timeout_is_unresolved(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            run = COMPARE["Run"]("north", 390, [sys.executable, "-c", "import time; time.sleep(1)"])
            result = COMPARE["run_one"](run, root, root, 0.005)
            self.assertEqual(result[2], "wall-timeout")
            self.assertEqual(list(COMPARE["summarize"]([result], 390)), [("north", None, None, "", "390")])
