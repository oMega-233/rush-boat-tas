package worldobserver;

import java.io.PrintWriter;
import java.lang.reflect.Field;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.Liquids;
import mindustry.gen.TimeItem;
import mindustry.world.ItemBuffer;
import mindustry.world.blocks.distribution.BufferedItemBridge.BufferedItemBridgeBuild;
import mindustry.world.blocks.production.Pump;
import mindustry.world.blocks.units.Reconstructor.ReconstructorBuild;

/** Fish southeast yard. Read stocks after the world update, including items in flight. */
final class DockAudit {
    private final PrintWriter out;
    private final Field packet, count, entries;

    DockAudit(PrintWriter out) throws ReflectiveOperationException {
        this.out = out;
        // 160.8 exposes the bridge end inventories, but not the transport FIFO.
        packet = BufferedItemBridgeBuild.class.getDeclaredField("buffer");
        count = ItemBuffer.class.getDeclaredField("index");
        entries = ItemBuffer.class.getDeclaredField("buffer");
        for(var field : new Field[]{packet, count, entries}) field.setAccessible(true);
        out.println("tick\tprogress\tsilicon\ttitanium\tplastanium\tcryo\tmixers\tworking\twet\tfed\tbuildTi\tends\tinFlight\tfeed\tmixerTi");
    }

    private int inFlight(BufferedItemBridgeBuild bridge){
        try{
            var fifo = packet.get(bridge);
            var buffer = (long[])entries.get(fifo);
            int length = count.getInt(fifo), n = 0;
            for(int i = 0; i < length; i++) if(TimeItem.item(buffer[i]) == Items.titanium.id) n++;
            return n;
        }catch(IllegalAccessException ex){
            throw new IllegalStateException(ex);
        }
    }

    void sample(int tick){
        var dock = Vars.world.build(74, 33);
        if(!(dock instanceof ReconstructorBuild t4) || dock.block != Blocks.exponentialReconstructor) return;
        int buildTi = 0, ends = 0, packets = 0, feed = 0, stored = 0;
        int mixers = 0, wet = 0, fed = 0;
        float working = 0;
        // Only the cold plant. Exclude the vessel feeds below T4 and left of its footprint.
        for(int x = 71; x <= 85; x++) for(int y = 27; y <= 41; y++){
            var b = Vars.world.build(x, y);
            if(b == null || b == dock || b.team != dock.team || b.tileX() != x || b.tileY() != y ||
                (y < 30 && !(b.block instanceof Pump))) continue;
            if(b.block == Blocks.cryofluidMixer){
                mixers++;
                working += b.efficiency;
                if(b.liquids.get(Liquids.water) > 0) wet++;
                if(b.items.has(Items.titanium)) fed++;
                stored += b.items.get(Items.titanium);
            }else if(b instanceof BufferedItemBridgeBuild bridge){
                ends += b.items.get(Items.titanium);
                packets += inFlight(bridge);
            }else if(b.items != null){
                feed += b.items.get(Items.titanium);
            }
            for(var r : b.block.requirements) if(r.item == Items.titanium)
                buildTi += Math.round(r.amount * Vars.state.rules.buildCostMultiplier);
        }
        out.println(tick+"\t"+t4.progress+"\t"+dock.items.get(Items.silicon)+"\t"+dock.items.get(Items.titanium)+
            "\t"+dock.items.get(Items.plastanium)+"\t"+dock.liquids.get(Liquids.cryofluid)+"\t"+mixers+"\t"+working+
            "\t"+wet+"\t"+fed+"\t"+buildTi+"\t"+ends+"\t"+packets+"\t"+feed+"\t"+stored);
    }
}
