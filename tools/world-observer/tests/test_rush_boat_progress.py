from pathlib import Path
import subprocess
import sys
import tempfile
import unittest


PROGRESS = Path(__file__).resolve().parents[1] / "examples/rush-boat/progress.py"


class RushBoatProgressTest(unittest.TestCase):
    def test_first_two_intervals_use_the_finished_dock(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            receipt = root / "replay.tsv"
            quote = root / "quote.txt"
            quote.write_text("id\tstand_x\tstand_y\tpositions\tmove_ticks\tbuild_ticks\tmaterials\n")
            for dock, first, second, expected in [
                ("southeast-t4", 1130, 1129, 2),
                ("southeast-t4", 1129, 1131, 1),
                ("southeast-t4", 1123, 1125, 0),
                ("harbor", 1123, 1125, 2),
            ]:
                with self.subTest(dock=dock, first=first, second=second):
                    receipt.write_text(
                        "kind\ttick\tstep\taction\tstock\n"
                        "sample\t0\t\t\t\n"
                        f"finish\t100\t{dock}\tplace\t\n"
                        "sei\t200\t\t\t\n"
                        f"sei\t{200 + first}\t\t\t\n"
                        f"sei\t{200 + first + second}\t\t\t\n"
                    )
                    result = subprocess.run(
                        [sys.executable, str(PROGRESS), "--run", str(receipt), str(quote)],
                        capture_output=True, text=True, check=True,
                    ).stdout
                    self.assertIn(f"{expected}/2 at native full rate", result)

    def test_charges_finished_plans_and_preserves_unmeasured_deadlines(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            receipt = root / "replay.tsv"
            quote = root / "quote.txt"
            receipt.write_text(
                "kind\ttick\tstep\taction\tstock\n"
                "sample\t0\tbank\t\tsilicon=150\n"
                "start\t15\tbank\tbuild\tsilicon=150\n"
                "finish\t6240\tbank\tbuild\tsilicon=5\n"
                "sample\t6240\tphase\t\tsilicon=5\n"
                "start\t6241\tphase\tbuild\tsilicon=5\n"
                "sample\t10800\tphase\t\tsilicon=300,plastanium=45\n"
                "pending\t10801\tphase\t\tsilicon=300,plastanium=45\n",
                encoding="utf-8",
            )
            quote.write_text(
                "Map metadata\n"
                "id\tstand_x\tstand_y\tpositions\tmove_ticks\tbuild_ticks\tmaterials\n"
                "bank\t5\t5\t12\t30\t200\tsilicon=160\n"
                "phase\t5\t5\t2\t0\t120\tsilicon=260\n",
                encoding="utf-8",
            )
            (root / "replay-metrics.tsv").write_text(
                "tick\tstep\tsmall_silicon\tphase\tplastics\tt4\tpower_in\tpower_demand\tqueue_shortages\n"
                "6240\tphase\t11/8\t0/0\t0/0\t0/0\t12.00\t15.00\tsilicon\n",
                encoding="utf-8",
            )
            result = subprocess.run(
                [sys.executable, str(PROGRESS), "--run", str(receipt), str(quote)],
                capture_output=True, text=True, check=True,
            ).stdout
        self.assertIn("1:45.00 (sample 1:44.00)", result)
        self.assertIn("Small silicon 11/8 (-1 installed)", result)
        self.assertIn("silicon=310/640 (-330)", result)
        self.assertIn("First Sei unobserved through 3:00.02", result)
        self.assertIn("phase | silicon", result)
        self.assertNotIn("6:30.00", result)


if __name__ == "__main__":
    unittest.main()
