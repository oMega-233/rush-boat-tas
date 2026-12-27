# Rush Boat competition timeline, 2× unit production

Use the 23210 terrain for layout planning, 3× construction on a Gamma, 2× unit production and native block recipes as the planning inputs. The downloadable 23210 test map has 1× unit production in its stored rules. Confirm the competition rules and any content patches at match start before using the schedule for a score. Count time from normal match spawn. The previous opening delivered titanium at 44.43 s with a Gamma directly spawned at the southwest nucleus.

The target is the first Sei in the world by 5:30, followed by two more at the native full-supply cadence with a 2.5× overdrive dome. At a combined 5× the T4 machine needs 18 s of work. The latest possible start ignoring release is 5:12. Target 5:05 to leave 7 s for output travel and other timing variation. The Gamma at 3× needs about 35.5 s of uninterrupted work on the T4 building itself. Start that construction around 4:15 with a dedicated queue and allow the remaining phase fabric to arrive while it builds.

## Deadlines

| Match time | Required milestone | First candidate and readiness gate |
| --- | --- | --- |
| 0:00–0:55 | Open copper, lead, graphite and titanium | Use the normal spawn. Route to the opening ores, build the graphite presses early, and submit the first titanium drills as soon as one is affordable. Split copper expansion at the first section that independently delivers to the core. |
| 0:55–2:10 | Start glass, silicon, power and thorium | Build the first kiln and a small silicon bank, then power the first laser drill on thorium. Expand both southern titanium fields and the lead supply. Reserve glass for pumps and the naval factory. |
| 2:10–2:50 | Start phase, oil, plastics and surge concurrently | Target four weavers at 2:15 and six additional weavers by 2:50. Target the first six compressors by 2:20, and two surge smelters by 2:30. Feed phase with sand and thorium and keep its stock dedicated to construction. |
| 2:50–4:15 | Fund T4 and stage the entire supply system | Target six more compressors by 3:15. Start Risso around 3:45 so the first Bryde can be at the handoff by 4:40. Keep it in the payload chain until T4 is ready. Finish the T4 feed lines, oil and cooling distribution and the dome feed before dedicating Gamma to T4. Target 15 dome-covered compressors and six dome-covered cryofluid mixers, subject to actual feed measurements. |
| 4:15–4:58 | Finish T4 and the dome | Queue the T4 building around 4:15. Target 120 surge by 4:20 and 600 phase delivered for T4 by 4:45. Build the stocked dome as the T4 queue finishes, then verify full power and the first boost pulse. |
| 4:58–5:05 | Start the first upgrade at measured 2.5× | Require a Bryde at the intake, a full recipe in T4, full power, live cooling and a fully active dome. Rate-check the next-cycle inputs. |
| 5:05–5:30 | Release the first Sei | Budget 18 s of work plus native release. Continue through the third Sei with the same production line and compare to its saturated cadence. |

These are deadlines for designing the route. The route uses construction, inventory and production conditions. Four nominal weavers online from 2:15 plus six from 2:50 would deliver 645 phase by 4:45. That leaves a margin of 45 phase before infrastructure draws and starvation. Six unboosted compressors online at 2:20 plus six at 3:15 would make 1,470 plastanium by 4:50, before routing delay and infrastructure draws. Both are checks on cumulative output, and each depends on actual connected uptime.

## Production balance

The one-time floor covers the four unit buildings, one Sei, one dome, the ingredients for its 120 surge, the thorium for 600 phase, the titanium for 1,180 plastanium, and the titanium for first-ship cooling. Machine construction for the economy, transport, power, reserves and coolant buffers are additional. Plastanium, phase, surge and cryofluid are shown as intermediate targets whose raw ingredients are included.

| Resource | One-time floor | Full-rate demand at the relevant stage |
| --- | ---: | ---: |
| Copper | 710 | Additional construction and surge supply |
| Lead | 3,580 | At least 4.17/s for chain metaglass |
| Silicon | 3,070 | 57.78/s for the four recipes, plus 0.20/s for the dome |
| Titanium | 6,023 | 46.11/s to the unit line, 72.22/s into plastanium, 6.25/s into cryofluid |
| Thorium | 3,800 | Phase weaving drains 20/s for ten unboosted weavers making 5 phase/s |
| Metaglass | 195 | 4.17/s, plus glass for pump and logistics construction |
| Graphite | 40 | 2.22/s, plus graphite for infrastructure |
| Plastanium | 1,180 | 36.11/s, requiring approximately 542 oil/s |
| Phase fabric | 600 | 0.20/s for the dome after construction |
| Surge alloy | 120 | Dome construction |
| Cryofluid | 2,700 | 150/s during T4 progress |

The opening's observed 1.75 titanium/s is a bootstrap. The continuous titanium floor is 124.58/s, equivalent to at least eighteen fully wetted unboosted blast drills on 16 titanium tiles each in ideal steady state, or seven at 2.5×. Plan coverage on both southern ore patches. Use measured delivery rates to qualify the mining and belts, since circulation, water, power and warmup can lower the available output.

## Geometry and qualification order

The native author validated placement of the eastern ship line around nucleus (64,28). The anchors are naval (71,35) south, additive (71,32) south, multiplicative (71,28) east, exponential (77,28) east and dome (67,33). The T4 output faces the opening in the seawall at y=28. The two impulse pump footprints at (61,12) and (61,15) cover all 18 tiles of the eastern tar patch and are inside the proposed dome's range. Their combined nominal 2.5× oil output is 594/s, before pipe losses. Keeping the oil branch beside the ship line avoids building another dome solely for oil.

1. Use this geometry for one focused native supply test. Verify that the line accepts a Bryde and releases a Sei, and that oil and cryofluid reach their boosted consumption rates at the actual consumers. Measure the saturated output interval. A fixture output is a component result.
2. Qualify the economic modules against the deadlines. Check the first and steady delivered quantities for titanium, phase, plastanium and surge. Before a full run, subtract construction and other consumption from cumulative delivered stock at each deadline. Prioritize the branch with the largest shortfall at its deadline.
3. Run the complete route from the clean competition start. Record a tick trace for the first T4 progress, boost, power and liquid outages, payload handoff and the first three Sei releases. Require every inter-release interval to match the saturated cadence within measurement resolution and count core, in-transit and machine inventories when checking for material drawdown. Require three fresh full runs with the same route and a worst first release at or below 5:30.
