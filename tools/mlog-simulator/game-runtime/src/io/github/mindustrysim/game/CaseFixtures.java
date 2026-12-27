package io.github.mindustrysim.game;

import arc.util.serialization.JsonValue;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.type.*;
import mindustry.world.Tile;
import java.util.*;

/**
 * Unit-free contract fixtures for one case in a shared (MERGED) world.
 *
 * Frame start: storage refill to capacity, then rate-limited per-port inputs, then
 * rate-capped item sources (the native ItemSource schedule, one admitted event per
 * unit of fixture credit; a blocked event still spends its credit, as SceneProductionCli's
 * ItemSource.rateLimit does).
 * Frame end: item sinks and liquid drains (unlimited or finite rate; unused
 * service never banks: items keep only fractional credit, liquids remove at most
 * rate/60 per frame, as SceneProductionCli does). Declared liquid prefill is
 * applied once before the first frame; a prefilled bridge end first registers its linked
 * senders in incoming (registerSenders), as a naturally filled end has. Power: one source per case, linked to
 * that case's powered buildings only. Everything else is native game code. Fixture rates are per game second (finite sinks also scale with their building's overdrive, BoostMeter):
 * a frame's service is rate*Time.delta/60 (exactly rate/60 at the default delta 1), as native blocks scale by delta.
 *
 * JSON (all optional): storageInputs {id:[item..] | {item:level,..}} (a list refills to capacity; an object tops each item up to
 * min(level, capacity), a storage kept at a stock level), itemSinks [id | {building, ratePerSecond, keep:{item:amount,..}}]
 * (keep: the sink drains that item only down to amount, also when storageInputs refills it, so a storage can be held at a level),
 * liquidSinks [id | {building, ratePerSecond}], itemInputs/liquidInputs
 * [{building, item|liquid, ratePerSecond}], sourceRates [{building, ratePerSecond}] (item-source
 * blocks; the source's configured item, its native update disabled), liquidSourceRates [{building, schedule:[[gameTick,
 * ratePerSecond|-1], ..]}] (liquid-source blocks: native, -1, until the first entry; a rate feeds the receivers the source would
 * dump to through acceptLiquid/handleLiquid at rate*delta/60 per frame), liquidSourceLevels (same form, value = fill in [0,1]|-1:
 * the source dumps as a holder at that fill, native dumpLiquid's (fill-ofract)*capacity/2 per update, not per delta: an entry held at a
 * liquid level with no rate limit; exact:true instead tops each receiver up to exactly that fill before every frame, no overshoot), liquidPrefill [{building, liquid, amount}],
 * drillFloor (floor under every drill footprint), floor (area floor: a floor block name painted under the whole blueprint
 * rectangle, or {block, rect:[x,y,w,h]} blueprint-relative; painted before drillFloor, so a declared drill ore still wins under drills),
 * power ("per-case-source" default | "none" | "port"). "port": the case is placed with its saved power links (node point-array
 * configs, SharedWorldCli) and the source is linked only to powerPorts [tile id..] (members), so only the blueprint's own graph
 * carries power; the source never autolinks (Tile.setBlock calls no placed(), POWER-PLACED-AUTOLINK-1607; the next case is
 * 13+ tiles away) and checkPorts asserts its links. unpowered(): power members outside the source's graph (every row).
 */
public final class CaseFixtures {
    static final class Sink { final String id; final Building building; final Double rate; final Set<Item> retained=new HashSet<>(); double credit;
        final Map<Item,Integer> keep=new HashMap<>();   // item -> amount the sink leaves in the building
        double shortTicks;   // game ticks a finite liquid drain took less than its budget (the consumer it stands for was short)
        final long[] items=new long[Vars.content.items().size]; final double[] liquids=new double[Vars.content.liquids().size];
        Sink(String id, Building b, Double rate) { this.id=id; building=b; this.rate=rate; } }
    static final class Input { final String id; final Building building; final Item item; final Liquid liquid; final double rate; double credit, supplied;
        boolean source; float counter;
        Input(String id, Building b, Item item, Liquid liquid, double rate) { this.id=id; building=b; this.item=item; this.liquid=liquid; this.rate=rate; } }

