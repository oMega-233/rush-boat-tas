"""Check the time windows and capacity model without launching Mindustry."""
from pathlib import Path
import sys
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch


THEORY = Path(__file__).resolve().parents[1] / 'examples/rush-boat/theory'
with patch.object(sys, 'path', [str(THEORY), *sys.path]):
    from efficiency import read_windows, stats


class RushBoatEfficiencyTest(unittest.TestCase):
    def test_keep_site_and_window_boundaries(self):
        with TemporaryDirectory() as folder:
            path = Path(folder, 'efficiency.tsv')
            path.write_text(
                'first\tlast\tx\ty\tblock\titem\tmade\twork\tcapacity\twetCapacity\tactive\tfull\twater\tgridLoss\tliquidLoss\tfullCapacity\tshortage\n'
                '63\t600\t1\t2\tmechanical-drill\tcoal\t1\t1.8\t2\t5\t500\t38\t0\t0\t0\t0.2\t\n'
                '601\t1200\t1\t2\tmechanical-drill\tcoal\t2\t1.7\t2\t5\t450\t150\t0\t0\t0\t0.5\t\n'
                '620\t1200\t2\t3\tmechanical-drill\tcoal\t4\t4.0\t2\t5\t550\t31\t550\t0\t0\t0.1\t\n'
                '620\t1200\t4\t5\tphase-weaver\tphase-fabric\t4\t4.3\t5\t5\t540\t0\t0\t0\t0\t0\tsand=30,thorium=40\n'
                '1201\t1230\t1\t2\tmechanical-drill\tcoal\t1\t0.2\t1\t3\t30\t0\t0\t0\t0\t0\t\n'
            )
            rows = stats(read_windows(path, 600, 1200), grouped=True)
            coal = rows['mechanical-drill', 'coal', '*']
            self.assertEqual((coal['made'], coal['expected'], coal['full']), (6, 7, 181))
            self.assertAlmostEqual(coal['blocked'], 0.75)
            phase = rows['phase-weaver', 'phase-fabric', '*']
            self.assertEqual((phase['miss-sand'], phase['miss-thorium']), (30, 40))
            dry = stats(read_windows(path))['mechanical-drill', 'coal', '1,2']
            self.assertEqual((dry['ticks'], dry['made'], dry['expected']), (1168, 4, 5))

    def test_separate_stocked_and_empty_core_losses(self):
        with TemporaryDirectory() as folder:
            path = Path(folder, 'efficiency.tsv')
            path.write_text(
                'first\tlast\tx\ty\tblock\titem\tmade\twork\tcapacity\twetCapacity\tactive\tfull\twater\tgridLoss\tliquidLoss\tfullCapacity\tshortage\temptyCoreCapacity\tdry\tstocked\n'
                '1\t600\t1\t2\tlaser-drill\tsand\t3\t3.5\t4\t10\t300\t300\t200\t40\t0\t2\t\t0.4\t60\t\n'
                '1\t600\t3\t4\tphase-weaver\tphase-fabric\t5\t5.1\t6\t6\t510\t0\t0\t0\t0\t0\tsand=90\t0\t0\tsand=30\n'
            )
            rows = stats(read_windows(path))
            drill = rows['laser-drill', 'sand', '1,2']
            self.assertEqual((drill['blocked'], drill['emptyBlocked'], drill['dry']), (5, 1, 60))
            phase = rows['phase-weaver', 'phase-fabric', '3,4']
            self.assertEqual((phase['miss-sand'], phase['stock-sand']), (90, 30))

    def test_inventory_minimum_includes_same_tick_debits_and_cross_window_cooldown(self):
        from efficiency import inventory_windows
        with TemporaryDirectory() as folder:
            Path(folder, 'events.tsv').write_text(
                'tick\taction\n15\tcopper+35\n45\tlead+23\n105\tlead+70\n120\t\n'
            )
            Path(folder, 'ledger.tsv').write_text(
                'tick\tevent\tname\tamount\n0\tinitial\tcopper\t60\n'
                '8\tout\tcopper\t20\n8\tin\tcopper\t35\n12\tdiscard\tcopper\t1\n'
                '25\tin\tlead\t15\n60\tout\tlead\t3\n65\tin\tcopper\t30\n'
            )
            rows = list(inventory_windows(folder, width=60))
            self.assertEqual([(t, q['copper'], q['lead'], used, free) for t, q, used, free in rows],
                             [(0, 40, 0, 2, 0), (60, 75, 12, 1, 1)])
            self.assertEqual(list(inventory_windows(folder, start=60, width=60)), rows[1:])

    def test_dock_includes_packets_at_the_same_tick(self):
        from efficiency import dock_samples
        with TemporaryDirectory() as folder:
            Path(folder, 'events.tsv').write_text(
                'tick\tkind\tstep\n1\tfinish\tsoutheast-t4\n2\tdock-ready\twait\n4\tsei\twait\n'
            )
            Path(folder, 'dock.tsv').write_text(
                'tick\tbuildTi\tends\tinFlight\tfeed\tmixerTi\n'
                '1\t0\t0\t0\t0\t0\n2\t360\t40\t0\t7\t38\n'
                '3\t360\t40\t28\t7\t41\n4\t360\t0\t28\t7\t48\n'
            )
            rows = list(dock_samples(folder))
            self.assertEqual([(k, r['tick'], r['held'], r['total']) for k, r in rows],
                             [('T4', 1, 0, 0), ('loaded', 2, 85, 445),
                              ('Sei1', 4, 83, 443), ('peak', 3, 116, 476)])
            self.assertEqual(list(dock_samples(folder, 4)), [])
            self.assertEqual(list(dock_samples(folder, 1, 2))[-1][1]['total'], 445)
