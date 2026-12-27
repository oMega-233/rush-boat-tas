"""Reproduce the Fish opening review without overwriting hand-relay or any of its replays."""
import argparse
import base64
import csv
import json
from bisect import bisect_left
from collections import Counter, defaultdict
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

from common import HERE, R, WORK, replay
from qualify import DELIVERIES, check_events
from run import pack_tables, replay_one


SOURCE = Path(HERE, 'routes', 'hand-relay.txt')
FOUR = SOURCE.with_name('diff-ne-four.txt')
REINVEST = ('four-twin', 'four-laser', 'four-light', 'four-stock', 'four-balance')
FOUR_CASES = ('four-ne', 'four-cut', 'four-empty', 'four-clear', 'four-retire', *REINVEST)
# Insertion point and installed copper/titanium bill, including the return line.
SEPARATORS = {'sep-pre': ('crucible', (72, 30)), 'sep-mid': ('second-laser', (72, 30)),
              'sep-late': ('ne-node', (74, 25))}
CASES = ('base', 'fuel', 'direct', 'fire', 'cu36', 'cu47', 'cu48', 'packed', 'stagger',
         'skip', 'coal12', 'coal20', 'sand', 'water', 'early', 'relay', 'relay+water',
         'priority', 'rt1', 'rt2', 'thin', 'heat', 'sort', 'drain', 'early-stop',
         'late-stop', 'stop-only', 'starter-stop', 'refund', 'salvage', 'tap', 'keep-blast', 'reserve',
         'cold', 'fabric', 'recycle', 'swap', 'double', 'swap+fabric', 'tight', 'pump-first',
         *FOUR_CASES, *SEPARATORS)
PRESS_COLUMNS = (47, 49, 51, 53)
SURGE = {(33, 29), (65, 69)}
STARTERS = {(31, 62), (31, 65)}
BILL = ('copper', 'lead', 'titanium', 'silicon')
# Use seed 11's observed downstream times for every comparison.
TARGETS = (300, 305, 310, 315, 320, 324, 328)
WINDOWS = {'phase-weaver': (120, 1480), 'plastanium-compressor': (60, 1107)}
DEADLINES = {key: [t * 60 - 1 - latency for t in TARGETS] for key, (_, latency) in WINDOWS.items()}
# Compare a minimum hardware bill with the full opening (including estimated phase fuel).
QUOTAS = {'phase-weaver': (610, 700), 'plastanium-compressor': (1100, 1306)}


def drills(sites):
    return [['mechanical-drill', str(x), str(y), '0'] for x, y in sites]


def clear(rows):
    return [row[:3] + ['-1'] for row in rows]


def export_four():
    """Write the original and Fish-specific schematics without launching a game."""
    step, = json.loads(pack_tables([FOUR])[FOUR])
    original = FOUR.with_name('core-diff-four.b64').read_text().strip()
    for name, text in (('core-diff-four-original', original), ('diff-ne-four', step['schematic'])):
        data = base64.b64decode(text, validate=True)
        if not data.startswith(b'msch'):
            raise ValueError(f'Invalid schematic {name}')
        path = Path(WORK, name + '.msch')
        path.write_bytes(data)
        print(path)
    print(f"Center at ({step['x']},{step['y']}). Unloader at (61,65).")
    print(step['schematic'])


