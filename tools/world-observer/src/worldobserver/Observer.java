package worldobserver;

import arc.Core;
import arc.struct.IntMap;
import arc.struct.IntSet;
import mindustry.Vars;
import mindustry.ai.types.CommandAI;
import mindustry.ai.types.LogicAI;
import mindustry.core.Version;
import mindustry.ctype.Content;
import mindustry.entities.units.UnitController;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.gen.Player;
import mindustry.gen.Unit;
import mindustry.logic.LVar;
import mindustry.type.Item;
import mindustry.type.Liquid;
import mindustry.world.blocks.ConstructBlock.ConstructBuild;
import mindustry.world.blocks.defense.turrets.Turret.TurretBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicLink;
import mindustry.world.blocks.logic.MemoryBlock;
import mindustry.world.blocks.logic.MemoryBlock.MemoryBuild;
import mindustry.entities.units.BuildPlan;
import mindustry.game.Teams.BlockPlan;
import mindustry.logic.LAccess;
import arc.math.geom.Point2;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** All access to the live world stays on the game thread. Only immutable text reaches the writer. */
public final class Observer{
    static final String VERSION = "0.6.2";
    static final int SNAPSHOT_SCHEMA = 3;
    private static final String EVENT_HEADER = "seq\twall_ms\ttick\tphase\tevent\tentity\tbefore\tafter\tdetail\n";
    private static final Pattern REQUEST_FILE = Pattern.compile("[0-9a-f]{32}\\.request");
    private final Path root;
    private final Store store;
    private final Flight flight;
    private final PlayerControl playerControl;
    private final IntMap<UnitSeen> units = new IntMap<>();
    private final IntMap<ProcSeen> processors = new IntMap<>();
    private final IntSet selected = new IntSet();
    private final IntSet nextSelected = new IntSet();
    private final List<Integer> gone = new ArrayList<>();
    private final List<LogicBuild> watched = new ArrayList<>();
    private final StringBuilder events = new StringBuilder();
    private Path session;
    private String phase;
    private long eventSeq, generation, sampleId, samples, sampleNanos, maxSampleNanos;
    private long nextSnapshot, nextFlush, nextRequest, nextIncident, droppedEvents, recordUntil;
    private int snapshotNo;
    private String pendingReason;
    private boolean recording;
    private CaptureScope recordingScope = CaptureScope.parse("");
    private long nextHeartbeat;
    private volatile boolean requestInFlight;
    private Exception handledFailure;

    public Observer(){ this(defaultRoot()); }

    public Observer(Path root){
        this.root = root.toAbsolutePath();
        store = new Store(this.root, EVENT_HEADER);
        flight = new Flight(this.root);
        playerControl = new PlayerControl(this.root);
        refreshStatus(WorldStamp.empty());
        store.state("", "ready");
    }

    private static Path defaultRoot(){
        String configured = System.getProperty("world-observer.output");
        return configured == null ? Paths.get(Vars.dataDirectory.absolutePath(), "world-observer") : Paths.get(configured);
    }

    public Path root(){ return root; }
    public Flight flight(){ return flight; }
    PlayerControl playerControl(){ return playerControl; }

    /** Idle checks read the local mailboxes and current world identity. */
    public void poll(){
        long now = System.currentTimeMillis();
        if(now < nextRequest) return;
        nextRequest = now + 250;
        Request request = null;
        try{
            playerControl.poll(worldOpen() ? flight.worldId() : "");
            Exception failure = store.failure();
            if(failure != handledFailure){
                handledFailure = failure;
                if(recording) end("export-error");
            }
            if(recording && now >= recordUntil) end("duration-expired");
            if(now >= nextHeartbeat){
                refreshStatus(worldStamp());
                store.heartbeat();
                nextHeartbeat = now + 1000;
            }
            if(requestInFlight) return;
            request = readRequest();
            if(request == null) return;
            requestInFlight = true;
            runRequest(request, now);
        }catch(Exception error){
            if(request == null) store.error(error);
            else respond(request, worldStamp(), "error", error.toString(), Collections.emptyMap());
        }
    }

    private Request readRequest() throws IOException{
        Path legacy = root.resolve("capture.request");
        if(Files.exists(legacy)){
            String text = readText(legacy);
            Files.delete(legacy);
            String[] parts = text.split("\t", 3);
            return parts.length == 3 ? new Request(null, parts[2], parts[0], parts[1], "", null) :
                new Request(null, text, "capture", "", "", null);
        }
        Path requests = root.resolve("requests");
        if(!Files.isDirectory(requests)) return null;
        try(Stream<Path> entries = Files.list(requests)){
            Path path = entries.filter(p -> REQUEST_FILE.matcher(p.getFileName().toString()).matches())
                .filter(Files::isRegularFile).findFirst().orElse(null);
            if(path == null) return null;
            String id = path.getFileName().toString().substring(0, 32);
            if(Files.exists(root.resolve("receipts").resolve(id + ".tsv"))){
                Files.deleteIfExists(path);
                return null;
            }
            try{
                String text = readText(path).replaceFirst("\\r?\\n$", "");
                String[] parts = text.split("\t", -1);
                if(text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0 || parts.length < 2 || parts.length > 3)
                    return new Request(path, id, parts[0], "", "", "Expected one COMMAND<TAB>ARG[<TAB>SCOPE] line");
                return new Request(path, id, parts[0], unclean(parts[1]), parts.length == 3 ? unclean(parts[2]) : "", null);
            }catch(IOException | IllegalArgumentException error){
                return new Request(path, id, "", "", "", error.toString());
            }
        }
    }

