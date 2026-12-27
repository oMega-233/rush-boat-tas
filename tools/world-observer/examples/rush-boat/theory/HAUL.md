# Manual supply on Fish 160.8

The table and its same-name `.haul` file form one route. Use the local-player TAS
settings already used for `record`, including the competition's 2× unit build rule.
All marks below are native FishSync releases at 60 ticks per second. The save,
generated route JSON and logs stay in the ignored working directory.

## Reproduction

Run `./setup.sh --with-bound` at the checkout root for both the model and replay. From this directory, with the repository
virtual environment and bundled Java 21 on PATH, run

```sh
python run.py build
python run.py replay record seed=11 ships=3 until=490
python qualify.py routes/hand-relay.txt
```

Without `--limit`, qualification requires the 5:30 target on **all** seeds.
It checks all reported delivery sizes and gaps, including the air, dome, dock,
salvage and press routines. A pending optional construction at the third launch
is normal. Missing ships or an out-of-range interval fail the check.

| Route | Seed | T4 | Sei 1 | Sei 2 | Sei 3 | Gaps |
| --- | ---: | ---: | ---: | ---: | ---: | --- |
| record | 11 | 21679 | 23161 | 24290 | 25419 | 1129, 1129 |
| hand-relay | 11 | 18180 | 19660 | 20789 | 21918 | 1129, 1129 |
| hand-relay | 12 | 18213 | 19701 | 20830 | 21960 | 1129, 1130 |
| hand-relay | 13 | 18230 | 19713 | 20842 | 21972 | 1129, 1130 |

The first releases are **5:27.67, 5:28.35 and 5:28.55**. The slowest beats
the 19800-tick cutoff by 87 ticks. Seed 11 gains 3501 ticks (58.35 seconds)
over `record`, including 3499 ticks in T4 construction and preparation and
two ticks between T4 completion and the first release.

## Deciding what to build

Run `python haul_bound.py --matrix` to screen technology packages at a fixed
330-second first release. The LP starts from the old copper opening at tick
1469. It prices inventory, power and construction shortfalls using the same
late production rates. A smaller score means less missing capacity. Zero would
only mean that this relaxed economy can pay its bills. The score has no
direct interpretation as seconds saved.

| Opening | Ordinary silicon | Ordinary + differential | Hot crucible | Hot crucible + differential |
| --- | ---: | ---: | ---: | ---: |
| Belt | 97.000 | 76.854 | 24.795 | 6.931 |
| Manual | 82.572 | 62.570 | 14.023 | 1.248 |

Both silicon packages allow small smelters. The hot package includes the early
plastanium chain and one crucible at the maximum heat multiplier. The other
package budgets an extra smelter projector. Differential power is optional
in the two corresponding columns. All cases allow thermal generators.
`python haul_bound.py --show --max-smelters 6` tests a tighter port budget.

This is an opening sensitivity study. Machines and parts of a batch can be
fractional, activation delays and utilization are estimates, and local
placement, path congestion and overdrive coverage are approximate. The LP
shares one slot grid across supply tasks, reserving 13 dock deposits. It
retires its unconnected opening banks at 100 seconds. The replay continues
to use manual transfers all the way through ship three. The old solver and
its calibration and held-out tables remain unchanged.

## Input and movement

Run the independent transfer test after building the classes.

```sh
root=$(git rev-parse --show-toplevel)
work="$root/tmp/world-observer/rush-boat-theory"
cp="$work/classes:$work/classes/mod.jar:$root/dependencies/mindustry-runtime/160.8/server-release.jar:$root/tmp/mlog-simulator/game-runtime/classes"
java -cp "$cp" worldobserver.TransferProbe "$root/tmp/world-observer/rush-boat-practice/fish-rushboat.msav" "$work/input-test"
```

* The map allows possession. Its item deposit cooldown is 0.5 seconds, shared by
  deliveries to the standard targets on this route. Desktop `InputHandler.tryDropItems`
  stores it on the input handler. `canDepositItem` checks that field. The probe
  advances it by 1/60 second per frame without running the desktop renderer.
* A Gamma deposits 70 at frame 6. It can withdraw again at 7 and be full by 13.
  Delivery is still blocked at 35 and succeeds at 36. Selecting any of the four
  cores and taking control of a Poly or Mega immediately after the delivery leaves
  0.5 seconds on the same clock. A unit change cannot reset it.
* `Call.buildingControlSelect` replaces a core Gamma instantly at the selected
  core. The route only switches empty-handed. On a pickup detour the player
  suspends building for the frame, then returns to the original nearest core
  and continues the queue. The transfer range is 27.5 tiles.
* This is local, tool-assisted input. Like the existing reclaim action, a load
  may combine several in-range `Call.requestItem` calls in one frame. The route
  assumes no operator or network packet budget. Rectangles collect from drills
  and matching factory outputs. The game checks each withdrawal and deposit.
  It never credits the treasury from a predicted rate.

The seed 11 qualification run has 669 deposits across all service routines, with a minimum gap of
30 ticks. The `haul` rules alone deliver 4311 items in the first 100 seconds,
including 2831 copper. By the third release they have delivered 28,689 items
from 11,981 withdrawals. There are 683 core selections including return trips.
Physics and group movement can vary slightly across replays. These counts
describe that run. The qualification check uses release ticks and delivery
constraints, allowing the exact number of trips to vary.

