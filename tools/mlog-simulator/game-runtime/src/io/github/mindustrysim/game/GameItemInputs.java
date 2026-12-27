package io.github.mindustrysim.game;

import arc.util.Time;
import arc.util.serialization.JsonValue;
import mindustry.Vars;
import mindustry.gen.Building;
import mindustry.type.Item;
import mindustry.world.blocks.sandbox.ItemSource;
import java.util.*;

/** External item-rate fixture. Vanilla dump/accept/handle methods route every
 * packet; the declared aggregate budget replaces only sandbox generation. */
final class GameItemInputs {
    private final List<Group> groups = new ArrayList<>();
    private static final class Group {
        String name;
        Item item;
        double rate, credit;
        int cursor;
        final List<Building> sources = new ArrayList<>();
        final List<String> ids = new ArrayList<>();
        long[] counts;
    }

    GameItemInputs(Map<String,Building> buildings, JsonValue rates) {
        for (JsonValue value : rates) {
            Group g = new Group();g.name = value.name;g.item = Vars.content.item(value.name);g.rate = value.asDouble();
            if (g.item == null || !Double.isFinite(g.rate) || g.rate < 0) throw new IllegalArgumentException("Invalid external item rate: " + g.name);
            for (var entry : buildings.entrySet()) if (entry.getValue() instanceof ItemSource.ItemSourceBuild source && source.outputItem == g.item) {
                g.sources.add(source);g.ids.add(entry.getKey());
                // This is an external interface, not a second sandbox generator.
                source.outputItem = null;
            }
            if (g.sources.isEmpty()) throw new IllegalArgumentException("No external source for " + g.name);
            g.counts = new long[3 + g.sources.size()];groups.add(g);
        }
    }

    void step() {
        for (Group g : groups) {
            g.credit += g.rate * Time.delta / 60d;
            while (g.credit >= 1d) {
                g.credit -= 1d;g.counts[0]++;
                boolean accepted = false;
                for (int attempt = 0; attempt < g.sources.size(); attempt++) {
                    int index = g.cursor;g.cursor = (g.cursor + 1) % g.sources.size();
                    Building source = g.sources.get(index);
                    source.items.set(g.item, 1);
                    accepted = source.dump(g.item);
                    source.items.set(g.item, 0);
                    if (accepted) { g.counts[1]++;g.counts[3 + index]++;break; }
                }
                if (!accepted) g.counts[2]++;
            }
        }
    }

    Map<String,long[]> counts() {
        Map<String,long[]> result = new LinkedHashMap<>();
        for (Group g : groups) result.put(g.name, g.counts.clone());
        return result;
    }

    Map<String,Object> report(Map<String,long[]> start) {
        Map<String,Object> result = new LinkedHashMap<>();
        for (Group g : groups) {
            long[] before = start == null ? new long[g.counts.length] : start.get(g.name);
            Map<String,Object> row = new LinkedHashMap<>(), sources = new LinkedHashMap<>();
            row.put("rate", g.rate);row.put("offered", g.counts[0] - before[0]);
            row.put("accepted", g.counts[1] - before[1]);row.put("refused", g.counts[2] - before[2]);
            for (int i = 0; i < g.sources.size(); i++) sources.put(g.ids.get(i), g.counts[3 + i] - before[3 + i]);
            row.put("acceptedBySource", sources);result.put(g.name,row);
        }
        return result;
    }
}
