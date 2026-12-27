# Fish Rush Boat economy model

See [the calibrated opening and native replays](ramp-calibration.md) for
progressive payments, per-machine warm-up, step-size comparisons and
the distinction between T4 completion and a sustained fleet.

The first objective is a Sei at 6:30 or earlier. The eastern dome must then
sustain subsequent launches close to the native 18.7-second cadence. The
model buys both banks of twelve small silicon smelters by launch. A separate
constraint can require them early enough to finance the industrial ramp.

## Results

### Southeast cold start and sustained fleet

The 2026-12-01 southeast route placed the T4 at (74,33). In a native
rebuild with stocked input lanes and a waiting Bryde, it finished at tick
4412, started processing at 5564, and released at 6671. The 37.65 seconds
from completion to launch put the latest matching build completion at
5:52.35 for a 6:30 launch. Raw stock in the core still needs to travel into
the reconstructor. A funded chain without the waiting payload can take longer.
The mature route's consecutive releases were 1129 or 1130 ticks apart.

Use the southeast profile to price both the harbor dome (phase, plastics,
coolant and east oil) and the north dome over the two small-smelter banks.
The chosen purchase times are scenario inputs. To require enough stock for
three consecutive ships **and** enough ongoing production for further ships:

```bash
RUSH_SOURCE=tools/world-observer/examples/rush-boat
.venv/bin/python "$RUSH_SOURCE/economy_bound.py" "$RUSH_INPUTS" \
  --mode delivery --step 5 --fish-profile "$RUSH_SOURCE/fish-southeast-cold.toml" \
  --deadline 390 --launch-count 3 --sustain-after-launches --prestage \
  --omit-site silicon-crucible --omit-site silicon-crucible:hot --timeline
```

This pooled model can exchange ore and water across the map and purchase
fractional machinery. A feasible result is a schedule to test in the game.

### North harbor commissioning and coverage

Use [the north-harbor profile](fish-north-economy.toml) for current
planning. The solver applies nominal recipe rates to available machinery.
It accounts for power, ingredients and transport startup separately.
The old utilization sweep and the blanket small-smelter delivery haircut
remain available for reproducing the older model without the profile.

The profile uses the original Fish ore, heat and liquid survey, an
18 copper/s opening scenario through 3:00, and 8 s and 5 s of commissioning
for phase and plastics. The two offsets round the funded route's first
stage-completion-to-core-delivery times measured at a two-second sample
interval. Production is enabled by a completed investment old enough to
clear the offset at the beginning of the model interval. The model adds
a separate 0.72 s release allowance.

The northeast harbor dome reaches neither tar field. The southeast
industrial dome earns boost on the 18 eastern tar tiles and on modeled
phase and plastics capacity in its coverage. Its own build cost, surge,
ongoing power and fuel are charged separately. The default 5:30
industrial dome is a proposed commissioning time. Both domes require
their independent budgets. Without the southeast dome, the modeled
tar pumps supply at most 475.2 oil/s across 36 tiles. Full-rate hull
production at 18.72 s per ship needs about 521 oil/s for its plastanium.
This comparison covers tar pumps.

On five-second intervals, the full-rate profile finds a 5:48 witness
with the two banks installed by first launch, or 5:55 with the earlier
bank deadlines and the separate 3:00 projector. The first case moves to
5:33 on two-second intervals. Removing the two
commissioning offsets in the matched 5:48 case improves it by one second.
This model can still choose fractional placements and pooled grid and
item flows. A witness is a budget to qualify against actual routes.

```bash
RUSH_SOURCE=tools/world-observer/examples/rush-boat
.venv/bin/python "$RUSH_SOURCE/economy_bound.py" "$RUSH_INPUTS" \
  --mode delivery --step 5 --prestage --timeline \
  --fish-profile "$RUSH_SOURCE/fish-north-economy.toml" \
  --bank-deadlines 105 150 --industry-boost 180
```

For a comparison constrained to the fastest funded run, use
`--replay-gates` and omit the earlier bank deadlines and projector date.
This uses the sampled installation counts, first deliveries and first
productive T4 frame. The five-second model yields 9:33 with all the
replay restrictions, and 9:23 with the same upstream restrictions and
the T4 observation removed. The measured run released at 9:37.12.
The comparison attributes most of the gap to the rate at which the route
commissions capacity. The 9:33 result includes the observed T4 start as
an input. Alternate opening designs can solve without the replay restrictions.

### Compare complete copper returns and crucible purchases

The [copper return catalog](fish-copper-lanes.toml) replaces generic
copper drills with the six returns in `fish-capital-start.toml`.
It pays for each lane's actual conveyors, charges delivery startup,
and limits the north and south extensions to their shared belt capacity.
The opening can buy eight southeast drills and their return first, then
add six drills to that same belt. One north lane can instead add the
water kit for two of its initial drills. Gamma mining still consumes
Gamma time. Machine rates are unchanged.

