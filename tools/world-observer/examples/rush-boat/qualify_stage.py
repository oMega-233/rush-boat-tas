"""Check a Fish production stage on the original map against a delivery target."""

import argparse
from concurrent.futures import ThreadPoolExecutor
import csv
import json
from math import ceil, isfinite
import os
from pathlib import Path
import shlex
import subprocess
import sys

from progress import TICKS, amounts, read_quote, read_rows


HERE = Path(__file__).resolve().parent
TAS = HERE.parents[1] / "tas.py"
SAMPLE_TICKS = 2 * TICKS


def capture(argv, output, timeout):
    output.with_suffix(".command").write_text(shlex.join(argv) + "\n")
    with output.open("w") as stdout, output.with_suffix(".err").open("w") as stderr:
        try:
            return subprocess.run(argv, stdout=stdout, stderr=stderr, timeout=timeout).returncode
        except subprocess.TimeoutExpired:
            stderr.write(f"Wall timeout after {timeout:g} seconds\n")
            return None
        except OSError as error:
            stderr.write(f"{error}\n")
            return 126


def measure(stage, item, quote, candidate, control, ready_by, window):
    finish = next((int(row["tick"]) for row in candidate
                   if row["kind"] == "finish" and row["step"] == stage), None)
    if finish is None:
        return {"status": "build-pending"}

    def stocks(rows):
        return {int(row["tick"]): amounts(row["stock"])[item] for row in rows if row["kind"] == "sample"}

    base = stocks(control)
    spent = amounts(quote["materials"])[item]
    delta = {tick: count - base[tick] + spent for tick, count in stocks(candidate).items()
             if tick >= finish and tick in base}
    if not delta:
        return {"status": "window-missing", "finish_s": finish / TICKS}
    first = min((tick for tick, quantity in delta.items() if quantity > 0), default=None)
    start = ceil(max(finish, ready_by * TICKS) / SAMPLE_TICKS) * SAMPLE_TICKS
    points = [start + index * window * TICKS for index in range(3)]
    rates = [(delta[right] - delta[left]) / window if left in delta and right in delta else None
             for left, right in zip(points, points[1:])]
    return {"finish_s": finish / TICKS, "first_net_s": None if first is None else first / TICKS,
            "window_start_s": start / TICKS, "rate_1": rates[0], "rate_2": rates[1]}


