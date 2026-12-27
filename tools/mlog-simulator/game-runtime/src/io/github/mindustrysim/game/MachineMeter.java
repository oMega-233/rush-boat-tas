package io.github.mindustrysim.game;

import arc.util.Time;
import mindustry.Vars;
import mindustry.gen.Building;
import mindustry.type.*;
import mindustry.world.blocks.power.ConsumeGenerator;
import mindustry.world.blocks.power.PowerGenerator;
import mindustry.world.blocks.production.AttributeCrafter;
import mindustry.world.blocks.production.Drill;
import mindustry.world.blocks.production.Fracker;
import mindustry.world.blocks.production.GenericCrafter;
import mindustry.world.blocks.production.GenericCrafter.GenericCrafterBuild;
import mindustry.world.blocks.production.SolidPump;
import mindustry.world.consumers.*;
import java.util.*;

/**
 * One per-machine record for every production machine of a case: crafters (GenericCrafter and subclasses), solid pumps
 * (water extractor, Fracker = oil extractor), drills and power generators (PowerGenerator blocks). Read-only: every
 * value is read from the game's own fields after the frame (no update bracketing, no module taps, no block content or
 * build type replaced).
 *
 * Every frame (game ticks = sum of Time.delta):
 * - output: crafter crafts (the native progress %= 1 wrap), items = crafts x recipe stack (UNKNOWN null where the
 *   game scales outputs), liquids = LiquidLedger producer gains; solid pump liquid gains; Fracker item uses (the
 *   accumulator wrap); drill items mined (the progress wrap: round((p0 + increment - p1) / delay) after
 *   Drill.updateTile's increment = delta x timeScale x dominantItems x lerp(1, liquidBoostIntensity, optional) x
 *   efficiency x warmup, exact also when one update passes several delays); generator power produced
 *   (getPowerProduction() x delta x scale, as PowerGraph.getPowerProduced: powerProduction x productionEfficiency while
 *   enabled) and, for ConsumeGenerators, items burned (generateTime rose: an item was consumed in this update);
 * - expected: the same machine never limited at its measured update scale (BoostMeter): crafter crafts
 *   delta x scale x efficiencyScale / craftTime, pump pumpAmount x fraction x delta x scale, drill
 *   delta x scale x dominantItems x lerp(1, boost, optional) / drillTime, generator powerProduction x delta x scale
 *   (burns delta x scale / (itemDuration x itemDurationMultiplier) for a ConsumeGenerator with items);
 * - legacy crafter input counters (final_judge): shortTicks (potentialEfficiency < 1), lostTicks (sum of
 *   1 - potentialEfficiency), blockedTicks (inputs met, efficiency 0);
 * - activeTicks (pump lastPump > 0, drill lastDrillSpeed > 0, crafter and generator efficiency > 0), efficiencyTicks,
 *   optionalTicks.
 * State (every ``interval`` frames, weight = the ticks since the previous sample; interval 0 = off): the gate the game
 * applied in this frame's updateConsumption, from the fields it left (BuildingComp.updateConsumption): not limited iff
 * enabled, potentialEfficiency 1 (every non-optional consumer satisfied) and efficiency > 0 (shouldConsume and
 * productionValid held). A limited sample is named post-frame: "disabled"; "output-blocked" / "production-invalid" when
 * the gate was closed (efficiency 0 with potentialEfficiency > 0, or shouldConsume / productionValid false now);
 * per non-optional consumer the game reported short (potentialEfficiency < 1): "item:X" for a stack below its amount
 * before or after the frame, "liquid:Y", "power", else the consumer class; "transient" when the frame's stocks no
 * longer show which input was short. notLimitedExceptPower: gate open and power the only short consumer.
 * Hot path: arrays only, no lambdas, maps or string building (identity-hash neutral: see SharedWorldCli).
 */
