#!/usr/bin/env python3
"""Compare native Fish rehearsals against the 6:30 delivery schedule."""

import argparse
from collections import Counter
import csv
from pathlib import Path


TICKS = 60
LAUNCH = 390 * TICKS
CADENCE = (1123, 1125)
SOUTHEAST_CADENCE = (1129, 1130)
HARBOR_STOCK = Counter({
    "lead": 2000, "titanium": 2000, "silicon": 1000, "thorium": 750,
    "phase-fabric": 600, "plastanium": 450,
})
CHECKPOINTS = {
    105: {},
    150: {},
    180: {"silicon": 640, "plastanium": 45},
    270: {"phase-fabric": 304, "plastanium": 442},
    330: {"phase-fabric": 623, "plastanium": 1299},
    370: {},
    390: {},
}
WATCH = ("lead", "titanium", "thorium", "silicon", "phase-fabric", "plastanium")


def amounts(value):
    return Counter({key.strip(): int(count) for key, count in
                    (pair.split("=") for pair in value.split(",") if pair)})


def read_quote(path):
    with path.open() as source:
        for line in source:
            if line.startswith("id\tstand_x\t"):
                break
        else:
            raise ValueError(f"{path} is missing the TAS draft quote header")
        header = line.rstrip("\n").split("\t")
        return {row["id"]: row for row in csv.DictReader(source, header, delimiter="\t")
                if row.get("materials") is not None}


def read_rows(path):
    with path.open() as source:
        return list(csv.DictReader(source, delimiter="\t"))


def timecode(ticks):
    seconds = ticks / TICKS
    return f"{int(seconds // 60)}:{seconds % 60:05.2f}"


def format_amounts(items):
    return " ".join(f"{item}={count}" for item, count in items.items()) or "none"


