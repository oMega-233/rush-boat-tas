package io.github.mindustrysim.game;

import arc.util.serialization.JsonValue;
import mindustry.gen.Building;
import mindustry.type.ItemStack;
import mindustry.world.blocks.production.GenericCrafter;
import mindustry.world.consumers.ConsumeItems;
import java.util.*;

/** Window-local runs of pre-frame stock below one recipe. Concurrent deficits can overlap. */
final class SupplyWatch {
    private final Map<String,Building> peers = new LinkedHashMap<>();
    private final List<Input> inputs = new ArrayList<>();
    // A trade is appended after its frame. A run starts before the next update.
    private record Trade(int frame, int item, String path, long count) {}
    private final Deque<Trade> recent = new ArrayDeque<>();
    private final int lookback;
    private int frames;

    void trade(int item, String unloader, String endpoints, long count) {
        if (lookback > 0) recent.addLast(new Trade(frames, item, unloader + ">" + endpoints, count));
    }

    SupplyWatch(Map<String,Building> buildings, JsonValue ids) {
        this(buildings, ids, 0);
    }

    SupplyWatch(Map<String,Building> buildings, JsonValue ids, int lookback) {
        if (lookback < 0) throw new IllegalArgumentException("supplyLookback must be nonnegative");
        this.lookback = lookback;
        if (!ids.isArray()) throw new IllegalArgumentException("supplyWatch expects an array of building IDs");
        for (var id : ids) {
            Building peer = buildings.get(id.asString());
            if (peer == null || peer.items == null)
                throw new IllegalArgumentException("supplyWatch needs an item inventory: " + id.asString());
            peers.put(id.asString(), peer);
        }
        buildings.forEach((id, b) -> {
            if (b.block instanceof GenericCrafter) {
                for (var consumer : b.block.nonOptionalConsumers)
                    if (consumer instanceof ConsumeItems recipe)
                        for (var stack : recipe.items) inputs.add(new Input(id, b, recipe, stack));
            }
        });
    }

    private final class Input {
        final String id;
        final Building factory;
        final ConsumeItems recipe;
        final ItemStack stack;
        final int[] empty = new int[peers.size()];
        final long[] totals = new long[peers.size()];
        final Map<String,Long> transfers = new TreeMap<>();
        long historyFrames;
        int low, runs, streak, longest, first;

        Input(String id, Building factory, ConsumeItems recipe, ItemStack stack) {
            this.id = id;
            this.factory = factory;
            this.recipe = recipe;
            this.stack = stack;
        }

        void sample() {
            int need = Math.round(stack.amount * recipe.multiplier.get(factory));
            if (factory.consumeTriggerValid() || factory.items.get(stack.item) >= need) {
                streak = 0;
                return;
            }
            low++;
            longest = Math.max(longest, ++streak);
            if (streak != 1) return;
            if (++runs == 1) first = frames;
            historyFrames += Math.min(frames, lookback);
            for (var trade : recent) {
                if (trade.item == stack.item.id) transfers.merge(trade.path, trade.count, Long::sum);
            }
            int i = 0;
            for (var peer : peers.values()) {
                int stock = peer.items.get(stack.item);
                if (stock == 0) empty[i]++;
                totals[i++] += stock;
            }
        }

        Map<String,Object> finish() {
            Map<String,Double> means = new LinkedHashMap<>();
            Map<String,Integer> emptyRuns = new LinkedHashMap<>();
            int i = 0;
            for (String key : peers.keySet()) {
                means.put(key, totals[i] / (double)runs);
                emptyRuns.put(key, empty[i++]);
            }
            var result = RuntimeJson.map("factory", id, "item", stack.item.name, "lowFrames", low,
                "runs", runs, "longestFrames", longest, "firstFrame", first, "meanStockAtStart", means,
                "emptyAtStart", emptyRuns);
            if (lookback > 0) {
                result.put("historyFrames", historyFrames);
                result.put("unloaderMovesBeforeStart", new TreeMap<>(transfers));
                historyFrames = 0;
                transfers.clear();
            }
            low = runs = streak = longest = 0;
            Arrays.fill(totals, 0);
            Arrays.fill(empty, 0);
            return result;
        }
    }

    void beforeFrame() {
        while (!recent.isEmpty() && recent.peekFirst().frame <= frames - lookback) recent.removeFirst();
        for (var input : inputs) input.sample();
        frames++;
    }

    Map<String,Object> flush() {
        List<Map<String,Object>> rows = inputs.stream().filter(input -> input.low > 0)
            .sorted(Comparator.comparingInt((Input input) -> input.low).reversed())
            .map(Input::finish).toList();
        var result = RuntimeJson.map("frames", frames, "shortages", rows);
        recent.clear();
        frames = 0;
        return result;
    }
}
