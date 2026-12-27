"""Controlled Fish SW comparison. The desktop capture is supplied separately."""
import argparse
import csv
import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
from zipfile import ZipFile

HERE = Path(__file__).resolve().parent
OBSERVER = HERE.parents[1]
ROOT = OBSERVER.parents[1]
sys.path.insert(0, str(OBSERVER.parent / 'mlog-simulator/game-runtime/python'))
from official_runtime.launch import CLASSES, JAR

FLAGS = ['-XX:+UnlockExperimentalVMOptions', '-XX:hashCode=2']
# The two controllers have different telemetry, and the desktop localizes unloader labels.
TELEMETRY = {'sample', 'poly', 'spawn', 'diag', 'titanium', 'pending', 'completed'}
ITEMS = {'硅': 'silicon', '塑钢': 'plastanium', '钛': 'titanium', '煤炭': 'coal'}


def native(route, seed, audit=False):
    work = Path(tempfile.mkdtemp(prefix='paired-', dir=ROOT / 'tmp/world-observer'))
    steps = work / 'route.json'
    if route.suffix == '.json':
        steps.write_bytes(route.read_bytes())
    else:
        with steps.open('w') as out:
            subprocess.run([sys.executable, OBSERVER / 'tas.py', 'check', route, '--json'], stdout=out, check=True)
    mod = work / 'observer.jar'
    subprocess.run([sys.executable, OBSERVER / 'build.py', '--output', mod], stdout=sys.stderr, check=True)
    cp = os.pathsep.join(map(str, (work, mod, JAR, CLASSES)))
    subprocess.run(['javac', '--release', '17', '-cp', cp, '-d', work,
                    HERE / 'native/Haul.java', HERE / 'native/EconomyProbe.java', HERE / 'native/FishSync.java',
                    HERE / 'native/GateAudit.java'], check=True)
    with ZipFile(work / 'fish-sync.jar', 'w') as jar:
        jar.writestr('mod.hjson', 'name: fish-sync\nminGameVersion: 160\nmain: worldobserver.FishSync\n'
                                  'java: true\nhidden: true\nversion: 1.0\n')
        jar.write(work / 'worldobserver/FishSync.class', 'worldobserver/FishSync.class')
    main = 'worldobserver.GateAudit' if audit else 'worldobserver.FishSync'
    cmd = ['java', '-Xms96m', '-Xmx480m', '-XX:ActiveProcessorCount=2', '-XX:+UseSerialGC',
           *FLAGS, f'-Dfish.seed={seed}', '-cp', cp, main,
           ROOT / 'tmp/world-observer/rush-boat-practice/fish-rushboat.msav', steps, 'world', '490',
           '28,28', '--local-player', '--stop-after-sei', '3', '--batch-drills', '--switch-dock', '--supply-poly']
    if audit:
        cmd.extend(['--ledger', 'ledger.tsv'])
    (work / 'command.json').write_text(json.dumps(list(map(str, cmd)), indent=2))
    with (work / 'events.tsv').open('w') as out:
        subprocess.run(cmd, cwd=work, stdout=out, check=True)
    print(work.name)


def read_events(path):
    events, ticks = [], []
    with path.open(encoding='utf-8-sig') as stream:
        for row in csv.DictReader(stream, delimiter='\t'):
            if row['kind'] in TELEMETRY:
                continue
            if row['kind'] == 'lane':
                pos, label = row['action'].split('=')
                row['action'] = pos + '=' + ITEMS.get(label, label)
            events.append(row)
            if row['kind'] == 'sei':
                ticks.append(int(row['tick']))
                if len(ticks) == 3:
                    return events, ticks
    raise ValueError(f'{path} ended after {len(ticks)} releases')


def compare(native_path, desktop_path):
    left, ships = read_events(native_path)
    right, other = read_events(desktop_path)
    print(f'Native {ships}, desktop {other}. Comparing {len(left)} and {len(right)} events.')
    if left != right:
        from itertools import zip_longest
        i, a, b = next((i, a, b) for i, (a, b) in enumerate(zip_longest(left, right), 1) if a != b)
        raise SystemExit(f'First difference at event {i}\nNative {a}\nDesktop {b}')
    print('All shared events and core stocks agree through ship three.')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest='command', required=True)
    run = sub.add_parser('native')
    run.add_argument('route', type=Path)
    run.add_argument('seed', type=int)
    run.add_argument('--audit', action='store_true', help='trace native queue thresholds and separator draws')
    diff = sub.add_parser('compare')
    diff.add_argument('native', type=Path)
    diff.add_argument('desktop', type=Path)
    args = parser.parse_args()
    if args.command == 'native':
        native(args.route, args.seed, args.audit)
    else:
        compare(args.native, args.desktop)
