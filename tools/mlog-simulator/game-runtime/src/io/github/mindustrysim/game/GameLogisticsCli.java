package io.github.mindustrysim.game;

import arc.Core;
import arc.files.Fi;
import arc.math.Mathf;
import arc.math.geom.Point2;
import arc.mock.*;
import arc.util.*;
import arc.util.serialization.*;
import mindustry.Vars;
import mindustry.content.*;
import mindustry.core.*;
import mindustry.game.Team;
import mindustry.gen.*;
import mindustry.net.Net;
import mindustry.type.Item;
import mindustry.world.*;
import mindustry.world.blocks.production.Drill;
import mindustry.world.blocks.production.GenericCrafter;
import mindustry.world.consumers.ConsumeItems;
import java.nio.file.*;
import java.io.StringWriter;
import java.io.BufferedWriter;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPOutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.*;

/** Executes official game classes. Fixtures provide terrain, power and external receivers;
 * no transport, consumption or production update is reimplemented here. */
public final class GameLogisticsCli {
    private static final Map<Building, String> ids = new IdentityHashMap<>();
    private static final int anchorX = 64, anchorY = 40;
    private static final HeadlessLogic logic = new HeadlessLogic();
    private static Item ore = Items.coal;
    private static boolean continuousDomeSupply;
    private static boolean productionReference;
    private static boolean factoryReference;
    private static boolean reloadFromSave;
    private static boolean liquidFlowDiagnostics;
    private static boolean adaptiveWindows;
    private static final BufferedReader decisions = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
    private static JsonValue inventorySettings;
    private static JsonValue inputRates;
    private static GameItemInputs meteredInputs;
    private static final List<String> outputPorts = new ArrayList<>();
    private static final List<Building> domes = new ArrayList<>();
    private static final List<Building> referenceDrills = new ArrayList<>();
    private static final List<ObservedCrafter> referenceFactories = new ArrayList<>();
    private static final class HeadlessLogic extends Logic {
        void frame() { updateEntities(); }
    }
    /** Read-only statistics: primitive fields avoid per-frame hashing/boxing. */
    private static final class ObservedDrill extends Drill.DrillBuild {
        long observedProduced;
        double observedWater;
        double[] observedLevels;
        ObservedDrill(Drill block) { block.super(); }
        @Override public void updateConsumption() {
            float before = liquids.get(Liquids.water);
            if (observedLevels != null) {
                observedLevels[1] += before;
                observedLevels[2] = Math.min(observedLevels[2], before);
            }
            super.updateConsumption();
            observedWater += before - liquids.get(Liquids.water);
        }
        @Override public void produced(Item item, int amount) {
            observedProduced += amount; super.produced(item, amount);
        }
    }

    /** Count real output callbacks; crafting and routing remain game methods. */
    private static final class ObservedCrafter extends GenericCrafter.GenericCrafterBuild {
        final long[] observedProduced = new long[Vars.content.items().size];
        long observedCrafts;
        ObservedCrafter(GenericCrafter block) { block.super(); }
        @Override public void offload(Item item) {
            observedProduced[item.id]++;
            super.offload(item);
        }
        @Override public void craft() {
            super.craft();
            observedCrafts++;
        }
    }

    /** External accepting destination; count only transfers from the declared port. */
    private static final class OutputReceiver extends mindustry.world.blocks.sandbox.ItemVoid.ItemVoidBuild {
        Building port;
        long delivered;
        final long[] deliveredItems = new long[Vars.content.items().size];
        OutputReceiver(mindustry.world.blocks.sandbox.ItemVoid block) { block.super(); }
        @Override public boolean acceptItem(Building source, Item item) {
            return (port == null || source == port) && super.acceptItem(source, item);
        }
        @Override public void handleItem(Building source, Item item) {
            if (item == ore) delivered++;
            deliveredItems[item.id]++;
            super.handleItem(source, item);
        }
    }

    private static final class ObservedLiquidBridge extends mindustry.world.blocks.liquid.LiquidBridge.LiquidBridgeBuild {
        double transported, dumped;
        ObservedLiquidBridge(mindustry.world.blocks.liquid.LiquidBridge block) { block.super(); }
        @Override public void updateTransport(Building other) {
            float before=other.liquids.get(Liquids.water);
            super.updateTransport(other);
            transported+=other.liquids.get(Liquids.water)-before;
        }
        @Override public void doDump() {
            float before=liquids.get(Liquids.water);
            super.doDump();
            dumped+=before-liquids.get(Liquids.water);
        }
    }

