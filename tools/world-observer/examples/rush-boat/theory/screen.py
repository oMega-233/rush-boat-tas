"""Filter haul routes in warm JVMs. Use qualify.py on every finalist."""
import argparse
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
import csv
from pathlib import Path
import subprocess
import time

from common import R, WORK, find
from order import cells
from run import CP, SAVE


def preflight(table, checkpoints=()):
    """Catch overlapping placements before booting a game. The engine checks terrain."""
    occupied, ids = {}, set()
    for head, body in table.st:
        step, action = head[:2]
        if step in ids:
            raise ValueError(f'duplicate step {step}')
        ids.add(step)
        if action not in ('build', 'place', 'clear'):
            continue
        for row in body:
            for pos in cells(row):
                if action == 'clear':
                    occupied.pop(pos, None)
                    continue
                if pos in occupied:
                    prev, block = occupied[pos]
                    if block != 'conveyor' or row[0] != 'titanium-conveyor':
                        raise ValueError(f'{step} overlaps {prev} at {pos}')
                occupied[pos] = step, row[0]
    missing = set(checkpoints) - ids
    if missing:
        raise ValueError(f'missing checkpoints {sorted(missing)}')


def read_result(path):
    finished, ships, waits = {}, [], Counter()
    cut = None
    with Path(path).open() as f:
        for row in csv.DictReader(f, delimiter='\t'):
            tick, step = int(row['tick']), row['step']
            if row['kind'] == 'finish':
                finished[step] = tick
            elif row['kind'] == 'sei':
                ships.append(tick)
            elif row['kind'] == 'cut':
                cut = row['action']
            elif row['kind'] == 'shortage':
                waits[step, row['action']] += 1
    return finished, ships, cut, waits


class Worker:
    """One request at a time. Protocol fields are local paths and numeric run options."""
    def __init__(self, directory, cp=CP):
        self.directory = Path(directory)
        self.directory.mkdir(parents=True, exist_ok=True)
        self.proc = None
        self.cp = cp

    def _line(self):
        line = self.proc.stdout.readline()
        if not line:
            raise RuntimeError(f'replay worker exited, see {self.directory}/worker.log')
        return line.strip()

    def run(self, table, output, seed=11, until=380, ships=3, stop=None, deadlines=None):
        table, output = Path(table).resolve(), Path(output).resolve()
        haul = table.with_suffix('.haul')
        if not haul.is_file():
            raise FileNotFoundError(haul)
        deadlines = deadlines or {}
        preflight(R(table), [*deadlines, *([stop] if stop else [])])
        job = list(map(str, (table, output, seed, until, ships, haul, stop or '-')))
        job.extend(f'{k}={v}' for k, v in deadlines.items())
        if any('\t' in s or '\n' in s or '\r' in s for s in job):
            raise ValueError('invalid worker field')
        if self.proc is None or self.proc.poll() is not None:
            cmd = ['java', '-Xms96m', '-Xmx480m', '-XX:ActiveProcessorCount=1', '-XX:+UseSerialGC',
                   '-XX:+UnlockExperimentalVMOptions', '-XX:hashCode=2', f'-Dfish.seed={seed}',
                   '-cp', self.cp, 'worldobserver.ScreenReplay', str(self.directory / 'world'), SAVE]
            with (self.directory / 'worker.log').open('a') as log:
                self.proc = subprocess.Popen(cmd, stdin=subprocess.PIPE, stdout=subprocess.PIPE,
                                             stderr=log, text=True)
            while self._line() != 'READY':
                pass
        output.mkdir(parents=True, exist_ok=True)
        print('\t'.join(job), file=self.proc.stdin, flush=True)
        answer = self._line()
        if answer != 'DONE':
            self.close()
            raise RuntimeError(answer)
        return read_result(output / 'events.tsv')

    def close(self):
        if self.proc is not None:
            self.proc.stdin.close()
            self.proc.wait()
            self.proc.stdout.close()
            self.proc = None


def summary(result):
    finished, ships, cut, waits = result
    if cut:
        status = f'missed {cut}'
    elif ships:
        gaps = [b - a for a, b in zip(ships, ships[1:])]
        status = f'first={ships[0]} gaps={gaps}'
    else:
        last = next(reversed(finished), None)
        status = f'last={last}@{finished.get(last, "-")}'
    if waits:
        (step, missing), n = waits.most_common(1)[0]
        status += f' shortage={step}/{missing} ({n} samples)'
    return status


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument('routes', nargs='+')
    ap.add_argument('--workers', type=int, default=2)
    ap.add_argument('--seed', type=int, default=11)
    ap.add_argument('--until', type=int, default=380)
    ap.add_argument('--stop', help='finish after this step')
    ap.add_argument('--by', action='append', default=[], metavar='STEP=TICK',
                    help='reject a route missing this finish tick, inclusive')
    args = ap.parse_args()
    if min(args.workers, args.until) < 1:
        ap.error('workers and seconds must be positive')
    try:
        deadlines = {k: int(v) for k, v in (s.split('=') for s in args.by)}
    except ValueError:
        ap.error('use --by STEP=TICK')
    if any(not 0 <= v < 60 * args.until for v in deadlines.values()):
        ap.error('checkpoint must be inside the simulation')
    targets = {}
    for route in args.routes:
        path = Path(find(route))
        if path.stem in targets:
            ap.error(f'duplicate table name {path.stem}')
        targets[path.stem] = path
    root = Path(WORK, 'screen')
    count = min(args.workers, len(targets))

    def batch(i):
        worker = Worker(root / f'worker-{i}')
        try:
            failed = False
            for name, path in list(targets.items())[i::count]:
                start = time.monotonic()
                try:
                    result = worker.run(path, root / f'{name}-{args.seed}', args.seed, args.until,
                                        stop=args.stop, deadlines=deadlines)
                    print(name, summary(result), f'{time.monotonic() - start:.1f}s', flush=True)
                except (ValueError, RuntimeError, OSError) as exc:
                    failed = True
                    print(name, 'ERROR', exc, flush=True)
                    worker.close()
            return failed
        finally:
            worker.close()

    with ThreadPoolExecutor(count) as pool:
        if any(list(pool.map(batch, range(count)))):
            raise SystemExit(1)


if __name__ == '__main__':
    main()
