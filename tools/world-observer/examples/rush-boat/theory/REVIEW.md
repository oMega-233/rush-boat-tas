# Hand Relay production review

The recording inputs in [routes](routes/hand-relay.txt) still describe the
5:27.67–5:28.55 run. The experiments in [review.py](review.py) generate separate
tables under `THEORY_WORK`. One tick is 1/60 second. Times below are Fish 160.8
at the competition's 2× unit production rule. The route must keep **both**
later intervals at 1129 or 1130 ticks.

## Recommended recording candidate

Use `tight` with seed 11. It keeps the opening, core selection and three
Polys from the recording, and changes the alloy return, teardown, and
late-game reserves as described below. The same policy runs on every seed.
Here are the uninstrumented official-runtime qualification results.

| Seed | Original first | T4 start | T4 finish | First | Second | Third | Saved | Gaps |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| 11 | 19660 | 17011 | 18135 | 19616 | 20745 | 21874 | 44 | 1129, 1129 |
| 12 | 19701 | 17041 | 18156 | 19667 | 20796 | 21925 | 34 | 1129, 1129 |
| 13 | 19713 | 17050 | 18175 | 19658 | 20787 | 21917 | 55 | 1129, 1130 |

The first releases are **5:26.93, 5:27.78 and 5:27.63**. The slowest of the
three improved by 46 ticks. A separate production trace gave 19616, 19667
and 19661. The first two follow-up loads were ready on all three seeds.
All six gaps passed in each run. Each seed retained a minimum 30-tick
deposit gap and had three Polys in range on the first T4 update.

The desktop controller was also tested with the actual 160.8 client at 64
updates per render. Seeds 11, 12 and 13 gave 19597, 19735 and 19669. A
second seed 11 run gave 19618. All subsequent gaps passed. On desktop
seed 12, T4 finished at 18246 with no thorium left in the core. Allow for
variation in movement and inventory timing even with FishSync. Use actual
recorder events for video marks. The earlier recording controller predates
`idle` and cannot read the new sidecar.

One additional seed 11 client test at **one update per render** finished
T4 at 18115 and released at **19603, 20732 and 21862** (5:26.72, then
1129 and 1130 ticks). The tested controller used Java 17 bytecode and
the desktop JVM ran Java 21. No video was encoded.

### How the late titanium reserve works

Start from the `reserve` case below. Exchange the sale of the weaver at
(53,31) with the later sale of the sand blast drill at (52,34). This pays
back 50 titanium before the coolant mixers without adding a demolition.
This change alone (`swap`) passed once, but the next ship was 1147 ticks
away on a repeat of seed 12 and 1139 on desktop seed 11. One successful
seed 12 trace had only 749 of the next 750 titanium in the dock 20 ticks
after launch.

From `bottom-four` until `last-press`, allow a high-priority manual load
of at least 24 titanium when core stock drops to 10 or less. This is
`tight`. On seed 12 the first such delivery brought 24 at tick 19580.
The observed dock stocks 20 ticks after the first release were as follows.

| Seed | Silicon | Titanium | Plastanium | Cryofluid |
| --- | ---: | ---: | ---: | ---: |
| 11 | 940 | 800 | 675 | 50.5 |
| 12 | 941 | 771 | 677 | 27.1 |
| 13 | 968 | 801 | 684 | 40.4 |

The material requirements are 850, 750 and 650. Cryofluid flows during
construction. A continuous earlier titanium priority (`cold`) displaces
other deliveries and leaves a 1384-tick gap before ship three on seed 11.
Selling two blast drills (`double`) gives next-ship gaps of 1132 and 1167.

### Earlier candidate and fallback

The `reserve` case joins the following changes. No decision reads the seed.

1. Put an unset inverted sorter at (31,29) in `surge1`. On entry to
   `second-row`, switch the unloaders at (31,28) and (66,67) to the unused
   spore pod filter. The existing smelters can finish buffered batches.
2. Sell the same 19 northwestern drills before `s052-384`. On the preceding
   `s066-492` step allow a small manual copper delivery when the core has
   at most 30. This fires at tick 15740 for 26 and 32 copper on seeds 12 and
   13. Seed 11 needs no extra trip.
