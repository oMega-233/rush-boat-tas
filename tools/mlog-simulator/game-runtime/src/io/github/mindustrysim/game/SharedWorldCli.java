package io.github.mindustrysim.game;

import arc.math.Mathf;
import arc.math.geom.Rect;
import arc.util.serialization.*;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.type.*;
import java.nio.file.*;
import java.util.*;

/**
 * Batch judge entry: N unit-free blueprint cases in ONE official 160.8 world
 * (SharedWorld MERGED), with CaseFixtures, LiquidLedger and MachineMeter.
 *
 * Spec: {dataDirectory, warmupTicks, measureTicks, windows (2), gapTiles (16),
 * proximity ("STABLE"|"NATIVE"), liquidWatch (false), worlds:[{label, repeat, randomSeed, frameDelta (1),
 * cases:[{case, blueprint:{width,height,tiles}, fixture}]}]}.
 * fixture.liquidPlan {building id: liquid}: carriers' planned liquids for LiquidWatch (a first entry of another liquid is logged).
 * fixture.perturb: a perturbation schedule (Perturbations; path, inline TSV or row array) applied during measurement;
 * receipt "perturb" {sha256, applied, skipped, rows}.
 * fixture.tape: processors to tape (ProcessorTape, mlog-asm SPEC 16.3), tile ids or "x,y" relative to the case origin
 * (array, or one string separated by ';' or spaces), from the first warm-up frame; fixture.tapeDir (required) gets
 * one tape-LABEL.tsv.gz per processor (label = the tile id, or x_y); receipt "tape" {label: {file, frames, ...}}.
 * Per case receipt: updateOrderHash (its buildings in Groups.build order before the first frame) beside proximityOrderHash;
 * unpoweredBuildings (power members outside the case source's graph at the end; fixture power "port": the source feeds
 * only powerPorts and the case keeps its saved node links, CaseFixtures).
 * frameDelta: constant Time.delta of the world, the delta 60/fps a client derives from its frame time
 * (ClientLauncher, clamped at Vars.maxDeltaClient 4). Ticks are game ticks; a world runs ticks/delta frames.
 * frameDeltaPattern [d..]: the delta of successive frames, repeated (frame-time spikes); frames use its mean.
 * overdrive {block}: one fixture projector of that block at the world's corner, placed before every case
 * (its refresh period still leaves a gap, OVERDRIVE-BOOST-REFRESH-GAP-1607; BoostMeter measures it), with its own power source and
 * item sources, its range raised for this world to cover all of it (restored afterwards). Every case is boosted alike.
 * Real game orders (RealOrder, world keys): build ("setblock" | "construct" | "paste": the game's construction path in
 * Schematics.toPlans order), hashSalt (identity-hash sample), reload ("none" | "start" | "running": a real SaveIO save and
 * load; the running form saves after reloadAfterTicks with fixtures active, then warms up again); the world receipt names
 * them (realOrder). Spec orderReceipt true: per case also buildOrder (completion order), updateOrder (Groups.build order
 * before the first frame) and proximity (liquid blocks: neighbour ids in list order).
 * Teams (caseTeams): a case that places a core runs on a team of its own (ids 7..255; a team's cores share one
 * inventory), others on sharded; fixture team auto|own|shared; turrets hold fire while several teams share a world.
 * Prints one JSON receipt: runtime (jar sha256, mode, frame contract), per world
 * isolation (required to pass), per case production windows: ``machines`` (MachineMeter: the one per-machine record of
 * every crafter, solid pump, drill and power generator: output, expected full-rate output, state time shares and
 * limits; generators: power, items burned) and its views
 * under the former keys (crafts, factories with inputs, producers); unloaders: UnloaderCounter, items moved per from>to
 * pair; unloaderItems: the same per from>to>item. No verdicts.
 * State samples (MachineMeter): spec or world key stateInterval (frames, default 1; 0 counts only).
 * Shortfall ledger (FlowProbe J1-J5, off by default): case, world or spec key probes true | {interval: k} (J1 sample
 * interval in frames, default 1); each probed window then carries ``probes``; the world receipt names them (probes).
 * {ledger: false} (the former bracketed state probe) is the machines record alone: no FlowProbe.
 * Identity-hash neutrality: a class loaded or a lambda linked for the first time on the world thread draws an identity
 * hash, which moves every later NATIVE neighbour order of the process. The default path loads the same classes in
 * every run and its per-frame code links no lambda; FlowProbe is loaded only when a case asks for it.
 */
public final class SharedWorldCli {
    static final class Run {
        String caseId; int index, ox, oy; JsonValue spec; RealOrder.Built built; Team team=Team.sharded;
        Map<String,Building> buildings; IdentityHashMap<Building,String> ids;
        Perturbations perturb; ProcessorTape tape;
        CaseFixtures fixtures; LiquidLedger ledger; MachineMeter machines; UnloaderCounter unloaders; FlowProbe probe;
        Set<Building> endpoints; List<Building> owned=new ArrayList<>(); LiquidWatch watch; BoostMeter boost; SupplyWatch supplyWatch;
    }
    static final class Mark {
        MachineMeter.Mark machines; LiquidLedger.Mark ledger;
        Map<String,long[]> sinkItems=new LinkedHashMap<>(); Map<String,double[]> sinkLiquids=new LinkedHashMap<>();
        double[] supplied; long[] stockItems; double[] stockLiquids; int tick; double gameTicks; Map<String,Object> levels, supply;
        Map<String,Double> boostTicks=new LinkedHashMap<>(), sinkShort=new LinkedHashMap<>();
        Map<String,Map<String,Long>> unloaders, unloaderItems; FlowProbe.Mark probe;
    }

