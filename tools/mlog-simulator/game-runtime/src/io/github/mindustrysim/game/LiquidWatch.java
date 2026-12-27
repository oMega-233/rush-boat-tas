package io.github.mindustrysim.game;

import mindustry.Vars;
import mindustry.gen.Building;
import mindustry.type.Liquid;
import mindustry.world.blocks.sandbox.LiquidSource;
import java.util.*;
import java.util.function.DoubleSupplier;

/**
 * Read-only liquid level receipts of one case: every change of a building's stock is observed through its
 * own delegating module (LiquidLedger.Metered), so a window's minimum is the true instantaneous minimum,
 * also inside a frame. A carrier (a building without a producer/consumer role) also logs when a liquid
 * other than the one it first held enters it. No game state is modified.
 */
public final class LiquidWatch {
    static final class Row {
        final String id; final Building building; final boolean carrier; final double[] clock;
        final int n=Vars.content.liquids().size;
        final float[] frameMin=new float[n], frameMax=new float[n], min=new float[n], max=new float[n];
        final double[] sumEnd=new double[n], sumFrameMin=new double[n];
        final boolean[] seen=new boolean[n];
        int first=-1; long frames; boolean planned;
        final List<Object> entries=new ArrayList<>();
        Row(String id, Building b, boolean carrier, double[] clock) { this.id=id; building=b; this.carrier=carrier; this.clock=clock; reset(); }
        void reset() {
            frames=0; Arrays.fill(sumEnd,0); Arrays.fill(sumFrameMin,0);
            for (int i=0;i<n;i++) { min[i]=Float.POSITIVE_INFINITY; max[i]=0f; }
        }
        void beforeFrame() { for (int i=0;i<n;i++) frameMin[i]=frameMax[i]=building.liquids.get(Vars.content.liquid(i)); }
        void changed(Liquid liquid, float amount, float now) {
            int i=liquid.id;
            if (now<frameMin[i]) frameMin[i]=now;
            if (now>frameMax[i]) frameMax[i]=now;
            if (amount>0 && carrier) {
                if (first<0) first=i;
                else if (i!=first && !seen[i]) {
                    seen[i]=true;
                    entries.add(RuntimeJson.map("building",id,"block",building.block.name,"held",Vars.content.liquid(first).name,"planned",planned,
                        "heldAmount",(double)building.liquids.get(Vars.content.liquid(first)),"entered",liquid.name,"gameTick",clock[0]));
                }
            }
        }
        void afterFrame() {
            frames++;
            for (int i=0;i<n;i++) {
                if (frameMin[i]<min[i]) min[i]=frameMin[i];
                if (frameMax[i]>max[i]) max[i]=frameMax[i];
                sumFrameMin[i]+=frameMin[i]; sumEnd[i]+=building.liquids.get(Vars.content.liquid(i));
            }
        }
        Map<String,Object> flush() {
            Map<String,Object> liquids=new TreeMap<>();
            for (int i=0;i<n;i++) if (frames>0 && max[i]>0) liquids.put(Vars.content.liquid(i).name,List.of((double)min[i],sumFrameMin[i]/frames,sumEnd[i]/frames,(double)max[i],
                (double)building.liquids.get(Vars.content.liquid(i))));
            Map<String,Object> row=RuntimeJson.map("block",building.block.name,"capacity",(double)building.block.liquidCapacity,"carrier",carrier,
                "current",building.liquids.current().name,"liquids",liquids);
            if (building.items!=null) {
                Map<String,Object> items=new TreeMap<>();
                for (mindustry.type.Item item:Vars.content.items()) if (building.items.get(item)>0) items.put(item.name,building.items.get(item));
                row.put("items",items);
            }
            row.put("efficiency",(double)building.efficiency);
            reset();
            return row;
        }
    }

    private final Map<String,Row> rows=new LinkedHashMap<>();
    private final DoubleSupplier ticks;
    private final double[] clock=new double[1];

    /** After the ledger and the prefill: a carrier's first held liquid is what it holds now. */
    public LiquidWatch(Map<String,Building> buildings, DoubleSupplier ticks) { this(buildings,ticks,Map.of()); }

    /** As above; a carrier named in ``plan`` (building id -> liquid name, the liquid its layout plans for it) starts
     *  from its planned liquid, so its first entry of any other liquid is logged even when that one arrives first. */
    public LiquidWatch(Map<String,Building> buildings, DoubleSupplier ticks, Map<String,String> plan) {
        this.ticks=ticks;
        plan.forEach((id,name) -> {
            if (!buildings.containsKey(id)) throw new IllegalArgumentException("liquidPlan: unknown building "+id);
            if (Vars.content.liquid(name)==null) throw new IllegalArgumentException("liquidPlan: unknown liquid "+name);
        });
        buildings.forEach((id,b) -> {
            if (b.liquids==null || b.block instanceof LiquidSource) return;
            boolean role=false;
            for (Liquid liquid:Vars.content.liquids()) role|=LiquidLedger.role(b,liquid)!=null;
            Row row=new Row(id,b,!role,clock);
            if (row.carrier && plan.containsKey(id)) { row.first=Vars.content.liquid(plan.get(id)).id; row.planned=true; }
            for (Liquid liquid:Vars.content.liquids()) if (b.liquids.get(liquid)>0 && row.first<0) row.first=liquid.id;
            LiquidLedger.meter(b).watch=row;
            rows.put(id,row);
        });
    }
    public void beforeFrame() { clock[0]=ticks.getAsDouble(); rows.values().forEach(Row::beforeFrame); }
    public void afterFrame() { rows.values().forEach(Row::afterFrame); }
    /** Per building: block, capacity, last-touched liquid, per liquid [min, mean frame min, mean frame end, max, now]. Resets the window. */
    public Map<String,Object> flush() {
        Map<String,Object> result=new LinkedHashMap<>();
        rows.forEach((id,row) -> result.put(id,row.flush()));
        return result;
    }
    /** Foreign-liquid entries into carriers, earliest first. */
    public List<Object> entries() {
        List<Object> all=new ArrayList<>();
        rows.values().forEach(r -> all.addAll(r.entries));
        all.sort(Comparator.comparingDouble(e -> (double)((Map<?,?>)e).get("gameTick")));
        return all;
    }
}