    final Map<String,Building> buildings;
    final List<Building> storage=new ArrayList<>(); final List<Item[]> storageItems=new ArrayList<>(); final List<int[]> storageLevels=new ArrayList<>();
    final List<Sink> itemSinks=new ArrayList<>(), liquidSinks=new ArrayList<>();
    /** Update scale of a building this frame (BoostMeter.used; 1 without overdrive): finite sinks consume like their building. */
    java.util.function.ToDoubleFunction<Building> scale=b -> 1.0;
    final List<Input> inputs=new ArrayList<>();
    final List<Map<String,Object>> prefill=new ArrayList<>();
    int prefillIncoming;
    Building powerSource;
    /** A rate-scheduled liquid source: see liquidSourceRates in the class comment. */
    static final class LiquidFeed { final String id; final Building building; final Liquid liquid; final double[][] schedule; double supplied; int step=-1;
        boolean level, exact;
        LiquidFeed(String id, Building b, Liquid liquid, double[][] schedule) { this.id=id; building=b; this.liquid=liquid; this.schedule=schedule; } }
    final List<LiquidFeed> liquidFeeds=new ArrayList<>();
    double gameTicks;

    /** Water first, then power: the case's power source is placed at setup but linked only once every liquid-consuming
     *  crafter holds each input liquid at powerOnFill of its capacity (unpowered crafters accept and hold inputs but do not
     *  run), at the latest at game tick powerOnTick. powerOnTick 0: linked at once. poweredAtTick: when it happened. */
    double powerOnTick=0, powerOnFill=0, poweredAtTick=-1; boolean powerLinked;
    /** Power mode "port": the tile ids the source is linked to; null: every powered building of the case. */
    List<String> powerPorts;