    public static void main(String[] args) throws Exception {
        if (args.length>=2 && args[0].equals("--serve")) { serve(args[1]); return; }
        long start=System.nanoTime();
        JsonValue spec=new JsonReader().parse(Files.readString(Path.of(args[0])));
        OfficialBoot.initialize(spec.getString("dataDirectory"));
        var logic=new SharedWorld.EntityLogic(); Vars.logic=logic;
        rememberEntityIds();
        double init=(System.nanoTime()-start)/1e9;
        System.out.println(runSpec(spec,logic,init));
        System.exit(0);
    }

    /** Resident mode: boot once, then one spec path per stdin line -> one JSON receipt line (or {"error":..}).
     *  Every world resets the shared world and the random seed (runWorld), so a receipt does not depend on
     *  earlier specs; initSeconds is the one-time boot. An empty line or EOF ends the process. */
    static void serve(String dataDirectory) throws Exception {
        long start=System.nanoTime();
        OfficialBoot.initialize(dataDirectory);
        var logic=new SharedWorld.EntityLogic(); Vars.logic=logic;
        rememberEntityIds();
        double init=(System.nanoTime()-start)/1e9;
        var in=new java.io.BufferedReader(new java.io.InputStreamReader(System.in,java.nio.charset.StandardCharsets.UTF_8));
        System.out.println(RuntimeJson.json(RuntimeJson.map("ready",true,"initSeconds",init)));
        System.out.flush();
        for (String line; (line=in.readLine())!=null && !line.isBlank();) {
            String out;
            try { out=runSpec(new JsonReader().parse(Files.readString(Path.of(line.trim()))),logic,0.0); }
            catch (Throwable error) {
                var trace=new java.io.StringWriter(); error.printStackTrace(new java.io.PrintWriter(trace));
                out=RuntimeJson.json(RuntimeJson.map("error",trace.toString()));
            }
            System.out.println(out.replace('\n',' '));
            System.out.flush();
        }
        System.exit(0);
    }

    /** Entity ids (EntityGroup.lastId, static, never reset by the game) order some per-building ties and the
     *  proximity hash, so every world starts from the id counter left by the boot: a world's receipt is the same
     *  whether it runs first in a fresh process, later in one spec, or in a resident process. */
    static int bootEntityId=-1;
    static java.lang.reflect.Field entityIdField() throws Exception {
        var f=mindustry.entities.EntityGroup.class.getDeclaredField("lastId"); f.setAccessible(true); return f;
    }
    static void rememberEntityIds() throws Exception { bootEntityId=entityIdField().getInt(null); }
    static void resetEntityIds() throws Exception { if (bootEntityId>=0) entityIdField().setInt(null,bootEntityId); }

    static String runSpec(JsonValue spec, SharedWorld.EntityLogic logic, double init) throws Exception {
        List<Object> worlds=new ArrayList<>(); Map<String,Object> runtime=null;
        for (JsonValue world:spec.get("worlds")) for (int r=0;r<world.getInt("repeat",1);r++) {
            resetEntityIds();
            var result=runWorld(spec,world,r,logic);
            runtime=(Map<String,Object>)result.remove("runtime"); worlds.add(result);
        }
        return RuntimeJson.json(RuntimeJson.map("engine","official-game-classes","gameVersion",mindustry.core.Version.buildString(),
            "jarSha256",OfficialBoot.JAR_SHA256,"initSeconds",init,"runtime",runtime,"worlds",worlds));
    }