def four_ne(route, lines, name):
    """Replace the northeastern pair only. Keep the original southwestern pair."""
    route.rows('diff-ne')[:] = R(FOUR).rows('diff-ne')
    route.drop('heat-next').drop('standby')
    lines[lines.index('poly standby 56,43')] = 'poly retire-ne-coal 56,43'
    if name == 'four-cut':
        route.rows('power-buffer').pop()
    if name in ('four-ne', 'four-cut'):
        return
    # The first 30 ticks of refunds can already bring copper up to 230.
    pickup = 330 if name in ('four-stock', 'four-balance') else 270
    lines.append(f's050-360 diff-ne copper 66,34,81,45 core {pickup} 12 9 0 64,28')
    if name == 'four-empty':
        return
    count, next_step = (30, 's064-468') if name == 'four-balance' else (26, 's066-492')
    route.rows('sell-NW')[:] = clear(route.rows('north')[:count])
    route.move('sell-NW', next_step)
    lines[lines.index('select s052-384 64,28')] = f'select {next_step} 64,28'
    rule = 's066-492 sell-NW copper 33,65,45,81 core 30 12 12 0 28,64'
    lines[lines.index(rule)] = rule.replace('sell-NW', 's052-384')
    refund = clear(route.rows('power-buffer')[-2:])
    if name == 'four-retire':
        route.rows('sell-th').extend(refund)
    if name not in REINVEST:
        return
    route.ins('more-east', 'cash-power', 28, 28, refund, 'clear')
    lines[lines.index('select more-east 28,28')] = 'select cash-power 28,28'
    for pos in ('31,28', '66,67'):
        lines[lines.index(f'idle second-row {pos}')] = f'idle s066-492 {pos}'
    # The western end of the titanium bank can join the existing two returns.
    feed = [['titanium-conveyor', str(x), '29', '0'] for x in (16, 15, 14)]
    feed.append(['mechanical-pump', '13', '29', '0'])
    if name in ('four-twin', 'four-stock', 'four-balance'):
        feed.extend([['pneumatic-drill', '13', '30', '0'], ['mechanical-pump', '12', '29', '0'],
                     ['pneumatic-drill', '11', '30', '0'], ['conveyor', '11', '29', '3']])
        feed.extend(['conveyor', str(x), '28', '0'] for x in range(11, 17))
    else:
        feed.append(['laser-drill', '13', '31', '0'])
    route.rows('ti-lower')[:0] = feed
    if name == 'four-light':
        del route.rows('bottom-thermal')[3:]
    if name == 'four-balance':
        lines.append('ti-boost cash-th copper 33,65,45,81 core 2 12 8 0 28,64')


