#!/usr/bin/env python3
"""Validate, estimate, run, and inspect conditional Mindustry routes."""

import argparse
import json
from math import isfinite
from pathlib import Path
import re
import tomllib

from control import PlayerControlClient, load_schematic
from read import encode, positive
from route_program import compile_step


FIELDS = {
    'move': {'x', 'y', 'radius', 'timeout_ticks'},
    'clear': {'sites', 'timeout_ticks', 'approach'},
    'place': {'x', 'y', 'block', 'rotation', 'timeout_ticks', 'wait_for_resources', 'approach', 'mine_while_waiting'},
    'build': {'x', 'y', 'schematic', 'schematic_file', 'turns', 'timeout_ticks', 'wait_for_resources', 'approach', 'mine_while_waiting'},
    'rally': {'x', 'y', 'target'},
    'wait': {'ticks'},
    'await': set(),
    'script': {'script'},
}
COMMON = {'id', 'action', 'when', 'guard_timeout_ticks', 'next'}
STEP_ID = re.compile(r'[A-Za-z0-9_-]{1,64}')


def fields(value, allowed):
    if not isinstance(value, dict):
        raise ValueError('Expected a table')
    if extra := value.keys() - allowed:
        raise ValueError('Unknown field(s): ' + ', '.join(sorted(extra)))


def number(value, name, low, high, integer=True):
    if type(value) not in ((int,) if integer else (int, float)) or not low <= value <= high or not isfinite(value):
        kind = 'an integer' if integer else 'a number'
        raise ValueError(f'{name} must be {kind} between {low} and {high}')


def name(value, field):
    if not isinstance(value, str) or not value.strip():
        raise ValueError(f'{field} must be a nonempty string')


def conditions(when, earlier):
    fields(when, {'core', 'buildings', 'after', 'script'})
    core = when.get('core', {})
    buildings = when.get('buildings', [])
    after = when.get('after', [])
    if not isinstance(core, dict) or not isinstance(buildings, list) or not (core or buildings or after or 'script' in when):
        raise ValueError('when needs at least one core, building, step, or script condition')
    if not isinstance(after, list) or any(not isinstance(step, str) or step not in earlier for step in after):
        raise ValueError('when.after must list earlier step IDs')
    for item, quantity in core.items():
        name(item, 'item')
        number(quantity, item, 1, 2147483647)
    for building in buildings:
        fields(building, {'x', 'y', 'block', 'rotation'})
        for axis in ('x', 'y'):
            number(building.get(axis), axis, 0, 32767)
        name(building.get('block'), 'block')
        if 'rotation' in building:
            number(building['rotation'], 'rotation', 0, 3)


def read_route(path):
    with path.open('rb') as source:
        route = tomllib.load(source)
    fields(route, {'version', 'steps'})
    if type(route.get('version')) != int or route['version'] != 1:
        raise ValueError('Route version must be 1')
    steps = route.get('steps')
    if not isinstance(steps, list) or not 1 <= len(steps) <= 256:
        raise ValueError('Expected 1 to 256 [[steps]] entries')
    ids = set()
    for index, step in enumerate(steps, 1):
        step_id = step.get('id') if isinstance(step, dict) else None
        try:
            if not isinstance(step_id, str) or not STEP_ID.fullmatch(step_id) or step_id in ids:
                raise ValueError('Use a unique id with 1 to 64 letters, digits, dashes or underscores')
            action = step.get('action')
            if not isinstance(action, str) or action not in FIELDS:
                raise ValueError('Unknown action, expected one of ' + ', '.join(FIELDS))
            fields(step, COMMON | FIELDS[action])
            if 'when' in step:
                conditions(step['when'], ids)
            elif action == 'await':
                raise ValueError('await requires a when table')
            for key in ('guard_timeout_ticks', 'timeout_ticks'):
                if key in step:
                    number(step[key], key, 1, 216000)
            if 'next' in step:
                name(step['next'], 'next')
            if action == 'script' and 'script' not in step:
                raise ValueError('The script action requires an expression in script')
            if action in ('move', 'place', 'build', 'rally'):
                for axis in ('x', 'y'):
                    number(step.get(axis), axis, 0, 32767, integer=action != 'move')
            if action == 'rally':
                target = step.get('target')
                fields(target, {'x', 'y'})
                for axis in ('x', 'y'):
                    number(target.get(axis), 'target.' + axis, 0, 32767, integer=False)
            if action in ('place', 'build'):
                if type(step.setdefault('wait_for_resources', True)) != bool:
                    raise ValueError('wait_for_resources must be a boolean')
                if 'mine_while_waiting' in step:
                    name(step['mine_while_waiting'], 'mine_while_waiting')
            if action == 'clear':
                sites = step.get('sites')
                if not isinstance(sites, list) or not sites:
                    raise ValueError('clear requires a nonempty list of [x, y, block] sites')
                positions = set()
                for site in sites:
                    if not isinstance(site, list) or len(site) != 3:
                        raise ValueError('Use [x, y, block] for each clear site')
                    number(site[0], 'x', 0, 32767)
                    number(site[1], 'y', 0, 32767)
                    name(site[2], 'block')
                    if site[2] == 'air' or tuple(site[:2]) in positions:
                        raise ValueError('clear requires distinct building anchors')
                    positions.add(tuple(site[:2]))
            if action in ('clear', 'place', 'build'):
                if 'approach' in step:
                    target = step['approach']
                    fields(target, {'x', 'y', 'radius'})
                    for axis in ('x', 'y'):
                        number(target.get(axis), 'approach.' + axis, 0, 32767, integer=False)
                    if 'radius' in target:
                        number(target['radius'], 'approach.radius', .25, 8, integer=False)
            if action == 'move' and 'radius' in step:
                number(step['radius'], 'radius', .25, 8, integer=False)
            elif action == 'wait':
                number(step.get('ticks'), 'ticks', 0, 216000)
            elif action == 'place':
                name(step.get('block'), 'block')
                if 'rotation' in step:
                    number(step['rotation'], 'rotation', 0, 3)
            elif action == 'build':
                if ('schematic' in step) == ('schematic_file' in step):
                    raise ValueError('Supply exactly one of schematic or schematic_file')
                if 'schematic_file' in step:
                    relative = step.pop('schematic_file')
                    name(relative, 'schematic_file')
                    step['schematic'] = load_schematic(path.parent / relative)
                name(step['schematic'], 'schematic')
                if 'turns' in step:
                    number(step['turns'], 'turns', 0, 3)
            steps[index - 1] = compile_step(step)
            ids.add(step_id)
        except (OSError, ValueError) as error:
            raise ValueError(f'Step {index} ({step_id or "unnamed"}): {error}') from error
    positions = {step['id']: index for index, step in enumerate(steps)}
    for index, step in enumerate(steps):
        if 'next' in step and positions.get(step['next'], -1) <= index:
            raise ValueError(f'Step {step["id"]}: next must name a later step')
    return steps


