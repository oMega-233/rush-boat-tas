package worldobserver;

import arc.Core;
import arc.Events;
import arc.math.Mathf;
import arc.math.geom.Vec2;
import arc.mock.MockGraphics;
import arc.struct.IntSet;
import io.github.mindustrysim.game.OfficialBoot;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.stream.Stream;
import java.util.Locale;
import java.util.Map;
import java.util.StringJoiner;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.zip.InflaterInputStream;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.UnitTypes;
import mindustry.core.GameState;
import mindustry.entities.units.BuildPlan;
import mindustry.game.Team;
import mindustry.game.EventType.BlockBuildBeginEvent;
import mindustry.game.EventType.BlockBuildEndEvent;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.gen.Player;
import mindustry.gen.Unit;
import mindustry.io.SaveIO;
import mindustry.logic.GlobalVars;
import mindustry.type.Item;
import mindustry.world.Block;
import mindustry.world.Build;
import mindustry.world.Tile;
import mindustry.world.blocks.ConstructBlock.ConstructBuild;
import mindustry.world.blocks.power.PowerGraph;
import mindustry.world.blocks.production.Drill;
import mindustry.world.blocks.storage.CoreBlock;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;
import mindustry.world.consumers.ConsumeItems;
import mindustry.world.modules.ItemModule;

/** Fast economic rehearsal. Uses native building queues and machine updates on the map. */
public final class EconomyProbe {
    private Unit unit;
    private final List<ControlStep> steps;
    private final Map<String, String> results = new LinkedHashMap<>();
    private final Vec2 movement = new Vec2();
    private List<BuildPlan> submitted;
    private int index;
    private int entered;
    private int started = -1;
    private String waiting;
    private Tile mine;

    private EconomyProbe(Unit unit, List<ControlStep> steps){
        this.unit = unit;
        this.steps = steps;
    }

    public static void main(String[] args) throws Exception {
        run(args, false);
    }

    static void run(String[] args, boolean desktopPhysics) throws Exception {
        if(!replay(args, desktopPhysics, Map.of(), null)) System.exit(2);
    }

