"""Offline map survey and blueprint authoring using the game's save loader and block rules."""

import argparse
import base64
import json
import os
from pathlib import Path
import re
import subprocess
import sys
from tempfile import TemporaryDirectory
import tomllib

from control import load_schematic

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent.parent
PINNED_GAME = ROOT / 'dependencies/mindustry-runtime/160.8/server-release.jar'


def coords(value):
    if not re.fullmatch(r'[0-9]+,[0-9]+', value):
        raise argparse.ArgumentTypeError('Use tile coordinates X,Y')
    return list(map(int, value.split(',')))


def add_commands(sub):
    survey = sub.add_parser('survey', help='Read terrain, core stock and occupied tiles from a save')
    survey.add_argument('--at', type=coords, help='Survey center, defaults to the spawn core')
    survey.add_argument('--radius', type=int, default=12, help='Tile radius of the square survey area')
    survey.add_argument('--ore', help='Only show rows for this item, e.g. copper')
    draft = sub.add_parser('draft', help='Make a runnable route and schematics from staged block coordinates')
    draft.add_argument('design', type=Path)
    draft.add_argument('--out', type=Path, required=True, help='New folder for the route, blueprints and estimate')
    draft.add_argument('--through', help='Draft only the ordered prefix ending at this stage ID')
    for command in (survey, draft):
        command.add_argument('--save', type=Path, required=True)
        command.add_argument('--spawn', type=coords, required=True, help='Team core anchor X,Y')
        command.add_argument('--game-jar', type=Path, default=PINNED_GAME)
        command.add_argument('--json', action='store_true')


def read_design(path):
    # Reuse the same condition and coordinate grammar as the normal route compiler.
    from tas import STEP_ID, conditions, fields, name, number

    with path.open('rb') as source:
        design = tomllib.load(source)
    fields(design, {'version', 'stages'})
    if type(design.get('version')) is not int or design['version'] != 1:
        raise ValueError('Design version must be 1')
    stages = design.get('stages')
    if not isinstance(stages, list) or not 1 <= len(stages) <= 128:
        raise ValueError('Expected 1 to 128 [[stages]] entries')

    def point(data, field):
        if not isinstance(data, list) or len(data) != 2:
            raise ValueError(f'{field} must be [x, y]')
        for value in data:
            number(value, field, 0, 32767)

    used = set()
    for index, stage in enumerate(stages, 1):
        try:
            fields(stage, {'id', 'blocks', 'runs', 'schematic_file', 'center', 'turns', 'stand', 'when',
                           'wait_for_resources', 'build_on_approach', 'timeout_ticks', 'guard_timeout_ticks',
                           'mine_while_waiting'})
            key = stage.get('id')
            if not isinstance(key, str) or not STEP_ID.fullmatch(key) or len(key) > 59 or key in used:
                raise ValueError('Use a unique stage ID with up to 59 letters, digits, dashes or underscores')
            if 'when' in stage:
                conditions(stage['when'], used)
            if 'mine_while_waiting' in stage:
                name(stage['mine_while_waiting'], 'mine_while_waiting')
            for field in ('wait_for_resources', 'build_on_approach'):
                if field in stage and type(stage[field]) is not bool:
                    raise ValueError(f'{field} must be a boolean')
            for field in ('timeout_ticks', 'guard_timeout_ticks'):
                if field in stage:
                    number(stage[field], field, 1, 216000)
            if 'stand' in stage:
                point(stage['stand'], 'stand')
            if bool(stage.keys() & {'blocks', 'runs'}) == ('schematic_file' in stage):
                raise ValueError('Supply blocks/runs or schematic_file')
            if 'schematic_file' in stage:
                name(stage['schematic_file'], 'schematic_file')
                point(stage.get('center'), 'center')
                if 'turns' in stage:
                    number(stage['turns'], 'turns', 0, 3)
                stage['schematic'] = load_schematic(path.parent / stage.pop('schematic_file'))
            else:
                if 'center' in stage or 'turns' in stage:
                    raise ValueError('Center and turns apply to schematic_file; blocks use world coordinates')
                blocks = stage.get('blocks', [])
                runs = stage.pop('runs', [])
                if not isinstance(blocks, list) or not isinstance(runs, list) or not (blocks or runs):
                    raise ValueError('Provide at least one block or run')
                for run in runs:
                    if not isinstance(run, list) or len(run) != 5:
                        raise ValueError('Use [block, x, y, direction, length] for runs')
                    block, x, y, direction, length = run
                    point([x, y], 'run start')
                    number(direction, 'run direction', 0, 3)
                    number(length, 'run length', 1, 32768)
                    dx, dy = ((1, 0), (0, 1), (-1, 0), (0, -1))[direction]
                    point([x + dx * (length - 1), y + dy * (length - 1)], 'run end')
                    blocks.extend([block, x + dx * index, y + dy * index, direction] for index in range(length))
                for block in blocks:
                    if not isinstance(block, list) or not 3 <= len(block) <= 5:
                        raise ValueError('Use [block, x, y, rotation?, item_or_link?]')
                    name(block[0], 'block')
                    point(block[1:3], 'block position')
                    if len(block) >= 4:
                        number(block[3], 'rotation', 0, 3)
                    if len(block) == 5:
                        config = block[4]
                        if isinstance(config, list):
                            if len(config) != 2:
                                raise ValueError('Link target must contain x and y')
                            for axis in config:
                                number(axis, 'link coordinate', 0, 32767)
                        else:
                            name(config, 'item_config')
                stage['blocks'] = blocks
            used.add(key)
        except (OSError, ValueError) as error:
            raise ValueError(f'Stage {index}: {error}') from error
    return stages


