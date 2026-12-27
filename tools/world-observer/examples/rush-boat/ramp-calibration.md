# Fish SW opening and the 390 second target

Measure the first **Sei leaving the dock**, followed by two intervals of
1,129–1,130 ticks. Stop at the third release. Replays here use Fish,
southwest Gamma (28,28), 600 copper, 500 lead, 10 metaglass, 150 silicon,
3× construction and 2× unit speed on native 160.7. A pooled solution is a
candidate for layout work. Only finite runs count towards the target.

## Native fleet results

### Return belt throughput

The [lead route](fish-southeast-lead.toml) now turns north at (27,49)
and east at (27,50). Both cells were boosted to 2.25× while (28,49)
stayed at 1×. The new route needs neither the y=48 bypass nor its battery
relocation. In the late salvage step, clear the moved drill at (20,56).
The former target at (18,60) no longer contained a blast drill. Two
obsolete pump targets in s048 were also removed. A diagnostic replay
checked 170 demolition targets and skipped none.

The 160.8 probe counted items removed from each conveyor into the next
building during ticks [17100,20700), or 4:45–5:45. All three y=61
outputs faced the nucleus. Each entry below is lead / metaglass per
second, rounded independently. This comparison precedes late salvage.

| Belt | Two generators recovered, y=48 bypass | New turn, no bypass |
|---|---:|---:|
| (27,49) upstream | 11.47 / 0 | 17.15 / 0 |
| (26,61) | 20.00 / 0 | 19.95 / 0 |
| (27,61) | 19.92 / 0 | 19.40 / 0 |
| (28,61) | 0 / 11.80 | 5.67 / 11.45 |

The third lane had room even when the first two delivered nearly 20/s.
The turn increased total lead receipts from 39.92 to 45.02/s while
metaglass fell by 0.35/s. Both drills at (21,47) and (20,51) averaged
full efficiency in a separate 15-tick sample window from 16500 to 21990.

In [lead-comparison.tsv](lead-comparison.tsv), `turn` removes the
temporary y=48 bypass and moves the corner. `recover` fixes the drill
salvage coordinate. `clean` is the published 114-step route after
removing two skipped pump orders. All three clean desktop trials
(23288, 23246, 23280) and all four standard clean 160.8 probe trials
met both timing goals. Two of six earlier desktop recover trials ran
over 6:30 and one had a 1133-tick refill. The dropped orders were no-ops.
The small clean sample does not establish a timing improvement. The
separate instrumented demolition audit finished its first ship at
23477 ticks. Instrumented runs are for checking behavior only.

### Lead bypass and runtime comparison

The [paired runs](lead-comparison.tsv) use four layouts. The original
`switch` is the tick-zero control. The first `upper` revision moved the
y=59 belt as described below. The `side` revision also moved two batteries
down, removed the pump at (21,46) and added seven ordinary belts in s035
from (23,48) to the kiln at (29,49). The intermediate `both` layout
adds the power links and recovers both generators. Use the
switch flags. The extra links go in s020 and s024, and the player recovers
the east and north generators before s021 and west-smelters respectively.

On the same 160.8 headless test, with samples every 15 ticks from 16500
through 21990, (21,47) went from 14% efficiency and 9.1 lead in inventory
on `upper` to 100% and zero on `both`. This solves the mechanical drill's
blocked outlet. The blast drill at (20,51) still averaged 84% efficiency.

In the desktop rows, the default capture batch was 24 ticks and the
`-12x` repeat used 12. Both used one logic tick per update. The first
six seeds gave median first ticks of 23361.5, 23303, 23313.5 and 23255
for switch, upper, side and both. The original switch missed 6:30 three
times in this batch. It won the earlier three-seed comparison. On both,
all nine desktop runs reached 6:30, with one 1144-tick refill. Five
160.8 probe trials met both goals, but one of five 160.7 trials had a
1141-tick refill. Do not assume a full-rate guarantee from a fast first.