With this copper topology, the five-second delivery model gives
6:36 with dry copper and 6:35 with the optional water kit. Both are
optimistic solutions with fractional construction. The wet case is
infeasible at 6:30 even in the relaxation. An integral lane search at
6:30 also rejected the dry case. An integral 7:00 copper minimization
timed out. Treat that run as unresolved. Other copper route layouts
remain possible.

At the same 6:45 first-launch deadline with a steady-state supply
requirement, minimizing construction copper costs 6,943.5 copper with
dry lanes and 6,931.9 with the water kit available. The wet result buys
the kit. This exchange saves about 12 copper and requires about 16 more
metaglass across the resulting schedules. The existing north return's
belt limits additional value once the lane is populated.

The [crucible catalog](fish-crucible-packages.toml) prices the complete
core-fed and full-heat startup layouts previously rehearsed. At a
matched 6:45 first-only deadline, retaining the full-heat option costs
5,094.8 copper across the whole modeled opening. Retaining the core-fed
option costs 5,302.1. The full-heat package itself costs 23 more copper.
Its higher output after commissioning saves about 207 construction
copper across the schedule. These comparisons budget both twelve-smelter
banks by launch. They permit fractional purchases elsewhere and do not
establish a sustainable ship feed from a single crucible.

Use the same Fish inputs as above and compare one option at a time.

```bash
.venv/bin/python "$RUSH_SOURCE/economy_bound.py" "$RUSH_INPUTS" \
  --mode delivery --step 5 --prestage --timeline --deadline 405 \
  --fish-profile "$RUSH_SOURCE/fish-north-economy.toml" \
  --copper-plan "$RUSH_SOURCE/fish-copper-lanes.toml" \
  --crucible-plan "$RUSH_SOURCE/fish-crucible-packages.toml" \
  --first-only --minimize-copper --omit-site core-fed-crucible
```

The local comparison receipts are under
`tmp/world-observer/rush-boat-fish/module-model/`.

### Whole-bank payment sensitivity

The [bank catalog](fish-silicon-banks.toml) uses the two
[existing layouts](small-silicon-layout.toml). Both passed native
placement validation on the original Fish map. The west bank quotes
1,019 copper, 303 silicon and 375 thorium. The east bank quotes
958 copper, 303 silicon and 375 thorium. These totals include the
local mining, water supply, grid fittings and return paths.

The model deducts the entire construction bill at purchase, reserves
the builder for each subsequent interval of construction, and credits
production after completion and the return allowance. Reserved local
coal and sand tiles count against the sector's extraction budget. The
west's wet coal drill capacity, the east's bridge capacity and the
fixture's 26.2 silicon/s combined delivery bound limit supply. There is
no additional utilization haircut. The eight-second delivery allowance
is a modeling choice pending per-bank timing evidence on the full route.

The price comparison fixes first release at 7:30 and requires sustainable
production. The time comparison keeps the same module order and varies
the launch deadline. The optional southeast starter is omitted in these
trials. Both main banks must be ready by launch.

| West and east purchase times | Modeled first release | Minimum construction copper at 7:30 |
| --- | ---: | ---: |
| 3:00 and 4:15 | 7:21 | 7,938.2 |
| 3:15 and 4:45 | 7:19 | 7,905.4 |
| 3:30 and 5:15 | 7:19 | 7,897.4 |
| 3:15 and 5:30 | 7:19 | 7,913.0 |

Earlier banks consume copper, graphite and titanium during the same
period that funds crucibles and the first industrial sites. Across
these tested orders, opening both banks earlier gives a later
modeled release. With the 3:15 and 4:45 purchases, the banks first
contribute in the 3:40 and 5:10 intervals. The 7:18 solve is infeasible
and the 7:19 solve returns a witness. This is a comparison of four
whole-bank schedules. The model still allows fractional sites in
the rest of the economy, where complete-kit pricing and siting
are required before converting a schedule to TAS.

Use this comparison to quantify the effect of an all-at-once purchase.
The 303 silicon in each complete bank pays for five blast drills at 60
silicon each and one large power node at three. The twelve smelters
themselves cost 360 copper and 300 lead. The 7:19 witness bought
fractions of generic crucible sites and excluded the standalone starter.
It cannot select between small-smelter and crucible openings.

```bash
.venv/bin/python "$RUSH_SOURCE/economy_bound.py" "$RUSH_INPUTS" \
  --mode delivery --step 5 --prestage --timeline --deadline 439 \
  --fish-profile "$RUSH_SOURCE/fish-north-economy.toml" \
  --copper-plan "$RUSH_SOURCE/fish-copper-lanes.toml" \
  --silicon-plan "$RUSH_SOURCE/fish-silicon-banks.toml" \
  --whole-silicon-banks --omit-site east-seed-silicon \
  --module-start small-silicon-west 195 --module-start small-silicon-east 285
```

