"""Search late Fish SW builder waypoints on a paired single-separator --audit trace."""
import argparse
import csv
import json
import math
from pathlib import Path

import numpy as np

ITEMS = ('phase-fabric', 'thorium', 'lead', 'titanium', 'silicon', 'plastanium')
T4 = 'southeast-t4'


def rows(path):
    with path.open() as f:
        yield from csv.DictReader(f, delimiter='\t')


def material_limit(path, start, finish):
    """Earliest completion with the same incoming stream and measured per-tick payments."""
    incoming = np.zeros((len(ITEMS), finish + 1), dtype=int)
    outgoing = np.zeros_like(incoming)
    for r in rows(path / 'ledger.tsv'):
        t = int(r['tick'])
        if t > finish:
            break
        if r['name'] in ITEMS and r['event'] in ('initial', 'in', 'out'):
            target = outgoing if r['event'] == 'out' else incoming
            target[ITEMS.index(r['name']), t] += int(r['amount'])
    # Every cumulative payment must be funded at its new tick. All pre-T4
    # purchases remain in the bill. Concurrent factory draws move with T4.
    limits = {}
    for name, supply, cost in zip(ITEMS, incoming, outgoing):
        ready = np.searchsorted(supply.cumsum(), cost.cumsum()[start:])
        limits[name] = int(max(ready - np.arange(len(ready)))) + finish - start
    return limits


def flight(distance, speed):
    """Gamma in tile units. Return distance remaining at each movement tick."""
    v = 0.
    remaining = [distance]
    while distance > .75 or v > .05 / 8:
        moving = distance > .75
        target = min(speed, .1 * distance) if moving else 0.
        change = .11 * (target if moving else speed)
        v += max(-change, min(change, target - v))
        distance -= v
        remaining.append(distance)
        v *= .95
    return np.array(remaining)


def anchors(lo, hi, targets):
    # BuilderComp checks the plan center during selection and the anchor
    # tile during construction. Leave room for the .75-tile arrival radius.
    return [(x, y) for x in range(lo[0], hi[0] + 1) for y in range(lo[1], hi[1] + 1)
            if all(math.dist((x, y), p) <= 27.5 - .75 for p in targets)]


def fit_speed(steps, ticks):
    """Fit the effective flight speed on the movement-limited pump step."""
    def point(name):
        p = next(r['approach'] for r in steps if r['id'] == name)
        return p['x'], p['y']

    distance = math.dist(point('retire-mono'), point('s056-420'))
    if not distance:
        raise ValueError('Fit on the route before changing the pump waypoint.')
    speeds = (percent * .01 * 3.55 / 8 for percent in range(1, 101))
    return min(speeds, key=lambda v: abs(len(flight(distance, v)) - ticks))


def candidates(times, ends, pump_end, speed):
    # Keep the pump swap and sorters in range from the Mono recycling stop.
    # Fly west while building titanium. The thermal and both salvage transfers
    # must be reachable from the next stop.
    east = anchors((46, 39), (58, 49), [(69, 64), (69, 67), (69.5, 67.5),
                                       (59, 23), (61, 23), (70, 29), (70, 33)])
    west = anchors((36, 30), (49, 43), [(22, 44), (22, 36), (25, 15), (25.5, 15.5),
                                       (23, 46), (28, 23), (33, 28), (28, 28)])
    north = 'titanium-north'
    duration = ends[north] - times[north] + 1
    wait = ends['s056-420'] - pump_end
    for a in east:
        for b in west:
            distance = math.dist(a, b)
            left = flight(distance, speed)
            x, y = np.array(b)[:, None] + np.subtract(a, b)[:, None] * (left / distance)
            # The first reachable drill can start before arrival. Actual order
            # among the drills depends on range and the Poly assisting the player.
            ready = next(i for i, (u, v) in enumerate(zip(x, y))
                         if min(math.hypot(u - 25, v - y0) for y0 in (42, 44)) <= 27.5)
            ticks = max(len(left), duration + ready)
            advance = wait + duration - ticks
            yield advance, ready, distance, a, b


def search(path, output):
    events = list(rows(path / 'events.tsv'))
    times = {r['step']: int(r['tick']) for r in events if r['kind'] == 'start'}
    ends = {r['step']: int(r['tick']) for r in events if r['kind'] == 'finish'}
    pump = next(int(r['tick']) for r in rows(path / 'ledger.tsv') if r['event'] == 'built'
                and r['name'] == 'mechanical-pump' and r['x'] == '59' and r['y'] == '23')
    limits = material_limit(path, times[T4], ends[T4])
    floor = max(limits.values())
    steps = json.loads((path / 'route.json').read_text())
    speed = fit_speed(steps, ends['s056-420'] - times['s056-420'] + 1)
    cases = list(candidates(times, ends, pump, speed))
    # Break travel-time ties by first drill access and distance to the next salvage stop.
    advance, _, _, a, b = min(cases, key=lambda c: (-c[0], c[1], c[2], math.dist(c[4], (44, 37))))
    predicted = max(ends[T4] - advance, floor)
    print('Pump step idle ticks', ends['s056-420'] - pump, 'fitted speed', round(speed, 3), 'tiles/tick')
    print('Material floors', limits)
    print(len(cases), 'pairs. Selected', a, b, 'advance', advance, 'projected T4', predicted)
    # Compare against the measured reserve around the dock handoff. Charge
    # the earlier T4 load at full boosted speed, ignoring earlier generation.
    low = min(float(r['stored']) for r in rows(path / 'reserve.tsv')
              if ends[T4] - 60 <= int(r['tick']) <= ends[T4] + 320)
    energy = low - 13 * 2.5 * (ends[T4] - predicted)
    print('Minimum sampled charge', round(low), 'less early T4 demand', round(energy))
    if energy <= 0:
        print('Power risk during dock handoff. Check earlier loads and the grid trace.')
    if output:
        for step in steps:
            if step['id'] in ('retire-mono', 's056-420', 's057-420', 's058-420'):
                step['approach'] = dict(x=a[0], y=a[1])
            if step['id'] in ('titanium-north', 'support'):
                step['approach'] = dict(x=b[0], y=b[1])
        output.write_text(json.dumps(steps, indent=2) + '\n')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('trace', type=Path)
    parser.add_argument('--export', type=Path)
    args = parser.parse_args()
    search(args.trace, args.export)
