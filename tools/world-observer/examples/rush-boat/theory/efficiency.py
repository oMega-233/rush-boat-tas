"""Replay a route and report drill saturation and factory downtime by site."""
import argparse
import csv
from collections import Counter, defaultdict
from pathlib import Path

from run import replay, replay_one


def read_windows(path, start=0, stop=None):
    """Only use complete sampling windows inside (start, stop]."""
    totals = defaultdict(Counter)
    with Path(path).open() as stream:
        for r in csv.DictReader(stream, delimiter='\t'):
            if int(r['first']) <= start or stop is not None and int(r['last']) > stop:
                continue
            key = (r['block'], r['item'], int(r['x']), int(r['y']))
            row = totals[key]
            row['ticks'] += int(r['last']) - int(r['first']) + 1
            for k in ('work', 'made', 'capacity', 'wetCapacity', 'active', 'full', 'water', 'gridLoss', 'liquidLoss', 'fullCapacity'):
                row[k] += float(r[k])
            if 'emptyCoreCapacity' in r:
                row['emptyCoreCapacity'] += float(r['emptyCoreCapacity'])
                row['dry'] += float(r['dry'])
            for field, prefix in [('shortage', 'miss-'), ('stocked', 'stock-')]:
                for s in filter(None, r.get(field, '').split(',')):
                    item, count = s.split('=')
                    row[prefix + item] += int(count)
    return totals


def stats(sites, grouped=False):
    # Assume pumps on every advanced drill and on mechanical sites that got water.
    result = defaultdict(Counter)
    for (block, item, x, y), v in sites.items():
        v = v.copy()
        v['sites'] = 1
        wet = block != 'mechanical-drill' or v['water'] > 0
        v['expected'] = v['wetCapacity'] if wet else v['capacity']
        # Time-scaled capacity during saturated ticks. This excludes subsequent warmup.
        if v['capacity']:
            v['blocked'] = v['fullCapacity'] * v['expected'] / v['capacity']
            if 'emptyCoreCapacity' in v:
                v['emptyBlocked'] = v['emptyCoreCapacity'] * v['expected'] / v['capacity']
        result[(block, item, '*' if grouped else f'{x},{y}')].update(v)
    return result


def report(rows, rank=False):
    print('block                  product        site    made   possible  use%    wet%  full(s) blocked   empty  dry(s) grid(s) liquid(s)  shortages(s) [with core stock]')
    order = sorted(rows)
    if rank:
        order.sort(key=lambda k: rows[k]['expected'] - rows[k]['work'], reverse=True)
    for block, item, site in order:
        v = rows[block, item, site]
        if not v['expected']:
            continue
        wet = 100*v['water']/max(1, v['active'])
        use = 100*v['work']/v['expected']
        empty = f"{v['emptyBlocked']:.1f}" if 'emptyBlocked' in v else '-'
        dry = f"{v['dry']/60:.1f}" if 'dry' in v and block.endswith('-drill') and v['expected'] != v['capacity'] else '-'
        gaps = []
        for k, t in v.most_common():
            if k.startswith('miss-') and t >= 6:
                available = v['stock-' + k[5:]]
                detail = f'[{available/60:.1f}]' if available else ''
                gaps.append(f'{k[5:]}={t/60:.1f}{detail}')
        print(f"{block:22} {item:14} {site:6} {v['made']:5.0f} {v['expected']:10.1f} {use:5.1f} "
              f"{wet:7.1f} {v['full']/60:8.1f} {v['blocked']:7.1f} {empty:>7} {dry:>7} "
              f"{v['gridLoss']/60:7.1f} {v['liquidLoss']/60:9.1f}  {' '.join(gaps)}".rstrip())


def inventory_windows(folder, start=0, stop=None, width=600):
    """Record the minimum shared stock after every debit and unused deposit times."""
    end = 0
    deposits = []
    with Path(folder, 'events.tsv').open() as stream:
        for r in csv.DictReader(stream, delimiter='\t'):
            end = int(r['tick'])
            if '+' in r['action']:
                deposits.append(end)
    # Fill each gap from the left. This keeps all existing deposits at their original ticks.
    spare = []
    for left, right in zip([-29, *deposits], [*deposits, end + 30]):
        spare.extend(range(left + 30, right - 29, 30))
    stock = Counter()
    with Path(folder, 'ledger.tsv').open() as stream:
        rows = (r for r in csv.DictReader(stream, delimiter='\t') if r['event'] in ('initial', 'in', 'out'))
        row = next(rows, None)
        for first in range(0, min(end, stop if stop is not None else end) - width + 1, width):
            minimum = stock.copy()
            while row and int(row['tick']) <= first + width:
                name = row['name']
                stock[name] += int(row['amount']) * (-1 if row['event'] == 'out' else 1)
                if row['event'] == 'initial' or stock[name] < minimum[name]:
                    minimum[name] = stock[name]
                row = next(rows, None)
            if first >= start:
                def count(ticks):
                    return sum(first < t <= first + width for t in ticks)
                yield first, minimum, count(deposits), count(spare)