def prepare(label):
    """Each comparison starts from the same construction and haul policies."""
    route = R(SOURCE)
    lines = SOURCE.with_suffix('.haul').read_text().splitlines()
    name = 'tight' if label in FOUR_CASES or label in SEPARATORS or label == 'pump-first' else label
    case = name
    if case in ('cold', 'fabric', 'recycle', 'swap', 'double', 'swap+fabric', 'tight'):
        case = 'reserve'
    if case == 'base':
        pass
    elif case == 'fire':
        lines.append('crucible central-sand coal core 25,21 0 12 6 0 28,28')
    elif case == 'fuel':
        lines.append('starter-Si lead-beds-2 coal 11,66,26,81 core 1 12 3.5 0')
    elif case == 'direct':
        lines.extend(f'starter-Si lead-beds-2 coal 11,66,26,81 31,{y} 0 5 3.5 0' for y in (62, 65))
    elif case in ('cu36', 'cu47', 'cu48', 'packed', 'stagger'):
        bank = route.rows('north')
        grid = drills((x, y) for y in range(66, 82, 2) for x in range(34, 46, 2))
        if case == 'cu36':
            del bank[36:]
        elif case in ('packed', 'stagger'):
            bank[:] = grid[1:40]
            if case == 'stagger':
                route.rows('lead-beds-2').extend(grid[40:])
        else:
            bank[:] = grid[48 - int(case[2:]):]
        route.rows('sell-NW')[:] = clear(bank[:19])
    elif case == 'skip':
        route.drop('ne-coal2').drop('retire-ne-coal')
        lines.remove('select retire-ne-coal 64,28')
    elif case in ('coal12', 'coal20'):
        # Clear the new bank from the nearer core. The original retirement point
        # is too far from the northernmost drills.
        bank = drills((x, y) for y in (53, 51, 49, 47) for x in range(61, 46, -2)
                      if not (y == 53 and x < 57 or y == 49 and x == 57))[:int(case[4:])]
        route.rows('ne-coal2')[:] = bank
        route.rows('retire-ne-coal')[:] = clear(bank)
        route.at('retire-ne-coal', 64, 64)
        lines[lines.index('select retire-ne-coal 64,28')] = 'select retire-ne-coal 64,64'
    elif case == 'sand':
        route.rows('ne-sand2')[:] = drills((x, y) for y in (61, 59, 57, 55) for x in (71, 73, 75, 77))
        lines.append('ne-sand2 - sand 71,55,78,62 core 450 48 2.3 0 64,64')
    elif case == 'early':
        route.move('ne-sand2', 'store-grid')
        lines[lines.index('select ne-sand2 64,64')] = 'select ne-coal 64,64'
    elif case in ('water', 'relay', 'relay+water'):
        if 'relay' in case:
            # Reuse the surge unloader. Move the temporary power node one tile.
            for step in ('phase-zero', 'retire-test'):
                node, = (r for r in route.rows(step) if r[0] == 'power-node')
                node[1] = '32'
            route.rows('s043-312').extend(route.take('surge1', lambda r: r[0] == 'unloader'))
        if 'water' in case:
            for x in (35, 39, 43):
                route.rows('boost-lead').extend([['mechanical-pump', str(x), '63', '0'],
                                                ['conduit', str(x + 1), '63', '3']])
    elif case == 'priority':
        for i, line in enumerate(lines):
            if line.startswith('phase-zero retire-test sand ') and '31,29' in line:
                fields = line.split()
                fields[7] = '3.4'
                lines[i] = ' '.join(fields)
    elif case in ('rt1', 'rt2'):
        for step in (['auto-ti'] if case == 'rt1' else ['ti-4', 'ti-5', 's048-360']):
            for row in route.rows(step):
                if row[0] == 'conveyor':
                    row[0] = 'router'
    elif case in ('thin', 'heat'):
        route.rows('power-buffer').pop()
        if case == 'heat':
            route.rows('heat-next').pop()
    elif case == 'starter-stop':
        lines.append('idle lead-beds-3 31,64')
    elif case in ('sort', 'drain', 'early-stop', 'late-stop', 'stop-only', 'refund', 'salvage', 'tap', 'reserve'):
        if case != 'stop-only':
            belt, = (r for r in route.rows('surge1') if r[:3] == ['conveyor', '31', '29'])
            belt[0] = 'inverted-sorter'
        if case != 'sort':
            step = {'early-stop': 'sell-NW', 'drain': 's054-396', 'late-stop': 'preload-row',
                    'stop-only': 'southeast-dome'}.get(case, 'second-row')
            lines.extend(f'idle {step} {pos}' for pos in ('31,28', '66,67'))
    elif case != 'keep-blast':
        raise ValueError(case)
    if case in ('refund', 'salvage', 'tap', 'reserve'):
        route.move('sell-NW', 's052-384')
        lines[lines.index('select s054-396 64,28')] = 'select s052-384 64,28'
    if case in ('keep-blast', 'salvage', 'tap', 'reserve'):
        # Defer the drill refund and collect thorium during the dome build.
        sites = {('43', '39'), ('46', '40')}
        if case in ('salvage', 'reserve'):
            sites.update({('35', '29'), ('36', '31')})
        late = route.take('sell-th', lambda r: tuple(r[1:3]) in sites)
        route.rows('stop-surge')[:0] = late
        if case == 'tap':
            lines.append('standby stop-surge thorium 30,30,45,45 core 1800 14 2.0 0 28,28')
    if case == 'reserve':
        # Only interrupt regular hauling when the last Ti blast drill risks stalling.
        lines.append('s066-492 sell-NW copper 33,65,45,81 core 30 12 12 0 28,64')
    if name == 'cold':
        lines.append('late-cryo return-east-ore titanium 10,30,26,45 core 75 24 4.5 0 28,28')
    if name == 'recycle':
        old = 'phase-zero s061-444 phase-fabric core 48,28 4 1 3.5 0 64,28'
        lines[lines.index(old)] = old.replace('s061-444', 'stop-surge')
    if name in ('fabric', 'recycle', 'swap+fabric'):
        lines.append('stop-surge s061-444 phase-fabric 48,28 59,28 0 10 6 0 64,28')
    if name in ('swap', 'double', 'swap+fabric', 'tight'):
        # Get a Ti refund before building the mixers without adding demolition work.
        sites = {'52', '39'} if name == 'double' else {'52'}
        drills_to_sell = route.take('upgrade-plastics-return',
                                    lambda r: r[0] == 'blast-drill' and r[1] in sites)
        mills = route.rows('stop-buying-mono')
        route.rows('return-east-ore')[:0] = mills[-len(sites):]
        mills[-len(sites):] = drills_to_sell
    if name == 'tight':
        lines.append('bottom-four last-press titanium 10,30,26,45 core 10 24 5 0 28,28')
    if label == 'pump-first':
        # The node must finish before the second compressor enters the build queue.
        second, = route.take('press-row', lambda r: r[:3] == ['plastanium-compressor', '47', '24'])
        route.rows('press-b').insert(0, second)
    if label in FOUR_CASES:
        four_ne(route, lines, label)
    if label in SEPARATORS:
        # Route the old slag return above the Poly factory. Early starts need their own node.
        step, _ = SEPARATORS[label]
        rows = ['separator 47 44 0', 'mechanical-pump 46 45 0']
        rows.extend(f'conveyor {x} 44 0' for x in range(49, 61))
        rows.extend(f'conveyor 61 {y} 3' for y in range(44, 31, -1))
        rows.extend(['conveyor 61 31 0', 'conveyor 62 31 3'])
        if label == 'sep-late':
            rows.append('power-node 49 45 0 54,42;47,44')
            route.ins(step, 'slag', 64, 28, rows, mine='-')
        else:
            rows.append('power-node-large 45 42 0 35,42;47,44')
            route.ins(step, 'slag', 60, 31, rows, mine='-')
            lines.extend(['select slag 64,28', f'select {step} 28,64'])
    path = Path(route.save('review-' + label))
    path.with_suffix('.haul').write_text('\n'.join(lines) + '\n')
    return path