    static Map<String,Object> runWorld(JsonValue spec, JsonValue world, int repeat, SharedWorld.EntityLogic logic) throws Exception {
        long t0=System.nanoTime();
        int warmup=spec.getInt("warmupTicks"), measure=spec.getInt("measureTicks"), windows=spec.getInt("windows",2), gap=spec.getInt("gapTiles",16);
        ProximityOrder order=ProximityOrder.valueOf(spec.getString("proximity","STABLE"));
        RealOrder.Options real=RealOrder.Options.of(world);
        boolean orderReceipt=spec.getBoolean("orderReceipt",false);
        float fixedDelta=world.getFloat("frameDelta",1f);
        boolean watchLiquids=spec.getBoolean("liquidWatch",false);
        float[] pattern=world.has("frameDeltaPattern") ? world.get("frameDeltaPattern").asFloatArray() : new float[]{fixedDelta};
        float mean=0f; for (float d:pattern) mean+=d/pattern.length;
        float delta=mean; int[] step={0};
        arc.util.Time.setDeltaProvider(() -> fixedDelta); arc.util.Time.delta=pattern[0];   // Time.update reads the field
        long seed=world.getLong("randomSeed",0L);
        List<JsonValue> specs=new ArrayList<>(); for (JsonValue c:world.get("cases")) specs.add(c);
        int cell=0;
        for (JsonValue c:specs) { JsonValue bp=c.get("blueprint"); cell=Math.max(cell,Math.max(bp.getInt("width"),bp.getInt("height"))+gap); }
        int cols=(int)Math.ceil(Math.sqrt(specs.size())), rows=(specs.size()+cols-1)/cols, margin=8;
        if (probesUsed) FlowProbe.resetAll(); specRoot=spec; worldRoot=world;
        SharedWorld.reset(false,state -> state.rules.fog=false);
        List<Team> caseTeams=caseTeams(specs);
        // no hashed collections or new lambdas here: identity hashes drawn on the world thread move NATIVE orders
        List<Team> teams=new ArrayList<>(List.of(Team.sharded)); for (Team t:caseTeams) if (!teams.contains(t)) teams.add(t);
        for (Team t:teams) if (t!=Team.sharded) Vars.state.rules.teams.get(t).protectCores=false;   // no enemy-core build radius
        List<mindustry.world.blocks.defense.turrets.Turret> heldTurrets=teams.size()>1 ? holdTurretFire() : List.of();
        Mathf.rand.setSeed(seed);
        int worldW=Math.max(64,cols*cell+2*margin), worldH=Math.max(64,rows*cell+2*margin);
        SharedWorld.resize(worldW,worldH,Blocks.stone.asFloor());
        RealOrder.saltHashes(real.salt);
        List<Run> runs=new ArrayList<>();
        mindustry.world.blocks.defense.OverdriveProjector projector=null; float savedRange=0f;
        Map<String,Object> overdrive=null; List<Building> worldFixtures=new ArrayList<>();
        if (world.has("overdrive")) {
            projector=(mindustry.world.blocks.defense.OverdriveProjector)Vars.content.block(world.get("overdrive").getString("block"));
            savedRange=projector.range; projector.range=2f*Math.max(worldW,worldH)*Vars.tilesize;
            int k=0;
            for (Team t:teams) { var r=placeOverdrive(projector,worldFixtures,t,8*k++,worldW); if (overdrive==null) overdrive=r; }
            overdrive.put("teams",teams.size());
        }
        Map<String,Integer> refused=new TreeMap<>(); List<String> relinked=new ArrayList<>(); int saveBytes=0;
        SharedWorld shared=null;
        try {
            // placement: every case in its build order (RealOrder: setblock, construct or paste). Without a reload or
            // recompute each case is instrumented right after it is placed (its power source next), as always.
            boolean interleaved=real.reload==RealOrder.Reload.NONE && !real.recompute;
            if (interleaved) shared=new SharedWorld(SharedWorld.Mode.MERGED,logic::frame);
            for (int i=0;i<specs.size();i++) {
                JsonValue c=specs.get(i), fixture=c.get("fixture");
                Run run=new Run(); run.index=i; run.caseId=c.getString("case"); run.spec=c; run.team=caseTeams.get(i);
                run.ox=margin+(i%cols)*cell; run.oy=margin+(i/cols)*cell+2;
                List<JsonValue> tiles=new ArrayList<>(); for (JsonValue t:c.get("blueprint").get("tiles")) tiles.add(t);
                CaseFixtures.drillFloor(tiles,run.ox,run.oy,c.get("blueprint").getInt("width",0),c.get("blueprint").getInt("height",0),fixture);
                run.built=RealOrder.place(real,RealOrder.planOrder(tiles,real.planSort,real.fixturesFirst),run.ox,run.oy,run.team,CaseFixtures.port(fixture));
                run.built.refused.forEach((k,v) -> refused.merge(k,v,Integer::sum)); relinked.addAll(run.built.relinked);
                runs.add(run);
                if (interleaved) instrument(shared,run,cell,gap,seed,watchLiquids,false);   // as before: case, then its power source
            }
            if (real.recompute) RealOrder.recompute();
            if (real.reload==RealOrder.Reload.START) {
                for (Run run:runs) {
                    JsonValue fixture=run.spec.get("fixture");
                    if (fixture!=null && fixture.getDouble("powerOnTick",0)>0) throw new IllegalArgumentException("powerOnTick with reload start");
                    if (!"none".equals(fixture==null ? null : fixture.getString("power",null)))
                        RealOrder.powerSource(run.ox-3,run.oy-2,run.team,CaseFixtures.port(fixture) ? ports(run) : lookup(run).values());
                }
                for (int f=0,n=Math.round(real.preTicks/delta);f<n;f++) RealOrder.plainFrame();
                if (!real.rebuild.isEmpty()) for (Run run:runs) {
                    if (CaseFixtures.port(run.spec.get("fixture"))) throw new IllegalArgumentException("rebuild with power port: the source would autolink");
                    Map<String,JsonValue> byId=new HashMap<>();
                    for (JsonValue t:run.spec.get("blueprint").get("tiles")) byId.put(t.getString("id"),t);
                    List<JsonValue> again=new ArrayList<>();
                    for (String id:real.rebuild) { JsonValue t=byId.get(id); if (t==null) throw new IllegalArgumentException("rebuild "+id); again.add(t); }
                    RealOrder.rebuild(again,run.ox,run.oy,run.team);
                }
                saveBytes=RealOrder.reload(seed);
                worldFixtures=refind(worldFixtures);
            }
            if (!interleaved) {
                shared=new SharedWorld(SharedWorld.Mode.MERGED,logic::frame);
                for (Run run:runs) instrument(shared,run,cell,gap,seed,watchLiquids,real.reload==RealOrder.Reload.START);
            }
            if (real.reload==RealOrder.Reload.RUNNING) {     // a player who reloads an established base
                for (int f=0,n=Math.round((real.reloadAfterTicks>=0 ? real.reloadAfterTicks : warmup)/delta);f<n;f++) { arc.util.Time.delta=pattern[step[0]++%pattern.length]; shared.frame(); }
                shared.close(); if (probesUsed) FlowProbe.resetAll();
                saveBytes=RealOrder.reload(seed);
                worldFixtures=refind(worldFixtures);
                shared=new SharedWorld(SharedWorld.Mode.MERGED,logic::frame);
                for (Run run:runs) instrument(shared,run,cell,gap,seed,watchLiquids,true);
            }
            shared.stabilizeProximity(order);
            Map<Run,String> updateOrder=updateOrderHashes(runs);
            List<Collection<Building>> groups=new ArrayList<>(runs.stream().map(r -> (Collection<Building>)r.owned).toList());
            if (!worldFixtures.isEmpty()) groups.add(worldFixtures);   // its own group: it must touch and power no case
            Isolation.Report isolation=Isolation.check(groups);
            isolation.requireIsolated();
            double setup=(System.nanoTime()-t0)/1e9;
            long t1=System.nanoTime();
            final SharedWorld sw=shared;
            for (Run run:runs) run.tape=tapes(run);
            int tapeFrame=0;
            for (int f=0,n=Math.round(warmup/delta);f<n;f++) { for (Run run:runs) if (run.tape!=null) run.tape.frame(tapeFrame); tapeFrame++; arc.util.Time.delta=pattern[step[0]++%pattern.length]; sw.frame(); }
            for (Run run:runs) run.perturb=perturbations(run);
            List<Map<Run,Mark>> marks=new ArrayList<>();
            marks.add(mark(runs,0,0));
            int per=measure/windows, tick=0; double gameTicks=0, measured=0; int measuredFrames=0;
            for (int w=0;w<windows;w++) {
                int n=w==windows-1 ? measure-per*(windows-1) : per, frames=Math.round(n/delta);
                for (int f=0;f<frames;f++) {
                    for (Run run:runs) if (run.perturb!=null) run.perturb.apply(measured/60,measuredFrames);
                    for (Run run:runs) if (run.tape!=null) run.tape.frame(tapeFrame); tapeFrame++;
                    arc.util.Time.delta=pattern[step[0]++%pattern.length]; sw.frame(); measured+=arc.util.Time.delta; measuredFrames++;
                }
                tick+=n; gameTicks+=frames*(double)delta; marks.add(mark(runs,tick,gameTicks));
            }
            double simulate=(System.nanoTime()-t1)/1e9;
            List<Object> results=new ArrayList<>();
            for (Run run:runs) {
                List<Object> windowReports=new ArrayList<>();
                for (int w=0;w<windows;w++) {
                    Map<String,Object> row=window(run,marks.get(w).get(run),marks.get(w+1).get(run));
                    if (run.supplyWatch!=null) row.put("supplyWatch",marks.get(w+1).get(run).supply);
                    if (run.watch!=null) row.put("liquidLevels",marks.get(w+1).get(run).levels);
                    if (run.probe!=null) row.put("probes",run.probe.window(marks.get(w).get(run).probe,marks.get(w+1).get(run).probe));
                    windowReports.add(row);
                }
                Map<String,Object> row=RuntimeJson.map("case",run.caseId,"copy",run.index,"team",run.team.id,"origin",List.of(run.ox,run.oy),
                    "proximityOrder",order.name(),"proximityOrderHash",proximityHash(run),"updateOrderHash",updateOrder.get(run),
                    "fixtures",run.fixtures.receipt(),"poweredAtTick",run.fixtures.poweredAtTick,"liquidLedger",run.ledger.receipt(),"recipes",run.machines.recipes(),
                    "total",window(run,marks.get(0).get(run),marks.get(windows).get(run)),"windows",windowReports);
                row.put("unpoweredBuildings",run.fixtures.unpowered());
                if (run.perturb!=null) { run.perturb.finish(measured/60);
                    row.put("perturb",RuntimeJson.map("sha256",run.perturb.sha256,"applied",run.perturb.applied(),"skipped",run.perturb.skipped(),"rows",run.perturb.receiptMaps())); }
                if (run.tape!=null) row.put("tape",run.tape.write(Path.of(run.spec.get("fixture").getString("tapeDir"))));
                if (orderReceipt) {
                    row.put("buildOrder",run.built.completed);
                    row.put("updateOrder",RealOrder.updateOrder(run.ids));
                    Map<String,Object> proximity=new TreeMap<>();
                    run.buildings.forEach((id,b) -> { if (b.liquids!=null) { List<String> nb=new ArrayList<>(); for (Building o:b.proximity) nb.add(run.ids.getOrDefault(o,"?")); proximity.put(id,nb); } });
                    row.put("proximity",proximity);
                }
                if (run.watch!=null) row.put("liquidEntries",run.watch.entries());
                results.add(row);
            }
            if (!legacyWorldDone) {
                legacyWorldDone=true; boolean crafters=false;
                for (Run run:runs) crafters|=run.machines.crafters()>0;
                RealOrder.saltHashes(LEGACY_WORLD_DRAWS+(crafters ? LEGACY_CRAFTER_DRAWS : 0));
            }
            Map<String,Object> runtime=shared.receipt();
            if (overdrive!=null) runtime.put("overdrive",overdrive);
            return RuntimeJson.map("label",world.getString("label",""),"frameDelta",(double)delta,"repeat",repeat,"randomSeed",seed,"copies",runs.size(),
                "buildings",mindustry.gen.Groups.build.size(),"worldTiles",List.of(Vars.world.width(),Vars.world.height()),
                "warmupTicks",warmup,"measureTicks",measure,"frameDeltaPattern",pattern.length>1 ? floats(pattern) : null,"probes",probeStamp(runs),"setupSeconds",setup,"simulateSeconds",simulate,
                "simulatedCaseSeconds",runs.size()*(warmup+measure)/60.0,"isolation",isolation.receipt(),
                "realOrder",real.receipt(),"beginPlaceRefused",refused,"relinked",relinked,"saveBytes",saveBytes,
                "isolated",isolation.isolated(),"results",results,"runtime",runtime);
        } finally {
            if (shared!=null) shared.close();
            if (probesUsed) FlowProbe.resetAll();
            if (projector!=null) projector.range=savedRange;   // content is shared by later worlds
            for (var turret:heldTurrets) turret.targetBlocks=true;
        }
    }