### Fund operating silicon sections incrementally

The [incremental catalog](fish-silicon-incremental.toml) uses the
[funded route](fish-funded/route.toml). The native quote on the original
Fish save counts only the new blocks at each stage. The first western
section costs 123 silicon and feeds four smelters. Two more sections add
six and two smelters, with separate bills of 120 and 60 silicon. The
eastern twelve and their initial feeder together cost 120 silicon.
The southeast starter has an independent bill and supplies the first
western purchase. The western stages are ordered by construction
dependencies. Earlier sections keep producing during later construction.

With `--launch-count 3`, the solver pays for each of the twelve hull
stages at its own start. The first release is the deadline and the next
two are spaced by 18.72 seconds. The model allows stockpiles to bridge
these three releases. Its default steady-state check instead requires
production to replace every input indefinitely. The four hull recipes
alone need 1,040 silicon every 18.72 seconds, or 55.56/s. The banks
can fund three launches from production and stockpiles. Continuous
operation at that cadence requires additional silicon capacity.

### Calibrate the construction stages on the original map

Compile the funded TAS with `tas.py check --json`. For each prefix, keep
the steps through the named completion, append a long wait, and run
`EconomyProbe` as local Gamma on the original save. These are 60-second
core inventory differences during the wait, with no hulls or industry
withdrawing silicon. The east feeder test adds the three retained
blasts at (60,56), (71,54) and (71,58). The powered case also adds
`power-extra-1` and the large node from `phase-seed-1` at (60,37).

| Last built section | Silicon delivered per second | Final active/installed |
| --- | ---: | ---: |
| Southeast starter | 1.25 | 1/1 |
| First western four | 2.92 | 2/5 |
| Ten western smelters | 8.43 | 6/11 |
| Completed western bank and liquid hookup | 17.62 | 11/13 |
| Eastern twelve with initial feeder | 17.73 | 11/25 |
| Both banks with all east raw feeds | 14.77 | 14/25 |
| Both banks with all east raw feeds and the three thermals | 30.93 | 21/25 |

Counts are instantaneous. The added blasts draw power faster than
the existing grid supplies it. At the final sample the feed-only
variant supplies 39.2 against 52.4 requested per tick. Adding the
three thermals gives 55.4 against 52.9. The catalog accounts for the
measured silicon gains and charges separately for east generation,
grid reach and raw feeds. Feed output requires both the installed
east bank and its power package.

The [funded copper catalog](fish-copper-funded.toml) uses the same
native method. The east pair returns 8.85 copper/s. The northwest
stem and expansion bring the total to 21.23/s. To avoid requiring
the entire northwest field bill before work starts, resume the
model from the [native inventory at 1:12](fish-funded-prefix.toml),
after the queue has consumed copper as it arrives. The supply
receipts are in `tmp/world-observer/rush-boat-fish/incremental-calibration/`.

### Compare north and southeast industrial coverage

The southeast dome reaches the harbor, plastics, oil and coolant.
It uses a separate phase projector at 4:20 and pays the 110 additional
phase fabric quoted for the southeast harbor feeds. Under the same
measured opening, silicon schedule and phase projector, the southeast
model finds three releases at 8:02, 8:20.72 and 8:39.44 without a
crucible. The north profile with separate domes is infeasible at
8:05. At a common 8:20 deadline, the optimized construction copper
after the prefix is 6,066.5 in the southeast and 7,168.6 in the north.
The 1,102.1 copper difference includes upstream construction. It
depends on the generic extraction and factory budgets.

The 8:02 witness reaches roughly 83 titanium/s during 7:30–8:00.
Optimize the peak return before sizing new lanes. At the same
deadline, `--minimize-peak-return titanium` gives 67.148/s. The
independent minima for thorium and lead are 22.936/s and 27.867/s.
These are requirements of separate relaxed schedules. A working
opening must cover the materials at the same time. The paused
mine prefix with both banks returned about 12 titanium/s.

The combined native placement check rejects the southeast naval
factory at (71,35) on an existing mechanical drill. The dome and
its fuel route also occupy the terminal blocks of both eastern
copper returns, and the later hull yard occupies the startup smelter.
The shared profile now stops both copper returns at 5:30 and the
starter at 6:40. It credits no deconstruction refund. At a matched
8:20 first launch, the southeast construction bill still saves
about 1,020 copper over the north model, while the two closures
remove about 1,503 copper of automatic income by the first launch.
The models can reallocate player mining. There is no evidence yet
that the shared harbor saves net copper with the original exits.
The earlier 8:02 witness used the two unobstructed returns.

