package worldobserver;

import arc.Events;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.Liquids;
import mindustry.game.EventType.Trigger;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.type.Item;
import mindustry.world.blocks.distribution.Conveyor.ConveyorBuild;
import mindustry.world.blocks.production.Drill.DrillBuild;
import mindustry.world.blocks.production.GenericCrafter.GenericCrafterBuild;

/** Read-only FishSync diagnostics. Compare release ticks with an uninstrumented run. */
public final class FlowAudit {
    private final Map<Integer, Float> progress = new LinkedHashMap<>();
    private final PrintWriter out;
    private Item[] items;
    private int tick;

    private FlowAudit(PrintWriter out){
        this.out = out;
        out.println("tick\tblock\tx\ty\tprogress\twrap\tefficiency\tscale\tpower\tcoal\tsand\tthorium\tpyratite\tsilicon\tcopper\tlead\ttitanium\tphase\talloy\tplastanium");
    }

    private void sample(){
        // Items are initialized by the game after the listener has been registered.
        if(items == null){
            items = new Item[]{Items.coal, Items.sand, Items.thorium, Items.pyratite, Items.silicon,
                Items.copper, Items.lead, Items.titanium, Items.phaseFabric, Items.surgeAlloy, Items.plastanium};
        }
        ++tick;
        for(var build : Groups.build){
            if(build.team != Team.sharded) continue;
            var block = build.block;
            float value;
            boolean wrap = false;
            if(build instanceof GenericCrafterBuild craft &&
                (block == Blocks.siliconSmelter || block == Blocks.siliconCrucible || block == Blocks.kiln ||
                 block == Blocks.phaseWeaver || block == Blocks.surgeSmelter ||
                 block == Blocks.pyratiteMixer || block == Blocks.plastaniumCompressor)){
                value = craft.progress;
                wrap = advanced(build.id, value);
            }else if(build instanceof DrillBuild drill && (drill.dominantItem == Items.sand ||
                    drill.dominantItem == Items.coal || drill.dominantItem == Items.copper ||
                    drill.dominantItem == Items.titanium || drill.dominantItem == Items.thorium)){
                value = drill.progress;
                wrap = advanced(build.id, value);
                if(!wrap) continue;
            }else if(block == Blocks.exponentialReconstructor){
                value = build.liquids.get(Liquids.cryofluid);
            }else if(block == Blocks.thermalGenerator || block == Blocks.differentialGenerator){
                if(tick % 30 != 0) continue;
                value = build.getPowerProduction();
            }else if((build instanceof ConveyorBuild || block == Blocks.router) &&
                    (at(build, 31, 29) || at(build, 64, 67) || at(build, 25, 30) || at(build, 25, 29)
                     || at(build, 62, 31))){
                value = build.items.total();
            }else continue;
            out.print(tick + "\t" + block.name + "\t" + build.tileX() + "\t" + build.tileY() + "\t" + value
                + "\t" + (wrap ? 1 : 0) + "\t" + build.efficiency + "\t" + build.timeScale()
                + "\t" + (build.power == null ? -1f : build.power.status));
            for(var item : items)
                out.print("\t" + (build.items == null ? 0 : build.items.get(item)));
            out.println();
        }
    }

    // Each tracked recipe takes longer than one update even at maximum boost.
    private boolean advanced(int id, float value){
        Float prev = progress.put(id, value);
        return prev != null && value < prev;
    }

    private static boolean at(Building build, int x, int y){
        return build.tileX() == x && build.tileY() == y;
    }

    public static void main(String[] args) throws Exception {
        try(var file = new PrintWriter(Files.newBufferedWriter(Path.of("flow.tsv")))){
            Events.run(Trigger.afterGameUpdate, new FlowAudit(file)::sample);
            FishSync.main(args);
        }
    }
}
