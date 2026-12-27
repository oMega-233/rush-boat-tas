import arc.files.Fi;
import arc.struct.Seq;
import io.github.mindustrysim.game.OfficialBoot;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.Liquids;
import mindustry.content.UnitTypes;
import mindustry.game.Team;
import mindustry.io.SaveIO;
import mindustry.type.Item;
import mindustry.type.ItemStack;
import mindustry.world.Block;
import mindustry.world.Build;
import mindustry.world.Tile;
import mindustry.world.blocks.defense.OverdriveProjector;
import mindustry.world.blocks.power.ConsumeGenerator;
import mindustry.world.blocks.power.ThermalGenerator;
import mindustry.world.blocks.production.AttributeCrafter;
import mindustry.world.blocks.production.Drill;
import mindustry.world.blocks.production.GenericCrafter;
import mindustry.world.blocks.production.Pump;
import mindustry.world.blocks.units.Reconstructor;
import mindustry.world.blocks.units.UnitFactory;
import mindustry.world.consumers.ConsumeItems;
import mindustry.world.consumers.ConsumeLiquid;
import mindustry.world.meta.Attribute;

/** Export native rules, recipes, and relaxed placement capacities for the economy model. */
public final class EconomyInputs {
    private static final Team team = Team.sharded;
    private static List<Item> ores;

