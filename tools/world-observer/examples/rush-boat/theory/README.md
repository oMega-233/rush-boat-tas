# Rush-boat theory and native replay

## Crest · 160.8 · recording seed 11

Run `python3 qualify.py routes/crest.txt --seed 11 --limit 17999` after setup.
Keep [the table](routes/crest.txt) and [transfer policy](routes/crest.haul) together.

T4 finished at 16520. Sei releases at **17997 (4:59.95)**, 19126 and 20255
give two 1129-tick gaps. All three Polys helped from the first T4 tick.
The smallest gap between player deposits was 30 ticks.

Preload three titanium feeds with plastanium, then switch at 16521.
Hand-deliver 70 silicon to T3 and 33 to T1. Two direct one-item plastanium
deliveries at 18440 and 18657 bring the third gap down from 1133.

## Tide · 160.8

Run `python3 qualify.py routes/tide.txt` after setup. Keep [the transfer
policy](routes/tide.haul) beside [the table](routes/tide.txt). Three fresh
headless runs used the same policy, a minimum 30-tick deposit gap and
three Polys at T4 on the first update.

| Seed | T4 finished | First Sei | Time | Second | Third | Gaps |
| --- | ---: | ---: | ---: | ---: | ---: | --- |
| 11 | 17482 | 18957 | 5:15.95 | 20086 | 21215 | 1129, 1129 |
| 12 | 17527 | 19008 | 5:16.80 | 20137 | 21266 | 1129, 1129 |
| 13 | 17532 | 19006 | 5:16.77 | 20135 | 21265 | 1129, 1130 |

Borrow three pumps for copper, stagger the crucible unloaders and use
temporary mechanical sand drills. Advance the southeastern lead return,
two western titanium blasts and the second differential generator.
The slowest seed needs 1009 ticks to beat 5:00.

## Fast checks

Use `python screen.py tide --by phase-zero=8400 --stop ti-nw-blast` to test
a checkpoint. Pass several tables to reuse JVMs. This rejects tile conflicts
and late steps and samples queued material shortages every 30 ticks.
Always use fresh `qualify.py` runs for release times and intervals.

`python efficiency.py tide --stock` reports minimum core stocks and free
30-tick deposit slots per 600 ticks, keeping the recorded deposits fixed.
Slots ignore travel and item availability. Add `--reuse` for existing logs.

`--dock` shows T4 loading and the cooling plant’s titanium cost, including
items in bridge buffers. The peak is a single tick, including construction.

## Earlier routes

The [production review](REVIEW.md) measures the opening and tests the
route to a sub-five-minute first release. Its `tight` candidate reached
19616, 19667 and 19658 with both later intervals at 1129–1130.
Run `python review.py tight --seeds 11 12 13` after setup.
Use `python review.py base --flow` to audit the original factories.
Run `python review.py --blueprint` to export the [supplied four-generator
schematic](routes/core-diff-four.b64) and the [northeast adaptation](routes/diff-ne-four.txt).
The four-generator tests are separate from the recommended recording.

Run `python efficiency.py review-tight --stop 18000` after generating the
table. Add `--reuse --sites --start 10800` to inspect individual sites from
3:00. Add `--rank` to show the largest output losses first. Windows are 600 ticks. Capacity uses actual boost coverage, assumes
water for advanced drills and for mechanical drills observed receiving it,
and omits warmup. `empty` counts blocked capacity while the core had none of
the product. `dry` counts missing water boost at full power, in equivalent seconds.
Brackets show how much of an input shortage occurred with enough stock in the
core for the missing ingredients. Simultaneous shortages can overlap.
Use fresh logs for crucibles. Full heat doubles both throughput per batch
and craft speed (16 silicon per 45 ticks, up to 48/s at 2.25×).

Seed 11 at 5:00 had 16 of 71.5 potential fabric at (31,29), 438 of 724
titanium at (31,12) and 1024 of 1285.5 graphite at (28,68). Moving the
pump to (29,13) and adding one at (26,68) raised the last two rates but
slowed the first release in a pilot. No mechanical drill filled in the
first 70 seconds. Mechanical sand drills stayed clear of saturation through 5:00.

The [manual supply route](HAUL.md) meets the **5:30** target on seeds
11, 12 and 13. The three first releases are 19660, 19701 and 19713, with
both subsequent intervals always 1129 or 1130 ticks. Run
`python3 qualify.py routes/hand-relay.txt` after setup. Keep the adjacent
[`.haul` policy](routes/hand-relay.haul) with the [construction table](routes/hand-relay.txt).

## Historical baseline · 2026-12-22

The earlier target was a first release before 6:00 (tick 21600).
The following notes describe the original solver and the routes it modeled.

## State