    /** A case's blueprint buildings by tile id, found on the world as it now is (after placement or a reload). */
    static Map<String,Building> lookup(Run run) {
        Map<String,Building> out=new LinkedHashMap<>();
        for (JsonValue t:run.spec.get("blueprint").get("tiles")) {
            Building b=Vars.world.build(run.ox+t.getInt("x"),run.oy+t.getInt("y"));
            if (b==null || b.block!=Vars.content.block(t.getString("block")) || b.tileX()!=run.ox+t.getInt("x") || b.tileY()!=run.oy+t.getInt("y"))
                throw new IllegalStateException("Placement failed "+t.getString("id"));
            out.put(t.getString("id"),b);
        }
        return out;
    }

    /** A port-mode case's port buildings (fixture powerPorts) on the world as it now is. */
    static List<Building> ports(Run run) {
        Map<String,Building> now=lookup(run); List<Building> out=new ArrayList<>();
        for (JsonValue id:run.spec.get("fixture").get("powerPorts")) {
            Building b=now.get(id.asString());
            if (b==null || b.power==null) throw new IllegalArgumentException("power port "+id.asString()+" is not a power member");
            out.add(b);
        }
        return out;
    }

    /** The world fixture's buildings found again at their tiles (after a reload). */
    static List<Building> refind(List<Building> placed) {
        List<Building> out=new ArrayList<>();
        for (Building b:placed) { Building now=Vars.world.build(b.tileX(),b.tileY()); if (now!=null && !out.contains(now)) out.add(now); }
        return out;
    }

