"""Check delivery timing and cadence on seeds 11–13 or a chosen recording seed."""
import argparse
import csv
import re
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

from common import replay

DELIVERIES = {
    'haul', 'collect', 'feed-mono', 'feed-poly', 'feed-dock', 'feed-press',
    'feed-dome', 'feed-boost', 'prefeed', 'prepay', 'prime', 'reclaim', 'recover',
}


def check_events(rows, limit):
    """Read the actual player deliveries, including the legacy service routines."""
    releases = []
    t4 = None
    t4_start = None
    first_frame_builders = set()
    previous = None
    shortest = None
    transfers = Counter()
    pickups = jumps = deposits = 0
    for row in rows:
        kind, tick = row['kind'], int(row['tick'])
        action = row['action']
        if kind == 'start' and row['step'] == 'southeast-t4':
            t4_start = tick
        if (kind == 'poly-site' and t4_start is not None and tick == t4_start + 1
                and action.endswith('->74,33')):
            first_frame_builders.add(action.split('@')[0])
        if kind == 'finish' and row['step'] == 'southeast-t4':
            t4 = tick
        if kind == 'sei':
            releases.append(tick)
        if kind == 'select':
            jumps += 1
        # All EconomyProbe.deposit calls log item+amount, with an optional endpoint.
        if kind not in DELIVERIES and '+' not in action:
            continue
        m = re.fullmatch(r'([a-z-]+)\+(\d+)(?:@\d+,\d+)?(?:/(\d+))?', action)
        if not m or not 1 <= int(m[2]) <= 70:
            raise ValueError(f'Bad Gamma deposit at tick {tick}: {action}')
        if previous is not None:
            dt = tick - previous
            if dt < 30:
                raise ValueError(f'Deposits only {dt} ticks apart at tick {tick}')
            shortest = dt if shortest is None else min(dt, shortest)
        previous = tick
        deposits += 1
        if kind == 'haul':
            if not m[3] or not 1 <= int(m[3]) <= int(m[2]):
                raise ValueError(f'Bad pickup count at tick {tick}: {action}')
            transfers[m[1]] += int(m[2])
            pickups += int(m[3])
    gaps = [b - a for a, b in zip(releases, releases[1:])]
    ok = (len(releases) == 3 and t4 is not None and t4 < releases[0] <= limit
          and all(gap in (1129, 1130) for gap in gaps))
    return ok, (f'T4={t4} Sei={releases} gaps={gaps} deposits={deposits} '
                f'min_gap={shortest} selections={jumps} '
                f'haul_items={sum(transfers.values())} haul_pickups={pickups} '
                f'polys_on_first_t4_tick={len(first_frame_builders)}')


def main():
    from run import pack_tables, replay_one

    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('table')
    parser.add_argument('--seed', type=int, help='check only this recording seed')
    parser.add_argument('--until', type=int, default=405, help='replay horizon in seconds')
    parser.add_argument('--limit', type=int, default=19800, help='inclusive first release tick')
    args = parser.parse_args()
    name = Path(args.table).stem
    packed = pack_tables([args.table])[args.table]

    def run_seed(seed):
        replay_one(args.table, seed=seed, ships=3, until=args.until, packed=packed)
        with (Path(replay(name, seed)) / 'events.tsv').open() as f:
            ok, summary = check_events(csv.DictReader(f, delimiter='\t'), args.limit)
        print(f"{name} seed={seed} {summary} {'PASS' if ok else 'FAIL'}", flush=True)
        return ok

    if args.seed is not None:
        return 0 if run_seed(args.seed) else 1
    with ThreadPoolExecutor(3) as pool:
        results = list(pool.map(run_seed, (11, 12, 13)))
    return 0 if all(results) else 1


if __name__ == '__main__':
    raise SystemExit(main())