def report_inventory(folder, start, stop):
    names = 'copper lead graphite metaglass silicon titanium thorium plastanium phase-fabric sand coal'.split()
    print('start deposits spare   minimum stock over the next 600 ticks')
    print(' ' * 21 + ' '.join(f'{k:>6}' for k in 'Cu Pb Gr Gl Si Ti Th PL Ph Sa Co'.split()))
    for first, stock, used, spare in inventory_windows(folder, start, stop):
        print(f'{first:5} {used:8} {spare:5} ', ' '.join(f'{stock[k]:6}' for k in names))


def dock_samples(folder, start=0, stop=None):
    """Match events to the end of their tick. Keep the actual simultaneous peak."""
    marks = defaultdict(list)
    ships = 0
    with Path(folder, 'events.tsv').open() as stream:
        for e in csv.DictReader(stream, delimiter='\t'):
            t = int(e['tick'])
            if e['kind'] == 'finish' and e['step'] == 'southeast-t4':
                marks[t].append('T4')
            elif e['kind'] == 'dock-ready':
                marks[t].append('loaded')
            elif e['kind'] == 'sei':
                ships += 1
                marks[t].append(f'Sei{ships}')
    peak = None
    with Path(folder, 'dock.tsv').open() as stream:
        for line in csv.DictReader(stream, delimiter='\t'):
            t = int(line['tick'])
            if t <= start or stop is not None and t > stop:
                continue
            r = {k: float(v) if k in ('progress', 'cryo', 'working') else int(v) for k, v in line.items()}
            r['held'] = sum(r[k] for k in ('ends', 'inFlight', 'feed', 'mixerTi'))
            r['total'] = r['buildTi'] + r['held']
            if peak is None or peak['total'] < r['total']:
                peak = r
            for event in marks.get(t, ()):
                yield event, r
    if peak is not None:
        yield 'peak', peak


def report_dock(folder, start, stop):
    print('event    tick    Si    Ti    PL  cryo  wet  fed  mix   built ends flying feed mixer  held totalTi')
    for label, r in dock_samples(folder, start, stop):
        print(f"{label:7} {r['tick']:5} {r['silicon']:5} {r['titanium']:5} {r['plastanium']:5} "
              f"{r['cryo']:5.1f} {r['wet']:4} {r['fed']:4} {r['working']:4.1f}  {r['buildTi']:6} "
              f"{r['ends']:4} {r['inFlight']:6} {r['feed']:4} {r['mixerTi']:5} {r['held']:5} {r['total']:7}")


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('route')
    p.add_argument('--seed', type=int, default=11)
    p.add_argument('--until', type=int, default=400, help='replay horizon in seconds')
    p.add_argument('--reuse', action='store_true', help='read a previous efficiency.tsv')
    report_mode = p.add_mutually_exclusive_group()
    report_mode.add_argument('--dock', action='store_true', help='T4 stock and titanium tied up in cooling')
    report_mode.add_argument('--stock', action='store_true', help='minimum shared stock and unoccupied deposit slots')
    p.add_argument('--rank', action='store_true', help='largest unused capacity first')
    p.add_argument('--sites', action='store_true')
    p.add_argument('--start', type=int, default=0, help='exclusive tick, multiple of 600')
    p.add_argument('--stop', type=int, help='inclusive tick, multiple of 600')
    args = p.parse_args()
    if args.start % 600 or (args.stop is not None and args.stop % 600):
        p.error('use multiples of 600 ticks for window boundaries')
    if not args.reuse:
        print(replay_one(args.route, args.seed, ships=3, until=args.until, efficiency=True))
    path = Path(replay('efficiency-' + Path(args.route).stem, args.seed), 'efficiency.tsv')
    if args.dock:
        report_dock(path.parent, args.start, args.stop)
    elif args.stock:
        report_inventory(path.parent, args.start, args.stop)
    else:
        report(stats(read_windows(path, args.start, args.stop), not args.sites), args.rank)


if __name__ == '__main__':
    main()