    /** Counters, fixtures and hooks on every case's buildings as they now are. ``adoptPower``: the case's power source
     *  already stands at (ox-3, oy-2) with its links (placed before a save), so it is adopted rather than placed. */
    static void instrument(SharedWorld shared, Run run, int cell, int gap, long seed, boolean watchLiquids, boolean adoptPower) throws Exception {
        {
            JsonValue fixture=run.spec.get("fixture");
            run.buildings=lookup(run); run.ids=new IdentityHashMap<>(); run.owned=new ArrayList<>();
            run.buildings.forEach((id,b) -> run.ids.put(b,id));
            run.ledger=new LiquidLedger(run.buildings,List.of());
            run.fixtures=new CaseFixtures(run.buildings,fixture);
            if (fixture!=null && fixture.has("supplyWatch"))
                run.supplyWatch=new SupplyWatch(run.buildings,fixture.get("supplyWatch"),fixture.getInt("supplyLookback",0));
            run.unloaders=new UnloaderCounter(run.buildings,run.supplyWatch);
            run.watch=watchLiquids ? new LiquidWatch(run.buildings,() -> run.fixtures.gameTicks,liquidPlan(fixture)) : null;
            run.owned.addAll(run.buildings.values());
            if (!"none".equals(fixture==null ? null : fixture.getString("power",null))) {
                Building source;
                if (adoptPower) {
                    source=Vars.world.build(run.ox-3,run.oy-2);
                    if (source==null || source.block!=Blocks.powerSource) throw new IllegalStateException("power source lost "+run.caseId);
                    run.fixtures.powerSource=source; run.fixtures.powerLinked=true; run.fixtures.poweredAtTick=0;
                    if (run.fixtures.powerPorts!=null) run.fixtures.checkPorts();
                } else source=run.fixtures.power(run.ox-3,run.oy-2,run.team);
                run.ids.put(source,"fixture:power-source"); run.owned.add(source);
            }
            int interval=probeLedger(run.spec,worldRoot) ? probeInterval(run.spec,worldRoot) : 0;
            if (interval>0) probesUsed=true;
            run.probe=interval>0 ? new FlowProbe(run.buildings,run.ids,interval) : null;
            run.endpoints=run.fixtures.contractEndpoints();
            run.boost=new BoostMeter(run.buildings.values());
            run.machines=new MachineMeter(run.buildings,run.ledger,run.boost,stateInterval(worldRoot));
            if (!legacyInstrumented) { legacyInstrumented=true; RealOrder.saltHashes(LEGACY_INSTRUMENT_DRAWS); }
            run.fixtures.scale=run.boost::used;      // finite drains follow their building's update scale (overdrive)
            var test=shared.addCase(run.team.id,new Rect(run.ox,run.oy,cell-gap,cell-gap),seed,seed,false);
            test.hooks(frame -> { if (run.probe!=null) run.probe.beforeFrame(); run.boost.beforeFrame(); run.fixtures.beforeFrame(); run.machines.beforeFrame(); run.unloaders.beforeFrame(); if (run.watch!=null) run.watch.beforeFrame(); if (run.supplyWatch!=null) run.supplyWatch.beforeFrame(); },
                       frame -> { run.boost.afterFrame(); run.machines.afterFrame(); run.unloaders.afterFrame(); run.fixtures.afterFrame(); if (run.watch!=null) run.watch.afterFrame(); if (run.probe!=null) run.probe.afterFrame(); });
        }
    }

