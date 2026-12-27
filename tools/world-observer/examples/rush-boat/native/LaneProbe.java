package worldobserver;

import arc.Core;
import arc.mock.MockGraphics;
import io.github.mindustrysim.game.OfficialBoot;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.InflaterInputStream;
import java.util.HashMap;
import java.util.LinkedHashMap;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.core.GameState;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.io.SaveIO;
import mindustry.world.Block;
import mindustry.world.blocks.sandbox.ItemSource.ItemSourceBuild;

/** Saturated straight lanes on an isolated Fish map. Does not save the world. */
public final class LaneProbe {
    public static void main(String[] args) throws Exception {
        OfficialBoot.initialize(args[1]);
        Core.graphics = new MockGraphics(){
            @Override public float getDeltaTime(){ return 1f / 60f; }
        };
        try(var in = new InflaterInputStream(Files.newInputStream(Path.of(args[0])))){
            SaveIO.load(in, Vars.world.context);
        }
        Vars.state.set(GameState.State.playing);
        Vars.state.teams.updateTeamStats();
        System.out.println("block\tlength\treverse_placement\tfirst_tick\titems_per_second");
        int y = 120;
        var sinks = new LinkedHashMap<String, Building>();
        for(var line : new Block[]{Blocks.router, Blocks.conveyor}){
            for(int length : new int[]{4, 8, 16, 32}){
                for(boolean reverse : new boolean[]{false, true}){
                    y += 5;
                    for(int i = 1; i <= length; i++){
                        int offset = reverse ? length + 1 - i : i;
                        Vars.world.tile(120 + offset, y).setBlock(line, Team.sharded, 0);
                    }
                    var sink = Vars.world.tile(122 + length, y);
                    sink.setBlock(Blocks.vault, Team.sharded);
                    sinks.put(line.name + "\t" + length + "\t" + reverse, sink.build);
                    var source = Vars.world.tile(120, y);
                    source.setBlock(Blocks.itemSource, Team.sharded);
                    ((ItemSourceBuild)source.build).outputItem = Items.copper;
                }
            }
        }
        var first = new HashMap<String, Integer>();
        var warm = new HashMap<String, Integer>();
        for(int tick = 1; tick <= 4800; tick++){
            Vars.logic.update();
            for(var e : sinks.entrySet()){
                int count = e.getValue().items.get(Items.copper);
                if(count > 0) first.putIfAbsent(e.getKey(), tick);
                if(tick == 1200) warm.put(e.getKey(), count);
                if(tick == 4800){
                    double rate = (count - warm.get(e.getKey())) / 60.0;
                    System.out.println(e.getKey() + "\t" + first.get(e.getKey()) + "\t" + rate);
                }
            }
        }
    }
}