3. Keep the thorium blast drill at (43,39), the laser drill at (36,31) and
   their two pumps through the dome build. Reclaim them at the beginning of
   `stop-surge`. Keep all three Polys, the move to (56,43) and assist with
   hold position. All three have a T4 plan in range on the first update.

| Seed | Original first | T4 start | T4 finish | First | Second | Third | Saved | Gaps |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| 11 | 19660 | 17011 | 18135 | 19617 | 20746 | 21875 | 43 | 1129, 1129 |
| 12 | 19701 | 17041 | 18156 | 19691 | 20821 | 21950 | 10 | 1130, 1129 |
| 13 | 19713 | 17050 | 18175 | 19671 | 20800 | 21929 | 42 | 1129, 1129 |

Two independent three-seed runs matched these releases. A separate
diagnostic run on seed 13 gave 19693. Desktop tests on seeds 11–13 gave
19659, 19665 and 19704, with 19631 on a repeat of seed 11. All gaps passed.

### Why the changes belong together

| Seed 11 case | 120th alloy in core | Total alloy in | Surge discard Cu / Pb / Ti / Si | T4 finish | First |
| --- | ---: | ---: | --- | ---: | ---: |
| `base` | 16464 | 122 | 35 / 21 / 20 / 35 | 18180 | 19660 |
| `sort` | 15983 | 153 | 38 / 37 / 20 / 39 | 18274 | 19765 |
| `drain` | 15983 | 121 | 2 / 21 / 16 / 26 | 18173 | 19662 |
| `refund` | 15983 | 123 | 12 / 1 / 11 / 12 | 18322 | 19807 |
| `reserve` | 15983 | 123 | 12 / 1 / 11 / 12 | 18135 | 19617 |
| `tight` | 15983 | 123 | 12 / 1 / 11 / 12 | 18135 | 19616 |

* **Backflow.** The initial belt at (31,29) showed at least 60 thorium, 130
  lead and 128 plastanium alongside 56 alloy. These are positive inventory
  changes on the belt. Material flows back to shared storage and occupies
  transfer opportunities. The other return at (64,67) showed only 66 alloy.
  Removing recirculation advances the quota by 481 ticks, but the original
  teardown time buys 31 extra alloy versus the recording. This costs 93
  copper, 124 lead, 62 titanium and 93 silicon.
* **Draining.** `drain` idles both unloaders at `s054-396`. One step earlier
  (`early-stop`) leaves 117 alloy. Applying the stop without the sorter at
  `southeast-dome` (`stop-only`) leaves 115. Both miss the dome. The final
  `reserve` schedule hits 123/124/124 on the three seeds. Seed 11 cuts the
  two smelters' discarded inputs from 111 to 36. Charging 12 inputs for the
  extra alloy leaves 63 fewer inputs spent or lost at these sites. The same
  trick at the two first silicon smelters (`starter-stop`) cuts discarded
  coal/sand from 9/19 to 2/13 but delays the first ship to 19682.
* **Recovering phase fuel.** A manual trip from the old projector at
  (48,28) to the dome at (59,28) frees ten fabric. Leaving the old feed
  on immediately puts nine back. Stopping its manual feed as well
  (`recycle`) cuts discard from ten to two. T4 finishes at 18118 on seed
  11, but ship one slips to 19647. Seed 12 misses cadence with a 1168
  gap. Keep this as a resource-saving experiment for a new schedule.
* **Copper and thorium.** With only the sorter and drain, `s066-492` leaves
  five copper on seed 11. Two gates in the next step need eight. Waiting for
  the next copper delivery at 15890 delays the shipyard. The `refund` case
  advances the drill sale and retimes the stop to `second-row`. T4 starts at
  17012, 131 ticks earlier than the original. Running short on thorium
  extends construction from 1037 to 1310 ticks. Keeping the two drills
  longer (`salvage`) gives first releases of 19617, 19702 and 19704. The
  conditional copper trip in `reserve` also removes the preceding drill
  stall on seeds 12 and 13.
* **Reproducibility.** In one `drain` trial seed 12 hit 19699. Three separate
  repeats hit 19769. The first observed difference was a Poly tile at 16448,
  followed by a 12-tick change in the duration of the southern demolition.
  Treat differences of a handful of ticks cautiously. Every screened route
  here uses fresh game processes, with no state restored mid-run.

## What the machines were doing