    /** fixture.perturb: a schedule path, inline TSV text (contains a tab) or an array of row strings (mlog-asm
     *  SPEC 16.1); coordinates relative to the case origin, team "own" is the case's team, ``at`` counts game
     *  seconds from the end of warm-up. */
    static Perturbations perturbations(Run run) throws java.io.IOException {
        JsonValue fixture=run.spec.get("fixture"), p=fixture==null ? null : fixture.get("perturb");
        if (p==null) return null;
        if (p.isArray()) { StringBuilder s=new StringBuilder(); for (JsonValue row:p) s.append(row.asString()).append('\n'); return Perturbations.parse(s.toString(),run.ox,run.oy,run.team); }
        String v=p.asString();
        return v.indexOf('\t')>=0 ? Perturbations.parse(v,run.ox,run.oy,run.team) : Perturbations.load(Path.of(v),run.ox,run.oy,run.team);
    }

    /** fixture.tape: tile ids or "x,y" (relative to the case origin) of processors to tape (SPEC 16.3). */
    static ProcessorTape tapes(Run run) {
        JsonValue fixture=run.spec.get("fixture"), t=fixture==null ? null : fixture.get("tape");
        if (t==null) return null;
        if (!fixture.has("tapeDir")) throw new IllegalArgumentException(run.caseId+": fixture tape needs tapeDir");
        List<String> items=new ArrayList<>();
        if (t.isArray()) for (JsonValue v:t) items.add(v.asString().trim());
        else for (String v:t.asString().trim().split("[;\\s]+")) items.add(v.trim());
        ProcessorTape tape=new ProcessorTape(run.ox,run.oy);
        for (String item:items) {
            Building b=run.buildings.get(item); String label=item;
            if (b==null && item.matches("-?\\d+\\s*,\\s*-?\\d+")) {
                String[] xy=item.split(","); int x=Integer.parseInt(xy[0].trim()), y=Integer.parseInt(xy[1].trim());
                b=Vars.world.build(run.ox+x,run.oy+y); label=x+"_"+y;
            }
            if (!(b instanceof mindustry.world.blocks.logic.LogicBlock.LogicBuild lb)) throw new IllegalArgumentException(run.caseId+": tape "+item+" is not a processor");
            tape.attach(label,lb,null);
        }
        tape.observeWriters(mindustry.gen.Groups.build);
        return tape;
    }

    /** Placeholder teams 7..255 (Team.java: generated, no named role; 0 derelict is never targeted and interacts
     *  with every team, 1 sharded is rules.defaultTeam, 2 crux rules.waveTeam, 6 neoplastic ignores the unit cap). */
    static final int FIRST_CASE_TEAM=7, CASE_TEAMS=Team.all.length-FIRST_CASE_TEAM;
    /** Every case's team. A core's items are its team's one module (CoreBlock.onProximityUpdate, CORE-TEAM-SHARED-ITEMS-1607),
     *  so a case placing a core gets a team of its own; others stay on sharded, as before. Fixture key "team":
     *  "auto" (default), "own" (own team even without a core) or "shared" (sharded even with a core). */
    static List<Team> caseTeams(List<JsonValue> specs) {
        List<Boolean> own=new ArrayList<>(); int need=0;
        for (JsonValue c:specs) {
            JsonValue fixture=c.get("fixture"); String mode=fixture==null ? "auto" : fixture.getString("team","auto");
            boolean core=false;
            for (JsonValue t:c.get("blueprint").get("tiles")) core|=Vars.content.block(t.getString("block")) instanceof mindustry.world.blocks.storage.CoreBlock;
            boolean mine=switch (mode) { case "own" -> true; case "shared" -> false; case "auto" -> core;
                default -> throw new IllegalArgumentException("fixture team "+mode+" (auto, own or shared)"); };
            own.add(mine); if (mine) need++;
        }
        if (need>CASE_TEAMS) throw new IllegalArgumentException(need+" cases need a team of their own (core cases) but one "
            +"world has "+CASE_TEAMS+" free teams: split the batch into several observe_shared calls or worlds");
        List<Team> out=new ArrayList<>(); int next=FIRST_CASE_TEAM;
        for (boolean mine:own) out.add(mine ? Team.get(next++) : Team.sharded);
        return out;
    }
    /** Case teams are enemies to each other; a turret with ammo would fire at another case's buildings within range
     *  (Turret.findEnemy -> BlockIndexer.findEnemyTile over every other active team, TURRET-TARGETS-OTHER-TEAMS-1607).
     *  MERGED worlds hold no units, so with building targets off no turret finds a target, exactly as in a one-team
     *  world. Content is shared by later worlds: returns the turrets switched off, switched on again when the world ends. */
    static List<mindustry.world.blocks.defense.turrets.Turret> holdTurretFire() {
        List<mindustry.world.blocks.defense.turrets.Turret> held=new ArrayList<>();
        for (var block:Vars.content.blocks()) if (block instanceof mindustry.world.blocks.defense.turrets.Turret t && t.targetBlocks) { held.add(t); t.targetBlocks=false; }
        return held;
    }

