import importlib.util
from pathlib import Path
from tempfile import TemporaryDirectory
from types import SimpleNamespace
import unittest
from unittest.mock import patch


SOURCE = Path(__file__).resolve().parents[1] / "examples/rush-boat"


def load(name):
    spec = importlib.util.spec_from_file_location(name, SOURCE / f"{name}.py")
    module = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(module)
    return module


@unittest.skipUnless(importlib.util.find_spec("scipy"), "economy model needs scipy")
class RushBoatRampTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.model = load("economy_bound")
        cls.calibration = load("calibrate_opening")

    def test_fit_recovers_staggered_delivery(self):
        c = self.calibration
        ticks = c.np.array([3, 36, 60])
        actual = c.np.array([sum(max(0, t - start - 7) for start in ticks) / 30 for t in range(120)])
        lag, rate = c.fit(ticks, actual)
        self.assertEqual(lag, 7)
        self.assertAlmostEqual(rate, 2)
        c.np.testing.assert_allclose(c.predict(ticks, 120, lag, rate), actual)

    def test_recycled_opening_excludes_refunds_and_coal_drill(self):
        with TemporaryDirectory() as tmp:
            path = Path(tmp) / "ledger.tsv"
            path.write_text("tick\tevent\tname\tamount\tx\ty\n"
                            "1\tin\tgraphite\t35\t\t\n"
                            "2\tbuilt\tgraphite-press\t1\t20\t68\n"
                            "3\tbuilt\tpneumatic-drill\t1\t21\t30\n"
                            "4\tbuilt\tpneumatic-drill\t1\t47\t61\n"
                            "5\tin\tgraphite\t1\t\t\n")
            ledger = self.calibration.read_ledger(path, 5)
        self.assertEqual(ledger["graphite"][1][-1], 1)
        self.assertEqual(ledger["titanium"][0].tolist(), [3])

    def test_receipt_corrections_only_use_prior_observations(self):
        c = self.calibration
        actual = c.np.array([0, 0, 2, 3, 6, 8, 9, 10])
        forecast = c.np.array([0, 0, 1, 2, 3, 4, 5, 6])
        c.np.testing.assert_equal(c.forecast_error(actual, forecast, 1, 3), [0, 1, 1, 0, 1, 1, 0])

    def test_assistance_starts_at_delivery(self):
        start = self.model.latest_build_start
        self.assertEqual(start(40, 14, None, 0), 26)
        self.assertEqual(start(40, 14, 41, .4), 26)
        self.assertEqual(start(40, 14, 35, .4), 28)
        self.assertEqual(start(40, 14, 20, .4), 30)

    def test_commissioning_inside_uneven_intervals(self):
        times = [10, 11, 13, 18]
        self.assertEqual(list(self.model.installed_seconds(times, 13, 18, 3.5)),
                         [(0, 1.5), (1, 2), (2, 1.5)])
        self.assertEqual(list(self.model.installed_seconds(times, 10, 11, 8)), [(0, 1)])

    def solve(self, progressive, price=10, warm=()):
        m = self.model
        data = SimpleNamespace(
            units={unit: (unit, 1, {}, {}) for unit in m.CHAIN},
            blocks={unit: (1, 1, False, 0, {}) for unit in m.CHAIN},
            stock={}, mine={}, start_power=0, zone={None: {}},
        )
        parts = {unit: m.Site(unit, unit, 1, {}, False, ()) for unit in m.CHAIN}
        parts["sei"] = m.Site("sei", "sei", 4, {"copper": price}, False, ())
        parts["mine"] = m.Site("mine", "mine", 1, {"lead": 1}, False, ({"copper": 1, "power": 0},))
        profile = dict(progressive=progressive, continuous_t4=True,
                       native_prefix=dict(counts={"mine": 2}, warming_until={"mine": warm},
                                          commissioning_seconds={"sei": 2}),
                       commissioning_seconds={"sei": 3, "mine": 4})
        with patch.object(m, "sites", return_value=parts):
            return m.solve_at(data, launch=15, mode="delivery", step=3, harbor=None, banks=0,
                              sustained=False, profile=profile, receipt=True)

    def test_continuous_slot_and_prefix_cost(self):
        ok, receipt = self.solve(True)
        self.assertTrue(ok)
        values, work, activity, _, paid, *_ = receipt
        self.assertAlmostEqual(work, 7)
        self.assertEqual(paid["lead"], 0)
        self.assertAlmostEqual(paid["copper"], 10)
        for end, (owned, _, _) in activity.items():
            self.assertAlmostEqual(values[owned["sei"]], min(1, max(0, (end - 8) / 4)))

    def test_payment_and_prefix_warmup(self):
        # Two mines yield exactly 24 copper by completion at 12 s.
        self.assertTrue(self.solve(True, 24)[0])
        self.assertFalse(self.solve(False, 24)[0])
        self.assertFalse(self.solve(True, 24, [2])[0])
        self.assertTrue(self.solve(True, 22, [2])[0])

    def test_projector_needs_fuel_after_launch(self):
        m = self.model
        tower = "overdrive-projector"
        data = SimpleNamespace(
            units={unit: (unit, 1, {}, {}) for unit in m.CHAIN},
            blocks={unit: (1, 1, False, 0, {}) for unit in m.CHAIN},
            stock={"phase-fabric": 10}, mine={}, start_power=3.5,
            zone={None: {}}, boost={tower: 2.25},
        )
        data.blocks[tower] = (1, 2, False, 3.5, {})
        parts = {unit: m.Site(unit, unit, 1, {}, False, ()) for unit in m.CHAIN}
        parts[tower] = m.Site(tower, tower, 1, {}, False, ())
        parts["plant"] = m.Site("plant", "plant", 1, {"lead": 1}, True,
                                ({"phase-fabric": .1, "power": 0},))
        profile = dict(native_prefix=dict(counts={"plant": 1}))

        def feasible(sustained):
            with patch.object(m, "sites", side_effect=lambda *args: parts.copy()):
                return m.solve_at(data, launch=20, mode="delivery", step=2, harbor=None,
                                  banks=0, industry_boost=5, sustained=sustained, profile=profile)[0]

        # A stockpile covers the launch. The single plant needs a boost to
        # cover the projector's ongoing consumption of 0.15 phase per second.
        self.assertTrue(feasible(False))
        self.assertFalse(feasible(True))
        profile["industry_projector_sites"] = ["plant"]
        self.assertTrue(feasible(True))
        profile["native_prefix"]["prior_power"] = 0
        self.assertFalse(feasible(False))
        self.assertFalse(feasible(True))
