#!/usr/bin/env python3
"""Request local Mindustry observations or query published observer evidence."""
import argparse
import csv
from math import hypot, isfinite
import os
from pathlib import Path, PurePosixPath
import re
import sys
import time
from typing import NamedTuple
import uuid


TABLES = {
    'units': 'Resident units and their controllers',
    'buildings': 'Buildings, configuration and sensor values',
    'processors': 'Logic processors and their state',
    'vars': 'Nonconstant processor variables',
    'contents': 'Nonzero building inventories',
    'players': 'Resident players',
    'links': 'Stored links, target blocks and validity',
    'construct': 'Construction sites',
    'memory': 'Nonzero memory entries',
    'turrets': 'Turret targeting, ammo and logic control',
    'plans': 'Unit build and team rebuild queues',
    'power': 'Power graphs touched by the capture',
    'cores': 'Team core inventories touched by the capture',
    'rules': 'Global and per-team rules',
    'bullets': 'Resident bullet samples',
    'state': 'World state and capture coverage',
    'meta': 'Snapshot metadata',
}
CONTROL_RESULTS = {'capture': {'captured'}, 'start': {'started'}, 'stop': {'stopped'},
                   'save': {'saved'}, 'flight': {'flight:on', 'flight:off'},
                   **dict.fromkeys(('control-run', 'control-status', 'control-cancel', 'control-estimate',
                                    'control-pause', 'control-resume'), {'controlled'})}
EVENT_FIELDS = ['seq', 'wall_ms', 'tick', 'phase', 'event', 'entity', 'before', 'after', 'detail']
REQUEST_ID = re.compile(r'[0-9a-f]{32}')
LEGACY_CAPTURE_ID = re.compile(r'[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}')
ESCAPES = {'\\': '\\', 't': '\t', 'r': '\r', 'n': '\n'}


class Snapshot(NamedTuple):
    session: Path
    directory: Path
    source: str


def encode(value):
    return str(value).replace('\\', '\\\\').replace('\t', '\\t').replace('\r', '\\r').replace('\n', '\\n')


def decode(value):
    return re.sub(r'\\([\\trn])', lambda match: ESCAPES[match[1]], value)


def parse_table(text):
    if not text:
        raise RuntimeError('TSV has no header')
    lines = text.removesuffix('\n').split('\n')
    fields = [decode(value) for value in lines[0].rstrip('\r').split('\t')]
    records = []
    for number, line in enumerate(lines[1:], 2):
        values = line.rstrip('\r').split('\t')
        if len(values) != len(fields):
            raise RuntimeError(f'TSV row {number} has {len(values)} columns; expected {len(fields)}')
        records.append(dict(zip(fields, map(decode, values))))
    return fields, records


def rows(text):
    return parse_table(text)[1]


def key_values(path):
    return {row['key']: row['value'] for row in rows(path.read_text(encoding='utf-8'))}


def observer_state(root):
    try:
        return key_values(root / 'observer-status.tsv')
    except FileNotFoundError:
        return {}


def relative_path(root, value):
    """Resolve the POSIX path recorded by the observer on any host."""
    path = PurePosixPath(value)
    if not path.parts or path.is_absolute() or '..' in path.parts or '\\' in value or ':' in value:
        raise RuntimeError(f'Invalid observer-relative path: {value!r}')
    return root.joinpath(*path.parts)


def session(root):
    return relative_path(root, (root / 'latest-session.txt').read_text(encoding='utf-8').strip())


def selected_path(root, value):
    path = Path(value).expanduser()
    return (path if path.is_absolute() or root is None else root / path).resolve()


def request_receipt(root, request):
    receipt = key_values(root / 'receipts' / f'{request}.tsv')
    if receipt.get('request') != request:
        raise RuntimeError(f'Receipt ID does not match request {request}')
    return receipt


