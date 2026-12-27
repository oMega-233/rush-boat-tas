package worldobserver;

import arc.Events;
import arc.math.Mathf;
import arc.math.geom.Point2;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.UnitTypes;
import mindustry.entities.units.BuildPlan;
import mindustry.game.EventType.Trigger;
import mindustry.game.EventType.WorldLoadEvent;
import mindustry.gen.Building;
import mindustry.gen.UnitEntity;
import mindustry.world.blocks.production.Separator;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.IdentityHashMap;

/** Trace actual resource-based queue rotations by the local Gamma in a paired rehearsal. */
public final class GateAudit extends UnitEntity {
    private static PrintWriter log, passes;
    private final ArrayList<BuildPlan> skipped = new ArrayList<>();
    private final IdentityHashMap<BuildPlan, String> pending = new IdentityHashMap<>();

    public static void main(String[] args) throws Exception {
        Events.on(WorldLoadEvent.class, e -> {
            UnitTypes.gamma.constructor = GateAudit::new;
            writeDraws();
        });
        try(var file = new PrintWriter(new FileOutputStream("gates.tsv"), true);
            var accepted = new PrintWriter("passes.tsv");
            var grid = new PrintWriter("reserve.tsv")){
            log = file;
            passes = accepted;
            passes.println("tick\tplan\tmargin");
            log.println("tick\tplan\tprogress\tstuck\tshortages\treplacement\treturned");
            grid.println("tick\tstored\tstatus\tscale");
            Events.run(Trigger.beforeGameUpdate, () -> {
                int tick = (int)Vars.state.tick;
                if(tick % 60 != 0) return;
                var node = Vars.world.build(49, 45);
                if(node == null || node.power == null) return;
                var machine = Vars.world.build(47, 44);
                float scale = machine instanceof Separator.SeparatorBuild ? machine.timeScale() : 0f;
                grid.println(tick + "\t" + node.power.graph.getBatteryStored() + "\t"
                    + node.power.graph.getSatisfaction() + "\t" + scale);
            });
            FishSync.main(args);
        }
    }

    // Use the same per-tile stream as SeparatorBuild, independent of the test seed.
    private static void writeDraws(){
        var results = ((Separator)Blocks.separator).results;
        int sum = 0;
        for(var stack : results) sum += stack.amount;
        try(var out = new PrintWriter("draws.tsv")){
            out.println("y\titem");
            for(int y : new int[]{44, 42, 40}){
                int seed = Mathf.randomSeed(Point2.pack(47, y), 0, Integer.MAX_VALUE - 1);
                for(int i = 0; i < 512; i++){
                    int draw = Mathf.randomSeed(seed++, 0, sum - 1);
                    for(var stack : results){
                        draw -= stack.amount;
                        if(draw < 0){
                            out.println(y + "\t" + stack.item.name);
                            break;
                        }
                    }
                }
            }
        }catch(java.io.IOException ex){
            throw new RuntimeException(ex);
        }
    }

    private static String key(BuildPlan p){
        return (p.breaking ? "clear" : p.block.name) + "@" + p.x + "," + p.y;
    }

    @Override public boolean shouldSkip(BuildPlan plan, Building core){
        boolean skip = super.shouldSkip(plan, core);
        if(skip){
            skipped.add(plan);
        }else{
            if(!plan.breaking && !plan.isRotation(team) && !plan.isDerelictRepair()){
                var margins = new ArrayList<String>();
                for(var cost : plan.block.requirements){
                    int need = plan.stuck ? cost.amount : Math.min(cost.amount, 15);
                    margins.add(cost.item.name + "=" + (core.items.get(cost.item) - need));
                }
                passes.println((int)Vars.state.tick + "\t" + key(plan) + "\t" + String.join(",", margins));
            }
            // When all plans fail the test the game falls back to one of them.
            // Count a deferral only when another plan actually passed the test.
            for(var other : skipped){
                if(pending.containsKey(other)) continue;
                var reasons = new ArrayList<String>();
                for(var cost : other.block.requirements){
                    int need = other.stuck ? cost.amount : Math.min(cost.amount, 15);
                    int have = core.items.get(cost.item);
                    if(have < need) reasons.add(cost.item.name + "=" + have + "/" + need);
                }
                pending.put(other, (int)Vars.state.tick + "\t" + key(other) + "\t" + other.progress
                    + "\t" + other.stuck + "\t" + String.join(",", reasons) + "\t" + key(plan));
            }
            skipped.clear();
            selected(plan);
        }
        return skip;
    }

    private void selected(BuildPlan plan){
        String row = pending.remove(plan);
        if(row != null) log.println(row + "\t" + (int)Vars.state.tick);
    }

    @Override public void updateBuildLogic(){
        skipped.clear();
        super.updateBuildLogic();
        if(!pending.isEmpty()){
            for(var plan : new ArrayList<>(pending.keySet())){
                if(!plans.contains(plan, true) || (plan == buildPlan() && updateBuilding && within(plan, type.buildRange))){
                    selected(plan);
                }
            }
        }
    }
}