def ledger_stats(rows):
    """Count gross core arrivals, not net stock changes or total production."""
    totals = Counter()
    lost = Counter()
    tracked = SURGE | STARTERS
    for tick, event, item, amount, x, y in rows:
        if event == 'discard':
            site = int(x), int(y)
            if site == (48, 28) and item == 'phase-fabric':
                totals['old_phase'] += int(amount)
            if item == 'copper' and 66 <= site[0] <= 81 and 34 <= site[1] <= 45:
                totals['discard_se_cu'] += int(amount)
            if site in tracked:
                lost[item] += int(amount)
        elif event == 'in' and item in ('surge-alloy', 'copper', 'titanium'):
            tick, amount = int(tick), int(amount)
            if item == 'surge-alloy':
                totals['alloy'] += amount
                if totals['alloy'] >= 120 and not totals['quota']:
                    totals['quota'] = tick
            if item == 'copper' and 60 < tick <= 3000:
                totals['cu'] += amount
                totals['singles'] += amount == 1
            if item == 'titanium' and 5578 <= tick <= 7000:
                if not totals['firstTi']:
                    totals['firstTi'] = tick
                if tick <= 6300:
                    totals['Ti6300'] += amount
                totals['Ti7000'] += amount
    return totals, lost


def flow_stats(rows, checks=(), slag_bill=None):
    """After-update snapshots. A progress wrap is one batch, even with direct output."""
    stats = defaultdict(Counter)
    belt = Counter()
    previous = Counter()
    slag_previous = Counter()
    for row in rows:
        tick, name, x, y = row[:4]
        site = name, int(x), int(y)
        tick = int(tick)
        if name == 'exponential-reconstructor':
            if tick in checks:
                stats['dock'][tick] = (int(row[13]), int(row[16]), int(row[19]), round(float(row[4]), 1))
            continue
        if name.endswith('generator'):
            if tick == 16200:
                stats[name]['count'] += 1
                stats[name]['power'] += float(row[4]) * float(row[7])
            if name == 'differential-generator' and int(x) > 50 and 15000 <= tick <= 19000:
                stats['northeast'][tick] += float(row[4]) * float(row[7])
            continue
        if name in ('conveyor', 'titanium-conveyor', 'router'):
            if site[1:] == (31, 29):
                for item, n in zip(('Th', 'Si', 'Cu', 'Pb', 'Ti', 'Ph', 'alloy', 'Pl'),
                                   (row[11], *row[13:])):
                    belt[item] += max(0, int(n) - previous[item])
                    previous[item] = int(n)
            elif slag_bill and site[1:] == (62, 31):
                # Last belt before the core. Count positive inventory changes only.
                returned = stats['slag return']
                for item, n in zip(('Cu', 'Pb', 'Ti'), map(int, row[14:17])):
                    returned[item] += max(0, n - slag_previous[item])
                    slag_previous[item] = n
                if returned['Cu'] >= slag_bill[0] and returned['Ti'] >= slag_bill[1]:
                    returned.setdefault('covered', tick)
            continue
        if name.endswith('drill') and name != 'blast-drill':
            continue
        s = stats[site]
        s.setdefault('start', tick)
        s['end'] = tick
        s['frames'] += 1
        if float(row[6]) > 0:
            s.setdefault('on', tick)
            s['active'] += 1
        elif site == ('phase-weaver', 31, 29):
            s['no sand'] += int(row[10]) < 10
            s['no thorium'] += int(row[11]) < 4
            s['no power'] += float(row[8]) == 0
        if row[5] == '1':
            s.setdefault('first', tick)
            s['last'] = tick
            s['batches'] += 1
            if name == 'plastanium-compressor' and site[2] == 24 and site[1] in PRESS_COLUMNS:
                stats['upper press output'][tick] += 1
            if tick <= 13391:
                s['phase checkpoint'] += 1
        if name in WINDOWS:
            i = bisect_left(DEADLINES[name], tick)
            output, speed = int(row[5]), float(row[7])
            s['made', i] += output
            s['scale', i] += speed
            # A fractional batch cannot move between machines. Maintain the
            # fleet total incrementally while scanning the trace in tick order.
            period, _ = WINDOWS[name]
            before = int(s['elapsed'] / period)
            s['elapsed'] += speed
            delta = int(s['elapsed'] / period) - before
            if output or delta:
                group = stats[name]
                for mode, added in (('actual', output), ('continuous', delta)):
                    group[mode] += added
                    for quota in QUOTAS[name]:
                        if group[mode] >= quota:
                            group.setdefault((mode, quota), tick)
    return stats, +belt


