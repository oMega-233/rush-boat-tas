"""Check the cheap route filters without starting the official runtime."""
from pathlib import Path
import sys
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch


THEORY = Path(__file__).resolve().parents[1] / 'examples/rush-boat/theory'
with patch.object(sys, 'path', [str(THEORY), *sys.path]):
    from screen import R, preflight, read_result, summary


class RushBoatScreenTest(unittest.TestCase):
    def check(self, body, gates=()):
        with TemporaryDirectory() as folder:
            table = Path(folder, 'test.txt')
            table.write_text(body)
            preflight(R(table), gates)

    def test_overlap_includes_non_anchor_tiles(self):
        start = '@ field build 0 0 -\nmechanical-drill 1 1 0\n'
        trail = '@ path build 0 0 -\nconveyor 2 2 0\n'
        with self.assertRaisesRegex(ValueError, 'path overlaps field'):
            self.check(start + trail)
        self.check(start + '@ sell clear 0 0 -\nmechanical-drill 1 1 -1\n' + trail)

    def test_belt_upgrade_and_step_validation(self):
        rows = '@ belt build 0 0 -\nconveyor 1 2 0\n@ upgrade build 0 0 -\ntitanium-conveyor 1 2 0\n'
        self.check(rows, ['upgrade'])
        with self.assertRaisesRegex(ValueError, 'duplicate step'):
            self.check(rows + rows)
        with self.assertRaisesRegex(ValueError, 'missing checkpoints'):
            self.check(rows, ['sell'])

    def test_screen_keeps_deadline_distinct_from_incomplete_replay(self):
        with TemporaryDirectory() as folder:
            events = Path(folder, 'events.tsv')
            rows = ('kind\ttick\tstep\taction\nfinish\t40\ta\t\n'
                    'shortage\t60\tb\tlead\nshortage\t90\tb\tlead\n')
            events.write_text(rows + 'cut\t91\tb\tc\n')
            result = read_result(events)
            self.assertEqual(result, ({'a': 40}, [], 'c', {('b', 'lead'): 2}))
            self.assertIn('missed c', summary(result))
            events.write_text(rows + 'sei\t100\tb\t\nsei\t1229\tb\t\n')
            self.assertIn('first=100 gaps=[1129]', summary(read_result(events)))
