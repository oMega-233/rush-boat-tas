package worldobserver;

import arc.math.Mathf;
import mindustry.Vars;
import mindustry.entities.units.BuildPlan;
import mindustry.gen.Building;
import mindustry.gen.Unit;
import mindustry.type.Item;
import mindustry.type.ItemStack;
import mindustry.world.Tile;

/** Finds ordinary player mining work during a raw-material shortage in the build queue. */
final class IdleBuildMining{
    static Tile target(Unit unit, Item item, Tile current){
        if(item == null || !unit.canMine(item) || !unit.canMine() || Vars.state.rules.infiniteResources ||
            unit.team.rules().infiniteResources) return null;
        Building core = unit.closestCore();
        if(core == null || !unit.within(core, Vars.mineTransferRange)) return null;

        boolean missingItem = false;
        for(BuildPlan plan : unit.plans()){
            if(!unit.within(plan, unit.type.buildRange)) continue;
            if(plan.breaking || plan.isRotation(unit.team) || plan.isDerelictRepair()) return null;
            if(BuildBudget.built(unit, plan)) continue;
            boolean ready = true;
            for(ItemStack cost : plan.block.requirements){
                int floor = plan.stuck ? cost.amount : Math.min(15, cost.amount);
                if(Mathf.round(cost.amount * Vars.state.rules.buildCostMultiplier) > 0 &&
                    core.items.get(cost.item) < floor){
                    ready = false;
                    if(cost.item == item) missingItem = true;
                }
            }
            if(ready) return null;
        }
        if(!missingItem) return null;
        if(current != null && current.drop() == item && unit.validMine(current)) return current;

        Tile target = null;
        float closest = Float.POSITIVE_INFINITY;
        int radius = (int)Math.ceil(unit.type.mineRange / Vars.tilesize);
        for(int dy = -radius; dy <= radius; dy++){
            for(int dx = -radius; dx <= radius; dx++){
                Tile tile = Vars.world.tile(unit.tileX() + dx, unit.tileY() + dy);
                if(tile == null || tile.drop() != item || !unit.validMine(tile)) continue;
                float distance = unit.dst2(tile.worldx(), tile.worldy());
                if(distance < closest){
                    closest = distance;
                    target = tile;
                }
            }
        }
        return target;
    }
}
