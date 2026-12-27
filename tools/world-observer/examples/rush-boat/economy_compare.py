"""Run matched Fish economy scenarios and retain one receipt per deadline."""

import argparse
from concurrent.futures import ThreadPoolExecutor, as_completed
import csv
from dataclasses import dataclass
from math import isfinite
import os
from pathlib import Path
import re
import shlex
import subprocess
import sys
from time import monotonic
import tomllib


SOLVER = Path(__file__).resolve().with_name("economy_bound.py")
SOLVER_LIMIT_EXIT = 3  # economy_bound.py's fixed-deadline CLI contract.
RUN_FIELDS = ("case", "seconds", "status", "wall_s", "copper", "peak_item", "peak_per_s", "external", "receipt")
SUMMARY_FIELDS = ("case", "earliest_feasible_s", "gap_to_target_s", "earlier_infeasible_s", "unresolved_s")
PROBE_FIELDS = ("baseline", "probe", "delivery_caps", "baseline_tested_s", "probe_tested_s", "tested_gain_s")


@dataclass(frozen=True)
class Run:
    case: str
    seconds: int
    argv: list[str]


def flags(values):
    if not isinstance(values, list) or not all(isinstance(value, str) for value in values):
        raise ValueError("scenario arguments must be an array of strings")
    reserved = {"--deadline", "--window", "--timeline"}
    if any(value.split("=", 1)[0] in reserved for value in values):
        raise ValueError("--deadline, --window and --timeline are managed by the comparison")
    return values


def read_matrix(path, inputs, selected, deadlines):
    matrix = tomllib.loads(path.read_text())
    target = matrix.get("target")
    if type(target) is not int or target < 1:
        raise ValueError("target must be a positive integer in game seconds")
    common = flags(matrix.get("common", []))
    cases = matrix.get("cases", {})
    if not isinstance(cases, dict) or not cases or set(selected) - cases.keys():
        raise ValueError("select one or more cases listed in the matrix")
    runs = []
    for name, case in cases.items():
        if not re.fullmatch(r"[a-zA-Z0-9][a-zA-Z0-9_-]*", name):
            raise ValueError(f"invalid case name: {name}")
        if selected and name not in selected:
            continue
        if not isinstance(case, dict):
            raise ValueError(f"{name} must be a case table")
        points = deadlines or case.get("deadlines", matrix.get("deadlines", []))
        if not isinstance(points, list) or not points or any(type(point) is not int or point < 1 for point in points):
            raise ValueError(f"{name} needs positive integer deadlines")
        arguments = common + flags(case.get("args", []))
        for point in sorted(set(points)):
            argv = [sys.executable, str(SOLVER), str(inputs), *arguments, "--deadline", str(point), "--timeline"]
            runs.append(Run(name, point, argv))
    return target, runs


def run_one(run, root, cwd, timeout):
    directory = root / run.case / str(run.seconds)
    directory.mkdir(parents=True)
    receipt = directory / "result.tsv"
    diagnostics = directory / "stderr.txt"
    threads = {"OPENBLAS_NUM_THREADS": "1", "OMP_NUM_THREADS": "1"}
    command = shlex.join(["env", *(f"{k}={v}" for k, v in threads.items()), *run.argv])
    (directory / "command.txt").write_text(f"cd {shlex.quote(str(cwd))} && {command}\n")
    start = monotonic()
    try:
        with receipt.open("w") as stdout, diagnostics.open("w") as stderr:
            process = subprocess.run(run.argv, cwd=cwd, env=os.environ | threads, stdout=stdout,
                                     stderr=stderr, timeout=timeout, check=False)
        status = {0: "invalid-receipt", SOLVER_LIMIT_EXIT: "solver-limit"}.get(process.returncode, "error")
    except subprocess.TimeoutExpired:
        status = "wall-timeout"
    elapsed = monotonic() - start
    copper = peak_item = peak = ""
    external = []
    if status == "invalid-receipt":
        rows = [row.split("\t") for row in receipt.read_text().splitlines()]
        # Fixed-deadline CLI emits a single outcome followed by its optional witness.
        outcomes = [row[3] for row in rows if len(row) == 4 and row[2].startswith("poly=")]
        if outcomes == [f"infeasible at {run.seconds}s"] and len(rows) == 1:
            status = "infeasible"
        elif outcomes == [f"{run.seconds}s"]:
            for key, *fields in rows[1:]:
                if key == "construction-paid" and len(fields) == 1:
                    bill = dict(entry.split("=", 1) for entry in fields[0].split(",") if "=" in entry)
                    copper = bill.get("copper", "0.0")
                    status = "feasible"
                elif key == "minimum-peak-return" and len(fields) == 2:
                    peak_item, peak = fields
                    peak = peak.removesuffix("/s")
                elif key == "external-delivery" and len(fields) == 4:
                    item, quantity, first, last = fields
                    external.append(f"{item}={quantity}@{first}..{last}")
    if diagnostics.stat().st_size == 0:
        diagnostics.unlink()
    return (run.case, run.seconds, status, f"{elapsed:.2f}", copper, peak_item, peak,
            ",".join(external), receipt.relative_to(root))


