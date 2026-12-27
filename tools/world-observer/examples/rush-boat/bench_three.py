"""Compare Fish SW routes in fresh JVMs, ending each run at the third Sei."""
import argparse
from concurrent.futures import ThreadPoolExecutor, as_completed
import csv
import json
import os
from pathlib import Path
from statistics import median
import subprocess
import sys
import tempfile
import time

HERE = Path(__file__).resolve().parent
OBSERVER = HERE.parents[1]
ROOT = OBSERVER.parents[1]
WORK = ROOT / 'tmp/world-observer'
ARMORED = HERE / 'fish-southeast-armored.toml'
FIRST_DEADLINE = (6 * 60 + 30) * 60
FULL_GAPS = (1129, 1130)


def compile_probe(folder):
    mod = folder / 'mod.jar'
    subprocess.run([sys.executable, OBSERVER / 'build.py', '--output', mod], check=True)
    classes = folder / 'classes'
    classes.mkdir()
    cp = os.pathsep.join(map(str, [classes, mod, ROOT / 'dependencies/mindustry-runtime/160.8/server-release.jar',
                                  ROOT / 'tmp/mlog-simulator/game-runtime/classes']))
    subprocess.run(['javac', '--release', '17', '-cp', cp, '-d', classes,
                    HERE / 'native/Haul.java', HERE / 'native/EconomyProbe.java'], check=True)
    return cp


def read_rows(path):
    with path.open() as stream:
        return list(csv.DictReader(stream, delimiter='\t'))


def result(folder, code):
    rows = read_rows(folder / 'run.tsv')
    ships = [int(r['tick']) for r in rows if r['kind'] == 'sei']
    gaps = [b - a for a, b in zip(ships, ships[1:])]
    t4 = next((r['tick'] for r in rows if r['kind'] == 'finish' and r['step'] == 'southeast-t4'), '')
    ready = next((r['tick'] for r in rows if r['kind'] == 'dock-ready'), '')
    status = 'error'
    if rows and rows[-1]['kind'] in ('completed', 'pending'):
        if code == 0 and len(ships) == 3 and ships[-1] == int(rows[-1]['tick']):
            status = 'ok'
        elif code == 2 and len(ships) < 3:
            status = 'limit'
    thermal = read_rows(folder / 'thermal.tsv') if (folder / 'thermal.tsv').exists() else []
    empty = [r for r in thermal if float(r['stored']) < 1 and float(r['satisfaction']) < 1]
    return dict(status=status, exit_code=code, last_step=rows[-1]['step'] if rows else '',
                t4=t4, load_ticks=int(ready) - int(t4) if ready else '',
                ships=len(ships), first=ships[0] if ships else '',
                second=ships[1] if len(ships) > 1 else '', third=ships[2] if len(ships) == 3 else '',
                gap1=gaps[0] if gaps else '', gap2=gaps[1] if len(gaps) == 2 else '',
                deposits=sum(r['kind'] == 'collect' for r in rows), samples=len(thermal),
                primed=sum(r['kind'] == 'prime' for r in rows),
                air_loads=sum(r['kind'] in ('feed-mono', 'feed-poly') for r in rows),
                dock_loads=sum(r['kind'] == 'feed-dock' for r in rows),
                press_loads=sum(r['kind'] == 'feed-press' for r in rows),
                boost_loads=sum(r['kind'] == 'feed-boost' for r in rows),
                recoveries=sum(r['kind'] == 'recover' for r in rows),
                low_power_samples=len(empty), first_low_tick=empty[0]['tick'] if empty else '')


def trial(folder, route, repeat, cmd):
    dest = folder / f'{route.stem}-{repeat}'
    dest.mkdir()
    start = time.monotonic()
    with (dest / 'run.tsv').open('w') as out, (dest / 'stderr.log').open('w') as err:
        proc = subprocess.run(cmd, cwd=dest, stdout=out, stderr=err)
    return dict(route=route.stem, repeat=repeat, **result(dest, proc.returncode),
                wall_s=round(time.monotonic() - start, 2))


def summary(rows):
    ok = [r for r in rows if r['status'] == 'ok']
    gaps = [r[k] for r in ok for k in ('gap1', 'gap2')]
    ticks = sorted(r['third'] for r in ok)
    return dict(route=rows[0]['route'], trials=len(rows), finished=len(ok),
                limits=sum(r['status'] == 'limit' for r in rows),
                errors=sum(r['status'] == 'error' for r in rows),
                ok_first_median=median(r['first'] for r in ok) if ok else '',
                ok_third_min=min(ticks, default=''), ok_third_median=median(ticks) if ok else '',
                ok_third_max=max(ticks, default=''), on_time=sum(g in FULL_GAPS for g in gaps),
                gaps=len(gaps), target_runs=sum(
                    r['first'] <= FIRST_DEADLINE and r['gap1'] in FULL_GAPS and r['gap2'] in FULL_GAPS
                    for r in ok))