    public CaseFixtures(Map<String,Building> buildings, JsonValue spec) {
        this.buildings=buildings;
        if (spec==null) return;
        powerOnTick=spec.getDouble("powerOnTick",0); powerOnFill=spec.getDouble("powerOnFill",0);
        if (port(spec)) {
            powerPorts=new ArrayList<>();
            JsonValue ports=spec.get("powerPorts");
            if (ports!=null) for (JsonValue p:ports) {
                if (require(p.asString()).power==null) throw new IllegalArgumentException("power port without a power module: "+p.asString());
                powerPorts.add(p.asString());
            }
            if (powerPorts.isEmpty()) throw new IllegalArgumentException("power port needs powerPorts");
        }
        JsonValue refill=spec.get("storageInputs");
        if (refill!=null) for (JsonValue e:refill) {
            Building b=require(e.name); storage.add(b); Item[] items=new Item[e.size]; int[] level=new int[e.size];
            int i=0;
            for (JsonValue v:e) {
                items[i]=item(e.isObject() ? v.name : v.asString());
                level[i]=e.isObject() ? Math.min(v.asInt(),b.block.itemCapacity) : b.block.itemCapacity;
                if (level[i]<0) throw new IllegalArgumentException("storage level must be non-negative: "+e.name);
                i++;
            }
            storageItems.add(items); storageLevels.add(level);
        }
        JsonValue sinks=spec.get("itemSinks");
        if (sinks!=null) for (JsonValue s:sinks) {
            Sink sink=sink(s); itemSinks.add(sink);
            int at=storage.indexOf(sink.building);
            if (at>=0) sink.retained.addAll(Arrays.asList(storageItems.get(at)));
        }
        JsonValue liquids=spec.get("liquidSinks");
        if (liquids!=null) for (JsonValue s:liquids) liquidSinks.add(sink(s));
        for (String key:new String[]{"itemInputs","liquidInputs"}) {
            JsonValue list=spec.get(key);
            if (list!=null) for (JsonValue e:list) {
                String id=e.getString("building");
                Item item=e.has("item") ? item(e.getString("item")) : null;
                Liquid liquid=e.has("liquid") ? liquid(e.getString("liquid")) : null;
                if ((item==null)==(liquid==null)) throw new IllegalArgumentException("input needs exactly one item or liquid: "+id);
                inputs.add(new Input(id,require(id),item,liquid,e.getDouble("ratePerSecond")));
            }
        }
        JsonValue capped=spec.get("sourceRates");
        if (capped!=null) for (JsonValue e:capped) {
            String id=e.getString("building"); Building b=require(id);
            if (!(b instanceof mindustry.world.blocks.sandbox.ItemSource.ItemSourceBuild s) || s.outputItem==null)
                throw new IllegalArgumentException("sourceRates needs a configured item-source: "+id);
            Input in=new Input(id,b,s.outputItem,null,e.getDouble("ratePerSecond"));
            if (!(in.rate>=0)) throw new IllegalArgumentException("source rate must be non-negative: "+id);
            in.source=true; s.outputItem=null;   // the fixture runs the native emission schedule below
            inputs.add(in);
        }
        JsonValue feeds=spec.get("liquidSourceRates");
        if (feeds!=null) for (JsonValue e:feeds) {
            String id=e.getString("building"); Building b=require(id);
            if (!(b instanceof mindustry.world.blocks.sandbox.LiquidSource.LiquidSourceBuild s) || s.source==null)
                throw new IllegalArgumentException("liquidSourceRates needs a configured liquid-source: "+id);
            JsonValue steps=e.get("schedule"); double[][] schedule=new double[steps.size][];
            int at=0; for (JsonValue step:steps) schedule[at++]=new double[]{step.getDouble(0),step.getDouble(1)};
            liquidFeeds.add(new LiquidFeed(id,b,s.source,schedule));
        }
        JsonValue levels=spec.get("liquidSourceLevels");
        if (levels!=null) for (JsonValue e:levels) {
            String id=e.getString("building"); Building b=require(id);
            if (!(b instanceof mindustry.world.blocks.sandbox.LiquidSource.LiquidSourceBuild s) || s.source==null)
                throw new IllegalArgumentException("liquidSourceLevels needs a configured liquid-source: "+id);
            JsonValue steps=e.get("schedule"); double[][] schedule=new double[steps.size][];
            int at=0; for (JsonValue step:steps) schedule[at++]=new double[]{step.getDouble(0),step.getDouble(1)};
            LiquidFeed feed=new LiquidFeed(id,b,s.source,schedule); feed.level=true; feed.exact=e.getBoolean("exact",false); liquidFeeds.add(feed);
        }
        JsonValue fill=spec.get("liquidPrefill");
        if (fill!=null) for (JsonValue e:fill) {
            Building b=require(e.getString("building")); Liquid liquid=liquid(e.getString("liquid")); float amount=e.getFloat("amount");
            if (b.liquids==null || amount<0 || amount>b.block.liquidCapacity) throw new IllegalArgumentException("invalid prefill "+e);
            if (b instanceof mindustry.world.blocks.distribution.ItemBridge.ItemBridgeBuild end) prefillIncoming+=registerSenders(end);
            b.liquids.add(liquid,amount);
            prefill.add(RuntimeJson.map("building",e.getString("building"),"liquid",liquid.name,"amount",(double)amount));
        }
    }