    public static void main(String[] args) throws Exception {
        if (args[0].equals("--check-power")) {
            initialize(args[2]);
            ore = Items.coal;
            JsonValue blueprint = new JsonReader().parse(Files.readString(Path.of(args[1])));
            resetWorld(blueprint);
            List<JsonValue> tiles = new ArrayList<>();
            for (JsonValue tile : blueprint.get("tiles")) tiles.add(tile);
            Map<String, Building> buildings = place(tiles);
            System.out.println(json(savedPower(blueprint, buildings)));
            System.exit(0);
        }
        if (args[0].equals("--describe")) {
            initialize(args[1]);
            Map<String, Object> blocks = map(), items = map();
            for (Block block : Vars.content.blocks()) {
                Map<String, Object> fields = map("size", block.size, "canOverdrive", block.canOverdrive, "rotate", block.rotate);
                for (String name : new String[]{"range", "speedBoost", "drillTime", "hardnessDrillMultiplier", "liquidBoostIntensity",
                        "transportTime", "speed", "displayedSpeed", "bufferCapacity", "capacity", "pumpAmount", "reload", "itemsPerSecond"}) {
                    try { Object value = block.getClass().getField(name).get(block);
                        if (value instanceof Number) fields.put(name, value);
                    } catch (NoSuchFieldException ignored) { }
                }
                fields.put("itemCapacity", block.itemCapacity);
                fields.put("instantTransfer", block.instantTransfer);
                Map<String, Object> requirements = map();
                for (var stack : block.requirements) requirements.put(stack.item.name, stack.amount);
                fields.put("requirements", requirements);
                if (block instanceof GenericCrafter factory) {
                    fields.put("craftTime", factory.craftTime);
                    Map<String, Object> inputs = map(), outputs = map();
                    for (var consumer : block.consumers) if (consumer instanceof ConsumeItems c)
                        for (var stack : c.items) inputs.put(stack.item.name, stack.amount);
                    if (factory.outputItems != null) for (var stack : factory.outputItems)
                        outputs.put(stack.item.name, stack.amount);
                    fields.put("inputItems", inputs); fields.put("outputItems", outputs);
                }
                blocks.put(block.name, fields);
            }
            for (Item item : Vars.content.items()) items.put(item.name, map("id", item.id, "hardness", item.hardness));
            System.out.println(json(map("gameVersion", Version.buildString(), "tileSize", Vars.tilesize, "blocks", blocks, "items", items)));
            System.exit(0);
        }
        initialize(args[3]);
        ore = Items.coal;
        continuousDomeSupply = false;
        productionReference = false;
        factoryReference = false;
        reloadFromSave = false;
        liquidFlowDiagnostics = false;
        adaptiveWindows = false;
        inventorySettings = null;
        inputRates = null;
        outputPorts.clear();
        if (args.length > 6) {
            JsonValue inputs = new JsonReader().parse(Files.readString(Path.of(args[6])));
            ore = Vars.content.item(inputs.getString("ore", "coal"));
            if (ore == null) throw new IllegalArgumentException("Unknown mining ore");
            continuousDomeSupply = inputs.getBoolean("continuous_dome_supply", false);
            productionReference = inputs.getBoolean("production_reference", false);
            factoryReference = inputs.getBoolean("factory_reference", false);
            reloadFromSave = inputs.getBoolean("reload_from_save", false);
            liquidFlowDiagnostics = inputs.getBoolean("liquid_flow_diagnostics", false);
            adaptiveWindows = inputs.getBoolean("adaptive_windows", false);
            inventorySettings = inputs.get("inventory_sampling");
            inputRates = inputs.get("input_rates");
            JsonValue ports = inputs.get("output_ports");
            if (ports != null) for (JsonValue port : ports) outputPorts.add(port.asString());
        }
        if (liquidFlowDiagnostics) for (Block block : Vars.content.blocks())
            if (block instanceof mindustry.world.blocks.liquid.LiquidBridge bridge)
                block.buildType=() -> new ObservedLiquidBridge(bridge);
        JsonValue input = new JsonReader().parse(Files.readString(Path.of(args[0])));
        List<Object> reports = new ArrayList<>();
        String[] seeds = args.length > 4 ? args[4].split(",") : new String[]{"-"};
        List<JsonValue> cases = new ArrayList<>();
        if (input.has("cases")) for (JsonValue entry : input.get("cases")) cases.add(entry);
        else cases.add(input);
        for (JsonValue entry : cases) for (String seed : seeds) {
            JsonValue blueprint = input.has("cases") ? entry.get("blueprint") : entry;
            resetWorld(blueprint);
            Map<String, Object> report = run(blueprint, Integer.parseInt(args[1]), Integer.parseInt(args[2]), seed,
                args.length > 5 ? Integer.parseInt(args[5]) : 0, Path.of(args[3]),
                input.has("cases") ? entry.getString("id") : null);
            reports.add(report);
        }
        Object result = reports.size() == 1 && !input.has("cases") ? reports.get(0)
            : map("engine", "official-game-classes", "gameVersion", Version.buildString(), "scenarios", reports);
        StringWriter text = new StringWriter();
        JsonWriter writer = new JsonWriter(text); writer.setOutputType(JsonWriter.OutputType.json);
        write(writer, result); writer.close(); System.out.println(text);
        System.exit(0);
    }