public final class MachineMeter {
    static final int CRAFTER=0, PUMP=1, DRILL=2, GENERATOR=3;
    static final String[] KINDS={"crafter","pump","drill","generator"};
    // cumulative slots per machine
    static final int TICKS=0, SAMPLED=1, NOT_LIMITED=2, NOT_LIMITED_EXCEPT_POWER=3, LOST=4, SHORT=5, BLOCKED=6, ACTIVE=7,
        EFFICIENCY=8, OPTIONAL=9, COUNT=10, EXPECTED=11, POWER=12, EXPECTED_COUNT=13, SLOTS=14;
    // fixed labels; consumer labels follow
    static final int DISABLED=0, OUTPUT_BLOCKED=1, PRODUCTION_INVALID=2, TRANSIENT=3, FIXED=4;
    static final String[] FIXED_LABELS={"disabled","output-blocked","production-invalid","transient"};

    static final class Machine {
        final String id; final Building b; final int kind; final int boost; final LiquidLedger.Metered meter;
        final Consume[] cons; final int[] first, count;      // label index range per non-optional consumer
        final String[] labels; final boolean[] power;
        final Item[] items; final float[] amounts; final int[] stockAt;   // tracked input stacks (items, liquids)
        final Liquid[] liquids;
        final double[] v=new double[SLOTS]; final double[] limits;
        final float[] pre;                                    // pre-frame stock of each tracked stack
        float before;
        Machine(String id, Building b, int kind, int boost, LiquidLedger.Metered meter) {
            this.id=id; this.b=b; this.kind=kind; this.boost=boost; this.meter=meter;
            Consume[] all=b.block.nonOptionalConsumers; cons=all; first=new int[all.length]; count=new int[all.length];
            List<String> names=new ArrayList<>(Arrays.asList(FIXED_LABELS)); List<Boolean> pw=new ArrayList<>();
            for (int i=0;i<FIXED;i++) pw.add(false);
            List<Item> it=new ArrayList<>(); List<Liquid> lq=new ArrayList<>(); List<Float> am=new ArrayList<>();
            for (int k=0;k<all.length;k++) {
                Consume c=all[k]; first[k]=names.size();
                if (c instanceof ConsumeItems ci) for (ItemStack s:ci.items) { names.add("item:".concat(s.item.name)); pw.add(false); it.add(s.item); lq.add(null); am.add((float)s.amount); }
                else if (c instanceof ConsumeLiquid cl) { names.add("liquid:".concat(cl.liquid.name)); pw.add(false); it.add(null); lq.add(cl.liquid); am.add(cl.amount); }
                else if (c instanceof ConsumeLiquids cl) for (LiquidStack s:cl.liquids) { names.add("liquid:".concat(s.liquid.name)); pw.add(false); it.add(null); lq.add(s.liquid); am.add(s.amount); }
                else { names.add(label(c)); pw.add(c instanceof ConsumePower); it.add(null); lq.add(null); am.add(0f); }
                count[k]=names.size()-first[k];
            }
            labels=names.toArray(new String[0]); power=new boolean[labels.length];
            for (int i=0;i<labels.length;i++) power[i]=pw.get(i);
            items=new Item[labels.length]; liquids=new Liquid[labels.length]; amounts=new float[labels.length]; stockAt=new int[labels.length];
            for (int i=FIXED;i<labels.length;i++) { items[i]=it.get(i-FIXED); liquids[i]=lq.get(i-FIXED); amounts[i]=am.get(i-FIXED); }
            limits=new double[labels.length]; pre=new float[labels.length];
        }
    }

    private final List<Machine> machines=new ArrayList<>();
    private final BoostMeter boost;
    final int interval;
    private long frame; private double pending;