def summarize(receipt, quote, metrics_path):
    quote = read_quote(quote)
    rows = read_rows(receipt)
    if not rows or rows[0]["kind"] != "sample" or rows[0]["tick"] != "0":
        raise ValueError(f"{receipt} has no opening stock sample")
    metrics = {int(row["tick"]): row for row in read_rows(metrics_path)} if metrics_path.exists() else {}
    initial = amounts(rows[0]["stock"])
    paid = Counter()
    starts = {}
    waits = Counter()
    stalls = []
    launches = []
    cadence = CADENCE
    t4_tick = None
    samples = {}
    incomplete_quotes = set()
    for row in rows:
        kind, stage = row["kind"], row["step"]
        tick = int(row["tick"])
        stock = amounts(row["stock"])
        if kind == "start":
            starts[stage] = tick, stock
        elif kind == "finish" and row["action"] in ("build", "place"):
            if stage == "southeast-t4":
                cadence = SOUTHEAST_CADENCE
                t4_tick = tick
            if stage not in quote:
                incomplete_quotes.add(stage)
                continue
            cost = amounts(quote[stage]["materials"])
            paid.update(cost)
            if all(cost[item] >= needed for item, needed in HARBOR_STOCK.items()):
                t4_tick = tick
            if stage in starts:
                start, opening_stock = starts[stage]
                ideal_ticks = max(int(quote[stage]["build_ticks"]), int(quote[stage]["move_ticks"]))
                stalls.append((tick - start - ideal_ticks, stage, cost - opening_stock))
        elif kind == "sample":
            samples[tick] = stock, (stock + paid - initial), stage
            if row["action"] and not row["action"].startswith("mining-"):
                reason = row["action"]
                if reason.startswith("Core ") and "/" in reason:
                    reason = reason.rsplit(" ", 1)[0]
                waits[(stage, reason)] += 1
        elif kind == "sei":
            launches.append(tick)

    print(receipt)
    tail = int(rows[-1]["tick"])
    if launches:
        delta = (launches[0] - LAUNCH) / TICKS
        intervals = [b - a for a, b in zip(launches, launches[1:])]
        in_range = sum(cadence[0] <= gap <= cadence[1] for gap in intervals[:2])
        print(f"  First Sei {timecode(launches[0])} ({delta:+.2f}s from 6:30)")
        print(f"  First two follow-up intervals: "
              f"{', '.join(f'{gap / TICKS:.2f}s' for gap in intervals[:2]) or 'unobserved'}"
              f" | {in_range}/2 at native full rate")
        print("  Sustained supply requires per-cycle consumption and replenishment evidence.")
    else:
        print(f"  First Sei unobserved through {timecode(tail)}")
    print(f"  T4 construction: {timecode(t4_tick) if t4_tick is not None else 'unobserved'}")
    if incomplete_quotes:
        print(f"  Missing cost quotes: {', '.join(sorted(incomplete_quotes))}")
    print("  Checkpoints: core stock, gross delivery floor vs 85% model, native installed/active sites")
    for second, target in CHECKPOINTS.items():
        deadline = second * TICKS
        tick = max((tick for tick in samples if deadline - 120 < tick <= deadline), default=None)
        if tick is None or deadline > tail:
            continue
        stock, gross, stage = samples[tick]
        measured = metrics.get(tick)
        sample_time = f" (sample {timecode(tick)})" if tick != deadline else ""
        print(f"  {timecode(deadline)}{sample_time}  {stage or 'route finished'}")
        print(f"    Core  {format_amounts({item: stock[item] for item in WATCH})}")
        if target and not incomplete_quotes:
            print("    Gross " + " ".join(f"{item}={gross[item]}/{value} (-{max(0, value - gross[item])})"
                                         for item, value in target.items()))
        if measured is not None:
            bank_target = 12 if second == 105 else 24
            built = int(measured["small_silicon"].split("/")[0])
            print(f"    Small silicon {measured['small_silicon']} (-{max(0, bank_target - built)} installed)"
                  f" | phase {measured['phase']} | plastics {measured['plastics']}"
                  f" | T4 {measured['t4']} | power {measured['power_in']}/{measured['power_demand']} per tick")
            if measured.get("site_shortages"):
                print(f"    Idle-site item shortages  {format_amounts(amounts(measured['site_shortages']))}")
        if second in (330, 370, 390) and (t4_tick is None or t4_tick > tick):
            print(f"    Full T4 bill minus core stock  {format_amounts(HARBOR_STOCK - stock)}")
    if not metrics:
        print(f"  Native site and power evidence unavailable ({metrics_path.name}).")
    stalls = [entry for entry in stalls if entry[0] > 0]
    if stalls:
        print("  Largest gaps above nominal movement or construction time:")
        for extra, stage, shortage in sorted(stalls, reverse=True)[:4]:
            print(f"    {extra / TICKS:7.2f}s  {stage} | full bill shortage at queue entry: "
                  f"{format_amounts(shortage)}")
    queue = Counter((row["step"], row["queue_shortages"]) for row in metrics.values()
                    if row.get("queue_shortages"))
    if queue:
        print("  In-range queue shortages sampled every 2s:")
        for (stage, materials), count in queue.most_common(4):
            print(f"    ~{count * 2:3}s  {stage} | {materials}")
    if waits:
        print("  Pre-submission gate waits sampled every 2s:")
        for (stage, reason), count in waits.most_common(4):
            print(f"    ~{count * 2:3}s  {stage} | {reason}")
    if rows[-1]["kind"] in ("pending", "timeout"):
        print(f"  {rows[-1]['kind']} at {timecode(tail)}  {rows[-1]['step']}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--run", nargs=2, action="append", required=True, type=Path,
                        metavar=("REPLAY.tsv", "DRAFT_QUOTE.txt"))
    args = parser.parse_args()
    for replay, quote in args.run:
        summarize(replay, quote, replay.with_name(f"{replay.stem}-metrics.tsv"))


if __name__ == "__main__":
    main()
