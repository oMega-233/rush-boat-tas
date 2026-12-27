package worldobserver;

import arc.Core;
import arc.files.Fi;
import arc.math.geom.Point2;
import arc.mock.MockApplication;
import arc.mock.MockAudio;
import arc.mock.MockFiles;
import arc.mock.MockGraphics;
import arc.mock.MockSettings;
import arc.struct.Seq;
import arc.struct.StringMap;
import arc.util.serialization.Jval;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.entities.units.BuildPlan;
import mindustry.game.Schematic;
import mindustry.game.Schematics;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Unit;
import mindustry.io.SaveIO;
import mindustry.net.Net;
import mindustry.type.Item;
import mindustry.world.Block;
import mindustry.world.Build;
import mindustry.world.Tile;
import mindustry.world.blocks.storage.CoreBlock;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.zip.InflaterInputStream;

/** Offline TAS authoring entry point. The loaded world is disposable and never advanced or saved. */
public final class TasAuthor{
    private final Unit builder;
    private final Building core;
    private final Jval world;

    public static void main(String[] args) throws Exception{
        Jval request = Jval.read(new String(Files.readAllBytes(Paths.get(args[1])), java.nio.charset.StandardCharsets.UTF_8));
        Core.app = new MockApplication();
        Core.files = new MockFiles();
        Core.settings = new MockSettings();
        Core.graphics = new MockGraphics();
        Core.audio = new MockAudio();
        Vars.headless = true;
        Vars.loadLocales = false;
        Core.settings.setDataDirectory(new Fi(args[0]));
        Vars.net = new Net(null);
        Vars.init();
        Vars.content.createBaseContent();
        Vars.content.init();
        Vars.logic = new mindustry.core.Logic();
        Vars.schematics = new Schematics();
        try(InputStream input = new InflaterInputStream(Files.newInputStream(Paths.get(request.getString("save"))))){
            SaveIO.load(input, Vars.world.context);
        }
        Vars.state.teams.updateTeamStats();
        TasAuthor author = new TasAuthor(request.get("spawn"));
        Jval response = request.has("stages") ? author.draft(request.get("stages")) : author.survey(request);
        Files.write(Paths.get(args[2]), response.toString(Jval.Jformat.plain).getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private TasAuthor(Jval spawn){
        int x = coord(spawn, 0), y = coord(spawn, 1);
        core = Vars.world.build(x, y);
        if(core == null || core.tileX() != x || core.tileY() != y || !(core.block instanceof CoreBlock) || core.team == Team.derelict){
            throw new IllegalArgumentException("Spawn " + x + "," + y + " must be the anchor of a team core");
        }
        builder = ((CoreBlock)core.block).unitType.create(core.team);
        builder.set(core);
        Jval stock = Jval.newObject();
        core.items.each((item, count) -> stock.put(item.name, count));
        world = Jval.newObject().put("map", Vars.state.map.name()).put("width", Vars.world.width()).put("height", Vars.world.height())
            .put("team", core.team.id).put("unit", builder.type.name).put("range", builder.type.buildRange / Vars.tilesize)
            .put("pvp", Vars.state.rules.pvp).put("pvp_auto_pause", Vars.state.rules.pvpAutoPause)
            .put("infinite_resources", Vars.state.rules.infiniteResources || core.team.rules().infiniteResources)
            .put("stock", stock);
    }

    private Jval survey(Jval request){
        Jval at = request.has("at") ? request.get("at") : request.get("spawn");
        int cx = coord(at, 0), cy = coord(at, 1), radius = request.getInt("radius", 12);
        if(Vars.world.tile(cx, cy) == null) throw new IllegalArgumentException("Survey center is outside the map");
        String resource = request.getString("ore", "");
        if(!resource.isEmpty() && Vars.content.item(resource) == null) throw new IllegalArgumentException("Unknown ore item " + resource);
        Jval rows = Jval.newArray(), buildings = Jval.newArray();
        for(int y = Math.max(cy - radius, 0); y <= Math.min(cy + radius, Vars.world.height() - 1); y++){
            int end = Math.min(cx + radius, Vars.world.width() - 1), start = Math.max(cx - radius, 0);
            String previous = "";
            for(int x = start; x <= end + 1; x++){
                Tile tile = x > end ? null : Vars.world.tile(x, y);
                if(tile != null && tile.build != null && tile.build.tile == tile && resource.isEmpty()){
                    buildings.add(Jval.newArray().add(x).add(y).add(tile.block().name).add(tile.team().id).add(tile.build.rotation));
                }
                String label = terrain(tile, resource);
                if(!label.equals(previous)){
                    if(!previous.isEmpty()) rows.add(Jval.newArray().add(y).add(start).add(x - 1).add(previous));
                    start = x;
                    previous = label;
                }
            }
        }
        return world.put("terrain", rows).put("buildings", buildings);
    }

    private static String terrain(Tile tile, String resource){
        if(tile == null) return "";
        Item ore = tile.drop();
        if(!resource.isEmpty()) return ore != null && ore.name.equals(resource) ? ore.name : "";
        if(tile.build == null && tile.block() != Blocks.air) return tile.block().name;
        if(ore != null) return ore.name;
        if(tile.floor().isLiquid || !tile.floor().placeableOn) return tile.floor().name;
        return "";
    }

    private Jval draft(Jval stages){
        Jval steps = Jval.newArray(), quotes = Jval.newArray();
        Jval stock = Jval.read(world.get("stock").toString(Jval.Jformat.plain));
        float previousX = builder.x, previousY = builder.y;
        double nominal = 0;
        for(Jval stage : stages.asArray()){
            String id = stage.getString("id");
            try{
                Jval build = blueprint(stage);
                ControlStep action = ControlStep.parse(Jval.newArray().add(build).toString(Jval.Jformat.plain)).get(0);
                Seq<BuildPlan> plans = action.plans();
                Seq<BuildPlan> newPlans = plans.select(plan -> !BuildBudget.built(builder, plan));
                validatePlans(newPlans);
                int[] stand = stand(stage.get("stand"), newPlans, action, previousX, previousY);
                float x = stand[0] * Vars.tilesize, y = stand[1] * Vars.tilesize;
                BuildBudget budget = BuildBudget.quote(builder, plans, x, y, java.util.Collections.emptyMap());
                Jval materials = Jval.newObject(), shortfall = Jval.newObject();
                budget.materials.forEach((item, cost) -> materials.put(item.name, cost));
                java.util.Map<Item, Integer> need = new java.util.LinkedHashMap<>(budget.newSiteMaterials);
                if(stage.has("when")){
                    Jval conditions = stage.get("when");
                    if(conditions.has("core")){
                        for(arc.struct.ObjectMap.Entry<String, Jval> item : conditions.get("core").asObject()){
                            Item content = Vars.content.item(item.key);
                            if(content == null) throw new IllegalArgumentException("Unknown item " + item.key);
                            need.merge(content, item.value.asInt(), Math::max);
                        }
                    }
                    build.put("when", conditions);
                }
                need.forEach((item, cost) -> {
                    int deficit = cost - stock.getInt(item.name, 0);
                    if(deficit > 0) shortfall.put(item.name, deficit);
                });
                budget.materials.forEach((item, cost) -> stock.put(item.name, stock.getInt(item.name, 0) - cost));
                double move = BuildBudget.travelTicks(builder, previousX, previousY, x, y, .75f);
                boolean combined = stage.getBool("build_on_approach", true);
                quotes.add(Jval.newObject().put("id", id).put("stand", Jval.newArray().add(stand[0]).add(stand[1]))
                    .put("positions", budget.positions).put("move_ticks", move).put("build_ticks", budget.buildTicks)
                    .put("materials", materials).put("no_income_shortfall", shortfall).put("build_on_approach", combined));
                nominal += combined ? Math.max(move, budget.buildTicks) : move + budget.buildTicks;
                if(combined){
                    build.put("approach", Jval.newObject().put("x", stand[0]).put("y", stand[1]));
                }else{
                    steps.add(Jval.newObject().put("id", id + "-move").put("action", "move").put("x", stand[0]).put("y", stand[1]));
                }
                steps.add(build);
                newPlans.each(plan -> plan.tile().setBlock(plan.block, builder.team, plan.rotation));
                Vars.state.teams.updateTeamStats();
                previousX = x;
                previousY = y;
            }catch(RuntimeException error){
                throw new IllegalArgumentException(id + ": " + error.getMessage(), error);
            }
        }
        return world.put("estimated_remaining_stock", stock).put("steps", steps).put("stages", quotes).put("nominal_ticks", nominal);
    }

    private static Jval blueprint(Jval stage){
        Jval result = Jval.newObject().put("id", stage.getString("id")).put("action", "build")
            .put("wait_for_resources", stage.getBool("wait_for_resources", false));
        if(stage.has("mine_while_waiting")) result.put("mine_while_waiting", stage.get("mine_while_waiting"));
        for(String key : Arrays.asList("guard_timeout_ticks", "timeout_ticks")){
            if(stage.has(key)) result.put(key, stage.get(key));
        }
        if(stage.has("schematic")){
            Jval center = stage.get("center");
            return result.put("schematic", stage.get("schematic")).put("x", coord(center, 0)).put("y", coord(center, 1))
                .put("turns", stage.getInt("turns", 0));
        }
        Seq<Schematic.Stile> tiles = new Seq<>();
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, maxX = 0, maxY = 0;
        for(Jval entry : stage.get("blocks").asArray()){
            Jval.JsonArray data = entry.asArray();
            Block block = Vars.content.block(data.get(0).asString());
            if(block == null || block == Blocks.air) throw new IllegalArgumentException("Unknown block " + data.get(0).asString());
            int x = data.get(1).asInt(), y = data.get(2).asInt();
            if(Vars.world.tile(x, y) == null) throw new IllegalArgumentException(block.name + " outside map at " + x + "," + y);
            int rotation = data.size >= 4 ? data.get(3).asInt() : 0;
            Object config = null;
            if(data.size == 5){
                Jval value = data.get(4);
                if(value.isArray()){
                    int targetX = coord(value, 0), targetY = coord(value, 1);
                    if(!block.configurations.containsKey(Point2.class)){
                        throw new IllegalArgumentException(block.name + " does not accept link configurations");
                    }
                    if(Vars.world.tile(targetX, targetY) == null){
                        throw new IllegalArgumentException("Link target outside map at " + targetX + "," + targetY);
                    }
                    config = new Point2(targetX - x, targetY - y);
                }else{
                    Item item = Vars.content.item(value.asString());
                    if(item == null || !block.configurations.containsKey(Item.class)){
                        throw new IllegalArgumentException(block.name + " does not accept item config " + value.asString());
                    }
                    config = item;
                }
            }
            tiles.add(new Schematic.Stile(block, x, y, config, (byte)rotation));
            int low = -(block.size - 1) / 2, high = block.size / 2;
            minX = Math.min(minX, x + low);
            minY = Math.min(minY, y + low);
            maxX = Math.max(maxX, x + high);
            maxY = Math.max(maxY, y + high);
        }
        final int left = minX, bottom = minY;
        tiles.each(tile -> { tile.x -= left; tile.y -= bottom; });
        int width = maxX - minX + 1, height = maxY - minY + 1;
        Schematic schematic = new Schematic(tiles, StringMap.of("name", stage.getString("id")), width, height);
        return result.put("x", minX + width / 2).put("y", minY + height / 2)
            .put("schematic", Vars.schematics.writeBase64(schematic));
    }

    private void validatePlans(Seq<BuildPlan> plans){
        Set<Long> footprint = new HashSet<>();
        for(BuildPlan plan : plans){
            if(!Build.validPlaceIgnoreUnits(plan.block, builder.team, plan.x, plan.y, plan.rotation, true, true)){
                Tile tile = plan.tile();
                throw new IllegalArgumentException("Cannot place " + plan.block.name + " at " + plan.x + "," + plan.y +
                    (tile == null ? " outside the map" : " on " + tile.floor().name + " (" + tile.block().name + ")"));
            }
            int size = plan.block.size, offset = -(size - 1) / 2;
            for(int dx = offset; dx < offset + size; dx++){
                for(int dy = offset; dy < offset + size; dy++){
                    long key = ((long)(plan.x + dx) << 32) | ((plan.y + dy) & 0xffffffffL);
                    if(!footprint.add(key)){
                        throw new IllegalArgumentException("Overlapping plans near " + plan.x + "," + plan.y);
                    }
                }
            }
        }
    }

    private int[] stand(Jval requested, Seq<BuildPlan> plans, ControlStep action, float previousX, float previousY){
        if(requested != null){
            int x = coord(requested, 0), y = coord(requested, 1);
            if(Vars.world.tile(x, y) == null) throw new IllegalArgumentException("Stand tile is outside the map");
            checkRange(plans, x, y);
            return new int[]{x, y};
        }
        int previousTileX = Math.round(previousX / Vars.tilesize), previousTileY = Math.round(previousY / Vars.tilesize);
        if(plans.isEmpty()) return new int[]{previousTileX, previousTileY};
        if(!builder.type.flying){
            throw new IllegalArgumentException("Specify stand for a ground builder");
        }
        if(Vars.state.rules.infiniteResources) return new int[]{(int)action.x, (int)action.y};
        int reach = (int)builder.type.buildRange / Vars.tilesize;
        BuildPlan first = plans.first();
        int left = Math.max(0, first.x - reach), right = Math.min(Vars.world.width() - 1, first.x + reach);
        int bottom = Math.max(0, first.y - reach), top = Math.min(Vars.world.height() - 1, first.y + reach);
        for(BuildPlan plan : plans){
            left = Math.max(left, plan.x - reach);
            right = Math.min(right, plan.x + reach);
            bottom = Math.max(bottom, plan.y - reach);
            top = Math.min(top, plan.y + reach);
        }
        int[] best = null;
        double distance = Double.POSITIVE_INFINITY;
        for(int y = bottom; y <= top; y++){
            for(int x = left; x <= right; x++){
                double delta = Math.hypot(x - previousTileX, y - previousTileY);
                if(delta < distance && outsideRange(plans, x, y) == 0){
                    best = new int[]{x, y};
                    distance = delta;
                }
            }
        }
        if(best == null) throw new IllegalArgumentException("No single waypoint reaches all new plans. Divide the stage into smaller groups.");
        return best;
    }

    private void checkRange(Seq<BuildPlan> plans, int x, int y){
        if(Vars.state.rules.infiniteResources) return;
        int outside = outsideRange(plans, x, y);
        if(outside > 0) throw new IllegalArgumentException(outside + " plan(s) out of range from " + x + "," + y);
    }

    private int outsideRange(Seq<BuildPlan> plans, int x, int y){
        float range = builder.type.buildRange - .75f * Vars.tilesize;
        return plans.count(plan -> !BuildBudget.inRange(plan, x * Vars.tilesize, y * Vars.tilesize, range));
    }

    private static int coord(Jval point, int axis){
        return point.asArray().get(axis).asInt();
    }
}