    /**
     * Registers every valid linked sender of a bridge end in its {@code incoming} before a prefill
     * writes liquid into it: the state a naturally filled end reaches, since in play an end only
     * receives liquid through a sender whose updateTile has already registered it (KB
     * LIQUID-BRIDGE-END-DUMP-SIDES-1607). Without it the end's first update dumps toward its
     * sender side, a t=0 fixture artifact. Returns the senders added.
     */
    static int registerSenders(mindustry.world.blocks.distribution.ItemBridge.ItemBridgeBuild end) {
        int added=0;
        for (int d=0;d<4;d++) {
            var bridge=(mindustry.world.blocks.distribution.ItemBridge)end.block;
            for (int i=1;i<=bridge.range;i++) {
                Tile t=end.tile.nearby(arc.math.geom.Geometry.d4[d].x*i,arc.math.geom.Geometry.d4[d].y*i);
                if (t==null) break;
                if (t.build instanceof mindustry.world.blocks.distribution.ItemBridge.ItemBridgeBuild sender && sender.link==end.pos()
                    && ((mindustry.world.blocks.distribution.ItemBridge)sender.block).linkValid(sender.tile,end.tile) && !end.incoming.contains(sender.pos())) {
                    end.incoming.add(sender.pos()); added++;
                }
            }
        }
        return added;
    }

    /** Paint the declared floor under every drill footprint before any block is placed (no area floor). */
    public static void drillFloor(List<JsonValue> tiles, int ox, int oy, JsonValue spec) { drillFloor(tiles,ox,oy,0,0,spec); }

    /** Paint the declared area floor (the blueprint's width x height rectangle, or the given rect), then the drill floor
     *  under every drill footprint, before any block is placed: floor attributes (e.g. oil for a Fracker) and drill ores are
     *  read from the floor at placement (SolidPump.onProximityUpdate, Drill.countOre). Both fields are off by default. */
    public static void drillFloor(List<JsonValue> tiles, int ox, int oy, int width, int height, JsonValue spec) {
        JsonValue area=spec==null ? null : spec.get("floor");
        if (area!=null) {
            String name=area.isString() ? area.asString() : area.getString("block");
            var block=Vars.content.block(name);
            if (block==null || !block.isFloor()) throw new IllegalArgumentException("floor needs a floor block: "+name);
            int[] r=area.isString() || !area.has("rect") ? new int[]{0,0,width,height} : area.get("rect").asIntArray();
            if (r.length!=4 || r[2]<=0 || r[3]<=0) throw new IllegalArgumentException("floor needs a rect [x,y,w,h] with an area: "+area);
            for (int x=r[0];x<r[0]+r[2];x++) for (int y=r[1];y<r[1]+r[3];y++) {
                Tile t=Vars.world.tile(ox+x,oy+y);
                if (t==null) throw new IllegalArgumentException("floor rect leaves the world: "+area);
                t.setFloor(block.asFloor());
            }
        }
        String ore=spec==null ? null : spec.getString("drillFloor",null);
        if (ore==null) return;
        for (JsonValue t:tiles) if (Vars.content.block(t.getString("block")) instanceof mindustry.world.blocks.production.Drill drill) {
            int x=ox+t.getInt("x"), y=oy+t.getInt("y");
            for (int dx=-(drill.size-1)/2;dx<=drill.size/2;dx++) for (int dy=-(drill.size-1)/2;dy<=drill.size/2;dy++)
                Vars.world.tile(x+dx,y+dy).setFloor(Vars.content.block(ore).asFloor());
        }
    }

