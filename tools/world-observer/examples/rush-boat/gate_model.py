"""Screen Fish SW separator schedules against a paired lead-route --audit trace."""
import argparse
import csv
import json
from collections import Counter
from itertools import combinations_with_replacement
from pathlib import Path

import numpy as np

ITEMS = ('copper', 'lead', 'graphite', 'titanium', 'metaglass', 'silicon')
STEPS = ('east-smelters', 's021-192', 's022-192', 's023-204', 's024-204',
         's034-252', 'west-smelters', 'west-expansion', 's025-216', 's026-216',
         's027-216', 'slag')
END = 16000


def rows(path):
    with path.open() as data:
        yield from csv.DictReader(data, delimiter='\t')


def draws(path):
    result = []
    data = list(rows(path))
    for y in ('44', '42', '40'):
        items = [ITEMS.index(r['item']) for r in data if r['y'] == y]
        counts = np.zeros((len(items) + 1, len(ITEMS)), dtype=int)
        counts[np.arange(1, len(counts)), items] = 1
        result.append(counts.cumsum(axis=0))
    return result


def schedules():
    yield (), 0
    for n in (1, 2, 3):
        for starts in combinations_with_replacement(STEPS, n):
            for routers in range(26):
                yield starts, routers


def screening(path, lag, period):
    times = {r['step']: int(r['tick']) for r in rows(path / 'events.tsv') if r['kind'] == 'start'}
    start, ref = times[STEPS[0]], times['slag']
    options = list(schedules())
    routers = np.array([r for _, r in options])
    starts = np.array([[times[s] for s in v] + [END + 1] * (3 - len(v)) for v, _ in options])
    streams = draws(path / 'draws.tsv')
    # Up-front purchase per stage. Stage two adds a pump and five pipes.
    # Stage three upgrades the branch to a liquid router and adds two pipes.
    costs = np.array([[74, 6, 0, 25, 10, 0], [45, 0, 0, 25, 15, 0],
                      [30, 0, 4, 25, 3, 0]])
    first = np.tile(costs[0], (len(options), 1))
    first[:, 0] += routers * 2
    first[starts[:, 0] == start] += [0, 10, 0, 5, 0, 3]
    # Measured from step start to first delivery, including construction.
    delays = 748 - routers * 8 + lag
    ready = starts + delays[:, None] - np.array([0, 34, 68])
    baseline = options.index((('slag',), 0))

    def delta(tick, item):
        j = ITEMS.index(item)
        net = -(first[:, j] * (tick >= starts[:, 0]))
        for i in (1, 2):
            net -= costs[i, j] * (tick >= starts[:, i])
        if j < 4:
            for i, curve in enumerate(streams):
                k = np.maximum(0, (tick - ready[:, i]) // period + 1)
                net += curve[k, j]
        return net - net[baseline]

    rescued = np.zeros(len(options), dtype=int)
    sites = Counter()
    for row in rows(path / 'gates.tsv'):
        tick = int(row['tick'])
        if not start <= tick <= END or not 0 < float(row['progress']) < 1 or row['stuck'] == 'true':
            continue
        ok = np.ones(len(options), dtype=bool)
        for pair in row['shortages'].split(','):
            item, amount = pair.split('=')
            have, need = map(int, amount.split('/'))
            ok &= item in ITEMS and delta(tick, item) >= need - have
        if ok.any():
            sites[row['plan']] += 1
            rescued += ok

    # Test every originally successful material check. Count each affected site once.
    # Ignore the reference separator packet itself since it is being replaced.
    # An earlier first machine always supplies at least the reference draws.
    # With zero machines the maximum loss is the reference production.
    reference_output = streams[0][max(0, (END - ref - 748 - lag) // period + 1)]
    losses = np.maximum(first.max(axis=0) + costs[1:].sum(axis=0), reference_output)
    risk = np.zeros(len(options), dtype=int)
    affected = {}
    for row in rows(path / 'passes.tsv'):
        tick = int(row['tick'])
        if not start <= tick <= END or ref <= tick < times['s028-216']:
            continue
        for pair in row['margin'].split(','):
            item, amount = pair.split('=')
            if item not in ITEMS or int(amount) >= losses[ITEMS.index(item)]:
                continue
            miss = delta(tick, item) < -int(amount)
            if miss.any():
                if row['plan'] not in affected:
                    affected[row['plan']] = miss
                else:
                    affected[row['plan']] |= miss
    for mask in affected.values():
        risk += mask
    return options, risk, rescued, sites, delta


def retirement(path):
    """Integrate the single separator's measured load up to T4 completion."""
    events = list(rows(path / 'events.tsv'))
    limit = next(int(r['tick']) for r in events if r['kind'] == 'finish' and r['step'] == 'southeast-t4')
    grid = [(int(r['tick']), float(r['scale'])) for r in rows(path / 'reserve.tsv')]
    print('before\ttick\tdirect_energy_saved\tpotential_crafts_lost')
    for row in events:
        t = int(row['tick'])
        if row['kind'] == 'start' and END <= t < limit:
            # Treat each sample as the next second's time scale. Stop at the step boundary.
            work = sum(scale * max(0, min(s + 60, limit) - max(s, t)) for s, scale in grid)
            print(row['step'], t, round(1.1 * work), round(work / 35, 1), sep='\t')


def export_route(path, output, install, retire):
    """Move the existing checked single-machine packet and optionally split its salvage."""
    steps = json.loads((path / 'route.json').read_text())

    def index(name):
        return next(i for i, step in enumerate(steps) if step['id'] == name)

    packet = steps[index('slag')]
    if install != 'slag':
        steps.remove(packet)
        steps.insert(index(install), packet)
    if retire:
        target = [47, 44, 'separator']
        steps[index('stop-buying-mono')]['sites'].remove(target)
        i = index(retire)
        steps.insert(i, dict(id='stop-slag', action='clear', approach=steps[i - 1]['approach'],
                             sites=[target], timeout_ticks=packet['timeout_ticks']))
    output.write_text(json.dumps(steps, indent=2) + '\n')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('trace', type=Path)
    parser.add_argument('--lag', type=int, default=0, help='additional transport ticks')
    parser.add_argument('--period', type=int, default=35, help='effective ticks per craft')
    parser.add_argument('--export', type=Path, help='write a checked-JSON variant of the lead route')
    parser.add_argument('--install', default='s021-192', help='existing step to insert the separator before')
    parser.add_argument('--retire', default='s049-360', help='step to clear before, empty keeps original salvage')
    parser.add_argument('--retirement', action='store_true', help='compare clear times on a single-machine trace')
    args = parser.parse_args()
    if args.retirement:
        retirement(args.trace)
        return
    if args.export:
        export_route(args.trace, args.export, args.install, args.retire)
        return
    if args.period < 35:
        parser.error('the unboosted separator takes at least 35 ticks per craft')
    options, risk, rescued, sites, delta = screening(args.trace, args.lag, args.period)
    print(len(options), 'schedules. Potentially recoverable partial rotations:', dict(sites))
    print('units\tstarts\trouters\tnew_sites\trescued\tCu@12864\tGr@14099\tTi@14514')
    changes = [delta(12864, 'copper'), delta(14099, 'graphite'), delta(14514, 'titanium')]
    for n in range(4):
        ids = [i for i, (v, _) in enumerate(options) if len(v) == n]
        # Pareto frontier. For identical scores prefer fewer routers and later investment.
        best = -1
        for i in sorted(ids, key=lambda i: (risk[i], -rescued[i], options[i][1], -i)):
            if rescued[i] > best:
                best = rescued[i]
                v, r = options[i]
                print(n, ','.join(v) or '-', r, risk[i], best, *(x[i] for x in changes), sep='\t')


if __name__ == '__main__':
    main()
