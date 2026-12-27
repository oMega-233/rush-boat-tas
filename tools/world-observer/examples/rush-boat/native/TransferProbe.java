package worldobserver;

import arc.files.Fi;
import io.github.mindustrysim.game.OfficialBoot;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.UnitTypes;
import mindustry.core.GameState;
import mindustry.game.Schematic;
import mindustry.game.Team;
import mindustry.gen.Call;
import mindustry.gen.Player;
import mindustry.input.InputHandler;
import mindustry.io.SaveIO;

/** Isolated input test. None of the test units or inventory are used in a timed run. */
public final class TransferProbe {
    public static void main(String[] args){
        OfficialBoot.initialize(args[1]);
        SaveIO.load(new Fi(args[0]));
        Vars.state.set(GameState.State.playing);
        var input = new InputHandler(){
            @Override public void useSchematic(Schematic schematic, boolean flush){}
        };
        var player = Vars.player = Player.create();
        player.team(Team.sharded);
        player.add();
        var core = Vars.world.build(28, 28);
        Call.playerSpawn(core.tile, player);
        var unit = player.unit();
        int initial = core.items.get(Items.copper);
        System.out.printf("seconds=%s possession=%b range=%s capacity=%d%n", Vars.state.rules.itemDepositCooldown,
            Vars.state.rules.possessionAllowed, Vars.itemTransferRange / Vars.tilesize, unit.itemCapacity());
        for(var block : new mindustry.world.Block[]{core.block, Blocks.mechanicalDrill, Blocks.graphitePress,
            Blocks.siliconSmelter, Blocks.kiln, Blocks.multiPress, Blocks.pyratiteMixer,
            Blocks.siliconCrucible, Blocks.exponentialReconstructor}){
            System.out.printf("%s\t%d\t%s%n", block.name, block.itemCapacity, block.depositCooldown);
        }
        int drops = 0;
        for(int tick = 0; tick <= 36; tick++){
            // Only advance the input field. InputHandler.update() also depends on the desktop renderer.
            if(tick > 0) input.itemDepositCooldown -= 1f / 60f;
            if(unit.stack.amount < unit.itemCapacity()) Call.requestItem(player, core, Items.copper, 10);
            if(unit.stack.amount == unit.itemCapacity()){
                input.droppingItem = true;
                // Aim at an outer tile of the 5x5 core so the drop is clear of the player's hit area.
                input.tryDropItems(core, core.x + 2 * Vars.tilesize, core.y);
                if(unit.stack.amount == 0){
                    if(core.items.get(Items.copper) != initial || tick != 6 + 30 * drops++)
                        throw new AssertionError("Unexpected delivery");
                    System.out.printf("deposit %d%n", tick);
                }
            }
            if(tick == 7 || tick == 13 || tick == 35)
                System.out.printf("tick=%d carry=%d ready=%b%n", tick, unit.stack.amount, input.canDepositItem(core));
        }
        if(drops != 2 || !Vars.state.rules.possessionAllowed) throw new AssertionError("Check Fish rules");

        for(int[] target : new int[][]{{64, 64}, {28, 64}, {64, 28}, {28, 28}}){
            var dest = Vars.world.build(target[0], target[1]);
            var old = player.unit();
            Call.buildingControlSelect(player, dest);
            if(old.isAdded() || !player.unit().spawnedByCore || player.unit() == old ||
                !player.unit().within(dest, .01f) || input.canDepositItem(dest))
                throw new AssertionError("Unexpected core switch");
            System.out.printf("core=%d,%d cooldown=%s%n", dest.tileX(), dest.tileY(), input.itemDepositCooldown);
        }
        for(var type : new mindustry.type.UnitType[]{UnitTypes.poly, UnitTypes.mega}){
            var next = type.create(player.team());
            next.set(core);
            next.add();
            Call.unitControl(player, next);
            if(player.unit() != next || input.canDepositItem(core)) throw new AssertionError("Unexpected unit switch");
            Call.requestItem(player, core, Items.copper, 1);
            input.droppingItem = true;
            input.tryDropItems(core, core.x + 2 * Vars.tilesize, core.y);
            if(next.stack.amount != 1) throw new AssertionError("Premature deposit");
            System.out.printf("unit=%s carry=%d cooldown=%s%n", type.name, next.stack.amount, input.itemDepositCooldown);
        }
    }
}
