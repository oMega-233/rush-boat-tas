package worldobserver;

import arc.Events;
import java.io.IOException;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import mindustry.game.EventType.Trigger;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.type.Item;
import mindustry.world.blocks.production.AttributeCrafter.AttributeCrafterBuild;
import mindustry.world.blocks.production.Drill;
import mindustry.world.blocks.production.Drill.DrillBuild;
import mindustry.world.blocks.production.GenericCrafter;
import mindustry.world.blocks.production.GenericCrafter.GenericCrafterBuild;
import mindustry.world.consumers.ConsumeItems;
import mindustry.world.consumers.ConsumeLiquid;

/** Measure actual work and lost capacity in the same time-scale windows as the route. */
public final class EfficiencyAudit {
    private static final int window = 600;
    private final Map<Integer, Site> sites = new LinkedHashMap<>();
    private final PrintWriter out;
    private int tick;

    private EfficiencyAudit(PrintWriter out){
        this.out = out;
        out.println("first\tlast\tx\ty\tblock\titem\tmade\twork\tcapacity\twetCapacity\tactive\tfull\twater\tgridLoss\tliquidLoss\tfullCapacity\tshortage\temptyCoreCapacity\tdry\tstocked");
    }

    private static final class Site {
        final String key;
        final Item product;
        final Map<String, Integer> stocked = new LinkedHashMap<>();
        final Map<String, Integer> reasons = new LinkedHashMap<>();
        float previous, remainder;
        int first, last, made, active, full;
        double work, capacity, wetCapacity, water, gridLoss, liquidLoss, fullCapacity, emptyCoreCapacity, dry;

        Site(Building b, Item product){
            this.product = product;
            key = b.tileX()+"\t"+b.tileY()+"\t"+b.block.name+"\t"+product.name;
        }

        void count(String reason){
            reasons.merge(reason, 1, Integer::sum);
        }

        void sample(Building b, int tick, double rate, double boost, float progress, float amount){
            if(first == 0) first = tick;
            last = tick;
            // No observed recipe can complete twice in one tick. Include direct exports.
            int wrap = progress < previous ? 1 : 0;
            // GenericCrafter carries fractional output across batches and sampling windows.
            if(wrap != 0) made += (int)Math.floor(remainder + amount);
            if(b instanceof GenericCrafterBuild craft && craft.outputAccumulator != null){
                remainder = craft.outputAccumulator[0];
            }
            double change = (wrap + (double)progress - previous) * amount;
            previous = progress;
            work += change;
            capacity += rate;
            wetCapacity += rate * boost * boost;
            if(change > 0){
                ++active;
                if(b instanceof DrillBuild){
                    water += b.optionalEfficiency;
                    // The optional efficiency is capped by power. Only attribute
                    // shortfalls at full power to the water supply.
                    if(b.power == null || b.power.status >= 0.9999f) dry += 1 - b.optionalEfficiency;
                }else if(b.block.hasLiquids && rate > 0){
                    // These item-output recipes have one continuous liquid input.
                    double power = b.power == null ? 1 : b.power.status;
                    liquidLoss += Math.max(0, power - change/rate);
                }
            }else if(!b.enabled){
                count("disabled");
                return;
            }else if(b instanceof DrillBuild ? b.items.total() >= b.block.itemCapacity :
                     b.items.get(((GenericCrafter)b.block).outputItem.item) + amount > b.block.itemCapacity){
                ++full;
                fullCapacity += rate;
                if(!b.team.items().has(product)) emptyCoreCapacity += rate;
                return;
            }else if(b instanceof GenericCrafterBuild){
                // End-of-tick snapshots can show several concurrent shortages.
                boolean missing = false;
                for(var c : b.block.nonOptionalConsumers){
                    if(c instanceof ConsumeItems inputs){
                        for(var stack : inputs.items){
                            if(b.items.get(stack.item) < stack.amount){
                                count(stack.item.name);
                                if(b.team.items().has(stack.item, stack.amount - b.items.get(stack.item))){
                                    stocked.merge(stack.item.name, 1, Integer::sum);
                                }
                                missing = true;
                            }
                        }
                    }else if(c instanceof ConsumeLiquid liquid && b.liquids.get(liquid.liquid) < liquid.amount*b.timeScale()){
                        count(liquid.liquid.name);
                        missing = true;
                    }
                }
                if(missing) return;
                if(b.power == null || b.power.status >= 1) count("other");
            }
            if(b.power != null) gridLoss += Math.max(0, 1 - b.power.status);
        }

