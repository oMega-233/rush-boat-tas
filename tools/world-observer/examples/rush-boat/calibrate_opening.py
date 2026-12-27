"""Fit effective machine-to-core curves for Fish SW openings through s014."""
import argparse
import csv
from pathlib import Path

import numpy as np
from scipy.signal import correlate


PRODUCERS = {
    "mechanical-drill": "copper",
    "silicon-smelter": "silicon",
    "graphite-press": "graphite",
    "kiln": "metaglass",
    "pneumatic-drill": "titanium",
    "laser-drill": "thorium",
}


def read_ledger(path, until):
    built = {item: [] for item in PRODUCERS.values()}
    arrivals = {item: np.zeros(until + 1) for item in built}
    with path.open() as source:
        for row in csv.DictReader(source, delimiter="\t"):
            tick = int(row["tick"])
            if tick > until:
                break
            name = row["name"]
            # The opening thermal refund precedes every producer.
            if row["event"] == "in" and name in arrivals and built[name]:
                arrivals[name][tick] += int(row["amount"])
            if row["event"] == "built" and name in PRODUCERS:
                if name == "mechanical-drill":
                    x, y = int(row["x"]), int(row["y"])
                    if not (x >= 66 and y >= 34 or x >= 34 and y >= 66):
                        continue
                # The eastern steam starter also uses a pneumatic coal drill.
                if name == "pneumatic-drill" and int(row["x"]) > 26:
                    continue
                built[PRODUCERS[name]].append(tick)
    return {item: (np.array(ticks), arrivals[item].cumsum()) for item, ticks in built.items()}


def exposure(ticks, length):
    # A machine completed at tick t contributes its first machine-tick at t+1.
    installed = np.bincount(ticks, minlength=length).cumsum()
    return (installed.cumsum() - installed) / 60


def fit(ticks, observed):
    """Least squares over integer lag ticks and a common per-machine rate."""
    seconds = exposure(ticks, len(observed))
    lags = np.arange(len(observed) - ticks[-1] - 1)
    cross = correlate(observed, seconds, "full")[len(seconds) - 1:][:len(lags)]
    square = np.cumsum(seconds ** 2)[len(seconds) - 1 - lags]
    best = np.argmax(cross ** 2 / square)
    return int(best), cross[best] / square[best]


def predict(ticks, length, lag, rate):
    return rate * exposure(ticks, length)[np.maximum(0, np.arange(length) - lag)]


def forecast_error(observed, prediction, first, interval):
    """Predict new receipts since each checkpoint, using only past totals."""
    error = (observed - prediction)[first:]
    anchors = np.arange(len(error)) // interval * interval
    return abs(error - error[anchors])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("training", type=Path)
    parser.add_argument("validation", type=Path)
    parser.add_argument("--seconds", type=int, default=180)
    parser.add_argument("--checkpoint-seconds", type=int, default=5,
                        help="reset cumulative forecasts to known receipts at this interval")
    parser.add_argument("--manual-copper", action="store_true",
                        help="skip copper if either replay includes player mining")
    args = parser.parse_args()
    if args.checkpoint_seconds <= 0:
        parser.error("checkpoint interval must be positive")
    train, test = [read_ledger(path, args.seconds * 60) for path in (args.training, args.validation)]
    print("item\tsites\tfirst_lag_ticks\tfit_lag_ticks\trate_per_site_s\tmae_items\tbatch_mae_items\tmax_error_items\tcheckpoint_mae_items")
    for item, (starts, received) in train.items():
        if args.manual_copper and item == "copper":
            continue
        ticks, actual = test[item]
        if not len(starts) or len(starts) != len(ticks) or not received[-1] or not actual[-1]:
            parser.error(f"need matched completed producers and deliveries for {item}")
        lag, rate = fit(starts, received)
        predicted = predict(ticks, len(actual), lag, rate)
        error = abs(actual - predicted)[ticks[0]:]
        reset = forecast_error(actual, predicted, ticks[0], args.checkpoint_seconds * 60)
        batch = fit(np.full_like(starts, starts[-1]), received)
        late = predict(np.full_like(ticks, ticks[-1]), len(actual), *batch)
        first = np.flatnonzero(received)[0] - starts[0]
        print(f"{item}\t{len(starts)}\t{first}\t{lag}\t{rate:.5f}\t{error.mean():.2f}\t"
              f"{abs(actual - late)[ticks[0]:].mean():.2f}\t{error.max():.2f}\t{reset.mean():.2f}")


if __name__ == "__main__":
    main()