    /** One power source at (x,y), laser-linked to this case's powered buildings only. */
    public Building power(int x, int y, Team team) {
        Tile supply=Vars.world.tile(x,y);
        supply.setBlock(Blocks.powerSource,team,0);
        powerSource=supply.build;
        if (powerOnTick<=0) linkPower();
        return powerSource;
    }
    void linkPower() {
        if (powerPorts!=null) {
            for (String id:powerPorts) { Building b=require(id); powerSource.power.links.addUnique(b.pos()); b.power.links.addUnique(powerSource.pos()); }
            powerSource.power.graph.reflow(powerSource);
            checkPorts();
        } else {
            for (Building b:buildings.values()) if (b.power!=null) { powerSource.power.links.addUnique(b.pos()); b.power.links.addUnique(powerSource.pos()); }
            powerSource.power.graph.reflow(powerSource);
        }
        powerLinked=true; poweredAtTick=gameTicks;
    }
    /** The fixture spec asks for power mode "port". */
    public static boolean port(JsonValue spec) { return spec!=null && "port".equals(spec.getString("power",null)); }
    /** Port mode: the source holds exactly the port links and touches no power member (no autolink, no proximity). */
    void checkPorts() {
        Set<Integer> want=new TreeSet<>(), got=new TreeSet<>();
        for (String id:powerPorts) want.add(require(id).pos());
        for (int i=0;i<powerSource.power.links.size;i++) got.add(powerSource.power.links.get(i));
        if (!want.equals(got)) throw new IllegalStateException("power source links "+got+" != ports "+want+" "+powerPorts);
        for (Building o:powerSource.proximity) if (o.power!=null) throw new IllegalStateException("power source touches "+id(o));
    }
    /** Tile ids (list order) of the case's power members outside the source's graph; every member without a source. */
    public List<String> unpowered() {
        List<String> out=new ArrayList<>();
        for (Map.Entry<String,Building> e:buildings.entrySet()) {
            Building b=e.getValue();
            if (b.power!=null && b!=powerSource && (powerSource==null || b.power.graph!=powerSource.power.graph)) out.add(e.getKey());
        }
        return out;
    }
    boolean inputsFilled() {
        for (Building b:buildings.values()) {
            if (!(b.block instanceof mindustry.world.blocks.production.GenericCrafter)) continue;
            for (var cons:b.block.nonOptionalConsumers) {
                if (cons instanceof mindustry.world.consumers.ConsumeLiquid l && b.liquids.get(l.liquid)<powerOnFill*b.block.liquidCapacity) return false;
                if (cons instanceof mindustry.world.consumers.ConsumeLiquids ls) for (var st:ls.liquids) if (b.liquids.get(st.liquid)<powerOnFill*b.block.liquidCapacity) return false;
            }
        }
        return true;
    }

    public void beforeFrame() {
        if (!powerLinked && powerSource!=null && (gameTicks>=powerOnTick || powerOnFill>0 && inputsFilled())) linkPower();
        for (int i=0;i<storage.size();i++) {
            Building s=storage.get(i);
            Item[] items=storageItems.get(i); int[] level=storageLevels.get(i);
            for (int k=0;k<items.length;k++) { int room=level[k]-s.items.get(items[k]); if (room>0) s.items.add(items[k],room); }
        }
        for (Input in:inputs) {
            if (in.source) {
                // ItemSourceBuild.updateTile: counter += delta; one event per 60/itemsPerSecond ticks:
                // items.set(item,1); dump(item); items.set(item,0). The cap admits an event per unit of credit.
                int native_=((mindustry.world.blocks.sandbox.ItemSource)in.building.block).itemsPerSecond;
                float limit=60f/native_;
                in.counter+=arc.util.Time.delta;
                while (in.counter>=limit) {
                    in.counter-=limit;
                    if (in.rate<native_) { in.credit+=in.rate/native_; if (in.credit+1e-9<1) continue; in.credit-=1; }
                    in.building.items.set(in.item,1);
                    if (in.building.dump(in.item)) in.supplied++;
                    in.building.items.set(in.item,0);
                }
            } else if (in.item!=null) {
                in.credit+=in.rate*arc.util.Time.delta/60d; int budget=(int)Math.floor(in.credit+1e-9); in.credit=Math.max(0,in.credit-budget);
                int n=Math.min(budget,in.building.getMaximumAccepted(in.item)-in.building.items.get(in.item));
                if (n>0) { in.building.items.add(in.item,n); in.supplied+=n; }
            } else {
                float n=(float)Math.min(in.rate*arc.util.Time.delta/60d,in.building.block.liquidCapacity-in.building.liquids.get(in.liquid));
                if (n>0) { in.building.liquids.add(in.liquid,n); in.supplied+=n; }
            }
        }
        for (LiquidFeed feed:liquidFeeds) feed(feed);
        gameTicks+=arc.util.Time.delta;
    }