All remaining diagnostics use the original seed 11 recording schedule
unless the case is named. First active means the first sampled update with
positive efficiency. A decrease in recipe progress counts a batch. A batch
may enter the building buffer, belt or core in that update. The ledger
independently records core arrivals and unsalvaged contents on demolition.

### Silicon startup

| Site | Built | Active | First output | Startup wait |
| --- | ---: | ---: | ---: | ---: |
| (31,62) | 3698 | 4085 | 4125 | 6.45 s |
| (31,65) | 3721 | 4096 | 4136 | 6.25 s |
| (24,65) | 4807 | 4884 | 4924 | 1.28 s |
| Hot crucible (25,21) | 7039 | 7371 | 7415 | 5.53 s |

The first pair waits for coal. Direct coal and an earlier core batch give
19789 and 19877 respectively. The third smelter initially lacks sand. At
crucible completion there are already 92 coal in the core. Pyratite and
sand reach the crucible earlier than the four required coal. A single
priority load (`fire`) advances `auto-plast` from 7501 to 7225. The multi-press
still finishes at 7906 with no graphite remaining. The first release slips
to 19768. Pair a faster crucible start with a graphite supply change before
testing another opening. The hot crucible produces 605 batches through
ship three and is active 90.6% of its life.

### Copper, cheap drills and the transfer clock

The first field gets 48 mechanical drills, the second 39. The northern
layout leaves copper accessible to Gamma when a build is stalled. Nine
more drills tie up 108 copper for 3.32 copper/s of dry nameplate production.
Even with immediate pickups, nominal payback takes 32.5 seconds after
placement. From ticks 61–3000 the 39-drill opening gets 1529 copper into
storage, including 252 single-item arrivals. With 48 the figures are
1441 and 29. Single arrivals are a proxy for idle mining.

| North opening | North finished | First release |
| --- | ---: | ---: |
| Original 39 | 1094 | 19660 |
| Original minus three | 1033 | 19730 |
| Repacked 39 | 1094 | 20643 |
| Repacked 39 plus eight at `lead-beds-2` | 1094 | 19837 |
| Repacked 47 | 1266 | 20298 |
| Repacked 48 | 1411 | 20380 |

Placement also changes pickup order and subsequent sales. The tests measure
these complete layouts. They do not establish 39 as a global optimum.
The shared clock is almost full by minute two. The player uses 119 of 120
possible deposits over ticks 3600–7199, and 130 of at most 133 during the
first weaver's lifetime. A core hop changes reach, while deliveries still
share one 30-tick cooldown.

For equal boost and full ore coverage, a wet blast drill yields 8.19 coal/s
or 11.11 sand/s. A dry mechanical drill yields 0.343 or 0.400. The respective
replacements need 24 or 28 dry drills, 288 or 336 copper and 96 or 112 ore
tiles, plus pickup slots. With water, 10 or 11 mechanical drills suffice
on paper before routing water and collecting the output. The temporary
coal drill alone produces 755 units from its first wrap at 13440 through
its last at 16145. Its block refunds 65 copper, 60 silicon, 75 thorium and
50 titanium before T4.

| Seed 11 replacement | First release |
| --- | ---: |
| Omit temporary coal drill and its supply line | 20704 |
| 12 dry coal drills with hand pickup | 20655 |
| 20 dry coal drills with hand pickup | 21158 |
| 16 dry sand drills for the second northeast sand line | 21639 |
| Earlier second northeast sand blast | 20041 |
| Water for six more existing sand drills | 19748 |

The useful follow-up is a shared water line and a short automatic return
for a smaller bank. Check the full pump and pickup cost. Each temporary
blast replacement must cover both its output and its pre-T4 refund.

### Thermal versus differential power

At tick 16200 the 12 thermal generators supply 145.8 power/tick in total.
The four differential generators supply 162.0. All are running at 2.25×.
The two technologies are already working together. Six thermals are a
useful comparison for an extra pair of differential generators.

| Unboosted installation | Cu | Pb | Si | Ti | Glass | Graphite | Nominal Gamma seconds | Gross power/tick |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Six thermal generators | 240 | 300 | 210 | 0 | 240 | 210 | 5.93 | 32.4 |
| Existing `diff-ne` with fuel and cooling | 222 | 296 | 200 | 185 | 130 | 0 | 4.77 | 36 |