    // The screen runner can truncate an uncompetitive trial without changing the route.
    static boolean replay(String[] args, boolean desktopPhysics, Map<Integer, List<String>> deadlines,
                          String stopAt) throws Exception {
        String source = Files.readString(Path.of(args[1]));
        boolean localPlayer = false;
        boolean collectDrills = false;
        boolean batchDrills = false;
        boolean supplyPoly = false;
        boolean supplyDock = false;
        boolean switchDock = false;
        boolean primeT4 = false;
        int stopAfterSei = 0;
        Path metricsPath = null;
        Path thermalPath = null;
        Path ledgerPath = null;
        String componentFixture = null;
        String[] sandSupply = null;
        int[] pyratiteFeed = null;
        int[] kilnGate = null;
        PrintWriter powerLog = null;
        int[] powerAt = null;
        var coalGates = new ArrayList<int[]>();
        Path inspectPath = null;
        Path haulPath = null;
        for(int index = 5; index < args.length; index++){
            switch(args[index]){
                case "--local-player" -> localPlayer = true;
                case "--collect-drills" -> collectDrills = localPlayer = true;
                case "--batch-drills" -> batchDrills = collectDrills = localPlayer = true;
                case "--supply-poly" -> supplyPoly = localPlayer = true;
                case "--supply-dock" -> supplyDock = localPlayer = true;
                case "--switch-dock" -> switchDock = supplyDock = localPlayer = true;
                case "--prime-t4" -> primeT4 = localPlayer = true;
                case "--stop-after-sei" -> stopAfterSei = Integer.parseInt(args[++index]);
                case "--metrics" -> metricsPath = Path.of(args[++index]);
                case "--thermal" -> thermalPath = Path.of(args[++index]);
                case "--ledger" -> ledgerPath = Path.of(args[++index]);
                case "--component-fixture" -> componentFixture = args[++index];
                case "--component-sand" -> sandSupply = args[++index].split(",", 3);
                case "--pyratite-feed" -> pyratiteFeed = Stream.of(args[++index].split(",")).mapToInt(Integer::parseInt).toArray();
                case "--coal-gate" -> coalGates.add(Stream.of(args[++index].split(",")).mapToInt(Integer::parseInt).toArray());
                case "--kiln-gate" -> kilnGate = Stream.of(args[++index].split(",")).mapToInt(Integer::parseInt).toArray();
                case "--power-log" -> {
                    powerAt = Stream.of(args[++index].split(",")).mapToInt(Integer::parseInt).toArray();
                    powerLog = new PrintWriter(Files.newBufferedWriter(Path.of(args[++index])), true);
                    powerLog.println("tick\tmade\tneeded\tsatisfaction\tbattery");
                }
                case "--haul" -> haulPath = Path.of(args[++index]);
                case "--inspect" -> inspectPath = Path.of(args[++index]);
                default -> throw new IllegalArgumentException("Unsupported probe option " + args[index]);
            }
        }
        for(var entry : arc.util.serialization.Jval.read(source).asArray()){
            localPlayer |= entry.has("mine_while_waiting");
        }
        OfficialBoot.initialize(args[2]);
        if(localPlayer){
            // Keep the player controller local without evaluating desktop audio globals.
            Vars.logicVars = new GlobalVars(){
                @Override public void update(){
                    Player local = Vars.player;
                    Vars.player = null;
                    try{ super.update(); }
                    finally{ Vars.player = local; }
                }
            };
            Vars.logicVars.init();
        }
        Core.graphics = new MockGraphics(){
            @Override public float getDeltaTime(){ return 1f / 60f; }
        };
        Vars.schematics = new mindustry.game.Schematics();
        try(var in = new InflaterInputStream(Files.newInputStream(Path.of(args[0])))){
            SaveIO.load(in, Vars.world.context);
        }
        // Match the Fish practice save at 2× unit production.
        Vars.state.rules.unitBuildSpeedMultiplier = 2f;
        Vars.state.set(GameState.State.playing);
        Vars.state.teams.updateTeamStats();
        var player = Player.create();
        player.team(Team.sharded);
        if(localPlayer){
            Vars.player = player;
            player.add();
        }
        String[] spawn = (args.length > 4 ? args[4] : "28,64").split(",", 2);
        var core = (CoreBuild) Vars.world.build(Integer.parseInt(spawn[0]), Integer.parseInt(spawn[1]));
        Building fixturePower = null;
        if(componentFixture != null){
            String[] position = componentFixture.split(",", 2);
            var tile = Vars.world.tile(Integer.parseInt(position[0]), Integer.parseInt(position[1]));
            for(var item : Vars.content.items()) core.items.set(item, 2000);
            // SLOW,TICK,FAST: start without sand, then deliver SLOW per second until TICK and FAST after it.
            if(sandSupply != null) core.items.set(Items.sand, 0);
            tile.setBlock(Blocks.powerSource, Team.sharded);
            fixturePower = tile.build;
        }
        var steps = ControlStep.parse(source);
        var haul = haulPath == null ? null : new Haul(haulPath, steps);
        var unit = ((CoreBlock)core.block).unitType.create(player.team());
        // Control-select despawns the outgoing core unit, including the initial Gamma.
        if(haul != null && haul.usesSelection()) unit.spawnedByCore(true);
        unit.set(core);
        unit.add();
        player.unit(unit);
        var probe = new EconomyProbe(unit, steps);
        probe.primeT4 = primeT4 && !supplyDock;
        probe.batchDrills = batchDrills;
        probe.salvageProjector = supplyDock;
        probe.switchDock = switchDock;
        int until = Integer.parseInt(args[3]) * 60;
        int seiCount = 0;
        var released = new IntSet();
        System.out.println("kind\ttick\tstep\taction\tstock");
        try(var metrics = metricsPath == null ? null : new PrintWriter(Files.newBufferedWriter(metricsPath));
            var thermal = thermalPath == null ? null : new PrintWriter(Files.newBufferedWriter(thermalPath));
            var ledger = ledgerPath == null ? null : new PrintWriter(Files.newBufferedWriter(ledgerPath))){
            if(thermal != null) thermal.println("tick\tstep\tstored\tsupply\tdemand\tsatisfaction\tphase_stock\tthermal_count\tmean_scale");
            var inventory = ledger == null ? null : new Ledger(core, ledger);
            if(metrics != null) metrics.println("tick\tstep\tsmall_silicon\tphase\tplastics\tt4\tpower_in\tpower_demand\tqueue_shortages\tsite_shortages");
            var watched = new Block[]{Blocks.siliconSmelter, Blocks.phaseWeaver,
                Blocks.plastaniumCompressor, Blocks.exponentialReconstructor};
            for(int frame = 0; frame < until; frame++){
                // ClientLauncher applies the previous collision step before the TAS player moves.
                if(desktopPhysics) Vars.asyncCore.begin();
                if(inventory != null) inventory.tick = frame + 1;
                probe.control(frame, player, haul, supplyPoly, supplyDock, collectDrills);
                if(thermal != null && frame % 60 == 0) probe.reportThermal(thermal, frame);
                for(var gate : coalGates) probe.gateCoal(frame, player, core, gate);
                if(powerLog != null && frame % 300 == 0){
                    var meter = Vars.world.build(powerAt[0], powerAt[1]);
                    if(meter != null && meter.power != null){
                        var graph = meter.power.graph;
                        powerLog.printf(Locale.ROOT, "%d\t%.1f\t%.1f\t%.2f\t%.0f%n", frame, graph.getPowerProduced() / Math.max(meter.delta(), .01f),
                            graph.getPowerNeeded() / Math.max(meter.delta(), .01f), graph.getSatisfaction(), graph.getBatteryStored());
                    }
                }
                if(kilnGate != null) probe.gateKilns(frame, player, core, kilnGate);
                if(pyratiteFeed != null) probe.feedPyratite(frame, player, pyratiteFeed);
                if(sandSupply != null && frame % 60 == 0){
                    core.items.add(Items.sand, Integer.parseInt(sandSupply[frame < Integer.parseInt(sandSupply[1]) ? 0 : 2]));
                }
                if(frame % 120 == 0){
                    probe.report("sample", frame, probe.mine != null ? "mining-" + probe.mine.drop().name :
                        probe.waiting == null ? "" : probe.waiting);
                    if(metrics != null) probe.reportMetrics(metrics, frame, watched);
                    if(fixturePower != null) connectFixturePower(fixturePower);
                }
                if(stopAt != null && frame % 30 == 0 && !probe.done()){
                    var missing = probe.queueShortages();
                    if(!missing.isEmpty()) probe.report("shortage", frame, missing);
                }
                Vars.logic.update();
                if(desktopPhysics) Vars.asyncCore.end();
                for(var candidate : Groups.unit){
                    if(candidate.team != player.team()) continue;
                    if(candidate.type == UnitTypes.sei && released.add(candidate.id)){
                        probe.report("sei", frame + 1, candidate.tileX() + "," + candidate.tileY());
                        if(++seiCount == stopAfterSei) until = frame + 1;
                    }
                    if(ledger != null && (candidate.type == UnitTypes.poly || candidate.type == UnitTypes.mono)
                        && released.add(candidate.id)){
                        ledger.println((frame + 1) + "\tdeployed\t" + candidate.type.name + "\t1\t"
                            + candidate.tileX() + "\t" + candidate.tileY());
                    }
                    if(haul != null && ledger != null && candidate.type == UnitTypes.poly)
                        probe.observeBuilder(frame + 1, candidate);
                }
                if(stopAt != null){
                    var due = deadlines.get(frame);
                    if(due != null) for(String id : due){
                        if(!probe.results.containsKey(id)){
                            probe.report("cut", frame, id);
                            return false;
                        }
                    }
                    if(probe.results.containsKey(stopAt)) return true;
                }
            }
        }
        probe.report(probe.done() ? "completed" : "pending", until, "");
        if(inspectPath != null) inspect(inspectPath, player.team());
        // A launch target can be reached while optional construction is still in progress.
        return stopAfterSei > 0 ? seiCount >= stopAfterSei : probe.done();
    }

