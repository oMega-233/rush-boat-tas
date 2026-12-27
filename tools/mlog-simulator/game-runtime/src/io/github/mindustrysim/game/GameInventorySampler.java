package io.github.mindustrysim.game;

import arc.util.serialization.JsonValue;
import arc.util.Time;
import mindustry.Vars;
import mindustry.gen.Building;
import mindustry.gen.BufferItem;
import mindustry.gen.TimeItem;
import mindustry.type.Item;
import mindustry.type.Liquid;
import mindustry.world.ItemBuffer;
import mindustry.world.blocks.distribution.BufferedItemBridge;
import mindustry.world.blocks.distribution.Junction;
import java.lang.reflect.Field;
import java.util.*;

/** Passive inventory sampling of official buildings, independent of mining/search.
 * Call after world updates. Never invokes routing/acceptance or removes packets. */
public final class GameInventorySampler {
    private final Map<String, Building> buildings = new LinkedHashMap<>();
    private final List<Item> items = new ArrayList<>();
    private final List<Liquid> liquids = new ArrayList<>();
    private final int interval;
    private final boolean transit;
    private final List<Map<String, Object>> samples = new ArrayList<>();
    private Field bridgeBuffer, bufferEntries, bufferIndex;
    private long captureNanos;

    public GameInventorySampler(Map<String, Building> world, JsonValue settings) throws ReflectiveOperationException {
        interval = settings.getInt("interval_ticks", 0);
        if (interval < 0) throw new IllegalArgumentException("inventory interval must be nonnegative");
        transit = settings.getBoolean("include_transit", true);
        Set<String> selectedBuildings = names(settings.get("building_ids"));
        world.forEach((id, b) -> { if (selectedBuildings.isEmpty() || selectedBuildings.contains(id)) buildings.put(id, b); });
        if (!buildings.keySet().containsAll(selectedBuildings)) throw new IllegalArgumentException("unknown sampled building ID");
        Set<String> selected = names(settings.get("items"));
        for (Item item : Vars.content.items()) if (selected.isEmpty() || selected.contains(item.name)) items.add(item);
        for (String name : selected) if (Vars.content.item(name) == null) throw new IllegalArgumentException("unknown sampled item: " + name);
        selected = names(settings.get("liquids"));
        for (Liquid liquid : Vars.content.liquids()) if (selected.isEmpty() || selected.contains(liquid.name)) liquids.add(liquid);
        for (String name : selected) if (Vars.content.liquid(name) == null) throw new IllegalArgumentException("unknown sampled liquid: " + name);
        if (transit && buildings.values().stream().anyMatch(b -> b instanceof BufferedItemBridge.BufferedItemBridgeBuild)) {
            bridgeBuffer = BufferedItemBridge.BufferedItemBridgeBuild.class.getDeclaredField("buffer");
            bufferEntries = ItemBuffer.class.getDeclaredField("buffer");
            bufferIndex = ItemBuffer.class.getDeclaredField("index");
            bridgeBuffer.setAccessible(true); bufferEntries.setAccessible(true); bufferIndex.setAccessible(true);
        }
    }

    public void afterFrame(int tick) throws IllegalAccessException {
        if (interval > 0 && tick % interval == 0) capture(tick, "periodic");
    }

    public void capture(int tick, String phase) throws IllegalAccessException {
        if (!samples.isEmpty() && samples.get(samples.size()-1).get("tick").equals(tick)) {
            samples.get(samples.size()-1).put("phase", phase); return;
        }
        long started = System.nanoTime();
        Map<String, Object> stocks = map();
        for (var entry : buildings.entrySet()) {
            Building b = entry.getValue();
            Map<String, Object> state = map("block", b.block.name);
            if (b.items != null) {
                Map<String, Object> values = map();
                for (Item item : items) if (b.items.get(item) != 0) values.put(item.name, b.items.get(item));
                state.put("items", values); state.put("itemCapacity", b.block.itemCapacity);
            }
            if (b.liquids != null) {
                Map<String, Object> values = map();
                for (Liquid liquid : liquids) if (b.liquids.get(liquid) != 0) values.put(liquid.name, b.liquids.get(liquid));
                state.put("liquids", values); state.put("liquidCapacity", b.block.liquidCapacity);
            }
            if (transit && b instanceof BufferedItemBridge.BufferedItemBridgeBuild) {
                ItemBuffer buffer = (ItemBuffer)bridgeBuffer.get(b);
                long[] entries = (long[])bufferEntries.get(buffer);
                state.put("bridgeBuffer", queue(entries, bufferIndex.getInt(buffer), false));
            }
            if (transit && b instanceof Junction.JunctionBuild junction) {
                List<Object> lanes = new ArrayList<>();
                for (int lane = 0; lane < 4; lane++) lanes.add(queue(junction.buffer.buffers[lane], junction.buffer.indexes[lane], true));
                state.put("junctionLanes", lanes);
            }
            if (state.size() > 1) stocks.put(entry.getKey(), state);
        }
        samples.add(map("tick", tick, "gameTime", Time.time, "phase", phase, "stocks", stocks));
        captureNanos += System.nanoTime() - started;
    }

    private Map<String, Object> queue(long[] entries, int count, boolean directional) {
        Map<String, Object> values = map();
        for (int i = 0; i < count; i++) {
            Item item = Vars.content.item(directional ? BufferItem.item(entries[i]) : TimeItem.item(entries[i]));
            if (items.contains(item)) values.put(item.name, ((Number)values.getOrDefault(item.name, 0)).intValue()+1);
        }
        return map("items", values, "total", count, "capacity", entries.length,
            "headItem", count == 0 ? null : Vars.content.item(directional ? BufferItem.item(entries[0]) : TimeItem.item(entries[0])).name,
            "headTime", count == 0 ? null : directional ? BufferItem.time(entries[0]) : TimeItem.time(entries[0]));
    }

    public Map<String, Object> report() {
        return map("samplePhase", "frame-end", "intervalTicks", interval, "sampleCount", samples.size(), "samples", samples,
            "captureSeconds", captureNanos / 1e9,
            "transitObserved", transit, "scope", "passive selected item/liquid counts and optional ordinary-bridge/junction queues; queue total/head cover all items; other in-flight transport not covered; snapshots do not prove blocking or transfer rates");
    }

    private static Set<String> names(JsonValue values) {
        Set<String> result = new LinkedHashSet<>();
        if (values != null) for (JsonValue value : values) result.add(value.asString());
        return result;
    }

    private static Map<String, Object> map(Object... entries) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (int i = 0; i < entries.length; i += 2) result.put((String)entries[i], entries[i+1]);
        return result;
    }
}
