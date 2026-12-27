package worldobserver;

import arc.math.geom.Vec2;
import arc.struct.Seq;
import arc.util.serialization.Jval;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.entities.units.BuildPlan;
import mindustry.game.Schematic;
import mindustry.game.Schematics;
import mindustry.gen.Building;
import mindustry.gen.Call;
import mindustry.gen.Player;
import mindustry.gen.Unit;
import mindustry.type.Item;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.units.UnitBlock;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class ControlStep{
    String id, action, next;
    float x, y, radius;
    float approachX, approachY, approachRadius;
    int ticks, timeout, guardTimeout, rotation;
    boolean waitForResources, approach;
    Item mineWhileWaiting;
    Schematic schematic;
    Block placement;
    Vec2 rallyTarget;
    final List<BuildingCondition> clearSites = new ArrayList<>();
    RouteProgram program;
    private RouteProgram conditionProgram;
    final Map<Item, Integer> stock = new LinkedHashMap<>();
    private final List<BuildingCondition> buildings = new ArrayList<>();
    private final List<String> after = new ArrayList<>();

    static List<ControlStep> parse(String payload){
        if(payload.length() > 1_048_576) throw new IllegalArgumentException("Control script exceeds 1 MiB");
        Jval json = Jval.read(payload);
        if(!json.isArray() || json.asArray().size == 0 || json.asArray().size > 256){
            throw new IllegalArgumentException("Expected an array of 1 to 256 steps");
        }
        List<ControlStep> steps = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for(Jval entry : json.asArray()){
            if(!entry.isObject()) throw new IllegalArgumentException("Each step must be an object");
            ControlStep step = new ControlStep();
            step.id = entry.getString("id", "step-" + (steps.size() + 1));
            if(!step.id.matches("[A-Za-z0-9_-]{1,64}") || !ids.add(step.id)){
                throw new IllegalArgumentException("Invalid or duplicate step ID: " + step.id);
            }
            step.action = entry.getString("action", "");
            if(entry.has("program") && !step.action.equals("script")){
                throw new IllegalArgumentException("A step program requires the script action");
            }
            step.next = entry.getString("next", "");
            step.timeout = integer(entry.get("timeout_ticks"), 3600, 1, 216000, "timeout_ticks");
            step.guardTimeout = integer(entry.get("guard_timeout_ticks"), 3600, 1, 216000, "guard_timeout_ticks");
            if(entry.has("wait_for_resources")){
                if(!step.building() || !entry.get("wait_for_resources").isBoolean()){
                    throw new IllegalArgumentException("wait_for_resources requires a build or place action and a boolean");
                }
                step.waitForResources = entry.getBool("wait_for_resources", false);
            }
            if(entry.has("mine_while_waiting")){
                step.mineWhileWaiting = Vars.content.item(entry.getString("mine_while_waiting", ""));
                if(!step.building() || step.mineWhileWaiting == null){
                    throw new IllegalArgumentException("mine_while_waiting requires a build or place action and a known item");
                }
            }
            if(entry.has("approach")){
                Jval target = entry.get("approach");
                if((!step.building() && !step.action.equals("clear")) || !target.isObject()){
                    throw new IllegalArgumentException("approach requires a build or place action and a target table");
                }
                step.approach = true;
                step.approachX = (float)number(target.get("x"), 0, Vars.world.width() - 1, "approach.x");
                step.approachY = (float)number(target.get("y"), 0, Vars.world.height() - 1, "approach.y");
                step.approachRadius = target.has("radius") ? (float)number(target.get("radius"), .25, 8, "approach.radius") : .75f;
            }
            if(entry.has("when")) step.readConditions(entry.get("when"));
            for(String required : step.after){
                if(required.equals(step.id) || !ids.contains(required)){
                    throw new IllegalArgumentException(step.id + ": after requires an earlier step: " + required);
                }
            }
            switch(step.action){
                case "clear":{
                    Jval sites = entry.get("sites");
                    if(sites == null || !sites.isArray() || sites.asArray().isEmpty()){
                        throw new IllegalArgumentException("clear requires a nonempty sites list");
                    }
                    Set<Integer> positions = new HashSet<>();
                    for(Jval site : sites.asArray()){
                        if(!site.isArray() || site.asArray().size != 3) throw new IllegalArgumentException("Expected [x, y, block]");
                        int x = integer(site.asArray().get(0), -1, 0, Vars.world.width() - 1, "x");
                        int y = integer(site.asArray().get(1), -1, 0, Vars.world.height() - 1, "y");
                        Block expected = Vars.content.block(site.asArray().get(2).asString());
                        if(expected == null || expected == Blocks.air || !positions.add(arc.math.geom.Point2.pack(x, y))){
                            throw new IllegalArgumentException("Invalid or duplicate clear site at " + x + "," + y);
                        }
                        step.clearSites.add(new BuildingCondition(x, y, expected, -1));
                    }
                    break;
                }
                case "move":
                    step.x = (float)number(entry.get("x"), 0, Vars.world.width() - 1, "x");
                    step.y = (float)number(entry.get("y"), 0, Vars.world.height() - 1, "y");
                    step.radius = entry.has("radius") ? (float)number(entry.get("radius"), .25, 8, "radius") : .75f;
                    break;
                case "build":{
                    step.x = tileX(entry);
                    step.y = tileY(entry);
                    int turns = integer(entry.get("turns"), 0, 0, 3, "turns");
                    String encoded = entry.getString("schematic", "");
                    if(encoded.isEmpty()) throw new IllegalArgumentException("A build step requires a Base64 schematic");
                    Schematic schematic = Schematics.readBase64(encoded);
                    if(schematic.tiles.isEmpty()) throw new IllegalArgumentException("Schematic has no tiles");
                    if(turns != 0) schematic = Schematics.rotate(schematic, turns);
                    step.schematic = schematic;
                    break;
                }
                case "place":{
                    Block block = block(entry);
                    step.rotation = integer(entry.get("rotation"), 0, 0, 3, "rotation");
                    step.x = tileX(entry);
                    step.y = tileY(entry);
                    step.placement = block;
                    break;
                }
                case "rally":{
                    step.x = tileX(entry);
                    step.y = tileY(entry);
                    Jval target = entry.get("target");
                    if(target == null || !target.isObject()) throw new IllegalArgumentException("rally requires a target table");
                    step.rallyTarget = new Vec2(
                        (float)number(target.get("x"), 0, Vars.world.width() - 1, "target.x") * Vars.tilesize,
                        (float)number(target.get("y"), 0, Vars.world.height() - 1, "target.y") * Vars.tilesize);
                    break;
                }
                case "wait":
                    step.ticks = integer(entry.get("ticks"), -1, 0, 216000, "ticks");
                    break;
                case "await":
                    if(!step.hasConditions()){
                        throw new IllegalArgumentException("An await step requires at least one condition");
                    }
                    break;
                case "script":
                    if(!entry.has("program")) throw new IllegalArgumentException("A script action requires a program");
                    step.program = new RouteProgram(entry.get("program"));
                    break;
                default:
                    throw new IllegalArgumentException("Unknown control action: " + step.action);
            }
            steps.add(step);
        }
        for(int index = 0; index < steps.size(); index++){
            String next = steps.get(index).next;
            if(!next.isEmpty()) nextIndex(steps, index, next);
        }
        return steps;
    }

    static int nextIndex(List<ControlStep> steps, int index, String target){
        if(target.isEmpty()) return index + 1;
        for(int next = index + 1; next < steps.size(); next++){
            if(steps.get(next).id.equals(target)) return next;
        }
        throw new IllegalArgumentException(steps.get(index).id + ": next requires a later step: " + target);
    }

    boolean building(){
        return action.equals("build") || action.equals("place");
    }

    void commandRally(Player player){
        Building build = Vars.world.build((int)x, (int)y);
        if(!(build instanceof UnitBlock.UnitBuild) || build.tileX() != x || build.tileY() != y ||
            build.team != player.team() || !build.isCommandable()){
            throw new IllegalArgumentException(id + ": rally requires an allied unit production building at " + (int)x + "," + (int)y);
        }
        Call.commandBuilding(player, new int[]{build.pos()}, rallyTarget.cpy());
    }

    boolean hasConditions(){
        return !stock.isEmpty() || !buildings.isEmpty() || !after.isEmpty() || conditionProgram != null;
    }

    Seq<BuildPlan> plans(){
        if(action.equals("clear")){
            Seq<BuildPlan> plans = new Seq<>();
            for(BuildingCondition site : clearSites){
                BuildPlan plan = new BuildPlan(site.x, site.y);
                plan.block = site.block;
                plans.add(plan);
            }
            return plans;
        }
        if(schematic != null){
            Seq<BuildPlan> plans = Vars.schematics.toPlans(schematic, (int)x, (int)y);
            if(plans.size != schematic.tiles.size) throw new IllegalStateException(id + ": schematic contains unavailable blocks");
            return plans;
        }
        if(placement == Blocks.air || !placement.isVisible() || !placement.unlockedNow()){
            throw new IllegalStateException(id + ": block unavailable for construction: " + placement.name);
        }
        return Seq.with(new BuildPlan((int)x, (int)y, rotation, placement));
    }

    private void readConditions(Jval when){
        if(!when.isObject()) throw new IllegalArgumentException("when must be an object");
        for(arc.struct.ObjectMap.Entry<String, Jval> condition : when.asObject()){
            switch(condition.key){
                case "core":
                    if(!condition.value.isObject()) throw new IllegalArgumentException("when.core must be an item map");
                    for(arc.struct.ObjectMap.Entry<String, Jval> required : condition.value.asObject()){
                        Item item = Vars.content.item(required.key);
                        if(item == null) throw new IllegalArgumentException("Unknown item: " + required.key);
                        stock.put(item, integer(required.value, -1, 1, Integer.MAX_VALUE, required.key));
                    }
                    break;
                case "buildings":
                    if(!condition.value.isArray()) throw new IllegalArgumentException("when.buildings must be an array");
                    for(Jval entry : condition.value.asArray()){
                        if(!entry.isObject()) throw new IllegalArgumentException("Each building condition must be an object");
                        for(arc.struct.ObjectMap.Entry<String, Jval> field : entry.asObject()){
                            if(!field.key.equals("x") && !field.key.equals("y") &&
                                !field.key.equals("block") && !field.key.equals("rotation")){
                                throw new IllegalArgumentException("Unknown building condition field: " + field.key);
                            }
                        }
                        int rotation = entry.has("rotation") ? integer(entry.get("rotation"), -1, 0, 3, "rotation") : -1;
                        buildings.add(new BuildingCondition(tileX(entry), tileY(entry), block(entry), rotation));
                    }
                    break;
                case "after":
                    if(!condition.value.isArray()) throw new IllegalArgumentException("when.after must be an array");
                    for(Jval entry : condition.value.asArray()){
                        if(!entry.isString()) throw new IllegalArgumentException("when.after requires step IDs");
                        after.add(entry.asString());
                    }
                    break;
                case "program":
                    conditionProgram = new RouteProgram(condition.value);
                    break;
                default:
                    throw new IllegalArgumentException("Unknown when condition: " + condition.key);
            }
        }
    }

    String unmetCondition(Unit unit, Map<String, String> results){
        for(String required : after){
            if(!"completed".equals(results.get(required))) return "Need completed step " + required;
        }
        String shortage = BuildBudget.shortage(unit, stock);
        if(shortage != null) return shortage;
        for(BuildingCondition condition : buildings){
            if(!matchesBuilding(unit, condition.x, condition.y, condition.block, condition.rotation)){
                return "Need " + condition.block.name + " at " + condition.x + "," + condition.y +
                (condition.rotation < 0 ? "" : " rotation " + condition.rotation);
            }
        }
        if(conditionProgram != null && !RouteProgram.isTrue(conditionProgram.evaluate(unit, results))) return "Script condition is false";
        return null;
    }

    static boolean matchesBuilding(Unit unit, int x, int y, Block block, int rotation){
        Tile tile = Vars.world.tile(x, y);
        if(block == Blocks.air) return tile != null && tile.block() == Blocks.air;
        return tile != null && tile.build != null && tile.build.tile == tile && tile.team() == unit.team &&
            tile.block() == block && (rotation < 0 || tile.build.rotation == rotation);
    }

    private static Block block(Jval value){
        String name = value.getString("block", "");
        Block block = Vars.content.block(name);
        if(block == null) throw new IllegalArgumentException("Unknown block: " + name);
        return block;
    }

    private static int tileX(Jval value){
        return integer(value.get("x"), -1, 0, Vars.world.width() - 1, "x");
    }

    private static int tileY(Jval value){
        return integer(value.get("y"), -1, 0, Vars.world.height() - 1, "y");
    }

    private static double number(Jval value, double min, double max, String name){
        double number = value != null && value.isNumber() ? value.asDouble() : Double.NaN;
        if(!Double.isFinite(number) || number < min || number > max){
            throw new IllegalArgumentException(name + " must be a number between " + min + " and " + max);
        }
        return number;
    }

    private static int integer(Jval value, int defaultValue, int min, int max, String name){
        if(value == null && defaultValue >= min) return defaultValue;
        double number = number(value, min, max, name);
        if(number != (int)number) throw new IllegalArgumentException(name + " must be an integer");
        return (int)number;
    }

    private static final class BuildingCondition{
        final int x, y, rotation;
        final Block block;

        BuildingCondition(int x, int y, Block block, int rotation){
            this.x = x;
            this.y = y;
            this.block = block;
            this.rotation = rotation;
        }

    }
}
