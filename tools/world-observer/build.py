#!/usr/bin/env python3
"""Build the dependency-free observation mod against the pinned official runtime."""
import argparse
from pathlib import Path
import subprocess
import tempfile
import zipfile

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--game-jar', type=Path, default=ROOT / 'dependencies/mindustry-runtime/160.8/server-release.jar')
    parser.add_argument('--output', type=Path, default=ROOT / 'tmp/world-observer/world-observer.jar')
    args = parser.parse_args()
    cache = ROOT / 'tmp/world-observer'
    cache.mkdir(parents=True, exist_ok=True)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=cache) as temporary:
        classes = Path(temporary)
        subprocess.run(['javac', '--release', '8', '-Xlint:-options', '-cp', str(args.game_jar),
                        '-d', str(classes), *map(str, sorted((HERE / 'src').rglob('*.java')))], check=True)
        with zipfile.ZipFile(args.output, 'w', zipfile.ZIP_DEFLATED) as archive:
            archive.write(HERE / 'mod.hjson', 'mod.hjson')
            for path in sorted(classes.rglob('*.class')):
                archive.write(path, path.relative_to(classes))
    print(args.output)


if __name__ == '__main__':
    main()
