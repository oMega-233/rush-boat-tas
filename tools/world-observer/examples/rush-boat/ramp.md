# Resource ramp for the 6:30 first version

The first full route targets a Sei released by 6:30. It must begin the same sustained series as its successors under a 2.5× dome and the competition's 2× unit rule. Use the 5:30 timeline as the later stretch target. The first-version operating checkpoints below are separate.

Use the [production layout](production-plan.md) as the source for downstream sites and connections. Break that layout into working sections for the route.

## Work backward from commissioning

Hold two budgets at every checkpoint. The construction budget pays for the next machines and their infrastructure. The operating budget pays for the first working batch and for the demand that continues once the machines open. A kiln site can be affordable while its 50 titanium for unloaders, the input lead and sand, or the connected power are still missing. Its useful start is the first delivered glass. Apply the same rule to graphite, ore ramps, phase and the naval chain.

At each investment compare the resource arrival time with and without the investment. Credit a new line from its first delivered output, subtract its feed and all construction needed to reach that output, and compare the time it pays back against the next consumer's deadline. Put the earliest bottleneck first. Reinvest only the stock outside the earliest upcoming reserve. If alternative builds have the same deadline effect, prefer the one with less early construction and shorter travel.

Use the running inventory and completed-building gates in the route. For decisions on scale, integrate actual delivered output through each deadline and subtract every earlier construction and operating charge. Show late rates separately. A line whose eventual rate is adequate can still miss its commissioning stock.

| First-version target | Main decision | Reserve and proof |
| --- | --- | --- |
| 0:55 | First titanium, with the second copper lane already producing | Fund the end-to-end stem and two pneumatic drills before the full copper field. Finish the remaining drills after the line has begun returning copper. |
| 2:15 | First glass, silicon and thorium delivered | Carry coal and sand into the cores. Reserve graphite for the kiln and laser drill before expanding decorative or speculative capacity. Measured pilot has these three lines, with graphite and silicon limiting the later laser bank. |
| 2:50–3:35 | Phase, plastics, surge and wet mining grow in parallel | Target four weavers by 2:50 plus six by 3:35. That gives a theoretical 715 fabric by 5:40 before downtime and intermediate spending. Target six compressors by 3:00, another six by 3:45, and the sustained bank before the dome pulse. |
| 4:50–5:20 | Lower tiers produce into the T4 handoff and major feed routes are in place | Track first Bryde separately from first T4 stock. Budget 35.5 s of Gamma build work for the T4 anchor, and open a progressive site before the entire phase batch has landed. Target queue entry around 5:20. |
| 6:05 | First T4 upgrade begins with full boost and supply | Require native progress with the first recipe present, a continuous Bryde supply, full power and approximately 150 cryofluid/s. The sustainable chain needs about 125 titanium/s including conversion, 542 oil/s and 58 silicon/s including the dome. |
| 6:30 | First Sei released | Continue through the next two releases and compare to the measured saturated cadence. |

## Evidence that changes the route

- On desktop 160.8 with the 2× rule, putting the second copper stem and two pneumatic drills before the main expansion brought first titanium to 27.32 s, down from 44.43 s in the previous opening at the same Gamma waypoint. The first extra metaglass was sampled at 96.07 s and first thorium at 126.34 s. The headless rehearsal sampled these at 32 s, 96 s and 126 s. The rehearsal submits plans directly to the native unit queue. The desktop run used World Observer 0.6.1.
- Drafting an approach from the edge of construction range left a copper plan outside the builder's actual range when it stopped within the arrival radius. Explicit interior waypoints restored completion of the affected stages.
- The three-laser branch is a diagnosis baseline for reinvestment. In that branch the second laser spent 34 s waiting on resources after the first, and the third spent another 34 s. Graphite at 30 per laser is a binding condition in both measured waits. Keep the first wet laser and expand graphite before releasing the last two upgrades. Waiting on more laser drills from two starter presses keeps the aggregate thorium arrival behind the phase deadline.
- Investing in two eastern graphite presses just after the first wet laser moved second-laser commissioning from 156.97 s to 146.75 s and third-laser commissioning from 192.07 s to 163.48 s in the initial comparison. The interior-waypoint version finished the third at 173.75 s and delivered 327 thorium by 205 s. Investing before the first laser delayed that laser by about 14 s and delivered less thorium by 205 s. In the faster branch the last wait was gated by silicon while graphite was already available. A direct-fed silicon alternative saved 60 silicon and 50 titanium in unloader costs. At 205 s it held 42 more silicon and 50 more titanium, at a cost of 133 copper and 40 thorium relative to the graphite expansion route. Use these measured trades to size the next silicon stage against the phase deadline.
- The current industrial ramp spends the first 75 thorium on a blast drill after the first wet laser, while retaining the direct-fed silicon. On the shared copper belt the branch held 220 thorium at 205 s. On the dedicated titanium belt it held 460 at 205 s and delivered about 9.2 thorium/s over 198–205 s. Treat the graphite-to-three-laser runs as comparison evidence. The active design is `industrial-ramp.toml`.
- In a saturated native component test, the eastern line started T4 at tick 1128 and released the first three Sei at ticks 2235, 3358 and 4482. The two release intervals were 18.72 s and 18.73 s. The test supplied stock, power and coolant as fixture inputs. It establishes the timing and no-load exit for this geometry. Economic supply remains an end-to-end test.