**Correction after the [160.8 retest](README.md#lead-belt-retest-on-1608).**
The earlier seeded `probe-160.8` rows in `lead-comparison.tsv` used a
Steam JAR ahead of a second game JAR on the classpath. The single-JAR
control used server 160.7. Upper minus switch was −19, −10, +19 and −19
ticks with one JAR and +57, +56, +58 and +94 with two. Those two results
reproduce with one or two copies of the same official server 160.8 JAR.
The old opening trace diverged in build group order at tick 239 and
router copper at 243. The west-smelters delay rose from 21 to 97 ticks
and the s040 delay from 2 to 80. The old comparison cannot isolate a
release effect. The workspace now defaults to server 160.8.

### Upper lead belt and local power

The 2026-12-13 comparisons start at tick zero and use the switch flags.
The first upper-belt variant moves the mechanical drill at
(21,60) up one tile. The belt turns north at (22,59) and runs east along
y=60. A pump at (23,59) supplies the blast drill through (23,58).
The player removes the four drills at x=19,21 and y=55,57 before placing
the second blast drill at (20,56). This keeps the old y=59 outlet open
for (17,57). Neither a liquid bridge nor an item bridge is needed here.

In a separate native audit sampled every 30 ticks from 16020 to 22200,
the original (17,57) and (19,57) drills both held 10 lead and had zero
efficiency throughout. The new (17,57) and (20,56) averaged 0 and 0.47
lead in stock, both at full efficiency. The earlier (21,47) drill still
averaged only 18% efficiency. The upper change does not fix that outlet.

| Route | Native 160.7 first ticks, five runs | Median third | Desktop 160.8 first ticks, seeds 1–3 |
|---|---|---:|---|
| Switch | 23260, 23261, 23276, 23244, 23270 | 25520 | 23239, 23248, 23264 |
| Upper lead belt | 23244, 23245, 23239, 23232, 23248 | 25502 | 23283, 23305, 23351 |

Three more desktop runs of the upper belt at the original capture speed
gave 23318, 23264 and 23312 ticks. Both gaps were 1129 or 1130 ticks
throughout. Keep the desktop baseline
for timing. An item bridge across the pump ran faster on native but two
of three desktop trials missed 6:30.

**Combustion recovery.** The two early generators each return 25 copper
and 15 lead. Each supplies an isolated silicon smelter. Removing the
north generator dropped (28,67) to zero power even with spare capacity
on the main grid. Wire it via (33,64) and (38,62) to (41,59) before
removal, or link the east smelter via (61,27) to (59,26). With these
connections the affected smelters averaged 100% and 99.6% power in the
follow-up sample. In four native runs per layout, median first ticks were
23251.5 unmodified, 23242.5 with north recovery and 23274 with east
recovery. The north difference is within run variation.

**Early slag.** A large node at (43,43) allowed one separator to run at
about 120 s. First lead from (49,44) to (62,31) took 675 ticks on
conveyors, 549 on routers and 498 on routers with the last two cells
kept directional. Copper entered the all-router chain from the core
side. Four native trials with the directional exit gave a median first
of 23318.5 ticks at 120 s and 23307 at 137 s, against 23251.5 with the
original later start. These are separate switch-route comparisons.

With two pumps and two or three separators at x=47, each early layout
tested with working slag lines sampled power shortages. Removing extra
separators and the second pump before s040 reduced the two-machine run
to zero low-power samples but its first ship still took 23472 ticks.
Keep the single separator after s027. The additional-machine trials
were screening runs, not repeated timing estimates.

### Switching the titanium unloaders

[Switch](fish-southeast-switch.toml) uses `--batch-drills --supply-poly
--switch-dock --stop-after-sei 3`. The [batch command](README.md#quick-three-ship-comparisons)
runs the checked placement and movement queue with the player actions in
[EconomyProbe](native/EconomyProbe.java). Stock is finite throughout.

The [trial data](switch-runs.tsv) include three isolated desktop 160.8
replays of the checked route. The controller ran the same supply methods
as the native probe. Ticks include the initial spawn delay. Local desktop
event logs are in `D:/mindustry/projects/demo-videos/fish-feedback-1212/`
under the replay names below. Each folder includes the exact `route.json`,
`scene.json`, `events.tsv` and `record.txt` for that run. The local
desktop tests used `dock173.jar` from the same parent directory with
one tick per update, a private client directory and video encoding off.
Use the native batch command for a fresh build from source.

| Replay | Seed | T4 built | Fill ticks | First | Second | Third | Gaps |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| dock184a | 1 | 21872 | 376 | 23356 | 24485 | 25614 | 1129, 1129 |
| dock184b | 2 | 21868 | 375 | 23351 | 24480 | 25610 | 1129, 1130 |
| dock184c | 3 | 21859 | 374 | 23340 | 24469 | 25598 | 1129, 1129 |

The median first release was **6:29.18**, 304 ticks faster than the
[cargo desktop replay](#loading-the-first-sei-by-hand). Of those, 211
ticks came from finishing T4 earlier and 93 from the shorter interval
between T4 completion and release. At the observed median interval of
1,483 ticks the latest T4 completion for 6:30 is tick 21,917 (6:05.28).
These checks cover three ships in local play.

| Native 160.7 | Runs meeting both goals | Median first | Median third | Lowest sampled charge after T4 |
| --- | ---: | ---: | ---: | ---: |
| Keep the middle thorium drill | 18/20 | 23338.5 | 25598 | 0 |
| Switch | 24/24 | 23336.5 | 25594.5 | 9594 |
| Keep the drill, ledger on | 8/8 | 23358 | 25616 | 9451 |
| Switch, ledger on | 8/8 | 23355.5 | 25614 | 15014 |

To reproduce the `keep` control, omit `[39, 31, "blast-drill"]` from
`upgrade-plastics-return`. At tick 21,950 a diagnostic replay showed
all three thorium drills running at 2.5×. Keeping the middle drill exhausted the
battery in two ordinary trials, stretching the last gap to 1,251 and
1,460 ticks. Removing it preserved the cadence through ship three in
every trial here. The grid was sampled once a second.

In the eight switch audits Gamma reclaimed 69–80 titanium, 12–16
silicon, 9–15 plastanium and 9–10 fabric. Demolition still discarded
5–14 titanium, 1–5 plastanium and at most one fabric. Each audit
confirmed three Poly. The table leaves unobserved values blank. Compare
ledger and ordinary runs separately because inventory instrumentation
can change event timing.

#### How the dock fills

The additional titanium unloader at (67,29) feeds the short bridge
(68,29) → (72,29). It crosses the existing unloader and sorter line
without consuming another straight path into the west face of T4. Gamma
also brings 420 silicon, 210 titanium and 280 plastanium in thirteen
70-item loads. Air deliveries, compressor top-ups and ship deliveries
all share the same inventory and deposit cooldown.

| Event | Filter change |
| --- | --- |
| T4 reaches 550 titanium | (70,31) switches to silicon while fewer than 850 silicon are present. |
| T4 reaches 750 titanium | (69,29) switches to plastanium. Both long titanium feeds at (67,28) and (67,29) pause. |
| T4 reaches 850 silicon | (70,31) pauses. (70,30) supplies plastanium up to 650, then pauses. |
| `upgrade-plastics-return` finishes | The three short feeds resume their original settings. |
| `bottom-four` finishes | Both long feeds resume titanium after the first three presses on the bottom row are paid for. |

The player sets a coal filter to pause a lane. The cores receive no coal
in this layout. Clearing a filter would let the unloader send any item.
Filter changes use `Call.tileConfig` and can happen between deposits.
The first `dock-ready` event records the tick when all three ingredient
counts have reached the recipe. A release still needs the payload,
cryofluid, power and reconstruction time.

In a [six-pair bridge test](switch-bridge.tsv) all buildings and the
thirteen player loads stayed in place. The control used the coal filter
at (67,29) until `bottom-four`. The test counted titanium entering the
receiving bridge at (72,29), including stock waiting there before T4
finished. Between 175 and 177 titanium had reached that endpoint when
the first recipe was ready. With the lane idle, titanium was the last
ingredient in every trial.

| (67,29) feed | Median ticks to fill T4 | Median first release | Runs meeting both goals |
| --- | ---: | ---: | ---: |
| Idle | 517.5 | 23,504 | 0/6 |
| Titanium | 372 | 23,348.5 | 6/6 |

The median fill time fell by 145.5 ticks (2.43 s). This measures the
value of using an installed bridge. Removing the buildings would also
change construction time and material costs.

#### Where the construction time goes

* Connect the first oil pump after the third compressor in `s040-288`
  and bring the sand drill's water feed forward to `coal-east`. Both
  the plastanium for the thermal projector and the fabric for T4 matter.
* Recover the west pumps and drills in `s048-360` before the next thermal
  pair in `s047-348`. The returned metaglass replaces a wait on the kilns.
  Refill the lead projector at six fabric while Gamma is still in range.
  Waiting for five missed this delivery in the faster western build and
  ran the core out of lead during T4 construction.
* Feed two presses at (47,21) and (49,21) before their titanium line is
  complete. Hand-load three Mono and upgrade them to three Poly over two
  visits. Take fabric directly from (48,28) to the dome at (59,28) and
  supply its silicon by hand until `restore-dome`.
* Collect silicon and titanium from the two surge smelters during the
  preceding thermal build. The first smelter can disappear during one
  deposit cooldown. Collect plastanium before clearing the return belts.
* Start one cryofluid mixer, reclaim four weavers and the separator, then
  complete the other four mixers. At `upgrade-plastics-return` retire
  the middle thorium blast drill (39,31). The other two at (35,31)
  and (43,31) stay in service. Recover the northern lead projector,
  one lead blast drill and one laser drill. Build the thermal at (23,15)
  before the last row of compressors. Its fourth press follows the next
  two thermals. The test ends on the third release, even if more
  generation is still queued.

### Loading the first Sei by hand

[Cargo](fish-southeast-cargo.toml) uses `--batch-drills --supply-poly
--supply-dock --stop-after-sei 3`. Use the [batch command](README.md#quick-three-ship-comparisons)
to reproduce the native tests. The [trial log](cargo-runs.tsv) separates
desktop 160.8, native 160.7 and the two additional ledger checks. All times
below are ticks from the start, including the initial spawn delay.

| Desktop replay | T4 built | First | Second | Third | Gaps |
| --- | ---: | ---: | ---: | ---: | --- |
| Drain · air41 | 22472 | 24312 | 25441 | 26570 | 1129, 1129 |
| Cargo · cargo93b | 22079 | 23655 | 24785 | 25914 | 1130, 1129 |

The first ship gained 657 ticks (10.95 s). Construction finished 393 ticks
earlier. The remaining 264 ticks came from shortening the interval from
construction to release from 1,840 to 1,576 ticks. With that interval the
dock must be complete by tick 21,824 for a 6:30 first release. The desktop
route JSON matched the checked TOML. Its log is in
`D:/mindustry/projects/demo-videos/fish-feedback-1212/cargo93b/`.

* Start four extra northern copper drills before finishing the belts. During
  a copper or lead shortage, Gamma can take more of the same ore from
  nearby drills between deposits. The player still has a single inventory,
  a range limit and a shared 30-tick deposit cooldown.
* Start the coal and sand drills before the nine smelters in s031. Bring
  one thermal forward to `buffer-grid`. Put a dry pneumatic titanium drill
  at (13,30) and keep the water pump at (27,39) through the west rebuild.
* Hand-feed three Poly. Deliver phase fabric to the thermal, lead and
  silicon projectors until the three `restore-*` steps add their unloaders.
  The temporary projector at (48,28) returned ten fabric before demolition.
  Keep the first two southern compressor rows running while building the
  dock. Gamma tops up depleted presses at x=53 from the core.
* Build the five mixers during dock loading. In cargo93b the player delivered
  350 silicon, 210 titanium and 210 plastanium in eleven loads between
  ticks 22,079 and 22,469. The belts kept running. Reclaim machines for
  the lower row before converting the north lead field. At (32,23) the
  player can keep supplying titanium while building the last thermals.

In twelve standard native trials cargo finished all three ships, with
median first and third releases of 23,631 and 25,890. Eleven trials held
both gaps. The exception took 1,134 ticks from ship one to ship two.
None of the twelve had a sampled power shortfall. Four rechecks of drain
had median first and third releases of 24,365 and 26,626.5. Compare these
figures separately from the ledger runs. The two cargo audits both
deployed three Poly and discarded 71–73 titanium and 2–4 plastanium.

### Feeding three Poly by hand

The [drain route](fish-southeast-drain.toml) uses the same eight air
deliveries as hand. Move the phase projector to just after the
multi-press in s041 and add the fifth weaver (55,31) at the end of
that step. Remove the two alloy unloaders before s059. Build the
compressor at (53,21) before the dome and reclaim the smelters after
the dome. Keep the northern projector for the second plastic field.

One desktop 160.8 replay each, at 60 ticks/s. The local desktop runner
used the native supply routine. The compiled routes matched the desktop
inputs. Logs are under `D:/mindustry/projects/demo-videos/fish-feedback-1212/`.

| Route | Folder | First | Second | Third | Gaps |
| --- | --- | ---: | ---: | ---: | --- |
| hand | air34 | 24382 | 25511 | 26640 | 1129, 1129 |
| drain | air41 | 24312 | 25441 | 26570 | 1129, 1129 |

In the [native run log](air-runs.tsv), drain is `beforeDome` in batches
42 and 43. Without the ledger, all six trials finished, median first
24,300 and third 26,566. Five had full cadence. The other two gaps
were 1,145 and 1,154 ticks. Hand completed all twelve standard trials
across batches 38 and 42 at full cadence, median first 24,328.5 and
third 26,586.5. Batch 43 recorded one to two lead and 11–13 silicon
discarded across both alloy smelters for drain, compared with 36–38
lead and 38–39 silicon for hand. Both discarded 40 titanium.
These routes also differ in phase and plastic timing, so the overall
speed difference cannot be attributed to the alloy cutoff alone.

The previous air line had two filtered unloaders for the air factory
and one unfiltered unloader for the additive reconstructor. A single
unfiltered unloader at (67,65) can serve both. Keep the factory at
(69,64) facing north and move the reconstructor to (68,67) so both
touch the unloader. It can produce three Poly, although they arrive
later than with one unfiltered unloader per building.

The [hand-fed route](fish-southeast-hand.toml) keeps the original
factory centers (69,64) and (69,67). It omits all three unloaders
and changes the s054 and s055 waypoints to (58,44). That keeps the
player in range for a second pass. Use `--collect-drills`, `--prime-t4`
and `--supply-poly`. The last flag makes eight transfers using the player's
shared deposit cooldown (30 ticks on this map). The native runner waits
for the source, player and recipient to support a full load. No fixed
delivery ticks are required.

| Destination | First visit | Second visit | Three recipes |
| --- | --- | --- | --- |
| Air factory | 60 silicon, 30 lead | 30 silicon, 15 lead | 90 silicon, 45 lead |
| Additive reconstructor | 60 silicon, 60 graphite | 60 silicon, 60 graphite | 120 silicon, 120 graphite |

**Teardown.** Construction refunds cover the block requirements.
Contents remain on the previous building when the tile becomes a
construction site. The new `discard` ledger rows record those stacks
at the start of deconstruction. Keep them separate from core withdrawals.
For the two air buildings, the [matched trials](air-runs.tsv) gave
the following results with the inventory ledger enabled. Each row in
batch 35 has two runs. Hand has nine across batches 34, 39 and 43.

| Air supply | Poly | Silicon discarded | Lead discarded | Graphite discarded |
| --- | ---: | ---: | ---: | ---: |
| Three unloaders (weave) | 3 | 125–127 | 30 | 66–68 |
| One shared (one) | 3 | 101–102 | 30 | 42 |
| One per building (two) | 3 | 127 | 30 | 68 |
| Cut both before s056 (cut) | 3 | 46 | 15 | 17 |
| Cut both before s055 (early) | 2 | 13–14 | 0 | 13 |
| Eight deliveries (hand) | 3 | 0 | 0 | 0 |

Cutting both air unloaders before s055 left the third Mono without a
completed upgrade in both trials. For the alloy smelters, removing both
unloaders in s057 reduced discarded lead from 35–37 to 1–3 and silicon
from 39–40 to 11–13 in the cut versus cutAll control. Both smelters
still held 20 titanium each. In the no-ledger batch 32, cutAll had only
three full-speed intervals out of six. Compare timings within a batch.
The ledger replaces the core item module for accounting, and enabling
it has shifted opening timings even before the first air factory.

**Commanding Mono.** The [separate command trials](mono-runs.tsv)
used a diagnostic native runner, three fresh JVMs per case. The runner
gave each free Mono the game's enter-payload command and targeted the
additive reconstructor once it existed. In send, send4 and hold the
air factory faces east, starts before s045 and uses manual deliveries.
The hold case waits until at least tick 19,700 before issuing commands.
The diagnostic allowed partial deliveries, so compare these medians
only within this table. No command injection is needed on the published
route. Local experiment scripts and logs are under
`tmp/world-observer/rush-boat-fish/feedback12/` in `p28.py` through
`p33.py`, `p40.py` and `rr40/`.

| Case | Poly | First Poly | Dock feeds done | T4 done | Third Sei |
| --- | ---: | ---: | ---: | ---: | ---: |
| together, direct factory output | 3 | 19805 | 21475 | 22622 | 26719 |
| split, start factory before s049 | 3 | 19837 | 21508 | 22625 | 26724 |
| send | 3 | 19627 | 21466 | 22625 | 26723 |
| send4 | 4 | 19608 | 21463 | 22622 | 26722 |
| hold | 3 | 20017 | 21547 | 22631 | 26731 |
| auto, two unloaders | 3 | 19924 | 21538 | 22634 | 26734 |
| auto5, two unloaders and early commands | 5 | 19861 | 21639 | 22645 | 26743 |

Early commands advanced the first Poly by 178 median ticks in the
three-unit manual comparison. Only nine ticks remained by dock feed
completion. The T4 and third-ship times were essentially tied.

### Earlier phase weaving and staged recovery

Run [weave](fish-southeast-weave.toml) with the same drill collection
and single silicon delivery as [slag](fish-southeast-slag.toml). In ten
native 160.7 trials across batches 26 and 27, median releases were
24,355, 25,484 and 26,614 ticks. All 20 gaps took 1,129 or 1,130 ticks.
The [68 trial records](weave-runs.tsv) include the slower controls.
The first five timing columns give completion ticks for s042, s044,
s046, the parallel dock feeds and the T4 building.

One desktop 160.8 check per route, seed 1, in ticks at 60 Hz. Each
used a single 70-silicon delivery on T4 completion. All six gaps were
1,129 or 1,130 ticks. The local test runner and event logs are under
`D:/mindustry/projects/demo-videos/fish-feedback-1212/`.

| Route | Log folder | T4 start | T4 complete | First | Second | Third |
| --- | --- | ---: | ---: | ---: | ---: | ---: |
| [feed](fish-southeast-feed.toml) | rush25 | 21554 | 22568 | 24409 | 25538 | 26667 |
| weave | rush26 | 21613 | 22581 | 24423 | 25552 | 26682 |
| midFeed | rush27 | 21549 | 22578 | 24420 | 25549 | 26678 |

Feed leaves the fourth weaver and its drill in s044 and puts s042 just
before s041. It had six native completions with a median first of
24,400 and a median third of 26,659. All twelve gaps were on time.
The desktop checks favored feed by just 15 ticks at ship three.
Repeat both candidates before treating that small difference as stable.

Changes from slag

* Put s042 immediately after s043 to supply the (24,24) thermal projector.
  Move the sand drill (52,34) and fourth phase weaver (53,31) from s044
  to the front of s041. In batch 26 the median unloader completion moved
  from 16,103 to 15,476. The projector gets its boost while the player
  is still building out the phase line.
* Build compressor (49,21) in `preload-row`. Leave (53,21) for
  `second-row`. Reclaim the Poly reconstructor and its last unloader
  with the air factory after the dome, before committing to T4.
* After T4, fly toward (39,43) while clearing the separator and first
  three weavers. Keep the northern lead projector to boost the new
  compressors. On the return trip recover the sand drills at (48,34)
  and (52,34) and the weavers at (53,31) and (55,31) during
  `upgrade-plastics-return`. Keep the final weaver for phase supply.

Batch 27 reversed one decision at a time. Each case finished four
trials. The last column counts full-speed gaps out of eight.

| Case | Change from weave | First, median ticks | Third, median ticks | Gaps |
| --- | --- | ---: | ---: | ---: |
| weave | Reference | 24356 | 26614.5 | 8 |
| lateFeed | Delay s042 until immediately before s044 | 24752.5 | 27385.5 | 2 |
| midFeed | Put s042 immediately before s041 | 24383.5 | 26641.5 | 8 |
| lateWeaver | Restore the drill and weaver to s044 | 24411.5 | 26670 | 8 |
| latePress | Delay the compressor at (49,21) | 24342.5 | 26630.5 | 4 |
| latePoly | Recover the reconstructor after T4 at the former waypoint | 24466 | 26725 | 8 |
| keepMachines | Omit the four extra removals on the return trip | 24346 | 26681 | 1 |
| oldWaypoint | Fly to (57,47) on the first teardown | 24363.5 | 26625 | 7 |

All four lateFeed runs sampled low power. The old slag schedule also
supplies the projector late but has less early demand. In batch 26 one
of six slag controls recorded 14 low-power samples and finished at
27,364. Its third-ship median was 26,734.5.

The timing budget is still tight. In batch 26 the median weave run
started T4 construction at tick 21,519. Construction took 991 ticks
and the first release followed completion by 1,841 ticks (separate
medians). At those durations the 6:30 goal needs a construction start
by tick 20,568. Even instant construction at the current start would
leave only 40 ticks of margin. For the next experiment, compare elapsed
time to the parallel dock feeds as well as how much stock is ready
when T4 starts. Moving the build earlier alone can increase its duration.

### Temporary center separator

The [100-action route](fish-southeast-slag.toml) is `late` in the
[native 160.7 run log](slag-runs.tsv). Use `--collect-drills --prime-t4`
and stop on the third Sei. In batches 11, 12 and 14 all 16 runs finished.
Median releases were 24,486.5, 25,615.5 and 26,745 ticks. The third
ranged from 26,728 to 26,762. All 32 gaps took 1,129 or 1,130 ticks.
Two runs still sampled low power. These results only cover three ships.

One desktop 160.8 run with both transfers enabled released at **24,476,
25,605 and 26,734** (6:47.93, 7:06.75 and 7:25.57). The earlier armored
run without T4 delivery took 24,743, 25,873 and 27,002. The desktop
check used a local test runner with the probe's transfer logic. The
checked JSON matched the desktop input. Local event logs are under
`D:/mindustry/projects/demo-videos/fish-feedback-1212/primeLate/`.

Changes from the armored route, in construction order

* Skip the lead drill at (17,55). Before s028 build one mechanical pump
  at (46,45) and one separator at (47,44). Return along y=40 to the
  southeast core. Keep all graphite presses.
* Move the phase weaver at (51,31) from s044 to the front of s041.
  Move four thermals at x=17,23 and y=19,21 from s046 to s045.
  Keep water pumps (23,33) and (27,35) in s048.
* Move the dome unloader at (61,28) from s063 to s054. On T4 completion
  transfer one load of silicon from the nearby core. The probe uses
  the player's range, capacity, shared deposit cooldown and the dock's
  item acceptance. Each primed trial logged 70 silicon from (64,28).
* Reclaim the separator with the three phase weavers in `stop-buying-mono`.
  Keep the final thermal at (25,13). The desktop separator step finished
  at tick 11,399 and the teardown step finished at 22,809.

**Matched tests.** Each row compares third-ship medians within a batch
in ticks, at 60 Hz. Positive savings favor the first case. The last
column counts full-speed intervals among complete runs for each case.

| Batch | Cases | Trials each | Third | Saved | Full-speed gaps |
| --- | --- | ---: | ---: | ---: | --- |
| 9 | keep / dry | 7 | 26734 / 26789 | 55 | 13/14 vs 12/14 |
| 9 | front / frontDry | 7 | 26734 / 26789 | 55 | 12/14 vs 14/14 |
| 12 | late / dry | 6 | 26745 / 26787 | 42 | 12/12 vs 10/12 |
| 14 | late / dry | 6 | 26742.5 / 26784.5 | 42 | 12/12 vs 12/12 |
| 14 | late / laterDomeFeed | 6 | 26742.5 / 26823.5 | 81 | 12/12 vs 12/12 |
| 14 | late / lateWeaver | 6 | 26742.5 / 26781 | 38.5 | 12/12 vs 12/12 |
| 14 | late / restoreDrill | 6 | 26742.5 / 26738 | -4.5 | 12/12 vs 5/12 |

To reproduce `keep`, remove only the separator entry in the teardown.
For `dry`, also omit the entire `slag` step. The batch 9 pairs differ
only by that step, with the s067 thermal advanced into s044 for the
second pair. Building the line put `keep` 122 ticks behind at s028.
It was still 91 ticks behind at s039, then 185 ahead at s041 and 54
ahead at T4 completion. At s041, sampled build queues can lack both
graphite and titanium. The separator supplies both. These comparisons
measure the net effect of the whole line, including build time and
power demand. They do not isolate any single output.

The other batch 14 controls reverse one change each. Reclaiming both
western water pumps (`pullPumps`) finished five of six trials with zero
full-speed gaps. Restoring the lead drill improved first release by 27
median ticks but frequently delayed the next ships. For silicon, compare
the same `keep` input across batches 6 and 7. Enabling delivery saved
60 median ticks with all ten gaps on time in each batch. Batch 13 ran
without delivery and still gave `late` a 41-tick advantage over `dry`.
Savings from different comparisons need not add up.

**Power and timing.** In batch 11, reclaiming the separator in s057
or `stop-surge` instead of after T4 cost 24.5 or 27 median ticks.
In batch 12, removing only the slag pump after T4 had a slow run at
28,034. Omitting the last thermal saved ten median ticks for `trimLate`
but missed one interval. Keep the reserve for the three-ship target.

Both two-separator variants sampled low power in all six runs each.
One pump feeding two machines finished only four trials by 490 s,
with one of eight gaps on time. Two pumps finished six trials with
a median third of 28,394.5 and zero of twelve gaps on time. See the
[idle-machine test](#separating-purchase-cost-from-operation) below
for the difference between buying a second separator and running it.
The older negative single-separator result below applies to the older
build order.

### Armored dock feed and center slag

Use [the armored route](fish-southeast-armored.toml) with the same
`--collect-drills` option as the collection route. The multi-press at
(67,24) can dump graphite sideways onto the plastanium lane at (68,26).
One eastbound armored belt accepts the unloader behind it and rejects
the press to its south. In the old route, five of seven trials had graphite
at (76,29) about 7.5 seconds after T4 completion. All five were slow
first releases. None of the fourteen armored trials had that obstruction.

The full revision defers five pneumatic titanium drills until after the
first thorium lasers. It moves the (19,21) thermal into the next batch
and starts Poly before clearing the dock. Retire the air factory and its
two input unloaders before reclaiming the surge line. Finish the second
compressor row before the dock belts. Keep only (25,13) from the last
nine thermals. Check power again before using this for longer production.

Seven native 160.7 runs per case, medians in ticks. The [run log](armored-runs.tsv)
records build completions and release ticks. The poly column is the line
completion time. The last column samples the head item at (76,29) on the
sixteenth 30-tick sample after the reconstructor appeared.

| Case | T4 | First | Second | Third | Gaps of 1129–1130 ticks |
| --- | ---: | ---: | ---: | ---: | ---: |
| old, collection | 23045 | 25232 | 26361 | 27490 | 12/14 |
| guard, belt change only | 23046 | 24955 | 26090 | 27220 | 13/14 |
| new, full revision | 22843 | 24751 | 25880 | 27013 | 12/14 |

The new route ranged from 26,986 to 27,026 ticks. Two final gaps were
1,136 and 1,137 ticks. Reversing the second row and dock belts saved one
median tick but had a 1,218-tick gap in one trial.

**Center slag.** A separator makes one item per 35 ticks at base speed.
The copper, lead, graphite and titanium weights are 5, 3, 2 and 2.
One mechanical pump supplies 7 slag/s against demand of 4/s per separator.
At full power one separator averages 0.714 copper, 0.429 lead, 0.286
graphite and 0.286 titanium per second. Its 25 titanium takes 87.5 s
to recover at that rate, excluding startup and transport.

Tested before s028, with a return along y=40 to the southeast core.
Three runs per case on the earlier armored candidate with the full
thermal reserve and second row after the dock belts. Third-ship ticks
in run order, with a 490 s ceiling and immediate stop on ship three.

| Machines | Run 1 | Run 2 | Run 3 |
| --- | ---: | ---: | ---: |
| No slag | 27000 | 27011 | 27004 |
| One pump and one separator | 27083 | 27109 | 27090 |
| One pump and two separators | 28796 | 27455 | 29291 |
| Two pumps and two separators | 27451 | only two ships | 28855 |

In the first two-pump run, separators (44,44) and (47,44) had completed
204 crafts by 250 s. The seeded rolls gave 84 copper, 54 lead, 31 graphite
and 35 titanium before transport. The two machines and pumps cost 90
copper, 50 titanium and 20 glass before wiring and belts. At 300 s the
grid supplied 143.63 of 160.82 requested power per tick. Local experiment
files are in `tmp/world-observer/rush-boat-fish/feedback12/` under
`slag2/` and `proven/`.

#### Separating purchase cost from operation

The one-pump, two-machine test runs both separators. Seven slag/s is
short of the eight required for full speed, but the second machine
still runs. The comparison below explicitly disables machines in a
diagnostic probe. It uses the same two-machine build and belt layout
except for the single-machine reference. Four trials per case in
`feedback12/slagcf/`. Battery samples are once per second from 360 s
through 419 s, on the thermal projector grid. The last column counts
runs with at least one sample below one unit of stored energy.

| Case | Third ship, median seconds | Empty battery runs |
| --- | ---: | ---: |
| Single machine | 451.67 | 0/4 |
| Two built, second disabled | 452.58 | 0/4 |
| Two built, both disabled | 451.76 | 0/4 |
| Two running | 467.58 | 3/4 |
| Both disabled from 275 s onward | 455.17 | 0/4 |
| Both running with diagnostic power demand of 0.001 each | 464.92 | 3/4 |

In `both-pickup_0` the same 24 thermal generators averaged 2.25× at
380 s and 1.36× at 390 s. Battery storage fell from 12,950 to zero.
Projector power satisfaction reached 0.75 even with ten phase fabric
in its inventory. Its boost depends on efficiency, so a shortage can
also reduce generation. The lower compressors finished at tick 27,049
versus 24,696 in `idle-pickup_0`. Production and build timing matter
even when the direct separator power cost is almost removed. The initial
30 s difference is not a fixed penalty. In a second three-run batch
(`slagpower/`) the unchanged two-machine control itself had a median
of 457.10 s. Advancing one thermal before T4 gave 456.93 s.

### Drill collection

[Collection route](fish-southeast-collect.toml), Fish SW, 3× construction,
2× unit production. The native probe polls every five ticks. Below 15
copper or 50 lead it takes the largest matching drill stack in range,
giving copper priority. Both the drill and nearest core must be in
transfer range. It uses the player request and deposit calls and observes
the core deposit cooldown. No flight detour is needed. The six collection
runs each made 260 deposits totaling 287 copper and 61 lead. These are
gross transfers and include ore that belts could have delivered later.

Build the northern copper drills before their belts. Move the first sand
bank and its belts from s009 to s010. At s027 the new blast drill occupies
four tiles on y=59. Divert the remaining western feed via (16,59) to
(16,55) and the y=54 line. Leave room for the receiver by omitting one
mechanical drill. Move the y=54 trunk upgrade from s053 to s027. Place
the thermal projector after s040 supplies plastanium. In these runs it
finished at tick 15,684 versus 16,750 on the prior route.

Keep the northern oil feed. Remove both optional titanium feeds from the
dock core to the southern compressors. In a diagnostic run the (65,19)
and (56,19) bridges held coal and graphite at tick 24,415. Finish the
bottom compressors before thermal-3 to put local titanium to work sooner.

Six native 160.7 runs per row, median ticks through ship three. The last
column counts gaps of 1,129 or 1,130 ticks. The sole longer gap with
collection and local titanium was 1,135 ticks. The two-feed variant had
a faster median but more missed cycles. The results cover three ships only.

| Route | T4 | Bottom row | First | Third | On time |
| --- | ---: | ---: | ---: | ---: | ---: |
| Prior northern oil | 23492.5 | 25598.5 | 25428 | 27686 | 12/12 |
| Revised, local titanium, no collection | 23548.5 | 25010 | 25606 | 27864.5 | 12/12 |
| Collection, both feeds | 23055.5 | 24755.5 | 24958.5 | 27251 | 8/12 |
| Collection, middle feed only | 23041 | 24593.5 | 25087 | 27345.5 | 12/12 |
| Collection, local titanium | 23048.5 | 24584.5 | 25089 | 27347.5 | 11/12 |

Local evidence under `tmp/world-observer/rush-boat-fish/feedback12/`
includes `confirmPlayer/times.tsv`, `pick2/h0/pick.tsv` and the
fixed-zoom recorder (`player.py` and `player.ps1`). The 160.8 recording
released on ticks 24,943, 26,072 and 27,202.

### Northern oil and dock supply

Use [the northern oil route](fish-southeast-north-oil.toml). It changes
the dock feeds and relocates four of the sixteen compressors. No manual
transfers are needed. Local receipts are under
`tmp/world-observer/rush-boat-fish/feedback12/`. See
`north-oil-three-sei.tsv` for the release ticks, gaps and remaining
action at the third ship. The following comparison uses ten runs per
route from `selectcheck/three-sei.tsv`, with build ledgers enabled.
Times are medians in ticks.

| Route | T4 complete | First | Second | Third | Gaps within 1,129–1,130 |
| --- | ---: | ---: | ---: | ---: | ---: |
| Paired pumps, southern production | 23,565 | 25,757.5 | 26,887 | 28,016 | 20/20 |
| Northern oil, three dock lanes | 23,579 | 25,496 | 26,625.5 | 27,754.5 | 20/20 |

First release improved by 4.36 s. In six `early_*` runs, T4 to release
took 1,904–1,907 ticks. In the other four it took 2,184. The median was
31.78 s. This places the 6:30 target at roughly 5:58 for T4. A second
ten-per-route comparison (`defaultB`, no ledger, default JVM settings)
gave a median gain of 3.69 s. The northern route passed all 20 intervals
there. The paired route missed one at 1,136 ticks.

All 26 native replays of these orders passed both gaps. The cohort
includes those two batches, five `defaultA/fast_*` runs and the clean
rebuild in `accept-M0nH`. First releases ranged from 7:02.98 to 7:09.65.
The fastest run, `defaultB/north_9`, released at 25,379, 26,508 and
27,637. In four runs the third release preceded the end of `thermal-4`.
Keep its `pending` status separate from cadence. On desktop 160.8 at
one tick per frame, `northEarly` finished T4 at 23,636 and released at
25,545, 26,674 and 27,803. The desktop test used an isolated local game.

#### Where the extra plastic comes from

Keep the three lead blast drills until T4 is paid for. The western
drill at (20,51) supplies the kiln line. Removing it after T4 in
`leadfirst/W` left the lower returns waiting on glass until 459.6 s.
The boosted southern drill at (60,20) is important for lead. Removing
it in `leadfirst/S` stretched the first gap to 1,453 ticks. The northern
drill at (18,60) sits next to a second oil field and an existing projector.
The drill alone returns 60 silicon and 50 titanium, with no graphite.
Four compressors cost 320 silicon, 320 titanium, 460 lead and 240 graphite.

The following controls in `northfinal/three-sei.tsv` use the previous
dock, ten runs per row. Each row includes the earlier changes listed
above it. Plastic counts are median gross deliveries into the shared
core from 6:30 through 7:10. All 40 runs passed both gaps.

| Change | Third bank complete | Plastic delivered | First Sei | Titanium at ship three |
| --- | ---: | ---: | ---: | ---: |
| Paired route | 7:00.53 | 862 | 7:09.65 | 1,765.5 |
| Defer two thermals until after the last bank | 6:59.29 | 916.5 | 7:10.43 | 1,785.5 |
| Reclaim the north drill and pump | 6:57.48 | 944.5 | 7:09.41 | 1,802.5 |
| Install that bank on the northern oil field | 6:43.06 | 977 | 7:10.41 | 409.5 |

The relocation row splits the initial thermal group and changes the
approach point to reach both fields. It starts the third bank about
17.5 s earlier than the paired route and trades titanium reserves for
115 extra plastic by 7:10. The earlier `northwired` screen kept all
sixteen southern compressors and added four more. In `1c4d3` the
southern build stalled on silicon and graphite. Gaps were 1,205 and
1,566 ticks. Retire the planned y=13 row and its titanium line.

#### Spending the extra supply

In all ten unassisted `ncarry/control_*` runs only titanium was short at
the last half-second sample before T4 started production. The core still
held a median 956 titanium. Carrying 70 silicon, 70 titanium and 70
plastic with the core unit, 31 ticks apart, reduced the median by
3.83 s in this experiment. Both groups passed all 20 gaps.

The published route uses the freed row 28 for a titanium belt to
(72,29). Rows 26 and 27 carry plastic and silicon. Set the vault
unloaders at (70,30), (70,31), (70,32) and (69,29) to silicon, titanium,
plastic and titanium respectively. On T4 completion reclaim the air
line and the three western phase weavers. The weavers return 390 silicon
and 360 lead. Fly to (31,46) and switch the north field before the next
thermal bank. Install an
impulse pump at (14,61), draw titanium from (25,63), and use the old
lead return for the lower three machines. A separate bridge takes the
fourth machine's output over the titanium input. The four compressors
finished at a median 6:41.71. In the same 6:30–7:10 window, the final
route delivered 1,017.5 plastic versus 855.5 in its paired control.
The median titanium reserve at ship three was 270 versus 1,690.5.

Building four thermals first (`selectcheck/direct_*`) also passed the
initial ten tests. A fresh JVM replay in `accept-cWvQ` reached the first
ship at 25,385 but took 1,141 ticks to refill. Moving northern production
ahead of those thermals gained about 2.8 s on that bank's median finish.

### Paired pumps and five mixers

The [100-action route](fish-southeast-paired.toml) keeps both groups
on the southern oil field. Ten runs per
route used the same native probe, with a ledger in run 0 of each group.
Each stopped on its third release. The table gives medians in ticks.
Local receipts for this section are under
`tmp/world-observer/rush-boat-fish/feedback12/`, starting with
`three/summary.tsv` and the individual `three/{paired,sprint}_*/run.tsv`.

| Route | T4 complete | First | Second | Third | Gaps within 1,129–1,130 |
| --- | ---: | ---: | ---: | ---: | ---: |
| Sprint | 24,244 | 26,579.5 | 27,708.5 | 28,837.5 | 20/20 |
| Paired | 23,537 | 25,738 | 26,867 | 27,996.5 | 20/20 |

The new median first release is **7:08.97**, a gain of 14.025 s.
The range was 7:07.55–7:12.00. The fastest run, `paired_2`, released at
25,653, 26,783 and 27,912 ticks. Core plastanium at those instants was
2, 39 and 119. Silicon was 45, 0 and 19. These stocks exclude material
already loaded into the dock. In all ten runs, T4 finished with 0–2 lead
and 15–29 phase fabric. The median time from T4 to first release was
36.55 s. Holding that time fixed requires a 5:53.45 T4 for a 6:30 ship.

The same orders ran on the isolated 160.8 desktop client. With one
game tick per rendered frame, `dock60` logged the first three ships at
26,003, 27,132 and 28,261. With multiple single-tick updates per frame,
`dock21` logged 25,724, 26,853 and 27,982. These are local checks.
The existing 1080p recording shows the preceding sprint.

#### Opening and power

* The eastern plan lists 24 drills first. While flying in, Gamma reached
  12 core-side routers at ticks 182–204 and the first drill at 206.
  Drills buffer ore until transport is ready. Construction needs the ore
  in the core. In `early/{base,e1,w1,ew1}`, s010 finished at 86.5 s
  with the original order, 86.8 s with all 40 drills first, 85.3 s with
  paired pumps and 85.8 s with both changes. Keep building in range
  during flight. Pairing alone increased 30 s copper receipts from 449
  to 461 including manual mining and excluding the starting refund.
* One mechanical pump supplies 7 water/s. Two drills take 6. Pumps at
  (67,46) and (71,46) each feed one adjacent drill and a second via a
  conduit. All four had water at 30 s. Omit (70,46), pair the northern
  pumps at (46,67) and (40,65), then reclaim pumps and conduits.
* Recycle the initial thermal. Replace nine small nodes with a large
  node at (20,39), then reconnect (16,27) in s022. Deleting the whole
  line leaves the later southwest grid disconnected. The first small
  and large batteries moved from 159.38 and 213.70 s to 79.40 and
  114.58 s in the two run-0 ledgers.
* In `auditB/sprint`, positive surplus summed across separate allied
  grids from the starting refund until storage came online was about
  18,300 energy units. This is an upper bound on recoverable energy.
  In `auditB/dock`, three batteries on row 48 connected at 84.27 s
  and started charging at 94.18 s. At 159 and 215 s the bank held
  7,763 and 27,595, compared with 0 and 11,629 in the control.
* The sprint spent about 8.6 s waiting for glass for (19,25).
  Moving this thermal from s023 to s027 lets the combustion bank,
  fourth thorium laser and west silicon bank proceed. The median s023
  finish moved from 2:51.12 to 2:35.85. Much of that lead disappeared
  by s040, where the compressors compete with thermals for graphite.
  In the paired audit, about 5.5 s of s040 and 5 s of `late-pair`
  showed no build progress while short of graphite.

#### Production and cooling

* Wire the oil pump during s040 and prioritize the compressor at
  (53,24) that connects the grid. Move the (35,31) blast drill to s046.
  First sampled plastic activity moved from 272 to 256 s in
  `oil/{p0,h3f3}`. Run two western titanium belts into the core along
  rows 28 and 29. This saves 15 phase fabric and avoids the automatic
  return link from (25,29) to (15,29) seen on desktop.
* Start Mono → Poly after T3. Begin the second compressor row before
  s059. After the dome, reclaim three lasers and their pumps for
  90 silicon, 90 graphite and 30 glass. Reclaim the Poly line after
  T4. The five Polys in `three/paired_0` were already deployed.
  Feed silicon along row 27 and plastic along row 26 on titanium belts.
* The staged dock omitted (76,37) from 铜铅煤无’s `T4冷液` footprint,
  then added two mixers to the east. Restore that fifth mixer and
  omit the extension. Five mixers supply 60/s, equal to T4 demand,
  or 150/s with both sides at 2.5×. In `cryo/{four,five,six}` the
  first two intervals were 1,145 and 1,393 ticks with four mixers,
  1,130 and 1,129 with five, and 1,129 and 1,129 with six.

#### Alternative generators and manual delivery

These controls use finite stock. Generation results cover the tested
placements and their fuel lines. They predate the final dock changes.

* Keep the two existing steam generators. In `grid2/s3_24_1`, three
  additional steam generators replaced eight combustion generators
  and a thermal. The generators alone cost 75 graphite and 90 silicon.
  Compared with `grid2/ref`, s040 slipped from 261.4 to 269.2 s and
  the first ship from tick 25,984 to 26,412.
* At (51,48) a differential generator made 1,080 power/s, or 2,700
  under the dome. Its generator, pyratite mixer and cryofluid mixer
  together cost 110 titanium and 105 silicon. In `fuel1/d27/1` power
  started near 204 s, the build stalled about 5 s on titanium at s043
  and the pyratite supply became intermittent around 426 s. With an
  extra pneumatic titanium drill, `grid2/d25_1_0` launched at tick
  26,076, 92 ticks behind its control.
* The experimental delivery probe called native item requests and
  transfers when Gamma was within 27.5 tiles of the core (64,28) and
  T4 (74,33). In `cargo3`, carrying 70 plastic missed cadence in
  three of six runs. Carrying 70 silicon then 70 titanium 31 ticks
  apart missed twice. Silicon alone had no median gain.
* A single 70-titanium delivery at T4 completion passed six initial
  runs. In ten further runs per arm (`hand3confirm`) it saved 0.84 s
  by first-ship medians, but two second ships took 1,133 and 1,184 ticks.
  In the latter case, six ticks before release the next ship had only
  602 of 650 plastic in the dock and none in the core. All ten controls
  passed both gaps. The published TAS requires no manual transfers.

### Previous sprint

[The 103-action sprint](fish-southeast-sprint.toml) supplied the
recording. In ten earlier 21-minute native runs the first Sei left at
**7:20.80–7:27.72**, median **7:23.16**. Every run produced 44 ships and
all 430 intervals were 1,129–1,130 ticks. T4 finished at 6:41.90–6:47.82.
The fastest launch gained 103.77 s on the original tick 32,674 and still
needs **50.80 s** to reach 6:30.

### What changed in the sprint

* Follow the [recycled opening](#reusing-the-starting-thermal) through
  the first two banks of six smelters. Add a ninth pneumatic titanium
  drill at (22,34), pump at (23,33) and titanium conveyors on column 24.
  Bring the lead return s053 forward to just before s040.
* Connect the thorium and plastic transport in sections. Move one of
  the six s039 thermals until after the first four compressors. The
  first large battery at (35,38) is followed by another at (38,38).
  Both charge before the southeast dome comes online.
* Reclaim five more pumps in s048, three along the northern copper field
  and three at the eastern copper clear. This recovers 110 metaglass for
  the late build. The six-pump variant took 1,159 ticks for the first refill in `stable2-0`.
* After the dome, remove the surge line and start Mono → Poly production.
  Commission two additional compressors before the last cryofluid
  mixers. Finish the other two before T4. Stop buying Monos at the rally.
  The final eight compressors overlap construction of the first ship.

Here and below, receipts are local to
`tmp/world-observer/rush-boat-fish/sprint12/`. Ordinary metrics runs have
no ledger. Both batches used identical TAS orders. The second batch ran
after recompiling the probe with optional helper reporting.

| Run | T4 finish | First three Sei ticks | First | Ships |
| --- | ---: | --- | ---: | ---: |
| `fleet2-pump4-69-1-63_0` | 24205 | 26543, 27673, 28802 | 7:22.38 | 44 |
| `fleet2-pump4-69-1-63_1` | 24248 | 26591, 27721, 28850 | 7:23.18 | 44 |
| `fleet2-pump4-69-1-63_2` | 24335 | 26681, 27810, 28940 | 7:24.68 | 44 |
| `fleet2-pump4-69-1-63_3` | 24254 | 26601, 27731, 28860 | 7:23.35 | 44 |
| `fleet2-pump4-69-1-63_4` | 24168 | 26494, 27624, 28753 | 7:21.57 | 44 |
| `stable4-0` | 24229 | 26570, 27699, 28828 | 7:22.83 | 44 |
| `stable4-1` | 24249 | 26588, 27717, 28847 | 7:23.13 | 44 |
| `stable4-2` | 24469 | 26863, 27992, 29121 | 7:27.72 | 44 |
| `stable4-3` | 24114 | 26448, 27577, 28706 | 7:20.80 | 44 |
| `stable4-4` | 24340 | 26688, 27817, 28947 | 7:24.80 | 44 |

In `stable4-3`, T4 started at tick 22,873 with just 930 lead and 461
phase. At 6:30 it was under construction with 658 lead and 283 phase
still in core. Construction finished at 24,114 with 154 lead and no
phase. The first ship left 38.90 s later. From ship 1 to 44, plastanium
grew from 40 to 3,256, silicon from 316 to 6,374 and titanium from 1,616
to 13,153. The 38.77–39.90 s delay across ten runs requires a T4 finish
by about **5:50–5:51** to launch at 6:30 on this dock.

### Opening and Poly controls on the sprint

Each row below has five independent 610 s runs. Every run released nine
ships at full cadence. The keep-thermal control replaces the opening up to
s020 with `retKeep`. The ground control omits `mono-poly` and
`stop-buying-mono`. All three use the same dock.

| Route | First Sei ticks | Median | Difference |
| --- | --- | ---: | ---: |
| Sprint (`paired4-*`) | 26632, 26598, 26708, 26591, 26632 | 7:23.87 | — |
| Keep thermal (`paired4keep-*`) | 26923, 26941, 26842, 26844, 26900 | 7:28.33 | +4.47 s |
| Remove air line (`paired4land-*`) | 27324, 27308, 27303, 27266, 27307 | 7:35.12 | +11.25 s |

Differences use the unrounded medians. The first comparison includes
the steam connection, pump schedule and earlier titanium. The second
includes the cost of building and feeding the air line. In the separate
`stable4-trace` diagnostic, Poly deployment ticks were 22,823, 23,303,
23,783, 24,262, 24,742 and 25,222. Four were out before T4 completed at
tick 24,387. The last two came from buffered inputs.

### Earlier recycling route

[The recycling route](fish-southeast-recycle.toml) completed all 96
actions. In five 21-minute runs it released the first Sei at
**7:29.72–7:31.80**. All 214 intervals were 1,129–1,130 ticks. The
fastest of the five still missed 6:30 by **59.72 s**. T4 finished at
**6:49.75–6:51.30**. See the [run table](#controls-and-receipts).

### Reusing the starting thermal

In the original southwest run the player cleared (11,11) from tick 105 to 156.
With the startup delay removed, the switch route clears it from tick 0 to 60.
At completion the core has 640 copper, 550 lead, 50 metaglass, 35 graphite
and 185 silicon. Dismantling returns the full bill. Removing the
generator by itself stalls at s014. The kilns lose power and the next
pumps need glass.

1. Spend 20 glass on two east copper pumps and 30 graphite on three
   pneumatic titanium drills. One pump and one conduit cost 11 glass.
   In `confirm-route4-1-67_3` these drills finish at tick 2,231, before s005.
2. Bring forward the steam generator at (45,60), drill at (47,61), pump
   at (46,62) and three power nodes from the eastern smelter plan.
   This pump costs 10 glass and leaves 9. The kilns fund later pumps.
3. Build the first compressor of the second row just after commissioning
   the air line. Keep the upper plastic return during T4 construction.
   After the rally and 12 more thermals, replace the return and connect
   its two phase conveyors before building the lower rows.

In `confirm-route4-1-67_3` the T4 build ran from tick 23,353 to 24,585.
It began with 788 lead and 462 phase in core and ended with 16 and 2.
The dock took another 39.97 s to release the ship. From ship 1 to 44,
plastanium rose from 39 to 3,287, silicon from 544 to 6,819 and titanium
from 1,307 to 15,728.

### What the refund and Poly save

The following 580 s runs share the same approach points, silicon projector
timing, dock and return order. Each released seven ships at full cadence.
These are ordinary metrics runs. The short tests are independent of the
five long runs below.

| Opening and helpers | First Sei ticks | Median |
| --- | --- | ---: |
| Keep the thermal, one early pneumatic, Poly (`retKeep`) | 27193, 27231, 27239 | 7:33.85 |
| Keep the thermal, two early pneumatics, Poly (`retExtra`) | 27210, 27190, 27216 | 7:33.50 |
| Recycle, three early pneumatics, Poly (`retPoly`) | 26985, 26933, 26992 | 7:29.75 |
| Recycle, three early pneumatics, remove the air line (`retGround`) | 27741, 27693, 27683 | 7:41.55 |

Reallocating the refund and changing the kiln supply saved 3.75–4.10 s
by the medians. The comparison prices the whole opening change. Removing
both air-line orders cost 11.80 s by the medians. In a separate diagnostic
replay (`retAir`) the first three Polys arrived at ticks 23,336, 23,815 and
24,295. T4 took 1,324 ticks with assistance and 2,130 without (`retNoAir`).
The rally stops new purchases. Three more Polys completed from inputs
already in the line.

A quicker two-drill opening with an earlier return cut (`route1-3-0`)
released at tick 26,757 in a short diagnostic. In five long metrics
runs, ship two missed cadence three times. Judge the route on every
interval, particularly the first refill.

### Buffered route with the starting thermal

[The buffered route](fish-southeast-buffered.toml) uses 92 actions.
The first three graphite presses and a wet titanium drill precede the
northern starter smelter. Lead and titanium come before the last western
graphite presses. Three pumps per copper array and two pumps on the
northwest lead field extend the first mining investment. A large battery
at (35,38) charges before the remaining smelters come online. Two thermal
generators move forward to help cover that load. The later power build
favors sites in range of the southwest projector.

A phase-fed projector at (60,61) covers northeast silicon. The player
reclaims the surge smelters after the southeast dome. One air factory
and one additive reconstructor produce helpers. The upper plastic return
remains in service during T4 construction. After the rally, the player
removes the Mono inputs, builds 12 thermal generators, then switches the
return over to phase bridges and expands to 16 compressors.

In `confirm-plus0-0-55_2`, T4 started with 794 lead and 458 phase. It
finished with 61 lead, zero phase and 508 plastanium. Another 38.62 s
later the first Sei left. From ship 1 to 43, core plastanium grew from 0
to 3,164, silicon from 128 to 6,252 and titanium from 1,689 to 15,770.
The first launch is sensitive to a disruption of plastic supply. The
fastest buffered launch missed 6:30 by 63.42 s.

### Diagnosing the final minute

* In `one55-6-0-0` the player removed (55,26) and (61,26) before placing
  T4. All eight compressors were idle at 420 s and only 168 plastanium
  remained at completion. Delaying the cut restored output, exposing
  a power deficit. In `rb1-1-0` the first gap stretched to 1,329 ticks.
  One charged battery covered the deficit while the player added thermal
  generation. At 410 s in `confirm-plus0-0-55_2`, generation was 352.50
  against 377.28 demand and seven of eight compressors were active.
* In a paired helper test (`current-poly` and `current-ground`), the
  first three Polys appeared at ticks 23,604, 24,084 and 24,563. T4 took
  1,336 ticks with them and 2,130 without. Allowing for the cost of
  building the air line, the first launch moved from tick 27,935 to
  27,314, a net gain of 10.35 s. Three additional Polys completed from
  buffered resources after the rally.
* In `fill-plus0-0-55`, T4 was complete at tick 24,937. The Bryde was
  waiting. At 434 s there were 653/750 titanium, 829/850 silicon and
  801/650 plastanium in the reconstructor. Coolant was full. At 436 s
  upgrade progress had begun. A dedicated titanium lane and fixed item
  filters on individual unloaders failed to improve the first launch
  while maintaining cadence in the tested layouts.

### Controls and receipts

[The 86-action Poly route](fish-southeast-poly.toml) retains the incremental
opening. It connects coal, sand and steam for the eastern six smelters,
runs the southern lead drill, installs generation and the fourth thorium
laser, then completes the other six smelters. It buys one air factory and
one additive reconstructor near the northeast core after the industry dome.
Both surge smelters and their unloaders are reclaimed after paying for the
domes. The two Mono input unloaders come out immediately after the rally
order. Buffered units can still finish. The last 18 extra thermals and
remaining compressor rows overlap the first ship.

All runs in this table used ordinary EconomyProbe with metrics, without
the ledger. Paths are relative to the local
`tmp/world-observer/rush-boat-fish/sprint12/` directory. The standalone
TOMLs contain their own schematics. No experimental files are required.

| Route and receipt | T4 finish | First three Sei ticks | First | Ships | All gaps |
| --- | ---: | --- | --- | ---: | --- |
| Staged, `plainD` | 29986 | 32655, 33785, 34914 | 9:04.25 | 38 | 1129–1130 |
| Incremental, `plainA` | 29032 | 31666, 32796, 33925 | 8:47.77 | 39 | 1129–1130 |
| Incremental, `plainA2` | 29196 | 31783, 32913, 34042 | 8:49.72 | 39 | 1129–1130 |
| Poly, `fixed3-2_0` | 27085 | 29330, 30460, 31589 | 8:08.83 | 41 | 1129–1130 |
| Poly, `fixed3-2_1` | 27054 | 29288, 30418, 31547 | 8:08.13 | 42 | 1129–1130 |
| Poly, `fixed3-2_2` | 27265 | 29512, 30641, 31771 | 8:11.87 | 41 | 1129–1130 |
| Poly, `fixed3-2_3` | 27215 | 29466, 30595, 31725 | 8:11.10 | 41 | 1129–1130 |
| Buffered, `confirm-plus0-0-55_0` | 24901 | 27225, 28354, 29483 | 7:33.75 | 43 | 1129–1130 |
| Buffered, `confirm-plus0-0-55_1` | 24920 | 27241, 28370, 29499 | 7:34.02 | 43 | 1129–1130 |
| Buffered, `confirm-plus0-0-55_2` | 24888 | 27205, 28334, 29463 | 7:33.42 | 43 | 1129–1130 |
| Buffered, `confirm-plus0-0-55_3` | 24957 | 27270, 28399, 29528 | 7:34.50 | 43 | 1129–1130 |
| Buffered, `confirm-plus0-0-55_4` | 24931 | 27244, 28374, 29503 | 7:34.07 | 43 | 1129–1130 |
| Recycle, `confirm-route4-1-67_0` | 24655 | 26999, 28128, 29257 | 7:29.98 | 44 | 1129–1130 |
| Recycle, `confirm-route4-1-67_1` | 24608 | 26986, 28115, 29244 | 7:29.77 | 44 | 1129–1130 |
| Recycle, `confirm-route4-1-67_2` | 24592 | 27000, 28129, 29258 | 7:30.00 | 44 | 1129–1130 |
| Recycle, `confirm-route4-1-67_3` | 24585 | 26983, 28112, 29241 | 7:29.72 | 44 | 1129–1130 |
| Recycle, `confirm-route4-1-67_4` | 24678 | 27108, 28237, 29366 | 7:31.80 | 43 | 1129–1130 |

The first three controls ran to 1,250 s. Poly, buffered and recycle continued to
1,260 s. In `fixed3-2_1`, first-to-last launch stock grew from 47 to 3,147
plastanium, 280 to 19,457 silicon and 2,823 to 16,571 titanium. T4 took
17.67 s to build. It started with 1,016 lead and 559 silicon already in
stock. The launch came 37.23 s after completion. Native order varies between replays.
These runs make no claim about a live multiplayer server.

### A placement-order failure

In an early six-smelter variant the lead drill at (60,20) had 16 tiles and
water but zero power. At 170 s the segment from (42,39) to (47,36) was
missing. The old node at (47,36) listed (42,39), while the other endpoint
listed only (39,40) and the later (44,37). The outcome depended on completion
order. In a paired fixture the separated network had supply/demand 0/3.
With the permanent route it had 21.8/15.5 and lead drill efficiency 1.
At s020 the route now links (39,40), (44,37), (54,42), (59,32) and (59,26).
The large node at (54,42) is already paid and connected when the phase line
arrives. This eliminates the temporary nodes and the s037 removal pass.

Adding three water pumps to each copper array raised gross copper receipts
by 248 at 225 s at a cost of 90 copper and 60 glass. It advanced s038 by
7.6 s, but by s041 the advantage was gone. Graphite ran low during the
compressor purchase and titanium reached zero by s041.

## Comparison with the recorded run

[AngeliCalico's run](https://www.bilibili.com/video/BV1JDrEBxED7/)
has two short starts. Use the in-game clock, roughly 12 seconds behind the
player counter in the main run. The following are visible observations from
the 1816×1080 track. The server variant and all rule multipliers have not
been matched against the local map.

| Game clock | Observation |
| --- | --- |
| [1:08](https://www.bilibili.com/video/BV1JDrEBxED7/?t=80) | East and north copper arrays and early graphite are already in place. |
| [2:00](https://www.bilibili.com/video/BV1JDrEBxED7/?t=132) | Wet pneumatic titanium follows northwest lead and glass. Thorium lasers follow shortly. |
| [2:28](https://www.bilibili.com/video/BV1JDrEBxED7/?t=160) | Northeast silicon is added in sections with power still short. |
| [5:37–5:43](https://www.bilibili.com/video/BV1JDrEBxED7/?t=349) | Multiple air factories and a reconstructor appear north of the northeast core. First Mono notice around 5:59. |
| [6:17](https://www.bilibili.com/video/BV1JDrEBxED7/?t=390) | 6 Monos and 3 Polys. Clearing the east copper array frees space at the southeast core. |
| [6:54](https://www.bilibili.com/video/BV1JDrEBxED7/?t=426) | 16 Monos and 7 Polys. T4 construction at 85.37%. The UI shows 147 silicon and 88 phase still due, with 32 silicon and 0 phase in core. |
| [6:58](https://www.bilibili.com/video/BV1JDrEBxED7/?t=430) | The server announces **T4 factory completion**. No Sei release is shown by the end of the clip. |

The author's estimate of about 6:30 with pauses concerns the same factory
milestone. For a 6:30 release, even the stocked 37.65 s dock tail requires
T4 complete by **5:52.35**. In the first incremental replay the tail was
43.90 s. The video suggests using short, late Poly production and accepting
a partial T4 bill at the start of construction. It does not measure the
tail or sustained production.

### Matching the factory milestone

[The standalone T4-only route](fish-southeast-t4-only.toml) runs 55 actions.
It reached construction completion at ticks **22,850, 22,865, 22,882, 22,831
and 22,853** in five 460 s native runs with ordinary metrics. These are
**6:20.52–6:21.37**. Receipts are `confirm-fastonly2-48-3-1_0` through
`confirm-fastonly2-48-3-1_4`. The route deliberately stops without a working
harbor, helper production, surge or domes. The recorded player's paused
estimate is plausible on the local fixture. The recording does not establish
identical rules or show a timed paused run.

The extra weaver at (45,39) straddles the thorium and sand boundary. Its
two adjacent wet blast drills avoid a long input route. Its output goes
east and south into the southeast core. Six early copper pumps improve the
budget before this purchase. Only three plastanium compressors, one of
the two southern titanium drills and the 19 buildings intersecting the T4
footprint are needed in this variant. It preserves the western pneumatic
line and skips the multi-press. In the fastest run, T4 started at tick
19,968 with only 479 lead, 986 titanium, 704 thorium, 477 silicon,
219 plastanium and 252 phase in stock. Progress consumed new production
through tick 22,831. At completion phase was exhausted.

## Which constraints matter?

### Sprint bottlenecks

The resource that stops a particular build can differ from the resource
that limits the whole run. In `stable4-3` the queue wanted copper, lead and
silicon at 180 s, with 2, 1 and 2 in core. By 240 s it had 406 titanium
and just 4 thorium. At 300 s six weavers were active, titanium was down
to 46 and generation was 170.30 against 212.17 demand. At 390 s all eight
compressors and six weavers were running. During the T4 build the phase
balance reached zero. Additional thorium alone did little for launch time.

A separate probe counts a tick as active if the construction queue length
or summed progress changes across the native update. In
`sprint-cost/base_0` this took 50.05 of the first 180 seconds, then 83.13
of the 90 seconds from 300 to 390. In the first period the stationary
queue was unchanged for 116.23 s. That includes mining while waiting.
The opportunity for extra builders is much larger late in the run.

Two diagnostic replays per condition kept all sprint orders fixed.
The last column checks **every** observed interval through 558 s.
Savings use the difference of the two run means. The treatments change
the rules or supply and earn no launch credit.

| Condition | First ship (s) | Mean seconds saved | Full cadence both times |
| --- | ---: | ---: | --- |
| Diagnostic control | 442.42–444.68 | 0 | Yes |
| Copper coverage ×1.25 | 437.80–437.90 | 5.70 | Yes |
| Copper coverage ×2 | 428.13–430.43 | 14.27 | Yes |
| Lead coverage ×2 | 438.38–438.92 | 4.90 | Yes |
| Titanium coverage ×2 | 443.42–448.82 | −2.57 | No |
| Thorium coverage ×2 | 445.80–446.60 | −2.65 | Yes |
| Construction speed ×2 | 436.05–436.68 | 7.18 | No |
| Free grid power | 436.57–436.60 | 6.97 | No |
| Item transport ×2 | 438.70–439.68 | 4.36 | Yes |
| Buildings cost 95% | 424.15–425.92 | 18.52 | Yes |
| Buildings cost 90% | 409.25–409.28 | 34.28 | Yes |
| Keep 2,500 copper in core | 402.05–402.78 | 41.13 | Yes |
| Also top up graphite and silicon | 376.85–377.48 | 66.38 | Yes |

Coverage experiments change the effective ore tiles of the drills in
place. They isolate the effect of *earlier output* at no extra capital
cost. The real solution has to pay for drills, transport and pumping.
The 5% and 10% rows indicate why saving material across several stages
is worth investigating. An ambitious target for this layout is
**7:00–7:10**. Its feasibility remains unproven.

In a separate dock check the parallel feeds normally send silicon and
plastanium. Reassigning them and filtering one direct unloader or adding
a temporary titanium lane gave a best tail of 2,331 ticks against 2,336
in the same screen. This difference of 0.08 s is smaller than the
run-to-run variation. See `dckpt-0-` and `dcksp-0-`.

### Sharing copper pumps

One pump can supply 7 water/s and two mechanical drills need 6. The
`full-w22011` trial used a pump and an adjacent conduit at each pair.
By 120 s the ledger had received 3,441 copper against 3,346 in the
matched control `full-w00000`, counting manual mining and refunds.
The final copper drill action finished at tick 6,781 instead of 6,948.
That 2.78 s advantage did not survive through launch. Five ordinary
21-minute replays (`final-full-w22011-*`) had a median first ship of
7:24.60. A three-pump northern variant missed cadence in two of five
runs. The sprint retains the simpler water layout.

### Recycling route

In `confirm-route4-1-67_3` the native queue reported shortages of copper,
lead and silicon at 180 s, with 2, 1 and 2 in stock. At 240 s the core
held 354 titanium and zero thorium. At 300 s it held just 11 of each.
At 390 s eight compressors and six phase weavers were active, T4 had
already started and generation was 337.85 against 379.30 demand.
The battery helps bridge this interval until the next thermal group.

### Earlier estimate from the buffered route

The best isolated factory time of 380.52 s plus a 39 s dock tail gives
about **7:00**. That calculation assumes the dock, helpers, cooling,
boost and unit stock can all be paid for in parallel. Their coexistence
at that time has yet to be demonstrated. Holding the measured recycling
tail of 39.07–40.50 s fixed would require T4 by **5:49.50–5:50.93** for
a 6:30 launch. Even the isolated factory would need to gain about 30 s.

For scale, a scratch copy of the native probe changed one rule at a time
on the buffered route (two repeats in `savings.log`). The paired controls
ran slower than ordinary metrics, so compare within this table only.

| Changed rule | First ship (s) | First two gaps within range |
| --- | ---: | --- |
| Unchanged diagnostic control | 461.73–461.83 | Yes |
| Effective copper coverage ×1.25 | 444.47–444.77 | Yes |
| Effective copper coverage ×2 | 436.83–437.53 | Yes |
| Construction costs ×0.95 | 438.35–438.60 | Yes |
| Construction costs ×0.90 | 417.73–417.87 | Yes |
| Construction costs ×0.85 | 396.72–396.92 | No |

The sensitivity tests earn no launch credit. For the 92-action route
a further 20–35 seconds looked like an ambitious search range, roughly
6:58–7:13. Reusing the starting thermal accounts for part of that range.
The remaining challenge is to avoid or postpone enough construction
without losing production or starving the second ship.

### Buffered route

At 180 s in `confirm-plus0-0-55_2`, copper and lead were down to 11 and
22. At 240 s there were 2 copper, 462 lead and 60 thorium. At 300 s the
core had recovered to 1,072 copper but held just 14 titanium, 10 thorium
and 14 plastanium. At 390 s, second-row compressors were under construction,
with 1,714 copper, 846 lead, 1,841 titanium, 944 silicon, 555 plastanium
and 433 phase. The full T4 phase bill alone is 600.

### Earlier battery test

An earlier 89-action battery route (`confirm-cell1-1-79-1_0` through
`_3`) achieved 7:47.43–7:48.13 across four 21-minute runs, all with 43
ships and full cadence. It retained the original graphite order and
had no northwest lead pumps. With these orders fixed, doubling effective copper drill coverage moved
s008 from 71.0 to 54.2 s, s013 from 122.1 to 96.6 s and first launch
from 468.63 to 444.67 s. Doubling the construction multiplier gave
470.50 s. Boosting item transport by 2× gave 460.58 s. Maintaining
2,500 copper in core gave 411.95 s. Adding lead, titanium and thorium
gave 406.83 s. Supplying all four ores plus graphite and silicon gave
376.48 s. These are altered-rule diagnostics in `sprint12/buffered/`.
They show the cost of the ramp and give no launch credit.

In separate replays a one-time addition of 250 copper at the start
moved first launch from 468.83–469.53 s to 455.60 s. The same grant at
90 s produced 468.40 s, and at 120 s it produced 471.93 s. A one-time
200 lead at 240 s gave 463.32 s. In the finite run at 390 s there were
1,985 copper but only 531 lead and 384 phase. Prioritize cheap copper in
the first minute, then shift to lead and the production chains that use it.

### Late Poly and two domes

For the 86-action Poly route, the biggest single sensitivity is the supply
of **copper for the opening**. The following diagnostic replays change one
condition for the entire run and keep the orders fixed. The base run released
at tick 29,594. All receipts are under `sprint12/actualfleet/`. The mining
test doubles effective ore coverage on existing drills. Top-ups maintain
at least 2,500 items in core before each tick. Neither intervention is legal
in a timed run. Differences of a few seconds are comparable to replay
variation.

| Intervention | First release (s) | Time saved (s) |
| --- | ---: | ---: |
| Control | 493.23 | — |
| Double copper coverage | 467.12 | 26.12 |
| Double lead coverage | 488.83 | 4.40 |
| Double thorium coverage | 488.40 | 4.83 |
| Double construction speed | 488.17 | 5.07 |
| Supply free power to existing networks | 489.78 | 3.45 |
| Boost belts, routers and bridges by 2× | 486.37 | 6.87 |
| Top up copper | 432.23 | 61.00 |
| Top up copper, lead, titanium and thorium | 427.78 | 65.45 |
| Also top up graphite, silicon and glass | 289.98 | 203.25 |

The combined interventions show why savings cannot be added. With copper
already covered, the other three ores together save another 4.45 s. Once
those ores have been supplied, processed materials are expensive. One
finite replay (`fixed3-2_1`) had 6 lead at 180 s, 3 copper at 240 s,
0 titanium at 300 s and 0 silicon at 390 s. In a separate experiment,
16 pumps and 50 titanium belts increased gross copper receipts over
200–250 s from 30.22 to 38.50/s, including player deliveries and refunds.
The titanium and glass bill pushed s041 from 297.1 to 303.0 s.

In the first 390 s of the diagnostic control, the native queue changed size
or made progress for 183.98 s. It was static while stationary for 192.55 s
and while moving for 10.88 s. It was empty for 2.58 s including startup.
These categories include mining and resource waits. They do not measure
human reaction time.

### Earlier incremental route

The [incremental route](fish-southeast-incremental.toml) mines copper during
shortages through s013, then lead through s031. It starts one wet titanium
drill after three graphite presses, moves the fourth thorium laser before
s025 and defers two more thermal generators until after T4.

A diagnostic replay of this route through 390 s recorded 169.08 s with
queue length or summed progress changing during the native tick, 207.03 s
stationary with a queue and no change, 11.30 s moving with a static queue
and 2.58 s with no queue (including 1.75 s startup). Mining can occur in
the stationary category. This proxy cannot assign every stationary tick to
an item. Removing human planning pauses alone has little left to recover.

Separate one-factor probes kept the route fixed. The controls released
at 528.6–531.1 s. These interventions change the game and are excluded from
acceptance. Savings interact and cannot be added.

| Diagnostic change | First release effect |
| --- | --- |
| Double the construction multiplier again | 17–19 s earlier |
| Double effective covered copper tiles on existing drills | 10–14 s earlier, s008 ends around 54 s instead of 71 s |
| Connect free power to all networks | 7–9 s earlier |
| Apply 2× boost to item transport | 2–3 s later |
| Continuously top up copper | 32–40 s earlier |
| Top up copper, lead, titanium and thorium | 63–64 s earlier |
| Top up all items, including unit ingredients | Release around 277 s |

The early copper patch is heavily used. After s019 in the local survey
(x and y from 11 through 81), drills covered 320/385 copper, 132/349 lead,
32/480 titanium and 27/240 thorium tiles. A greedy scan found no free full
4×4 copper patch there, but at least 10 lead, 23 titanium and 9 thorium
patches. Free tiles alone say little about the cost of reaching, powering
and returning from them.

At 180 s in the incremental ledger replay only 2 of 14 smelters were active,
9 lacked coal, 8 lacked sand (overlap possible) and power was 12.9 against
20 demanded. Over 120–180 s, 19 of 30 samples showed a power deficit.
Delaying one side of a production line can make earlier spending on its
other side ineffective. Moving missing phase return gates and their feed
forward brought first phase back around 273 s instead of 317 s in one trial.
It still left lead exhausted around 324 s and did not improve the first ship.

## Calibrating the model

[The ramp profile](fish-southeast-ramp.toml) enables progressive payments,
counts of installed producers and warm-up times. Building payments can use
production during the same interval. Unit inputs are reserved at the start
of their events. External credits arrive at interval end. The model integrates
available machine-seconds when a commissioning delay expires inside an
interval. The uninterrupted T4 slot reserves one Gamma's work including
generic fittings, 36.15 s ending at 352.35 s. The table assumes no Poly.
With the optional single Poly, the model charges its factory and unit chain
and credits assistance only for the part of that job after Poly delivery.

The fit uses the first 15 staged actions, stopped there and observed through
180 s. The staged route already enables copper mining in s004, s007, s008
and s009. For each item it regresses cumulative core receipts on summed seconds
since **each** producer was built, searching integer tick delays. The
validation replay uses the same buildings with player copper mining while
waiting. The batch comparator fits its own rate and lag using the last
producer's completion for the entire group.

| Material | Sites | First arrival lag (ticks) | Fitted lag (ticks) | Mean absolute error (items) | Batch error |
| --- | ---: | ---: | ---: | ---: | ---: |
| Graphite | 8 | 165 | 204 | 0.72 | 42.19 |
| Thorium | 3 | 144 | 150 | 0.57 | 14.39 |
| Titanium | 8 | 283 | 390 | 1.28 | 3.10 |
| Metaglass | 2 | 305 | 327 | 0.48 | 0.68 |
| Silicon | 2 | 735 | 635 | 0.58 | 0.46 |

The copper estimate (369 ticks) comes from a separate opening with all
manual mining disabled. The ledger merges player and building deliveries.
Exclude copper from the other fits.

An additional held-out test disables mining in the validation run only.
The fitted titanium lag on that layout and timing would be 542 ticks.
Keeping the original 390-tick model gave 16.15 items of mean absolute
error. Re-anchoring the cumulative prediction to measured receipts every
5 s reduced that to 1.48. Each forecast uses only the most recent checkpoint
and the newly paid machines. The same correction changed graphite error from
0.79 to 0.83, and thorium from 0.40 to 0.45. These are offline tests of
a correction rule. Only explicit snapshots enter the planning model.
These lags combine drill warm-up, feed availability and travel. Refit on a
new layout. The profile carries these lags into the economic model, which
uses native production rates and explicit resource limits.

### Calibrating the recycled opening

Stop the recycling route at s014 and run to 180 s. The thermal refund
arrives before the first machines finish, so it is excluded from fitted
production. The pneumatic at (47,61) supplies coal to the steam starter.
Only the western pneumatics count towards titanium. Fit with player mining
and validate without it (`re-train` and `re-alter`). The copper estimate
uses the latter run alone. Times here refer to the local native fixture.

| Material | Sites | Fitted lag (ticks) | Validation error (items) | Batch error | With 5 s checkpoints |
| --- | ---: | ---: | ---: | ---: | ---: |
| Silicon | 2 | 617 | 1.00 | 14.52 | 0.59 |
| Graphite | 8 | 206 | 2.21 | 73.58 | 0.91 |
| Metaglass | 2 | 874 | 11.44 | 11.31 | 0.86 |
| Titanium | 8 | 555 | 6.58 | 81.72 | 1.64 |
| Thorium | 3 | 169 | 2.73 | 8.68 | 0.78 |

The first kiln finished at 5,100 ticks and its first incoming glass
appeared at 6,055. The fitted lag is longer than the staged 327 ticks
because the kilns wait for steam. The model uses these effective lags
for this specific prefix. The checkpoints above are an offline validation
of forecast corrections.

The [recycled snapshot](fish-recycle-opening.toml) freezes the plan
just after `last-copper` at tick 6,952 (115.87 s). The corresponding
staged snapshot after s013 had the same eight presses and eight titanium
pneumatics at tick 7,287 (121.45 s). Titanium in core rose from 2 to
223 and lead from 81 to 151. The new opening has 46 glass against 79
and 259 silicon against 300. It also has a steam generator, a coal
pneumatic and four more water pumps. `prior_power = 0` removes the
starting thermal from both interval and steady-state constraints.
The opening's fitted lags replace the matching profile entries.
Only the machines still warming up need individual ready times.

### Can 390 s still work?

Freeze the original staged route with mining at [tick 4,265](fish-staged-nine.toml)
or [tick 7,287](fish-staged-fourteen.toml), including paid machines and
remaining warm-up. These are two snapshots of the same control. Allow pooled
fractional production after that instant, two domes, three launches and
steady replenishment. The scenario excludes crucibles, caps titanium
pneumatics at 12 and phase weavers at six, and allows the two domes at 315
and 370 s. Those are design assumptions. Results are minimum required peak
copper delivery per second after each snapshot.

| Prefix | 5 s step | 3 s | 2 s | 1 s | 1 s without differential | 1 s coal only |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| Through s008, 71.08 s | 27.728 | 27.013 | 26.680 | 26.364 | 27.319 | 29.875 |
| Through s013, 121.45 s | 35.353 | 33.300 | 32.364 | 31.522 | 33.539 | 42.578 |

At 1 s resolution, charging one dedicated Poly chain with delivery at 280 s
raised the earlier prefix's minimum from 26.364 to 27.740 copper/s even
with full assistance. The cost of the air line matters when buying it early.

At a sustained cap of 29.5 copper/s, the earlier snapshot was feasible at
all four resolutions and the later one infeasible at all four. Expanding
the six ore budgets tenfold did not change either 1 s result. Halving
construction durations reduced them to 25.558 and 29.469. Giving the model
1,000 free initial power reduced them to 15.485 and 17.715. Free power
also eliminates the capital to buy generation, drill fuel and supply water,
which the fixed-route power probe still buys.

### Replacing the industry dome

The buffered route suggests a second design. Keep the harbor dome, use
a phase-fed projector for silicon, and price both its power and its
0.15 phase/s throughout the sustained fleet test. Keeping the same two
staged snapshots and the same default fuel choices gives the following
minimum peak copper rates. Each column heading is the time step.

| Prefix | Silicon booster | 3 s | 2 s | 1 s |
| --- | --- | ---: | ---: | ---: |
| Through s008 | Dome at 370 s | 27.013 | 26.680 | 26.364 |
| Through s008 | Projector at 370 s | 24.964 | 24.678 | 24.404 |
| Through s008 | Projector at 300 s | 24.569 | 24.276 | 23.999 |
| Through s013 | Dome at 370 s | 33.300 | 32.364 | 31.522 |
| Through s013 | Projector at 370 s | 28.072 | 27.794 | 27.542 |
| Through s013 | Projector at 300 s | 27.468 | 27.189 | 26.937 |

The later prefix passes the 29.5/s screen in the projector variants.
The model assumes a common pool, full projector coverage of silicon and
no power storage. It still has to pay for the industrial line. It does
not constrain the positions of its supplies or reproduce the buffered
route's other local projectors.

The practical opportunity is **between the two snapshots**. Compare the cost
and early output of each extra graphite, glass, mining and power module.
A fractional plan can share every resource instantly. Its gross flows include
direct consumption, whereas a core ledger omits material sent directly to a
factory. Treat the result as a sensitivity study, especially on later
layouts where warm-up, travel and feeder geometry change.

### Rechecking the target after the refund

Starting from tick 6,952, keep the same pooled 390 s test, with three
ships and sustained supply. Here are the new required peak copper rates
in items per second. The model still uses one Gamma without helpers.

| Silicon booster | 5 s | 3 s | 2 s | 1 s |
| --- | ---: | ---: | ---: | ---: |
| Dome at 370 s | 28.358 | 27.791 | 27.563 | 27.327 |
| Projector at 370 s | 25.700 | 25.267 | 25.089 | 24.907 |
| Projector at 300 s | 25.171 | 24.732 | 24.535 | 24.342 |

All three passed the 1 s test with a 29.5/s cap. Leaving 5.4 starting
power in the model after taking the refund would have given 26.659,
24.330 and 23.758 in the last column. The change from the staged
snapshot includes different machines, stock, elapsed time and delays.
The matched native opening tests above isolate the smaller net gain
in a real sequence.

### How close is the pooled model?

With the recycled snapshot, the silicon projector at 300 s and a copper
cap of 29.5/s through 500 s, a whole-second deadline search gives the
following launch times. The utilization factor scales production capacity
uniformly. Each run still pays for three ships and steady replenishment.
These are sensitivity tests with fractional machines and pooled transport.
The different grids have different event boundaries.

| Utilization | 3 s step | 2 s step | 1 s step |
| --- | ---: | ---: | ---: |
| 100% | 6:21 | 6:21 | 6:20 |
| 95% | 6:29 | 6:29 | 6:28 |
| 90% | 6:38 | 6:38 | 6:37 |

At 95% the 1 s plan has only 2 s of margin. At 90% it misses by 7 s.
The physical sprint still has to build real lanes, fill its power buffer,
move between sites and wait for discrete shipments. Extending the map's
ore area alone cannot explain the roughly minute-long difference between
this model and the measured launch.

## Router chains

On a straight saturated source-to-vault line, routers delivered 7.50/s and
basic belts 5.00/s. Across 16 tiles the first item took 108 or 122 ticks
with routers, 450 or 452 with belts, depending on placement order. The
existing eastern opening already uses 33 routers. Converting the other 37
belts costs 74 extra copper. Forty dry drills still returned about 14.75/s
in either layout. With player mining enabled the all-router version finished
s000 at tick 817 versus 455 and received 1,253 versus 1,272 copper by 60 s.
Spend on shorter latency where the return is actually constrained.

## Reproduce the measurements

Work from the WSL checkout. Follow [the native setup](ramp.md#reproduce-the-probes)
for OfficialBoot and the server runtime. Use the local practice copy of
Fish. The format and map hash are in [the handoff](README.md#agent-handoff--2026-12-12).
The optional ledger supports diagnostics. It records initial stock, gross
inputs, gross withdrawals, completed placements and first sightings of
deployed Mono and Poly units. A withdrawal can be a construction payment,
unit ingredient or unloader transfer.

Use `--stop-after-sei 3` for launch comparisons. The seconds argument is
an upper limit. The final row has the tick of the third release and shows
whether construction finished. Exit code 2 means the launch target was
missed when a count was requested. Without a count, the probe runs for
the specified duration and checks that construction finished. The long
runs reported above are historical measurements.

```bash
set -e
s=tools/world-observer/examples/rush-boat
map=tmp/world-observer/rush-boat-practice/fish-rushboat.msav
d=$(mktemp -d tmp/world-observer/rush-boat-fish/check-XXXXXX)
mkdir -p "$d/classes"
.venv/bin/python tools/world-observer/build.py --output "$d/mod.jar"
cpth="$d/classes:$d/mod.jar:dependencies/mindustry-runtime/160.7/server-release.jar:tmp/mlog-simulator/game-runtime/classes"
javac -cp "$cpth" -d "$d/classes" "$s"/native/{EconomyProbe,EconomyInputs,LaneProbe}.java
java -cp "$cpth" EconomyInputs "$map" "$d/inputs" 9 8 88 104 > "$d/inputs.tsv"
java -cp "$cpth" worldobserver.LaneProbe "$map" "$d/lanes" > "$d/lanes.tsv"

for name in armored collect north-oil paired sprint recycle buffered t4-only poly incremental staged; do
    .venv/bin/python tools/world-observer/tas.py check "$s/fish-southeast-$name.toml" --json > "$d/$name.json"
done

for name in armored collect; do
    java -Xmx600m -cp "$cpth" worldobserver.EconomyProbe "$map" "$d/$name.json" "$d/world-$name" 510 28,28 \
        --collect-drills --stop-after-sei 3 --metrics "$d/$name-metrics.tsv" > "$d/$name-run.tsv"
    awk -F '\t' '$1=="collect" {n++} $1=="sei" {print $2,$2/60,++s} END {exit (!n || s!=3)}' "$d/$name-run.tsv"
done

for name in north-oil paired sprint; do
    java -Xmx600m -cp "$cpth" worldobserver.EconomyProbe "$map" "$d/$name.json" "$d/world-$name" 540 28,28 \
        --local-player --stop-after-sei 3 --metrics "$d/$name-metrics.tsv" > "$d/$name-run.tsv"
    grep -E '^finish[[:space:]]+[0-9]+[[:space:]]+southeast-t4' "$d/$name-run.tsv"
    awk -F '\t' '$1=="sei" {
        print ++n,$2,$2/60,(n>1 ? $2-last : 0)
        if (n>1 && ($2-last<1129 || $2-last>1130)) bad=1
        last=$2
    } END {exit (n!=3 || $2!=last || bad)}' "$d/$name-run.tsv"
done

.venv/bin/python - "$d" <<'PY'
import json, sys
from pathlib import Path

out = Path(sys.argv[1])
steps = json.loads((out / "staged.json").read_text())[:15]
(out / "train.json").write_text(json.dumps(steps))
for step in steps:
    step.pop("mine_while_waiting", None)
(out / "dry.json").write_text(json.dumps(steps))
for step in steps[:14]:
    step["mine_while_waiting"] = "copper"
steps[14]["mine_while_waiting"] = "lead"
(out / "test.json").write_text(json.dumps(steps))
steps = json.loads((out / "recycle.json").read_text())
steps = steps[:1 + next(i for i, step in enumerate(steps) if step["id"] == "s014-120")]
(out / "re-train.json").write_text(json.dumps(steps))
for step in steps:
    step.pop("mine_while_waiting", None)
(out / "re-alter.json").write_text(json.dumps(steps))
PY

for name in train test dry re-train re-alter; do
    java -XX:ActiveProcessorCount=2 -Xmx600m -cp "$cpth" worldobserver.EconomyProbe \
        "$map" "$d/$name.json" "$d/world-$name" 180 28,28 --local-player \
        --ledger "$d/$name.tsv" --metrics "$d/$name-metrics.tsv" > "$d/$name-run.tsv"
done
for name in test dry; do
    .venv/bin/python "$s/calibrate_opening.py" "$d/train.tsv" "$d/$name.tsv" --manual-copper
done
.venv/bin/python "$s/calibrate_opening.py" "$d/dry.tsv" "$d/dry.tsv"

.venv/bin/python "$s/calibrate_opening.py" "$d/re-train.tsv" "$d/re-alter.tsv" --manual-copper
.venv/bin/python "$s/calibrate_opening.py" "$d/re-alter.tsv" "$d/re-alter.tsv"

for prefix in staged-nine staged-fourteen recycle-opening; do
    for step in 5 3 2 1; do
        .venv/bin/python "$s/economy_bound.py" "$d/inputs.tsv" --mode delivery \
            --step "$step" --deadline 390 --fish-profile "$s/fish-southeast-ramp.toml" \
            --native-prefix "$s/fish-$prefix.toml" --launch-count 3 \
            --sustain-after-launches --prestage --replay-gates --timeline --solver-seconds 180 \
            --omit-site silicon-crucible --omit-site silicon-crucible:hot \
            --minimize-peak-return copper > "$d/$prefix-$step.tsv"
        grep minimum-peak-return "$d/$prefix-$step.tsv"
    done
done
```

For the fixed-cap comparison replace the last minimization flag and its
argument with `--opening-copper-cap 500 29.5` and inspect the feasibility
line. To price the air line add `--poly-ready 0 280` to the minimization
run. For the two fuel variants omit `differential-generator` and then also
`pyratite-mixer` with additional `--omit-site` flags.

To reproduce the projector rows, prepare this alternate profile and use
it for `--fish-profile` with `--industry-boost 300` or `--industry-boost 370`.

```bash
sed -e '/^industry_dome_seconds =/d' -e 's/^industry_dome_sites/industry_projector_sites/' \
    "$s/fish-southeast-ramp.toml" > "$d/single.toml"
```

For the utilization table use the single-projector profile, replace
`--deadline 390` with `--window 315 520` and replace
`--minimize-peak-return copper` with `--opening-copper-cap 500 29.5`.
Use `--native-prefix "$s/fish-recycle-opening.toml" --industry-boost 300`
and set `--utilization` to 1, 0.95 or 0.90. Run the 3, 2 and 1 s grids.

### Reproduce the sprint comparisons

Reuse `s`, `d`, `map` and `cpth` from the main replay. The following
rebuilds both 610 s controls from the standalone sequences in this directory.
The keep-thermal opening uses the original pump and kiln timing with the
sprint's approach points and delayed last copper drill. The ground control
removes only the two orders for buying and stopping helpers.

```bash
.venv/bin/python - "$d" <<'PY'
import json, sys
from pathlib import Path

out = Path(sys.argv[1])
sprint = json.loads((out / "sprint.json").read_text())
buffered = json.loads((out / "buffered.json").read_text())
by_id = {step["id"]: step for step in sprint}
approach = {"s001-000", "s002-012", "s003-024", "s004-036", "s012-096", "west-graphite"}
opening = []
for step in buffered:
    key = step["id"]
    if key == "s020-180":
        break
    opening.append(by_id[key] if key in approach else step)
    if key == "west-graphite":
        opening.append(by_id["last-copper"])
cut = sprint.index(by_id["s020-180"])
ground = [step for step in sprint if step["id"] not in {"mono-poly", "stop-buying-mono"}]
(out / "keep.json").write_text(json.dumps(opening + sprint[cut:]))
(out / "ground.json").write_text(json.dumps(ground))
PY

for run in 1 2 3 4 5; do
    for name in sprint keep ground; do
        tag="$name-$run"
        java -Xmx600m -cp "$cpth" worldobserver.EconomyProbe "$map" "$d/$name.json" \
            "$d/world-$tag" 610 28,28 --local-player --stop-after-sei 3 --metrics "$d/$tag-metrics.tsv" > "$d/$tag.tsv"
        awk -F '\t' '$1=="sei" {print FILENAME,$2,$2/60; exit}' "$d/$tag.tsv"
    done
done

java -Xmx600m -cp "$cpth" worldobserver.EconomyProbe "$map" "$d/sprint.json" \
    "$d/world-helpers" 590 28,28 --local-player --stop-after-sei 3 --metrics "$d/helpers-metrics.tsv" \
    --ledger "$d/helpers.tsv" > "$d/helpers-run.tsv"
awk -F '\t' '$2=="deployed"' "$d/helpers.tsv"
```