def write_table(stream, rows):
    writer = None
    for row in rows:
        if writer is None:
            writer = csv.DictWriter(stream, row.keys(), delimiter='\t', lineterminator='\n')
            writer.writeheader()
        writer.writerow(row)
        stream.flush()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('routes', nargs='*', type=Path, default=[ARMORED])
    parser.add_argument('--map', type=Path, default=WORK / 'rush-boat-practice/fish-rushboat.msav')
    parser.add_argument('--jobs', type=int, default=6)
    parser.add_argument('--repeat', type=int, default=3)
    parser.add_argument('--seconds', type=int, default=490)
    drills = parser.add_mutually_exclusive_group()
    drills.add_argument('--collect-drills', action=argparse.BooleanOptionalAction, default=True)
    drills.add_argument('--batch-drills', action='store_true', help='Collect from multiple drills between deposits')
    dock = parser.add_mutually_exclusive_group()
    dock.add_argument('--prime-t4', action='store_true', help='Offer one load of core silicon on T4 placement')
    dock.add_argument('--supply-dock', action='store_true', help='Supply Fish SW projectors, compressors and T4, and recover fabric')
    dock.add_argument('--switch-dock', action='store_true', help='Run the Fish SW switch route with hand deliveries and stock-based unloader filters')
    parser.add_argument('--supply-poly', action='store_true', help='Hand-feed three Poly on the Fish SW air line')
    parser.add_argument('--ledger', action='store_true', help='Log core transfers, discarded stock and air units')
    args = parser.parse_args()
    if min(args.repeat, args.jobs, args.seconds) < 1:
        parser.error('repeat, jobs and seconds must be positive')
    if len({p.stem for p in args.routes}) != len(args.routes):
        parser.error('use distinct route file stems')
    fixture = args.map.resolve(strict=True)
    folder = Path(tempfile.mkdtemp(prefix='three-', dir=WORK))
    print(folder, flush=True)
    for route in args.routes:
        with (folder / (route.stem + '.json')).open('w') as out:
            subprocess.run([sys.executable, OBSERVER / 'tas.py', 'check', route, '--json'], stdout=out, check=True)
    cp = compile_probe(folder)
    commands = {}
    for route in args.routes:
        cmd = ['java', '-Xms96m', '-Xmx480m', '-XX:ActiveProcessorCount=2', '-XX:+UseSerialGC',
               '-cp', cp, 'worldobserver.EconomyProbe', str(fixture), str(folder / (route.stem + '.json')),
               'world', str(args.seconds), '28,28', '--local-player', '--stop-after-sei', '3',
               '--metrics', 'metrics.tsv', '--thermal', 'thermal.tsv']
        if args.batch_drills:
            cmd.append('--batch-drills')
        elif args.collect_drills:
            cmd.append('--collect-drills')
        if args.prime_t4:
            cmd.append('--prime-t4')
        if args.supply_dock:
            cmd.append('--supply-dock')
        if args.switch_dock:
            cmd.append('--switch-dock')
        if args.supply_poly:
            cmd.append('--supply-poly')
        if args.ledger:
            cmd.extend(['--ledger', 'ledger.tsv'])
        commands[route.stem] = cmd
    (folder / 'commands.json').write_text(json.dumps(commands, indent=2))

    results = []

    def completed(pool):
        tasks = [pool.submit(trial, folder, route, i, commands[route.stem])
                 for i in range(1, args.repeat + 1) for route in args.routes]
        for index, task in enumerate(as_completed(tasks), 1):
            row = task.result()
            results.append(row)
            print(f"{index}/{len(tasks)} {row['route']}-{row['repeat']} {row['status']} "
                  f"ships={row['ships']} first={row['first']} third={row['third']} wall={row['wall_s']}s", flush=True)
            yield row

    with (folder / 'runs.tsv').open('w') as log, ThreadPoolExecutor(args.jobs) as pool:
        write_table(log, completed(pool))
    with (folder / 'summary.tsv').open('w') as report:
        write_table(report, (summary([r for r in results if r['route'] == name]) for name in commands))
    print((folder / 'summary.tsv').read_text(), end='')
    if any(r['status'] == 'error' for r in results):
        return 1
    return 2 if any(r['status'] == 'limit' for r in results) else 0


if __name__ == '__main__':
    sys.exit(main())