```bash
.venv/bin/python "$RUSH_SOURCE/economy_bound.py" "$RUSH_INPUTS" \
  --mode delivery --step 5 --prestage --timeline --deadline 500 --launch-count 3 \
  --fish-profile "$RUSH_SOURCE/fish-shared-dome-economy.toml" --industry-boost 260 \
  --copper-plan "$RUSH_SOURCE/fish-copper-funded.toml" --opening-copper-cap 180 21.25 \
  --native-prefix "$RUSH_SOURCE/fish-funded-prefix.toml" \
  --silicon-plan "$RUSH_SOURCE/fish-silicon-incremental.toml" --whole-silicon-banks \
  --module-start first-four-fed 150 --module-start second-four-fed 175 \
  --module-start last-four-fed 195 --module-start second-twelve-smelters-1 230 \
  --module-start east-grid-power 245 --module-start east-bank-feeds 255 \
  --omit-site silicon-crucible --omit-site silicon-crucible:hot
```

Add `--minimize-peak-return titanium` to minimize the required
interval-averaged return for that material. The solver can bring
mining forward and use core stock between intervals. This checks
the smallest peak the economic model can schedule at the fixed
deadline. It leaves the running game's ore coverage, lanes and
movement to the placement and timing checks.

### Replace the optimistic titanium budget with physical return lanes

[The southwest titanium layout](titanium-layout.toml) starts with six dry
pneumatic drills, then commissions wet blast drills in four tranches.
The layout uses both original titanium patches and returns through
separate lanes into the nucleus at (28,28). A native 160.7 component
test measured 60 seconds of titanium delivered after each cumulative
tranche, with fixture stock for construction and independent power.

| Completed section | Titanium/s | Additional construction copper |
| --- | ---: | ---: |
| Dry starter | 2.62 | 146 |
| Two southern blasts | 17.08 | 207 |
| Two western blasts | 31.57 | 221 |
| Three further southern blasts | 53.23 | 347 |
| Three further western blasts | 72.35 | 335 |

The full layout draws 45 power/tick and costs 1,256 copper, 600
silicon and 750 thorium before generation and grid wiring. Three
optional pumps cost 45 copper and 30 metaglass. They lift the
starter from 2.62 to 4.65 titanium/s, and the finished layout to
74.33/s. They can be built as soon as the starter is in place.
The [model catalog](fish-titanium-mines.toml) uses measured incremental
returns and the native incremental bills. Supply it with
`--mineral-plan` to replace the generic titanium drill assumptions.
Early graphite, silicon and titanium compete with the two silicon
banks. A late stage can only buy the cumulative fraction already
covered by its predecessor, including in the continuous relaxation.

With both silicon banks, no crucible, the measured copper opening and
these titanium costs, both harbor profiles are infeasible at 8:10 in
the five-second continuous model. Both admit a relaxed schedule at
8:40. The scheduler can still buy fractional tranches. These results
bound this blueprint set and do not establish a real 8:40 build.

Draft and check `titanium-layout.toml` on the original save with
`--spawn 28,28`. Pass the checked JSON to `EconomyProbe` for 125 seconds
with `28,28 --local-player --component-fixture 28,21`. In component
mode the probe provides starting construction stock and a power
source. To reproduce the partial returns, keep only the first one,
two, three, four or five steps from the checked JSON. To measure the
wet starter, keep the first and last steps. The test reports
isolated supply. The combined layout still needs a funded grid
and clearance against the rest of the economy.

### Historical model comparisons

| Model and opening | Calculated first Sei |
| --- | ---: |
| Ideal transport, no Poly, 5-second intervals | 4:05 |
| Actual home-sector placement and southeast dome coverage, no Poly, 5-second intervals | 4:05 |
| Delivery budget, both small-smelter banks allowed to complete by launch | 5:12 |
| Delivery budget, banks installed by 1:45 and 2:30 | 5:19 |
| Delivery budget, separate phase/plastics projector online at 3:00 | 4:58 |
| Delivery budget, early banks plus separate 3:00 projector | 5:04 |

The unboosted-opening delivery result moves from 5:12 to 4:53 when
stepping from five to two seconds. Smaller bins reduce the artificial
waiting time before the next purchase or first use of a new machine.
Use the five-second results for paired comparisons and reserve the
remaining margin for the physical route.

These are conditional results for the modeled technologies and commissioning
orders. The ideal and terrain models give a building's interval-average
production the benefit of end-of-interval ownership. The delivery model
pays for connections and new sites at interval start and activates them in
the next interval. It charges native whole construction ticks, models
conveyors, pipes, grid nodes and harbor interfaces as per-site allowances,
uses the measured small-smelter delivery rate of 26.2/s per 24 machines,
and reserves 0.75 s between payload stages. Unit times end at completion
of work. The first ship still needs its native exit clearance. Production
and construction in all modes use fractional sites and continuous recipe
rates. Pulse warmup, precise routing and stock transfer latency require
physical qualification. A first-only run can omit the separate
steady-state constraints with `--first-only`.