The second row includes the unloader, mixers, two pumps, ten conduits
and node. Figures use `common.bill` before per-plan rounding and travel.
Allow up to 1.2 power/tick for the mixers, 0.5 titanium/s and about 0.545
pyratite/s before boost. Water throughput, fuel production and the timing
of the extra 185 titanium matter. Deleting only (13,21) gives an empty
battery and 87% satisfaction at tick 16500, a 22116 first release and a
1212-tick next gap. Also deleting (25,17) pushes the first release to
24293. Place, fuel and connect a replacement before removing capacity.
Adding a copy of the existing pair in place of six thermals would
release 210 graphite and 110 glass. The actual four-unit design below has a
different bill and a single shared unloader.

### Testing the supplied four-generator schematic

The [original code](routes/core-diff-four.b64) decodes to the 9×9
`core diff 4 water in` signed Gabriel. The [Fish version](routes/diff-ne-four.txt)
mirrors it vertically, adds four mechanical pumps and six conduits,
relinks the power node to (59,59), clears stale bridge destinations and
leaves the decorative message out of the timed build. It occupies an
11×11 bounding box. Center it at **(56,68)**, with the only unloader
at **(61,65)** on the west side of the northeast core. Keep the projector
at (60,61), the silicon smelters, alloy line and the y=61 returns.
This brings the map total to six differential generators.

The location matters. At (61,63) a pyratite mixer touched the core. In a
trial with three fewer thermals, 98 pyratite entered shared storage in
ticks 14600–19000. At (61,64) the mixers got no ingredients in the trial.
At (61,65) the supply worked, with no pyratite entering storage in the
same window. At 16200 all four generators were at 2.25× and made 162
power/tick together. In the 134 samples spaced 30 ticks apart from
15000 through 19000, 130 showed full output, averaging **160.19**
before mixer demand. Four pumps can deliver 63 water/s at 2.25×
against 54 needed. Both mixers and pumps were checked in the game.

| Installation | Cu | Pb | Si | Ti | Glass | Graphite | Nominal Gamma seconds |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| Original northeast pair + five thermals | 422 | 546 | 375 | 185 | 330 | 175 | 9.71 |
| Original northeast pair + six thermals | 462 | 596 | 410 | 185 | 370 | 210 | 10.70 |
| Four-generator Fish design | 477 | 614 | 370 | 345 | 262 | 8 | 9.66 |

The table uses the 160.8 block requirements including the item and liquid
bridges, sorters and water hookup. Against the six-thermal comparison the
new build saves **202 graphite, 108 glass and 40 silicon** for 160 more
titanium, 15 copper and 18 lead. Fuel and extra construction for mining
are separate. The extra power arrives after the early graphite shortage.

| Seed 11 case | First | Gaps | What changed |
| --- | ---: | --- | --- |
| `tight` | 19616 | 1129, 1129 | Two pairs, twelve thermals at 16200 |
| `four-ne` | 20212 | 1129, 1129 | Skip the three at `heat-next` and two at `standby` |
| `four-cut` | 20266 | 1130, 1129 | Also skip the last generator in `power-buffer` |
| `four-empty` | 19947 | 1129, 1129 | Five skipped and one last pickup from the southeast copper field |
| `four-clear` | 19886 | 1130, 1129 | Sell 26 northwest drills before `s066-492` |
| `four-retire` | 19851 | 1129, 1130 | Also sell two temporary thermals at `sell-th` |
| `four-twin` | 19764 | 1129, 1129 | Earlier thermal refund, two wet pneumatic drills and earlier alloy stop |
| `four-laser` | 19733 | 1129, 1226 | Laser titanium supply, misses ship three |
| `four-light` | 19733 | 1129, 1227 | Removing three late thermals still misses ship three |

* **Bridge the power transition.** At 14700 the `four-cut` battery reached
  zero and satisfaction was 84%. Keep the early thermal buffer. The
  `four-twin` test instead reclaimed (17,23) and (13,21) just after the
  upgrade, with five thermals left until after T4. Sampled satisfaction
  was 100% in ticks 14400–19200, with at least 18831 energy stored.