    /** Shared by official replays and the isolated recording client. */
    private void control(int frame, Player player, Haul haul, boolean air, boolean dock, boolean collect){
        if(haul != null){
            resume(frame, player, haul);
            // An unset filter moves everything. Use an item absent from the Fish economy.
            if(frame == entered){
                for(var pos : haul.idleAt(index)){
                    var lane = Vars.world.build(pos[0], pos[1]);
                    if(lane == null || lane.team != player.team() || lane.block != Blocks.unloader)
                        throw new IllegalStateException("No allied unloader at " + pos[0] + "," + pos[1]);
                    setLane(frame, player, pos[0], pos[1], Items.sporePod);
                    if(lane.config() != Items.sporePod) throw new IllegalStateException("Failed to idle unloader");
                }
            }
            var command = haul.commandPolys(index, player);
            if(command != null) report("poly", frame, command);
        }
        if(!done()) step(frame, player);
        if(air && !done()) supplyPoly(frame, player);
        if(dock && !done()) supplyDock(frame, player);
        if(haul != null && !done() && frame >= nextDeposit){
            var trip = haul.plan(index, player, lastSelect < frame);
            if(trip != null){
                if(trip.via() != null){
                    returnTo = unit.closestCore();
                    select(frame, player, trip.via());
                }
                int pickups = trip.collect(player);
                deposit(frame, player, trip.dest(), trip.item(), "haul",
                    "@" + trip.dest().tileX() + "," + trip.dest().tileY() + "/" + pickups);
                if(unit.stack.amount != 0) throw new IllegalStateException("Incomplete delivery");
            }
        }else if(haul == null && collect && !done()) collectDrills(frame, player);
    }

    /** Run the same local player in the desktop client without invoking its manual input handler. */
    public static final class Playback {
        private final Player player;
        private final CoreBuild core;
        private final Haul haul;
        private final EconomyProbe probe;
        private final IntSet releases = new IntSet();
        private final int[] coal = {67, 26, 40, 80}, kiln = {61, 64, 100, 220}, pyratite = {26, 25, 25, 21, 12, 8};

        public Playback(Player player, CoreBuild core, Path table, Path policy, PrintWriter events) throws Exception {
            this.player = player;
            this.core = core;
            var steps = ControlStep.parse(Files.readString(table));
            haul = new Haul(policy, steps);
            probe = new EconomyProbe(player.unit(), steps);
            probe.switchDock = probe.salvageProjector = probe.batchDrills = true;
            probe.events = events;
            events.println("kind\ttick\tstep\taction\tstock");
        }

        public void before(int frame){
            probe.control(frame, player, haul, true, true, true);
            probe.gateCoal(frame, player, core, coal);
            probe.gateKilns(frame, player, core, kiln);
            probe.feedPyratite(frame, player, pyratite);
        }

        public int after(int frame){
            for(var unit : Groups.unit){
                if(unit.team != player.team()) continue;
                if(unit.type == UnitTypes.poly) probe.observeBuilder(frame, unit);
                if(unit.type == UnitTypes.sei && releases.add(unit.id))
                    probe.report("sei", frame, unit.tileX() + "," + unit.tileY());
            }
            return releases.size;
        }

        public String step(){
            return probe.done() ? "" : probe.steps.get(probe.index).id;
        }
    }

    /** Machine stock, liquids and rates at the end of a run, one building per line. */
    private static void inspect(Path path, Team team) throws Exception {
        try(var out = new PrintWriter(Files.newBufferedWriter(path))){
            out.println("block	x	y	efficiency	enabled	scale	power	items	liquids");
            for(var build : Groups.build){
                if(build.team != team || build.block instanceof CoreBlock) continue;
                var items = new StringJoiner(",");
                if(build.items != null) build.items.each((item, count) -> items.add(item.name + "=" + count));
                var liquids = new StringJoiner(",");
                if(build.liquids != null) build.liquids.each((liquid, amount) ->
                    liquids.add(liquid.name + "=" + String.format(Locale.ROOT, "%.1f", amount)));
                out.printf(Locale.ROOT, "%s	%d	%d	%.3f	%b	%.2f	%.2f	%s	%s%n", build.block.name, build.tileX(),
                    build.tileY(), build.efficiency, build.shouldConsume(), build.timeScale(),
                    build.power == null ? -1 : build.power.status, items, liquids);
            }
        }
    }