    public static void main(String[] args) {
        Locale.setDefault(Locale.ROOT);
        OfficialBoot.initialize(args[1]);
        ores = List.of(Items.copper, Items.lead, Items.coal, Items.sand, Items.titanium, Items.thorium, Items.scrap);
        SaveIO.load(new Fi(args[0]));
        var rules = Vars.state.rules;
        var gamma = UnitTypes.gamma;
        var poly = UnitTypes.poly;
        System.out.printf("rules\t%.8g\t%.8g\t%.8g\t%.8g\t%.8g\t%.8g\t%.8g%n",
            rules.buildSpeed(team), rules.unitBuildSpeed(team), rules.unitCost(team),
            gamma.buildSpeed, poly.buildSpeed, gamma.speed, poly.speed);
        var core = Vars.state.teams.cores(team).first();
        core.items.each((item, amount) -> System.out.printf("initial\t%s\t%d%n", item.name, amount));
        for (var generator : Vars.state.teams.get(team).buildings) {
            if (generator.block instanceof ThermalGenerator thermal) {
                System.out.printf("prior-power\t%.8g%n",
                    thermal.powerProduction * thermal.sumAttribute(thermal.attribute, generator.tileX(), generator.tileY()));
            }
        }
        for (var item : ores) {
            if (item.hardness > gamma.mineTier || item == Items.sand) continue;
            float interval = 50f + (gamma.mineHardnessScaling ? item.hardness * 15f : 15f);
            float work = gamma.mineSpeed * rules.unitMineSpeed(team);
            System.out.printf("mine\t%s\t%.8g%n", item.name, 60 / Math.ceil(interval / work));
        }
        for (var block : List.of(Blocks.graphitePress, Blocks.multiPress, Blocks.siliconSmelter,
            Blocks.siliconCrucible, Blocks.kiln, Blocks.plastaniumCompressor, Blocks.phaseWeaver,
            Blocks.surgeSmelter, Blocks.cryofluidMixer, Blocks.pyratiteMixer, Blocks.pulverizer,
            Blocks.combustionGenerator, Blocks.steamGenerator, Blocks.differentialGenerator,
            Blocks.thermalGenerator, Blocks.mechanicalDrill, Blocks.pneumaticDrill, Blocks.laserDrill,
            Blocks.blastDrill, Blocks.mechanicalPump, Blocks.rotaryPump, Blocks.impulsePump,
            Blocks.navalFactory, Blocks.additiveReconstructor, Blocks.multiplicativeReconstructor,
            Blocks.exponentialReconstructor, Blocks.airFactory, Blocks.overdriveDome, Blocks.overdriveProjector,
            Blocks.conveyor, Blocks.titaniumConveyor, Blocks.itemBridge, Blocks.unloader,
            Blocks.conduit, Blocks.powerNode, Blocks.powerNodeLarge)) {
            System.out.printf("block\t%s\t%.8g\t%d\t%s\t%.8g\t%s%n", block.name,
                block.buildTime * rules.buildCostMultiplier / (60 * gamma.buildSpeed * rules.buildSpeed(team)),
                block.size, block.canOverdrive, power(block), items(block.requirements, rules.buildCostMultiplier));
            if (block instanceof GenericCrafter crafter) {
                double frequency = 60.0 / crafter.craftTime;
                var flow = new TreeMap<String, Double>();
                if (crafter.outputItem != null) add(flow, crafter.outputItem.item.name, frequency * crafter.outputItem.amount);
                if (crafter.outputLiquid != null) add(flow, crafter.outputLiquid.liquid.name, crafter.outputLiquid.amount * 60);
                for (var consume : block.consumers) {
                    if (consume instanceof ConsumeItems c) for (var item : c.items) add(flow, item.item.name, -frequency * item.amount);
                    if (consume instanceof ConsumeLiquid c) add(flow, c.liquid.name, -60 * c.amount);
                }
                System.out.printf("craft\t%s\t%s%n", block.name, vector(flow));
            } else if (block instanceof Drill drill) {
                for (var item : ores) if (item.hardness <= drill.tier) {
                    System.out.printf("drill\t%s\t%s\t%.8g\t%.8g\t%.8g%n", block.name, item.name,
                        60 / drill.getDrillTime(item), Math.pow(drill.liquidBoostIntensity, 2),
                        Arrays.stream(drill.optionalConsumers).filter(c -> c instanceof ConsumeLiquid)
                            .mapToDouble(c -> ((ConsumeLiquid)c).amount * 60).sum());
                }
            } else if (block instanceof Pump pump) {
                System.out.printf("pump\t%s\t%.8g%n", block.name, 60 * pump.pumpAmount);
            } else if (block instanceof ThermalGenerator thermal) {
                System.out.printf("thermal\t%s\t%.8g%n", block.name, thermal.powerProduction);
            } else if (block instanceof ConsumeGenerator generator) {
                for (var fuel : block == Blocks.differentialGenerator ? List.of(Items.pyratite) : List.of(Items.coal, Items.pyratite)) {
                    var flow = new TreeMap<String, Double>();
                    flow.put("power", (double)generator.powerProduction *
                        (block == Blocks.differentialGenerator ? 1 : fuel.flammability));
                    flow.put(fuel.name, -60.0 / (generator.itemDuration * generator.itemDurationMultipliers.get(fuel, 1)));
                    for (var consume : block.consumers) {
                        if (consume instanceof ConsumeLiquid c) add(flow, c.liquid.name, -60 * c.amount);
                    }
                    System.out.printf("fuel\t%s\t%s\t%s%n", block.name, fuel.name, vector(flow));
                }
            } else if (block instanceof OverdriveProjector booster) {
                System.out.printf("boost\t%s\t%.8g%n", block.name,
                    booster.speedBoost + (booster.hasBoost ? booster.speedBoostPhase : 0));
            }
        }
        unit("risso", (UnitFactory)Blocks.navalFactory, "risso");
        unit("mono", (UnitFactory)Blocks.airFactory, "mono");
        unit("minke", (Reconstructor)Blocks.additiveReconstructor);
        unit("poly", (Reconstructor)Blocks.additiveReconstructor);
        unit("bryde", (Reconstructor)Blocks.multiplicativeReconstructor);
        unit("sei", (Reconstructor)Blocks.exponentialReconstructor);
        survey(Integer.parseInt(args[2]), Integer.parseInt(args[3]), Integer.parseInt(args[4]), Integer.parseInt(args[5]));
    }

