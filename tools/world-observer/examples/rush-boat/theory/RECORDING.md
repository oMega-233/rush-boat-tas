# Fish 160.8 | Hand Relay recording inputs

These marks belong to the original recording. The separate
[production review](REVIEW.md) includes the newer `tight` and `reserve`
tables. Those require a controller with support for `idle`. Keep the
matching JSON and haul policy together when changing routes.

The route files are frozen at revision `6890ebf`. Use the existing local recorder.
The recommended take uses seed 11. Begin at frame 0 and stop at the third Sei.
The launch marks are measured by the native FishSync replay at 60 ticks per second.

| Seed | T4 | Sei 1 | Sei 2 | Sei 3 |
| --- | ---: | ---: | ---: | ---: |
| 11 | 18180 | 19660 | 20789 | 21918 |
| 12 | 18213 | 19701 | 20830 | 21960 |
| 13 | 18230 | 19713 | 20842 | 21972 |

## Inputs

* Load `fish.msav` and set `Vars.state.rules.unitBuildSpeedMultiplier = 2f`.
  Leave all other production and construction rules unchanged.
* Use `route.json` together with `route.haul`. The JSON describes the build queue.
  The sidecar schedules player transfers, core selections and Poly commands.
  The original build table is `hand-relay.txt`.
* Launch a fresh JVM with `-XX:+UnlockExperimentalVMOptions -XX:hashCode=2 -Dfish.seed=11`.
  Load the included `fish-sync.jar` once as a mod, or reuse the identical FishSync
  already in the recorder. The seed hooks must be active before construction.
* If your recorder already implements the accompanying policy, use its own
  controller. Otherwise use the Java 17 library `hand-relay-controller.jar`
  on the recorder classpath. It has no independent mod entry point.
  Disable any duplicate automatic player routines. Older JSON-only controllers
  omit the transfers. The library includes the air and dock loads, the unloader
  gates and the single deposit clock.

## Controller adapter

Start with the local sharded player's empty Gamma at the southwest core (28,28),
with `spawnedByCore` set. Use the same player throughout. The Gamma changes
when switching cores. Keep input and movement under one controller.

```java
var replay = new worldobserver.EconomyProbe.Playback(
    Vars.player, (CoreBuild)Vars.world.build(28, 28),
    dir.resolve("route.json"), dir.resolve("route.haul"), events);
```

Here `dir` is the unpacked folder and `events` is a fresh PrintWriter.
In each unpaused simulation tick with delta 1, call `replay.before(frame)`
after async physics begins and before the normal logic update. Call
`replay.after(frame + 1)` after physics ends and stop when it returns 3.
Increment the frame once per tick. Keep the recorder's existing logic loop.
Flush and close the writer when done. Display `replay.step()` if desired.

The reference folder includes the seed 11 events and the three-seed results.
Use these for comparison with the local capture. A fixed overview avoids
camera jumps during one-frame material pickups. No game runtime is bundled.