def capacities(stats, kind):
    """Per-site floors prevent progress at one machine paying for another's batch."""
    group = [s for k, s in stats.items() if isinstance(k, tuple) and k[0] == kind]
    period, _ = WINDOWS[kind]
    made, scale = 0, [0.] * len(group)
    for i, deadline in enumerate(DEADLINES[kind]):
        for j, s in enumerate(group):
            made += s['made', i]
            scale[j] += s['scale', i]
        yield deadline, made, sum(int(delta / period) for delta in scale)


def press_summary(stats, preheat):
    """Compare first batches with the queue and completion of the first lower press."""
    upper, lower = ([stats.get(('plastanium-compressor', x, y), {}) for x in PRESS_COLUMNS]
                    for y in (24, 21))
    if not any(upper):
        return
    for x, site in zip(PRESS_COLUMNS, upper):
        yield (f"  press {x},24 built={site.get('start', '-')} on={site.get('on', '-')} "
               f"first={site.get('first', '-')}")
    output = stats['upper press output']
    fifth = min((s['start'] for s in lower if 'start' in s), default=None)
    for milestone, tick in (('preheat', preheat), ('first lower press built', fifth)):
        if tick is not None:
            total = sum(count for t, count in output.items() if t < tick)
            yield f'  upper press batches before {milestone} at {tick}={total}'