    /** Native LiquidSource until the first schedule entry; then the scheduled rate feeds its dump receivers (no bank). */
    private void feed(LiquidFeed feed) {
        var source=(mindustry.world.blocks.sandbox.LiquidSource.LiquidSourceBuild)feed.building;
        while (feed.step+1<feed.schedule.length && gameTicks>=feed.schedule[feed.step+1][0]) {
            feed.step++;
            source.source=feed.schedule[feed.step][1]<0 ? feed.liquid : null;
        }
        if (feed.step<0 || feed.schedule[feed.step][1]<0) return;
        if (feed.level) {
            double fill=feed.schedule[feed.step][1];
            for (Building next:source.proximity) {
                Building to=next.getLiquidDestination(source,feed.liquid);
                if (to==null || !to.block.hasLiquids || to.liquids==null || !to.acceptLiquid(source,feed.liquid)) continue;
                double ofract=to.liquids.get(feed.liquid)/to.block.liquidCapacity;
                float n=(float)Math.min((fill-ofract)*(feed.exact ? to.block.liquidCapacity : source.block.liquidCapacity/2d),to.block.liquidCapacity-to.liquids.get(feed.liquid));
                if (n>0) { to.handleLiquid(source,feed.liquid,n); feed.supplied+=n; }
            }
            return;
        }
        double budget=feed.schedule[feed.step][1]*arc.util.Time.delta/60d;
        List<Building> open=new ArrayList<>();
        for (Building next:source.proximity) {
            Building to=next.getLiquidDestination(source,feed.liquid);
            if (to!=null && to.block.hasLiquids && to.liquids!=null && to.acceptLiquid(source,feed.liquid) && !open.contains(to)) open.add(to);
        }
        for (int i=0;i<open.size() && budget>0;i++) {
            Building to=open.get(i);
            float n=(float)Math.min(budget/(open.size()-i),to.block.liquidCapacity-to.liquids.get(feed.liquid));
            if (n>0) { to.handleLiquid(source,feed.liquid,n); budget-=n; feed.supplied+=n; }
        }
    }

    public void afterFrame() {
        for (Sink s:itemSinks) {
            double budget=Double.POSITIVE_INFINITY;
            if (s.rate!=null) { s.credit+=s.rate*arc.util.Time.delta*scale.applyAsDouble(s.building)/60d; budget=Math.floor(s.credit+1e-9); s.credit=Math.max(0,s.credit-budget); }
            for (Item item:Vars.content.items()) {
                if (budget<=0) break;
                if (s.retained.contains(item) && !s.keep.containsKey(item)) continue;   // keep overrides refill retention
                int n=(int)Math.min(s.building.items.get(item)-s.keep.getOrDefault(item,0),budget);
                if (n>0) { s.items[item.id]+=n; s.building.items.remove(item,n); budget-=n; }
            }
        }
        for (Sink s:liquidSinks) {
            double budget=s.rate==null ? Double.POSITIVE_INFINITY : s.rate*arc.util.Time.delta*scale.applyAsDouble(s.building)/60d;
            double want=budget;
            for (Liquid liquid:Vars.content.liquids()) {
                if (budget<=0) break;
                float a=(float)Math.min(s.building.liquids.get(liquid),budget);
                if (a>0) {
                    float before=s.building.liquids.get(liquid);
                    if (s.building.liquids instanceof LiquidLedger.Metered m) m.fixtureRemove(liquid,a); else s.building.liquids.remove(liquid,a);
                    double removed=(double)before-s.building.liquids.get(liquid);
                    s.liquids[liquid.id]+=removed; budget-=removed;
                }
            }
            if (s.rate!=null && budget>want*1e-4+1e-6) s.shortTicks+=arc.util.Time.delta;
        }
    }