    /** Trace both sides of shared inventory even when a purchase masks a same-tick delivery. */
    private static final class Ledger extends ItemModule {
        final PrintWriter out;
        int tick;

        Ledger(CoreBuild core, PrintWriter out){
            this.out = out;
            set(core.items);
            for(var build : Groups.build){
                if(build.items == core.items && build != core) build.items = this;
            }
            core.items = this;
            out.println("tick\tevent\tname\tamount\tx\ty");
            each((item, count) -> record("initial", item, count));
            Events.on(BlockBuildBeginEvent.class, event -> {
                if(event.team != core.team || !event.breaking ||
                    !(event.tile.build instanceof ConstructBuild site) || site.prevBuild == null) return;
                for(var previous : site.prevBuild){
                    if(previous.items == null || previous.items == this) continue;
                    previous.items.each((item, count) -> out.println(tick + "\tdiscard\t" + item.name
                        + "\t" + count + "\t" + previous.tileX() + "\t" + previous.tileY()));
                }
            });
            Events.on(BlockBuildEndEvent.class, event -> {
                if(event.team == core.team && !event.breaking){
                    out.println(tick + "\tbuilt\t" + event.tile.block().name + "\t1\t" + event.tile.x + "\t" + event.tile.y);
                }
            });
        }

        private void record(String event, Item item, int amount){
            if(amount != 0) out.println(tick + "\t" + event + "\t" + item.name + "\t" + amount + "\t\t");
        }

        @Override public void add(Item item, int amount){
            super.add(item, amount);
            record("in", item, amount);
        }

        @Override public void remove(Item item, int amount){
            int before = get(item);
            super.remove(item, amount);
            record("out", item, before - get(item));
        }
    }

    private static void connectFixturePower(Building source){
        for(var build : Groups.build){
            if(build.team == source.team && build.power != null && build.power.graph != source.power.graph){
                source.power.graph.addGraph(build.power.graph);
            }
        }
    }

    private int nextDeposit;
    private final Map<Integer, Integer> polySites = new LinkedHashMap<>();

    /** Mark the first in-range plan at a new site. This does not imply that its bill is paid. */
    private void observeBuilder(int frame, Unit poly){
        if(!poly.activelyBuilding()) return;
        var plan = poly.buildPlan();
        int pos = arc.math.geom.Point2.pack(plan.x, plan.y);
        Integer previous = polySites.put(poly.id, pos);
        if(previous == null || previous != pos){
            report("poly-site", frame, poly.id + "@" + poly.tileX() + "," + poly.tileY()
                + "->" + plan.x + "," + plan.y);
        }
    }

    private int lastSelect = -1;
    private CoreBuild returnTo;
    private final List<BuildPlan> lastPlans = new ArrayList<>();

    private void select(int frame, Player player, CoreBuild target){
        if(!Vars.state.rules.possessionAllowed || unit.stack.amount != 0 || !target.canControlSelect(unit)
            || lastSelect == frame || target.team != player.team() || !unit.spawnedByCore)
            throw new IllegalStateException("Invalid core selection at frame " + frame);
        for(var plan : unit.plans) lastPlans.add(plan);
        var old = unit;
        mindustry.gen.Call.buildingControlSelect(player, target);
        unit = player.unit();
        if(old.isAdded() || unit == old || !unit.spawnedByCore || !unit.within(target, .01f))
            throw new IllegalStateException("Core selection failed");
        mine = null;
        lastSelect = frame;
        report("select", frame, target.tileX() + "," + target.tileY());
    }

    private void resume(int frame, Player player, Haul haul){
        var target = frame == entered ? haul.start(index) : null;
        if(target == null) target = returnTo;
        returnTo = null;
        if(target != null) select(frame, player, target);
        // InputHandler.update retains lastPlans across a change of builder.
        // On a pickup detour there is no building update by the remote Gamma.
        if(!lastPlans.isEmpty()){
            if(!unit.plans.isEmpty()) throw new IllegalStateException("Unexpected plans on replacement unit");
            for(var plan : lastPlans) unit.plans.addLast(plan);
            lastPlans.clear();
        }
    }
    private boolean primeT4;
    private boolean batchDrills, collecting, salvageProjector;

    /** Collect only during shortages, without leaving the build queue or moving the player. */
    private void collectDrills(int frame, Player player){
        if(batchDrills){
            if(frame % 3 != 0 || !collecting && unit.stack.amount != 0) return;
        }else if(frame < nextDeposit || frame % 5 != 0 || unit.stack.amount != 0) return;
        var core = unit.closestCore();
        if(!player.within(core, Vars.itemTransferRange) || !core.allowDeposit()) return;
        Item item = collecting ? unit.item() : core.items.get(Items.copper) < 15 ? Items.copper :
            core.items.get(Items.lead) < 50 ? Items.lead : null;
        if(item == null) return;
        Building source = null;
        int count = 0;
        for(var build : Groups.build){
            if(build.team != unit.team || !(build.block instanceof Drill) ||
                !player.within(build, Vars.itemTransferRange)) continue;
            int available = build.items.get(item);
            if(available > count){
                source = build;
                count = available;
            }
        }
        if(!batchDrills){
            if(source != null) transfer(frame, player, source, core, item, count, "collect");
            return;
        }
        // The player can keep picking up the same ore during the deposit cooldown.
        if(source != null && unit.acceptsItem(item)){
            mindustry.gen.Call.requestItem(player, source, item, Math.min(count, unit.maxAccepted(item)));
            collecting = true;
        }
        if(collecting && frame >= nextDeposit){
            deposit(frame, player, core, item, "collect", "");
            collecting = false;
        }
    }