def snapshot_location(root=None, generation=None, session_path=None, bundle=None):
    if bundle is not None:
        return Snapshot(bundle, bundle / 'snapshot', 'frozen')
    if generation is not None:
        raw = str(generation)
        if root is not None and REQUEST_ID.fullmatch(raw):
            receipt = request_receipt(root, raw)
            if receipt.get('result') != 'captured' or 'snapshot' not in receipt:
                raise RuntimeError(f'Request {raw} did not publish a snapshot (result={receipt.get("result")})')
            directory = relative_path(root, receipt['snapshot'])
        else:
            directory = selected_path(root, generation)
        current = directory.parent.parent if directory.parent.name in {'snapshots', 'captures'} else directory
        return Snapshot(current, directory, 'selected')
    current = selected_path(root, session_path) if session_path is not None else session(root)
    latest = (current / 'latest.txt').read_text(encoding='utf-8').strip()
    return Snapshot(current, relative_path(current, latest), 'selected' if session_path else 'live')


def read_snapshot(root, generation, session_path, bundle, load):
    """Run a narrow read against one complete generation, retrying a rotating pointer."""
    for _ in range(4):
        source = None
        try:
            source = snapshot_location(root, generation, session_path, bundle)
            meta = key_values(source.directory / 'meta.tsv')
            return source, meta, load(source, meta)
        except FileNotFoundError as error:
            if generation is not None or bundle is not None:
                raise RuntimeError(f'Fixed snapshot evidence is missing: {error.filename}') from error
            if source is not None and (source.directory / 'meta.tsv').is_file():
                try:
                    if source == snapshot_location(root, generation, session_path, bundle):
                        raise RuntimeError(f'Snapshot has no {Path(error.filename).name}: {source.directory}') from error
                except FileNotFoundError:
                    pass
    raise RuntimeError('No complete snapshot is available. Enter a world and capture a snapshot.')


def snapshot(root):
    """Read one generation as text for callers that need every snapshot table."""
    def load(source, _):
        files = [*source.directory.glob('*.tsv'), source.directory / 'summary.txt']
        return {file.name: file.read_text(encoding='utf-8') for file in files}

    source, _, data = read_snapshot(root, None, None, None, load)
    return source.session, source.directory, data


def report(values, stream=sys.stderr):
    for key, value in values.items():
        print(f'{key}={encode(value)}', file=stream)


def print_table(fields, records, output, limit=None):
    if output == 'csv':
        writer = csv.DictWriter(sys.stdout, fieldnames=fields, lineterminator='\r\n')
        writer.writeheader()
        writer.writerows(records[:limit])
    else:
        print('\t'.join(map(encode, fields)))
        for line in records[:limit]:
            print('\t'.join(encode(line[field]) for field in fields))
    if limit is not None:
        report({'rows_matched': len(records), 'rows_shown': min(len(records), limit),
                'rows_omitted': max(len(records) - limit, 0)})


def print_values(values, output):
    if output is None:
        report(values, sys.stdout)
    else:
        print_table(['key', 'value'], [{'key': key, 'value': value} for key, value in values.items()], output)


def coords(value):
    if not re.fullmatch(r'-?\d+,-?\d+', value):
        raise argparse.ArgumentTypeError('expected tile coordinates X,Y')
    x, y = value.split(',')
    return int(x), int(y)


def positive(value):
    result = float(value)
    if not isfinite(result) or result <= 0:
        raise argparse.ArgumentTypeError('expected a positive number')
    return result


def nonnegative_int(value):
    result = int(value)
    if result < 0:
        raise argparse.ArgumentTypeError('expected a nonnegative integer')
    return result


def scope_text(args):
    at, radius, interval = getattr(args, 'at', None), getattr(args, 'radius', None), getattr(args, 'interval_ms', None)
    if at is None:
        if radius is not None or interval is not None:
            raise RuntimeError('--radius and --interval-ms require --at')
        return ''
    result = f'at={at[0]},{at[1]};radius={10 if radius is None else radius}'
    if interval is not None:
        if not 100 <= interval <= 1000:
            raise RuntimeError('--interval-ms must be between 100 and 1000')
        result += f';interval_ms={interval}'
    return result