## Reproduce the probes

From the repository root, set `RUSH_MAP` to a clean 23210 map. The economic rehearsal uses the World Observer 0.6.1 JAR and the pinned headless 160.8 runtime. Use the World Observer desktop route for timed acceptance. Pass `industrial-ramp.toml` in place of `technology.toml` to rehearse the first wet blast drill.

```bash
RUSH_SOURCE=tools/world-observer/examples/rush-boat
RUSH_TMP=tmp/world-observer/rush-boat-rehearsal
RUSH_JAR="$RUSH_TMP/world-observer.jar"
RUSH_CP=dependencies/mindustry-runtime/160.8/server-release.jar:tmp/mlog-simulator/game-runtime/classes:$RUSH_JAR
mkdir -p "$RUSH_TMP"
.venv/bin/python tools/world-observer/build.py --output "$RUSH_JAR"
javac -cp "$RUSH_CP" -d "$RUSH_TMP" "$RUSH_SOURCE"/native/*.java
.venv/bin/python tools/world-observer/tas.py draft "$RUSH_SOURCE/technology.toml" \
  --save "$RUSH_MAP" --spawn 28,64 --out "$RUSH_TMP/technology"
.venv/bin/python tools/world-observer/tas.py check "$RUSH_TMP/technology/opening.toml" --json \
  > "$RUSH_TMP/technology/steps.json"
java -cp "$RUSH_CP:$RUSH_TMP" worldobserver.EconomyProbe "$RUSH_MAP" \
  "$RUSH_TMP/technology/steps.json" "$RUSH_TMP/runtime" 200
java -cp "$RUSH_CP:$RUSH_TMP" HarborProbe "$RUSH_MAP" "$RUSH_TMP/runtime"
```

## Fish recording baseline

The Fish practice recording on 160.8 starts at (28,28) with finite stock,
3× construction and 2× unit production. Keep the current Fish map and its
starting waypoint together. The 23210 probes above use a different map
revision and a different starting core.

The full-route baseline uses the two twelve-smelter banks and the harbor from
the recorded player game. The replay's completed builds determine the stages,
and the saved buildings provide the schematic configurations, including the
harbor's final power connection at (77,67). It uses the permanent factories
and main feeder lines from the first-ship phase of the recording.

For the Fish baseline, set `RUSH_MAP` to its clean start and `RUSH_ROUTE` to
its generated `opening.toml`. Reuse the probe classpath above.

```bash
.venv/bin/python tools/world-observer/tas.py check "$RUSH_ROUTE" --json > "$RUSH_TMP/fish-steps.json"
java -cp "$RUSH_CP:$RUSH_TMP" worldobserver.EconomyProbe "$RUSH_MAP" \
  "$RUSH_TMP/fish-steps.json" "$RUSH_TMP/fish-runtime" 760 28,28
```

Two 160.7 rehearsals released a first Sei at 10:37.9 and 11:04.8. Both next
launch intervals were 19.05 s. One run released two hulls in the window
through 12:40. The other released five, with a 24.68 s interval after the
second. The desktop human run released its first at 10:31.9. At 6:30, the
scripted team's core held 204–205 plastanium and zero phase fabric. Earlier
commissioning of these two production groups is required for the 6:30 route.