    /** ``interval``: state sample period in frames (0: state off, counting only). ``boost``: the case's BoostMeter
     *  (its afterFrame runs first; null: scale 1). */
    public MachineMeter(Map<String,Building> buildings, LiquidLedger ledger, BoostMeter boost, int interval) {
        this.boost=boost; this.interval=Math.max(0,interval);
        new Mark(0);     // load Mark with the meter (class loads draw identity hashes: keep them at instrument time)
        for (Map.Entry<String,Building> e:buildings.entrySet()) {
            Building b=e.getValue();
            int kind=b instanceof GenericCrafterBuild ? CRAFTER : b instanceof SolidPump.SolidPumpBuild ? PUMP : b instanceof Drill.DrillBuild ? DRILL
                : b.block instanceof PowerGenerator ? GENERATOR : -1;   // block first: no build class resolved in other cases
            if (kind<0) continue;
            machines.add(new Machine(e.getKey(),b,kind,boost==null ? -1 : boost.indexOf(b),ledger==null ? null : ledger.metered(e.getKey())));
        }
    }

    boolean sampling() { return interval>0 && frame%interval==0; }

    public void beforeFrame() {
        boolean s=sampling();
        for (int i=0;i<machines.size();i++) {
            Machine m=machines.get(i); Building b=m.b;
            m.before=b instanceof GenericCrafterBuild c ? c.progress : b instanceof Fracker.FrackerBuild f ? f.accumulator
                : b instanceof Drill.DrillBuild d ? d.progress : m.kind==GENERATOR ? ((PowerGenerator.GeneratorBuild)b).generateTime : 0f;
            if (s) for (int k=FIXED;k<m.labels.length;k++) {
                if (m.items[k]!=null) m.pre[k]=b.items==null ? 0 : b.items.get(m.items[k]);
                else if (m.liquids[k]!=null) m.pre[k]=b.liquids==null ? 0 : b.liquids.get(m.liquids[k]);
            }
        }
    }

    public void afterFrame() {
        double d=Time.delta; pending+=d;
        boolean s=sampling(); double w=pending; if (s) pending=0;
        for (int i=0;i<machines.size();i++) {
            Machine m=machines.get(i); Building b=m.b; double[] v=m.v;
            double scale=m.boost<0 ? 1.0 : boost.used(m.boost), t=d*scale;
            v[TICKS]+=d; v[EFFICIENCY]+=b.efficiency*d; v[OPTIONAL]+=b.optionalEfficiency*d;
            if (m.kind==CRAFTER) {
                var c=(GenericCrafterBuild)b; GenericCrafter block=(GenericCrafter)b.block;
                if (c.progress<m.before) v[COUNT]++;
                if (b.efficiency>0f) v[ACTIVE]+=d;
                v[EXPECTED]+=t*b.efficiencyScale()/block.craftTime;
                if (b.enabled) {
                    if (b.potentialEfficiency<1f-1e-6f) { v[SHORT]+=d; v[LOST]+=(1f-Math.max(0f,b.potentialEfficiency))*d; }
                    else if (b.efficiency<=0f) v[BLOCKED]+=d;
                }
            } else if (m.kind==PUMP) {
                var p=(SolidPump.SolidPumpBuild)b; SolidPump block=(SolidPump)b.block;
                if (p.lastPump>0f) v[ACTIVE]+=d;
                if (b instanceof Fracker.FrackerBuild f && f.accumulator<m.before) v[COUNT]++;
                v[EXPECTED]+=block.pumpAmount*Math.max(p.validTiles+p.boost+(block.attribute==null ? 0f : block.attribute.env()),0f)*t;
            } else if (m.kind==GENERATOR) {
                var g=(PowerGenerator.GeneratorBuild)b; PowerGenerator block=(PowerGenerator)b.block;
                if (b.efficiency>0f) v[ACTIVE]+=d;
                v[POWER]+=g.getPowerProduction()*t; v[EXPECTED]+=block.powerProduction*t;
                if (block.hasItems && b instanceof ConsumeGenerator.ConsumeGeneratorBuild c) {
                    if (g.generateTime>m.before) v[COUNT]++;
                    v[EXPECTED_COUNT]+=t/(((ConsumeGenerator)block).itemDuration*c.itemDurationMultiplier);
                }
            } else {
                var dr=(Drill.DrillBuild)b; Drill block=(Drill)b.block;
                if (dr.lastDrillSpeed>0f) v[ACTIVE]+=d;
                if (dr.dominantItem!=null) {
                    float delay=block.getDrillTime(dr.dominantItem);
                    double boostSpeed=arc.math.Mathf.lerp(1f,block.liquidBoostIntensity,b.optionalEfficiency);
                    v[EXPECTED]+=t*dr.dominantItems*boostSpeed/delay;
                    if (dr.lastDrillSpeed>0f) {      // the mining branch ran this update
                        double increment=d*b.timeScale()*dr.dominantItems*boostSpeed*b.efficiency*dr.warmup;
                        long n=Math.round((m.before+increment-dr.progress)/delay);
                        if (n>0) v[COUNT]+=n;
                    }
                }
            }
            if (s) sample(m,w);
        }
        if (interval>0) frame++;
    }