def supports_receipts(state):
    version = re.match(r'^(\d+)\.(\d+)', state.get('version', ''))
    return state.get('request_protocol') == '1' or bool(version and tuple(map(int, version.groups())) >= (0, 4))


def send_request(root, text, request=None):
    directory = root if request is None else root / 'requests'
    directory.mkdir(parents=True, exist_ok=True)
    temporary = directory / f'.{uuid.uuid4().hex}.tmp'
    try:
        temporary.write_bytes(text.encode('utf-8'))
        if request is not None:
            os.replace(temporary, directory / f'{request}.request')
        else:
            # A legacy client has one mailbox. Publish atomically without replacing a pending request.
            target = root / 'capture.request'
            if os.name == 'nt':
                temporary.rename(target)
            else:
                os.link(temporary, target)
    finally:
        temporary.unlink(missing_ok=True)


def check_result(result, command, request):
    status = result.get('result', 'missing')
    if status not in CONTROL_RESULTS[command]:
        detail = result.get('detail', 'Open a world first.' if status == 'no-world' else '')
        raise RuntimeError(f'{command} request {request}: {status}' + (f' ({detail})' if detail else ''))


def wait_receipt(root, command, request, deadline):
    while time.monotonic() < deadline:
        try:
            receipt = request_receipt(root, request)
        except FileNotFoundError:
            time.sleep(.05)
            continue
        if receipt.get('command') != command:
            raise RuntimeError(f'Receipt command does not match {command} request {request}')
        check_result(receipt, command, request)
        required = {'capture': {'snapshot', 'session'}, 'save': {'save'}}.get(command, set())
        if not required <= receipt.keys():
            raise RuntimeError(f'{command} request {request} has no published {", ".join(sorted(required - receipt.keys()))}')
        for key in ('snapshot', 'session', 'save', 'terrain'):
            if receipt.get(key):
                receipt[key] = str(relative_path(root, receipt[key]))
        return receipt
    raise RuntimeError(f'Timed out waiting for {command} request {request}; see receipts/{request}.tsv.')


def file_signature(path):
    try:
        stat = path.stat()
    except FileNotFoundError:
        return None
    return stat.st_dev, stat.st_ino, stat.st_size, stat.st_mtime_ns, stat.st_ctime_ns


def retained_snapshots(current):
    return (path for path in (current / 'snapshots').glob('*') if re.fullmatch(r'[0-9]+', path.name))


def legacy_capture(root, token):
    try:
        current = session(root)
        pointer = (current / 'latest.txt').read_text(encoding='utf-8').strip()
    except FileNotFoundError:
        return None
    latest = relative_path(current, pointer)
    for candidate in (latest, *retained_snapshots(current)):
        try:
            meta = key_values(candidate / 'meta.tsv')
        except FileNotFoundError:
            continue
        if meta.get('reason') == 'request:' + token:
            return candidate, current, meta
    return None