The input is the original finite Fish start at Gamma spawn (28,28).
The native runtime supplies 600 copper, 500 lead, 10 metaglass, 150 silicon,
5.4 starting power per tick, 3× construction and 2× unit production.
The home-sector survey uses inclusive bounds (9,8)–(88,104). It counts 385
copper, 349 lead, 480 titanium, 240 thorium, 720 coal and 1,392 sand tiles,
plus 36 effective oil tiles. The terrain model limits the effective ore,
liquid and heat footprints of boosted sites to the zone of the (66,35)
harbor, with an allowance for multiblocks whose footprints cross its edge.
It permits all other overdrivable factories to reach the configured rate.
The early industrial projector assumes a separate footprint covering its
modeled phase and plastics branches.

## Construction sequence to qualify

This is the delivery-model witness with early silicon banks and a 3:00
industrial projector. Gross production is cumulative and excludes starting
inventory. Track delivered totals before spending each stage's available
stock on the next group.

| Time | Work to commission | Gross Si | Gross phase | Gross plastanium |
| --- | --- | ---: | ---: | ---: |
| 1:30 | Cheap copper, lead and coal returns, graphite, glass and first wet titanium and thorium | 7 | 0 | 4 |
| 2:30 | Both small-smelter banks, starter steam and the first hot crucible and plastics capacity | 510 | 0 | 20 |
| 3:00 | Early projector and working phase and plastics branches, with recurring titanium, sand and power | 1,523 | 5 | 84 |
| 3:30 | Step up differential power, wet titanium and the boosted phase and plastics branches | 2,860 | 123 | 265 |
| 4:00 | Start paying for T4 while preparing the first Risso, surge and cooling | 4,275 | 329 | 615 |
| 4:30 | Risso completed, Minke in later transit and T4 progressing toward funded completion | 5,689 | 534 | 1,053 |
| 4:46 | Start the 2.5× Sei upgrade with a Bryde, T4, all three item inputs and cryofluid | | | |

The opening buys cheap parallel ore extraction before the larger machines.
It then starts plastics and uses it to buy hot silicon crucibles before the
phase and harbor demand peaks. Compare those paths against the small-bank
feeders using the delivered raw inputs. The witness assumes two complementary
fuel plants, steam while the early stage grows and differential during the
industry buildout. It funds the T1–T3 line alongside T4 construction. Only
the first Bryde runs without the dome. The dome and recurring sources must
carry later hulls at the 18.7-second cadence.

The native placement check found four disjoint full-magmarock crucible
sites at (21,25), (25,21), (18,25) and (21,22). Each has heat 6.75 and a
nominal unboosted output of 21.33 silicon/s with full feed. Reserve heat
tiles between this group and the thermal generators before laying either
branch. The same check accepted the industrial projector at (57,25).
Its fueled radius covers the existing phase pair at (47,31) and (49,31)
and the compressor pair at (64,20) and (67,20). The expanded plant
footprints and their continuous supply still need qualification.

A TAS implementation should buy the opening in small productive sections,
return independent feeds to the cores, and release the next section from
working-building and spendable-stock gates. The gates should leave T4
construction eligible while its raw materials arrive. Qualification starts
with the raw economy, glass, both silicon banks and the projector's actual
feeds. An end-to-end run becomes informative once that section can fund
the phase and plastics ramp on this timeline.

The early-bank and projector route reaches 5:47 when all economic machinery
is usable for 85% of the modeled time and 6:30 at 75%, before ship clearance.
At 65% the model cannot meet that opening's fixed deadlines and sustain the
line within 7:15. This jointly varies extraction, supply plants and
generation. It keeps the harbor at full speed and deducts each recipe from
the same resource balance. The delivery qualification should therefore
reserve an operating margin above the 75% case across the whole chain.

Use the 85% case for the first physical qualification. At 3:00 it needs
about 640 gross silicon and 45 gross plastanium. At 4:30 the targets are
304 phase and 442 plastanium. At 5:30 the first T4 upgrade is already
working, with cumulative production of roughly 623 phase and 1,299
plastanium. Keep construction gates on the remaining expense and live
inventory. Use the gross totals to assess the run and verify that earlier
spending has financed the next stage.

## Rehearsed opening

[Fish capital start](fish-capital-start.toml) is an independently runnable
opening for the original Fish start. The opening benchmark at commit
`f400e745` retains the fast southeast copper
starter and adds four northwest returns in funded sections. Two wet
pneumatic drills deposit titanium in the northwest nucleus. When the first
compressor becomes affordable, the same line feeds it directly and sends
surplus titanium to the nucleus. Two local oil pumps feed the compressor.
The first six northern smelters are built while this titanium accumulates.
The southeast kiln opens while the cooled thorium drill prepares the first
phase construction bill.

Two fresh local-player rehearsals in the official 160.7 runtime produced
the same observations on the finite Fish start at (28,28).

