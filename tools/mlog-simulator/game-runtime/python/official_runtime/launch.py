"""JVM launch, process registry, JSON/world writing and resume checks for official-runtime jobs.

One implementation for every consumer of the shared game runtime (layout search's
GameRuntime, the T5 demand probes). Every child JVM is registered while it runs, so
an interrupted caller can stop all of them with ``cancel_active()``; a timeout kills
the JVM before reporting. Nothing here knows about layouts, cases or probes.
"""
from contextlib import contextmanager
import json
import os
from pathlib import Path
import subprocess
import threading
import time

ROOT = Path(__file__).resolve().parents[5]
JAR = ROOT / 'dependencies/mindustry-runtime/160.8/server-release.jar'
CLASSES = ROOT / 'tmp/mlog-simulator/game-runtime/classes'
# Default flags of one bounded official JVM (one processor unless the caller asks for more).
SERIAL_JVM = ('-XX:+UseSerialGC', '-XX:-UsePerfData')

ACTIVE = set()
ACTIVE_LOCK = threading.Lock()


def classpath(*entries):
    return os.pathsep.join(str(entry) for entry in entries)


def java_command(main, *arguments, classpath, jvm=(), java='java'):
    """``java <jvm flags> -cp <classpath> <main> <arguments>`` as a list of strings."""
    return [java, *jvm, '-cp', str(classpath), main, *map(str, arguments)]


@contextmanager
def registered(process):
    """Keep a live child in the registry for cancel_active()."""
    with ACTIVE_LOCK:
        ACTIVE.add(process)
    try:
        yield process
    finally:
        with ACTIVE_LOCK:
            ACTIVE.discard(process)


def cancel_active():
    """Terminate every registered child that is still running (e.g. on KeyboardInterrupt)."""
    with ACTIVE_LOCK:
        for process in ACTIVE:
            if process.poll() is None:
                process.terminate()


def run_native(command, log_path, timeout, *, cwd=ROOT):
    """Run with stdout+stderr to ``log_path``; -> (returncode, wall seconds).

    A timeout kills the JVM and raises RuntimeError naming the log.
    """
    started = time.monotonic()
    log_path = Path(log_path)
    with log_path.open('w') as log:
        with subprocess.Popen(command, cwd=cwd, stdout=log, stderr=subprocess.STDOUT) as process:
            with registered(process):
                try:
                    process.wait(timeout=timeout)
                except subprocess.TimeoutExpired:
                    process.kill()
                    process.wait()
                    raise RuntimeError(f'Native run exceeded {timeout}s; see {log_path}')
    return process.returncode, time.monotonic() - started


def run_captured(command, *, timeout, check=False, cwd=ROOT):
    """subprocess.run(capture_output=True, text=True) with registration.

    -> CompletedProcess with ``elapsedSeconds``. Timeout kills the JVM and raises
    subprocess.TimeoutExpired; ``check`` raises CalledProcessError, as subprocess.run does.
    """
    started = time.monotonic()
    with subprocess.Popen(command, cwd=cwd, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True) as process:
        with registered(process):
            try:
                stdout, stderr = process.communicate(timeout=timeout)
            except subprocess.TimeoutExpired:
                process.kill()
                process.communicate()
                raise subprocess.TimeoutExpired(command, timeout)
    result = subprocess.CompletedProcess(command, process.returncode, stdout, stderr)
    result.elapsedSeconds = time.monotonic() - started
    if check:
        result.check_returncode()
    return result


def write_json(path, value, *, compact=False):
    """Atomic JSON write (temporary sibling, then replace): indented, or compact one line."""
    path = Path(path)
    text = json.dumps(value, separators=(',', ':')) if compact else json.dumps(value, indent=2)
    temporary = path.with_suffix(path.suffix + '.tmp')
    temporary.write_text(text + '\n', encoding='utf-8')
    temporary.replace(path)


def write_world(path, frames, instances):
    """Shared-world JSON ``{frames, instances}`` read by the T5 SharedFactoryWorld."""
    write_json(path, dict(frames=frames, instances=instances))


def all_exist(paths):
    """Resume check: every receipt of a unit of work is already on disk."""
    return all(Path(p).exists() for p in paths)


def open_manifest(path, spec, resume):
    """Record ``spec`` at ``path`` for a new run, or confirm a resumed run uses the same spec.

    -> True when resuming an existing manifest. A different spec, or an existing
    manifest without ``resume``, stops the run.
    """
    path = Path(path)
    if path.exists():
        if not resume or json.loads(path.read_text()) != spec:
            raise SystemExit('Use a new output directory, or --resume with the same matrix')
        return True
    write_json(path, spec)
    return False