def flow_summary(path, releases, preheat=None, slag_bill=None):
    with path.open() as f:
        rows = csv.reader(f, delimiter='\t')
        next(rows)
        stats, belt = flow_stats(rows, {t + 20 for t in releases[:2]}, slag_bill)
    yield from press_summary(stats, preheat)
    if slag_bill:
        yield f"  (62,31) Cu/Ti={slag_bill} on final belt by {stats['slag return'].get('covered', '-')}"
    for tick, stock in stats['dock'].items():
        yield f'  dock at {tick} (+20) Si/Ti/Pl/cryo={stock}'
    yield f'  (31,29) positive belt increments {dict(belt)}'
    for kind in ('thermal-generator', 'differential-generator'):
        group = stats[kind]
        yield f"  {kind} at 16200 count={group['count']} gross={group['power']:.1f}"
    samples = stats['northeast']
    if samples:
        # Include missing samples as zero production during a late installation.
        count = len(range(15000, 19001, 30))
        full = sum(v > 161.99 for v in samples.values())
        yield (f'  NE differential gross 15000..19000 mean={sum(samples.values()) / count:.2f} '
               f'all four at 2.25x={full}/{count}')
    for site, s in stats.items():
        if not isinstance(site, tuple):
            continue
        kind, x, y = site
        if kind in ('silicon-smelter', 'silicon-crucible', 'surge-smelter', 'phase-weaver', 'blast-drill'):
            if kind == 'blast-drill' and (x, y) not in ((60, 51), (60, 56), (67, 56), (71, 60)):
                continue
            active = '' if kind == 'blast-drill' else f" active={s['active'] / s['frames']:.1%}"
            yield (f"  {kind} {x},{y} samples={s['start']}..{s['end']} on={s['on']} "
                   f"batches={s['batches']} first={s['first']} last={s['last']}{active}")
            if kind == 'phase-weaver' and x == 31:
                yield (f"    idle ticks with low sand={s['no sand']} low thorium={s['no thorium']} "
                       f"no power={s['no power']}")
    checkpoint = sum(s['phase checkpoint'] for k, s in stats.items()
                     if isinstance(k, tuple) and k[0] == 'phase-weaver')
    yield f'  all phase batches at 13391={checkpoint}'
    yield '  target  T4_tick  phase/continuous  dock_tick  plastanium/continuous'
    for target, ph, pl in zip(TARGETS, capacities(stats, 'phase-weaver'), capacities(stats, 'plastanium-compressor')):
        yield f'  {target} {ph[0]:10} {ph[1]:6}/{ph[2]:<8} {pl[0]:10} {pl[1]:9}/{pl[2]}'
    for kind, quotas in QUOTAS.items():
        _, latency = WINDOWS[kind]
        for quota in quotas:
            times = [stats[kind].get((mode, quota)) for mode in ('actual', 'continuous')]
            completion = '/'.join(str(t) if t is not None else '-' for t in times)
            release = '/'.join(str(t + latency) if t is not None else '-' for t in times)
            yield f'  {kind} {quota} actual/continuous tick={completion} plus fixed delay={release}'