## Transfer policy

A row `select STEP X,Y` requests a core when entering that step.
A row `idle STEP X,Y` sets an existing allied unloader to the unused spore pod
filter once on step entry. This lets a factory finish its buffered batches
before demolition. Clearing the filter would enable all materials. The usual
automatic gates can still change the filter later. The frozen hand-relay
route does not use this instruction. See the [production review](REVIEW.md)
for the tested timings and failure cases.

Each ordinary row has the following fields.

```
start stop item source destination trigger minimum weight reserve [via-core]
```

The step interval is half-open. A dash denotes the start or end of the route.
An endpoint is `core` or a tile `x,y`. A production source may also be an inclusive
rectangle `x1,y1,x2,y2` of anchor tiles. On a free delivery slot the local player
considers destinations with stock at most the trigger. The batch is limited by
available stock above the source reserve, destination acceptance and the carry
limit. Reject loads smaller than the minimum. Among the rest, maximize

```
weight × (1 − destination stock / (trigger + 1)) × (1 + batch / available space)
```

An optional core gives a second reachable origin, scored at 92% to account for
the interrupted construction. Equal scores keep file order. The earlier service
routines have priority and share the same clock. No sidecar means the original
collector and movement behavior remain in effect.

## Poly commands

A `poly STEP ORDER` row applies once to the current group, then to any newly
deployed Poly until superseded. A tile pair orders a normal group move.
`assist` and `rebuild` select the corresponding unit commands. `hold` first
selects assist and then enables `UnitStance.holdPosition`. Later move and
assist orders release it. The separate `stop` stance clears the command queue.

On seed 11 the air line is ready at tick 14051. The Polys enter assist at
14601, 15080 and 15560. While Gamma builds the southwestern reserve power,
they fly toward (56,43) at tick 16024. Hold starts at 16249. The group can
reach the dome, reconstructor chain and short feed lines without following
Gamma between cores. In all three seeds every Poly has a T4 plan in range
on the very first update. The corresponding `poly-site` events give the unit
ID, its current tile and target. An active plan can still wait for resources.
After the first post-T4 drill refund the Polys resume mobile assistance
at tick 18213 for cooling and the lower compressor rows.

### Isolating the commands

Run `python poly_check.py --seeds 11 12 13`. All five command sets use the
same construction table and withdrawal policy. The table gives the first
releases in ticks. All 15 runs delivered the other two ships with both gaps
inside 1129–1130. The stationary group without a move misses the 5:30 cutoff.

| Commands | 11 | 12 | 13 | Worst |
| --- | ---: | ---: | ---: | ---: |
| Default rebuild | 19669 | 19798 | 19786 | 19798 |
| Assist throughout | 19657 | 19700 | 19739 | 19739 |
| Move, then assist | 19676 | 19698 | 19726 | 19726 |
| Assist, hold wherever they ended up | 21224 | 21099 | 21084 | 21224 |
| Move, assist and hold | 19660 | 19701 | 19713 | 19713 |

A hold in the wrong location leaves all three builders beyond T4 range.
With the move, enabling hold saves 16 and 13 ticks on seeds 11 and 13
and costs 3 ticks on seed 12. For this order the combined policy has
the best worst-case time. Compared with default rebuild, the T4 plan
starts 42, 36 and 37 ticks earlier.

## Construction decisions

* Cover the eastern copper field with 48 dry mechanical drills by tick 157,
  then add 39 in the north. Carry batches directly to the shared cores.
  Supply the first presses, kiln fuel, silicon and oil processing by hand.
* Recycle the two startup graphite presses and two small smelters. Buy one
  silicon crucible on the hot floor at (25,21), with local pyratite production.
  The seed 11 completion is tick 7039. Add two differential generators in the
  southwest, then another pair in the northeast. Keep inexpensive thermal
  generators where their output helps.
* The first southwestern projector finishes at 9587. Bring forward the first
  wet northeastern sand blast to 9996, during the graphite wait. Two large
  batteries capture surplus generation. Deliver sand and thorium straight
  from drills to the first phase weaver while the main strip is under construction.
* The two northwestern compressors share a titanium unloader. Move both lead
  lanes to the southern corner, where a gate lets them enter without consuming
  a second face of the core. Add ten dry lead drills in the southeast,
  then an eleventh at (47,15) at tick 14546.
* Short bridges across row 27 replace three phase conveyors and save 15 fabric.
  A separate bridge from (29,14) to (29,17) clears a pump blocking the second
  titanium drill. Reduce projector refills during the T4 build.
* While waiting for the dome's 120 surge alloy, salvage the coal drill at
  (60,51) and the lower battery at (29,53). This returns 75 thorium, 90
  silicon, 70 titanium, 65 copper and 50 lead. Keep the upper battery connected.
* A blast drill at (48,34) returns 75 thorium, 60 silicon and 50 titanium
  just after T4. This pays for the water pump even if construction emptied
  the core. The seed 11 T4 finishes with just 9 thorium and 1 phase fabric.
* Keep the two-row shipyard, the parallel feeds and the shared hand delivery
  clock. After the new return runs, retire the final temporary phase line
  for power and silicon. Defer the last two compressors until after
  `bottom-thermal` so 160 silicon and 160 titanium stay available for the
  second ship. Construction of optional thermal reserves can still be
  pending when the third ship launches.
