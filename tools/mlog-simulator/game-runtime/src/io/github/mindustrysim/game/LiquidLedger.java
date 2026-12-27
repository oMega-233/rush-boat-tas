package io.github.mindustrysim.game;

import mindustry.Vars;
import mindustry.gen.Building;
import mindustry.type.Liquid;
import mindustry.world.blocks.liquid.LiquidRouter;
import mindustry.world.blocks.production.GenericCrafter;
import mindustry.world.blocks.production.Pump;
import mindustry.world.blocks.production.SolidPump;
import mindustry.world.blocks.sandbox.LiquidSource;
import mindustry.world.modules.LiquidModule;
import java.util.*;

/**
 * Per-case liquid ledger for any liquid, safe in shared worlds.
 *
 * Generalises NativeCoolantLedger's measured-deduction method without touching
 * global block content: each metered building gets its OWN LiquidModule
 * subclass instance, which delegates every call unchanged and records the exact
 * float amounts the game adds and removes. Roles come from the block itself:
 * a producer of L outputs L and does not accept it (all its gains of L are
 * production); a consumer of L consumes L and does not output it (its losses of
 * L, minus fixture drains, are ConsumeLiquid deductions); a LiquidSource's
 * losses are external supply. Liquids without a role are stock only.
 */
public final class LiquidLedger {
    /** Delegating module; a building's own instance, never shared content. */
    public static final class Metered extends LiquidModule {
        final double[] gained=new double[Vars.content.liquids().size], lost=new double[Vars.content.liquids().size];
        final double[] fixtureLost=new double[Vars.content.liquids().size];
        boolean fixture;
        LiquidWatch.Row watch;
        FlowProbe.Node tap;              // shortfall probe (J2): every native change, attributed by FlowProbe
        /** Record the native argument (remove passes its capped amount here), not the rounded stock change. */
        @Override public void add(Liquid liquid, float amount) {
            super.add(liquid,amount);
            if (watch!=null) watch.changed(liquid,amount,get(liquid));
            if (tap!=null) FlowProbe.event(tap,FlowProbe.LIQ+liquid.id,amount);
            if (amount>0) gained[liquid.id]+=amount;
            else if (amount<0) { lost[liquid.id]-=amount; if (fixture) fixtureLost[liquid.id]-=amount; }
        }
        /** Fixture removal (drains): counted apart from the building's own consumption. */
        public void fixtureRemove(Liquid liquid, float amount) {
            fixture=true;
            try { remove(liquid,amount); } finally { fixture=false; }
        }
    }

    public enum Role { PRODUCER, CONSUMER, SOURCE }

    private final Map<String,Building> buildings;
    private final Set<Building> excluded;
    private final Map<String,Metered> metered=new LinkedHashMap<>();
    private final Map<String,Map<Liquid,Role>> roles=new LinkedHashMap<>();

    /** Install meters on a case's liquid producers, consumers and sources before any stock is present. */
    public LiquidLedger(Map<String,Building> buildings, Collection<Building> stockExcluded) {
        this.buildings=buildings;
        this.excluded=Collections.newSetFromMap(new IdentityHashMap<>()); excluded.addAll(stockExcluded);
        buildings.forEach((id,b) -> {
            if (b.liquids==null) return;
            Map<Liquid,Role> own=new LinkedHashMap<>();
            for (Liquid liquid:Vars.content.liquids()) {
                Role role=role(b,liquid);
                if (role!=null) own.put(liquid,role);
            }
            if (own.isEmpty()) return;
            metered.put(id,meter(b)); roles.put(id,own);
        });
    }