    /** Independent certificate check using real config handlers and graph traversal.
     * There is no external supply edge in this world. */
    private static Map<String, Object> savedPower(JsonValue blueprint, Map<String, Building> buildings) {
        for (Building b : buildings.values()) if (b.power != null) b.power.links.clear();
        for (JsonValue tile : blueprint.get("tiles")) {
            Building b = buildings.get(tile.getString("id"));
            JsonValue config = tile.get("config");
            if (config != null && config.getString("kind", "null").equals("point-array") &&
                    b.block instanceof mindustry.world.blocks.power.PowerNode) {
                List<Point2> points = new ArrayList<>();
                for (JsonValue p : config.get("value")) points.add(new Point2(p.getInt("x"), p.getInt("y")));
                b.configureAny(points.toArray(new Point2[0]));
            }
        }
        Building root = buildings.values().stream().filter(b -> b.power != null).findFirst().orElseThrow();
        root.power.graph.reflow(root);
        List<String> disconnected = new ArrayList<>(), rejected = new ArrayList<>();
        Map<String, Object> nodeLinks = map();
        int maximum = 0;
        for (Building b : buildings.values()) if (b.power != null) {
            if (b.power.graph != root.power.graph) disconnected.add(ids.get(b));
            if (b.block instanceof mindustry.world.blocks.power.PowerNode) {
                List<String> links = new ArrayList<>();
                for (int i = 0; i < b.power.links.size; i++) links.add(ids.get(Vars.world.build(b.power.links.get(i))));
                nodeLinks.put(ids.get(b), links);
                maximum = Math.max(maximum, links.size());
            }
        }
        for (JsonValue tile : blueprint.get("tiles")) {
            Building b = buildings.get(tile.getString("id"));
            JsonValue config = tile.get("config");
            if (config == null || !config.getString("kind", "null").equals("point-array")) continue;
            for (JsonValue p : config.get("value")) {
                Building target = Vars.world.build(b.tileX()+p.getInt("x"), b.tileY()+p.getInt("y"));
                if (target == null || b.power == null || !b.power.links.contains(target.pos())) rejected.add(ids.get(b));
            }
        }
        return map("engine", "official-game-classes", "gameVersion", Version.buildString(),
            "passed", disconnected.isEmpty() && rejected.isEmpty(), "disconnected", disconnected,
            "rejectedSavedLinks", rejected, "nodeLinks", nodeLinks, "maxNodeConnections", maximum,
            "scope", "saved links and proximity only; no external fixture edges");
    }

