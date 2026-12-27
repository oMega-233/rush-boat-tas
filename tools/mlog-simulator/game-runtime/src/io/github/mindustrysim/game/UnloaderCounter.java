package io.github.mindustrysim.game;

import mindustry.gen.Building;
import mindustry.world.blocks.storage.Unloader;
import java.util.*;

/**
 * Read-only trade counter per unloader: how many items it moved from which neighbour to which.
 * A trade lowers unloadTimer by one service period (Unloader.unloadAccumulate); with no trade the timer only
 * grows by delta() or is clamped to the period (never below the grown value minus half a period). So per frame
 * trades = round((before + delta() - after) / speed) when that exceeds one half, and dumpingFrom / dumpingTo are
 * the last trade's endpoints (exact for one trade per frame, the case while delta() < speed; a frame with more
 * trades is counted under its last pair and flagged in "multiFrames"). Per window: {"from>to": items}, keyed by
 * the case's building ids (block@x,y for unnamed ones). The moved item is the unloader's rotations after its update
 * (UnloaderBuild.updateTile sets rotations to the item it trades before trading; one item per update), counted per
 * "from>to>item" in itemMark/itemWindow. No game state is modified.
 */
public final class UnloaderCounter {
    static final class Row {
        final String id; final Unloader.UnloaderBuild building; float before;
        final Map<String,Long> moves=new TreeMap<>(), itemMoves=new TreeMap<>(); long multi;
        Row(String id, Unloader.UnloaderBuild b) { this.id=id; building=b; }
    }
    private final List<Row> rows=new ArrayList<>();
    private final Map<Building,String> ids=new IdentityHashMap<>();

    private final SupplyWatch watch;

    public UnloaderCounter(Map<String,Building> buildings) {
        this(buildings, null);
    }

    UnloaderCounter(Map<String,Building> buildings, SupplyWatch watch) {
        this.watch = watch;
        buildings.forEach((id,b) -> { ids.put(b,id); if (b instanceof Unloader.UnloaderBuild u) rows.add(new Row(id,u)); });
    }

    public void beforeFrame() { for (Row r:rows) r.before=r.building.unloadTimer; }

    public void afterFrame() {
        for (Row r:rows) {
            Unloader.UnloaderBuild u=r.building; float speed=((Unloader)u.block).speed;
            double n=(r.before+u.delta()-u.unloadTimer)/speed;
            if (n<0.5) continue;
            long k=Math.round(n);
            if (k>1) r.multi++;
            String key=name(endpoint(u.dumpingFrom))+">"+name(endpoint(u.dumpingTo));
            r.moves.merge(key,k,Long::sum);
            int item=u.rotations;
            if (watch!=null) watch.trade(item,r.id,key,k);
            r.itemMoves.merge(key+">"+(item>=0 && item<mindustry.Vars.content.items().size ? mindustry.Vars.content.item(item).name : "?"),k,Long::sum);
        }
    }

    private static final java.lang.reflect.Field BUILDING;   // ContainerStat.building is package-private
    static {
        try { BUILDING=Unloader.ContainerStat.class.getDeclaredField("building"); BUILDING.setAccessible(true); }
        catch (ReflectiveOperationException e) { throw new ExceptionInInitializerError(e); }
    }

    private static Building endpoint(Unloader.ContainerStat stat) {
        try { return stat==null ? null : (Building)BUILDING.get(stat); }
        catch (IllegalAccessException e) { throw new IllegalStateException(e); }
    }

    private String name(Building b) {
        if (b==null) return "?";
        String id=ids.get(b);
        return id!=null ? id : b.block.name+"@"+b.tileX()+","+b.tileY();
    }

    /** Cumulative counters per unloader: {"from>to": items, "#multiFrames": frames with more than one trade}. */
    public Map<String,Map<String,Long>> mark() {
        Map<String,Map<String,Long>> result=new LinkedHashMap<>();
        for (Row r:rows) { Map<String,Long> m=new TreeMap<>(r.moves); m.put("#multiFrames",r.multi); result.put(r.id,m); }
        return result;
    }

    /** Cumulative counters per unloader and item: {"from>to>item": items}. */
    public Map<String,Map<String,Long>> itemMark() {
        Map<String,Map<String,Long>> result=new LinkedHashMap<>();
        for (Row r:rows) result.put(r.id,new TreeMap<>(r.itemMoves));
        return result;
    }

    /** Per-window trades per unloader from two marks (only nonzero pairs). */
    public static Map<String,Object> window(Map<String,Map<String,Long>> a, Map<String,Map<String,Long>> b) {
        Map<String,Object> result=new LinkedHashMap<>();
        b.forEach((id,moves) -> {
            Map<String,Long> o=a.getOrDefault(id,Map.of()), row=new TreeMap<>();
            moves.forEach((k,v) -> { long d=v-o.getOrDefault(k,0L); if (d!=0) row.put(k,d); });
            result.put(id,row);
        });
        return result;
    }
}