    static Role role(Building b, Liquid liquid) {
        if (b.block instanceof LiquidSource) return Role.SOURCE;
        if (b.block instanceof LiquidRouter) return null;
        // Pumps (including solid pumps such as water extractors) never accept liquid: every gain is pumped output.
        if (b.block instanceof Pump) return b.block instanceof SolidPump solid && solid.result!=liquid ? null : Role.PRODUCER;
        boolean outputs=b.block instanceof GenericCrafter crafter && crafter.outputLiquids!=null
            && Arrays.stream(crafter.outputLiquids).anyMatch(s -> s.liquid==liquid);
        boolean consumes=b.block.consumesLiquid(liquid);
        if (outputs && !consumes) return Role.PRODUCER;
        if (consumes && !outputs) return Role.CONSUMER;
        return null;
    }

    /** Replace a building's own module by a metered one; stock is copied once. */
    public static Metered meter(Building b) {
        if (b.liquids instanceof Metered m) return m;
        Metered m=new Metered();
        for (Liquid liquid:Vars.content.liquids()) {
            float amount=b.liquids.get(liquid);
            if (amount!=0) m.set(liquid,amount);
        }
        b.liquids=m; return m;
    }

    public Metered metered(String id) { return metered.get(id); }
    public Role role(String id, Liquid liquid) { var own=roles.get(id); return own==null ? null : own.get(liquid); }

    /** Cumulative counters; diff two of them for a window. */
    public static final class Mark {
        final double[] stock, sourced, produced, consumed, fixtureDrained;
        Mark(int n) { stock=new double[n]; sourced=new double[n]; produced=new double[n]; consumed=new double[n]; fixtureDrained=new double[n]; }
    }

    public Mark mark() {
        int n=Vars.content.liquids().size; Mark mark=new Mark(n);
        for (Building b:buildings.values()) if (b.liquids!=null && !excluded.contains(b) && !(b.block instanceof LiquidSource))
            for (int i=0;i<n;i++) mark.stock[i]+=b.liquids.get(Vars.content.liquid(i));
        metered.forEach((id,m) -> roles.get(id).forEach((liquid,role) -> {
            int i=liquid.id;
            switch (role) {
                case SOURCE -> mark.sourced[i]+=m.lost[i];
                case PRODUCER -> mark.produced[i]+=m.gained[i];
                case CONSUMER -> mark.consumed[i]+=m.lost[i]-m.fixtureLost[i];
            }
        }));
        return mark;
    }

    /** Window balance per liquid: stock change = sourced + supplied + produced - consumed - drained + residual. */
    public static Map<String,Object> window(Mark a, Mark b, double[] supplied, double[] drained) {
        Map<String,Object> result=new TreeMap<>();
        for (Liquid liquid:Vars.content.liquids()) {
            int i=liquid.id;
            double sourced=b.sourced[i]-a.sourced[i], produced=b.produced[i]-a.produced[i], consumed=b.consumed[i]-a.consumed[i];
            double in=supplied==null ? 0 : supplied[i], out=drained==null ? 0 : drained[i];
            if (a.stock[i]==0 && b.stock[i]==0 && sourced==0 && produced==0 && consumed==0 && in==0 && out==0) continue;
            result.put(liquid.name,RuntimeJson.map("initialStock",a.stock[i],"finalStock",b.stock[i],"sourced",sourced,
                "supplied",in,"produced",produced,"consumed",consumed,"drained",out,
                "balanceResidual",b.stock[i]-a.stock[i]-(sourced+in+produced-consumed-out)));
        }
        return result;
    }

    public Map<String,Object> receipt() {
        Map<String,Object> meters=new LinkedHashMap<>();
        roles.forEach((id,own) -> { Map<String,Object> r=new TreeMap<>(); own.forEach((l,role) -> r.put(l.name,role.name())); meters.put(id,r); });
        return RuntimeJson.map("method","Per-building delegating LiquidModule instances record exact native add/remove amounts; "
            + "producer gains = production, consumer losses minus fixture drains = ConsumeLiquid deductions, LiquidSource losses = supply. "
            + "No block content is modified. Float rounding may leave a small residual.","roles",meters);
    }
}