def legacy_control(root, command, argument, request, deadline):
    if any(char in argument for char in '\t\r\n'):
        raise RuntimeError('Legacy request arguments must fit on a single line without tabs.')
    token = f'{request} {argument}' if command == 'capture' else request
    message = token if command == 'capture' else f'{command}\t{argument}\t{token}'
    while time.monotonic() < deadline:
        try:
            if command == 'save':
                before = {path.name: file_signature(path) for path in (root / 'saves').glob('*.msav')}
            send_request(root, message)
            break
        except FileExistsError:
            time.sleep(.05)
    else:
        raise RuntimeError(f'Legacy mailbox is busy; {command} request {request} was not submitted.')

    acknowledgement = None
    while time.monotonic() < deadline:
        state = observer_state(root)
        if state.get('request') == token:
            acknowledgement = state
            status = state.get('result', '')
            if command == 'save' and status.startswith('saved:'):
                target = root / 'saves' / status[6:].replace('\\', '/').rsplit('/', 1)[-1]
                acknowledgement = {'result': 'saved', 'save': str(target), 'game_path': status[6:]}
            check_result(acknowledgement, command, request)
        if command == 'capture':
            found = legacy_capture(root, token)
            if found is not None:
                directory, current, meta = found
                result = {key: meta[key] for key in ('schema', 'generation', 'wall_ms', 'tick', 'role') if key in meta}
                return {'request': request, 'command': command, 'result': 'captured', 'snapshot': str(directory),
                        'session': str(current), **result}
        elif acknowledgement is not None:
            if command == 'save':
                target = Path(acknowledgement['save'])
                signature = file_signature(target)
                if signature is not None and signature != before.get(target.name):
                    return {'request': request, 'command': command, **acknowledgement}
            else:
                return {'request': request, 'command': command, **{key: acknowledgement[key]
                        for key in ('result', 'mode', 'record_until_ms') if key in acknowledgement}}
        time.sleep(.05)
    if command == 'save' and acknowledgement is not None:
        raise RuntimeError(f'Legacy save request {request} was acknowledged, but no fresh save appeared at {target}.')
    raise RuntimeError(f'Timed out waiting for legacy {command} request {request}; check that the game is running.')


def control(root, args):
    command = args.command
    if command == 'flight' and args.mode == 'status':
        try:
            print_values(key_values(root / 'flight' / 'status.tsv'), args.format)
        except FileNotFoundError as error:
            raise RuntimeError('No flight recorder status. Enter a world with World Observer 0.3.0 or later.') from error
        return
    arguments = {'capture': 'note', 'start': 'seconds', 'flight': 'mode', 'save': 'name'}
    argument = str(getattr(args, arguments.get(command, ''), '0'))
    if command == 'start' and args.seconds <= 0:
        raise RuntimeError('--seconds must be positive')
    scope = scope_text(args)
    state = observer_state(root)
    request = uuid.uuid4().hex
    deadline = time.monotonic() + args.timeout
    if supports_receipts(state):
        fields = [command, encode(argument)]
        if scope:
            fields.append(encode(scope))
        send_request(root, '\t'.join(fields), request)
        result = wait_receipt(root, command, request, deadline)
    else:
        if scope:
            raise RuntimeError('Scoped snapshots require World Observer 0.4.0 or later.')
        if command in {'start', 'stop'} and not state:
            raise RuntimeError('Recording controls require World Observer 0.2.0 or later.')
        result = legacy_control(root, command, argument, request, deadline)
    print_values(result, args.format)


def complete_event_bytes(content):
    return content[:content.rfind(b'\n') + 1]


def read_events(source, meta, args):
    fields = EVENT_FIELDS
    records = []
    first = last = None
    gaps = []
    event_types = set(args.event.split(',')) if args.event else None
    try:
        manifest = {row['file']: row['state'] for row in rows((source.session / 'events-freeze.tsv').read_text(encoding='utf-8'))}
    except FileNotFoundError:
        manifest = {}
    has_header = False
    for file in sorted(source.session.glob('events-[0-9]*.tsv')):
        try:
            raw = file.read_bytes()
        except FileNotFoundError:
            manifest[file.name] = 'missing'
            continue
        complete = complete_event_bytes(raw)
        if len(complete) != len(raw):
            manifest[file.name] = 'partial'
        if not complete:
            continue
        has_header = True
        fields, segment = parse_table(complete.decode('utf-8'))
        for row in segment:
            seq = int(row['seq'])
            if first is None:
                first = seq
            if seq <= args.since:
                last = seq
                continue
            expected = max(args.since, last or 0) + 1
            if seq > expected:
                gaps.append((expected, seq - 1))
            last = seq
            if (event_types is None or row['event'] in event_types) and (not args.entity or row['entity'] == args.entity):
                records.append(row)
    snapshot_seq = int(meta['event_seq']) if 'event_seq' in meta else None
    if snapshot_seq is not None and max(args.since, last or 0) < snapshot_seq:
        gaps.append((max(args.since, last or 0) + 1, snapshot_seq))
    missing = sum(state == 'missing' for state in manifest.values())
    partial = sum(state == 'partial' for state in manifest.values())
    if first is None and (missing or not has_header and not partial and snapshot_seq != 0):
        status = 'missing'
    elif missing or gaps:
        status = 'gaps'
    elif partial:
        status = 'partial'
    else:
        status = 'empty' if first is None else 'available'
    coverage = {'event_coverage': status,
                'event_since_exclusive': args.since, 'event_first_retained': '' if first is None else first,
                'event_last_retained': '' if last is None else last,
                'snapshot_event_seq': '' if snapshot_seq is None else snapshot_seq,
                'event_missing_segments': missing, 'event_partial_segments': partial, 'event_gap_count': len(gaps)}
    if gaps:
        coverage['event_gap_ranges'] = ','.join(f'{start}-{end}' for start, end in gaps[:8])
    if 'dropped_events' in meta:
        coverage['snapshot_dropped_events'] = meta['dropped_events']
    return fields, records, coverage


