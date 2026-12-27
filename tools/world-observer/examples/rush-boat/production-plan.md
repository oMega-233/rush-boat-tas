# Rush Boat production layout

The 6:30 route uses a planned final layout and commissions independently working sections as resources arrive. The 23210 placement check covers 522 sites across the retained opening, two twelve-smelter banks, the downstream plants and the eastern harbor. The quote is 189 seconds of nominal Gamma construction work at 3×. The check excludes the temporary sand, coal and silicon branches they replace. The new bootstrap, the downstream plant connections and economic qualification are pending.

## Layout and connections

Use the team-wide core inventory to move items between the four catchments. Keep bulk liquids and payloads on local routes.

| Catchment | Production and export | Inbound connections |
| --- | --- | --- |
| Southwest (28,28) | Titanium fields, wet thorium, two surge smelters south of the nucleus, first thermal bank on magmarock | Separate wet drill feeds. Return each titanium and thorium lane to the core on its own belt or bridge. Reserve unloaders at the south core face for surge inputs. Extend generation north with large power nodes toward the other catchments. |
| Northwest (28,64) | Starting copper, lead, graphite and glass, plus the western twelve small silicon smelters | Start the raw feeds for the first working section with inexpensive drills. Upgrade its extraction using the first thorium. The completed bank has independent silicon returns to the core. Extend lead and glass before the large construction draws. |
| Northeast (64,64) | The eastern twelve small silicon smelters and 10 unboosted phase weavers north of the nucleus | Give the phase bank local sand and separate thorium feeds with a combined 20/s. Return silicon through the south face and phase through the north face. |
| Southeast (64,28) | Five boosted silicon crucibles, five pyratite mixers, 15 compressors, six cryofluid mixers and the four-stage harbor | Silicon uses sand from the south side and coal from the northern fields, with pyratite in the service aisle. Route silicon products to the core separately. The tar pumps feed the three compressor rows in parallel. Cryofluid feeds T4 from the north, and the three item feeds use its south and west faces around the T3 handoff. The line exits east at y=28. |

The thermal reservation is 29 new generators plus the starting generator. Add power in working groups as demand rises. The integrated placement quote is 9,743 lead, 7,385 silicon, 6,328 titanium, 3,220 thorium, 2,429 metaglass and 2,591 graphite before recipes and the connections still to be laid out. The 29 thermals alone cost 1,160 metaglass and 1,015 graphite. Treat that group as a capacity reservation and build only the amount required at each checkpoint.

The twenty-four small smelters have a combined ceiling of 36 silicon/s with 72 sand/s, 36 coal/s and 720 power units/s. The 160.7 component run used map ore and water with fixture power. Delivered silicon averaged 26.20/s over the last 80 seconds of the 120-second sample, with a maximum 20-second window of 27.55/s. A dedicated bridge variant averaged 24.66/s over the same window, so the retained layout uses the faster original return paths. Use the measured rate for the initial budget. The full naval chain needs about 58 silicon/s, so the small smelters finance the transition to crucibles.

The east dome at (66,35) accelerates the hull line. On the native recipes five fully fed crucibles at 2.5× can produce about 66.7 silicon/s, fifteen compressors can produce 37.5 plastanium/s, and six mixers can produce 180 cryofluid/s. The full-rate titanium requirement is about 125/s including conversion, and the oil requirement is about 542/s. In the 160.7 harbor fixture the full cooling and feeding geometry released ships at ticks 2412, 3535 and 4659, with full boost during each upgrade. The fixture used preloaded team inventory, dedicated fixture power and the map's water. Match timing starts at normal spawn.

## Commissioning order

| Match deadline | Commissioning order and readiness |
| --- | --- |
| 2:15 | Establish first graphite, glass, small-silicon output and wet thorium. Place the first working silicon section on its permanent footprint with inexpensive extraction. Keep the next drill and power connection affordable. |
| 3:25 | Upgrade extraction and extend to the two twelve-smelter banks. Expand lead, glass and graphite alongside silicon. Reserve 300 thorium and 520 silicon for the first four phase weavers. The earlier route had 460 thorium and 55 silicon at this checkpoint, before the new banks. |
| 4:50 | Get phase, surge and plastics into the core while extending the operating parts of each factory group. Use first plastics to start crucibles. Check cumulative phase at 710 for all planned harbor infrastructure and 120 surge for the dome, plus fuel and recipe stock as separate draws. |
| 5:20 | Stage Bryde, coolant, the dome and the three T4 item feeds before dedicating the builder to T4. Queue the work as the remaining materials arrive. |
| 6:05–6:30 | Start the first upgrade with 2.5× boost, then measure the first launch and the next two intervals. Require the upstream plants to replenish the recipe draws over the sustained run. |

Each build segment should leave a working intake, power connection and output path. Compare net inventory after each deployment with the next construction and operating draws. Rehearse the next whole dependency segment against its checkpoint before tuning individual lanes.

## Validate the reservations

Compose the retained industrial opening and all three production layouts in a scratch input. The omitted stages are the previous one-smelter pilot's temporary raw and silicon lines. Recheck this placement when adding the new bootstrap and replacing plant reservations with operating sections.

```bash
RUSH_SOURCE=tools/world-observer/examples/rush-boat
RUSH_TMP=tmp/world-observer/rush-boat-layout
mkdir -p "$RUSH_TMP"
awk '
  /^\[\[stages\]\]$/ {pending = $0; next}
  /^id = / {
    omit = /"(sand-to-core|coal-to-core|first-silicon-direct)"/
    if (!omit) print pending
  }
  !omit {print}
' "$RUSH_SOURCE/industrial-ramp.toml" > "$RUSH_TMP/design.toml"
for layout in small-silicon-layout plant-layout harbor-layout; do
  sed '/^version = /d' "$RUSH_SOURCE/$layout.toml" >> "$RUSH_TMP/design.toml"
done
.venv/bin/python tools/world-observer/tas.py draft "$RUSH_TMP/design.toml" \
  --save "$RUSH_MAP" --spawn 28,64 --out "$RUSH_TMP/draft"
```