    private static String readText(Path path) throws IOException{
        return StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(Files.readAllBytes(path))).toString();
    }

    private void runRequest(Request request, long now){
        WorldStamp stamp = worldStamp();
        if(request.error != null){
            respond(request, stamp, "error", request.error, Collections.emptyMap());
            return;
        }
        switch(request.command){
            case "control-run":
            case "control-estimate":
            case "control-status":
            case "control-cancel":
            case "control-pause":
            case "control-resume":
                respond(request, stamp, "controlled", null,
                    playerControl.request(request.command, request.argument, request.scope, stamp.worldId, request.token));
                break;
            case "start":
                if(!worldOpen()){ respond(request, stamp, "no-world"); return; }
                long seconds = Long.parseLong(request.argument);
                if(seconds <= 0) throw new IllegalArgumentException("Recording duration must be positive");
                long until = Math.addExact(now, Math.multiplyExact(seconds, 1000L));
                CaptureScope scope = CaptureScope.parse(request.scope);
                if(session == null) begin();
                recording = true;
                recordUntil = until;
                recordingScope = scope;
                refreshStatus(stamp);
                Path startedSession = session;
                Map<String, Object> started = recordingFields(startedSession);
                store.started(startedSession, error -> {
                    if(error == null) respond(request, stamp, "started", null, started);
                    else respond(request, stamp, "error", error.toString(), Collections.emptyMap());
                });
                break;
            case "stop":
                Path stoppedSession = session;
                finishSession("agent-stop", error -> {
                    if(error == null) respond(request, stamp, "stopped", null,
                        recordingFields(stoppedSession, false, 0, ""));
                    else respond(request, stamp, "error", error.toString(), Collections.emptyMap());
                });
                break;
            case "save":
                flight.save(request.argument, request.path == null ? null : request.token, (path, error) -> {
                    if(path == null){
                        if("no-world".equals(error)) respond(request, stamp, "no-world");
                        else respond(request, stamp, "error", error == null ? "Save incomplete" : error, Collections.emptyMap());
                        return;
                    }
                    String filename = path.getFileName().toString();
                    Map<String, Object> fields = new LinkedHashMap<>();
                    fields.put("save", relative(path));
                    fields.put("terrain", relative(path.resolveSibling(filename.substring(0, filename.length() - 5) + "-terrain.png")));
                    respond(request, stamp, "saved", null, fields);
                });
                break;
            case "flight":
                String error = null;
                if(request.argument.equals("reload")) error = flight.readConfig();
                else if(request.argument.equals("on") || request.argument.equals("off"))
                    flight.setEnabled(request.argument.equals("on"));
                else error = "Unknown flight mode";
                refreshStatus(stamp);
                if(error == null) respond(request, stamp, "flight:" + (flight.enabled() ? "on" : "off"));
                else respond(request, stamp, "error", error, Collections.emptyMap());
                break;
            case "capture":
                if(!worldOpen()){ respond(request, stamp, "no-world"); return; }
                CaptureScope requestedScope = request.scope.isEmpty() && recording ? recordingScope : CaptureScope.parse(request.scope);
                phase = "request";
                if(session == null) begin();
                try{
                    readSelection();
                    String marker = request.argument.isEmpty() ? request.token : request.argument;
                    event("marker", "world", "", marker, "agent-request", true);
                    flight.marker(marker);
                    capture("request:" + request.token, request, requestedScope);
                    if(recording) nextSnapshot = now + recordingScope.intervalMillis();
                }catch(RuntimeException failure){
                    if(!recording) finishSession("capture-error", null);
                    throw failure;
                }
                break;
            default:
                respond(request, stamp, "error", "Unknown command", Collections.emptyMap());
        }
    }

    private Map<String, Object> recordingFields(Path path){
        return recordingFields(path, recording, recordUntil, recordingScope.description());
    }

    private Map<String, Object> recordingFields(Path path, boolean active, long until, String scope){
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("mode", active ? "recording" : "standby");
        fields.put("record_until_ms", until);
        if(path != null) fields.put("session", relative(path));
        if(active) fields.put("scope", scope);
        return fields;
    }

    private void respond(Request request, WorldStamp stamp, String result){
        respond(request, stamp, result, null, Collections.emptyMap());
    }

    private void respond(Request request, WorldStamp stamp, String result, String detail, Map<String, Object> fields){
        StringBuilder receipt = new StringBuilder("key\tvalue\n");
        row(receipt, "request", request.token);
        row(receipt, "command", request.command);
        row(receipt, "result", result);
        stamp.write(receipt);
        if(detail != null) row(receipt, "detail", detail);
        for(Map.Entry<String, Object> field : fields.entrySet()) row(receipt, field.getKey(), field.getValue());
        String legacyResult = result.equals("saved") ? "saved:" + root.resolve(fields.get("save").toString()) : result;
        store.control(() -> {
            if(request.path != null){
                store.receipt(request.token, receipt.toString());
                Files.deleteIfExists(request.path);
            }
            store.result(request.token, legacyResult);
        }, error -> requestInFlight = false);
    }

    private void refreshStatus(WorldStamp stamp){
        StringBuilder text = new StringBuilder("key\tvalue\n");
        row(text, "version", VERSION);
        row(text, "request_protocol", 1);
        row(text, "control_protocol", 1);
        row(text, "tas_protocol", 1);
        row(text, "build_approach", 1);
        row(text, "build_wait_mining", 1);
        row(text, "control_enabled", playerControl.enabled() ? 1 : 0);
        row(text, "mode", recording ? "recording" : "standby");
        row(text, "flight", flight.enabled() ? "on" : "off");
        row(text, "record_until_ms", recording ? recordUntil : 0);
        row(text, "session", session == null ? "" : relative(session));
        row(text, "scope", recording ? recordingScope.description() : "");
        stamp.write(text);
        store.setStatusDetails(text.toString());
    }

    private void fail(Exception error){
        store.error(error);
        end("export-error");
    }

    public void sample(String phase){
        if(!recording) return;
        long start = System.nanoTime();
        this.phase = phase;
        try{
            if(!worldOpen()){
                end("left-world");
                return;
            }
            if(session == null) begin();
            sampleId++;
            readSelection();
            for(Unit unit : Groups.unit){
                UnitSeen seen = units.get(unit.id);
                UnitController controller = unit.controller();
                Class<?> kind = controller == null ? null : controller.getClass();
                int owner = controller instanceof LogicAI && ((LogicAI)controller).controller != null ?
                    ((LogicAI)controller).controller.pos() : -1;
                long flag = Double.doubleToLongBits(unit.flag);
                if(seen == null){
                    seen = new UnitSeen(); units.put(unit.id, seen);
                    event("unit-seen", "u:" + unit.id, "", describe(unit), "type=" + unit.type.name);
                }else{
                    if(seen.kind != kind || seen.owner != owner){
                        event("controller", "u:" + unit.id, controllerName(seen.kind, seen.owner),
                            controllerName(kind, owner), "lastUpdated=" + unit.lastUpdated + ";previousLastUpdated=" + seen.lastUpdated);
                    }
                    if(seen.flag != flag) event("flag", "u:" + unit.id,
                        Double.toString(Double.longBitsToDouble(seen.flag)), Double.toString(unit.flag), "");
                }
                seen.kind = kind; seen.owner = owner; seen.flag = flag;
                seen.sample = sampleId; seen.lastUpdated = unit.lastUpdated;
            }
            gone.clear();
            for(IntMap.Entry<UnitSeen> entry : units) if(entry.value.sample != sampleId) gone.add(entry.key);
            for(Integer id : gone){
                event("unit-absent", "u:" + id, "present", "absent", "absence-is-not-proof-of-death");
                units.remove(id);
            }
            IntSet.IntSetIterator iterator = nextSelected.iterator();
            while(iterator.hasNext){ int id = iterator.next(); if(!selected.contains(id)) selectionEvent(id, true); }
            iterator = selected.iterator();
            while(iterator.hasNext){ int id = iterator.next(); if(!nextSelected.contains(id)) selectionEvent(id, false); }
            selected.clear(); selected.addAll(nextSelected);
            for(LogicBuild proc : watched){
                if(!proc.isValid()) continue;
                ProcSeen seen = processors.get(proc.pos());
                int bound = boundUnit(proc);
                if(seen == null){ seen = new ProcSeen(); processors.put(proc.pos(), seen); }
                if(seen.bound != bound){
                    event("processor-bind", buildingRef(proc), refUnit(seen.bound), refUnit(bound),
                        "counter=" + number(proc.executor.counter) + ";held=" + namedNumber(proc, "held"));
                    seen.bound = bound;
                }
            }
            long now = System.currentTimeMillis();
            if(now >= nextSnapshot || pendingReason != null && now >= nextIncident){
                capture(pendingReason == null ? "periodic" : pendingReason, null, recordingScope);
                pendingReason = null;
                nextSnapshot = now + recordingScope.intervalMillis();
                nextIncident = now + 250;
            }
            if(now >= nextFlush){ flush(); nextFlush = now + 250; }
        }catch(Exception error){ fail(error); }finally{
            long elapsed = System.nanoTime() - start;
            samples++; sampleNanos += elapsed; maxSampleNanos = Math.max(maxSampleNanos, elapsed);
        }
    }

    private void begin(){
        units.clear(); processors.clear(); selected.clear(); watched.clear();
        events.setLength(0);
        eventSeq = generation = sampleId = samples = sampleNanos = maxSampleNanos = droppedEvents = 0;
        snapshotNo = 0;
        nextSnapshot = nextFlush = nextIncident = 0;
        session = root.resolve("session-" + System.currentTimeMillis() + "-" + UUID.randomUUID());
        event("session-start", "world", "", role(), "game=" + Version.buildString());
    }

    public void end(String reason){
        finishSession(reason, null);
        store.state("", reason);
    }

    private void finishSession(String reason, Consumer<Exception> complete){
        Path previous = session;
        if(previous != null) event("session-end", "world", "", reason, "", true);
        String batch = events.toString();
        clearSession();
        boolean closed = reason.equals("world-reset") || reason.equals("world-load") ||
            reason.equals("left-world") || reason.equals("game-exit");
        if(closed) nextHeartbeat = 0;
        refreshStatus(closed ? WorldStamp.empty() : worldStamp());
        if(previous != null) store.ended(previous, batch, reason, complete);
        else if(complete != null) complete.accept(null);
    }

    private void clearSession(){
        recording = false; recordUntil = 0;
        recordingScope = CaptureScope.parse("");
        session = null;
        pendingReason = null;
        units.clear(); processors.clear(); selected.clear(); nextSelected.clear(); gone.clear(); watched.clear();
        events.setLength(0);
    }

    private void readSelection(){
        nextSelected.clear();
        if(!Vars.headless && Vars.control != null && Vars.control.input != null){
            for(Unit unit : Vars.control.input.selectedUnits) nextSelected.add(unit.id);
        }
    }

    private void selectionEvent(int id, boolean added){
        Unit unit = Groups.unit.getByID(id);
        event(added ? "selection-add" : "selection-remove", "u:" + id, added ? "0" : "1", added ? "1" : "0",
            unit == null ? "unit-absent" : describe(unit) + ";allowCommand=" + unit.allowCommand());
        if(!added) pendingReason = "selection-remove:u:" + id;
    }

    private void event(String type, String entity, String before, String after, String detail){
        event(type, entity, before, after, detail, false);
    }

    private void event(String type, String entity, String before, String after, String detail, boolean essential){
        eventSeq++;
        // A slow filesystem must never turn a game-thread buffer into an unbounded recording.
        if(!essential && events.length() >= 1024 * 1024){ droppedEvents++; return; }
        row(events, eventSeq, System.currentTimeMillis(), Vars.state == null ? 0 : Vars.state.tick,
            phase, type, entity, before, after, detail);
    }

    private void flush(){
        if(events.length() == 0 || session == null) return;
        String text = events.toString();
        if(store.offer(session, text, null, 0, 0)) events.setLength(0);
    }

    private void capture(String reason, Request request, CaptureScope scope){
        long start = System.nanoTime();
        WorldStamp stamp = worldStamp();
        Map<String, String> tables = new LinkedHashMap<>();
        SnapshotTelemetry telemetry = new SnapshotTelemetry(scope);
        StringBuilder text = new StringBuilder("id\ttype\tteam\tx\ty\thealth\tmax_health\tflag\tcontroller\towner\tcontrolled\tselected\tallow_command\tlast_updated\tcontrol_timer\tlogic_command\tmove_x\tmove_y\tcommand_x\tcommand_y\titem\tamount\trotation\tshield\tshooting\taim_x\taim_y\tstatuses\tpayloads\tcommand\tplans\tfirst_plan\tmine\n");
        StringBuilder plans = new StringBuilder("owner\torder\tx\ty\tblock\trotation\tbreaking\tprogress\tconfig\n");
        int planRows = 0, planTotal = 0;
        int unitCount = 0, selectedCount = 0, owned = 0;
        IntMap<Integer> ownedCounts = new IntMap<>();
        for(Unit unit : Groups.unit){
            boolean inScope = scope.contains(unit.x / Vars.tilesize, unit.y / Vars.tilesize);
            UnitController controller = unit.controller();
            LogicAI logic = controller instanceof LogicAI ? (LogicAI)controller : null;
            Building owner = logic == null ? null : logic.controller;
            if(owner != null){
                ownedCounts.put(owner.pos(), ownedCounts.get(owner.pos(), 0) + 1);
                if(inScope) owned++;
            }
            if(inScope){
                telemetry.team(unit.team);
                CommandAI command = controller instanceof CommandAI ? (CommandAI)controller : null;
                boolean selected = nextSelected.contains(unit.id);
                if(selected) selectedCount++;
                unitCount++;
                row(text, unit.id, unit.type.name, unit.team.id, unit.x / 8, unit.y / 8, unit.health,
                    unit.maxHealth, unit.flag, controller == null ? "null" : controller.getClass().getSimpleName(),
                    owner == null ? "null" : buildingRef(owner), unit.sense(mindustry.logic.LAccess.controlled),
                    selected, unit.allowCommand(), unit.lastUpdated,
                    logic == null ? "" : logic.controlTimer, logic == null ? "" : logic.control,
                    logic == null ? "" : logic.moveX / 8, logic == null ? "" : logic.moveY / 8,
                    command == null || command.targetPos == null ? "" : command.targetPos.x / 8,
                    command == null || command.targetPos == null ? "" : command.targetPos.y / 8,
                    unit.item() == null ? "null" : unit.item().name, unit.stack.amount,
                    Math.round(unit.rotation), unit.shield(), unit.isShooting(), unit.aimX() / 8, unit.aimY() / 8, statuses(unit),
                    unit instanceof mindustry.gen.Payloadc ? ((mindustry.gen.Payloadc)unit).payloads().size : 0,
                    command == null || command.command == null ? "" : command.command.name,
                    unit.plans() == null ? 0 : unit.plans().size, firstPlan(unit),
                    unit.mineTile() == null ? "" : unit.mineTile().x + "," + unit.mineTile().y);
            }
            // A builder's queue is the order in which it will place a blueprint (build-order faults).
            if(unit.plans() != null){
                int order = -1;
                for(BuildPlan plan : unit.plans()){
                    order++;
                    if(!inScope && !scope.contains(plan.x, plan.y)) continue;
                    planTotal++;
                    if(planRows < MAX_PLAN_ROWS){
                        planRows++;
                        row(plans, refUnit(unit.id), order, plan.x, plan.y, plan.block == null ? "null" : plan.block.name,
                            plan.rotation, plan.breaking, plan.progress, configText(plan.config));
                    }
                }
            }
        }
        tables.put("units.tsv", text.toString());
        text = new StringBuilder("ref\tblock\tteam\tx\ty\trotation\thealth\tenabled\tefficiency\titems\tliquids\tpower_status\tconfig\theat\tshooting\tammo\tprogress\tdisabled_by\tpower_graph\n");
        StringBuilder procs = new StringBuilder("ref\tblock\tteam\tx\ty\tipt\tcounter\tbound\towned_visible\theld\tunit_refs\tcode_file\tlinks\tlink_entries\tlinks_invalid\tinstructions\tenabled\tprivileged\tprint_buffer\n");
        StringBuilder variables = new StringBuilder("processor\tname\ttype\tvalue\tlive\n");
        StringBuilder links = new StringBuilder("processor\tindex\tname\tx\ty\tvalid\tvalid_now\tblock\trotation\tvar\n");
        StringBuilder construct = new StringBuilder("ref\tsize\tcurrent\tprevious\tprogress\tconstructing\tdeconstructing\tlast_builder\tconfig\n");
        StringBuilder memory = new StringBuilder("ref\tblock\tindex\tvalue\n");
        StringBuilder turrets = new StringBuilder("ref\tblock\trotation\ttarget\tis_shooting\twas_shooting\tammo\treload\theat_req\tlogic_control_ticks\tlogic_shooting\taim_x\taim_y\tactivation\n");
        int linkCount = 0, invalidLinks = 0, constructCount = 0;
        StringBuilder contents = new StringBuilder("ref\tkind\tcontent\tamount\n");
        int buildingCount = 0, processorCount = 0;
        boolean updateWatch = recording && scope == recordingScope;
        if(updateWatch) watched.clear();
        // Team building lists also contain sleeping buildings, which Groups.build omits.
        for(mindustry.game.Team team : mindustry.game.Team.all){
            mindustry.game.Teams.TeamData teamData = Vars.state.teams.getOrNull(team);
            if(teamData == null) continue;
            for(Building building : teamData.buildings){
            if(!scope.contains(building.tileX(), building.tileY())) continue;
            telemetry.building(building);
            String ref = buildingRef(building);
            row(text, ref, building.block.name, building.team.id, building.tileX(), building.tileY(),
                building.rotation, building.health, building.enabled, building.efficiency,
                building.items == null ? 0 : building.items.total(), building.liquids == null ? 0 : building.liquids.sum((liquid, amount) -> amount),
                building.power == null ? "" : building.power.status, building instanceof LogicBuild ? "code" : safeConfig(building),
                senseText(building, LAccess.heat), senseText(building, LAccess.shooting), senseText(building, LAccess.ammo),
                senseText(building, LAccess.progress),
                building.lastDisabler == null ? "" : buildingRef(building.lastDisabler) + (building.lastDisabler.isValid() ? "" : "!gone"),
                building.power == null || building.power.graph == null ? "" : building.power.graph.getID());
            if(building instanceof ConstructBuild){
                ConstructBuild site = (ConstructBuild)building;
                constructCount++;
                row(construct, ref, building.block.size, site.current == null ? "null" : site.current.name,
                    site.previous == null ? "null" : site.previous.name, site.progress, site.wasConstructing, site.activeDeconstruct,
                    site.lastBuilder == null ? "" : refUnit(site.lastBuilder.id), configText(site.lastConfig));
            }
            if(building instanceof MemoryBuild){
                MemoryBuild cell = (MemoryBuild)building;
                LVar address = new LVar("address"), out = new LVar("out");
                for(int i = 0; i < ((MemoryBlock)building.block).memoryCapacity; i++){
                    address.setnum(i);
                    cell.read(address, out);
                    if(out.isobj ? out.objval != null : out.numval != 0) row(memory, ref, building.block.name, i, number(out));
                }
            }
            if(building instanceof TurretBuild){
                TurretBuild turret = (TurretBuild)building;
                row(turrets, ref, building.block.name, Math.round(turret.rotation), value(turret.target), turret.isShooting,
                    turret.wasShooting, turret.totalAmmo, turret.reloadCounter, turret.heatReq, turret.logicControlTime,
                    turret.logicShooting, turret.targetPos.x / 8, turret.targetPos.y / 8, turret.activationTimer);
            }
            if(building.items != null) for(Item item : Vars.content.items()){
                int amount = building.items.get(item); if(amount != 0) row(contents, ref, "item", item.name, amount);
            }
            if(building.liquids != null) for(Liquid liquid : Vars.content.liquids()){
                float amount = building.liquids.get(liquid); if(amount != 0) row(contents, ref, "liquid", liquid.name, amount);
            }
            if(building instanceof LogicBuild){
                LogicBuild proc = (LogicBuild)building;
                if(updateWatch) watched.add(proc);
                processorCount++;
                String codeFile = "code/" + proc.tileX() + "-" + proc.tileY() + ".mlog";
                tables.put(codeFile, proc.code);
                int refs = 0, invalid = 0, index = 0;
                // Links as stored (valid = what the program got) and as they would resolve now (build-order faults).
                for(LogicLink link : proc.links){
                    Building target = Vars.world.build(link.x, link.y);
                    boolean now = proc.validLink(target);
                    if(!link.valid) invalid++;
                    LVar named = link.logicVar != null ? link.logicVar : proc.executor.optionalVar(link.name);
                    row(links, ref, index++, link.name, link.x, link.y, link.valid, now, blockText(target),
                        target == null ? "" : target.rotation, named == null ? "unused" : number(named));
                }
                linkCount += proc.links.size; invalidLinks += invalid;
                if(proc.executor.vars != null) for(LVar var : proc.executor.vars){
                    if(var.constant) continue;
                    if(var.isobj && var.objval instanceof Unit) refs++;
                    variable(variables, ref, var);
                }
                variable(variables, ref, proc.executor.unit);
                row(procs, ref, proc.block.name, proc.team.id, proc.tileX(), proc.tileY(), proc.ipt,
                    number(proc.executor.counter), refUnit(boundUnit(proc)), ownedCounts.get(proc.pos(), 0),
                    namedNumber(proc, "held"), refs, codeFile, proc.executor.links.length, proc.links.size, invalid,
                    proc.executor.instructions.length, proc.enabled, proc.block.privileged, shorten(proc.executor.textBuffer.toString(), 400));
            }
            buildingCount++;
            }
        }
        tables.put("buildings.tsv", text.toString());
        tables.put("contents.tsv", contents.toString());
        tables.put("processors.tsv", procs.toString());
        tables.put("variables.tsv", variables.toString());
        tables.put("links.tsv", links.toString());
        tables.put("construct.tsv", construct.toString());
        tables.put("memory.tsv", memory.toString());
        tables.put("turrets.tsv", turrets.toString());
        // Team rebuild queue (destroyed blocks, in rebuild order) after the unit build queues.
        for(mindustry.game.Team team : mindustry.game.Team.all){
            mindustry.game.Teams.TeamData teamData = Vars.state.teams.getOrNull(team);
            if(teamData == null) continue;
            int order = -1;
            for(BlockPlan plan : teamData.plans){
                order++;
                if(!scope.contains(plan.x, plan.y)) continue;
                planTotal++;
                if(planRows < MAX_PLAN_ROWS){
                    planRows++;
                    row(plans, "team:" + team.id, order, plan.x, plan.y, plan.block.name, plan.rotation, false, "", configText(plan.config));
                }
            }
        }
        tables.put("plans.tsv", plans.toString());
        text = new StringBuilder("id\tteam\tunit\tx\ty\tlocal\n");
        for(Player player : Groups.player){
            if(scope.contains(player.x / Vars.tilesize, player.y / Vars.tilesize)){
                telemetry.team(player.team());
                row(text, player.id, player.team().id, player.unit() == null ? "null" : refUnit(player.unit().id),
                    player.x / 8, player.y / 8, player.isLocal());
            }
        }
        tables.put("players.tsv", text.toString());
        telemetry.append(tables);
        text = new StringBuilder("key\tvalue\n");
        generation++;
        row(text, "schema", SNAPSHOT_SCHEMA); row(text, "generation", generation);
        stamp.write(text);
        row(text, "phase", phase); row(text, "reason", reason);
        row(text, "game_version", Version.buildString());
        row(text, "scope", scope.description());
        row(text, "scope_kind", scope.targeted() ? "area" : "all");
        if(request != null){
            row(text, "request", request.token);
            row(text, "request_note", request.argument);
        }
        row(text, "map", Vars.state.map == null ? "" : Vars.state.map.name());
        row(text, "width", Vars.world.width()); row(text, "height", Vars.world.height());
        row(text, "paused", Vars.state.isPaused()); row(text, "player_team", Vars.player == null ? "" : Vars.player.team().id);
        row(text, "command_mode", Vars.control == null || Vars.control.input == null ? "" : Vars.control.input.commandMode);
        row(text, "units", unitCount); row(text, "units_world", Groups.unit.size());
        row(text, "buildings", buildingCount); row(text, "processors", processorCount);
        row(text, "selected", selectedCount); row(text, "logic_owned_visible", owned); row(text, "event_seq", eventSeq);
        row(text, "links", linkCount); row(text, "links_invalid", invalidLinks); row(text, "construct_sites", constructCount);
        row(text, "plans", planTotal); row(text, "plans_written", planRows);
        row(text, "dropped_events", droppedEvents); row(text, "dropped_exports", store.dropped());
        row(text, "sampling_mean_us", samples == 0 ? 0 : sampleNanos / samples / 1000);
        row(text, "sampling_max_us", maxSampleNanos / 1000);
        row(text, "capture_us", (System.nanoTime() - start) / 1000);
        row(text, "unit_events_scope", "world");
        row(text, "processor_events_scope", recording ? recordingScope.description() : "standby");
        row(text, "coverage", "local resident entities; client view is not server truth; changes between sample phases can be missed");
        tables.put("meta.tsv", text.toString());
        String summary = "World Observer schema=" + SNAPSHOT_SCHEMA + "\nrole=" + role() + " game=" + Version.buildString() +
            "\nreason=" + reason + " phase=" + phase + " tick=" + Vars.state.tick +
            "\nscope=" + scope.description() + " units=" + unitCount + " buildings=" + buildingCount + " processors=" + processorCount +
            " selected=" + selectedCount + "\nlinks=" + linkCount + " linksInvalid=" + invalidLinks +
            " constructSites=" + constructCount + " plans=" + planTotal + (planRows < planTotal ? " (written " + planRows + ")" : "") +
            "\neventSeq=" + eventSeq + " droppedEvents=" + droppedEvents +
            " droppedExports=" + store.dropped() + "\nClient observations do not prove server ownership or why selection changed.\n";
        tables.put("summary.txt", summary);
        if(request == null){
            int keep = scope.targeted() ? 120 : 2;
            if(store.offer(session, events.toString(), tables, ++snapshotNo, keep)) events.setLength(0);
            return;
        }
        boolean single = !recording;
        String relativePath = "captures/" + (request.path == null ? UUID.randomUUID().toString() : request.token);
        Path target = session;
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("session", relative(target));
        fields.put("snapshot", relative(target.resolve(relativePath)));
        fields.put("schema", SNAPSHOT_SCHEMA);
        fields.put("generation", generation);
        fields.put("scope", scope.description());
        if(single) event("session-end", "world", "", "single-capture", "", true);
        String batch = events.toString();
        events.setLength(0);
        if(single){
            clearSession();
            refreshStatus(stamp);
        }
        store.capture(target, batch, tables, relativePath, single ? "single-capture" : null, error -> {
            if(error == null) respond(request, stamp, "captured", null, fields);
            else respond(request, stamp, "error", error.toString(), Collections.emptyMap());
        });
    }

    private static int boundUnit(LogicBuild proc){
        return proc.executor.unit != null && proc.executor.unit.objval instanceof Unit ? ((Unit)proc.executor.unit.objval).id : -1;
    }

    private static String number(LVar var){ return var == null ? "null" : var.isobj ? value(var.objval) : Double.toString(var.numval); }
    private static String namedNumber(LogicBuild proc, String name){
        if(proc.executor.vars != null) for(LVar var : proc.executor.vars) if(var.name.equals(name)) return number(var);
        return "null";
    }

    private static void variable(StringBuilder out, String proc, LVar var){
        if(var == null) return;
        row(out, proc, var.name, var.isobj ? var.objval == null ? "null" : var.objval.getClass().getSimpleName() : "number", number(var),
            live(var.isobj ? var.objval : null));
    }

    /** 1 when an object variable still refers to a live unit/building, 0 for a stale reference, empty otherwise. */
    private static String live(Object value){
        if(value instanceof Building) return ((Building)value).isValid() ? "1" : "0";
        if(value instanceof Unit) return ((Unit)value).isValid() ? "1" : "0";
        return "";
    }

    private static final int MAX_PLAN_ROWS = 50000;

    /** Block at a link target as the program would see it: a construction site shows its target. */
    private static String blockText(Building building){
        if(building == null) return "none";
        if(building instanceof ConstructBuild){
            ConstructBuild site = (ConstructBuild)building;
            return building.block.name + ">" + (site.current == null ? "null" : site.current.name) + (building.isValid() ? "" : "!gone");
        }
        return building.block.name + (building.isValid() ? "" : "!gone");
    }

    /** A sensor value as mlog sees it; empty where mlog would get null (NaN). */
    private static String senseText(Building building, LAccess sensor){
        try{
            double v = building.sense(sensor);
            return Double.isNaN(v) ? "" : v == Math.rint(v) && Math.abs(v) < 1e15 ? Long.toString((long)v) : Double.toString(v);
        }catch(RuntimeException error){ return "error:" + error.getClass().getSimpleName(); }
    }

    private static String safeConfig(Building building){
        try{ return configText(building.config()); }catch(RuntimeException error){ return "error:" + error.getClass().getSimpleName(); }
    }

    /** Building configs and plan configs: content by name, points as x,y (relative for power nodes), large arrays by size. */
    static String configText(Object value){
        if(value == null) return "";
        if(value instanceof Content && value instanceof mindustry.ctype.UnlockableContent) return ((mindustry.ctype.UnlockableContent)value).name;
        if(value instanceof byte[]) return "bytes:" + ((byte[])value).length;
        if(value instanceof Point2) return ((Point2)value).x + "," + ((Point2)value).y;
        if(value instanceof Point2[]){
            StringBuilder out = new StringBuilder();
            for(Point2 p : (Point2[])value){ if(out.length() > 0) out.append(';'); out.append(p.x).append(',').append(p.y); }
            return out.toString();
        }
        if(value instanceof int[]) return "ints:" + ((int[])value).length;
        if(value instanceof String) return shorten((String)value, 400);
        return value(value);
    }

    private static String shorten(String text, int max){ return text.length() <= max ? text : text.substring(0, max) + "...(" + text.length() + ")"; }

    private static String statuses(Unit unit){
        arc.struct.Bits bits = unit.statusBits();
        if(bits == null) return "";
        StringBuilder out = new StringBuilder();
        for(int i = bits.nextSetBit(0); i >= 0; i = bits.nextSetBit(i + 1)){
            mindustry.type.StatusEffect effect = Vars.content.getByID(mindustry.ctype.ContentType.status, i);
            if(effect == null) continue;
            if(out.length() > 0) out.append(',');
            out.append(effect.name);
        }
        return out.toString();
    }

    private static String firstPlan(Unit unit){
        BuildPlan plan = unit.plans() == null || unit.plans().isEmpty() ? null : unit.plans().first();
        return plan == null ? "" : (plan.breaking ? "break " : "") + (plan.block == null ? "null" : plan.block.name) + "@" + plan.x + "," + plan.y;
    }

    static String value(Object value){
        if(value == null) return "null";
        if(value instanceof Unit) return refUnit(((Unit)value).id);
        if(value instanceof Building) return buildingRef((Building)value);
        if(value instanceof Content) return ((Content)value).getContentType() + ":" + ((Content)value).id;
        if(value instanceof String || value instanceof Number || value instanceof Boolean) return value.toString();
        return value.getClass().getSimpleName();
    }

    static String buildingRef(Building building){ return "b:" + building.tileX() + "," + building.tileY(); }
    private static String refUnit(int id){ return id < 0 ? "null" : "u:" + id; }
    private static String controllerName(Class<?> kind, int owner){
        return kind == null ? "null" : kind.getSimpleName() + (owner == -1 ? "" : "@b:" +
            arc.math.geom.Point2.x(owner) + "," + arc.math.geom.Point2.y(owner));
    }
    private static String describe(Unit unit){
        UnitController controller = unit.controller();
        Building owner = controller instanceof LogicAI ? ((LogicAI)controller).controller : null;
        return (controller == null ? "null" : controller.getClass().getSimpleName()) +
            ";owner=" + (owner == null ? "null" : buildingRef(owner)) + ";flag=" + unit.flag + ";lastUpdated=" + unit.lastUpdated;
    }
    private static String role(){ return Vars.net == null ? "" : Vars.net.client() ? "client" : Vars.net.server() ? "server" : "singleplayer"; }

    private static boolean worldOpen(){ return Vars.state != null && Vars.state.isGame() && Vars.world != null && Vars.world.width() > 0; }

    private WorldStamp worldStamp(){
        return worldOpen() ? new WorldStamp(flight.worldId(), System.currentTimeMillis(), Vars.state.tick, role()) :
            WorldStamp.empty();
    }

    private String relative(Path path){
        return root.relativize(path).toString().replace(java.io.File.separatorChar, '/');
    }

    static String clean(String value){
        return value.replace("\\", "\\\\").replace("\t", "\\t").replace("\r", "\\r").replace("\n", "\\n");
    }

    private static String unclean(String value){
        StringBuilder out = new StringBuilder();
        for(int i = 0; i < value.length(); i++){
            char ch = value.charAt(i);
            if(ch != '\\'){ out.append(ch); continue; }
            if(++i == value.length()) throw new IllegalArgumentException("Incomplete TSV escape");
            switch(value.charAt(i)){
                case 't': out.append('\t'); break;
                case 'r': out.append('\r'); break;
                case 'n': out.append('\n'); break;
                case '\\': out.append('\\'); break;
                default: throw new IllegalArgumentException("Unknown TSV escape");
            }
        }
        return out.toString();
    }

    static void row(StringBuilder out, Object... cells){
        for(int i = 0; i < cells.length; i++){
            if(i != 0) out.append('\t');
            String cell = String.valueOf(cells[i]);
            out.append(clean(cell));
        }
        out.append('\n');
    }

    public void awaitWrites() throws Exception{ flush(); store.await(); flight.await(); store.await(); }
    private static final class Request{
        final Path path;
        final String token, command, argument, scope, error;

        Request(Path path, String token, String command, String argument, String scope, String error){
            this.path = path; this.token = token; this.command = command;
            this.argument = argument; this.scope = scope; this.error = error;
        }
    }

    private static final class WorldStamp{
        final String worldId, role;
        final long wall;
        final double tick;

        WorldStamp(String worldId, long wall, double tick, String role){
            this.worldId = worldId; this.wall = wall; this.tick = tick; this.role = role;
        }

        static WorldStamp empty(){ return new WorldStamp("", System.currentTimeMillis(), 0, ""); }

        void write(StringBuilder text){
            row(text, "world_id", worldId);
            row(text, "wall_ms", wall);
            row(text, "tick", tick);
            row(text, "role", role);
        }
    }

    private static final class UnitSeen{ Class<?> kind; int owner; long flag, sample, lastUpdated; }
    private static final class ProcSeen{ int bound = -1; }
}