    /** Contract sources and sinks, excluded from the steady-production inventory scope. */
    public Set<Building> contractEndpoints() {
        Set<Building> result=Collections.newSetFromMap(new IdentityHashMap<>());
        result.addAll(storage); itemSinks.forEach(s->result.add(s.building)); liquidSinks.forEach(s->result.add(s.building));
        inputs.forEach(i->result.add(i.building));
        for (Building b:buildings.values()) if (b.block instanceof mindustry.world.blocks.sandbox.ItemSource
            || b.block instanceof mindustry.world.blocks.sandbox.LiquidSource) result.add(b);
        return result;
    }

    public Map<String,Object> receipt() {
        List<Object> sinks=new ArrayList<>(), ports=new ArrayList<>();
        for (Sink s:itemSinks) { Map<String,Object> keep=new TreeMap<>(); s.keep.forEach((k,v) -> keep.put(k.name,v));
            sinks.add(RuntimeJson.map("building",s.id,"domain","item","ratePerSecond",s.rate,"keep",keep)); }
        for (Sink s:liquidSinks) sinks.add(RuntimeJson.map("building",s.id,"domain","liquid","ratePerSecond",s.rate));
        for (Input i:inputs) ports.add(RuntimeJson.map("building",i.id,"resource",i.item!=null ? i.item.name : i.liquid.name,"ratePerSecond",i.rate,
            "mode",i.source ? "capped-item-source" : "inventory"));
        for (LiquidFeed f:liquidFeeds) ports.add(RuntimeJson.map("building",f.id,"resource",f.liquid.name,"mode","scheduled-liquid-source","suppliedTotal",f.supplied));
        Map<String,Object> refill=new LinkedHashMap<>();
        for (int i=0;i<storage.size();i++) {
            Map<String,Object> levels=new LinkedHashMap<>(); Item[] items=storageItems.get(i);
            for (int k=0;k<items.length;k++) levels.put(items[k].name,storageLevels.get(i)[k]);
            refill.put(id(storage.get(i)),levels);
        }
        return RuntimeJson.map("storageRefill",refill,"sinks",sinks,"rateInputs",ports,"liquidPrefill",prefill,
            "liquidPrefillIncoming",RuntimeJson.map("registeredBeforeFill",prefillIncoming,"rule","linked senders registered in each prefilled bridge end's incoming before its liquid is written"),
            "power",powerSource==null ? "none" : powerPorts!=null ? "per-case power source linked to the ports "+powerPorts+" only (saved links applied)"
                + (powerOnTick>0 ? ", water first: linked at game tick "+poweredAtTick : "") : "per-case power source linked to this case only"
                + (powerOnTick>0 ? ", water first: linked at game tick "+poweredAtTick+" (inputs at "+powerOnFill+" or tick "+powerOnTick+")" : ""),
            "phases","refill+inputs+capped sources at frame start; sinks at frame end; unused service never banks");
    }

    private String id(Building b) { for (var e:buildings.entrySet()) if (e.getValue()==b) return e.getKey(); return "?"; }
    private Sink sink(JsonValue s) {
        if (s.isString()) return new Sink(s.asString(),require(s.asString()),null);
        String id=s.getString("building");
        Sink sink=new Sink(id,require(id),s.has("ratePerSecond") ? s.getDouble("ratePerSecond") : null);
        JsonValue keep=s.get("keep");
        if (keep!=null) for (JsonValue k:keep) {
            if (k.asInt()<0) throw new IllegalArgumentException("sink keep must be non-negative: "+id);
            sink.keep.put(item(k.name),k.asInt());
        }
        return sink;
    }
    Building require(String id) {
        Building b=buildings.get(id);
        if (b==null) throw new IllegalArgumentException("unknown fixture building "+id);
        return b;
    }
    static Item item(String name) { Item item=Vars.content.item(name); if (item==null) throw new IllegalArgumentException("unknown item "+name); return item; }
    static Liquid liquid(String name) { Liquid l=Vars.content.liquid(name); if (l==null) throw new IllegalArgumentException("unknown liquid "+name); return l; }
}
