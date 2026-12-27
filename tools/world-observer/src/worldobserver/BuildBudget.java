package worldobserver;

import arc.math.Mathf;
import arc.math.geom.Point2;
import arc.struct.Seq;
import arc.util.serialization.Jval;
import mindustry.Vars;
import mindustry.entities.units.BuildPlan;
import mindustry.gen.Building;
import mindustry.gen.Unit;
import mindustry.type.Item;
import mindustry.world.Tile;
import mindustry.world.blocks.ConstructBlock.ConstructBuild;

import java.util.LinkedHashMap;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** Quotes native construction without touching the builder queue or core stock. */
final class BuildBudget{
    final Map<Item, Integer> materials = new LinkedHashMap<>();
    final Map<Item, Integer> newSiteMaterials = new LinkedHashMap<>();
    int partialSites, positions, outOfRange;
    double buildTicks;

    static BuildBudget quote(Unit unit, Seq<BuildPlan> plans, float x, float y, Map<Integer, BuildPlan> projected){
        BuildBudget result = new BuildBudget();
        float throughput = unit.type.buildSpeed * unit.buildSpeedMultiplier * Vars.state.rules.buildSpeed(unit.team);
        boolean infinite = Vars.state.rules.infiniteResources || unit.team.rules().infiniteResources;
        float multiplier = Vars.state.rules.buildCostMultiplier;
        for(BuildPlan plan : plans){
            int position = Point2.pack(plan.x, plan.y);
            BuildPlan expected = projected.get(position);
            if(expected == null ? built(unit, plan) : sameStructure(plan, expected)) continue;
            result.positions++;
            if(!Vars.state.rules.infiniteResources && !inRange(plan, x, y, unit.type.buildRange)){
                result.outOfRange++;
            }
            if(plan.breaking){
                result.buildTicks += throughput > 0 ? Math.max(1, Math.ceil(plan.block.buildTime * multiplier / throughput)) :
                    Double.POSITIVE_INFINITY;
                continue;
            }
            Tile tile = plan.tile();
            ConstructBuild partial = null;
            if(expected == null && tile != null && tile.build instanceof ConstructBuild){
                ConstructBuild site = (ConstructBuild)tile.build;
                if(site.tile == tile && site.team == unit.team && site.current == plan.block && site.wasConstructing){
                    partial = site;
                    result.partialSites++;
                }
            }
            boolean direct = plan.block.instantBuild ||
                (expected == null && ((plan.block.quickRotate && plan.isRotation(unit.team)) ||
                    (plan.block.allowDerelictRepair && plan.isDerelictRepair()))) ||
                (expected != null && expected.block == plan.block && plan.block.quickRotate);
            if(!direct && !infinite){
                for(mindustry.type.ItemStack stack : plan.block.requirements){
                    int amount = Mathf.round(stack.amount * multiplier);
                    if(amount > 0){
                        result.materials.merge(stack.item, amount, Math::addExact);
                        if(partial == null) result.newSiteMaterials.merge(stack.item, amount, Math::addExact);
                    }
                }
            }
            double work = partial == null ? plan.block.buildTime * multiplier :
                partial.buildCost * Math.max(0, 1 - partial.progress);
            result.buildTicks += direct || Vars.state.rules.infiniteResources ? 1 :
                throughput > 0 ? Math.max(1, Math.ceil(work / throughput)) : Double.POSITIVE_INFINITY;
        }
        if(Vars.state.rules.instantBuild && Vars.state.rules.infiniteResources && result.positions > 0){
            result.buildTicks = 1;
        }
        return result;
    }