def native(request, game):
    if not game.is_file():
        raise ValueError('Official game JAR not found. Pass --game-jar to use a local Mindustry 160.x JAR.')
    if not Path(request['save']).is_file():
        raise ValueError(f"Save does not exist: {request['save']}")
    jar = HERE / 'world-observer.jar'
    if (HERE / 'build.py').is_file():
        jar = ROOT / 'tmp/world-observer/author/world-observer.jar'
        src = [*HERE.glob('src/**/*.java'), HERE / 'mod.hjson', HERE / 'build.py']
        if not jar.exists() or max(path.stat().st_mtime_ns for path in src) > jar.stat().st_mtime_ns:
            jar.parent.mkdir(parents=True, exist_ok=True)
            with TemporaryDirectory(dir=jar.parent) as directory:
                compiled = Path(directory) / jar.name
                subprocess.run([sys.executable, str(HERE / 'build.py'), '--game-jar', str(game),
                                '--output', str(compiled)], check=True, stdout=subprocess.DEVNULL)
                compiled.replace(jar)
    with TemporaryDirectory() as directory:
        folder = Path(directory)
        data = folder / 'input.json'
        out = folder / 'output.json'
        data.write_text(json.dumps(request), encoding='utf-8')
        cmd = ['java', '-cp', f'{jar}{os.pathsep}{game.resolve()}', 'worldobserver.TasAuthor',
               str(folder / 'game'), str(data), str(out)]
        result = subprocess.run(cmd, text=True, capture_output=True, encoding='utf-8')
        if result.returncode != 0:
            lines = (result.stderr or result.stdout).splitlines()
            detail = next((line.partition('IllegalArgumentException: ')[2] for line in lines
                           if 'IllegalArgumentException: ' in line), None)
            raise RuntimeError(detail or '\n'.join(lines[-12:]) or 'Offline game runtime did not load')
        return json.loads(out.read_text(encoding='utf-8'))


def toml(value):
    if isinstance(value, dict):
        return '{ ' + ', '.join(f'{json.dumps(key)} = {toml(item)}' for key, item in value.items()) + ' }'
    if isinstance(value, list):
        return '[' + ', '.join(map(toml, value)) + ']'
    return json.dumps(value, ensure_ascii=False)


def write_draft(out, steps, read_route):
    with TemporaryDirectory() as directory:
        temp = Path(directory)
        assets = []
        for step in steps:
            if 'schematic' in step:
                filename = step['id'] + '.msch'
                (temp / filename).write_bytes(base64.b64decode(step.pop('schematic'), validate=True))
                step['schematic_file'] = filename
                assets.append(filename)
        route = temp / 'opening.toml'
        lines = ['version = 1', 'steps = [', *(f'  {toml(step)},' for step in steps), ']', '']
        route.write_text('\n'.join(lines), encoding='utf-8')
        read_route(route)
        out.mkdir(parents=True, exist_ok=False)
        for filename in [*assets, route.name]:
            (out / filename).write_bytes((temp / filename).read_bytes())


def run_author(args, read_route, table, items):
    request = dict(save=str(args.save.resolve()), spawn=args.spawn)
    if args.verb == 'survey':
        if not 1 <= args.radius <= 100:
            raise ValueError('Survey radius must be between 1 and 100')
        request.update(radius=args.radius)
        if args.at:
            request['at'] = args.at
        if args.ore:
            request['ore'] = args.ore
    else:
        if args.out.exists():
            raise ValueError(f'Output directory already exists: {args.out}')
        request['stages'] = read_design(args.design)
        if args.through:
            for index, stage in enumerate(request['stages']):
                if stage['id'] == args.through:
                    request['stages'] = request['stages'][:index + 1]
                    break
            else:
                raise ValueError(f'No stage with ID {args.through}')
    try:
        result = native(request, args.game_jar)
    except subprocess.CalledProcessError as error:
        raise RuntimeError('Could not compile the offline authoring runtime') from error
    if args.verb == 'draft':
        write_draft(args.out, result.pop('steps'), read_route)
        result['route'] = str(args.out / 'opening.toml')
        with (args.out / 'estimate.tsv').open('w', encoding='utf-8') as output:
            output.write('id\tstand_x\tstand_y\tpositions\tmove_ticks\tbuild_ticks\tbuild_on_approach\tmaterials\tno_income_shortfall\n')
            for stage in result['stages']:
                output.write('\t'.join(map(str, (stage['id'], *stage['stand'], stage['positions'], stage['move_ticks'],
                                                stage['build_ticks'], stage['build_on_approach'], items(stage['materials']),
                                                items(stage['no_income_shortfall'])))) + '\n')
    if args.json:
        print(json.dumps(result, ensure_ascii=False, indent=2))
        return
    print(f"{result['map']} {result['width']}×{result['height']}  team={result['team']}  builder={result['unit']}  range={result['range']} tiles")
    print('opening_stock=' + items(result['stock']))
    if args.verb == 'draft':
        print(f"route={result['route']} nominal_ticks={result['nominal_ticks']}")
        table(('id', 'stand_x', 'stand_y', 'positions', 'move_ticks', 'build_ticks', 'materials', 'no_income_shortfall'),
              ((s['id'], *s['stand'], s['positions'], s['move_ticks'], s['build_ticks'], items(s['materials']),
                items(s['no_income_shortfall'])) for s in result['stages']))
    else:
        print(f"pvp={result['pvp']} pvp_auto_pause={result['pvp_auto_pause']} infinite_resources={result['infinite_resources']}")
        table(('y', 'from_x', 'to_x', 'terrain'), result['terrain'])
        if result['buildings']:
            table(('x', 'y', 'block', 'team', 'rotation'), result['buildings'])