    /** One state sample of a machine after its update this frame (class docstring). */
    static void sample(Machine m, double w) {
        Building b=m.b; double[] v=m.v;
        v[SAMPLED]+=w;
        if (!b.enabled) { m.limits[DISABLED]+=w; return; }
        float pot=b.potentialEfficiency, eff=b.efficiency;
        if (pot>=1f-1e-6f && eff>0f) { v[NOT_LIMITED]+=w; v[NOT_LIMITED_EXCEPT_POWER]+=w; return; }
        boolean gateClosed=pot>1e-6f ? eff<=0f : !(b.shouldConsume() && b.productionValid());
        boolean nonPower=false;
        if (pot<1f-1e-6f) {
            boolean any=false;
            float e=b.efficiency, oe=b.optionalEfficiency; b.efficiency=b.optionalEfficiency=1f;   // as updateConsumption
            try {
                for (int k=0;k<m.cons.length;k++) {
                    Consume c=m.cons[k]; int f=m.first[k];
                    if (c instanceof ConsumeItems ci) {
                        if (b.consumeTriggerValid()) continue;
                        float mul=ci.multiplier.get(b);
                        for (int j=f;j<f+m.count[k];j++) {
                            int need=Math.round(m.amounts[j]*mul);
                            if (m.pre[j]<need || b.items.get(m.items[j])<need) { m.limits[j]+=w; any=true; nonPower=true; }
                        }
                    } else if (c instanceof ConsumeLiquids cl) {
                        float mul=cl.multiplier.get(b), ed=b.edelta()*b.efficiencyScale();
                        for (int j=f;j<f+m.count[k];j++) {
                            float need=m.amounts[j]*ed*mul;
                            if (m.pre[j]<need || b.liquids.get(m.liquids[j])<need) { m.limits[j]+=w; any=true; nonPower=true; }
                        }
                    } else if (c instanceof ConsumeLiquid cl) {
                        float need=cl.amount*b.edelta()*b.efficiencyScale()*cl.multiplier.get(b);
                        if (m.pre[f]<need || c.efficiency(b)<1f-1e-6f) { m.limits[f]+=w; any=true; nonPower=true; }
                    } else if (c.efficiency(b)<1f-1e-6f) {
                        m.limits[f]+=w; any=true; if (!m.power[f]) nonPower=true;
                    }
                }
            } finally { b.efficiency=e; b.optionalEfficiency=oe; }
            if (!any) { m.limits[TRANSIENT]+=w; nonPower=true; }
        }
        if (gateClosed) m.limits[!b.shouldConsume() || b.productionValid() ? OUTPUT_BLOCKED : PRODUCTION_INVALID]+=w;
        if (!gateClosed && !nonPower) v[NOT_LIMITED_EXCEPT_POWER]+=w;
    }

    static String label(Consume cons) {
        if (cons instanceof ConsumeLiquid l) return "liquid:".concat(l.liquid.name);
        if (cons instanceof ConsumeItems items && items.items.length==1) return "item:".concat(items.items[0].item.name);
        if (cons instanceof ConsumePower) return "power";
        return cons.getClass().getSimpleName();
    }