        void flush(PrintWriter out){
            if(first == 0) return;
            var missing = new java.util.StringJoiner(",");
            reasons.forEach((name, ticks) -> missing.add(name+"="+ticks));
            var available = new java.util.StringJoiner(",");
            stocked.forEach((name, ticks) -> available.add(name+"="+ticks));
            out.println(first+"\t"+last+"\t"+key+"\t"+made+"\t"+work+"\t"+capacity+"\t"+wetCapacity+
                        "\t"+active+"\t"+full+"\t"+water+"\t"+gridLoss+"\t"+liquidLoss+"\t"+fullCapacity+"\t"+missing+"\t"+emptyCoreCapacity+"\t"+dry+"\t"+available);
            first = made = active = full = 0;
            work = capacity = wetCapacity = water = gridLoss = liquidLoss = fullCapacity = emptyCoreCapacity = dry = 0;
            reasons.clear();
            stocked.clear();
        }
    }

    private void sample(){
        ++tick;
        for(var b : mindustry.gen.Groups.build){
            if(b.team != Team.sharded) continue;
            if(b instanceof DrillBuild drill && drill.dominantItem != null){
                var block = (Drill)b.block;
                float time = block.getDrillTime(drill.dominantItem);
                var site = sites.get(b.id);
                if(site == null) sites.put(b.id, site = new Site(b, drill.dominantItem));
                site.sample(b, tick, b.timeScale()*drill.dominantItems/time,
                            block.liquidBoostIntensity, drill.progress/time, 1);
            }else if(b instanceof GenericCrafterBuild craft && b.block instanceof GenericCrafter block &&
                     block.outputItem != null){
                var site = sites.get(b.id);
                if(site == null) sites.put(b.id, site = new Site(b, block.outputItem.item));
                double attribute = b instanceof AttributeCrafterBuild attr ? attr.efficiencyMultiplier() : 1;
                // Heat changes both batch speed and batch size. Query each independently.
                float amount = craft.scaleOutput(block.outputItem.amount);
                site.sample(b, tick, attribute*b.timeScale()*amount/block.craftTime, 1, craft.progress, amount);
            }
        }
        if(tick % window == 0) flush();
    }

    private void flush(){
        for(var s : sites.values()) s.flush(out);
        out.flush();
    }

    public static void main(String[] args) throws Exception {
        try(var out = new PrintWriter(Files.newBufferedWriter(Path.of("efficiency.tsv")));
            var dock = new PrintWriter(Files.newBufferedWriter(Path.of("dock.tsv")))){
            var yard = new DockAudit(dock);
            var audit = new EfficiencyAudit(out);
            // EconomyProbe exits with status 2 on a partial run.
            var onExit = new Thread(() -> { audit.flush(); dock.flush(); });
            Runtime.getRuntime().addShutdownHook(onExit);
            Events.run(Trigger.afterGameUpdate, () -> {
                audit.sample();
                yard.sample(audit.tick);
            });
            FishSync.main(args);
            Runtime.getRuntime().removeShutdownHook(onExit);
            audit.flush();
            if(dock.checkError()) throw new IOException("Failed to write dock.tsv");
            if(out.checkError()) throw new IOException("Failed to write efficiency.tsv");
        }
    }
}
