"""Finite-stock screening model for the Fish 160.8 three-Sei opening.

Use the measured dock latency and the same lane/recipe bills for all variants.
This is a sensitivity study with divisible investments. Feasibility here does
not establish a playable route or a lower bound on all possible TAS strategies.
"""
from collections import Counter
from dataclasses import dataclass, replace
from itertools import product
import argparse
import math

import numpy as np
from scipy.optimize import linprog
from scipy.sparse import coo_matrix

from bound import BL, CR, DR
from common import R

# Remaining actual 160.8 costs for the dock and short feeders, in Gamma seconds.
EXTRA = {
    'router': (2, dict(copper=3)), 'distributor': (4.8, dict(copper=4, lead=4)),
    'junction': (1.5, dict(copper=3)), 'inverted-sorter': (2.4, dict(copper=2, lead=2)),
    'underflow-gate': (3.4, dict(copper=4, lead=2)), 'liquid-router': (7 / 3, dict(metaglass=2, graphite=4)),
    'bridge-conduit': (16 / 3, dict(metaglass=8, graphite=4)),
    'vault': (129 + 1 / 6, dict(titanium=250, thorium=125)),
    'armored-conveyor': (1.3, dict(metaglass=1, thorium=1, plastanium=1)),
    'phase-conveyor': (29 / 3, dict(lead=10, silicon=7, graphite=10, phase_fabric=5)),
    'battery': (5.5, dict(copper=5, lead=20)),
    'battery-large': (26 + 1 / 3, dict(lead=50, silicon=30, titanium=20)),
    'separator': (13 + 1 / 3, dict(copper=30, titanium=25)),
}
EXTRA['sorter'] = EXTRA['inverted-sorter']
EXTRA['overflow-gate'] = EXTRA['underflow-gate']
ITEMS = 'copper lead graphite silicon metaglass titanium thorium plastanium phase-fabric surge-alloy coal sand pyratite'.split()
FUEL = 'phase-fabric'
T4_LATENCY = 1482 / 60
CYCLE = 1129 / 60
DOCK_LOADS = 13
RECONSTRUCTION = 1108 / 60
RECIPE = dict(silicon=850, titanium=750, plastanium=650)
LOWER = dict(silicon=190, titanium=80, metaglass=75, graphite=40)


def quote(blocks):
    """Quote a multiset of actual blocks. Keep fractional work until placement."""
    cost = Counter()
    work = 0
    for name, count in blocks.items():
        if name in BL:
            block = BL[name]
            ticks, bill = block['work'] * 60, block['cost']
        else:
            ticks, bill = EXTRA[name]
        for item, amount in bill.items():
            cost[item.replace('_', '-')] += amount * count
        work += (math.ceil(ticks - 1e-4) + 0.5) / 60 * abs(count)
    return cost, work


@dataclass
class Plant:
    name: str
    cost: Counter
    work: float
    flow: dict
    lag: float
    limit: float
    zone: str
    hand: float
    earliest: float