def row_coordinates(record, anchor):
    if anchor and anchor in record:
        match = re.fullmatch(r'b:(-?\d+),(-?\d+)', record[anchor])
        return tuple(map(int, match.groups())) if match else None
    if record.get('x') and record.get('y'):
        return float(record['x']), float(record['y'])
    return None


def filter_table(records, fields, args):
    type_field = {'units': 'type', 'bullets': 'type', 'contents': 'kind', 'vars': 'type',
                  'construct': 'current', 'rules': 'type'}.get(args.command, 'block')
    name_field = {'rules': 'key', 'state': 'key', 'meta': 'key'}.get(args.command, 'name')
    id_field = {'power': 'graph_id'}.get(args.command, 'id')
    filters = {'type': type_field, 'team': 'team', 'id': id_field, 'name': name_field, 'owner': 'owner'}
    expected = {field: getattr(args, option) for option, field in filters.items() if getattr(args, option) is not None}
    if expected.keys() - set(fields):
        raise RuntimeError(f'{args.command} has no {", ".join(sorted(expected.keys() - set(fields)))} column for this filter')
    at, target, radius = args.at, args.target_at, args.radius or 0
    if radius and at is None:
        raise RuntimeError('--radius requires --at')
    anchor = 'processor' if 'processor' in fields else 'ref' if 'ref' in fields and 'x' not in fields else None
    if at is not None and not anchor and not {'x', 'y'} <= set(fields):
        raise RuntimeError(f'{args.command} has no coordinates for --at')
    matches = []
    for row in records:
        if any(row[key] != value for key, value in expected.items()):
            continue
        if target is not None and row_coordinates(row, None) != target:
            continue
        if at is not None:
            position = row_coordinates(row, anchor)
            if position is None or hypot(position[0] - at[0], position[1] - at[1]) > radius:
                continue
        matches.append(row)
    return matches


def snapshot_status(root, source, meta):
    try:
        status = (source.session / 'status.txt').read_text(encoding='utf-8').splitlines()
    except FileNotFoundError:
        status = []
    state = observer_state(root) if root is not None else {}
    info = {'source': source.source, 'session': source.session, 'snapshot': source.directory}
    session_state = status[0] if status else 'unknown'
    info['snapshot_session_state'] = session_state
    if len(status) > 1:
        info['snapshot_session_end'] = status[1]
    if source.source == 'live':
        different_world = meta.get('world_id') and state.get('world_id') and meta['world_id'] != state['world_id']
        info['snapshot_freshness'] = 'stale' if different_world or session_state == 'ended' else (
            'current' if session_state == 'recording' else 'unknown')
    else:
        info['snapshot_freshness'] = 'historical' if source.source == 'frozen' or session_state == 'ended' else 'selected'
    for key in ('schema', 'generation', 'world_id', 'role', 'wall_ms', 'tick', 'scope', 'coverage'):
        if key in meta:
            info[f'snapshot_{key}'] = meta[key]
    if 'wall_ms' in meta:
        info['age_seconds'] = round(time.time() - int(meta['wall_ms']) / 1000, 2)
    return info