    /** Deliver three Mono and three Poly recipes over two visits to the air line. */
    private int polyLoad;

    private BuildPlan factory;

    private void supplyPoly(int frame, Player player){
        if(polyLoad == 8 || frame < nextDeposit || unit.stack.amount != 0) return;
        int slot = polyLoad % 4;
        boolean air = slot < 2;
        // Routes that fill the strip south of the factory place the pair two tiles north.
        if(factory == null){
            for(var step : steps) if(step.action.equals("build")) for(var plan : step.plans()){
                if(!plan.breaking && plan.block == Blocks.airFactory) factory = plan;
            }
        }
        if(factory == null) return;
        var dest = Vars.world.build(factory.x, factory.y + (air ? 0 : 3));
        if(dest == null || dest.block != (air ? Blocks.airFactory : Blocks.additiveReconstructor) ||
            !dest.allowDeposit() || !player.within(dest, Vars.itemTransferRange)) return;

        var core = unit.closestCore();
        Item item = slot == 1 ? Items.lead : slot == 3 ? Items.graphite : Items.silicon;
        int count = air ? (slot == 0 ? 30 : 15) * (polyLoad < 4 ? 2 : 1) : 60;
        if(!player.within(core, Vars.itemTransferRange) || core.items.get(item) < count ||
            unit.maxAccepted(item) < count || dest.acceptStack(item, count, unit) < count) return;
        transfer(frame, player, core, dest, item, count, air ? "feed-mono" : "feed-poly");
        polyLoad++;
    }

    private void supplySilicon(int frame, Player player, Building dock){
        var core = unit.closestCore();
        if(frame < nextDeposit || unit.stack.amount != 0 || !dock.allowDeposit() ||
            !player.within(core, Vars.itemTransferRange) || !player.within(dock, Vars.itemTransferRange)) return;
        int count = Math.min(core.items.get(Items.silicon), unit.maxAccepted(Items.silicon));
        count = dock.acceptStack(Items.silicon, count, unit);
        if(count > 0) transfer(frame, player, core, dock, Items.silicon, count, "prime");
    }

    private void transfer(int frame, Player player, Building source, Building dest, Item item, int count, String event){
        mindustry.gen.Call.requestItem(player, source, item, count);
        deposit(frame, player, dest, item, event, "@" + source.tileX() + "," + source.tileY());
    }

    private void deposit(int frame, Player player, Building dest, Item item, String event, String origin){
        int before = dest.items.get(item);
        mindustry.gen.Call.transferInventory(player, dest);
        float cooldown = dest.block.depositCooldown < 0 ? Vars.state.rules.itemDepositCooldown : dest.block.depositCooldown;
        nextDeposit = frame + Mathf.ceil(60 * cooldown);
        report(event, frame, item.name + "+" + (dest.items.get(item) - before) + origin);
    }

    /** Fish SW. Cover the boosters and the last press of each row between air and dock deliveries. */
    private int dockLoad;
    private boolean switchDock, dockReady, lanesRestored;

    private void setLane(int frame, Player player, int x, int y, Item filter){
        var lane = Vars.world.build(x, y);
        if(lane.config() == filter) return;
        mindustry.gen.Call.tileConfig(player, lane, filter);
        report("lane", frame, x + "," + y + "=" + lane.config());
    }

    /** X,Y,LOW,HIGH: stop a coal unloader when the core holds less than LOW and restart it at HIGH. */
    private void gateCoal(int frame, Player player, Building core, int[] rule){
        var feed = Vars.world.build(rule[0], rule[1]);
        // Later stages reuse this tile with another filter.
        if(feed == null || feed.block != Blocks.unloader || feed.config() != Items.coal && feed.config() != Items.sporePod) return;
        int stock = core.items.get(Items.coal);
        if(stock < rule[2]) setLane(frame, player, rule[0], rule[1], Items.sporePod);
        else if(stock >= rule[3]) setLane(frame, player, rule[0], rule[1], Items.coal);
    }

    /** X,Y,ON,OFF: idle the kilns fed by an unset unloader above OFF metaglass and restart them below ON. */
    private void gateKilns(int frame, Player player, Building core, int[] rule){
        var feed = Vars.world.build(rule[0], rule[1]);
        if(feed == null || feed.block != Blocks.unloader) return;
        int stock = core.items.get(Items.metaglass);
        if(stock > rule[3]) setLane(frame, player, rule[0], rule[1], Items.sporePod);
        else if(stock < rule[2]) setLane(frame, player, rule[0], rule[1], null);
    }

    /**
     * FEEDX,FEEDY,CRUCIBLEX,CRUCIBLEY,OFF,ON: the feed unloader takes only coal while the crucible holds at least OFF
     * pyratite. Without lead the mixers stop, so surplus pyratite cannot block the sand bridge.
     */
    private void feedPyratite(int frame, Player player, int[] rule){
        var crucible = Vars.world.build(rule[2], rule[3]);
        var feed = Vars.world.build(rule[0], rule[1]);
        if(crucible == null || crucible.block != Blocks.siliconCrucible || feed == null || feed.block != Blocks.unloader) return;
        int stock = crucible.items.get(Items.pyratite);
        if(stock >= rule[4]) setLane(frame, player, rule[0], rule[1], Items.coal);
        else if(stock < rule[5]) setLane(frame, player, rule[0], rule[1], null);
    }

