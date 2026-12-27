"""Check the native replay acceptance criteria without needing a Java process."""
from importlib.util import find_spec
from pathlib import Path
import runpy
import sys
import unittest
from unittest.mock import patch


THEORY = Path(__file__).resolve().parents[1] / 'examples/rush-boat/theory'
with patch.object(sys, 'path', [str(THEORY), *sys.path]):
    check_events = runpy.run_path(str(THEORY / 'qualify.py'))['check_events']


def event(kind, tick, action='', step=''):
    return dict(kind=kind, tick=str(tick), step=step, action=action)


def launches(first=19800, gap1=1129, gap2=1130):
    return [event('finish', first - 1500, step='southeast-t4'),
            event('sei', first), event('sei', first + gap1), event('sei', first + gap1 + gap2)]


class RushBoatHaulTest(unittest.TestCase):
    def test_target_is_inclusive_and_both_intervals_matter(self):
        self.assertTrue(check_events(launches(), 19800)[0])
        self.assertTrue(check_events(launches(gap1=1130, gap2=1129), 19800)[0])
        for rows in [launches(19801), launches(gap1=1128), launches(gap2=1131),
                     launches()[:-1], launches()[1:], launches() + [event('sei', 23200)]]:
            with self.subTest(rows=rows):
                self.assertFalse(check_events(rows, 19800)[0])

    def test_deposits_share_one_clock_across_units_and_service_types(self):
        prefix = [event('haul', 22, 'copper+70@64,28/38'), event('select', 23, '28,64'),
                  event('poly', 24, 'hold/3')]
        for gap in [0, 1, 29]:
            with self.assertRaisesRegex(ValueError, 'ticks apart'):
                check_events(prefix + [event('feed-boost', 22 + gap, 'phase-fabric+5@28,64')], 19800)
        rows = prefix + [event('feed-boost', 52, 'phase-fabric+5@28,64'),
                         event('reclaim', 83, 'silicon+11')] + launches()
        ok, summary = check_events(rows, 19800)
        self.assertTrue(ok)
        for value in ['deposits=3', 'min_gap=30', 'selections=1', 'haul_items=70', 'haul_pickups=38']:
            self.assertIn(value, summary)

    def test_incomplete_or_impossible_transfers_fail(self):
        for kind, action in [('feed-dock', 'silicon+71'), ('prepay', 'plastanium+0'), ('collect', ''),
                             ('haul', 'copper+8'), ('haul', 'sand+7@28,64/0'), ('haul', 'coal+2@28,64/3')]:
            with self.subTest(action=action), self.assertRaises(ValueError):
                check_events([event(kind, 30, action)] + launches(), 19800)

    def test_count_distinct_helpers_after_the_first_update(self):
        rows = [event('start', 17000, step='southeast-t4'),
                event('poly-site', 17001, '10@55,43->74,33'),
                event('poly-site', 17001, '11@56,43->74,33'),
                event('poly-site', 17001, '10@55,43->74,33'),
                event('poly-site', 17001, '12@55,42->68,36'),
                event('poly-site', 17002, '12@55,42->74,33')]
        self.assertIn('polys_on_first_t4_tick=2', check_events(rows + launches(), 19800)[1])

    @unittest.skipUnless(find_spec('scipy'), 'optional LP dependencies')
    def test_slot_budget_reserves_dock_without_rounding_each_bin_up(self):
        import numpy as np
        with patch.object(sys, 'path', [str(THEORY), *sys.path]):
            slots = runpy.run_path(str(THEORY / 'haul_bound.py'))['free_slots']
        edges = np.array([0, 1.5, 5, 9.1, 11, 11.5, 15])
        self.assertEqual(slots(edges, 5, 30).tolist(), [3, 7, 0, 0, 0, 7])
        self.assertEqual(sum(slots(np.linspace(0, 15, 56), 5, 30)), 30 - 13)
        with self.assertRaises(ValueError):
            slots(edges, 5, 32)