* **Recover copper before demolition.** In `four-ne` the next titanium
  blast drill finished at 16551. The 120th alloy arrived at 16062, and
  the late gate allowed 160 in total. A pickup of 70 copper at 14180
  during `s050-360` cuts discarded copper from 121 to 51. The earlier
  northwest refund in `four-clear` moves the blast drill to 15826 and
  the dome to 16266. That beats `tight` by 15 ticks at the dome.
* **Track the next bill.** `four-clear` starts T4 with 460 lead and 874
  titanium against 673 and 1212 on `tight`. The early dome gain disappears.
  The two wet pneumatic drills in `four-twin` restore T4 starting titanium
  to 1206, while lead is 548. The next experiment should move the new
  power purchase earlier only with an explicit lead and titanium schedule.
  Keep `tight` for recording.

The first `four-twin` three-seed trial gave the following result.

| Seed | T4 | First | Second | Third | Gaps | Copper lost at first sale |
| --- | ---: | ---: | ---: | ---: | --- | ---: |
| 11 | 18273 | 19764 | 20893 | 22022 | 1129, 1129 | 51 |
| 12 | 18597 | 20083 | 21212 | 22342 | 1129, 1130 | 119 |
| 13 | 18312 | 19793 | 20922 | 22051 | 1129, 1129 | 65 |

On seed 12, stock at tick 14210 was already 230 copper from drill refunds.
The 270-item trigger reduced the score of the last pickup. Sand won the
slot, and stock passed the trigger before the next deposit. After
`press-b`, 35 copper remained against 111 on seed 11. Building `ti-boost`
took 493 ticks instead of 74. Both seeds showed 100% sampled grid
satisfaction throughout the transition.

Raising the trigger to 330 (`four-stock`) secured a 70-copper trip at
14210 on seed 12. Discard dropped to 49, the first ship advanced by 224
ticks to 19859 and both gaps were 1129. The next candidate,
`four-balance`, also moved the northwest sale before `s064-468`, expanded
it to 30 drills and allowed a small top-up when `ti-boost` ran out.

| Seed | T4 | First | Second | Third | Gaps | First versus `tight` |
| --- | ---: | ---: | ---: | ---: | --- | ---: |
| 11 | 18229 | 19714 | 20843 | 21972 | 1129, 1129 | +98 |
| 12 | 18327 | 19821 | 20950 | 22079 | 1129, 1129 | +154 |
| 13 | 18258 | 19750 | 20879 | 22243 | 1129, 1364 | +92 |

Seed 12 misses the 5:30 target by 21 ticks. Seed 13 misses the third
ship interval. With the two tested schedules, the four-unit blueprint
works as a source of power but the recording route still wins on all
three seeds. A future opening can spend the recovered graphite earlier
by advancing the power transition and the oil line together.

### The first phase weaver

The (31,29) weaver exists from 9429 through 13391. It starts at 9460,
finishes batch one at 9580 just before the projector at 9587 and makes
its last batch at 12188. Its 962 active updates out of 3963 are 24.3%.
Of the idle updates, 2485 lack ten sand, 517 lack four thorium and one
lacks both. None has zero power. The six main machines are active for
93.7–99.5% of their lives.

Ten trips bring 164 sand and 82 thorium. To make 71 batches at the measured
speed would require another 546 sand and 202 thorium. At 30 per input
buffer this is at least 26 more deposits, against at most three spare
slots. Test automatic supply against **total phase by a common tick**.

| Seed 11 case | First weaver lifetime batches | All weavers by 13391 | Main six built | First release |
| --- | ---: | ---: | ---: | ---: |
| `base` | 16 | 162 | 12491 | 19660 |
| `priority` higher manual sand priority | 10 | 156 | 12388 | 19926 |
| `relay` reuse the later alloy unloader | 67 | 157 | 13234 | 20533 |
| `relay+water` also water six sand drills | 65 | 169 | 12949 | 20149 |

The unloader occupies a temporary site at (31,28) with the power node moved
one tile east. It ties up 25 titanium and 30 silicon before the main strip
is funded. The extra output is useful only if sand, thorium, and the
construction bill are covered. Keep the first batch on time, then protect
the main six. The priority case is especially sensitive to the timing of
the thorium trip.

### Separator on natural slag

Keep `tight`. One separator at (47,44) before the crucible delayed the
first ship by 50/37/19 ticks on seeds 11–13. All six gaps passed. The
seed 11 line finished at 6824. Its last belt reached 72 copper and 30
titanium at 13321, 108.3 s later. Glass, lead and power cost extra.
Starts before `second-laser` and `ne-node` cost 121 and 66 ticks on seed 11.