    /** Keep surplus titanium available for compressors until their return lines are connected. */
    private void switchLanes(int frame, Player player){
        var stock = Vars.world.build(74, 33).items;
        int titanium = stock.get(Items.titanium);
        boolean needSilicon = stock.get(Items.silicon) < 850;
        boolean needPlastanium = stock.get(Items.plastanium) < 650;
        if(!dockReady && !needSilicon && titanium >= 750 && !needPlastanium){
            dockReady = true;
            report("dock-ready", frame, "74,33");
        }
        boolean restore = results.containsKey("upgrade-plastics-return");
        // Leave both long feeds idle until the last row has paid for its first three presses.
        lanesRestored = results.containsKey("bottom-four");
        // An empty filter unloads everything. No route sends spore pods to the cores.
        Item off = Items.sporePod;
        setLane(frame, player, 70, 31, restore || titanium < 550 ? Items.titanium : needSilicon ? Items.silicon : off);
        setLane(frame, player, 69, 29, restore || titanium < 750 ? Items.titanium : Items.plastanium);
        setLane(frame, player, 70, 30, restore || needSilicon ? Items.silicon : needPlastanium ? Items.plastanium : off);
        setLane(frame, player, 67, 28, lanesRestored || titanium < 750 ? Items.titanium : off);
        setLane(frame, player, 67, 29, lanesRestored || titanium < 750 ? Items.titanium : off);
    }

    private void supplyDock(int frame, Player player){
        if(switchDock && dockLoad > 0 && !lanesRestored) switchLanes(frame, player);
        if(frame < nextDeposit || unit.stack.amount != 0) return;
        var core = unit.closestCore();
        if(!player.within(core, Vars.itemTransferRange)) return;
        var dock = Vars.world.build(74, 33);
        if(dockLoad < (switchDock ? 13 : 11) && dock != null && dock.block == Blocks.exponentialReconstructor){
            // The switch route appends a load each of plastanium and silicon.
            Item item = switch(dockLoad){
                case 2, 5, 8 -> Items.titanium;
                case 3, 6, 9, 11 -> Items.plastanium;
                default -> Items.silicon;
            };
            if(deliver(frame, player, core, dock, item, "feed-dock")) dockLoad++;
            return;
        }

        var step = steps.get(index);
        if(switchDock){
            // Let the clear command transfer the old projector's fabric before topping up the dome.
            if(results.containsKey("southeast-dome") && !results.containsKey("restore-dome") &&
                (submitted != null || !step.id.equals("s061-444"))){
                var dome = Vars.world.build(59, 28);
                if(!dome.items.has(Items.phaseFabric) && deliver(frame, player, core, dome, Items.phaseFabric, "feed-dome")) return;
                if(!dome.items.has(Items.silicon) && deliver(frame, player, core, dome, Items.silicon, "feed-dome")) return;
            }
            // Empty both smelters while building nearby. Waiting for demolition loses the first one's stock.
            if(index + 1 < steps.size() && steps.get(index + 1).id.equals("stop-surge")){
                var smelters = steps.get(index + 1);
                if(reclaim(frame, player, core, smelters, Items.silicon) ||
                    reclaim(frame, player, core, smelters, Items.titanium)) return;
            }
            if((step.id.equals("s048-360") || step.id.equals("stop-surge")) &&
                reclaim(frame, player, core, step, Items.titanium)) return;
            if(step.id.equals("upgrade-plastics-return") && reclaim(frame, player, core, step, Items.plastanium)) return;
        }
        if(!step.id.equals("s061-444") && core.items.has(Items.phaseFabric)){
            if(boost(frame, player, core, 24, 24) || boost(frame, player, core, 22, 23) || boost(frame, player, core, 23, 61) ||
                boost(frame, player, core, 60, 61)) return;
        }
        if(switchDock && results.containsKey("preheat") && !results.containsKey("s051-372") &&
            !step.id.equals("mono-poly") && preheat(frame, player, core)) return;
        // Keep titanium for the first weavers and a deposit slot for the next priority load.
        if(!results.containsKey("s041-300") || core.items.get(Items.titanium) < (dockLoad == 0 ? 90 : 50)) return;
        if(dockLoad == 0 && (step.id.equals("mono-poly") || step.action.equals("clear") ||
            step.placement == Blocks.overdriveDome || dock instanceof ConstructBuild site && site.progress > .94f)) return;
        if(feedPress(frame, player, core, 24) || feedPress(frame, player, core, 21)) return;
        if(dockLoad > 0 && !feedPress(frame, player, core, 16) && switchDock) feedPress(frame, player, core, 13);
    }

    private boolean reclaim(int frame, Player player, Building core, ControlStep step, Item item){
        if(!core.allowDeposit()) return false;
        for(var plan : step.plans()){
            var source = Vars.world.build(plan.x, plan.y);
            if(source == null || source.items == null || source instanceof ConstructBuild ||
                !player.within(source, Vars.itemTransferRange)) continue;
            int count = Math.min(source.items.get(item), unit.maxAccepted(item));
            if(count > 0) mindustry.gen.Call.requestItem(player, source, item, count);
        }
        if(unit.stack.amount == 0) return false;
        deposit(frame, player, core, item, "reclaim", "");
        return true;
    }