def history(source, args):
    fields = ['snapshot', 'generation', 'wall_ms', 'tick', 'role', 'schema', 'phase', 'reason', 'scope', 'pinned']
    paths = [source.directory]
    if source.source != 'frozen':
        paths.extend(retained_snapshots(source.session))
        paths.extend(path for path in (source.session / 'captures').glob('*')
                     if REQUEST_ID.fullmatch(path.name) or LEGACY_CAPTURE_ID.fullmatch(path.name))
    records = []
    missing = 0
    for path in dict.fromkeys(paths):
        try:
            meta = key_values(path / 'meta.tsv')
        except (FileNotFoundError, NotADirectoryError):
            missing += 1
            continue
        pinned = path.parent.name == 'captures' or meta.get('reason', '').startswith('request:') and source.source == 'frozen'
        records.append({'snapshot': str(path), **{key: meta.get(key, '') for key in fields[1:-1]},
                        'pinned': 'yes' if pinned else 'no'})
    records.sort(key=lambda row: (int(row['generation'] or 0), int(row['wall_ms'] or 0)), reverse=True)
    report({'history_entries': len(records), 'history_pinned': sum(row['pinned'] == 'yes' for row in records),
            'history_unavailable': missing, 'history_oldest_wall_ms': records[-1]['wall_ms'] if records else '',
            'history_latest_wall_ms': records[0]['wall_ms'] if records else ''})
    print_table(fields, records, args.format, args.limit)


