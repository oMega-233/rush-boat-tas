package worldobserver;

import arc.Events;
import arc.math.Mathf;
import arc.math.Rand;
import mindustry.Vars;
import mindustry.content.UnitTypes;
import mindustry.entities.EntityGroup;
import mindustry.game.EventType.BlockBuildEndEvent;
import mindustry.game.EventType.Trigger;
import mindustry.game.EventType.UnitCreateEvent;
import mindustry.game.EventType.UnitUnloadEvent;
import mindustry.mod.Mod;
import mindustry.world.blocks.defense.OverdriveProjector;

/** Paired Fish TAS experiments only. Qualify in fresh JVMs with -XX:hashCode=2. */
public final class FishSync extends Mod {
    private long seed;
    private Rand random;
    private java.util.Random phases;

    void resetDraws(long seed){
        this.seed = seed;
        random = new Rand(seed);
        phases = new java.util.Random(seed);
    }

    @Override
    public void init(){
        resetDraws(Long.parseLong(System.getProperty("fish.seed")));
        // Keep unit controller timers independent of random draws between frames.
        Events.run(Trigger.beforeGameUpdate, () -> Mathf.rand.setSeed(seed * 1000003L + (long)Vars.state.tick));

        // Draw the same initial conditions on both sides, independent of effects RNG.
        Events.on(BlockBuildEndEvent.class, event -> {
            if(!event.breaking && event.tile.build instanceof OverdriveProjector.OverdriveBuild boost){
                boost.charge = random.nextFloat() * ((OverdriveProjector)boost.block).reload;
            }
        });
        Events.on(UnitUnloadEvent.class, event -> {
            if(event.unit.type == UnitTypes.poly){
                // Fresh Poly payloads start at rest before UnitPayload.dump adds jitter.
                event.unit.vel.set(random.range(0.5f), random.range(0.5f));
            }
        });

        // Poly is still a payload here. UnitComp.wobble uses id % 10.
        // Reserve fresh IDs from the game, preserving uniqueness when the unit is added.
        Events.on(UnitCreateEvent.class, event -> {
            var unit = event.unit;
            if(unit.type == UnitTypes.poly && !unit.isAdded()){
                int phase = phases.nextInt(10);
                while(unit.id % 10 != phase) unit.id = EntityGroup.nextId();
            }
        });
    }

    public static void main(String[] args) throws Exception {
        new FishSync().init();
        EconomyProbe.run(args, true);
    }
}