    /** The world fixture projector at (x0+3,3) with a power source and one item source per consumed item, all of
     *  ``team`` (a projector boosts only its own team: BlockIndexer.eachBlock); one group per team, 8 tiles apart. */
    static Map<String,Object> placeOverdrive(mindustry.world.blocks.defense.OverdriveProjector block, List<Building> placed, Team team, int x0, int worldW) {
        if (x0+7>worldW) throw new IllegalArgumentException("overdrive: "+(x0/8+1)+" team fixtures do not fit in a "+worldW+"-tile world row");
        Vars.world.tile(x0+3,3).setBlock(block,team,0);
        Building dome=Vars.world.tile(x0+3,3).build;
        Vars.world.tile(x0,6).setBlock(Blocks.powerSource,team,0);
        Building power=Vars.world.tile(x0,6).build;
        power.power.links.addUnique(dome.pos()); dome.power.links.addUnique(power.pos()); power.power.graph.reflow(power);
        placed.add(dome); placed.add(power);
        List<Object> items=new ArrayList<>(); int[][] cells={{3,1},{3,5},{1,3},{5,3}}; int k=0;
        for (var cons:block.consumers) if (cons instanceof mindustry.world.consumers.ConsumeItems c) for (var stack:c.items) {
            mindustry.world.Tile t=Vars.world.tile(x0+cells[k][0],cells[k][1]); k++;
            t.setBlock(Blocks.itemSource,team,0);
            ((mindustry.world.blocks.sandbox.ItemSource.ItemSourceBuild)t.build).outputItem=stack.item;
            placed.add(t.build);
            items.add(stack.item.name);
        }
        return RuntimeJson.map("block",block.name,"tile",List.of(x0+3,3),"rangeTiles",block.range/Vars.tilesize,
            "speedBoost",block.speedBoost,"items",items);
    }

    static Map<Run,Mark> mark(List<Run> runs, int tick, double gameTicks) {
        Map<Run,Mark> result=new IdentityHashMap<>();
        for (Run run:runs) {
            Mark m=new Mark(); m.tick=tick; m.gameTicks=gameTicks;
            if (run.supplyWatch!=null) m.supply=run.supplyWatch.flush();
            if (run.watch!=null) m.levels=run.watch.flush();
            m.machines=run.machines.mark(); m.ledger=run.ledger.mark();
            run.buildings.forEach((id,b) -> m.boostTicks.put(id,run.boost.ticks(b)));
            if (run.probe!=null) m.probe=run.probe.mark();
            m.unloaders=run.unloaders.mark(); m.unloaderItems=run.unloaders.itemMark();
            for (var s:run.fixtures.itemSinks) m.sinkItems.put(s.id,s.items.clone());
            for (var s:run.fixtures.liquidSinks) { m.sinkLiquids.put(s.id,s.liquids.clone()); m.sinkShort.put(s.id,s.shortTicks); }
            m.supplied=new double[run.fixtures.inputs.size()];
            for (int i=0;i<m.supplied.length;i++) m.supplied[i]=run.fixtures.inputs.get(i).supplied;
            m.stockItems=new long[Vars.content.items().size]; m.stockLiquids=new double[Vars.content.liquids().size];
            for (Building b:run.buildings.values()) {
                if (run.endpoints.contains(b)) continue;
                if (b.items!=null) for (Item item:Vars.content.items()) m.stockItems[item.id]+=b.items.get(item);
                if (b.liquids!=null) for (Liquid l:Vars.content.liquids()) m.stockLiquids[l.id]+=b.liquids.get(l);
            }
            result.put(run,m);
        }
        return result;
    }

