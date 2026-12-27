"""Compare Poly commands on an otherwise unchanged hand-relay construction and delivery policy."""
import argparse
import csv
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

from common import HERE, WORK, replay
from qualify import check_events
from run import replay_one


POLICIES = ('default', 'assist', 'move', 'hold', 'move-hold')


def replace_commands(lines, policy):
    """Preserve the timing of every non-Poly action, including all core detours."""
    if policy not in POLICIES:
        raise ValueError(policy)
    for line in lines:
        fields = line.split('#')[0].split()
        if not fields or fields[0] != 'poly':
            yield line
            continue
        _, step, order = fields
        if policy == 'default':
            continue
        if ',' in order and policy not in ('move', 'move-hold'):
            continue
        if order == 'hold' and policy == 'assist':
            continue
        if step == 'late-water' and policy in ('assist', 'move'):
            continue
        if order == 'hold' and policy == 'move':
            yield f'poly {step} assist'
        else:
            yield line


def prepare(policy):
    src = Path(HERE) / 'routes' / 'hand-relay.txt'
    folder = Path(WORK) / 'poly-check'
    folder.mkdir(parents=True, exist_ok=True)
    path = folder / f'poly-{policy}.txt'
    path.write_bytes(src.read_bytes())
    lines = src.with_suffix('.haul').read_text().splitlines()
    path.with_suffix('.haul').write_text('\n'.join(replace_commands(lines, policy)) + '\n')
    return path


def replay_policy(job):
    path, seed = job
    replay_one(str(path), seed=seed, ships=3, until=405)
    with (Path(replay(path.stem, seed)) / 'events.tsv').open() as f:
        rows = list(csv.DictReader(f, delimiter='\t'))
    ok, summary = check_events(rows, 19800)
    start = next((r['tick'] for r in rows if r['kind'] == 'start' and r['step'] == 'southeast-t4'), '-')
    return f'{path.stem} seed={seed} T4_start={start} {summary} {"PASS" if ok else "FAIL"}'


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--seeds', default=[11], type=int, nargs='+')
    parser.add_argument('--policies', default=POLICIES, choices=POLICIES, nargs='+')
    parser.add_argument('--workers', type=int, default=3)
    args = parser.parse_args()
    paths = [prepare(policy) for policy in dict.fromkeys(args.policies)]
    with ThreadPoolExecutor(args.workers) as pool:
        for line in pool.map(replay_policy, [(p, s) for p in paths for s in dict.fromkeys(args.seeds)]):
            print(line, flush=True)


if __name__ == '__main__':
    main()