    // ---------------------------------------------------------------- marks and windows
    /** Cumulative values of every machine (v slots, limits, ledger liquid gains / losses). */
    public static final class Mark { final double[][] v, limits, gained, lost; Mark(int n) { v=new double[n][]; limits=new double[n][]; gained=new double[n][]; lost=new double[n][]; } }

    public Mark mark() {
        Mark k=new Mark(machines.size());
        for (int i=0;i<machines.size();i++) {
            Machine m=machines.get(i); k.v[i]=m.v.clone(); k.limits[i]=m.limits.clone();
            if (m.meter!=null) { k.gained[i]=m.meter.gained.clone(); k.lost[i]=new double[m.meter.lost.length];
                for (int j=0;j<k.lost[i].length;j++) k.lost[i][j]=m.meter.lost[j]-m.meter.fixtureLost[j]; }
        }
        return k;
    }

    static boolean scalesItems(GenericCrafter block) { return block instanceof AttributeCrafter a && a.outputScale>0f; }

    /** The one per-machine record of a window (keys in the class docstring; ticks are game ticks). */
    public Map<String,Object> window(Mark a, Mark z, LiquidLedger ledger) {
        Map<String,Object> out=new LinkedHashMap<>();
        for (int i=0;i<machines.size();i++) {
            Machine m=machines.get(i); double[] x=a.v[i], y=z.v[i];
            double ticks=y[TICKS]-x[TICKS]; if (ticks<=0) continue;
            double n=y[COUNT]-x[COUNT], exp=y[EXPECTED]-x[EXPECTED];
            Map<String,Object> limits=new TreeMap<>(); String top=null; double best=0;
            for (int j=0;j<m.labels.length;j++) { double t=z.limits[i][j]-a.limits[i][j]; if (t>0) { add(limits,m.labels[j],t); if (t>best) { best=t; top=m.labels[j]; } } }
            Map<String,Object> output=new TreeMap<>(), expected=new TreeMap<>(), consumed=new TreeMap<>();
            Map<String,Object> row=RuntimeJson.map("block",m.b.block.name,"kind",KINDS[m.kind],"ticks",ticks,
                "sampledTicks",y[SAMPLED]-x[SAMPLED],"notLimitedTicks",y[NOT_LIMITED]-x[NOT_LIMITED],
                "notLimitedExceptPowerTicks",y[NOT_LIMITED_EXCEPT_POWER]-x[NOT_LIMITED_EXCEPT_POWER],"limits",limits,"bindingLabel",top,
                "activeTicks",y[ACTIVE]-x[ACTIVE],"efficiencyTicks",y[EFFICIENCY]-x[EFFICIENCY],"output",output,"expected",expected);
            if (m.kind==CRAFTER) {
                GenericCrafter block=(GenericCrafter)m.b.block;
                row.put("crafts",(long)Math.round(n)); row.put("expectedCrafts",exp);
                if (block.outputItems!=null) for (ItemStack s:block.outputItems) {
                    if (!scalesItems(block)) { Object o=output.get(s.item.name); output.put(s.item.name,(o==null ? 0L : (Long)o)+(long)Math.round(n)*s.amount); }
                    add(expected,s.item.name,exp*s.amount);
                }
                if (block.outputLiquids!=null) for (LiquidStack s:block.outputLiquids) add(expected,s.liquid.name,exp*s.amount*block.craftTime);
                if (a.gained[i]!=null) for (Liquid l:Vars.content.liquids()) {
                    var role=ledger.role(m.id,l);
                    if (role==LiquidLedger.Role.PRODUCER) output.put(l.name,z.gained[i][l.id]-a.gained[i][l.id]);
                    else if (role==LiquidLedger.Role.CONSUMER) consumed.put(l.name,z.lost[i][l.id]-a.lost[i][l.id]);
                }
                row.put("consumed",consumed);
                row.put("shortTicks",y[SHORT]-x[SHORT]); row.put("lostTicks",y[LOST]-x[LOST]); row.put("blockedTicks",y[BLOCKED]-x[BLOCKED]);
            } else if (m.kind==PUMP) {
                Liquid l=((SolidPump)m.b.block).result;
                output.put(l.name,a.gained[i]==null ? 0.0 : z.gained[i][l.id]-a.gained[i][l.id]); expected.put(l.name,exp);
                if (m.b instanceof Fracker.FrackerBuild) { row.put("uses",n); for (Consume c:m.cons) if (c instanceof ConsumeItems ci) for (ItemStack s:ci.items) consumed.put(s.item.name,n*s.amount); }
                row.put("consumed",consumed);
            } else if (m.kind==GENERATOR) {
                output.put("power",y[POWER]-x[POWER]); expected.put("power",exp);
                row.put("powerProduction",(double)((PowerGenerator)m.b.block).powerProduction);
                row.put("burned",(long)Math.round(n)); row.put("expectedBurned",y[EXPECTED_COUNT]-x[EXPECTED_COUNT]);
                for (Consume c:m.cons) if (c instanceof ConsumeItems ci) for (ItemStack s:ci.items) add(consumed,s.item.name,n*s.amount);
                if (a.gained[i]!=null) for (Liquid l:Vars.content.liquids())
                    if (ledger.role(m.id,l)==LiquidLedger.Role.CONSUMER) consumed.put(l.name,z.lost[i][l.id]-a.lost[i][l.id]);
                row.put("consumed",consumed);
            } else {
                var dr=(Drill.DrillBuild)m.b;
                if (dr.dominantItem!=null) { output.put(dr.dominantItem.name,n); expected.put(dr.dominantItem.name,exp); }
                row.put("item",dr.dominantItem==null ? null : dr.dominantItem.name); row.put("itemCapacity",m.b.block.itemCapacity);
                row.put("optionalTicks",y[OPTIONAL]-x[OPTIONAL]);
            }
            out.put(m.id,row);
        }
        return out;
    }
    static void add(Map<String,Object> m, String k, double v) { Object o=m.get(k); m.put(k,(o==null ? 0.0 : (Double)o)+v); }