def plants(heat=True, diff=True, hand=True):
    options = []

    def add(name, blocks, flow, *, limit, zone='', lag=3, drops=0, earliest=0):
        cost, work = quote(blocks)
        options.append(Plant(name, cost, work, flow, lag, limit, zone, drops, earliest))

    # Logistics and pump costs are per drill. The hand variant banks raw
    # material in batches and only applies while Gamma works in the north.
    for item, cap in dict(lead=34, coal=40, sand=48).items():
        rate = DR['mechanical-drill', item][0] * 4
        add('belt-' + item, {'mechanical-drill': 1, 'conveyor': 2.5}, {item: rate},
            limit=cap, lag=7, zone='north' if item == 'lead' else '')
        if hand:
            add('haul-' + item, {'mechanical-drill': 1}, {item: rate}, limit=cap,
                lag=2.5, drops=rate / 40)
    for item in ['lead', 'titanium', 'sand', 'coal', 'thorium']:
        for block, area, name in [('pneumatic-drill', 4, 'air'), ('laser-drill', 9, 'laser'),
                                  ('blast-drill', 16, 'blast')]:
            if (block, item) not in DR or block == 'laser-drill' and item not in ('thorium', 'lead'):
                continue
            rate, boost, water = DR[block, item]
            rate *= area * boost * (0.95 if area == 4 else 0.91)
            zone = dict(lead='north', sand='works', titanium='heat', thorium='works', coal='dock')[item]
            lane = 2.5 if area == 4 else 9
            belt = 'conveyor' if area == 4 and item == 'titanium' else 'titanium-conveyor'
            add(name + '-' + item, {block: 1, 'mechanical-pump': .5 if area == 4 else 1,
                'conduit': 1, 'power-node': 0 if area == 4 else .45, belt: lane},
                {item: rate, 'power': -BL[block]['power']}, lag=4, earliest=105 if name == 'blast' else 0,
                limit=(16 if item == 'titanium' else 8) if area == 4 else 5, zone=zone)
    for name, cap, zone, ports in [
        ('graphite-press', 10, '', 0), ('multi-press', 2, 'dock', 1),
        ('silicon-smelter', 26, 'smelter', 0), ('kiln', 6, 'north', 0),
        ('plastanium-compressor', 16, 'works', .1), ('phase-weaver', 6, 'works', .1),
        ('surge-smelter', 2, 'heat', 1), ('pyratite-mixer', 6, 'heat', .45)]:
        extras = {
            'plastanium-compressor': {'impulse-pump': .125, 'conduit': 3, 'liquid-router': 1.5},
            'multi-press': {'mechanical-pump': 1},
        }.get(name, {})
        raw = CR[name].copy()
        raw.pop('water', None)
        raw.pop('oil', None)
        raw['power'] = -BL[name]['power'] - (.1625 if name == 'plastanium-compressor' else 0)
        add(name, {name: 1, 'unloader': ports, 'power-node': .25, 'conveyor': 5, **extras},
            raw, limit=cap, zone=zone, lag=2.5 if ports else 4,
            earliest=142 if name == 'plastanium-compressor' else 0)
        if hand and name in ('graphite-press', 'silicon-smelter', 'kiln'):
            add('haul-' + name, {name: 1, 'power-node': .25}, raw,
                limit=6, lag=1, drops=sum(-v / 10 for k, v in raw.items() if k != 'power' and v < 0))
    add('north-press', {'plastanium-compressor': 1, 'mechanical-pump': 3, 'conduit': 10,
        'unloader': 1, 'power-node': 1}, dict(titanium=-2, plastanium=1, power=-3), limit=1, zone='north')
    if heat:
        add('crucible', {'silicon-crucible': 1, 'unloader': 1.1, 'bridge-conveyor': 6,
            'power-node': 2, 'sorter': 5}, dict(coal=-16/3, sand=-8, pyratite=-4/3,
            silicon=64/3, power=-4), limit=1, zone='heat', earliest=100)
    add('combustion', {'combustion-generator': 1, 'power-node': .12}, dict(coal=-.5, power=1), limit=16)
    add('steam', {'steam-generator': 1, 'mechanical-pump': 1, 'power-node': .4},
        dict(coal=-2/3, power=5.5), limit=4)
    add('thermal', {'thermal-generator': 1}, dict(power=5.4), limit=28, zone='heat', lag=.5)
    if diff:
        # Two independent generators share a mixer. Account for its titanium,
        # water and electricity even if the pyratite comes from the core.
        add('differential', {'differential-generator': 1, 'cryofluid-mixer': .5,
            'mechanical-pump': 1, 'unloader': .5, 'power-node': .5, 'conduit': 2},
            dict(power=17.5, pyratite=-3/11, titanium=-.25), limit=6, zone='heat', earliest=110)
    return options


@dataclass
class Scenario:
    hand: bool = True
    heat: bool = True
    diff: bool = True
    dt: float = 6
    projector: float = 195
    north: float = 208
    done: float = 100
    gamma: float = .80
    utilization: float = .94
    cooldown: int = 30
    min_diff: int = 0
    max_diff: int = 4
    max_smelters: int = 26
    max_multi: int = 2
    max_press: int = 10
    cap_air: int = 16