    /** Window in the SceneProductionCli/production_assessment shape plus the bench's drained/crafts keys. */
    static Map<String,Object> window(Run run, Mark a, Mark b) {
        int ticks=b.tick-a.tick;
        Map<String,Object> delivered=new LinkedHashMap<>(), byItem=new TreeMap<>(), byLiquid=new TreeMap<>();
        double[] drainedLiquids=new double[Vars.content.liquids().size];
        b.sinkItems.forEach((id,v) -> { Map<String,Object> row=new TreeMap<>(); long[] o=a.sinkItems.get(id);
            for (Item item:Vars.content.items()) { long n=v[item.id]-o[item.id]; if (n!=0) { row.put(item.name,n); byItem.merge(item.name,n,(x,y)->(Long)x+(Long)y); } }
            delivered.put(id,row); });
        b.sinkLiquids.forEach((id,v) -> { Map<String,Object> row=new TreeMap<>(); double[] o=a.sinkLiquids.get(id);
            for (Liquid l:Vars.content.liquids()) { double n=v[l.id]-o[l.id]; if (n!=0) { row.put(l.name,n); drainedLiquids[l.id]+=n; byLiquid.merge(l.name,n,(x,y)->(Double)x+(Double)y); } }
            delivered.merge(id,row,(x,y)->{ ((Map<String,Object>)x).putAll((Map<String,Object>)y); return x; }); });
        double[] supplied=new double[Vars.content.liquids().size];
        Map<String,Object> inputs=new LinkedHashMap<>();
        for (int i=0;i<b.supplied.length;i++) {
            var in=run.fixtures.inputs.get(i); double n=b.supplied[i]-a.supplied[i];
            if (in.liquid!=null) supplied[in.liquid.id]+=n;
            inputs.put(in.id+":"+(in.item!=null ? in.item.name : in.liquid.name),n);
        }
        Map<String,Object> sinkShort=new TreeMap<>();   // game ticks each finite liquid sink took less than its budget
        b.sinkShort.forEach((id,t) -> sinkShort.put(id,t-a.sinkShort.getOrDefault(id,0.0)));
        Map<String,Object> boost=new TreeMap<>();      // mean update scale per building where it is not 1 (overdrive)
        double span=b.gameTicks-a.gameTicks;
        if (span>0) b.boostTicks.forEach((id,t) -> { double mean=(t-a.boostTicks.getOrDefault(id,0.0))/span; if (Math.abs(mean-1)>1e-9) boost.put(id,mean); });
        Map<String,Object> machines=run.machines.window(a.machines,b.machines,run.ledger);
        return RuntimeJson.map("startTick",a.tick,"endTick",b.tick,"seconds",(b.gameTicks-a.gameTicks)/60.0,"measureTicks",ticks,
            "drainedItems",byItem,"drainedLiquids",byLiquid,"crafts",MachineMeter.crafts(machines),"boost",boost,"sinkShortTicks",sinkShort,
            "machines",machines,"machineStateInterval",run.machines.interval,
            "factories",run.machines.factories(machines),"producers",MachineMeter.producers(machines),"unloaders",UnloaderCounter.window(a.unloaders,b.unloaders),
            "unloaderItems",UnloaderCounter.window(a.unloaderItems,b.unloaderItems),
            "delivered",delivered,"deliveredByItemTotal",byItem,"deliveredByLiquidTotal",byLiquid,"suppliedInputs",inputs,
            "inventoryScope","all-buildings-excluding-contract-sources-and-sinks",
            "initialInventory",nonzero(a.stockItems),"finalInventory",nonzero(b.stockItems),
            "initialLiquidInventory",nonzero(a.stockLiquids),"finalLiquidInventory",nonzero(b.stockLiquids),
            "liquidBalance",LiquidLedger.window(a.ledger,b.ledger,supplied,drainedLiquids));
    }
    static Map<String,Object> nonzero(long[] items) {
        Map<String,Object> r=new TreeMap<>(); for (Item i:Vars.content.items()) if (items[i.id]!=0) r.put(i.name,items[i.id]); return r;
    }
    static Map<String,Object> nonzero(double[] liquids) {
        Map<String,Object> r=new TreeMap<>(); for (Liquid l:Vars.content.liquids()) if (liquids[l.id]!=0) r.put(l.name,liquids[l.id]); return r;
    }
    /** Per case: hash of its building ids in Groups.build order (the update order: EntityGroup.update walks the array
     *  from index 0; only update=true blocks are members, BUILDING-UPDATE-ORDER-1607), taken before the first frame. */
    static Map<Run,String> updateOrderHashes(List<Run> runs) {
        Map<Building,Run> owner=new IdentityHashMap<>();
        for (Run run:runs) for (Building b:run.owned) owner.put(b,run);
        Map<Run,StringBuilder> order=new IdentityHashMap<>();
        for (Run run:runs) order.put(run,new StringBuilder());
        mindustry.gen.Groups.build.each(b -> { Run run=owner.get(b); if (run!=null) order.get(run).append(run.ids.getOrDefault(b,"?")).append(','); });
        Map<Run,String> result=new IdentityHashMap<>();
        order.forEach((run,text) -> result.put(run,Integer.toHexString(text.toString().hashCode())));
        return result;
    }
    /** J1 sample interval of a case's probes: case key, else world key, else spec key "probes"; 0 = off. */
    static JsonValue specRoot, worldRoot; static boolean probesUsed;
    /** Legacy sample schedule: the counters before MachineMeter (commit 44760897: CraftCounter, ProducerCounter) drew
     *  these identity hashes on the world thread on first use in a process (class loads and lambda links: 2 more at
     *  the first instrument, 6 more by the end of the first world, 4 more with crafters; measured 2026-11-13 by
     *  replaying the world thread's hash sequence between markers). Drawing them here keeps every NATIVE salted world
     *  of a process the same world as before (qualify-real-v1 receipts reproduce: test_official_shared). */
    static final int LEGACY_INSTRUMENT_DRAWS=2, LEGACY_WORLD_DRAWS=6, LEGACY_CRAFTER_DRAWS=4;
    static boolean legacyInstrumented, legacyWorldDone;
    static int probeInterval(JsonValue c, JsonValue world) {
        for (JsonValue v:new JsonValue[]{c, world, specRoot}) {
            if (v==null || !v.has("probes")) continue;
            JsonValue p=v.get("probes");
            if (p.isBoolean()) return p.asBoolean() ? 1 : 0;
            if (p.isNumber()) return p.asInt();
            return p.getInt("interval",1);
        }
        return 0;
    }
    /** MachineMeter state sample interval: world key, else spec key stateInterval; default 1. */
    static int stateInterval(JsonValue world) {
        for (JsonValue v:new JsonValue[]{world, specRoot}) if (v!=null && v.has("stateInterval")) return v.getInt("stateInterval");
        return 1;
    }
    /** false for probes {ledger: false}: the former bracketed state probe, now the machines record alone (no FlowProbe). */
    static boolean probeLedger(JsonValue c, JsonValue world) {
        for (JsonValue v:new JsonValue[]{c, world, specRoot}) {
            if (v==null || !v.has("probes")) continue;
            JsonValue p=v.get("probes");
            return !p.isObject() || p.getBoolean("ledger",true);
        }
        return true;
    }
    static Map<String,Object> probeStamp(List<Run> runs) {
        int n=0, interval=0; for (Run r:runs) if (r.probe!=null) { n++; interval=r.probe.interval; }
        return n==0 ? null : RuntimeJson.map("cases",n,"interval",interval,"version","flowprobe-1");
    }
    static List<Object> floats(float[] v) { List<Object> out=new ArrayList<>(); for (float x:v) out.add((double)x); return out; }
    static Map<String,String> liquidPlan(JsonValue fixture) {
        Map<String,String> plan=new LinkedHashMap<>();
        if (fixture!=null && fixture.has("liquidPlan")) for (JsonValue e:fixture.get("liquidPlan")) plan.put(e.name,e.asString());
        return plan;
    }
    static String proximityHash(Run run) {
        StringBuilder order=new StringBuilder();
        run.buildings.forEach((id,b) -> { order.append(id).append(':');
            for (Building n:b.proximity) order.append(run.ids.getOrDefault(n,"?")).append(','); order.append(';'); });
        return Integer.toHexString(order.toString().hashCode());
    }
    private SharedWorldCli() { }
}