    /** Start the second row while its belt and titanium drill are still in the queue. */
    private boolean preheat(int frame, Player player, Building core){
        for(int x = 47; x <= 49; x += 2){
            var press = Vars.world.build(x, 21);
            if(!player.within(press, Vars.itemTransferRange)) continue;
            if(press.items.get(Items.titanium) <= 4 && deliver(frame, player, core, press, Items.titanium, "prefeed")) return true;
            int count = press.items.get(Items.plastanium);
            if(count >= 7 && core.allowDeposit()){
                transfer(frame, player, press, core, Items.plastanium, count, "prepay");
                return true;
            }
        }
        return false;
    }

    private boolean boost(int frame, Player player, Building core, int x, int y){
        var projector = Vars.world.build(x, y);
        if(projector == null || projector.block != Blocks.overdriveProjector) return false;
        int stock = projector.items.get(Items.phaseFabric);
        // Refill the lead projector before flying east. Reserve the last fabric for T4 construction.
        if(stock > (switchDock && x == 23 ? 6 : 5)) return false;
        if(switchDock && x != 24 && x != 22 && dockLoad == 0 && results.containsKey("s054-396")){
            int count = Math.min(6 - stock, core.items.get(Items.phaseFabric));
            if(count <= 0 || !player.within(projector, Vars.itemTransferRange) || !projector.allowDeposit()) return false;
            transfer(frame, player, core, projector, Items.phaseFabric, count, "feed-boost");
            return true;
        }
        return deliver(frame, player, core, projector, Items.phaseFabric, "feed-boost");
    }

    private boolean feedPress(int frame, Player player, Building core, int y){
        var press = Vars.world.build(53, y);
        return press != null && press.block == Blocks.plastaniumCompressor &&
            press.items.get(Items.titanium) < 5 && deliver(frame, player, core, press, Items.titanium, "feed-press");
    }

    private boolean deliver(int frame, Player player, Building core, Building dest, Item item, String event){
        if(!player.within(dest, Vars.itemTransferRange) || !dest.allowDeposit()) return false;
        int amount = dest.acceptStack(item, Math.min(unit.maxAccepted(item), core.items.get(item)), unit);
        if(amount <= 0) return false;
        transfer(frame, player, core, dest, item, amount, event);
        return true;
    }

    private void recoverPhase(int frame, Player player, Building projector){
        var dest = switchDock ? Vars.world.build(59, 28) : unit.closestCore();
        // A temporary projector can be retired before the dock dome is built.
        if(dest == null || frame < nextDeposit || unit.stack.amount != 0 || !dest.allowDeposit() ||
            !player.within(dest, Vars.itemTransferRange) || !player.within(projector, Vars.itemTransferRange)) return;
        int count = Math.min(projector.items.get(Items.phaseFabric), unit.maxAccepted(Items.phaseFabric));
        if(count > 0 && dest.acceptStack(Items.phaseFabric, count, unit) == count)
            transfer(frame, player, projector, dest, Items.phaseFabric, count, "recover");
    }

    private boolean done(){
        return index >= steps.size();
    }

    private void step(int frame, Player player){
        var step = steps.get(index);
        if(started < 0){
            waiting = step.unmetCondition(unit, results);
            if(waiting == null && step.waitForResources){
                var budget = BuildBudget.quote(unit, step.plans(), unit.x, unit.y, Collections.emptyMap());
                waiting = BuildBudget.shortage(unit, budget.newSiteMaterials);
            }
            if(waiting != null){
                if(frame - entered > step.guardTimeout && entered > 0) throw new IllegalStateException(step.id + " timed out on " + waiting);
                return;
            }
            started = frame;
            report("start", frame, step.action);
        }
        boolean complete;
        switch(step.action){
            case "move" -> complete = move(step.x, step.y, step.radius);
            case "clear", "build", "place" -> {
                if(submitted == null){
                    submitted = new ArrayList<>();
                    for(var plan : step.plans()){
                        if(BuildBudget.built(unit, plan)) continue;
                        boolean valid = plan.breaking ? Build.validBreak(unit.team, plan.x, plan.y) :
                            Build.validPlaceIgnoreUnits(plan.block, unit.team, plan.x, plan.y, plan.rotation, true, true);
                        if(!valid){
                            throw new IllegalArgumentException(step.id + " invalid " + plan.block.name + " at " + plan.x + "," + plan.y);
                        }
                        if(salvageProjector && plan.breaking){
                            var old = Vars.world.build(plan.x, plan.y);
                            if(old.block == Blocks.overdriveProjector) recoverPhase(frame, player, old);
                        }
                        unit.addBuild(plan);
                        submitted.add(plan);
                    }
                }
                boolean arrived = !step.approach || move(step.approachX, step.approachY, step.approachRadius);
                complete = arrived && submitted.stream().allMatch(p -> BuildBudget.built(unit, p));
                Tile target = arrived && !complete ? IdleBuildMining.target(unit, step.mineWhileWaiting, mine) : null;
                if(mine != target){
                    unit.mineTile(target);
                    mine = target;
                }
                unit.updateBuilding(mine == null);
            }
            case "wait" -> complete = frame - started >= step.ticks;
            case "rally" -> {
                step.commandRally(player);
                complete = true;
            }
            case "await" -> complete = true;
            default -> throw new IllegalArgumentException("Unsupported probe action " + step.action);
        }
        if(complete){
            report("finish", frame, step.action);
            if(primeT4 && step.action.equals("place") && !submitted.isEmpty()){
                var plan = submitted.get(0);
                if(plan.block == Blocks.exponentialReconstructor) supplySilicon(frame, player, Vars.world.build(plan.x, plan.y));
            }
            results.put(step.id, "completed");
            index = ControlStep.nextIndex(steps, index, step.next);
            submitted = null;
            started = -1;
            entered = frame + 1;
        }else if(frame - started > step.timeout && !step.action.equals("wait")){
            report("timeout", frame, step.action);
            if(submitted != null){
                for(var plan : submitted){
                    if(BuildBudget.built(unit, plan)) continue;
                    var built = Vars.world.build(plan.x, plan.y);
                    System.err.printf("Pending %s at %d,%d (currently %s)%n", plan.block.name, plan.x, plan.y,
                        built == null ? "empty" : built.block.name);
                }
            }
            throw new IllegalStateException(step.id + " timed out");
        }
    }