def write_summary(root, row):
    fields = ("stage", "item", "mode", "status", "ready_by_s", "target_per_s", "finish_s",
              "first_net_s", "window_start_s", "rate_1", "rate_2", "move_ticks", "build_ticks", "materials",
              "blocked_stage", "queue_shortages")
    with (root / "summary.tsv").open("w", newline="") as output:
        for stream in (output, sys.stdout):
            writer = csv.DictWriter(stream, fields, delimiter="\t", lineterminator="\n")
            writer.writeheader()
            writer.writerow({key: f"{value:.3f}" if isinstance(value, float) else value for key, value in row.items()})
    return 0 if row["status"] == "passed" else 1


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("design", type=Path)
    parser.add_argument("--save", type=Path, required=True)
    parser.add_argument("--spawn", required=True, help="core X,Y")
    parser.add_argument("--stage", required=True, help="last production stage to test")
    parser.add_argument("--item", required=True)
    parser.add_argument("--by", type=int, required=True, help="deadline in game seconds for first observed net delivery")
    parser.add_argument("--rate", type=float, required=True, help="required additional net items per second")
    parser.add_argument("--window", type=int, default=30, help="seconds per measurement window (two windows)")
    parser.add_argument("--until", type=int, help="game seconds, default deadline plus both windows and eight seconds")
    parser.add_argument("--classpath", required=True, help="native ramp probe classpath, excluding probe classes")
    parser.add_argument("--game-jar", type=Path, help="JAR for the offline author")
    parser.add_argument("--component-fixture", help="test-only power source X,Y with prefunded construction")
    parser.add_argument("--timeout", type=float, default=120, help="wall-clock seconds per command")
    parser.add_argument("--out", type=Path, required=True)
    args = parser.parse_args()
    if args.by <= 0 or args.window <= 0 or args.window % 2 or not isfinite(args.rate) or args.rate <= 0:
        parser.error("--by and --rate must be positive and --window must be a positive even number of seconds")
    if not isfinite(args.timeout) or args.timeout <= 0:
        parser.error("--timeout must be positive and finite")
    until = args.until if args.until is not None else args.by + 2 * args.window + 8
    if until <= ceil(args.by / 2) * 2 + 2 * args.window:
        parser.error("--until must include both full measurement windows")
    root = args.out.resolve()
    try:
        root.mkdir(parents=True)
    except OSError as error:
        parser.error(str(error))
    draft = root / "draft"
    row = dict(stage=args.stage, item=args.item, mode="fixture" if args.component_fixture else "finite",
               ready_by_s=args.by, target_per_s=args.rate)
    author = [sys.executable, str(TAS), "draft", str(args.design.resolve()), "--save", str(args.save.resolve()),
              "--spawn", args.spawn, "--through", args.stage, "--out", str(draft)]
    if args.game_jar:
        author.extend(("--game-jar", str(args.game_jar.resolve())))
    status = capture(author, root / "author.txt", args.timeout)
    if status:
        detail = (root / "author.err").read_text()
        row["status"] = ("placement-rejected" if any(term in detail for term in
                         ("Cannot place", "No single waypoint reaches")) else "author-error")
    elif status is None:
        row["status"] = "author-timeout"
    if "status" in row:
        return write_summary(root, row)

    quote = read_quote(draft / "estimate.tsv")[args.stage]
    row.update({field: quote[field] for field in ("move_ticks", "build_ticks", "materials")})
    steps = root / "steps.json"
    classes = root / "classes"
    classes.mkdir()
    commands = [
        ([sys.executable, str(TAS), "check", str(draft / "opening.toml"), "--json"], steps, "route-error"),
        (["javac", "-cp", args.classpath, "-d", str(classes), str(HERE / "native/Haul.java"), str(HERE / "native/EconomyProbe.java")],
         root / "compile.txt", "compile-error"),
    ]
    for argv, output, failure in commands:
        if capture(argv, output, args.timeout) != 0:
            return write_summary(root, dict(row, status=failure))
    prefix = [step for step in json.loads(steps.read_text()) if step["id"] not in {args.stage, args.stage + "-move"}]
    control = root / "control.json"
    control.write_text(json.dumps(prefix or [{"id": "idle", "action": "wait", "ticks": 1}]))

    def probe(name, route):
        argv = ["java", "-XX:-UsePerfData", "-cp", args.classpath + os.pathsep + str(classes),
                "worldobserver.EconomyProbe", str(args.save.resolve()), str(route), str(root / (name + "-game")),
                str(until), args.spawn, "--local-player", "--metrics", str(root / (name + "-metrics.tsv"))]
        if args.component_fixture:
            argv.extend(("--component-fixture", args.component_fixture))
        return capture(argv, root / (name + ".tsv"), args.timeout)

    with ThreadPoolExecutor(2) as executor:
        candidate = executor.submit(probe, "candidate", steps)
        baseline = executor.submit(probe, "control", control)
        # 2 means the route was still pending when the sampled horizon ended.
        candidate_code, control_code = candidate.result(), baseline.result()
    if candidate_code is None or control_code is None:
        return write_summary(root, dict(row, status="probe-timeout"))
    candidate_rows = read_rows(root / "candidate.tsv")
    native_timeout = next((entry["step"] for entry in candidate_rows if entry["kind"] == "timeout"), None)
    if native_timeout is not None:
        metrics = read_rows(root / "candidate-metrics.tsv")
        shortage = next((entry["queue_shortages"] for entry in reversed(metrics)
                         if entry["step"] == native_timeout and entry["queue_shortages"]), "")
        return write_summary(root, dict(row, status="build-timeout", blocked_stage=native_timeout,
                                        queue_shortages=shortage))
    if control_code != 0 or candidate_code not in (0, 2):
        return write_summary(root, dict(row, status="probe-error"))
    row.update(measure(args.stage, args.item, quote, candidate_rows,
                       read_rows(root / "control.tsv"), args.by, args.window))
    if "status" not in row:
        if row["first_net_s"] is None or row["first_net_s"] > args.by:
            row["status"] = "delivery-late"
        elif row["rate_1"] is None or row["rate_2"] is None:
            row["status"] = "window-missing"
        elif min(row["rate_1"], row["rate_2"]) < args.rate:
            row["status"] = "rate-short"
        else:
            row["status"] = "passed"
    return write_summary(root, row)


if __name__ == "__main__":
    raise SystemExit(main())