def free_slots(edges, t4, cooldown):
    """Align one deposit grid to T4 and reserve the entire opening dock burst."""
    if cooldown <= 0 or (DOCK_LOADS - 1) * cooldown > round(60 * (T4_LATENCY - RECONSTRUCTION)):
        raise ValueError('The first 13 dock loads do not fit the proposed cooldown')
    # Count the slots in each half-open bin. Round only to absorb float drift
    # at exact boundaries. The first dock load is at t4, the last at t4 + 6 s.
    first = np.ceil(np.round((edges - t4) * 60 / cooldown, 8)).astype(int)
    return np.diff(first) - np.diff(np.clip(first, 0, DOCK_LOADS))


def screen(release, cfg):
    """Minimize item deficits with a fixed boost and dock schedule."""
    opts = plants(cfg.heat, cfg.diff, cfg.hand)
    f = release - T4_LATENCY
    end = release - RECONSTRUCTION + 2 * CYCLE
    start = 1469 / 60  # s001-000, before the north return lanes
    if end <= start or cfg.dt <= 0 or cfg.dt > end - start:
        raise ValueError('Invalid time grid')
    n = round((end - start) / cfg.dt)
    t = np.linspace(start, end, n + 1)
    dt = t[1] - t[0]
    at = (t[1:] + t[:-1]) / 2
    use = [Counter() for _ in at]
    power = np.zeros(n)
    work = np.zeros(n)
    drops = np.zeros(n)
    slots = free_slots(t, f, cfg.cooldown)
    ref = R('record')

    def spend(cost, a, b, seconds=0, visits=0):
        weights = np.maximum(0, np.minimum(t[1:], b) - np.maximum(t[:-1], a)) / (b - a)
        for i in np.flatnonzero(weights):
            for k, v in cost.items():
                use[i][k] += v * weights[i]
        work[:] += seconds * weights
        if visits:
            # Flexible service trips can use the rest of their supply window.
            # No boost top-up can take a slot from the fixed dock burst.
            free = weights * slots
            if not free.any():
                raise ValueError('No available deposits in a fixed supply window')
            drops[:] += visits * free / free.sum()

    def job(blocks, a, b, mul=1):
        cost, seconds = quote(blocks)
        spend({k: v * mul for k, v in cost.items()}, a, b, seconds * abs(mul))

    def packet(ids, a, b, mul=1):
        job(Counter(q[0] for step in ids.split() for q in ref.rows(step)), a, b, mul)

    # North drill capacity is charged against the same deposit budget as ores
    # and plant inputs. At departure restore the record's automatic lanes.
    if cfg.hand:
        job({'mechanical-drill': 13}, start, start + 6)
        packet('s002-012 s003-024', cfg.done - 5, cfg.done)
        job({'mechanical-drill': 13}, cfg.done - 5, cfg.done, -1)
        drops[at < cfg.done] += dt * 17.72 / 36
    else:
        packet('s002-012 s003-024', start, start + 6)
    job({'mechanical-drill': 1}, cfg.done, cfg.done + 4)
    job({'power-node-large': 4, 'battery': 3, 'battery-large': 1, 'power-node': 10,
         'bridge-conveyor': 12, 'underflow-gate': 18}, 84, cfg.projector + 15)
    dates = [cfg.projector, cfg.projector + 5, cfg.north]
    if not cfg.heat:
        dates.append(cfg.projector + 40)
    for date in dates:
        job({'overdrive-projector': 1}, date - 3, date)
        spend({FUEL: 10}, date, date + 10, visits=1)
        spend({FUEL: .15 * (end - date - 10)}, date + 10, end,
              visits=(end - date - 10) / 40)
        power[at >= date] += 3.5
    job({'overdrive-dome': 1}, f - 34, f - 30)
    spend({'silicon': 20, FUEL: 20}, f - 30, end, visits=2)
    packet('mono-poly', f - 58, f - 51)
    spend({'silicon': 210, 'graphite': 120, 'lead': 45}, f - 51, f - 24, visits=8)
    packet('mono-poly', f - 22, f - 18, -1)
    # A single refund for the east drills and belts.
    packet('s000-000', f - 50, f - 45, -1)
    packet('s051-372 s052-384 s054-396 s059-432', f - 44, f - 31)
    packet('s055-408 s058-420 dock-parallel-feeds', f - 31, f - 17)
    # Three payloads plus one extra lower-tier recipe in the input buffers.
    spend(LOWER, f - 28, f - 14)
    for j in range(3):
        a = f - 14 + j * CYCLE
        spend(LOWER, a, a + 12)
    job({'exponential-reconstructor': 1}, f - 16.25, f)
    packet('late-water s063-456 s062-444 late-cryo', f, f + 8)
    spend({'titanium': (end - f) * 6.25}, f, end)
    spend({'phase-fabric': 15, 'graphite': 60, 'silicon': 67, 'lead': 30},
          f + 8, f + 22)
    for j in range(3):
        a = end - (2 - j) * CYCLE
        spend(RECIPE, f if j == 0 else a - CYCLE, a)

    power[(at >= f - 51) & (at < f - 20)] += 5
    power[at >= f - 30] += 32
    power[at >= f + 5] += 46
    # Work time in Gamma-seconds for one Gamma and later the three helpers.
    available = cfg.gamma * dt + sum((at >= f - lag) * .36 * dt for lag in (36, 29, 21))
    # Uninterrupted T4 work has no travel or small-plan overhead.
    available += (2.2 - cfg.gamma - 1.08) * np.maximum(0, np.minimum(t[1:], f) - np.maximum(t[:-1], f - 16.25))
    supply = np.where(at < f - 48, 16.5, 0.) + np.where(
        at < cfg.done, np.where(at < 34, 13.8, 17.7 if cfg.hand else 14.4), 14.7)
    supply *= dt
    initial = dict(copper=6, lead=550, graphite=35, silicon=185, metaglass=28)
    # Cost a shortage at an approximate late production rate. Minimize this
    # penalty first, then favor smaller investment and fewer hand deliveries.
    prices = dict(zip(ITEMS, [35, 50, 9, 45, 8, 55, 30, 18, 7, 3, 15, 25, 3]))
    obj, bounds, rows, cols, data, rhs = [], [], [], [], [], []

    def var(price=0., top=None):
        obj.append(price)
        bounds.append((0, top))
        return len(obj) - 1

    def le(row, limit):
        for j, v in row.items():
            if v:
                rows.append(len(rhs))
                cols.append(j)
                data.append(v)
        rhs.append(limit)

    # Triangular lag kernels allow partial production in an activation bin.
    def boost(p, i):
        if p.zone in ('works', 'dock') and at[i] >= f - 29:
            return 2.5
        date = {'smelter': 1000 if cfg.heat else cfg.projector + 40, 'heat': cfg.projector, 'works': cfg.projector + 5, 'north': cfg.north}.get(p.zone)
        if date is not None and at[i] >= date + 2:
            return 2.25 if at[i] >= cfg.projector + 12 else 1.5
        return 1.

    buy, run = {}, {}
    for p in opts:
        buy[p.name] = [var(.0002 * p.work, 0 if at[i] < p.earliest else None) for i in range(n)]
        run[p.name] = [var(.0000001, 0 if p.hand and at[i] > cfg.done else None) for i in range(n)]
        limit = {'differential': cfg.max_diff, 'silicon-smelter': cfg.max_smelters, 'multi-press': cfg.max_multi,
                 'graphite-press': cfg.max_press, 'air-titanium': cfg.cap_air}.get(p.name, p.limit)
        le({j: 1 for j in buy[p.name]}, limit)
        if p.name == 'north-press' and cfg.heat:
            le({j: -1 for j in buy[p.name]}, -1)
        if p.name == 'differential' and cfg.min_diff:
            le({j: -1 for j in buy[p.name]}, -cfg.min_diff)
        for i in range(n):
            cap = {run[p.name][i]: 1}
            for k in range(i):
                live = min(1, max(0, (t[i + 1] - t[k + 1] - p.lag) / dt))
                cap[buy[p.name][k]] = -live * cfg.utilization * boost(p, i)
            le(cap, 0)

    if cfg.heat:
        le({j: -1 for j in buy['crucible']}, -1)
    # Only the opening drills use ordinary belts before any titanium arrives.
    # Limit overlapping east/west drill capacity to the available deposits.
    for item, tiles in dict(lead=348, titanium=480, thorium=240, coal=720, sand=1392).items():
        footprint = {'air': 4, 'belt': 4, 'blast': 16, 'laser': 9}
        le({j: footprint[p.name.split('-')[0]] for p in opts if p.name.endswith('-' + item)
            and not p.hand for j in buy[p.name]}, tiles * .85)
    stock = {k: [var() for _ in at] for k in ITEMS}
    bat = [var(top=0 if ti < 69 else 200 if ti < 120 else 960) for ti in at]
    gaps = {k: [var(1 / prices[k], 0 if ti < cfg.projector - 4 else None) for ti in at] for k in ITEMS}
    mine = {k: [var(top=6.66 * dt if 30 < ti < 160 else 0) for ti in at] for k in ['lead', 'copper']}
    electric = [var(1 / 200, 0 if ti < cfg.projector - 4 else None) for ti in at]
    over = [var(1, 0 if ti < cfg.projector - 4 else None) for ti in at]
    for i in range(n):
        construction = {buy[p.name][i]: p.work for p in opts}
        construction.update({mine[k][i]: 1 / 6.67 for k in mine})
        construction[over[i]] = -1
        le(construction, available[i] - work[i])
        le({run[p.name][i]: p.hand * dt for p in opts}, slots[i] - drops[i])
        for k in ITEMS + ['power']:
            inv = bat if k == 'power' else stock[k]
            row = {inv[i]: 1}
            if i:
                row[inv[i - 1]] = -1
            if k == 'power':
                row[electric[i]] = -1
                bal = -power[i] * dt
            else:
                row[gaps[k][i]] = -1
                if k in mine:
                    row[mine[k][i]] = -1
                bal = -use[i][k] + (initial.get(k, 0) if i == 0 else 0)
                if k == 'copper':
                    bal += supply[i]
            for p in opts:
                row[buy[p.name][i]] = p.cost[k]
                row[run[p.name][i]] = -dt * p.flow.get(k, 0)
                # Recover the temporary unconnected bank at departure.
                if p.hand and t[i] < cfg.done <= t[i + 1]:
                    for j in range(i):
                        row[buy[p.name][j]] = -p.cost[k]
            le(row, bal)
    mat = coo_matrix((data, (rows, cols)), shape=(len(rhs), len(obj))).tocsr()
    result = linprog(obj, A_ub=mat, b_ub=rhs, bounds=bounds, method='highs-ipm')
    if not result.success:
        raise ValueError(result.message)
    gaps.update(energy=electric, work=over)
    costs = {k: result.x[idx].sum() for k, idx in gaps.items()}
    deficit = sum(costs[k] / prices[k] for k in ITEMS) + costs['energy'] / 200 + costs['work']
    return dict(score=deficit, gaps=costs, t=t[1:],
                build={k: result.x[idx].cumsum() for k, idx in buy.items()},
                activity={k: result.x[idx] for k, idx in run.items()})


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('--release', type=float, default=330)
    ap.add_argument('--show', action='store_true')
    ap.add_argument('--matrix', action='store_true',
                    help='compare all eight combinations of early hauling, hot crucible and differential power')
    for name, f in Scenario.__dataclass_fields__.items():
        ap.add_argument('--' + name.replace('_', '-'), default=f.default,
                        type=int if isinstance(f.default, bool) else type(f.default),
                        choices=(0, 1) if isinstance(f.default, bool) else None)
    args = vars(ap.parse_args())
    release, show = args.pop('release'), args.pop('show')
    matrix = args.pop('matrix')
    cfg = Scenario(**args)
    if matrix:
        print('hand heat diff weighted_deficit')
        for hand, heat, diff in product((0, 1), repeat=3):
            res = screen(release, replace(cfg, hand=hand, heat=heat, diff=diff))
            print(f'{hand:4} {heat:4} {diff:4} {res["score"]:16.3f}', flush=True)
        return
    res = screen(release, cfg)
    print('Weighted deficit', round(res['score'], 3), {k: round(float(v), 2)
                                                      for k, v in res['gaps'].items() if v > 1e-4})
    if show:
        step = max(1, int(18 / args['dt']))
        for k, data in dict(seconds=res['t'], **res['build']).items():
            if data[-1] > .02:
                print(f'{k:22}', *(f'{x:5.1f}' for x in data[::step]))


if __name__ == '__main__':
    main()