def table(header, rows):
    print('\t'.join(header))
    for row in rows:
        print('\t'.join(encode(cell) for cell in row))


def items(amounts):
    return ', '.join(f'{name}={amount}' for name, amount in sorted(amounts.items()))


def print_estimate(plan):
    print(f'world_id={plan["world_id"]} tick={plan["tick"]}')
    if plan['materials'] is None:
        print('projection=independent-steps (route can branch)')
    else:
        print(f'total_nominal_ticks={plan["nominal_ticks"]} materials={items(plan["materials"])}')
    table(('id', 'action', 'nominal_ticks', 'materials', 'minimum_stock', 'no_income_shortfall',
           'condition_wait', 'outside_range', 'partial_sites'), (
        (row['id'], row['action'], row['nominal_ticks'], items(row.get('materials', {})),
         items(row['minimum_stock']), items(row['no_income_shortfall']),
         'unknown' if row['condition_wait_unknown'] else '', row.get('out_of_range', ''),
         row.get('partial_sites', '')) for row in plan['steps']
    ))


def trace(receipt, as_json):
    steps = json.loads(receipt.pop('step_trace', '[]'))
    if as_json:
        print(json.dumps({**receipt, 'step_trace': steps}, indent=2))
        return
    for key in ('run_id', 'control_state', 'step_id', 'step_phase', 'waiting_for', 'control_detail'):
        if receipt.get(key):
            print(f'{key}={encode(receipt[key])}')
    columns = ('id', 'result', 'entered_tick', 'ended_tick', 'wait_ticks', 'action_ticks',
               'override_ticks', 'removed_plans')
    if steps:
        table(columns, ([row.get(key, 0) for key in columns] for row in steps))


def main():
    from tas_author import add_commands, run_author

    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--root', type=Path, help='Active world-observer export folder')
    sub = parser.add_subparsers(dest='verb', required=True)
    add_commands(sub)
    check = sub.add_parser('check', help='Validate a route offline')
    estimate = sub.add_parser('estimate', help='Read a material and timing estimate from the live world')
    run = sub.add_parser('run', help='Start a route in the live world')
    inspect = sub.add_parser('trace', help='Read the conditions and measured step timings of a run')
    inspect.add_argument('run_id', nargs='?', default='')
    for command in (check, estimate, run):
        command.add_argument('route', type=Path)
    for command in (check, estimate, inspect):
        command.add_argument('--json', action='store_true')
    for command in (estimate, run):
        command.add_argument('--world', required=True, help='Current world ID from read.py status')
    run.add_argument('--wait', type=positive, metavar='SECONDS')
    args = parser.parse_args()
    if args.verb in ('estimate', 'run', 'trace') and args.root is None:
        parser.error('--root is required for live operations')
    try:
        if args.verb in ('survey', 'draft'):
            run_author(args, read_route, table, items)
            return 0
        steps = read_route(args.route) if args.verb != 'trace' else None
        if args.verb == 'check':
            if args.json:
                print(json.dumps(steps, indent=2))
            else:
                table(('id', 'action'), ((step['id'], step['action']) for step in steps))
            return 0
        client = PlayerControlClient(args.root)
        if args.verb == 'estimate':
            plan = client.estimate(args.world, steps)
            if args.json:
                print(json.dumps(plan, indent=2))
            else:
                print_estimate(plan)
        elif args.verb == 'trace':
            trace(client.status(args.run_id), args.json)
        else:
            result = client.submit(args.world, steps)
            if args.wait is not None:
                result = client.wait(result['run_id'], args.wait)
            trace(result, False)
            return int(args.wait is not None and result['control_state'] != 'completed')
    except (ValueError, OSError, RuntimeError) as error:
        parser.exit(1, f'{error}\n')
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
