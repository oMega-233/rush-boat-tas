#!/usr/bin/env python3
"""Submit movement and construction actions to the local Mindustry client."""

import argparse
import base64
import json
from pathlib import Path
import time
import uuid

from read import encode, observer_state, positive, print_values, send_request, wait_receipt
from route_program import compile_step


def request(root, command, argument='', scope='', timeout=10):
    token = uuid.uuid4().hex
    fields = [command, encode(argument)]
    if scope:
        fields.append(encode(scope))
    send_request(root, '\t'.join(fields), token)
    return wait_receipt(root, command, token, time.monotonic() + timeout)


class PlayerControlClient:
    def __init__(self, root):
        self.root = Path(root)

    def _request(self, verb, argument='', scope='', timeout=10, require_tas=False, require_approach=False,
                 require_wait_mining=False):
        state = observer_state(self.root)
        if state.get('control_protocol') != '1':
            raise RuntimeError('Player control requires a running World Observer 0.5.0 or later.')
        if require_tas and state.get('tas_protocol') != '1':
            raise RuntimeError('Conditional scripts and estimates require World Observer 0.6.0 or later.')
        if require_approach and state.get('build_approach') != '1':
            raise RuntimeError('Moving during construction requires World Observer 0.6.1 or later.')
        if require_wait_mining and state.get('build_wait_mining') != '1':
            raise RuntimeError('This World Observer does not support mining while construction waits.')
        return request(self.root, f'control-{verb}', argument, scope, timeout)

    def submit(self, world_id, steps):
        steps = [compile_step(step) for step in steps]
        require_tas = any(step.get('action') in ('await', 'place', 'rally', 'script') or
                          step.keys() & {'id', 'when', 'wait_for_resources', 'guard_timeout_ticks', 'next', 'program'} for step in steps)
        return self._request('run', json.dumps(steps, separators=(',', ':'), allow_nan=False),
                             world_id, require_tas=require_tas, require_approach=any('approach' in step for step in steps),
                             require_wait_mining=any('mine_while_waiting' in step for step in steps))

    def estimate(self, world_id, steps):
        steps = [compile_step(step) for step in steps]
        receipt = self._request('estimate', json.dumps(steps, separators=(',', ':'), allow_nan=False),
                                world_id, require_tas=True, require_approach=any('approach' in step for step in steps),
                                require_wait_mining=any('mine_while_waiting' in step for step in steps))
        return {'world_id': receipt['world_id'], 'tick': receipt['tick'], **json.loads(receipt['estimate'])}

    def status(self, run_id='', timeout=10):
        return self._request('status', run_id, timeout=timeout)

    def cancel(self, run_id):
        return self._request('cancel', run_id)

    def pause(self, run_id):
        return self._request('pause', run_id, require_tas=True)

    def resume(self, run_id):
        return self._request('resume', run_id, require_tas=True)

    def wait(self, run_id, seconds=120):
        deadline = time.monotonic() + seconds
        while (remaining := deadline - time.monotonic()) > 0:
            try:
                result = self.status(run_id, min(10, remaining))
            except RuntimeError as error:
                raise RuntimeError(f'Could not read run {run_id}: {error}') from error
            if result['control_state'] != 'running':
                return result
            time.sleep(min(.25, max(0, deadline - time.monotonic())))
        raise RuntimeError(f'Timed out waiting for run {run_id}. Query status or cancel it by ID.')


def load_schematic(path):
    if path.suffix.lower() == '.msch':
        return base64.b64encode(path.read_bytes()).decode('ascii')
    return path.read_text(encoding='utf-8-sig').strip()


def load_steps(path):
    steps = json.loads(path.read_text(encoding='utf-8-sig'))
    if not isinstance(steps, list) or any(not isinstance(step, dict) for step in steps):
        raise ValueError('A control script must contain a JSON array of step objects.')
    for step in steps:
        if 'schematic_file' in step:
            if step.get('action') != 'build' or 'schematic' in step:
                raise ValueError('Use schematic_file on a build step with no inline schematic.')
            step['schematic'] = load_schematic(path.parent / step.pop('schematic_file'))
    return steps


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--root', type=Path, required=True, help='Active world-observer export folder')
    sub = parser.add_subparsers(dest='verb', required=True)
    status = sub.add_parser('status')
    status.add_argument('run_id', nargs='?', default='')
    for verb in ('cancel', 'pause', 'resume'):
        sub.add_parser(verb).add_argument('run_id')
    wait = sub.add_parser('wait')
    wait.add_argument('run_id')
    wait.add_argument('--seconds', type=positive, default=120)
    run = sub.add_parser('run')
    run.add_argument('script', type=Path)
    move = sub.add_parser('move')
    move.add_argument('x', type=float)
    move.add_argument('y', type=float)
    move.add_argument('--radius', type=float, default=.75)
    build = sub.add_parser('build')
    build.add_argument('schematic', type=Path)
    build.add_argument('x', type=int)
    build.add_argument('y', type=int)
    build.add_argument('--turns', type=int, default=0)
    for command in (run, move, build):
        command.add_argument('--world', required=True, help='World ID from read.py status')
        command.add_argument('--wait', type=positive, metavar='SECONDS', help='Wait for completion and report terminal state')
    for command in (move, build):
        command.add_argument('--timeout-ticks', type=int, default=3600)
    args = parser.parse_args()
    client = PlayerControlClient(args.root)
    try:
        if args.verb == 'status':
            result = client.status(args.run_id)
        elif args.verb == 'cancel':
            result = client.cancel(args.run_id)
        elif args.verb == 'pause':
            result = client.pause(args.run_id)
        elif args.verb == 'resume':
            result = client.resume(args.run_id)
        elif args.verb == 'wait':
            result = client.wait(args.run_id, args.seconds)
        else:
            if args.verb == 'run':
                steps = load_steps(args.script)
            else:
                step = dict(action=args.verb, x=args.x, y=args.y, timeout_ticks=args.timeout_ticks)
                if args.verb == 'move':
                    step['radius'] = args.radius
                else:
                    step.update(schematic=load_schematic(args.schematic), turns=args.turns)
                steps = [step]
            result = client.submit(args.world, steps)
            if args.wait is not None:
                result = client.wait(result['run_id'], args.wait)
        print_values(result, None)
    except (OSError, RuntimeError, ValueError) as error:
        parser.exit(1, f'{error}\n')
    if (args.verb == 'wait' or getattr(args, 'wait', None) is not None) and result['control_state'] != 'completed':
        return 1
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
