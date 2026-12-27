"""Check Fish review accounting and ensure experiments leave the recorder inputs alone."""
import base64
from collections import Counter
from pathlib import Path
import sys
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch
import zlib


THEORY = Path(__file__).resolve().parents[1] / 'examples/rush-boat/theory'
with patch.object(sys, 'path', [str(THEORY), *sys.path]):
    import common
    import review
    import run


class RushBoatReviewTest(unittest.TestCase):
    def test_pack_distinct_tables_once_even_with_different_policies(self):
        def pack(argv, check):
            self.assertTrue(check)
            pairs = argv[argv.index('pack') + 1:]
            self.assertEqual(len(pairs), 4)
            for source, dest in zip(pairs[::2], pairs[1::2]):
                dest.write_bytes(b'packed ' + source.read_bytes())

        with TemporaryDirectory() as folder, patch.object(run, 'WORK', folder):
            a, b, c = (Path(folder, f'{name}.txt') for name in ('a', 'b', 'c'))
            a.write_text('one')
            b.write_text('one')
            b.with_suffix('.haul').write_text('idle step 31,28')
            c.write_text('two')
            with patch.object(run.subprocess, 'run', side_effect=pack) as invoke:
                packed = run.pack_tables([a, b, c])
            invoke.assert_called_once()
            self.assertEqual(packed, {a: b'packed one', b: b'packed one', c: b'packed two'})

    def test_generated_cases_and_baseline(self):
        src = review.SOURCE
        with TemporaryDirectory() as folder, patch.object(common, 'WORK', folder):
            for case in review.CASES:
                path = review.prepare(case)
                self.assertEqual(path.parent, Path(folder))
                table = common.R(path)
                ids = [head[0] for head, rows in table.st]
                self.assertEqual(len(ids), len(set(ids)))
                selects = set()
                for line in path.with_suffix('.haul').read_text().splitlines():
                    row = line.partition('#')[0].split()
                    if not row:
                        continue
                    if row[0] in ('idle', 'select', 'poly'):
                        self.assertIn(row[1], ids)
                        if row[0] == 'select':
                            self.assertNotIn(row[1], selects)
                            selects.add(row[1])
                    else:
                        start = ids.index(row[0]) if row[0] != '-' else 0
                        stop = ids.index(row[1]) if row[1] != '-' else len(ids)
                        self.assertLess(start, stop)
            base = review.prepare('base')
            self.assertEqual(common.R(base).st, common.R(src).st)
            self.assertEqual(base.with_suffix('.haul').read_text(), src.with_suffix('.haul').read_text())
            drain = review.prepare('drain')
            self.assertEqual(drain.read_text(), review.prepare('sort').read_text())
            self.assertEqual(drain.with_suffix('.haul').read_text().count('idle s054-396 '), 2)
            salvage = common.R(review.prepare('salvage'))
            self.assertLess(salvage.i('sell-NW'), salvage.i('s052-384'))
            self.assertIn(['blast-drill', '43', '39', '-1'], salvage.rows('stop-surge'))
            self.assertIn(['laser-drill', '36', '31', '-1'], salvage.rows('stop-surge'))
            tight = review.prepare('tight')
            self.assertEqual(tight.read_bytes(), review.prepare('swap').read_bytes())
            policy = tight.with_suffix('.haul').read_text().splitlines()
            self.assertIn('bottom-four last-press titanium 10,30,26,45 core 10 24 5 0 28,28', policy)
            self.assertIn('idle second-row 31,28', policy)
            self.assertIn('idle second-row 66,67', policy)
            self.assertIn(['blast-drill', '52', '34', '-1'], common.R(tight).rows('stop-buying-mono'))
            pump = review.prepare('pump-first')
            self.assertEqual(pump.with_suffix('.haul').read_bytes(), tight.with_suffix('.haul').read_bytes())
            shifted = common.R(pump)
            self.assertEqual(shifted.rows('press-row')[-1], ['power-node', '62', '18', '0'])
            second = shifted.rows('press-b').pop(0)
            self.assertEqual(second, ['plastanium-compressor', '47', '24', '0'])
            shifted.rows('press-row').insert(-1, second)
            self.assertEqual(shifted.st, common.R(tight).st)

    def test_separator_return_requires_both_metals_and_ignores_stationary_items(self):
        def belt(tick, x, cu, ti):
            return [str(tick), 'conveyor', str(x), '31'] + ['0'] * 10 + [str(cu), '0', str(ti)]

        rows = [belt(1, 62, 1, 1), belt(2, 62, 1, 1), belt(3, 61, 2, 0),
                belt(4, 62, 0, 1), belt(5, 62, 1, 0), belt(6, 62, 1, 1)]
        stats, _ = review.flow_stats(rows, slag_bill=(2, 1))
        self.assertEqual(stats['slag return']['covered'], 5)
        self.assertEqual(stats['slag return']['Cu'], 2)

    def test_upper_press_output_excludes_other_lines_and_cutoff_tick(self):
        def reading(tick, x, y, wrap):
            return [str(tick), 'plastanium-compressor', str(x), str(y), '0', str(wrap), '1', '1']

        rows = [reading(10, 24, 63, 1), reading(10, 47, 24, 1), reading(10, 53, 24, 1),
                reading(11, 49, 24, 1), reading(11, 51, 24, 0), reading(12, 51, 24, 1),
                reading(12, 47, 21, 0)]
        stats, _ = review.flow_stats(rows)
        report = list(review.press_summary(stats, 11))
        self.assertIn('  press 51,24 built=11 on=11 first=12', report)
        self.assertEqual(report[-2:], ['  upper press batches before preheat at 11=2',
                                      '  upper press batches before first lower press built at 12=3'])

    def test_deadlines_count_batches_per_machine_and_exclude_late_output(self):
        first = 17999 - 1480
        self.assertEqual(review.DEADLINES['phase-weaver'][0], first)
        self.assertEqual(review.DEADLINES['plastanium-compressor'][0], 17999 - 1107)
        stats = {('phase-weaver', 1, 2): Counter({('made', 0): 1, ('scale', 0): 182}),
                 ('phase-weaver', 3, 4): Counter({('scale', 0): 59, ('scale', 1): 61,
                                                   ('made', 1): 1})}
        caps = list(review.capacities(stats, 'phase-weaver'))
        self.assertEqual(caps[:2], [(first, 1, 1), (first + 300, 2, 2)])

    def test_four_generator_hookups_fit_the_core_and_the_live_route(self):
        source = base64.b64decode(review.FOUR.with_name('core-diff-four.b64').read_text().strip(), validate=True)
        self.assertEqual(source[:5], b'msch\x01')
        self.assertIn(b'core diff 4 water in', zlib.decompress(source[5:]))
        module = common.R(review.FOUR).rows('diff-ne')
        blocks = Counter(r[0] for r in module)
        self.assertEqual([blocks[k] for k in ('differential-generator', 'cryofluid-mixer', 'pyratite-mixer',
                                              'mechanical-pump', 'unloader')], [4, 2, 2, 4, 1])
        self.assertIn(['unloader', '61', '65', '0'], module)
        self.assertIn(['bridge-conduit', '53', '69', '0', '57,69'], module)

        def cells(row):
            size = common.SZ.get(row[0], 1)
            lo = (size - 1) // 2
            return {(int(row[1]) + x - lo, int(row[2]) + y - lo)
                    for x in range(size) for y in range(size)}

        occupied = set()
        for row in module:
            area = cells(row)
            self.assertFalse(area & occupied)
            self.assertTrue(all(common.T[xy].endswith(' air') for xy in area))
            if row[0] == 'mechanical-pump':
                self.assertTrue(all('water' in common.T[xy] for xy in area))
            occupied.update(area)
        for head, rows in common.R(review.SOURCE).st:
            if head[0] != 'diff-ne':
                for row in rows:
                    self.assertFalse(cells(row) & occupied, row)

    def test_generator_window_counts_missing_ticks_and_ignores_the_other_pair(self):
        def reading(tick, x):
            return [str(tick), 'differential-generator', str(x), '66', '18', '0', '1', '2.25']
        stats, _ = review.flow_stats([reading(14970, 55), reading(15000, 55), reading(15000, 33),
                                      reading(16200, 55), reading(16200, 60), reading(19020, 60)])
        self.assertEqual(stats['northeast'], {15000: 40.5, 16200: 81.0})
        self.assertEqual(stats['differential-generator'], {'count': 2, 'power': 81.0})

    def test_early_buffer_survives_until_four_generators_are_installed(self):
        with TemporaryDirectory() as folder, patch.object(common, 'WORK', folder):
            table = common.R(review.prepare('four-twin'))
            self.assertLess(table.i('diff-ne'), table.i('cash-power'))
            self.assertEqual(len(table.rows('power-buffer')), 4)
            self.assertEqual(table.rows('cash-power'), review.clear(table.rows('power-buffer')[-2:]))
            self.assertEqual(len(table.rows('sell-NW')), 26)
            self.assertLess(table.i('sell-NW'), table.i('s066-492'))
            self.assertEqual(sum(row[0] == 'pneumatic-drill' for row in table.rows('ti-lower')), 2)

    def test_trace_reaches_each_quota_once_and_counts_overlapping_starvation(self):
        kind = 'phase-weaver'
        start = review.DEADLINES[kind][0] - 59
        rows = []
        # The two sites have 120 ticks between them at update 30. Neither
        # individually has a batch until update 60. The second site runs dry.
        for i in range(65):
            for x in (20, 31):
                dry = x == 31
                rows.append([str(start + i), kind, str(x), '29', '0', str(int(i == 60 and not dry)),
                             '0' if dry else '1', '2', '1', '0', '9' if dry else '10', '3' if dry else '4'])
        with patch.dict(review.QUOTAS, {kind: (1, 2)}):
            stats, _ = review.flow_stats(rows)
        self.assertEqual(stats[kind]['continuous', 1], start + 59)
        self.assertEqual(stats[kind]['continuous', 2], start + 59)
        self.assertEqual(stats[kind]['actual', 1], start + 60)
        self.assertNotIn(('actual', 2), stats[kind])
        self.assertEqual(list(review.capacities(stats, kind))[:2],
                         [(start + 59, 0, 2), (start + 359, 1, 2)])
        site = stats[kind, 31, 29]
        self.assertEqual((site['no sand'], site['no thorium'], site['no power']), (65, 65, 0))

    def test_ledger_quota_is_gross_and_keeps_discard_separate(self):
        totals, lost = review.ledger_stats([
            ('15', 'in', 'surge-alloy', '119', '', ''),
            ('16', 'out', 'surge-alloy', '2', '', ''),
            ('17', 'in', 'surge-alloy', '2', '', ''),
            ('18', 'discard', 'lead', '6', '33', '29'),
            ('19', 'discard', 'lead', '99', '63', '29'),
            ('20', 'discard', 'coal', '4', '31', '65'),
            ('21', 'discard', 'copper', '8', '70', '40'),
            ('22', 'discard', 'copper', '7', '36', '66'),
        ])
        self.assertEqual((totals['alloy'], totals['quota']), (121, 17))
        self.assertEqual(totals['discard_se_cu'], 8)
        self.assertEqual(lost, {'lead': 6, 'coal': 4})