def run_query(root, args):
    selection = root, args.snapshot, args.session, args.dir
    if args.command == 'status':
        state = observer_state(root) if root is not None and not args.snapshot and not args.session else {}
        if state and not (root / 'latest-session.txt').exists():
            print_values({**state, 'snapshot_state': 'missing'}, args.format)
            if args.format is None:
                print('No snapshot recorded. Use capture for one snapshot or start for timed recording.')
            return
        source, meta, summary = read_snapshot(*selection, lambda source, _: (source.directory / 'summary.txt').read_text(encoding='utf-8'))
        info = snapshot_status(root, source, meta)
        if root is not None and source.source == 'live' and (root / 'error.txt').exists():
            info['export_error'] = (root / 'error.txt').read_text(encoding='utf-8').strip()
        if args.format is None:
            print(summary, end='')
        print_values({**state, **info}, args.format)
        return
    if args.command == 'history':
        source = snapshot_location(*selection)
        report({'source': source.source, 'session': source.session})
        history(source, args)
        return
    if args.command == 'code':
        filename = f'{args.at[0]}-{args.at[1]}.mlog'
        source, meta, code = read_snapshot(*selection, lambda source, _: (source.directory / 'code' / filename).read_bytes())
        report(snapshot_status(root, source, meta))
        sys.stdout.buffer.write(code)
        return
    if args.command == 'events':
        source, meta, (fields, records, coverage) = read_snapshot(*selection, lambda source, meta: read_events(source, meta, args))
        report({**snapshot_status(root, source, meta), **coverage})
    else:
        filename = ('variables' if args.command == 'vars' else args.command) + '.tsv'

        def load_table(source, meta):
            fields, records = parse_table((source.directory / filename).read_text(encoding='utf-8'))
            coverage = {}
            if args.command == 'plans' and {'plans', 'plans_written'} <= meta.keys():
                coverage = {key: meta[key] for key in ('plans', 'plans_written')}
                coverage['table_truncated'] = 'yes' if int(meta['plans_written']) < int(meta['plans']) else 'no'
            if args.command == 'bullets':
                state = key_values(source.directory / 'state.tsv')
                coverage = {key: state[key] for key in ('bullets_scope', 'bullets_total', 'bullets_matched',
                                                        'bullets_written', 'bullets_cap') if key in state}
                if {'bullets_written', 'bullets_matched'} <= coverage.keys():
                    coverage['table_truncated'] = 'yes' if int(coverage['bullets_written']) < int(coverage['bullets_matched']) else 'no'
            return fields, filter_table(records, fields, args), coverage

        source, meta, (fields, records, coverage) = read_snapshot(*selection, load_table)
        report({**snapshot_status(root, source, meta), **coverage})
    print_table(fields, records, args.format, args.limit)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--root', type=Path, help='Live world-observer export folder')
    select = parser.add_mutually_exclusive_group()
    select.add_argument('--snapshot', help='Fixed generation path or (with --root) capture request ID')
    select.add_argument('--session', type=Path, help='Session directory, optionally relative to --root')
    select.add_argument('--dir', type=Path, help='Preserved freeze.py bundle')
    parser.add_argument('--format', choices=['tsv', 'csv'], help='Structured output format (table default: escaped TSV)')
    parser.add_argument('--limit', type=nonnegative_int, default=100)
    commands = parser.add_subparsers(dest='command', required=True)
    commands.add_parser('status')
    commands.add_parser('history', help='Retained snapshots in the selected session, newest first')
    capture = commands.add_parser('capture', help='Request one published snapshot')
    capture.add_argument('--note', default='agent snapshot')
    start = commands.add_parser('start', help='Start a timed detailed recording')
    start.add_argument('--seconds', type=int, default=120)
    start.add_argument('--interval-ms', type=int, help='Scoped sampling interval between 100 and 1000 ms')
    for command in (capture, start):
        command.add_argument('--at', type=coords, help='Capture center in tiles')
        command.add_argument('--radius', type=nonnegative_int, help='Scope radius in tiles (default: 10 with --at)')
        command.add_argument('--timeout', type=positive, default=10)
    stop = commands.add_parser('stop', help='Stop the detailed recording')
    stop.add_argument('--timeout', type=positive, default=10)
    for name, help_text in TABLES.items():
        command = commands.add_parser(name, help=help_text)
        command.add_argument('--type')
        command.add_argument('--team')
        command.add_argument('--id')
        command.add_argument('--name')
        command.add_argument('--owner', help='Owner reference, e.g. u:123, b:10,20 or team:1')
        command.add_argument('--at', type=coords, help='Row or processor coordinates in tiles')
        command.add_argument('--radius', type=positive, help='Include nearby rows within this tile radius')
        if name == 'links':
            command.add_argument('--target-at', type=coords, help='Exact linked tile coordinates')
        else:
            command.set_defaults(target_at=None)
    events = commands.add_parser('events')
    events.add_argument('--since', type=nonnegative_int, default=0, help='Exclusive event sequence cursor')
    events.add_argument('--event', help='Comma-separated event names')
    events.add_argument('--entity', help='Exact entity reference')
    save = commands.add_parser('save', help='Write a save of the current world')
    save.add_argument('--name', default='', help='Save name without .msav (default: timestamp)')
    save.add_argument('--timeout', type=positive, default=20)
    flight = commands.add_parser('flight', help='Always-on flight recorder controls')
    flight.add_argument('mode', nargs='?', default='status', choices=['status', 'on', 'off', 'reload'])
    flight.add_argument('--timeout', type=positive, default=10)
    code = commands.add_parser('code')
    code.add_argument('--at', type=coords, required=True)
    args = parser.parse_args()
    root = args.root.expanduser().resolve() if args.root is not None else None
    args.dir = args.dir.expanduser().resolve() if args.dir is not None else None
    if args.command in CONTROL_RESULTS:
        if root is None or args.snapshot or args.session or args.dir:
            parser.error(f'{args.command} requires only a live --root')
        control(root, args)
    else:
        if not (root or args.snapshot or args.session or args.dir):
            parser.error('select evidence with --root, --snapshot, --session or --dir')
        if root is not None and args.dir is not None:
            parser.error('--dir selects a standalone bundle')
        run_query(root, args)


if __name__ == '__main__':
    try:
        main()
    except (OSError, RuntimeError, ValueError) as error:
        raise SystemExit(str(error)) from error
