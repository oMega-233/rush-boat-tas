> Historical experiments. For Crest and the current replay instructions see the [project README](../../../../README.md).

# Rush Boat TAS

The first-version target on the eight-team competition map is a Sei released by 6:30, followed by two more at the fully boosted cadence. The [recorded comparison](ramp-calibration.md#comparison-with-the-recorded-run) reaches the T4 factory at 6:58. The time to the first Sei is unknown. The 5:30 timeline is the later stretch target.

The competition target uses 2× unit production. See [the economy model](economy-bound.md) for the calculated timelines, map constraints and Poly comparison. [The capital start](fish-capital-start.toml) rehearses industry on Fish, and [the north TAS](fish-north-tas.toml) connects it to a finite-supply harbor. The [Fish 6:30 resource timeline](fish-resource-timeline.md) records prior rehearsals, and [the resource ramp](ramp.md) records the reference runs. The [production layout](production-plan.md) and [stretch timeline](timeline-2x.md) document the earlier 23210 work. The 1× figures below describe the original opening fixture and its earlier budget.

The [theory handoff](theory/README.md) of 2026-12-22 covers the search for a first Sei before 6:00: the module-order model, its accuracy, replayed routes and the next step.

[The Fish industrial start](fish-industrial-start.toml) commissions two operating phase weavers and two plastanium compressors from finite match stock. It is the early economic rehearsal for the 6:30 route. The launch baseline and this opening are measured separately.

## 160.8 recording handoff · 2026-12-13

For the latest three-ship film use seed 11 and the checked JSON from
[late builder travel](#late-builder-travel-and-the-t4-material-limit).
Start with the local lead TOML, run the [single separator export](#audit-fish-queue-decisions-and-screen-separator-schedules),
then audit that export and apply the two waypoint changes. The older
switch film and the paired runner's default input use earlier routes.
Keep FishSync, the paired JVM flags and the same practice save. The 4K
capture uses batch 1, the player-follow camera, the resource panel and
game effects audio. The first action starts on tick 0. The three releases
are 23161, 24290 and 25419. Stop at the last release.

The next binding constraint varies by seed. Check the cumulative phase
fabric bill and available builder time together. Keep the generator order
from the single-separator sprint. Advancing both thermals improved reserve
but lost time on three of the four paired seeds. Retain the earlier
separator salvage to avoid brownouts around the T4 handoff.

## Agent handoff · 2026-12-12

The [switch route](fish-southeast-switch.toml) now starts dismantling
the thermal generator on tick 0. The 2026-12-13 desktop 160.8 reruns
reached the first Sei at **6:27.32–6:27.73**. Release ticks by seed were
1 (23239, 24369, 25498), 2 (23248, 24377, 25506) and
3 (23264, 24393, 25522). All eight native 160.7 reruns met the target
with a median first release of **6:27.53**. Both gaps were 1129–1130
ticks in every run.

The earlier runs below and the 4K recording include the former 105-tick
startup delay. The switch route reached the 6:30 target
on Fish SW with both refills at full speed. On desktop 160.8 the first
Sei left at **6:29.00–6:29.27** across three seeds. The fastest run
released the next two at **6:47.82 and 7:06.63**. All 24 ordinary native
160.7 trials and all eight separate inventory audits met the target.
See the
[dock measurements](ramp-calibration.md#switching-the-titanium-unloaders)
and [individual runs](switch-runs.tsv). All timing runs end at the
third release.

Use `EconomyProbe --batch-drills --supply-poly --switch-dock --stop-after-sei 3`.
The TOML controls placement and movement. The player collects ore, loads
the air line, delivers materials, salvages stock before demolition and
changes five unloader filters as the first recipe fills.

The [lead route](fish-southeast-lead.toml) takes the same flags.
It moves the upper belt, keeps the lower turn inside the boost radius
and connects two smelters to the main grid before recovering their
generators. It increased measured lead delivery by about 5/s. Launch
time and refill cadence still vary by run. See [belt throughput](ramp-calibration.md#return-belt-throughput),
[paired tests](ramp-calibration.md#lead-bypass-and-runtime-comparison)
and [individual runs](lead-comparison.tsv). The earlier three desktop
trials above did not capture the slower tail of the switch route.

### Quick three-ship comparisons

From the WSL checkout, use the [native setup](ramp.md#reproduce-the-probes)
and the Fish practice save. [bench_three.py](bench_three.py) builds once
per batch and runs each trial in a fresh JVM. With no arguments it tests
the armored route three times. To compare variants, pass the control and
candidates together with distinct TOML filenames.

```bash
s=tools/world-observer/examples/rush-boat
.venv/bin/python "$s/bench_three.py" --repeat 3 --jobs 3 --batch-drills \
    --supply-poly --switch-dock "$s/fish-southeast-switch.toml"

.venv/bin/python "$s/bench_three.py" --repeat 3 --jobs 3 --batch-drills \
    --supply-poly --supply-dock "$s/fish-southeast-cargo.toml"

# Older controls use their own delivery policy.
.venv/bin/python "$s/bench_three.py" --repeat 3 --jobs 6 --prime-t4 \
    --supply-poly "$s/fish-southeast-hand.toml" "$s/fish-southeast-drain.toml"
```

Drill collection is on for all routes unless `--no-collect-drills` is set.
With `--batch-drills`, the player can pick up more of the same ore while
waiting to deposit. Use `--switch-dock` for switch. Expect thirteen
`dock_loads` and one projector recovery. In `runs.tsv`, `load_ticks`
measures the time from T4 completion to the first full material recipe.
The `lane` events in `run.tsv` show the new filter at each change.
Use `--supply-dock` for cargo's projector, compressor
and T4 deliveries. Expect eleven `dock_loads` and one projector recovery.
Use a separate batch for routes with different transfer options.
The optional `--prime-t4` applies to every route in the batch. It attempts
one delivery of core silicon when a T4 placement completes. Check the
`prime` row in the trial log for the amount. Omit the flag for the
original armored control.

Use `--supply-poly` only for routes with no air unloaders and the same
air factory and reconstructor positions as hand. This flag applies to
all inputs, so test older routes in a separate batch. Verify eight
`air_loads` in `runs.tsv`. Add `--ledger` to audit `deployed` and
`discard` rows in each trial's `ledger.tsv`. Compare runs with the
same ledger setting.

Each run stops at ship three or the `--seconds` ceiling (default 490).
The printed `tmp/world-observer/three-*` directory contains the checked
JSON inputs, commands, incremental `runs.tsv` and final `summary.tsv`.
Compare completion counts first. The `ok_*` columns and cadence counts
cover successful trials only. Times and gaps are ticks at 60 Hz.
`target_runs` counts completed runs with a first release by tick 23,400
and **both** gaps in the range 1,129–1,130.
A pending construction step can coexist with a successful third release.
Exit 2 indicates an incomplete fleet and exit 1 takes precedence for errors.

Inspect each trial's `run.tsv`, `stderr.log`, `metrics.tsv` and `thermal.tsv`
before attributing a slowdown to one resource. The thermal log samples
the (24,24) projector's grid once per game second after it appears.
`low_power_samples` counts samples below one unit stored and below full
satisfaction. Brief dips between samples can be missed. For a new production
block, compare the same layout with the block idle and active when possible.
Retest promising changes alongside the control before desktop verification.

### Earlier routes

[Cargo](fish-southeast-cargo.toml) released at **6:34.25, 6:53.08 and
7:11.90** on desktop 160.8. Eleven of twelve native 160.7 runs held
both gaps. See the [transfer schedule](ramp-calibration.md#loading-the-first-sei-by-hand)
and [individual runs](cargo-runs.tsv).

[Drain](fish-southeast-drain.toml) reached **6:45.20, 7:04.02 and
7:22.83** on desktop 160.8. [Hand](fish-southeast-hand.toml) kept
all 24 gaps at full speed in twelve native trials. Both use
`--collect-drills --prime-t4 --supply-poly`. See the
[teardown and Mono tests](ramp-calibration.md#feeding-three-poly-by-hand),
[air line trials](air-runs.tsv) and [command trials](mono-runs.tsv).

[Feed](fish-southeast-feed.toml) and [weave](fish-southeast-weave.toml)
use `--collect-drills --prime-t4` and three air unloaders. A desktop
feed check released at 6:46.82, 7:05.63 and 7:24.45. Weave's ten
native trials had a median first release of 6:45.92. See the
[timing comparisons](ramp-calibration.md#earlier-phase-weaving-and-staged-recovery)
and [individual runs](weave-runs.tsv).

The [center slag route](fish-southeast-slag.toml) with both transfer
options reached **6:47.93, 7:06.75 and 7:25.57** on desktop 160.8.
See the [separator tests](ramp-calibration.md#temporary-center-separator)
and [individual runs](slag-runs.tsv).

The [99-action armored route](fish-southeast-armored.toml) used
`EconomyProbe --collect-drills --stop-after-sei 3`. The desktop
160.8 check released at **6:52.38, 7:11.22 and 7:30.03**. Seven native
160.7 runs had a median third release of 7:30.22. See the
[dock and slag comparison](ramp-calibration.md#armored-dock-feed-and-center-slag)
and [individual runs](armored-runs.tsv).

The previous recording used [the 98-action collection route](fish-southeast-collect.toml)
with `EconomyProbe --collect-drills --stop-after-sei 3`. The flag enables
shortage-driven, in-range copper and lead transfers in the native probe.
Running the TOML alone omits those transfers. The desktop 160.8 replay
released at **6:55.72, 7:14.53 and 7:33.37**. The camera follows the
player at fixed zoom. The ship counter stays visible away from the dock.
See the [collection comparison](ramp-calibration.md#drill-collection).

For a route without transfers use [the 101-action northern oil route](fish-southeast-north-oil.toml).
Stop each fleet test at the third Sei with `--stop-after-sei 3`.
In 26 native 160.7 runs, median releases were **7:04.93, 7:23.76
and 7:42.58**. All 52 gaps were 1,129–1,130 ticks. The fastest run
released at 7:02.98, 7:21.80 and 7:40.62. It still needs **32.98 s**
to reach 6:30. One desktop 160.8 run reached 7:05.75, 7:24.57 and
7:43.38. The last thermal was still under construction at ship three
in four of the native runs.

After T4, recover the Poly line and three phase weavers. Replace the
(18,60) lead drill with four compressors before the next thermal bank.
The northern oil field supplies these machines. Omit the southern row
at y=13 and use its freed dock lane for titanium. The route keeps the
paired pumps, early batteries and five original cryofluid mixers. It
needs no manual item transfers. See the [measurements](ramp-calibration.md#northern-oil-and-dock-supply)
and [replay commands](ramp-calibration.md#reproduce-the-measurements).
The [100-action route](fish-southeast-paired.toml) keeps the northern
lead drill and all sixteen southern compressors. The [103-action
sprint](fish-southeast-sprint.toml) supplied the 1080p recording.
The [96-action route](fish-southeast-recycle.toml) uses the earlier
recycling opening. The [buffered route](fish-southeast-buffered.toml)
keeps the starting generator.
The [two-dome Poly route](fish-southeast-poly.toml) and
[incremental opening](fish-southeast-incremental.toml) are controls.
For the recorded factory milestone, the [55-action factory
route](fish-southeast-t4-only.toml) completes T4 at 6:20.52–6:21.37
in five runs. It has no working harbor. Keep Steam saves read-only and
use the WSL checkout.

The former 5:58 T4 construction target used the earlier dock's fill time.
Recalculate it for each route by subtracting its measured T4-to-release
interval from 23,400 ticks. Check graphite around the first compressors,
lead during T4 construction and plastanium at the second start.
The [recycled economic snapshot](fish-recycle-opening.toml) and
[sprint diagnostics](ramp-calibration.md#sprint-bottlenecks) describe
earlier layouts. Recheck both refills whenever advancing the first ship.

The remainder of this handoff documents the original 86-step
[staged route](fish-southeast-staged.toml), derived from
[the sustained baseline](fish-southeast-sustained.toml) at 001184b1.
Its times and next steps apply to that earlier baseline.

### Acceptance and measurements

Use the original Fish eight-team rushboat, southwest Gamma (28,28), 3x build,
2x units, 600 copper, 500 lead, 10 metaglass and 150 silicon. Count a new
Sei released by tick 23400, then two more at native cadence. Stop at the
third release and compare core stock at the three launches. Preserve
progressive construction, movement overlap, manual override and cancellation.
The original map stores 1x unit speed. EconomyProbe sets 2x for this match.
These are isolated 160.7 native runs. Live server timing remains untested.

| Receipt relative to tmp/world-observer/rush-boat-fish | First three release ticks | First | Ships | All gaps |
| --- | --- | --- | ---: | --- |
| dock-sol/rally.tsv | 36089, 37219, 38348 | 10:01.48 | 23 at 17:00 | 1129–1130 |
| advance/nested-pre2.tsv | 32722, 33851, 34980 | 9:05.37 | 24 at 16:20 | 1129–1130 |
| advance/handoff/run.tsv | 32674, 33804, 34933 | 9:04.57 | 24 at 16:20 | 1129–1130 |

The committed TOML compiles to exactly the original nested-pre2.json
instructions. Current build replay finished all 86 actions. First-to-last
launch stocks in nested-pre2 rose from 49 to 1817 plastanium, 2287 to
9040 silicon and 4527 to 8924 titanium. Moving 12 of the 24 additional
thermals and the lower compressor rows after the T4 lets them overlap fill
and production. Set the rally once after construction. The earlier dock-first
variant reached 8:36.73 but took 2296 ticks to release ship two.
`progress.py` uses 1129–1130 ticks after `southeast-t4` finishes and
1123–1125 for the original harbor. Numeric stage suffixes refer to the
human recording.

### Earlier optimization notes

1. The staged replay misses by 154.57 s. At 6:30 it was building s055-408
   with 320 lead, 781 titanium, 335 thorium, 580 silicon, 292 plastanium and
   233 phase in core. T4 alone costs 2000/2000/750/1000/450/600 in that order.
   Track paid work as well as remaining stock. T4 finished at tick 30014
   (8:20.23), then needed 44.33 s to release. A stocked rebuild with waiting
   Bryde took 37.65 s (dock-sol/cold.tsv). Target completion by 5:45.67 at
   the replay delay, or 5:52.35 with the faster fill. Most of the gap precedes
   completion. Prioritize the 2:00–4:00 ramp.
2. Use [the cold model](economy-bound.md#southeast-cold-start-and-sustained-fleet)
   with both domes, three ships and replenishment. A pooled 390 s witness
   without crucibles exists in frontier-dec01/clean-cold-confirm.tsv. It allows
   fractional machines and free pooling. Check placement, outlet rates and
   commissioning in finite runs. frontier-dec01/pooled.py is an experimental
   copy. Use economy_bound.py for maintained work.
3. Compare the human first 14 steps against opening-sol/reference-double-v3/checked.json.
   industry-sol/phase-ramp-v3/steps.json gave 590 phase in 140 s with seeded
   inventory and power. Reconcile geometry and test the combined finite prefix
   before importing stages. Both dock-sol/splice-full.tsv and splice-early-hull.tsv
   were still at s047-348 at 950 s with zero core silicon. hot-sol/southeast-cold.tsv
   was pending at T4. No launch credit for those. mono-sol/summary.tsv records
   the poor early Mono payback. advance/central.py screened dome geometry only.
4. Preserve the two existing local edits in fish-titanium-mines.toml and
   titanium-layout.toml. The experimental directories and human recording
   (tmp/world-observer/rush-boat-practice/human-fish-20261130) are local scratch.
   The standalone route needs none of their intermediate schematics.

### Reproduce the staged route

Run from the WSL repository root. Prepare OfficialBoot classes as in
[the probe setup](ramp.md#reproduce-the-probes). The original local map
SHA-256 is ceb7f687618a1e7a2e3cb3c26744f379465d624a651046ea49cfb9aff92d0116.
Use a fresh output directory for each replay.

```bash
set -e
d=$(mktemp -d tmp/world-observer/rush-boat-fish/replay-XXXXXX)
.venv/bin/python tools/world-observer/tas.py check tools/world-observer/examples/rush-boat/fish-southeast-staged.toml --json > "$d/steps.json"
mkdir -p "$d/classes"
.venv/bin/python tools/world-observer/build.py --output "$d/mod.jar"
cpth="$d/classes:$d/mod.jar:dependencies/mindustry-runtime/160.8/server-release.jar:tmp/mlog-simulator/game-runtime/classes"
javac -cp "$cpth" -d "$d/classes" tools/world-observer/examples/rush-boat/native/EconomyProbe.java
java -Xmx600m -cp "$cpth" worldobserver.EconomyProbe tmp/world-observer/rush-boat-practice/fish-rushboat.msav "$d/steps.json" "$d/world" 660 28,28 --local-player --stop-after-sei 3 --metrics "$d/run-metrics.tsv" > "$d/run.tsv"
tail -1 "$d/run.tsv"
awk -F '	' '$1=="sei" {print ++n, $2, $2/60, (n>1 ? $2-prev : 0); prev=$2}' "$d/run.tsv"
```

### Lead belt retest on 160.8

Use **one game JAR** per headless JVM. The [release comparison](release-comparison.tsv)
covers the original switch control, upper belt (upper), item bridge over the pump
(bridge) and earlier wet upper bend (bend). These precede the final lead layout.
Every trial stops at the third Sei. The switch flags are
`--batch-drills --switch-dock --supply-poly` with the player collecting ore.

Each entry is the median change in first release ticks relative to switch.
Negative values are faster. Seeded rows use paired differences. The standard
batch compares independent medians. One second is 60 ticks.

| Runner | Runs per route | Upper | Bridge | Bend |
|---|---:|---:|---:|---:|
| Headless, one game JAR, seeds 1–8 | 8 | −14.5 | −32 | −1 |
| Headless, two copies of server 160.8, seeds 1–4 | 4 | +57.5 | −26 | +72 |
| Standard server 160.8, no seed override | 5 | −18 | −42 | −13 |
| Archived desktop 160.8, 12 ticks per capture, seeds 1–3 | 3 | +48 | +368 | — |
| Archived desktop 160.8, 24 ticks per capture, seeds 1–3 | 3 | −161 | — | −89 |

With `Mathf.rand` seeded immediately after entering play, the full event
logs matched byte for byte across server 160.7, server 160.8 and Steam 160.8
in all 32 route/seed combinations. All three ran headless. Upper seed 4 had
a 1133-tick refill. The other single-JAR seeded intervals took 1129–1130 ticks.

The earlier headless Steam test left server 160.7 on the classpath. Adding a
byte-identical second copy of server 160.8 reproduced all 16 mixed-JAR logs,
including the old upper ranking reversal. In switch seed 1 the first logged
difference was a deposit of one copper instead of four at tick 339.
The cause inside the JVM or game remains open.

The desktop rows reuse recorded runs with matching save and route inputs.
The desktop already varied during the opening. In the 12-tick batch at seed 1,
switch and bridge delivered four and two copper at tick 339, well before the
lead change. In the 24-tick batch two of the three switch runs missed 6:30.
The small desktop batches cannot establish a reliable winner or a capture
speed effect. Keep each comparison within its own batch.

### Paired headless and desktop tests on 160.8

The desktop recorder and its launcher are external to this release.
[paired.py](paired.py) checks the
common action stream through the third release, including ticks, stock,
deliveries and unloader changes. It normalizes localized lane item names
and excludes runner-specific telemetry. A mismatch reports the first
differing event. This does not compare rendered frames or post-launch paths.

**Why order changed.** BuildingComp.sleep removes an idle belt from the
update group. Tile.changeBuild and BuildingComp.updateProximity visit
neighbor sets. ObjectSet.place uses the building's identity hash.
On a proximity update, noSleep adds each sleeping belt back in visit
order. In the original trace the drill at (74,39) finished on loop
index 239. Belts (74,43) and (75,43) returned in opposite orders. Router
contents differed by 243, and the player delivered four versus one copper
at tick 339. Matching the gameplay seed alone leaves identity hashes free
to vary.

**Controlled conditions.** In both test JVMs HotSpot `-XX:hashCode=2`
makes identity hashes constant. This changes hash iteration globally and
can slow down collections. [FishSync](native/FishSync.java) seeds the
logic RNG each tick, uses seeded draws for initial projector charge and
Poly unload velocity, and allocates fresh IDs until the Poly wobble phase
(`id % 10`) matches the seeded choice before the unit joins the world.
The headless probe applies physics before issuing player orders and ends
the step after logic, matching the client. Ordinary runs retain their
original behavior. Use ordinary desktop trials to assess actual times.

The final 160.8 checks used seeds held out during debugging. All six
captures matched the corresponding native events, including every listed
core stock. Ticks run at 60 Hz.

| Route | Seed | Ticks per capture | First | Second | Third | Events per capture |
|---|---:|---|---:|---:|---:|---:|
| Current lead | 7 | 12 and 24 | 23244 | 24374 | 25503 | 638 |
| Switch | 11 | 12 and 24 | 23284 | 24413 | 25543 | 674 |
| Upper belt | 11 | 24 | 23332 | 24461 | 25590 | 673 |
| Bridge over the pump | 11 | 12 | 23277 | 24406 | 25536 | 665 |

## Audit Fish queue decisions and screen separator schedules

On the local 160.8 lead route, move the existing single separator packet before
`s021-192`. Clear only (47,44) after the silicon projector, before `s049-360`.
Keep the ordinary belt. The reference files and shared controller are unchanged.
The original first and third releases for seed 11 were 23232 and 25491.
The revised route released at **23188, 24317, 25446**. The desktop and native
runners agreed on all 641 shared events including core stock at batch 24.

| Paired seed | Reference third | Revised third | Ticks saved |
| --- | ---: | ---: | ---: |
| 2 | 25515 | 25462 | 53 |
| 5 | 25520 | 25438 | 82 |
| 7 | 25503 | 25475 | 28 |
| 11 | 25491 | 25446 | 45 |

Reproduce in WSL from the repository root with the same local controller,
lead route and Fish practice save as the paired tests above. Each native
command prints a private directory name. Only the native command runs the game.

```sh
s=tools/world-observer/examples/rush-boat
py=.venv/bin/python
run=$($py "$s/paired.py" native "$s/fish-southeast-lead.toml" 11 --audit)
t=tmp/world-observer/$run
$py "$s/gate_model.py" "$t"
$py "$s/gate_model.py" "$t" --export "$t/sprint.json"
$py "$s/gate_model.py" "$t" --export "$t/keep.json" --retire ''
```

Pass either JSON to `paired.py native`. Run the
following for the early install with the original salvage time.

```sh
keep=$($py "$s/paired.py" native "$t/keep.json" 11 --audit)
$py "$s/gate_model.py" "tmp/world-observer/$keep" --retirement
```

**Queue evidence.** The diagnostic Gamma delegates to the game's
`shouldSkip`. A row in `gates.tsv` begins when a different in-range plan
passes after a failed test. It ends at reselection or removal. An all-fail
scan alone creates no row. Intervals overlap and include useful work.
`passes.tsv` gives stock minus the threshold on successful checks.
`ledger.tsv` records payments, receipts and completions. No affordability
rule changes. The audit only observes the local builder.

Seed 11 had 221 recorded deferrals, including 65 with progress strictly
between zero and one. Of these, 18 involved the full-cost stuck check.
The other 47 affected 44 sites. The first shortage was copper 14 times,
thorium 9, silicon 7, metaglass 6, lead 6, graphite 3, titanium 1 and
plastanium 1. Examples from the reference trace follow.

| Site | Tick | Progress | Stock / threshold | Reselected |
| --- | ---: | ---: | --- | ---: |
| Large node (43,54) | 8777 | 62.5% | lead 9/10 | 9220 |
| Blast drill (51,60) | 9505 | 87% | silicon 14/15 | 10339 |
| Blast drill (43,24) | 13701 | 58% | thorium 14/15 | 14116 |
| Compressor (47,24) | 14099 | 74% | graphite 14/15 | 14514 |
| Multi-press (67,24) | 15674 | 22.5% | graphite 14/15 | 15894 |
| Projector (48,28) | 15723 | 60% | plastanium 14/15 | 15934 |
| Surge smelter (28,23) | 17473 | 93% | thorium 14/15 | 17614 |
| Multiplicative reconstructor (68,36) | 20312 | 90% | thorium 12/15 | 20352 |

Moving the separator changed the west packet start from 9443 to 9488,
with 65 silicon instead of 60. The drill finished at 9558 versus 10398.
Separators produce no silicon. Isolating just this drill in the original
route finished it even earlier at 9513, yet the third ship took 25519.
Isolating the first four plans of s040 in the lead route took 25505.

**Screening assumptions.** [gate_model.py](gate_model.py) enumerates
11,805 schedules in about half a second locally with NumPy. It uses 12
packet boundaries, up to three machines with incremental starts, and zero
to 25 router substitutions. `draws.tsv` uses the game's tile seeds at x=47
and y=44,42,40. Each machine draws every 35 ticks at full supply. First
arrival is estimated at 748 ticks including construction, less eight per
router and 34 per lower position. Vary `--lag` and `--period` for sensitivity.
The second stage buys another pump and five pipes. The third buys a
liquid router and two more pipes. The model charges stages up front.

Through tick 16000 the model holds other supply, demand and check times
fixed. For each machine count it reports the tradeoff between recovering
partial non-stuck deferrals and endangering previously passing sites.
The single-machine choice before s025 predicted eight recoveries and no
new at-risk sites. Its actual third ship was only five ticks faster. Even
a recovered check can recur at a different tick. Movement, power, congestion,
new orders and downstream consumption require replay. Export moves the
existing one-machine packet only. The default export is the verified
early-install, early-clear pair.

| Seed 11 native trial | First projector | T4 finished | Third Sei |
| --- | ---: | ---: | ---: |
| No separator | 15054 | 21939 | 25680 |
| Original | 15142 | 21750 | 25491 |
| One before s025 | 15110 | 21739 | 25486 |
| One before s021, original salvage | 15089 | 21686 | 27723 |
| One before s021, clear before s044 | 15089 | 21709 | 25448 |
| One before s021, clear before s049 | 15089 | 21707 | 25446 |
| Two before s021, 25 routers, clear before s040 | 15257 | 21885 | 25622 |
| Three before s021, 25 routers, clear before s040 | 15258 | 21874 | 25615 |
| One before s022, second before west smelters, clear before s044 | 15229 | 21874 | 25611 |

**Power check.** `reserve.tsv` samples the (49,45) grid each second.
At 21840 the early install with original salvage had zero charge and
79.6% satisfaction. Clearing before s049 left 5055 charge and full supply.
Titanium receipts over the 320 ticks after T4 completion rose from 262 to
434. The retirement scan integrates separator demand at measured time
scale through T4. Clearing before s049 removes about 6945 units of direct
demand at the cost of up to 180 crafts. Battery limits, actual efficiency,
salvage, building time and changes elsewhere in the graph affect the
realized balance. All launch comparisons stop at ship three.

### Late builder travel and the T4 material limit

Keep the early separator and s049 salvage above. The pump at (59,23)
finished at tick 20447 in seed 11. The step still had to reach (49,38)
and stop, so the next action started at 20492. Move the player to (52,48)
during Mono recycling, stay there for s056 through s058 and fly to (41,36)
during the northern titanium packet. Keep that position for the support
thermal. All six approach edits preserve the building queue and transfers
remain subject to normal range and cooldown rules.

Run [dock_schedule.py](dock_schedule.py) on the audited sprint **before**
these waypoint edits. Use the WSL variables from the separator instructions.
Only the first line below launches a new native run. Reuse that trace for
additional searches.

```sh
run=$($py "$s/paired.py" native "$t/sprint.json" 11 --audit)
base=tmp/world-observer/$run
$py "$s/dock_schedule.py" "$base" --export "$base/short.json"
```

On 160.8
at batch 24, native and desktop seed 11 matched on all 640 shared events
and core stocks through releases **23161, 24290, 25419**.

The search considered 1836 pairs of integer waypoints in about 0.35 s.
It checks both tile and plan-center range and estimates effective speed
from the observed pump leg. The nominal flight model includes acceleration,
drag, slowdown near the waypoint and braking. Ranges also constrain the first
drill start. Poly assistance and the order of reachable drills can change.
The material limit shifts the measured T4 payment stream against cumulative
receipts for all six materials, preserving earlier costs. It assumes that
other income stays on the same clock and concurrent factory payments move
with construction. The battery check subtracts the extra full-load T4 demand
from the sampled minimum around completion. It flagged the original late
salvage case. It does not simulate changes to generation or circuit topology.

| Seed | Reference T4 | Phase limit | Predicted T4 | Actual T4 | Reference third | New third |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| 2 | 21723 | 21721 | 21721 | 21723 | 25462 | 25462 |
| 5 | 21698 | 21696 | 21696 | 21698 | 25438 | 25439 |
| 7 | 21733 | 21687 | 21705 | 21704 | 25475 | 25442 |
| 11 | 21707 | 21677 | 21679 | 21679 | 25446 | 25419 |

This comparison uses the single-separator sprint as reference. Seeds 2
and 5 already spent the saved time waiting on phase fabric. These four
paired runs include the calibration case. They measure the selected route,
without proving an optimum across schedules or seeds. A separate trial
appended both thermals from s067 and s068 to s044. It raised seed 11 charge
at tick 17040 from 2568 to 5995. Third releases in the same seed order were
25476, 25463, 25432 and 25423. Keep the original thermal timing.

## Run the Fish reference TAS

[The reference route](fish-reference/route.toml) is the 49-stage
replay-derived build from the southwest nucleus at (28,28).
It includes two banks of twelve small silicon smelters, a separate
starter smelter, a lead-aware surge quota and the northeast harbor.
Keep the stage schematic inputs beside the route.

Use the original Fish map with finite match stock and 3× construction
and 2× unit production. Begin at (28,28) as Gamma. Get the current
world ID from World Observer status before running the route.

```bash
RUSH_REF=tools/world-observer/examples/rush-boat/fish-reference/route.toml
.venv/bin/python tools/world-observer/tas.py check "$RUSH_REF"
.venv/bin/python tools/world-observer/read.py --root "$observer_root" status
.venv/bin/python tools/world-observer/tas.py --root "$observer_root" run "$RUSH_REF" --world "$world_id"
```

The construction queue can spend arriving materials while Gamma moves.
Two local-player native rehearsals on the
original map released their first Sei at 9:55.95 and 10:13.42. Their next
two intervals were 19.13 and 24.00 seconds, and 19.15 and 24.55 seconds.
These runs establish the older baseline. For the three-ship result see
the [current handoff](#agent-handoff--2026-12-12).

To reproduce the native runs, compile the [probe](ramp.md#reproduce-the-probes),
use the original Fish map as `RUSH_MAP`, and make `steps.json` from the
reference route with `tas.py check "$RUSH_REF" --json`.

[The funded route](fish-funded/route.toml) commissions the first silicon
bank in fed groups, boosts the first phase and plastics lines, and begins
the harbor before the final plastics expansion. Run it with the same
command and map by setting `RUSH_REF` to its route file. It reuses the
unchanged schematic inputs from `fish-reference`. Four native runs
released the first Sei in 9:37.12–9:48.43. The next releases remained
above the full-rate interval. See [the comparison](fish-resource-timeline.md#funded-bank-and-harbor-priority)
for resource checkpoints and stage timing.

## Compare native rehearsals

Compile the [native probes](ramp.md#reproduce-the-probes) and retain the
`tas.py draft` quote for each run. Save the native metrics beside the replay
with the `-metrics.tsv` suffix. Pass another `--run REPLAY QUOTE` to compare
another route against the same deadlines.

```bash
java -cp "$RUSH_CP:$RUSH_TMP" worldobserver.EconomyProbe "$RUSH_MAP" \
  "$RUSH_TMP/steps.json" "$RUSH_TMP/runtime" 780 28,28 --local-player --stop-after-sei 3 \
  --metrics "$RUSH_TMP/fish-metrics.tsv" > "$RUSH_TMP/fish.tsv"
.venv/bin/python tools/world-observer/examples/rush-boat/progress.py \
  --run "$RUSH_TMP/fish.tsv" "$RUSH_TMP/quote.txt"
```

The report tracks the first Sei, two follow-up intervals, both silicon-bank
deadlines and the model's material checkpoints. The gross delivery floor uses
core stock plus finished construction costs less initial stock. Recipe
spending, in-flight items and payments on unfinished construction can make
actual deliveries higher. The T4 comparison shows the entire construction
bill against current stock until the build finishes. Power totals sum the
team's grids, and active-building counts describe the instant sampled.
The in-range queue analysis uses the native build queue's stock thresholds.
A 2-second sample interval limits its timing precision. A cadence count
alone leaves sustainable replenishment unverified.

## Compare economy schedules

Use [the comparison matrix](economy-comparison.toml) to run competing
scenarios against the same launch deadlines and native input. Put shared
solver flags in `common` and variant flags in each `[cases.NAME]` table.
Relative paths in solver flags are resolved from the matrix directory.
Use the original Fish input generated by the
[economy probe](economy-bound.md#reproduce).

```bash
RUSH_SOURCE=tools/world-observer/examples/rush-boat
RUSH_INPUTS="$RUSH_TMP/economy/inputs.tsv"
.venv/bin/python "$RUSH_SOURCE/economy_compare.py" "$RUSH_INPUTS" \
  "$RUSH_SOURCE/economy-comparison.toml" --out "$RUSH_TMP/harbor-comparison"
```

`summary.tsv` gives the earliest **tested** feasible deadline, the time
gap to the target, the latest earlier infeasible point and unresolved
deadlines for each case. `runs.tsv` records each test, elapsed time, witness
construction copper and any optimized peak return. Use
`--minimize-copper` in the matrix to compare minimum construction bills
at matched deadlines. The finer timeline and replayable command are
under each case and deadline directory.

Use `--case north --at 510` with a fresh output directory to test one
deadline. Give each case one Poly timing. Adjust `--jobs` for the
available CPU. Use
`--solver-seconds` in the matrix to change the solver budget or
`--timeout` on the comparison command to bound each process's wall time.
A limit, timeout or error leaves an unresolved result and a nonzero
comparison exit status. Reported feasibility applies to the economy model.

### Screen production changes at a fixed target

Run matched counterfactuals against a comparison case. Each probe allows
extra deliveries of one item to the core, up to the rate shown, starting
at the given game second. The solver minimizes total external items used.
With `--combine-probes` it also tests the distinct items together.

```bash
.venv/bin/python "$RUSH_SOURCE/economy_compare.py" "$RUSH_INPUTS" \
  "$RUSH_SOURCE/economy-comparison.toml" --case north --at 500 --at 515 \
  --probe titanium 120 15 --probe silicon 120 10 --combine-probes \
  --out "$RUSH_TMP/delivery-screen"
```

`probes.tsv` compares earliest tested deadlines, and `runs.tsv` lists
the external quantities and delivery time ranges that each witness used.
Each detailed receipt has the external interval amounts. Supply credited
at an interval end can fund purchases in a later interval. A successful
probe establishes an intervention the current model can use. Its first
delivery time is from that witness. Test later start times explicitly to
check how much delay it tolerates. External items carry no build, power
or transport cost. Confirm the required capacity with a priced map
layout before transferring the result to TAS.

### Qualify a production stage on the original map

`qualify_stage.py` drafts the design through the selected stage, then
rehearses that prefix and a control with the last stage omitted. It
quotes movement and new construction and reports completion, first
observed additional net return and rates in two consecutive windows.
The result accounts for the selected stage's quoted consumption of the
observed item. Tick samples are two seconds apart. The reported rate is
the difference in core inventory growth between the paired rehearsals.

Use the original Fish save and the ramp probe classpath `RUSH_CP`
from [the native setup](ramp.md#reproduce-the-probes), excluding probe
classes. This example uses finite stock and the actual grid.

```bash
.venv/bin/python "$RUSH_SOURCE/qualify_stage.py" "$RUSH_SOURCE/fish-capital-start.toml" \
  --save "$RUSH_MAP" --spawn 28,28 --stage east-copper-south --item copper \
  --by 36 --rate 4 --window 20 --classpath "$RUSH_CP" --out "$RUSH_TMP/qualify-copper"
```

For an isolated capacity test, add `--component-fixture X,Y` at a free
tile to prefill construction materials and supply fixture power. The
summary carries the fixture or finite mode. An unfinished build, late
return or short rate does not pass. A known build timeout records the
blocked step and its last observed queue shortage when available.
The draft, paired traces, commands, and summary stay in the output
directory.

## Map and video references

| Input | What it establishes |
| --- | --- |
| [14549, eight-team edition](https://www.mindustry.top/map/14549) | Clean 599 × 599 map, authored on build 137 |
| [23210, eight-team edition with blue team banned](https://www.mindustry.top/map/23210) | Clean build 155 copy used for the 160.8 opening trial |
| [25859, patched derivative](https://www.mindustry.top/map/25859) | Separate ruleset with faster manufacturing, mining, belts and reconstructors |
| [Human reference run](https://www.bilibili.com/video/BV1i7hA6jEY6/) | A solo MindustryX run after a copper conveyor buff. The initial copper field is next to (64,28), followed by the field next to (28,64). At video 7:15, with game HUD at 6:52, the ship facilities are still under construction and the visible upgrade bars show 0%. The clip provides a build-order reference. The reported 7:00 first-ship best comes from the user. |

The clean 14549 and 23210 files both load with global 3× construction speed, 1× unit production speed and 600 copper, 500 lead, 10 metaglass and 150 silicon for the southwest team. The 599 × 599 practice map and the developed save slot 27 both load with 2× unit production speed. The practice reset script can also set a separate 3× team construction multiplier. Keep results under those rules separate. The rules and conveyor patch used by the video are only partially identified.

The southwest terrain and walls within the opening footprint agree across these three downloads. The offline author produced identical five-stage plans for all three. Use the station's map download URL, `https://api.mindustry.top/maps/<id>.msav`, to retrieve a particular edition.

## Opening

```bash
.venv/bin/python tools/world-observer/tas.py draft \
  tools/world-observer/examples/rush-boat/design.toml \
  --save 23210.msav --spawn 28,64 --out rush-boat-opening
.venv/bin/python tools/world-observer/tas.py check rush-boat-opening/opening.toml
```

The starting waypoint is the southwest team's Gamma at the nucleus at (28,64). A competition run must include any travel or respawn used to reach this waypoint from the actual starting position. The route builds from the first affordable plans, runs two copper lanes and one lead lane into (28,64), then produces graphite. Two coal-filtered inputs feed the graphite presses. Ten graphite opens the last stage, which builds four pneumatic drills as their graphite becomes available and delivers titanium to the nucleus at (28,28). Core inventory is shared by the team.

The delivered plan has 149 construction sites across five stages. On 160.8, with a Gamma spawned directly at (28,64), the route began at world 1.75 s and finished at 48.26 s. The first graphite and titanium were sampled at 13.13 s and 44.43 s, respectively. The earlier copper-first sequence with a shared coal belt first delivered titanium at 64.65 s in its successful trial. A separate test that built the shared coal belt early locked both routers with returned graphite, leaving only two graphite in the core.

During the delivered route's 56.55–69.68 s measurement window the core gained 7.69 copper/s, 2.21 lead/s, 0.91 graphite/s and 1.75 titanium/s. These are opening measurements. The 5:30 target still needs larger extraction and production capacity. The largest observed opening delay was copper funding for expansion, which occupied just over 28 seconds after the graphite stage.

## Sei production

Costs and durations below use the unpatched blocks on 160.7. The measured opening used 160.8. The construction bill excludes belts, pumps, power, cryofluid mixers and the factories that manufacture materials.

| Step | Machine time at 1× | Unit recipe |
| --- | ---: | --- |
| Risso | 45 s | 20 silicon, 35 metaglass |
| Minke | 10 s | 40 silicon, 40 graphite |
| Bryde | 30 s | 130 silicon, 80 titanium, 40 metaglass |
| Sei | 90 s | 850 silicon, 750 titanium, 650 plastanium, 60 cryofluid/s during production |

The four machines and one complete Sei consume 350 copper, 2,900 lead, 195 metaglass, 2,580 silicon, 3,180 titanium, 1,400 thorium, 1,100 plastanium, 600 phase fabric and 40 graphite. Use those quantities as floors for construction and production, then add supply infrastructure and mixer consumption. A continuously fed unboosted line requires 11.56 silicon/s, 9.22 titanium/s before cryofluid production, 7.22 plastanium/s and 60 cryofluid/s. A 2.5× dome reduces nominal T4 machine time from 90 to 36 seconds, with correspondingly higher feed rates. The patched 25859 map sets the T4 machine to 45 seconds and 120 cryofluid/s before additional boosts. These timings exclude payload transfer and exit clearance.

Build the early T1–T3 chain in parallel with phase fabric, plastanium and cooling. Compare a single shore line on core unloaders, a phase-fed projector and a dome. For a 5:30 first-ship target, the T4 machine would need to start by 4:00 unboosted or 4:54 at the dome's full 2.5×, with extra time allowed for releasing the payload.

Measure by simulation ticks from match start. Record T4 construction, first Bryde input, first progress, first newly released Sei of the player team and the earliest continuous production interval. Require three consecutive releases at the selected line's native cycle rate with no material, power, cooling, payload or output stall beyond the native handoff. Measure the production balance per cycle so starting buffers cannot qualify as sustainable supply.