    // ---------------------------------------------------------------- legacy views (old receipt keys, same data)
    /** ``crafts`` {crafter: crafts} of a window record. */
    public static Map<String,Object> crafts(Map<String,Object> machines) {
        Map<String,Object> out=new LinkedHashMap<>();
        for (Map.Entry<String,Object> e:machines.entrySet()) { var r=(Map<String,Object>)e.getValue(); if ("crafter".equals(r.get("kind"))) out.put(e.getKey(),r.get("crafts")); }
        return out;
    }
    /** ``factories`` (former CraftCounter): block, crafts, producedItems (null when scaled), producedLiquids,
     *  consumedLiquids, inputs {shortTicks, lostTicks, blockedTicks, shortBy (input labels of the state samples)}. */
    public Map<String,Object> factories(Map<String,Object> machines) {
        Map<String,Object> out=new LinkedHashMap<>();
        for (Machine m:this.machines) {
            if (m.kind!=CRAFTER) continue;
            var r=(Map<String,Object>)machines.get(m.id); if (r==null) continue;
            GenericCrafter block=(GenericCrafter)m.b.block;
            Map<String,Object> items=new TreeMap<>(), liquids=new TreeMap<>(), by=new TreeMap<>();
            for (Map.Entry<String,Object> o:((Map<String,Object>)r.get("output")).entrySet()) (o.getValue() instanceof Long ? items : liquids).put(o.getKey(),o.getValue());
            if (block.outputItems!=null) for (ItemStack s:block.outputItems) items.putIfAbsent(s.item.name,0L);
            for (Map.Entry<String,Object> o:((Map<String,Object>)r.get("limits")).entrySet()) { String k=o.getKey();
                if (k.startsWith("item:") || k.startsWith("liquid:") || k.equals("power") || k.equals("transient")) by.put(k,o.getValue()); }
            Map<String,Object> row=RuntimeJson.map("block",block.name,"crafts",r.get("crafts"),"producedItems",scalesItems(block) ? null : items,
                "producedLiquids",liquids);
            if (m.meter!=null) row.put("consumedLiquids",r.get("consumed"));
            row.put("inputs",RuntimeJson.map("shortTicks",r.get("shortTicks"),"lostTicks",r.get("lostTicks"),"blockedTicks",r.get("blockedTicks"),"shortBy",by));
            out.put(m.id,row);
        }
        return out;
    }
    /** ``producers`` (former ProducerCounter): solid pumps and drills, per second and shares. */
    public static Map<String,Object> producers(Map<String,Object> machines) {
        Map<String,Object> out=new LinkedHashMap<>();
        for (Map.Entry<String,Object> e:machines.entrySet()) {
            var r=(Map<String,Object>)e.getValue(); String kind=(String)r.get("kind"); if ("crafter".equals(kind) || "generator".equals(kind)) continue;
            double ticks=((Number)r.get("ticks")).doubleValue(), sec=ticks/60.0;
            boolean drill="drill".equals(kind), fracker=!drill && r.containsKey("uses");
            double items=0;
            if (drill) for (Object v:((Map<String,Object>)r.get("output")).values()) items+=((Number)v).doubleValue();
            else if (fracker) items=((Number)r.get("uses")).doubleValue();
            Map<String,Object> row=RuntimeJson.map("block",r.get("block"),"seconds",sec,"activeShare",((Number)r.get("activeTicks")).doubleValue()/ticks,
                "meanEfficiency",((Number)r.get("efficiencyTicks")).doubleValue()/ticks,"itemsPerSecond",items/sec,
                "itemRole",drill ? "mined" : fracker ? "consumed" : "none");
            if (!drill) { var o=(Map<String,Object>)r.get("output"); String l=o.keySet().iterator().next(); row.put("liquid",l); row.put("liquidPerSecond",((Number)o.get(l)).doubleValue()/sec); }
            else { row.put("meanOptionalEfficiency",((Number)r.get("optionalTicks")).doubleValue()/ticks); row.put("item",r.get("item")); row.put("itemCapacity",r.get("itemCapacity")); }
            out.put(e.getKey(),row);
        }
        return out;
    }