| Checkpoint | Native observation |
| --- | --- |
| 2:03 | First six northern smelters installed |
| 2:17.27 | First compressor and its feeds installed |
| 2:25.30 | First plastanium observed in the core, compared with 4:12 on the earlier industrial route |
| 3:00 | 35 plastanium, 198 silicon and 88 thorium in the core |
| 3:30.37 | First phase section installed |
| 3:36 | First phase observed in the core |
| 4:00 | 89 plastanium, 10 phase, 154 silicon and 69 metaglass in the core |
| 4:20 | 104 plastanium, 18 phase, 206 silicon and 114 metaglass in the core |

The 3:00 silicon balance accounts for about 188 produced plus the 150 in
the starting inventory, after construction payments. The 85% model calls
for 640 produced by then. At 4:00 there are also only 10 of the 136 phase
and 89 of the 183 plastanium in that model's production schedule. The
opening establishes earlier plastics without funding the simultaneous
industrial ramp. Keep the first productive branches in the next test and
qualify the silicon and phase capacity together before timing the harbor.

Compile the opening with `tas.py draft` and the Fish save at spawn
`28,28`. Use the generated `opening.toml` for `tas.py check --json`,
then pass the checked steps to `worldobserver.EconomyProbe` for 260
seconds with `28,28 --local-player`. The local-player option exercises
the copper mining used during build shortages.

### Hot silicon and powered phase pair

The benchmark at `775a7b98` adds dedicated central coal and southeast sand returns
while thorium is accumulating. The first hot crucible at (21,25) takes
coal, sand and pyratite from the southwest nucleus. Its pyratite bridge
crosses the existing titanium return. The generic unloader supplying the
pyratite mixer has a dedicated receiving neighbor to keep the raw feed off
the return belts. Two northeast steam generators draw coal from the core.
They have their own coal return and are online before the second phase
weaver and its wet thorium drill are commissioned.

| Match time | Capital start at `f400e745`, Si / phase / plastanium | Hot silicon and phase pair, Si / phase / plastanium |
| --- | ---: | ---: |
| 3:00 | 198 / 0 / 35 | 198 / 0 / 35 |
| 4:00 | 154 / 10 / 89 | 169–176 / 0 / 57 |
| 4:30 | 236 / 22 / 113 | 102–108 / 9–10 / 85–86 |
| 5:00 | 316 / 35 / 138 | 505–511 / 29–30 / 113 |
| 5:30 | 397 / 48 / 164 | 910–917 / 59–60 / 141 |

Values are core inventory from matched native rehearsals. The extended
route spends 35 plastanium on the crucible, so its cumulative production
at 5:30 is 176. Its core gains about 13.5 silicon/s and 1 phase/s from
5:00 through 5:30. The capital start gains about 2.7 silicon/s, 0.43
phase/s and 0.87 plastanium/s over the same interval. The crucible went
online at about 3:56 and the second phase stage finished around 4:22.

Building the first phase and the crucible in one queue drew silicon for
both before the crucible could pay back. At 5:30 that rehearsal held 808
silicon and 33 phase with the second weaver attached. A separate
phase-first sequence kept more phase at 5:30, with 74 phase and 656
silicon. The selected crucible-first sequence preserves more silicon
for the next foundry expansion, with the same 141 plastanium in stock.
The 5:30 comparison still leaves 564 phase and 1,123 cumulative
plastanium to reach the 85% economy schedule. The route demonstrates
the heat-based silicon ramp and two operating phase weavers.

The benchmark was rehearsed for 330 seconds. An industrial projector can
cover both weavers from (57,25), while the sand blast feeding the pair
lies beyond its fueled radius. At 2.25× their sand draw rises to 22.5/s
and their thorium draw rises to 9/s. Pre-qualify those two feeds and the
added power draw before commissioning the projector.

### Shared material expansion

The current route feeds a wet multi-press from a dedicated coal blast drill
and commissions it before buying further production. Two wet titanium
blasts and an independent wet lead blast feed the team cores. A second
rotary pump and two isolated titanium unloaders support four eastern
plastanium compressors alongside the northwest starter. The lower
row's input bridge ends apart from the product faces, and the oil router
feeds each row. The four eastern compressors were constructed by 6:04.

A second phase-pair arrangement places the projector at (52,33), where
it reaches both weavers, both thorium lasers and the sand blast drill.
The second weaver feeds the projector. Four additional thermals support
the increased power demand. The projector was installed at about 6:57.

| Match time | Plastanium in core | Phase in core |
| --- | ---: | ---: |
| 6:30 | 365–366 | 109–110 |
| 7:30 | 629 | 193–195 |
| 8:30 | 922–923 | 304–305 |

After the projector is online, net deposits averaged about 4.9
plastanium/s and 1.85 phase/s from 7:30 through 8:30. Moving the
first wet titanium blast ahead of the crucible in the earlier
three-compressor comparison raised 6:30 titanium from 1,081 to 1,657
while leaving plastanium near 270. Moving the multi-press earlier
funded the four eastern compressors sooner. The current route still
needs much earlier industrial capacity for a 6:30 launch.