    static Jval estimate(Unit unit, List<ControlStep> steps){
        Building core = unit.core();
        Map<Item, Integer> available = new LinkedHashMap<>(), total = new LinkedHashMap<>();
        if(core != null) core.items.each(available::put);
        Jval rows = Jval.newArray();
        Map<Integer, BuildPlan> projected = new LinkedHashMap<>();
        float x = unit.x, y = unit.y;
        double nominal = 0;
        boolean linear = steps.stream().noneMatch(step -> !step.next.isEmpty() || step.program != null);
        for(ControlStep step : steps){
            Jval row = Jval.newObject().put("id", step.id).put("action", step.action);
            boolean gated = step.hasConditions() || step.waitForResources;
            row.put("condition_wait_unknown", gated);
            Map<Item, Integer> required = new LinkedHashMap<>(step.stock);
            Map<Item, Integer> upfront = new LinkedHashMap<>(step.stock);
            Map<Item, Integer> debit = Collections.emptyMap();
            double ticks = 0;
            if(step.building() || step.action.equals("clear")){
                Seq<BuildPlan> plans = step.plans();
                float targetX = step.approach ? step.approachX * Vars.tilesize : x;
                float targetY = step.approach ? step.approachY * Vars.tilesize : y;
                BuildBudget cost = quote(unit, plans, targetX, targetY, projected);
                row.put("materials", items(cost.materials)).put("build_positions", cost.positions)
                    .put("out_of_range", cost.outOfRange).put("partial_sites", cost.partialSites);
                cost.materials.forEach((item, count) -> total.merge(item, count, Math::addExact));
                cost.materials.forEach((item, count) -> required.merge(item, count, Math::max));
                if(step.waitForResources){
                    cost.newSiteMaterials.forEach((item, count) -> upfront.merge(item, count, Math::max));
                }
                debit = cost.materials;
                ticks = cost.buildTicks;
                if(step.approach){
                    double travel = travelTicks(unit, x, y, targetX, targetY, step.approachRadius);
                    ticks = Math.max(travel, ticks);
                    row.put("approach_ticks", numericTicks(travel)).put("build_ticks", numericTicks(cost.buildTicks));
                    if(linear){
                        x = targetX;
                        y = targetY;
                    }
                }
                if(linear) plans.each(plan -> projected.put(Point2.pack(plan.x, plan.y), plan));
            }else if(step.action.equals("move")){
                float targetX = step.x * Vars.tilesize, targetY = step.y * Vars.tilesize;
                ticks = travelTicks(unit, x, y, targetX, targetY, step.radius);
                if(linear){
                    x = targetX;
                    y = targetY;
                }
            }else if(step.action.equals("wait")){
                ticks = step.ticks;
            }
            Map<Item, Integer> shortfall = new LinkedHashMap<>();
            required.forEach((item, count) -> {
                int missing = count - available.getOrDefault(item, 0);
                if(missing > 0) shortfall.put(item, missing);
            });
            if(linear) debit.forEach((item, count) -> available.merge(item, -count, Math::addExact));
            row.put("minimum_stock", items(upfront)).put("no_income_shortfall", items(shortfall));
            nominal += ticks;
            rows.add(row.put("nominal_ticks", numericTicks(ticks)));
        }
        return Jval.newObject().put("unit_id", unit.id).put("unit_type", unit.type.name)
            .put("projection", linear ? "sequential" : "independent-steps").put("steps", rows)
            .put("materials", linear ? items(total) : Jval.NULL).put("nominal_ticks", linear ? numericTicks(nominal) : Jval.NULL);
    }

    static double travelTicks(Unit unit, float x, float y, float targetX, float targetY, float radius){
        float distance = Math.max(0, Mathf.dst(x, y, targetX, targetY) - radius * Vars.tilesize);
        return distance == 0 ? 0 : Math.ceil(distance / unit.speed());
    }

    private static Jval numericTicks(double value){
        return Double.isFinite(value) ? Jval.valueOf(value) : Jval.NULL;
    }

    private static Jval items(Map<Item, Integer> amounts){
        Jval values = Jval.newObject();
        amounts.forEach((item, count) -> values.put(item.name, count));
        return values;
    }

    static String shortage(Unit unit, Map<Item, Integer> required){
        if(required.isEmpty()) return null;
        Building core = unit.core();
        if(core == null) return "Need a team core";
        for(Map.Entry<Item, Integer> item : required.entrySet()){
            int count = core.items.get(item.getKey());
            if(count < item.getValue()) return "Core " + item.getKey().name + " " + count + "/" + item.getValue();
        }
        return null;
    }

    static boolean inRange(BuildPlan plan, float x, float y, float range){
        // The native queue selects by plan center and executes by tile anchor.
        float rangeSquared = range * range;
        return Mathf.dst2(x, y, plan.getX(), plan.getY()) <= rangeSquared
            && Mathf.dst2(x, y, plan.x * Vars.tilesize, plan.y * Vars.tilesize) <= rangeSquared;
    }

    static boolean built(Unit unit, BuildPlan plan){
        Tile tile = plan.tile();
        if(plan.breaking){
            if(tile == null || tile.build == null || tile.build.tile != tile || tile.team() != unit.team) return true;
            if(tile.build instanceof ConstructBuild) return ((ConstructBuild)tile.build).current != plan.block;
            return tile.block() != plan.block;
        }
        return tile != null && tile.build != null && tile.build.tile == tile && tile.team() == unit.team &&
            tile.block() == plan.block && (!plan.block.rotate || tile.build.rotation == plan.rotation);
    }

    private static boolean sameStructure(BuildPlan plan, BuildPlan previous){
        if(plan.breaking) return previous.breaking || previous.block != plan.block;
        return !previous.breaking && plan.block == previous.block && (!plan.block.rotate || plan.rotation == previous.rotation);
    }
}