### Titanium return

The automatic line at `auto-ti` has 17 conveyors costing 17 copper. The same
number of routers costs 51. After the previous step at 5577 the first
single titanium arrival advances from 5739 to 5670. Gross receipts from
5578 to 6300 rise from 76 to 101, then converge to 237 versus 240 at 7000.
Receipts include any other titanium sources. First release becomes 19814
with `rt1`, or 19825 with routers on the other tested sections (`rt2`).
Test a short junction at the core if the quicker receipt unlocks a
specific bill. Keep the early hand pickups.

### The first four southeast presses

The existing layout already starts four presses before building the next
four. `west-trunk` and `press-row` provide the y=26 titanium and return
line, power and the first oil pump. `press-b` completes the upper row at
x=47,49,51,53 and y=24. This row also gets manual titanium. The table
counts completed batches strictly before each lower-row milestone. The
first two columns of ticks are the latest individual starts and first
batches among the four, measured in the production trace.

| Route and seed | All started by | All produced by | Lower row queued | Fifth built | Batches before queue / build |
| --- | ---: | ---: | ---: | ---: | ---: |
| `base` 11 | 15233 | 15259 | 15343 | 15396 | 25 / 33 |
| `tight` 11 | 15239 | 15265 | 15349 | 15402 | 24 / 32 |
| `tight` 12 | 15300 | 15343 | 15404 | 15456 | 23 / 31 |
| `tight` 13 | 15296 | 15339 | 15404 | 15457 | 23 / 31 |

The first row already returns plastanium to storage. Through tick 15348
on `tight` seed 11, the core held 228 after paying 35 for the crucible and
120 for four projectors. Starting stock was zero. The two earlier presses
at (24,63) and (24,66) had made 271 and 99. At least **13** of the upper
row's 24 batches had therefore reached the core before `preheat` started.

The press at (53,24) finished at 14952 and held ten titanium at 14980,
but first ran at 15124. Swapping the node and second press inside one
schematic left the seed 11 production trace unchanged. In `pump-first`,
moving (47,24) to the start of `press-b` forces the pump's power node at
(62,18) to finish first. This changes no sites, costs or hauling rules.

| Seed | First batch at (53,24), ticks saved | Upper batches before fifth | First ship, tight / pump-first | Pump-first gaps |
| --- | ---: | ---: | ---: | ---: |
| 11 | 57 | 34 | 19616 / 19701 | 1130, 1129 |
| 12 | 65 | 33 | 19667 / 19646 | 1129, 1130 |
| 13 | 54 | 33 | 19661 / 19853 | 1129, 1129 |

Each seed gained two early batches. All comparisons here use instrumented
replays. At T4 start, seed 11 had 15 more plastanium and 47 less thorium.
Seed 13 had 14 more plastanium and 42 less thorium. Both exhausted thorium
at T4 completion with full sampled grid satisfaction. Keep `tight` for
recording. Check thorium arrivals alongside any earlier oil supply.

## What a sub-five run would require

The strict cutoff is 17999. With the original seed 11 latency of 1480 ticks
from T4 completion and 1107 from dock readiness, the deadlines are 16519
(4:35.32) and 16892 (4:41.53). An uninterrupted 35.5 Gamma-second T4 build
with all three Polys takes about 969 ticks. It would have to start around
15550 (4:19.17). The third Poly currently starts assisting at 15560 and
the move to the holding point starts at 16024. Even the builders need an
earlier schedule.

The table below freezes each machine's original lifetime and per-tick
speed, then gives it unlimited inputs, perfect power and unobstructed
outputs. The second number floors progress **separately at each machine**.
Actual batches are the first number. Deadlines use the same downstream
latencies across targets. These are capacity checks on this construction
schedule. Moving machines, changing boost coverage or changing ship
service timing changes the calculation.

| First ship before | Phase by T4, actual / continuous | Plastanium by dock, actual / continuous |
| --- | ---: | ---: |
| 5:00 | 511 / 583 | 874 / 916 |
| 5:05 | 538 / 611 | 994 / 1036 |
| 5:10 | 576 / 649 | 1118 / 1161 |
| 5:15 | 613 / 685 | 1237 / 1281 |
| 5:20 | 650 / 722 | 1359 / 1403 |
| 5:24 | 680 / 752 | 1454 / 1499 |
| 5:28 | 710 / 782 | 1530 / 1596 |