### Northeast harbor fixture

The harbor blueprint fits the original terrain when translated 36
tiles north, with T4 at (77,64). The component fixture runs that
position with stocked machines, supplied coolant and fixture power.
It released at ticks 2,221, 3,346 and 4,469. The two later intervals
were 18.75 and 18.72 seconds.

To reproduce the component test, use
`java -cp "$RUSH_CP:$RUSH_TMP" HarborProbe "$RUSH_MAP" "$RUSH_TMP/runtime" --north-harbor`
with the native example class compiled as in the ramp probes. Rehearse
the current economic route for 510 seconds.

### Full northeast route

[Fish north TAS](fish-north-tas.toml) starts with the same finite
inventory and builds the harbor at (77,64). Two west-face coal
returns and the two steam pairs at the northwest nucleus leave
the northeast harbor ports free. The route prebuilds the lower
hulls without item feeds, waits for 300 phase fabric before
committing the surge smelter, and places the upper dock, dome and
coolant before attaching the unit factory feeds.

The order matters. An early version let the lower hulls produce
while the exponential reconstructor site was still empty. By 16:40
it had released 23 Brydes. The remaining dock position was still
unbuilt at 20:00. Building T4 first let the full route release a
Sei. Prebuilding without feeders also kept the later construction
budget in the core.

| Native replay | T4 building complete | First Sei | Second Sei | Third Sei |
| --- | ---: | ---: | ---: | ---: |
| 1 | 11:59.18 | 14:12.20 | 15:55.28 | 16:17.72 |
| 2 | 12:31.65 | 15:14.97 | 15:37.22 | 16:36.80 |

Both replays completed the build sequence and used the original finite
stock. At 6:30 both held 348 plastanium and 107 phase fabric. The first
T4 construction alone needs 600 phase. The observed later dispatch
intervals still depend on factory, power and item availability, beyond
the saturated component cadence.

Use the Fish save and spawn (28,28), compile the new route with
`tas.py draft`, and pass the checked steps to the native
`EconomyProbe` for 1,150 seconds with `28,28 --local-player`.
This is a finite-supply reference for the new harbor and the
current industrial route. Continue to use the faster original
replay as the timing benchmark.

### Steam and geothermal power on Fish

One coal-fed steam generator produces 5.5 power/tick. It uses
0.67 coal and 6 water per second. With one mechanical pump its
construction bill is 50 copper, 25 graphite, 40 lead, 30 silicon
and 10 metaglass before coal extraction and delivery. A thermal
generator on four magmarock tiles produces 5.4 power/tick and
costs 40 copper, 35 graphite, 50 lead, 35 silicon and 40
metaglass. It has no fuel or water bill. Use steam for early
buildouts limited by metaglass. Reserve the full-magmarock sites
for sustained power as the glass line scales, and retain the
sites needed for hot crucibles.

### Native checkpoint comparison