| Route (`routes/`) | T4 finished | first Sei | note |
| --- | --- | --- | --- |
| `record.txt` | 21679 | 23161 | rerun with the tools here, all three releases match |
| `crucible-best.txt` | 22090 | 23698 | best hand-built crucible route |
| `crucible-search.txt` | 22090 | 23634 | the same after local search on replays |
| `crucible.txt` | 22282 | not by 25200 | user's ten presses, moved smelter, early lead belt |
| `crucible-eight-press.txt` | 22149 | 23729 | crucible with the original eight presses |
| `superset.txt` | - | - | all optional modules, input for `run.py solve`, not a playable plan |

All figures are official-runtime replays with seed 11. Ships 2 and 3 of the crucible routes are unchecked.

`bound.py` is a relaxed resource bound on the first release (needs the repository `.venv`). It ignores module order and geometry,
so it is not a route. The defaults print 317.7 s. Earlier runs with tighter options gave 5:46 to 5:50; those options were not recorded.

## Use

Run `./setup.sh` at the repository root first. Then run from this directory. Working files go to the ignored `tmp/world-observer/rush-boat-theory/`.

```
python3 run.py build                      # solver, observer jar, replay classes
python3 run.py check                      # model error on the packed replays
python3 run.py replay record ships=3 until=490
python3 run.py compare crucible           # step-by-step error, needs a replay
python3 run.py solve superset sec=25 temp=2 seeds=3   # optimise, then replay each result
python3 run.py fit sec=40                 # refit params.txt, includes every solved table
```

The native replay flags are included in `../native/EconomyProbe.java`. The root setup script installs the practice save and compiles the official runtime helpers.

| File | Role |
| --- | --- |
| `modsim.cpp` | builder works through modules in order; stocks, belts, power, boosts; `sim`, `opt`, `fit` |
| `modules.py` | module table: bill, work, measured flows `F`, upstream needs `NEED`, removals `KILL` |
| `belts.py`, `boost.py`, `grid.py` | drill to core paths and belt limits, overdrive cover, electric grid |
| `order.py` | order rules (`XD`, `KEEP`, tile overlap) and approach points |
| `calibration.tar.xz` | 53 route tables with real step times, most of them incomplete runs |
| `terrain.tsv`, `costs.tsv` | map ore and block costs |

## Model accuracy

- Routes close to replayed ones: mean T4 error 7.5 s on 15 fitted and 6.2 s on 10 held-out routes. The record is predicted 27 s late.
- Orders the solver invents: the model is too optimistic, by about 40 s (`record`) to 120 s (`superset`) at the last steps reached.
  Treat its first-ship figures (5:44 to 6:27) as errors of the model until a replay agrees.

## Next step

1. Run `solve` on `record` and `superset`, then `compare` each result and start from the first step that drifts.
   `superset-s1` drifts from about 110 s (-18 s) to -72 s at 286 s. Find the missing rule, refit, repeat.
2. Judge 6:00 only when solved orders replay within a few seconds of the model.
3. Then check several seeds and three ships. The crucible routes dropped several late-return steps.

Rules found so far by this loop, all in the code: lead of `s010-084` feeds the kilns, not the core; smelters need their feed modules;
`recover-east` removes the only generator of the first smelter; conveyors are overdriven too; the grid can split when steps are reordered
(the record is one grid from 157 s on); the unit may stop a tile short of its approach point; the dome needs 120 surge alloy,
so `stop-alloy-feed` and `stop-surge` must follow it.

## Measured findings

- Separators: T4 for seeds 11/12/13 is 21909/21906/21899 with none, 21679/21728/21703 with one, 21774/22111/21787 with two,
  22198/22028/22101 with three. Keep one. Adding it to crucible routes changed T4 by -29 to +43 ticks.
- Ten presses instead of eight: graphite is no longer short on the crucible route, but in the record route T4 moves to 23637-23682
  because a smelter is lost.
- Differential cell from the user's four-generator blueprint: 72 power, 108 under a projector. Uses lead 3, sand 3, coal 1.5, titanium 1 per second.
  Replacing three thermal groups on a full crucible route moved T4 from 22758 to 22494. Not tested in the record route.
- Crucible in the thermal field: about 21 silicon/s before boost. It costs 35 plastanium, hence the early north-west compressor.
- Second multi-press plus coal blast drill: compressors 350 ticks earlier, then lead is short and T4 is later.
- Feeding the Poly line by unloaders gave no T4 gain. All routes here load it by hand.
- Copper income is flat at 31-35/s from 40 s on. Both fields are covered and the lanes are full.

## User direction

- Explore in theory first. Do not go back to hand-tuning routes.
- Ideas to cover: earlier plastanium, more early graphite, differential generators, a crucible in the heat field, core sulfur feeding both.
- The ten presses replace the original eight in the same orientation, with the bottom distributor touching the core.
- Unloaders are expensive (25 titanium, 30 silicon). The original flow is already well optimised, so justify each added one.