* T4 costs 600 phase fabric. Two phase conveyors add 10 before boost fuel.
  At 16519 only 413 are in the core. The original run has produced 706 at
  T4 completion and holds one. Use roughly 700 gross as a working target
  with similar refills. At 5:00 even continuous operation misses this by
  about 117, or 17.3 seconds of six weavers at 2.25×. Each extra 100
  requires 1000 sand and 400 thorium.
* T4 and ship one alone require 450 + 650 plastanium. The hot crucible adds
  35, the four projectors 120 less one 30 refund, the dome 80 and the
  armored conveyor one. The resulting **1306** exceeds continuous output by
  390. At 2.25× this is 21.7 extra seconds on eight presses and 780
  additional titanium through them. Those eight currently complete between
  14946 and 15943. Even perfect operation leaves a 25-unit gap at 5:15.
* Later recipes must still sustain 850 silicon, 750 titanium and 650
  plastanium every 1129–1130 ticks. Spending inventory saved for ship two
  on the first load can give a misleading first-ship improvement.

### Remaining room on this schedule

For each bill, take the first tick when the combined production reaches
the quantity and add the original downstream delay. The last column is a
conditional earliest launch for that bill alone. The first two phase
figures separate the necessary hardware from estimated boost consumption.

| Gross bill | Observed production tick | Continuous production tick | Continuous plus delay |
| --- | ---: | ---: | ---: |
| 610 phase | 17396 | 16811 | 18291 (5:04.85) |
| 700 phase | 18123 | 17539 | 19019 (5:16.98) |
| 1306 plastanium | 17958 | 17852 | 18959 (5:15.98) |

The 1306th plastanium moves forward by only **106 ticks** under perfect
utilization. Even if every other bottleneck disappeared while the same
machine windows, boost, costs and dock delay held, the first release could
move by at most **701 ticks (11.68 s)** from 19660. Allowing for about
700 phase lowers this to 641 ticks. These ceilings overlap. With `tight`
and the same reference delays the corresponding continuous dates are
18963 for plastanium and 19017 for 700 phase. The first ship still needs
1617–1668 ticks of improvement to reach 17999 across all three seeds.
The production clocks must change, or the bills and downstream service
times must shrink substantially.

### Independent economic sensitivity

`python review.py --forecast` reruns [the divisible opening model](haul_bound.py).
The first two columns allow six smelters, local projector times of 164 and
177 seconds, and an opening drill bank through 110 seconds. The stretch
column allows six differential generators, projector times of 144 and 156,
the opening bank through 138, 98% utilization and 92% Gamma availability.
All cases reserve the dock burst and include three recipes. Scores are
weighted shortfalls, with smaller values preferable. They do not measure
seconds or success probabilities.

| Target seconds | Up to four differentials | Up to six | Stretch |
| ---: | ---: | ---: | ---: |
| 328 | 1.28 | 1.28 | 0.56 |
| 324 | 3.44 | 1.97 | 0.53 |
| 320 | 9.71 | 4.55 | 0.32 |
| 315 | 27.02 | 19.93 | 0.88 |
| 310 | 46.30 | 38.34 | 2.11 |
| 305 | 65.21 | 57.50 | 4.32 |
| 300 | 84.92 | 77.07 | 13.52 |

At 300 even the stretch solution leaves approximately 132 silicon, 88
plastanium, 31 phase fabric and 1.3 builder-seconds unfunded in one optimal
allocation. The model starts from the historical copper opening and uses
coarse time bins, approximate coverage, costs and lag. Its small residual
at 328 despite a working replay illustrates the approximation. Neither
the selected shortage mix nor the score proves a map-wide limit.

## Priorities for the next iteration

**First milestone, 5:24 on all three seeds.** This needs another three to
four seconds. Charge that time against the entire supply chain. Check the
first graphite bill along with any early silicon change, then the first
six weavers and the T4 lead and thorium balances. The old projector,
alloy pair and temporary thorium mines should be retired on the same
inventory schedule. At every change, check the next two recipes. Report
complete runs and retain a desktop trace before replacing the recording
version.