The [rehearsal report](README.md#compare-native-rehearsals) compared the
same finite Fish start on the replay-derived harbor route and the north
route with four phase weavers, two additional wet mineral returns and seven
steam generators on a dedicated coal drill.

| Measurement | Replay-derived harbor | North route with dedicated steam |
| --- | ---: | ---: |
| 3:00 small silicon installed / active | 1 / 1 | 7 / 1 |
| 3:00 gross silicon floor of 640 | 203 | 156 |
| 4:30 gross phase floor of 304 | 0 | 0 |
| T4 installed | 9:04.33 | 11:04.13 |
| First Sei | 9:55.70 | 14:33.62 |
| First two gaps | 19.22 s, 23.95 s | 34.58 s, third release unobserved |

In the faster route, copper blocked the initial expansion and the first
twelve-smelter stage for about 36 seconds each. At 4:30, seven smelters
were missing coal and eight were missing sand, with some machines missing
both. On the north route, five smelters were missing sand at 3:00. Add
working sand and coal capacity to the silicon purchase schedule before
funding another late industrial expansion. Keep the replay-derived route
as the first-launch reference. Both runs miss the deadline and sustained
cadence. Local receipts are under
`tmp/world-observer/rush-boat-fish/phase-scale/progress-comparison.txt`.

### Opening copper and compact hot silicon

At 3:00 the replay-derived route has a gross copper delivery floor of
3,120. The original 85% delivery-model schedule calls for about 6,870.
The measurement credits only finished-stage payments. The modeled
schedule can use wet ore at rates the current copper returns cannot all
carry, and it requires a larger early copper investment.

Apply `--opening-copper-cap 180 RATE` to limit combined drill and player
deliveries during the first three minutes. The otherwise matched
five-second, 85% model with both early banks and the 3:00 projector
yields these conditional bounds.

| Copper delivery rate before 3:00 | Modeled first Sei |
| ---: | ---: |
| 18/s | 6:16 |
| 24/s | 6:06 |
| 31.5/s | 5:59 |

The 18/s scenario leaves 14 seconds to 6:30 under the model's other
assumptions. Copper throughput alone accounts for about 29 seconds
relative to the uncapped 5:47 model. The native checkpoints still miss
the early silicon, phase and plastics commissioning schedule.

The compact first crucible at (23,25) takes mixed inputs straight
from the core through one unloader at (25,26), eliminating the three
separate item feeds. Keep
(25,25) and (25,27) clear so the unloader serves the crucible.
Connect the output bridge at (24,27) to (24,30) and feed the core
through a titanium conveyor at (25,30) pointing east.
The power node at (25,24) from the opening grid connects the crucible.

| Matched opening | Crucible stage cost | Installed | 4:30 silicon delivery floor |
| --- | --- | ---: | ---: |
| Full-heat crucible and feeds at (21,25) | 150 silicon, 209 titanium | 3:56.82 | 422 |
| Core-fed crucible at (23,25) | 90 silicon, 146 titanium | 3:19.45 | 838 |

Both builds need 80 metaglass and 35 plastanium. The core-fed build
has three hot floor tiles, so its nominal output is about 9.5 silicon/s
compared with 21.3/s on full heat. At 6:30 the two runs held
82 and 79 phase fabric and 187 and 185 plastanium respectively.
Adding the tested lead and titanium returns and a separate steam
plant did not improve the full-route record. A follow-up bringing
the first thorium laser up to 2:15.13 and adding a second at 3:52.22
installed the fourth weaver at 6:22.58. It then ran out of silicon
during the upper dock feeds. Use the compact crucible as a startup
investment and budget a full-heat silicon expansion before the harbor.
The local receipts are in
`tmp/world-observer/rush-boat-fish/hot-opening/`.

## Poly

Player-controlled Gamma builds at 1.0 and has base speed 3.55. Poly builds
at 0.4 and has base speed 2.6. A solo control handoff reduces construction
and travel speed. A surviving Gamma can gain up to 40% construction rate
from one actively assisting Poly.

The dedicated route spends 260 copper, 205 lead, 220 silicon and 40 graphite
on the two plants and the unit recipes. The bare plants use 2.13 Gamma
construction seconds and the payload chain uses at least 22.5 seconds at
the map's 2× production before transfer and release. Two buildings bringing
the earlier chain online also need power and access. With a 60% assist duty
cycle, the additional construction capacity averages 24% of one Gamma.

| Opening policy | Poly delivered | First Sei, 5-second delivery model |
| --- | ---: | ---: |
| No Poly | — | 5:12 |
| Dedicated additive, 60% duty | 1:55 | 5:24 |
| Dedicated additive, 60% duty | 2:25 | 5:14 |
| Dedicated additive, 60% duty | 2:55 | 5:11 |
| Dedicated additive, 60% duty | 3:25 | 5:12 |
| Dedicated additive, perfect assist | 2:55 | 5:10 |
| Shared additive, 60% duty | 2:50 | 5:11 |
| Early banks and projector, no Poly | — | 5:04 |
| Early banks and projector, dedicated additive, 60% duty | 2:20 | 5:10 |
| Early banks and projector, dedicated additive, 60% duty | 2:50 or 3:25 | 5:04 |

Omit Poly in the first route. The early silicon competition costs more time
than the assisted work recovers. The tested late openings move the result by
one or two seconds. Sharing the additive assumes the first Poly can exit
before the naval payload chain takes over. If a later route makes
construction rather than resources critical, evaluate that switch using
its realized assist time and the remaining on-path construction.

## Reproduce

The example uses the official 160.7 runtime classpath from
[the ramp probes](ramp.md#reproduce-the-probes), the original Fish practice
save and the existing root Python environment with SciPy.

```bash
RUSH_TOOLS=tools/world-observer/examples/rush-boat
mkdir -p "$RUSH_TMP/economy"
javac -cp "$RUSH_CP" -d "$RUSH_TMP/economy" "$RUSH_TOOLS/native/EconomyInputs.java"
java -cp "$RUSH_CP:$RUSH_TMP/economy" EconomyInputs "$RUSH_MAP" \
  "$RUSH_TMP/economy/data" 9 8 88 104 > "$RUSH_TMP/economy/inputs.tsv"
.venv/bin/python "$RUSH_TOOLS/economy_bound.py" "$RUSH_TMP/economy/inputs.tsv" \
  --mode delivery --prestage --step 5 --bank-deadlines 105 150 --industry-boost 180 --timeline
.venv/bin/python "$RUSH_TOOLS/economy_bound.py" "$RUSH_TMP/economy/inputs.tsv" \
  --mode delivery --prestage --step 5 --poly-ready 0 115 145 175 205 --assist 0.6
```