    private boolean move(float x, float y, float radius){
        movement.set(x * Vars.tilesize, y * Vars.tilesize).sub(unit);
        if(movement.len2() <= radius * radius * Vars.tilesize * Vars.tilesize){
            unit.approach(Vec2.ZERO);
            return unit.vel.isZero(.05f);
        }
        unit.movePref(movement.scl(.1f).limit(unit.speed()));
        return false;
    }

    private PrintWriter events;

    private void report(String kind, int frame, String action){
        StringJoiner items = new StringJoiner(",");
        unit.core().items.each((item, count) -> items.add(item.name + "=" + count));
        String step = done() ? "" : steps.get(index).id;
        if(events != null) events.printf("%s\t%d\t%s\t%s\t%s%n", kind, frame, step, action, items);
        else System.out.printf("%s\t%d\t%s\t%s\t%s%n", kind, frame, step, action, items);
    }

    /** Fish SW projector circuit only. A disconnected generator cannot support this grid. */
    private void reportThermal(PrintWriter output, int frame){
        var projector = Vars.world.build(24, 24);
        if(projector == null || projector.block != Blocks.overdriveProjector || projector.team != unit.team) return;
        var grid = projector.power.graph;
        int count = 0;
        float scale = 0f;
        for(var build : Groups.build){
            if(build.block == Blocks.thermalGenerator && build.power.graph == grid){
                count++;
                scale += build.timeScale();
            }
        }
        output.printf(Locale.ROOT, "%d\t%s\t%.2f\t%.2f\t%.2f\t%.4f\t%d\t%d\t%.3f%n",
            frame, done() ? "" : steps.get(index).id, grid.getBatteryStored(), grid.getLastScaledPowerIn(),
            grid.getLastScaledPowerOut(), projector.power.status, projector.items.get(Items.phaseFabric),
            count, count == 0 ? 0f : scale / count);
    }

    private void reportMetrics(PrintWriter output, int frame, Block[] watched){
        int[] built = new int[watched.length], active = new int[watched.length];
        var graphs = new HashSet<PowerGraph>();
        var siteShortages = new TreeMap<String, Integer>();
        for(var building : Groups.build){
            if(building.team != unit.team) continue;
            if(building.power != null) graphs.add(building.power.graph);
            for(int index = 0; index < watched.length; index++){
                if(building.block != watched[index]) continue;
                built[index]++;
                if(building.enabled && building.efficiency > 0f) active[index]++;
                if(building.enabled && building.efficiency == 0f){
                    ConsumeItems input = building.block.findConsumer(consumer -> consumer instanceof ConsumeItems);
                    if(input != null){
                        for(var required : input.items){
                            if(building.items.get(required.item) < required.amount){
                                siteShortages.merge(building.block.name + "/" + required.item.name, 1, Integer::sum);
                            }
                        }
                    }
                }
                break;
            }
        }
        float supply = 0f, demand = 0f;
        for(var graph : graphs){
            supply += graph.getLastScaledPowerIn();
            demand += graph.getLastScaledPowerOut();
        }
        output.printf("%d\t%s", frame, done() ? "" : steps.get(index).id);
        for(int index = 0; index < watched.length; index++){
            output.printf("\t%d/%d", built[index], active[index]);
        }
        var shortages = new StringJoiner(",");
        siteShortages.forEach((key, count) -> shortages.add(key + "=" + count));
        output.printf(Locale.ROOT, "\t%.2f\t%.2f\t%s\t%s%n", supply, demand, queueShortages(), shortages);
    }

    private String queueShortages(){
        var stock = unit.core().items;
        var missing = new TreeSet<String>();
        for(var plan : unit.plans()){
            if(!BuildBudget.inRange(plan, unit.x, unit.y, unit.type.buildRange) || BuildBudget.built(unit, plan)) continue;
            if(plan.breaking || plan.isRotation(unit.team) || plan.isDerelictRepair()) return "";
            boolean ready = true;
            for(var cost : plan.block.requirements){
                int floor = plan.stuck ? cost.amount : Math.min(cost.amount, 15);
                if(Mathf.round(cost.amount * Vars.state.rules.buildCostMultiplier) > 0 &&
                    stock.get(cost.item) < floor){
                    missing.add(cost.item.name);
                    ready = false;
                }
            }
            if(ready) return "";
        }
        return String.join(",", missing);
    }
}