    private static Map<String, Object> run(JsonValue blueprint, int warmup, int measure, String seed,
            int traceFrames, Path dataDirectory, String caseId) throws Exception {
        long started = System.nanoTime();
        List<JsonValue> tiles = new ArrayList<>(); for (JsonValue t : blueprint.get("tiles")) tiles.add(t);
        if (!seed.equals("-")) Collections.shuffle(tiles, new Random(Long.parseLong(seed)));
        // Match the game's random constructor state in actual/reference worlds.
        // In particular OverdriveBuild starts charge at Mathf.random(reload).
        long randomSeed = seed.equals("-") ? 0L : Long.parseLong(seed);
        Mathf.rand.setSeed(randomSeed);
        Map<String, Building> buildings = place(tiles);
        if (reloadFromSave) {
            ByteArrayOutputStream saved = new ByteArrayOutputStream();
            mindustry.io.SaveIO.write(saved, new mindustry.io.SaveOptions());
            ids.clear();
            Mathf.rand.setSeed(randomSeed);
            mindustry.io.SaveIO.load(new java.io.ByteArrayInputStream(saved.toByteArray()), Vars.world.context);
            buildings.clear();
            for (JsonValue tile : tiles) {
                Building building = Vars.world.build(anchorX+tile.getInt("x"), anchorY+tile.getInt("y"));
                buildings.put(tile.getString("id"), building);
                ids.put(building, tile.getString("id"));
            }
        }
        domes.clear();
        meteredInputs = inputRates == null || inputRates.size == 0 ? null : new GameItemInputs(buildings,inputRates);
        if (continuousDomeSupply) for (Building b : buildings.values())
            if (b.block == Blocks.overdriveDome) domes.add(b);
        supplyDomes();
        if (productionReference) for (Building b : buildings.values())
            if (b instanceof Drill.DrillBuild) referenceDrills.add(b);
        if (factoryReference) for (Building b : buildings.values())
            if (b instanceof ObservedCrafter factory) referenceFactories.add(factory);
        List<Building> receivers = new ArrayList<>();
        List<OutputReceiver> portReceivers = new ArrayList<>();
        for (String id : outputPorts) {
            Building port = buildings.get(id);
            if (port == null) throw new IllegalArgumentException("Unknown output port: " + id);
            Tile destination = Vars.world.tile(port.tileX() + arc.math.geom.Geometry.d4x(port.rotation),
                port.tileY() + arc.math.geom.Geometry.d4y(port.rotation));
            if (destination.build != null) throw new IllegalArgumentException("Occupied external output destination: " + id);
            // A declared stack-belt output continues as a stack belt. A void
            // directly beside a side merge would leave the port in MOVE with
            // no stack to receive its crate, changing the intended interface.
            Building terminal = port;
            if (port instanceof mindustry.world.blocks.distribution.StackConveyor.StackConveyorBuild) {
                destination.setBlock(port.block, Team.sharded, port.rotation);
                terminal = destination.build;
                destination = Vars.world.tile(destination.x + arc.math.geom.Geometry.d4x(port.rotation),
                    destination.y + arc.math.geom.Geometry.d4y(port.rotation));
                if (destination.build != null) throw new IllegalArgumentException("Occupied external stack drain: " + id);
            }
            destination.setBlock(Blocks.itemVoid, Team.sharded, 0);
            OutputReceiver receiver = (OutputReceiver)destination.build;
            receiver.port = terminal;
            portReceivers.add(receiver);
        }
        int receiverX = anchorX;
        int receiverY = anchorY + blueprint.getInt("height") + 8;
        List<Building> drivers = buildings.values().stream().filter(b -> b.block == Blocks.massDriver)
            .sorted(Comparator.comparingInt((Building b) -> b.tileX()).thenComparingInt(b -> b.tileY())).toList();
        for (Building b : drivers) {
            Tile tile = Vars.world.tile(receiverX, receiverY);
            tile.setBlock(Blocks.massDriver, Team.sharded, 0);
            receivers.add(tile.build);
            b.configureAny(new Point2(tile.x - b.tileX(), tile.y - b.tileY()));
            if (!b.within(tile.build, ((mindustry.world.blocks.distribution.MassDriver)b.block).range))
                throw new IllegalArgumentException("External receiver out of range");
            receiverX += 4;
        }
        Tile supply = Vars.world.tile(24, 100);
        supply.setBlock(Blocks.powerSource, Team.sharded, 0);
        // Test-only unlimited supply graph; saved blueprint connectivity is a
        // separate certificate. Consumers and PowerGraph still run game code.
        for (Building b : Groups.build) if (b != supply.build && b.power != null) {
            supply.build.power.links.addUnique(b.pos()); b.power.links.addUnique(supply.pos());
        }
        supply.build.power.graph.reflow(supply.build);
        List<Building> order = new ArrayList<>();
        for (Building b : Groups.build) order.add(b);
        Map<String, Object> topology = new LinkedHashMap<>();
        for (Building b : buildings.values()) {
            List<String> neighbors = new ArrayList<>();
            for (Building n : b.proximity) neighbors.add(ids.getOrDefault(n, "external:" + n.pos()));
            topology.put(ids.get(b), neighbors);
        }
        // Failed measurement windows become warmup in the SAME native world.
        // The remainder makes the last possible start equal the requested cap.
        int elapsed = adaptiveWindows ? warmup % measure : warmup;
        for (int tick = 0; tick < elapsed; tick++) step(receivers);
        int attempts = 0;
        while (true) {
            String suffix = adaptiveWindows ? "-at-" + elapsed : "";
            Path tracePath = dataDirectory.resolve("trace-" + seed + suffix + ".jsonl.gz");
            Map<String,Object> report = observeWindow(buildings, receivers, drivers, measure, traceFrames, tracePath);
            report.put("placementSeed", seed.equals("-") ? null : Long.parseLong(seed));
            ((Map<String,Object>)report.get("fixture")).put("randomSeed", randomSeed);
            if (caseId != null) report.put("case", caseId);
            report.put("proximity", topology);
            report.put("updateOrder", order.stream().map(b -> ids.getOrDefault(b, "external:" + b.pos())).toList());
            report.put("warmupObservation", map("adaptive", adaptiveWindows, "budgetTicks", warmup,
                "actualTicks", elapsed, "windowsTested", ++attempts));
            report.put("executionSeconds", (System.nanoTime() - started) / 1e9);
            if (!adaptiveWindows || elapsed == warmup) return report;
            System.out.println(json(map("observation", report)));
            System.out.flush();
            if (!"continue".equals(decisions.readLine())) return report;
            elapsed += measure;
        }
    }