    private static void survey(int x0, int y0, int x1, int y1) {
        var totals = new TreeMap<String, Double>();
        var domeTotals = new TreeMap<String, Double>();
        var projectorTotals = new TreeMap<String, Double>();
        var peaks = new TreeMap<String, Double>();
        var thermal = (ThermalGenerator)Blocks.thermalGenerator;
        var crucible = (AttributeCrafter)Blocks.siliconCrucible;
        var footprint = new Seq<Tile>();
        for (int x = x0; x <= x1; x++) for (int y = y0; y <= y1; y++) {
            var tile = Vars.world.tile(x, y);
            if (tile == null) continue;
            if (!tile.block().isStatic()) {
                var values = new TreeMap<String, Double>();
                var drop = tile.drop();
                if (drop != null && !tile.floor().isDeep() && ores.contains(drop)) add(values, drop.name, 1);
                if (tile.floor().liquidDrop == Liquids.oil || tile.floor().liquidDrop == Liquids.water) {
                    add(values, tile.floor().liquidDrop.name, tile.floor().liquidMultiplier);
                }
                add(values, "heat", tile.floor().attributes.get(thermal.attribute));
                values.forEach((name, amount) -> add(totals, name, amount));
                // An eligible multiblock's origin is in range. Its farthest
                // occupied tile can be up to sqrt(8) tiles beyond that origin.
                double radius = Math.hypot(x - 66, y - 35);
                if (radius <= 25 + Math.sqrt(8)) values.forEach((name, amount) -> add(domeTotals, name, amount));
                if (radius <= 12.5 + Math.sqrt(8)) values.forEach((name, amount) -> add(projectorTotals, name, amount));
            }
            for (Block block : List.of(Blocks.mechanicalDrill, Blocks.pneumaticDrill, Blocks.laserDrill,
                    Blocks.blastDrill, Blocks.mechanicalPump, Blocks.rotaryPump, Blocks.impulsePump, thermal, crucible)) {
                if (!Build.validPlaceIgnoreUnits(block, team, x, y, 0, true, true)) continue;
                tile.getLinkedTilesAs(block, footprint);
                if (footprint.contains(t -> t.x < x0 || t.x > x1 || t.y < y0 || t.y > y1)) continue;
                if (block instanceof Drill drill) {
                    for (var item : ores) if (item.hardness <= drill.tier) {
                        peaks.merge(block.name + ":" + item.name, (double)footprint.count(t -> drill.getDrop(t) == item), Math::max);
                    }
                } else if (block instanceof Pump) {
                    for (var liquid : List.of(Liquids.oil, Liquids.water)) {
                        double sum = footprint.sumf(t -> t.floor().liquidDrop == liquid ? t.floor().liquidMultiplier : 0);
                        peaks.merge(block.name + ":" + liquid.name, sum, Math::max);
                    }
                } else {
                    Attribute attribute = block == thermal ? thermal.attribute : crucible.attribute;
                    double sum = footprint.sumf(t -> t.floor().attributes.get(attribute));
                    peaks.merge(block.name, sum, Math::max);
                }
            }
        }
        totals.forEach((name, amount) -> System.out.printf("deposit\t%s\t%.8g%n", name, amount));
        domeTotals.forEach((name, amount) -> System.out.printf("zone\toverdrive-dome\t%s\t%.8g%n", name, amount));
        projectorTotals.forEach((name, amount) -> System.out.printf("zone\toverdrive-projector\t%s\t%.8g%n", name, amount));
        peaks.forEach((name, amount) -> System.out.printf("site\t%s\t%.8g%n", name, amount));
    }

    private static void unit(String name, UnitFactory block, String type) {
        var plan = block.plans.find(p -> p.unit.name.equals(type));
        unit(name, block, plan.time, plan.requirements);
    }

    private static void unit(String name, Reconstructor block) {
        unit(name, block, block.constructTime, block.findConsumer(c -> c instanceof ConsumeItems) instanceof ConsumeItems c
            ? c.items : ItemStack.empty);
    }

    private static void unit(String name, Block block, double ticks, ItemStack[] recipe) {
        var liquid = (ConsumeLiquid)block.findConsumer(c -> c instanceof ConsumeLiquid);
        System.out.printf("unit\t%s\t%s\t%.8g\t%s\t%s\t%.8g%n", name, block.name,
            ticks / (60 * Vars.state.rules.unitBuildSpeed(team)), items(recipe, Vars.state.rules.unitCost(team)),
            liquid == null ? "-" : liquid.liquid.name, liquid == null ? 0 : liquid.amount * 60);
    }

    private static float power(Block b) { return b.consPower == null ? 0 : b.consPower.usage; }
    private static void add(Map<String, Double> flow, String item, double amount) { flow.merge(item, amount, Double::sum); }
    private static String items(ItemStack[] stacks, float multiplier) {
        var flow = new TreeMap<String, Double>();
        for (var stack : stacks) add(flow, stack.item.name, Math.round(stack.amount * multiplier));
        return vector(flow);
    }
    private static String vector(Map<String, Double> flow) {
        return flow.entrySet().stream().filter(e -> e.getValue() != 0)
            .map(e -> String.format("%s=%.8g", e.getKey(), e.getValue())).collect(Collectors.joining(","));
    }
}