def summary(case, seed, flow):
    folder = Path(replay('review-' + case, seed))
    with (folder / 'events.tsv').open() as f:
        events = list(csv.DictReader(f, delimiter='\t'))
    ok, info = check_events(events, 19800)
    with (folder / 'ledger.tsv').open() as f:
        rows = csv.reader(f, delimiter='\t')
        next(rows)
        totals, lost = ledger_stats(rows)
    with (folder / 'power.tsv').open() as f:
        readings = [(float(r['satisfaction']), int(r['battery']), int(r['tick']))
                    for r in csv.DictReader(f, delimiter='\t') if 14400 <= int(r['tick']) <= 19200]
    finish = {e['step']: e['tick'] for e in events if e['kind'] == 'finish'}
    slots = []
    for start, stop in ((3600, 7200), (9429, 13392), (13392, 16519)):
        used = sum(e['kind'] in DELIVERIES and start <= int(e['tick']) < stop for e in events)
        slots.append(f'{start}..{stop - 1}={used}/{(stop - start + 29) // 30}')
    ready = next((e['tick'] for e in events if e['kind'] == 'dock-ready'), '-')
    begin = next((e['tick'] for e in events if e['kind'] == 'start' and e['step'] == 'southeast-t4'), '-')
    steps = 'north auto-plast multi weavers-rest diff-ne s054-396 southeast-dome'.split()
    result = [f"{case} seed={seed} {info} {'PASS' if ok else 'FAIL'}",
              '  ' + ' '.join(f'{k}={finish.get(k, "-")}' for k in steps) + f' T4_start={begin} dock_ready={ready}',
              '  deposit slots ' + ' '.join(slots),
              f"  southeast copper discarded={totals['discard_se_cu']} "
              f"lowest sampled satisfaction/battery/tick 14400..19200={min(readings, default='-')}",
              f"  Cu61..3000={totals['cu']} single={totals['singles']} "
              f"Ti5578..7000 first={totals['firstTi']} by6300={totals['Ti6300']} by7000={totals['Ti7000']}",
              f"  alloy={totals['alloy']} quota={totals['quota'] or '-'} "
              f"surge discard Cu/Pb/Ti/Si={'/'.join(str(lost[k]) for k in BILL)} "
              f"starter discard coal/sand={lost['coal']}/{lost['sand']} "
              f"projector discard Ph={totals['old_phase']}"]
    if flow:
        releases = [int(e['tick']) for e in events if e['kind'] == 'sei']
        preheat = next((int(e['tick']) for e in events if e['kind'] == 'start' and e['step'] == 'preheat'), None)
        bill = SEPARATORS[case][1] if case in SEPARATORS else None
        result.extend(flow_summary(folder / 'flow.tsv', releases, preheat, bill))
    return '\n'.join(result)


def forecast():
    from haul_bound import Scenario, screen

    base = dict(max_smelters=6, projector=164, north=177, done=110)
    scenarios = {'four': Scenario(**base), 'six': Scenario(**base, max_diff=6),
                 'stretch': Scenario(max_smelters=6, projector=144, north=156, done=138,
                                     max_diff=6, utilization=.98, gamma=.92)}
    for target in reversed(TARGETS):
        for name, config in scenarios.items():
            result = screen(target, config)
            gaps = {k: round(float(v), 1) for k, v in result['gaps'].items() if v > .01}
            print(target, name, round(result['score'], 2), gaps, flush=True)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('cases', nargs='*', help=', '.join(CASES))
    parser.add_argument('--seeds', nargs='+', type=int, default=[11])
    parser.add_argument('--workers', type=int, default=3)
    parser.add_argument('--flow', action='store_true', help='collect detailed production snapshots')
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument('--read', action='store_true', help='report previous logs without running the game')
    mode.add_argument('--forecast', action='store_true', help='run only the LP sensitivity study')
    mode.add_argument('--blueprint', action='store_true', help='export the original and adapted four-generator schematics')
    args = parser.parse_args()
    if args.blueprint:
        return export_four()
    if args.forecast:
        return forecast()
    cases = list(dict.fromkeys(args.cases or ['base']))
    for case in cases:
        if case not in CASES:
            parser.error(f'Unknown case {case}')
    jobs = [(case, seed) for case in cases for seed in dict.fromkeys(args.seeds)]
    if not args.read:
        tables = {case: prepare(case) for case in cases}
        packed = pack_tables(tables.values())

    def execute(job):
        case, seed = job
        if not args.read:
            path = tables[case]
            replay_one(path, seed, 3, 405, packed=packed[path], flow=args.flow)
        return summary(case, seed, args.flow)

    with ThreadPoolExecutor(args.workers) as pool:
        for output in pool.map(execute, jobs):
            print(output, flush=True)


if __name__ == '__main__':
    main()