    private static Map<String,Object> observeWindow(Map<String,Building> buildings, List<Building> receivers, List<Building> drivers,
            int measure, int traceFrames, Path tracePath) throws Exception {
        GameInventorySampler inventorySampler = inventorySettings == null ? null : new GameInventorySampler(buildings, inventorySettings);
        if (inventorySampler != null) inventorySampler.capture(0, "start");
        Map<String,Object> warmupItemDeliveries = map();
        long[] warmupCounts = drainCounts();
        for (Item item : Vars.content.items()) if (warmupCounts[item.id] != 0)
            warmupItemDeliveries.put(item.name, warmupCounts[item.id]);
        Map<String,double[]> liquidFlow=new LinkedHashMap<>();
        if (liquidFlowDiagnostics) buildings.forEach((id,b) -> {
            if (b instanceof ObservedLiquidBridge bridge) liquidFlow.put(id,new double[]{0,bridge.transported,bridge.dumped});
            else if (b instanceof mindustry.world.blocks.production.SolidPump.SolidPumpBuild) liquidFlow.put(id,new double[3]);
        });
        BufferedWriter trace = null;
        if (traceFrames > 0) {
            Files.createDirectories(tracePath.getParent());
            trace = new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(tracePath)), StandardCharsets.UTF_8));
        }
        int observedFrames = 0;
        int inventoryFrames = 0;
        List<Object> windows = new ArrayList<>();
        Map<String, Object> liquidFields = new LinkedHashMap<>();
        Map<String, Long> totalProduced = counts(buildings);
        Map<String,long[]> totalInputs = meteredInputs == null ? null : meteredInputs.counts();
        Map<String,Object> warmupInputs = meteredInputs == null ? null : meteredInputs.report(null);
        Map<String, Double> totalWater = waterCounts(buildings);
        long totalDelivered = 0;
        long[] totalDriverDelivered = new long[drivers.size()];
        long[] totalItemDelivered = new long[Vars.content.items().size];
        for (int half = 0; half < 2; half++) {
            int ticks = half == 0 ? measure / 2 : measure - measure / 2;
            Map<String, Long> start = counts(buildings);
            Map<String,long[]> startInputs = meteredInputs == null ? null : meteredInputs.counts();
            Map<String, Double> startWater = waterCounts(buildings);
            double initialLiquid = liquidInventory();
            Map<String, double[]> levels = new LinkedHashMap<>();
            for (Building b : buildings.values()) if (b instanceof Drill.DrillBuild)
                levels.put(ids.get(b), new double[]{b.liquids.get(Liquids.water), 0, Double.POSITIVE_INFINITY});
            for (Building b : buildings.values()) if (b instanceof ObservedDrill drill) drill.observedLevels = levels.get(ids.get(b));
            long delivered = 0;
            long[] driverDelivered = new long[drivers.size()];
            long[] initialItemDelivered = drainCounts();
            for (int tick = 0; tick < ticks; tick++) {
                supplyInputs();
                Time.update();
                logic.frame();
                if (inventorySampler != null) inventorySampler.afterFrame(++inventoryFrames);
                if (liquidFlowDiagnostics) buildings.forEach((id,b) -> {
                    if (b instanceof mindustry.world.blocks.production.SolidPump.SolidPumpBuild pump)
                        liquidFlow.get(id)[0]+=pump.lastPump*Time.delta;
                });
                for (int i = 0; i < receivers.size(); i++) {
                    Building r = receivers.get(i);
                    long count = r.items.total();
                    delivered += count;
                    driverDelivered[i] += count;
                    totalDriverDelivered[i] += count;
                    r.items.clear();
                }
                if (trace != null && observedFrames < traceFrames) {
                    trace.write(json(snapshot(++observedFrames))); trace.newLine();
                }
            }
            Map<String, Object> factories = factoryCounts(buildings, start, startWater);
            if (inventorySampler != null) inventorySampler.capture(half == 0 ? ticks : measure, half == 0 ? "mid" : "end");
            long[] finalItemDelivered = drainCounts();
            delivered += finalItemDelivered[ore.id] - initialItemDelivered[ore.id];
            Map<String,Object> itemDeliveries = map(ore.name, delivered);
            for (Item item : Vars.content.items()) {
                long count = finalItemDelivered[item.id] - initialItemDelivered[item.id];
                totalItemDelivered[item.id] += count;
                if (count != 0 && item != ore) itemDeliveries.put(item.name, count);
            }
            windows.add(map("seconds", ticks / 60d, "measureTicks", ticks, "factories", factories,
                "deliveredByItem", itemDeliveries, "deliveredByDriver", driverDeliveries(drivers, driverDelivered),
                "initialLiquidInventory", map("water", initialLiquid),
                "finalLiquidInventory", map("water", liquidInventory())));
            if (meteredInputs != null) ((Map<String,Object>)windows.get(windows.size()-1)).put("inputObservation",meteredInputs.report(startInputs));
            for (Building b : buildings.values()) if (b instanceof Drill.DrillBuild) {
                double[] values = levels.get(ids.get(b));
                Map<String, Object> field = (Map<String, Object>)liquidFields.computeIfAbsent(ids.get(b),
                    key -> map("node", key, "liquid", "water", "windows", new ArrayList<>()));
                ((List<Object>)field.get("windows")).add(map("initialLiquid", values[0],
                    "finalLiquid", (double)b.liquids.get(Liquids.water), "sampleCount", ticks,
                    "minimumPreUpdateLiquid", values[2], "meanPreUpdateLiquid", values[1] / ticks));
            }
            totalDelivered += delivered;
        }
        Map<String,Object> itemDeliveries = map(ore.name, totalDelivered);
        for (Item item : Vars.content.items()) if (totalItemDelivered[item.id] != 0 && item != ore)
            itemDeliveries.put(item.name,totalItemDelivered[item.id]);
        Map<String, Object> report = map("engine", "official-game-classes", "gameVersion", Version.buildString(),
            "seconds", measure / 60d, "factories", factoryCounts(buildings, totalProduced, totalWater),
            "deliveredByItem", itemDeliveries, "deliveredByDriver", driverDeliveries(drivers, totalDriverDelivered),
            "warmupDeliveredByItem", warmupItemDeliveries, "productionWindows", windows,
            "inventoryObservation", map("liquidFields", new ArrayList<>(liquidFields.values())),
            "fixture", map("ore", ore.name, "oreTiles", "entire drill footprint", "power", "sufficient external supply",
                "extractorFloor", "stone", "continuousDomeSupply", continuousDomeSupply,
                "productionReference", productionReference,
                "factoryReference", factoryReference,
                "reloadFromSave", reloadFromSave,
                "outputPorts", outputPorts,
                "receivers", "independent external receivers"));
        Map<String, Object> blockModels = map();
        for (Building b : buildings.values()) blockModels.put(b.block.name, b.getClass().getName());
        report.put("blockModels", blockModels);
        if (meteredInputs != null) {
            report.put("inputObservation",meteredInputs.report(totalInputs));
            report.put("warmupInputObservation",warmupInputs);
        }
        if (inventorySampler != null) report.put("inventorySampling", inventorySampler.report());
        if (liquidFlowDiagnostics) {
            Map<String,Object> flows=map();
            buildings.forEach((id,b) -> {
                if (!liquidFlow.containsKey(id)) return;
                double[] values=liquidFlow.get(id);
                flows.put(id,b instanceof ObservedLiquidBridge bridge ?
                    map("transported",bridge.transported-values[1],"dumped",bridge.dumped-values[2],"finalWater",b.liquids.get(Liquids.water)) :
                    map("produced",values[0],"finalWater",b.liquids.get(Liquids.water)));
            });
            report.put("liquidFlowObservation",flows);
        }
        if (trace != null) { trace.close(); report.put("frameTrace", tracePath.toString()); }
        return report;
    }

    private static boolean booted;
    public static void initialize(String dataDirectory) {
        if (booted) return;
        Core.app = new MockApplication(); Core.files = new MockFiles();
        Core.settings = new MockSettings(); Core.graphics = new MockGraphics(); Core.audio = new MockAudio();
        Core.settings.setDataDirectory(new Fi(dataDirectory));
        Vars.headless = true; Vars.loadLocales = false; Vars.net = new Net(null);
        Vars.init(); Vars.content.createBaseContent(); Vars.content.init();
        var itemVoid = (mindustry.world.blocks.sandbox.ItemVoid)Blocks.itemVoid;
        itemVoid.buildType = () -> new OutputReceiver(itemVoid);
        Vars.logic = logic;
        Time.setDeltaProvider(() -> 1f); Time.delta = 1f;
        for (Block block : Vars.content.blocks()) if (block instanceof Drill drill)
            drill.buildType = () -> new ObservedDrill(drill);
        // Do not replace specialized crafter subclasses with a generic build.
        for (Block block : Vars.content.blocks()) if (block instanceof GenericCrafter factory &&
                block.buildType.get().getClass() == GenericCrafter.GenericCrafterBuild.class)
            block.buildType = () -> new ObservedCrafter(factory);
        booted=true;
    }

    private static void resetWorld(JsonValue blueprint) {
        Groups.clear(); ids.clear(); domes.clear(); referenceDrills.clear(); referenceFactories.clear();
        meteredInputs = null;
        Time.clear(); Time.setInternalTime(0); Time.time = Time.globalTime = 0;
        Vars.state = new GameState(); Vars.state.rules.fog = false;
        Vars.world.setGenerating(true);
        Vars.world.resize(Math.max(160, anchorX + blueprint.getInt("width") + 32),
            Math.max(128, anchorY + blueprint.getInt("height") + 32)).fill();
        for (Tile t : Vars.world.tiles) t.setFloor(Blocks.stone.asFloor());
        Vars.world.setGenerating(false);
        arc.Events.fire(new mindustry.game.EventType.WorldLoadEvent());
    }

    private static Map<String, Building> place(List<JsonValue> tiles) {
        Map<String, Building> buildings = new LinkedHashMap<>();
        // Terrain exists before construction; later ore discovery cannot depend on placement order.
        for (JsonValue t : tiles) if (Vars.content.block(t.getString("block")) instanceof Drill drill) {
            int x = anchorX + t.getInt("x"), y = anchorY + t.getInt("y");
            for (int dx = -(drill.size - 1) / 2; dx <= drill.size / 2; dx++)
                for (int dy = -(drill.size - 1) / 2; dy <= drill.size / 2; dy++)
                if (ore == Items.sand) Vars.world.tile(x + dx, y + dy).setFloor(Blocks.sand.asFloor());
                else Vars.world.tile(x + dx, y + dy).setOverlay(ore == Items.copper ? Blocks.oreCopper :
                    ore == Items.coal ? Blocks.oreCoal : oreOverlay());
        }
        for (JsonValue t : tiles) {
            Block block = Vars.content.block(t.getString("block"));
            int x = anchorX + t.getInt("x"), y = anchorY + t.getInt("y");
            Vars.world.tile(x, y).setBlock(block, Team.sharded, t.getInt("rotation", 0));
            Building b = Vars.world.build(x, y);
            buildings.put(t.getString("id"), b); ids.put(b, t.getString("id"));
        }
        for (JsonValue t : tiles) {
            Building b = buildings.get(t.getString("id"));
            JsonValue c = t.get("config");
            if (c == null) continue;
            String kind = c.getString("kind", "null");
            if (kind.equals("point")) {
                JsonValue p = c.get("value"); b.configureAny(new Point2(p.getInt("x"), p.getInt("y")));
            } else if (kind.equals("content")) {
                // Liquid content (liquid sources) must not become a null item config.
                Object content = Vars.content.item(c.getString("contentName"));
                if (content == null) content = Vars.content.liquid(c.getString("contentName"));
                b.configureAny(content);
            }
            // Saved power links are verified separately; this fixture supplies every consumer.
        }
        return buildings;
    }

    private static Map<String,Object> driverDeliveries(List<Building> drivers, long[] counts) {
        Map<String,Object> result = map();
        for (int i = 0; i < drivers.size(); i++) result.put(ids.get(drivers.get(i)), counts[i]);
        return result;
    }

    private static void step(List<Building> receivers) {
        supplyInputs();
        Time.update();
        logic.frame();
        for (Building r : receivers) r.items.clear();
    }
    private static Block oreOverlay() {
        for (Block block : Vars.content.blocks()) if (block instanceof mindustry.world.blocks.environment.OreBlock
                && block.itemDrop == ore) return block;
        throw new IllegalArgumentException("No ore overlay for " + ore.name);
    }
    private static void supplyDomes() {
        // External fixture inputs only. Real dome consumption and applyBoost run unchanged.
        for (Building dome : domes) {
            dome.items.set(Items.silicon, dome.block.itemCapacity);
            dome.items.set(Items.phaseFabric, dome.block.itemCapacity);
        }
    }
    private static void supplyInputs() {
        if (meteredInputs != null) meteredInputs.step();
        supplyDomes();
        // Diagnostic upper-production control only: retain the real DrillBuild,
        // dome and update order, remove item blocking and coolant starvation.
        for (Building drill : referenceDrills) {
            drill.items.clear();
            drill.liquids.set(Liquids.water, drill.block.liquidCapacity);
        }
        // Diagnostic control only; preserves real crafter clocks and callbacks.
        for (ObservedCrafter factory : referenceFactories) {
            GenericCrafter block = (GenericCrafter)factory.block;
            if (block.outputItems != null) for (var stack : block.outputItems) factory.items.set(stack.item,0);
            for (var consumer : block.consumers) if (consumer instanceof ConsumeItems c)
                for (var stack : c.items) factory.items.set(stack.item,Math.max(stack.amount,block.itemCapacity/2));
        }
    }
    private static long[] drainCounts() {
        long[] result = new long[Vars.content.items().size];
        for (Building b : Groups.build) if (b instanceof OutputReceiver r)
            for (int i=0;i<result.length;i++) result[i]+=r.deliveredItems[i];
        return result;
    }
    private static double liquidInventory() {
        double result = 0; for (Building b : Groups.build) if (b.liquids != null) result += b.liquids.get(Liquids.water); return result;
    }
    private static Map<String, Long> counts(Map<String, Building> buildings) {
        Map<String, Long> result = new LinkedHashMap<>();
        buildings.forEach((id, b) -> {
            if (b instanceof ObservedDrill drill) result.put(id, drill.observedProduced);
            if (b instanceof ObservedCrafter factory) {
                result.put(id,factory.observedCrafts);
                for (Item item : Vars.content.items()) result.put(id+":"+item.name,factory.observedProduced[item.id]);
            }
        });
        return result;
    }
    private static Map<String, Double> waterCounts(Map<String, Building> buildings) {
        Map<String, Double> result = new LinkedHashMap<>();
        buildings.forEach((id, b) -> { if (b instanceof ObservedDrill drill) result.put(id, drill.observedWater); });
        return result;
    }
    private static Map<String, Object> factoryCounts(Map<String, Building> buildings, Map<String, Long> start, Map<String, Double> startWater) {
        Map<String, Object> result = new LinkedHashMap<>();
        buildings.forEach((id, b) -> { if (b instanceof ObservedDrill drill)
            result.put(id, map("producedItems", map(ore.name, drill.observedProduced - start.get(id)),
                "consumedLiquids", map("water", drill.observedWater - startWater.get(id)), "finalItems", b.items.total())); });
        buildings.forEach((id,b) -> { if (b instanceof ObservedCrafter factory) {
            GenericCrafter block = (GenericCrafter)b.block;
            Map<String,Object> outputs=map(),inputs=map();
            if (block.outputItems != null) for (var stack : block.outputItems)
                outputs.put(stack.item.name,factory.observedProduced[stack.item.id]-start.get(id+":"+stack.item.name));
            for (var consumer : block.consumers) if (consumer instanceof ConsumeItems c)
                for (var stack : c.items) inputs.put(stack.item.name,(factory.observedCrafts-start.get(id))*stack.amount);
            result.put(id,map("producedItems",outputs,"consumedItems",inputs,"finalItems",b.items.total()));
        }});
        return result;
    }
    private static Map<String, Object> map(Object... pairs) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) result.put((String)pairs[i], pairs[i + 1]);
        return result;
    }
    private static void write(JsonWriter out, Object value) throws Exception {
        if (value instanceof Map<?, ?> values) {
            out.object();
            for (Map.Entry<?, ?> entry : values.entrySet()) { out.name(entry.getKey().toString()); write(out, entry.getValue()); }
            out.pop();
        } else if (value instanceof Iterable<?> values) {
            out.array(); for (Object entry : values) write(out, entry); out.pop();
        } else out.value(value);
    }
    private static String json(Object value) throws Exception {
        StringWriter text = new StringWriter(); JsonWriter writer = new JsonWriter(text);
        writer.setOutputType(JsonWriter.OutputType.json); write(writer, value); writer.close(); return text.toString();
    }
    /** Exact source fields and module stocks. Reflection is confined to opt-in diagnostics. */
    private static Map<String, Object> snapshot(int frame) throws IllegalAccessException {
        List<Object> buildings = new ArrayList<>();
        for (Building b : Groups.build) {
            Map<String, Object> state = map("id", ids.getOrDefault(b, "external:" + b.pos()), "block", b.block.name);
            Map<String, Object> items = map(), liquids = map();
            if (b.items != null) for (Item item : Vars.content.items()) if (b.items.get(item) != 0) items.put(item.name, b.items.get(item));
            if (b.liquids != null) for (mindustry.type.Liquid liquid : Vars.content.liquids()) if (b.liquids.get(liquid) != 0) liquids.put(liquid.name, b.liquids.get(liquid));
            state.put("items", items); state.put("liquids", liquids);
            if (b instanceof ObservedCrafter factory) state.put("crafts", factory.observedCrafts);
            state.put("timeScale", b.timeScale());
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            b.write(new arc.util.io.Writes(new DataOutputStream(bytes)));
            state.put("serializedBuilding", Base64.getEncoder().encodeToString(bytes.toByteArray()));
            List<Object> timers = new ArrayList<>(); for (float t : b.timer.getTimes()) timers.add(t);
            state.put("timers", timers);
            for (Field field : b.getClass().getFields()) {
                if (Modifier.isStatic(field.getModifiers()) || field.getName().equals("id")) continue;
                Object value = field.get(b);
                if (value instanceof Number || value instanceof Boolean) state.put(field.getName(), value);
                else if (value instanceof Enum<?>) state.put(field.getName(), value.toString());
                else if (value instanceof float[] values) {
                    List<Object> array = new ArrayList<>(); for (float v : values) array.add(v); state.put(field.getName(), array);
                }
            }
            buildings.add(state);
        }
        return map("frame", frame, "gameTime", Time.time, "buildingsInUpdateOrder", buildings);
    }
}