def summarize(rows, target):
    for case in dict.fromkeys(row[0] for row in rows):
        results = [(seconds, status) for name, seconds, status, *_ in rows if name == case]
        best = min((seconds for seconds, status in results if status == "feasible"), default=None)
        lower = max((seconds for seconds, status in results
                     if status == "infeasible" and (best is None or seconds < best)), default="")
        unresolved = ",".join(str(seconds) for seconds, status in results if status not in {"feasible", "infeasible"})
        yield case, best, None if best is None else best - target, lower, unresolved


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("inputs", type=Path, help="native EconomyInputs TSV")
    parser.add_argument("matrix", type=Path, help="shared flags, named cases and deadlines in TOML")
    parser.add_argument("--out", type=Path, required=True, help="new directory for the receipts and summary")
    parser.add_argument("--case", action="append", default=[], help="run only this named case (repeatable)")
    parser.add_argument("--at", type=int, action="append", help="replace the configured deadlines (repeatable)")
    parser.add_argument("--probe", nargs=3, action="append", default=[], metavar=("ITEM", "START", "RATE"),
                        help="add a matched external-delivery case for each selected case and deadline")
    parser.add_argument("--combine-probes", action="store_true", help="also test all probe deliveries together")
    parser.add_argument("--jobs", type=int, default=min(8, os.cpu_count() or 1))
    parser.add_argument("--timeout", type=float, default=90, help="wall-clock seconds per process")
    args = parser.parse_args()
    if args.jobs < 1 or not isfinite(args.timeout) or args.timeout <= 0:
        parser.error("--jobs and --timeout must be positive")
    if args.combine_probes and len({probe[0] for probe in args.probe}) != len(args.probe):
        parser.error("--combine-probes requires distinct items")
    try:
        inputs = args.inputs.resolve(strict=True)
        matrix = args.matrix.resolve(strict=True)
        target, runs = read_matrix(matrix, inputs, args.case, args.at)
        variants = [[probe] for probe in args.probe]
        if args.combine_probes and len(variants) > 1:
            variants.append(args.probe)
        by_case = {run.case for run in runs}
        probes = []
        comparisons = {}
        for index, deliveries in enumerate(variants, 1):
            for run in runs:
                name = f"{run.case}__probe{index}"
                if name in by_case:
                    raise ValueError(f"probe name conflicts with case {name}")
                comparisons[name] = (run.case, ",".join(f"{item}={rate}/s@{start}" for item, start, rate in deliveries))
                flags_for_probe = [flag for probe in deliveries for flag in ("--extra-delivery", *probe)]
                probes.append(Run(name, run.seconds, [*run.argv, *flags_for_probe]))
        runs.extend(probes)
        root = args.out.resolve()
        root.mkdir(parents=True)
    except (OSError, ValueError) as error:
        parser.error(str(error))
    cwd = matrix.parent
    with open(root / "runs.tsv", "w", newline="") as table, ThreadPoolExecutor(args.jobs) as executor:
        writer = csv.writer(table, delimiter="\t", lineterminator="\n")
        writer.writerow(RUN_FIELDS)
        table.flush()
        pending = [executor.submit(run_one, run, root, cwd, args.timeout) for run in runs]
        rows = []
        for future in as_completed(pending):
            row = future.result()
            rows.append(row)
            writer.writerow(row)
            table.flush()
    rows.sort(key=lambda row: (row[0], row[1]))
    with open(root / "summary.tsv", "w", newline="") as summary:
        result = list(summarize(rows, target))
        for stream in (summary, sys.stdout):
            writer = csv.writer(stream, delimiter="\t", lineterminator="\n")
            writer.writerow(SUMMARY_FIELDS)
            writer.writerows(result)
    if comparisons:
        tested = {name: earliest for name, earliest, *_ in result}
        with (root / "probes.tsv").open("w", newline="") as output:
            writer = csv.writer(output, delimiter="\t", lineterminator="\n")
            writer.writerow(PROBE_FIELDS)
            for name, (base, caps) in comparisons.items():
                reference, probe = tested[base], tested[name]
                gain = reference - probe if reference is not None and probe is not None else None
                writer.writerow((base, name, caps, reference, probe, gain))
    return int(any(row[2] not in {"feasible", "infeasible"} for row in rows))


if __name__ == "__main__":
    raise SystemExit(main())
