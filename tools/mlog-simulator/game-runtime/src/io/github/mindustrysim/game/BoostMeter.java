package io.github.mindustrysim.game;

import mindustry.Vars;
import mindustry.gen.Building;
import mindustry.world.blocks.defense.OverdriveProjector;
import java.lang.reflect.Field;
import java.util.*;

/**
 * The time scale each building actually ran its update with, frame by frame (overdrive). Building.update first
 * subtracts Time.delta from timeScaleDuration and resets timeScale to 1 at <= 0, then runs updateTile; a projector
 * refreshes blocks in range with applyBoost(realBoost, reload + 1) (BuildingComp.update, OverdriveProjector.updateTile).
 * From (timeScale, duration) before and after the frame:
 * - duration - delta > 0 before: the building kept its boost: the scale before the frame;
 * - otherwise it would expire: it used the boost only if a projector refreshed it earlier in the same frame, which
 *   leaves 0 < duration < reload + 1 after the frame (refreshed after its update: exactly reload + 1; none: <= 0).
 * used(b) is this frame's scale (1 for an unboosted world), ticks(b) the sum of scale x delta: the game ticks the
 * building's updateTile advanced, which full-rate production and consumption are proportional to.
 */
public final class BoostMeter {
    private static final Field DURATION=field("timeScaleDuration");
    private static final float REFRESH=refresh();
    private final Building[] buildings;
    private final float[] scale, duration, used;
    private final double[] ticks;
    private final IdentityHashMap<Building,Integer> index=new IdentityHashMap<>();

    public BoostMeter(Collection<Building> tracked) {
        buildings=tracked.toArray(new Building[0]);
        scale=new float[buildings.length]; duration=new float[buildings.length]; used=new float[buildings.length];
        ticks=new double[buildings.length];
        for (int i=0;i<buildings.length;i++) { index.put(buildings[i],i); used[i]=1f; }
    }

    public void beforeFrame() {
        for (int i=0;i<buildings.length;i++) { scale[i]=buildings[i].timeScale(); duration[i]=duration(buildings[i]); }
    }

    public void afterFrame() {
        float delta=arc.util.Time.delta;
        for (int i=0;i<buildings.length;i++) {
            float u;
            if (duration[i]-delta>0f) u=scale[i];
            else {
                float after=duration(buildings[i]);
                u=after>0f && after<REFRESH-1e-3f ? buildings[i].timeScale() : 1f;
            }
            used[i]=u; ticks[i]+=u*(double)delta;
        }
    }

    /** This frame's scale of a tracked building (1 when untracked). */
    public double used(Building b) { Integer i=index.get(b); return i==null ? 1.0 : used[i]; }
    /** Index of a tracked building (-1: untracked) and this frame's scale by index (no per-frame identity lookup). */
    public int indexOf(Building b) { Integer i=index.get(b); return i==null ? -1 : i; }
    public double used(int i) { return used[i]; }
    /** Cumulative scaled ticks of a tracked building. */
    public double ticks(Building b) { Integer i=index.get(b); return i==null ? 0.0 : ticks[i]; }

    static float duration(Building b) {
        try { return DURATION.getFloat(b); } catch (IllegalAccessException e) { throw new IllegalStateException(e); }
    }
    static Field field(String name) {
        for (Class<?> c=Building.class;c!=null;c=c.getSuperclass()) {
            try { Field f=c.getDeclaredField(name); f.setAccessible(true); return f; } catch (NoSuchFieldException ignored) { }
        }
        throw new IllegalStateException("Building has no field "+name);
    }
    static float refresh() {
        float r=0f;
        for (var block:Vars.content.blocks()) if (block instanceof OverdriveProjector p) r=Math.max(r,p.reload+1f);
        return r;
    }
}