**Next milestone, 5:20.** Move the four-unit installation earlier only
with a new source of titanium and lead. Preserve battery charge until
the new generators are running, then retire the temporary thermals.
Use the graphite and glass saved to start the southeast plastics bank
earlier. Compare total phase and plastanium at 17719 and 18092 before
spending time aligning individual pickups. The schedule has enough
theoretical capacity here, but needs nearly full phase utilization and
an earlier T4 queue.

**Stretch milestone, 5:15.** At least one production window has to move.
Screen a different order for early titanium, boosted silicon, the main
weavers, oil supply, air line and dock. Retain spare power for the
transition. Advancing the T4 queue alone simply makes the builders wait.
Treat 5:00 as a redesign test until a schedule simultaneously pays for
phase by 16519, plastanium by 16892 and the next two full recipes. Even
the `tight` seed 11 trace at these original deadlines gives only 510/583
phase and 877/914 plastanium. This is the reason to stop local timing
search on this opening.

### What to test next

The northeast four-generator design has been supplied and tested. The
southeast presses need no new drawing for a four-machine start.

1. Keep the existing two rows and price an earlier construction order
   for the titanium line, oil and presses together. As stretch targets,
   screen a first batch from each of four by 13800 (3:50) and each of
   eight by 14400 (4:00). On `tight` seed 11 these events occurred at
   15265 and 16007, respectively 24.42 and 26.78 seconds later. Check
   sustained titanium supply and all three releases before promoting a run.
   At those exact first batches, 2.25× and 98% uptime thereafter give 824
   southeast batches by 16892. Adding the observed 484–487 northwest gives
   1308–1311 against 1306 needed. At 95% the total falls to 1284–1287.
2. If there is a cheaper solution for phase, price a two-weaver start
   with a direct sand source and a separate thorium feed. It must preserve
   the first projector before 160 seconds and beat 162 total phase by
   13391 without pushing the main six past 12491.

## Reproduction

Run `./setup.sh --with-bound` and `./verify.sh` at the checkout root, then
use the repository virtual environment and Java 21 in this directory.

```sh
python review.py base --flow
python review.py tight --seeds 11 12 13
python qualify.py "$(git rev-parse --show-toplevel)/tmp/world-observer/rush-boat-theory/review-tight.txt"
python review.py tight --flow --seeds 11 12 13
python review.py pump-first --flow --seeds 11 12 13
python review.py sep-pre --seeds 11 12 13
python review.py sep-pre sep-mid sep-late --flow
python review.py reserve --seeds 11 12 13
python review.py cold fabric recycle swap double swap+fabric --seeds 11 12
python review.py sort early-stop drain refund salvage
python review.py starter-stop stop-only fire fuel direct rt1 rt2
python review.py cu36 cu47 cu48 packed stagger
python review.py skip coal12 coal20 sand water early thin heat
python review.py relay relay+water priority --flow
python review.py --blueprint
python review.py four-ne four-cut --flow
python review.py four-empty four-clear four-retire four-laser four-light
python review.py four-stock --seeds 12
python review.py four-twin four-balance --seeds 11 12 13
python review.py base --flow --read
python review.py --forecast
```

The generated pair is `review-NAME.txt` and `review-NAME.haul`. Logs are
in `r_review-NAME_SEED` under the default
`tmp/world-observer/rush-boat-theory`. A command packs distinct construction
tables in a single JVM, even across multiple policies or seeds. Only the
packed construction data is shared. Each FishSync replay starts separately.
The default is three workers. Use `--workers 1` on a smaller machine.
`--blueprint` writes `core-diff-four-original.msch` and `diff-ne-four.msch`
to the same work directory and prints the adapted code.

`--read` reports existing logs without regenerating a route or replay.
`--flow` additionally writes an optional `flow.tsv`. It samples crafters
after each update, drill output on progress wraps, selected belts and the
T4 inventory every update, and generators every 30 updates. The progress
column on generator rows is the unscaled output. On T4 rows it holds the
cryofluid inventory. The summary checks dock stock 20 ticks after each
of the first two releases, close to the next loading deadline. Regular
replays clear previous diagnostics in their own output directory.
`review.py` reports failures without aborting the comparison. Use
`qualify.py` as the pass/fail check. No new routes enter the fitted model
or its held-out set.