    /** Native recipe per crafter, read from game content (per craft). */
    public Map<String,Object> recipes() {
        Map<String,Object> result=new LinkedHashMap<>();
        for (Machine m:machines) {
            if (m.kind!=CRAFTER) continue;
            GenericCrafter block=(GenericCrafter)m.b.block;
            List<Object> inputs=new ArrayList<>(), outputs=new ArrayList<>();
            for (Consume consume:block.consumers) {
                if (consume instanceof ConsumeItems items) for (ItemStack s:items.items) inputs.add(entry("item",s.item.name,s.amount));
                else if (consume instanceof ConsumeLiquid l) inputs.add(entry("liquid",l.liquid.name,l.amount*block.craftTime));
                else if (consume instanceof ConsumeLiquids ls) for (LiquidStack s:ls.liquids) inputs.add(entry("liquid",s.liquid.name,s.amount*block.craftTime));
            }
            if (block.outputItems!=null) for (ItemStack s:block.outputItems) outputs.add(entry("item",s.item.name,s.amount));
            if (block.outputLiquids!=null) for (LiquidStack s:block.outputLiquids) outputs.add(entry("liquid",s.liquid.name,s.amount*block.craftTime));
            result.put(m.id,RuntimeJson.map("block",block.name,"craftTimeTicks",block.craftTime,"inputs",inputs,"outputs",outputs,
                "itemOutputScaled",scalesItems(block)));
        }
        return result;
    }
    private static Map<String,Object> entry(String domain, String name, double amount) {
        return RuntimeJson.map("domain",domain,"name",name,"amount",amount);
    }
    public int size() { return machines.size(); }
    public int crafters() { int n=0; for (Machine m:machines) if (m.kind==CRAFTER) n++; return n; }
}
