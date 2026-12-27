package io.github.mindustrysim.game;

import arc.struct.ObjectFloatMap;
import mindustry.Vars;
import mindustry.core.Version;
import mindustry.ctype.UnlockableContent;
import mindustry.type.*;
import mindustry.world.Block;
import mindustry.world.consumers.*;
import mindustry.world.meta.Attribute;
import mindustry.world.meta.BuildVisibility;
import mindustry.world.blocks.defense.*;
import mindustry.world.blocks.defense.turrets.*;
import mindustry.world.blocks.distribution.*;
import mindustry.world.blocks.environment.*;
import mindustry.world.blocks.heat.*;
import mindustry.world.blocks.liquid.*;
import mindustry.world.blocks.payloads.*;
import mindustry.world.blocks.power.*;
import mindustry.world.blocks.production.*;
import mindustry.world.blocks.sandbox.*;
import mindustry.world.blocks.storage.*;
import mindustry.world.blocks.units.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.function.BiConsumer;

/**
 * Game export for the capability master table (CAPABILITY_TABLE.md step 1): one record per block of the
 * official 160.8 content, read from the game's own objects after Vars.content.init() (postInit included).
 *
 * Usage: BlockExportCli DATA_DIRECTORY OUTPUT_JSON. Writes one deterministic JSON document: insertion-ordered
 * keys, one record per line inside every array, floats printed with Float.toString (the game's float, never
 * widened to double). Class-specific fields come from explicit readers, one per class family, dispatched by
 * instanceof, most specific first; a named class with no reader is listed in the header's unreadFamilies.
 * Units follow the game's storage: ticks (1/60 s), items per trigger, liquid and power per tick, ranges in
 * world units unless the game field is in tiles (named in the field).
 */
public final class BlockExportCli {
    public static final int SCHEMA_VERSION = 1;

    private record Reader(Class<?> type, String family, BiConsumer<Block, Map<String, Object>> read) { }

    private static final List<Reader> READERS = new ArrayList<>();
    private static void reader(Class<?> type, String family, BiConsumer<Block, Map<String, Object>> read) {
        READERS.add(new Reader(type, family, read));
    }

    // Most specific first: the first instanceof match wins, and a reader calls its parent reader explicitly.
    static {
        // Production
        reader(Fracker.class, "Fracker", (b, f) -> { solidPump((SolidPump)b, f); f.put("itemUseTimeTicks", ((Fracker)b).itemUseTime); });
        reader(SolidPump.class, "SolidPump", (b, f) -> solidPump((SolidPump)b, f));
        reader(Pump.class, "Pump", (b, f) -> pump((Pump)b, f));
        reader(AttributeCrafter.class, "AttributeCrafter", (b, f) -> { crafter((GenericCrafter)b, f); var c=(AttributeCrafter)b;
            f.put("attribute", name(c.attribute)); f.put("baseEfficiency", c.baseEfficiency); f.put("boostScale", c.boostScale);
            f.put("maxBoost", c.maxBoost); f.put("minEfficiency", c.minEfficiency); f.put("scaleLiquidConsumption", c.scaleLiquidConsumption);
            f.put("outputScale", c.outputScale); });
        reader(HeatCrafter.class, "HeatCrafter", (b, f) -> { crafter((GenericCrafter)b, f); var c=(HeatCrafter)b;
            f.put("heatRequirement", c.heatRequirement); f.put("overheatScale", c.overheatScale); f.put("maxEfficiency", c.maxEfficiency); });
        reader(HeatProducer.class, "HeatProducer", (b, f) -> { var h=(HeatProducer)b; crafter(h, f);
            f.put("heatOutput", h.heatOutput); f.put("heatWarmupRate", h.warmupRate); });
        reader(HeatConductor.class, "HeatConductor", (b, f) -> f.put("splitHeat", ((HeatConductor)b).splitHeat));
        reader(GenericCrafter.class, "GenericCrafter", (b, f) -> crafter((GenericCrafter)b, f));
        reader(Separator.class, "Separator", (b, f) -> { var s=(Separator)b;
            f.put("craftTimeTicks", s.craftTime); f.put("resultWeights", items(s.results)); });
        reader(BurstDrill.class, "BurstDrill", (b, f) -> { drill((Drill)b, f); f.put("invertedTime", ((BurstDrill)b).invertedTime); });
        reader(Drill.class, "Drill", (b, f) -> drill((Drill)b, f));
        reader(BeamDrill.class, "BeamDrill", (b, f) -> { var d=(BeamDrill)b;
            f.put("tier", d.tier); f.put("drillTimeTicks", d.drillTime); f.put("rangeTiles", d.range);
            f.put("optionalBoostIntensity", d.optionalBoostIntensity); f.put("drillMultipliers", itemFloats(d.drillMultipliers));
            f.put("blockedItems", blocked(d.blockedItem, d.blockedItems)); });
        reader(WallCrafter.class, "WallCrafter", (b, f) -> { var d=(WallCrafter)b;
            f.put("drillTimeTicks", d.drillTime); f.put("attribute", name(d.attribute)); f.put("output", name(d.output));
            f.put("liquidBoostIntensity", d.liquidBoostIntensity); f.put("hasLiquidBooster", d.hasLiquidBooster);
            f.put("boostItemUseTimeTicks", d.boostItemUseTime); f.put("itemBoostIntensity", d.itemBoostIntensity); });
        reader(Incinerator.class, "Incinerator", (b, f) -> { });
        reader(ItemIncinerator.class, "ItemIncinerator", (b, f) -> { });
        // Item transport
        reader(ArmoredConveyor.class, "ArmoredConveyor", (b, f) -> conveyor((Conveyor)b, f));
        reader(Conveyor.class, "Conveyor", (b, f) -> conveyor((Conveyor)b, f));
        reader(StackConveyor.class, "StackConveyor", (b, f) -> { var c=(StackConveyor)b;
            f.put("speed", c.speed); f.put("baseEfficiency", c.baseEfficiency); f.put("outputRouter", c.outputRouter);
            f.put("recharge", c.recharge); });
        reader(Duct.class, "Duct", (b, f) -> { var d=(Duct)b; f.put("speed", d.speed); f.put("armored", d.armored); });
        reader(Junction.class, "Junction", (b, f) -> { var j=(Junction)b;
            f.put("speed", j.speed); f.put("capacity", j.capacity); f.put("displayedSpeed", j.displayedSpeed); });
        reader(DuctJunction.class, "DuctJunction", (b, f) -> f.put("speed", ((DuctJunction)b).speed));
        reader(Router.class, "Router", (b, f) -> f.put("speed", ((Router)b).speed));
        reader(Sorter.class, "Sorter", (b, f) -> f.put("invert", ((Sorter)b).invert));
        reader(OverflowGate.class, "OverflowGate", (b, f) -> { var g=(OverflowGate)b; f.put("speed", g.speed); f.put("invert", g.invert); });
        reader(StackRouter.class, "StackRouter", (b, f) -> { f.put("speed", ((DuctRouter)b).speed); f.put("baseEfficiency", ((StackRouter)b).baseEfficiency); });
        reader(DuctRouter.class, "DuctRouter", (b, f) -> f.put("speed", ((DuctRouter)b).speed));
        reader(OverflowDuct.class, "OverflowDuct", (b, f) -> { var g=(OverflowDuct)b; f.put("speed", g.speed); f.put("invert", g.invert); });
        reader(BufferedItemBridge.class, "BufferedItemBridge", (b, f) -> { bridge((ItemBridge)b, f); var g=(BufferedItemBridge)b;
            f.put("speed", g.speed); f.put("bufferCapacity", g.bufferCapacity); f.put("displayedSpeed", g.displayedSpeed); });
        reader(LiquidBridge.class, "LiquidBridge", (b, f) -> bridge((ItemBridge)b, f));
        reader(ItemBridge.class, "ItemBridge", (b, f) -> bridge((ItemBridge)b, f));
        reader(DuctBridge.class, "DuctBridge", (b, f) -> { f.put("rangeTiles", ((DirectionBridge)b).range); f.put("speed", ((DuctBridge)b).speed); });
        reader(DirectionLiquidBridge.class, "DirectionLiquidBridge", (b, f) -> { var g=(DirectionLiquidBridge)b;
            f.put("rangeTiles", g.range); f.put("speed", g.speed); f.put("liquidPadding", g.liquidPadding); });
        reader(DirectionBridge.class, "DirectionBridge", (b, f) -> f.put("rangeTiles", ((DirectionBridge)b).range));
        reader(Unloader.class, "Unloader", (b, f) -> { var u=(Unloader)b; f.put("speed", u.speed); f.put("allowCoreUnload", u.allowCoreUnload); });
        reader(DirectionalUnloader.class, "DirectionalUnloader", (b, f) -> { var u=(DirectionalUnloader)b;
            f.put("speed", u.speed); f.put("allowCoreUnload", u.allowCoreUnload); });
        reader(MassDriver.class, "MassDriver", (b, f) -> { var m=(MassDriver)b;
            f.put("range", m.range); f.put("minDistribute", m.minDistribute); f.put("reloadTicks", m.reload);
            f.put("bulletSpeed", m.bulletSpeed); f.put("bulletLifetimeTicks", m.bulletLifetime);
            f.put("rotateSpeed", m.rotateSpeed); f.put("translation", m.translation); });
        // Liquid transport (capacity and pressure are generic Block fields)
        reader(ArmoredConduit.class, "ArmoredConduit", (b, f) -> f.put("leaks", ((Conduit)b).leaks));
        reader(Conduit.class, "Conduit", (b, f) -> f.put("leaks", ((Conduit)b).leaks));
        reader(LiquidRouter.class, "LiquidRouter", (b, f) -> f.put("liquidPadding", ((LiquidRouter)b).liquidPadding));
        reader(LiquidJunction.class, "LiquidJunction", (b, f) -> { });
        // Storage
        reader(CoreBlock.class, "CoreBlock", (b, f) -> { var c=(CoreBlock)b; f.put("coreMerge", c.coreMerge); f.put("isFirstTier", c.isFirstTier); });
        reader(StorageBlock.class, "StorageBlock", (b, f) -> f.put("coreMerge", ((StorageBlock)b).coreMerge));
        // Area effect
        reader(OverdriveProjector.class, "OverdriveProjector", (b, f) -> { var o=(OverdriveProjector)b;
            f.put("range", o.range); f.put("reloadTicks", o.reload); f.put("speedBoost", o.speedBoost); f.put("speedBoostPhase", o.speedBoostPhase);
            f.put("useTimeTicks", o.useTime); f.put("phaseRangeBoost", o.phaseRangeBoost); f.put("hasBoost", o.hasBoost); });
        reader(MendProjector.class, "MendProjector", (b, f) -> { var m=(MendProjector)b;
            f.put("range", m.range); f.put("reloadTicks", m.reload); f.put("healPercent", m.healPercent); f.put("phaseBoost", m.phaseBoost);
            f.put("phaseRangeBoost", m.phaseRangeBoost); f.put("useTimeTicks", m.useTime); });
        reader(ForceProjector.class, "ForceProjector", (b, f) -> { var p=(ForceProjector)b;
            f.put("radius", p.radius); f.put("shieldHealth", p.shieldHealth); f.put("phaseUseTimeTicks", p.phaseUseTime);
            f.put("phaseRadiusBoost", p.phaseRadiusBoost); f.put("phaseShieldBoost", p.phaseShieldBoost); f.put("cooldownNormal", p.cooldownNormal);
            f.put("cooldownLiquid", p.cooldownLiquid); f.put("cooldownBrokenBase", p.cooldownBrokenBase); f.put("coolantConsumption", p.coolantConsumption); });
        reader(RegenProjector.class, "RegenProjector", (b, f) -> { var r=(RegenProjector)b;
            f.put("rangeTiles", r.range); f.put("healPercent", r.healPercent); f.put("optionalMultiplier", r.optionalMultiplier);
            f.put("optionalUseTimeTicks", r.optionalUseTime); });
        // Fixtures (PowerSource extends PowerNode and PowerVoid extends PowerBlock: both before the power network readers)
        reader(ItemSource.class, "ItemSource", (b, f) -> f.put("itemsPerSecond", ((ItemSource)b).itemsPerSecond));
        reader(LiquidSource.class, "LiquidSource", (b, f) -> { });
        reader(ItemVoid.class, "ItemVoid", (b, f) -> { });
        reader(LiquidVoid.class, "LiquidVoid", (b, f) -> { });
        reader(PayloadSource.class, "PayloadSource", (b, f) -> { });
        reader(PayloadVoid.class, "PayloadVoid", (b, f) -> { });
        reader(PowerSource.class, "PowerSource", (b, f) -> { powerNode((PowerNode)b, f); f.put("powerProductionPerTick", ((PowerSource)b).powerProduction); });
        reader(PowerVoid.class, "PowerVoid", (b, f) -> { });
        // Power producers
        reader(HeaterGenerator.class, "HeaterGenerator", (b, f) -> { var h=(HeaterGenerator)b; consumeGenerator(h, f);
            f.put("heatOutput", h.heatOutput); f.put("heatWarmupRate", h.warmupRate); });
        reader(ConsumeGenerator.class, "ConsumeGenerator", (b, f) -> consumeGenerator((ConsumeGenerator)b, f));
        reader(SolarGenerator.class, "SolarGenerator", (b, f) -> generator((PowerGenerator)b, f));
        reader(ThermalGenerator.class, "ThermalGenerator", (b, f) -> { generator((PowerGenerator)b, f); var t=(ThermalGenerator)b;
            f.put("attribute", name(t.attribute)); f.put("minEfficiency", t.minEfficiency); f.put("outputLiquidPerTick", liquid(t.outputLiquid)); });
        reader(NuclearReactor.class, "NuclearReactor", (b, f) -> { generator((PowerGenerator)b, f); var r=(NuclearReactor)b;
            f.put("fuelItem", name(r.fuelItem)); f.put("itemDurationTicks", r.itemDuration); f.put("heating", r.heating);
            f.put("coolantPower", r.coolantPower); });
        reader(ImpactReactor.class, "ImpactReactor", (b, f) -> { generator((PowerGenerator)b, f); var r=(ImpactReactor)b;
            f.put("warmupSpeed", r.warmupSpeed); f.put("itemDurationTicks", r.itemDuration); });
        reader(VariableReactor.class, "VariableReactor", (b, f) -> { generator((PowerGenerator)b, f); var r=(VariableReactor)b;
            f.put("maxHeat", r.maxHeat); f.put("warmupSpeed", r.warmupSpeed); f.put("unstableSpeed", r.unstableSpeed); });
        reader(PowerGenerator.class, "PowerGenerator", (b, f) -> generator((PowerGenerator)b, f));
        // Power network (battery capacity is the buffered ConsumePower in consumers)
        reader(PowerNode.class, "PowerNode", (b, f) -> powerNode((PowerNode)b, f));
        reader(BeamNode.class, "BeamNode", (b, f) -> f.put("rangeTiles", ((BeamNode)b).range));
        reader(Battery.class, "Battery", (b, f) -> { });
        reader(PowerDiode.class, "PowerDiode", (b, f) -> { });
        // Plan consumers
        reader(UnitFactory.class, "UnitFactory", (b, f) -> { List<Object> plans=new ArrayList<>();
            for (var p : ((UnitFactory)b).plans) plans.add(RuntimeJson.map("unit", p.unit.name, "timeTicks", p.time, "requirements", items(p.requirements)));
            f.put("plans", plans); });
        reader(Reconstructor.class, "Reconstructor", (b, f) -> { var r=(Reconstructor)b; List<Object> upgrades=new ArrayList<>();
            for (UnitType[] pair : r.upgrades) upgrades.add(List.of(pair[0].name, pair[1].name));
            f.put("constructTimeTicks", r.constructTime); f.put("upgrades", upgrades); });
        reader(UnitAssembler.class, "UnitAssembler", (b, f) -> { var a=(UnitAssembler)b; List<Object> plans=new ArrayList<>();
            for (var p : a.plans) plans.add(RuntimeJson.map("unit", p.unit.name, "timeTicks", p.time, "payloads", payloads(p.requirements),
                "requirements", items(p.itemReq), "liquidsPerTick", liquids(p.liquidReq)));
            f.put("plans", plans); f.put("areaSizeTiles", a.areaSize); f.put("droneType", name(a.droneType));
            f.put("dronesCreated", a.dronesCreated); f.put("droneConstructTimeTicks", a.droneConstructTime); });
        reader(UnitAssemblerModule.class, "UnitAssemblerModule", (b, f) -> f.put("tier", ((UnitAssemblerModule)b).tier));
        reader(UnitCargoLoader.class, "UnitCargoLoader", (b, f) -> { var c=(UnitCargoLoader)b;
            f.put("unitType", name(c.unitType)); f.put("unitBuildTimeTicks", c.unitBuildTime); });
        reader(UnitCargoUnloadPoint.class, "UnitCargoUnloadPoint", (b, f) ->
            f.put("staleTimeDurationTicks", ((UnitCargoUnloadPoint)b).staleTimeDuration));
        reader(RepairTower.class, "RepairTower", (b, f) -> { var t=(RepairTower)b;
            f.put("range", t.range); f.put("healAmount", t.healAmount); });
        // Payload transport and construction
        reader(PayloadRouter.class, "PayloadRouter", (b, f) -> { var r=(PayloadRouter)b; payloadConveyor(r, f); f.put("invert", r.invert); });
        reader(PayloadConveyor.class, "PayloadConveyor", (b, f) -> payloadConveyor((PayloadConveyor)b, f));
        reader(PayloadMassDriver.class, "PayloadMassDriver", (b, f) -> { var d=(PayloadMassDriver)b;
            f.put("range", d.range); f.put("rotateSpeed", d.rotateSpeed); f.put("reloadTicks", d.reload);
            f.put("chargeTimeTicks", d.chargeTime); f.put("maxPayloadSizeTiles", d.maxPayloadSize); });
        reader(PayloadDeconstructor.class, "PayloadDeconstructor", (b, f) -> { var d=(PayloadDeconstructor)b;
            f.put("maxPayloadSizeTiles", d.maxPayloadSize); f.put("deconstructSpeed", d.deconstructSpeed);
            f.put("dumpRate", d.dumpRate); f.put("itemBuffer", d.itemBuffer); });
        reader(Constructor.class, "Constructor", (b, f) -> { var c=(Constructor)b;
            f.put("minBlockSize", c.minBlockSize); f.put("maxBlockSize", c.maxBlockSize); f.put("buildSpeed", c.buildSpeed);
            f.put("filter", contentNames(c.filter.toArray(Block.class))); });
        reader(PayloadUnloader.class, "PayloadUnloader", (b, f) -> { var u=(PayloadUnloader)b; payloadLoader(u, f);
            f.put("offloadSpeed", u.offloadSpeed); f.put("maxPowerUnload", u.maxPowerUnload); });
        reader(PayloadLoader.class, "PayloadLoader", (b, f) -> payloadLoader((PayloadLoader)b, f));
        // Turrets: class and ammo names only (registered unsupported by the table)
        reader(ItemTurret.class, "ItemTurret", (b, f) -> f.put("ammoItems", contentNames(((ItemTurret)b).ammoTypes.keys().toSeq().toArray(Item.class))));
        reader(ContinuousLiquidTurret.class, "ContinuousLiquidTurret", (b, f) -> f.put("ammoLiquids", contentNames(((ContinuousLiquidTurret)b).ammoTypes.keys().toSeq().toArray(Liquid.class))));
        reader(LiquidTurret.class, "LiquidTurret", (b, f) -> f.put("ammoLiquids", contentNames(((LiquidTurret)b).ammoTypes.keys().toSeq().toArray(Liquid.class))));
        reader(PowerTurret.class, "PowerTurret", (b, f) -> f.put("shootType", ((PowerTurret)b).shootType == null ? null : named(((PowerTurret)b).shootType.getClass())));
        reader(ContinuousTurret.class, "ContinuousTurret", (b, f) -> f.put("shootType", ((ContinuousTurret)b).shootType == null ? null : named(((ContinuousTurret)b).shootType.getClass())));
        reader(BaseTurret.class, "BaseTurret", (b, f) -> { });
        // Environment: floor details are in the floors section
        reader(Floor.class, "Floor", (b, f) -> { });
    }

    private static void crafter(GenericCrafter c, Map<String, Object> f) {
        f.put("craftTimeTicks", c.craftTime);
        f.put("outputItemsPerCraft", items(c.outputItems));
        f.put("outputLiquidsPerTick", liquids(c.outputLiquids));
        f.put("dumpExtraLiquid", c.dumpExtraLiquid);
        f.put("ignoreLiquidFullness", c.ignoreLiquidFullness);
        f.put("warmupSpeed", c.warmupSpeed);
        if (c.liquidOutputDirections != null) {
            List<Object> directions=new ArrayList<>();
            Map<String, Object> byLiquid=RuntimeJson.map();
            for (int i=0; i<c.liquidOutputDirections.length; i++) {
                int direction=c.liquidOutputDirections[i];
                directions.add(direction);
                // Match GenericCrafter.dumpOutputs by array index before JSON keys can be reordered.
                if (direction >= 0 && c.outputLiquids != null && i < c.outputLiquids.length) {
                    byLiquid.put(c.outputLiquids[i].liquid.name, direction);
                }
            }
            f.put("liquidOutputDirections", directions);
            if (!byLiquid.isEmpty()) f.put("liquidOutputDirectionByLiquid", byLiquid);
        }
    }
    private static void pump(Pump p, Map<String, Object> f) {
        f.put("pumpAmountPerTick", p.pumpAmount); f.put("consumeTimeTicks", p.consumeTime); f.put("warmupSpeed", p.warmupSpeed);
    }
    private static void solidPump(SolidPump p, Map<String, Object> f) {
        pump(p, f); f.put("result", name(p.result)); f.put("attribute", name(p.attribute)); f.put("baseEfficiency", p.baseEfficiency);
    }
    private static void drill(Drill d, Map<String, Object> f) {
        f.put("tier", d.tier); f.put("drillTimeTicks", d.drillTime); f.put("hardnessDrillMultiplier", d.hardnessDrillMultiplier);
        f.put("liquidBoostIntensity", d.liquidBoostIntensity); f.put("warmupSpeed", d.warmupSpeed);
        f.put("drillMultipliers", itemFloats(d.drillMultipliers)); f.put("blockedItems", blocked(d.blockedItem, d.blockedItems));
    }
    private static void conveyor(Conveyor c, Map<String, Object> f) {
        f.put("speed", c.speed); f.put("displayedSpeed", c.displayedSpeed); f.put("itemSpace", staticFloat(Conveyor.class, "itemSpace"));
    }
    /** A private static game field (e.g. Conveyor.itemSpace), read by reflection so no value is transcribed. */
    private static float staticFloat(Class<?> type, String field) {
        try { var f=type.getDeclaredField(field); f.setAccessible(true); return f.getFloat(null); }
        catch (ReflectiveOperationException e) { throw new IllegalStateException(type.getSimpleName() + "." + field, e); }
    }
    private static void bridge(ItemBridge b, Map<String, Object> f) { f.put("rangeTiles", b.range); f.put("transportTimeTicks", b.transportTime); }
    private static void generator(PowerGenerator g, Map<String, Object> f) { f.put("powerProductionPerTick", g.powerProduction); }
    private static void consumeGenerator(ConsumeGenerator g, Map<String, Object> f) {
        generator(g, f); f.put("itemDurationTicks", g.itemDuration); f.put("warmupSpeed", g.warmupSpeed);
        f.put("outputLiquidPerTick", liquid(g.outputLiquid)); f.put("itemDurationMultipliers", itemFloats(g.itemDurationMultipliers));
        f.put("explodeOnFull", g.explodeOnFull);
    }
    private static void payloadConveyor(PayloadConveyor c, Map<String, Object> f) {
        f.put("moveTimeTicks", c.moveTime); f.put("payloadLimitTiles", c.payloadLimit); f.put("pushUnits", c.pushUnits);
    }
    private static void payloadLoader(PayloadLoader l, Map<String, Object> f) {
        f.put("loadTimeTicks", l.loadTime); f.put("itemsLoaded", l.itemsLoaded); f.put("liquidsLoaded", l.liquidsLoaded);
        f.put("maxBlockSize", l.maxBlockSize); f.put("maxPowerConsumption", l.maxPowerConsumption); f.put("loadPowerDynamic", l.loadPowerDynamic);
    }
    private static void powerNode(PowerNode n, Map<String, Object> f) {
        f.put("laserRangeTiles", n.laserRange); f.put("maxNodes", n.maxNodes); f.put("autolink", n.autolink);
    }

    // ---- consumers ----
    private static Map<String, Object> consumer(Consume c) {
        Map<String, Object> r=RuntimeJson.map("class", named(c.getClass()), "optional", c.optional, "booster", c.booster, "update", c.update);
        if (c instanceof ConsumeItems i) r.put("itemsPerTrigger", items(i.items));
        if (c instanceof ConsumeItemFilter i) { r.put("filterItems", filterItems(i)); r.put("itemEfficiency", itemEfficiency(i)); }
        if (c instanceof ConsumeItemEfficiency e) r.put("itemDurationMultipliers", itemFloats(e.itemDurationMultipliers));
        if (c instanceof ConsumeItemList l) r.put("itemMultipliers", itemFloats(l.itemMultipliers));
        if (c instanceof ConsumeItemDynamic) r.put("dynamic", true);
        if (c instanceof ConsumeLiquid l) r.put("liquid", l.liquid.name);
        if (c instanceof ConsumeLiquidFilter l) r.put("filterLiquids", filterLiquids(l));
        if (c instanceof ConsumeLiquidBase l) r.put("amountPerTick", l.amount);
        if (c instanceof ConsumeLiquids l) r.put("liquidsPerTick", liquids(l.liquids));
        if (c instanceof ConsumeLiquidsDynamic) r.put("dynamic", true);
        if (c instanceof ConsumePower p) { r.put("powerPerTick", p.usage); r.put("powerCapacity", p.capacity); r.put("buffered", p.buffered); }
        if (c instanceof ConsumePowerDynamic) r.put("dynamic", true);
        if (c instanceof ConsumePayloads p) r.put("payloads", payloads(p.payloads));
        if (c instanceof ConsumePayloadDynamic || c instanceof ConsumePayloadFilter) r.put("dynamic", true);
        return r;
    }
    private static List<Object> filterItems(ConsumeItemFilter c) {
        List<Object> out=new ArrayList<>(); for (Item item : Vars.content.items()) if (c.filter.get(item)) out.add(item.name); return out;
    }
    /** ConsumeItemFilter.itemEfficiencyMultiplier per accepted item (flammability, radioactivity, ...; 1 for a plain filter). */
    private static Map<String, Object> itemEfficiency(ConsumeItemFilter c) {
        Map<String, Object> m=RuntimeJson.map(); for (Item item : Vars.content.items()) if (c.filter.get(item)) m.put(item.name, c.itemEfficiencyMultiplier(item)); return m;
    }
    private static List<Object> filterLiquids(ConsumeLiquidFilter c) {
        List<Object> out=new ArrayList<>(); for (Liquid liquid : Vars.content.liquids()) if (c.filter.get(liquid)) out.add(liquid.name); return out;
    }

    // ---- value helpers ----
    private static Object name(UnlockableContent c) { return c == null ? null : c.name; }
    private static Object name(Attribute a) { return a == null ? null : a.name; }
    private static Map<String, Object> items(ItemStack[] stacks) {
        Map<String, Object> m=RuntimeJson.map(); if (stacks != null) for (var s : stacks) m.put(s.item.name, s.amount); return m;
    }
    private static Map<String, Object> payloads(Iterable<PayloadStack> stacks) {
        Map<String, Object> m=RuntimeJson.map(); if (stacks != null) for (var s : stacks) m.put(s.item.name, s.amount); return m;
    }
    private static Map<String, Object> liquids(LiquidStack[] stacks) {
        Map<String, Object> m=RuntimeJson.map(); if (stacks != null) for (var s : stacks) m.put(s.liquid.name, s.amount); return m;
    }
    private static Object liquid(LiquidStack s) { return s == null ? null : RuntimeJson.map(s.liquid.name, s.amount); }
    private static Map<String, Object> itemFloats(ObjectFloatMap<Item> map) {
        Map<String, Object> m=RuntimeJson.map(); if (map != null) for (Item item : Vars.content.items()) if (map.containsKey(item)) m.put(item.name, map.get(item, 0f)); return m;
    }
    private static List<Object> blocked(Item one, arc.struct.Seq<Item> many) {
        List<Object> out=new ArrayList<>(); for (Item item : Vars.content.items()) if (item == one || many != null && many.contains(item)) out.add(item.name); return out;
    }
    private static <T extends UnlockableContent> List<Object> contentNames(T[] content) {
        List<T> sorted=new ArrayList<>(Arrays.asList(content)); sorted.sort(Comparator.comparingInt(c -> c.id));
        List<Object> out=new ArrayList<>(); for (T c : sorted) out.add(c.name); return out;
    }
    /** First non-anonymous class: double-brace content definitions create anonymous subclasses. */
    private static Class<?> namedClass(Class<?> type) { while (type.isAnonymousClass()) type=type.getSuperclass(); return type; }
    private static String named(Class<?> type) { return namedClass(type).getSimpleName(); }
    private static List<Object> chain(Block block) {
        List<Object> out=new ArrayList<>();
        for (Class<?> c=namedClass(block.getClass()); c != null && Block.class.isAssignableFrom(c); c=c.getSuperclass()) out.add(c.getSimpleName());
        return out;
    }
    private static String visibility(BuildVisibility v) {
        if (v == BuildVisibility.hidden) return "hidden";
        if (v == BuildVisibility.shown) return "shown";
        if (v == BuildVisibility.debugOnly) return "debugOnly";
        if (v == BuildVisibility.editorOnly) return "editorOnly";
        if (v == BuildVisibility.coreZoneOnly) return "coreZoneOnly";
        if (v == BuildVisibility.worldProcessorOnly) return "worldProcessorOnly";
        if (v == BuildVisibility.sandboxOnly) return "sandboxOnly";
        if (v == BuildVisibility.campaignOnly) return "campaignOnly";
        if (v == BuildVisibility.legacyLaunchPadOnly) return "legacyLaunchPadOnly";
        if (v == BuildVisibility.notLegacyLaunchPadOnly) return "notLegacyLaunchPadOnly";
        if (v == BuildVisibility.lightingOnly) return "lightingOnly";
        if (v == BuildVisibility.fogOnly) return "fogOnly";
        return "unknown";
    }
    private static List<Object> planets(UnlockableContent c) {
        List<Object> out=new ArrayList<>(); for (Planet p : Vars.content.planets()) if (c.shownPlanets.contains(p)) out.add(p.name); return out;
    }
    private static Map<String, Object> attributes(mindustry.world.blocks.Attributes attributes) {
        Map<String, Object> m=RuntimeJson.map(); for (Attribute a : Attribute.all) { float v=attributes.get(a); if (v != 0f) m.put(a.name, v); } return m;
    }

    /** buildable = the game's Block.canBeBuilt() (buildVisibility neither hidden nor debugOnly) and requirements.length > 0. */
    static boolean buildable(Block block) { return block.canBeBuilt() && block.requirements.length > 0; }

    private static Map<String, Object> block(Block b, Set<String> unread, Map<String, Integer> byReader) {
        boolean buildable=buildable(b);
        Map<String, Object> r=RuntimeJson.map("name", b.name, "id", (int)b.id, "class", named(b.getClass()), "classChain", chain(b),
            "anonymousSubclass", b.getClass().isAnonymousClass(), "size", b.size, "buildable", buildable,
            "buildVisibility", visibility(b.buildVisibility), "category", b.category.name(), "planets", planets(b),
            "envRequired", b.envRequired, "envEnabled", b.envEnabled, "envDisabled", b.envDisabled, "requirements", items(b.requirements),
            "group", b.group.name(), "update", b.update, "solid", b.solid, "rotate", b.rotate,
            "hasItems", b.hasItems, "hasLiquids", b.hasLiquids, "hasPower", b.hasPower,
            "itemCapacity", b.itemCapacity, "liquidCapacity", b.liquidCapacity, "liquidPressure", b.liquidPressure,
            "unloadable", b.unloadable, "acceptsItems", b.acceptsItems, "outputsItems", b.outputsItems(), "outputsLiquid", b.outputsLiquid,
            "consumesPower", b.consumesPower, "outputsPower", b.outputsPower, "connectedPower", b.connectedPower, "conductivePower", b.conductivePower,
            "instantTransfer", b.instantTransfer, "canOverdrive", b.canOverdrive);
        // Additional traits are sparse. Missing flags mean false, missing attributes mean no bonuses.
        if (buildable) {
            // BlockProducer uses the construction time of its selected block recipe.
            r.put("buildTimeTicks", b.buildTime);
            if (b.floating) r.put("floating", true);
            if (b.placeableLiquid) r.put("placeableLiquid", true);
        }
        if (b.isDuct) r.put("isDuct", true);
        if (b.insulated) r.put("insulated", true);
        if (b.isStatic()) r.put("static", true);
        if (b.synthetic()) r.put("synthetic", true);
        if (b.outputsPayload) r.put("outputsPayload", true);
        if (b.acceptsPayload) r.put("acceptsPayload", true);
        if (b.acceptsUnitPayloads) r.put("acceptsUnitPayloads", true);
        if (!(b instanceof Floor)) {
            if (b.itemDrop != null) r.put("itemDrop", b.itemDrop.name);
            var attrs=attributes(b.attributes);
            if (!attrs.isEmpty()) r.put("attributes", attrs);
        }
        List<Object> consumers=new ArrayList<>(); for (Consume c : b.consumers) consumers.add(consumer(c));
        r.put("consumers", consumers);
        Map<String, Object> fields=RuntimeJson.map(); String family=null;
        for (Reader reader : READERS) if (reader.type().isInstance(b)) { family=reader.family(); reader.read().accept(b, fields); break; }
        if (b instanceof PayloadBlock p) {
            fields.put("payloadSpeed", p.payloadSpeed); fields.put("payloadRotateSpeed", p.payloadRotateSpeed);
        }
        if (family == null) unread.add(named(b.getClass()));
        byReader.merge(family == null ? "(unread)" : family, 1, Integer::sum);
        r.put("reader", family);
        r.put("fields", fields);
        return r;
    }

    public static Map<String, Object> export() {
        Set<String> unread=new TreeSet<>(); Map<String, Integer> byReader=new TreeMap<>(), byTop=new TreeMap<>();
        List<Object> blocks=new ArrayList<>(), items=new ArrayList<>(), liquids=new ArrayList<>(), floors=new ArrayList<>();
        int buildable=0, canBeBuilt=0;
        for (Block b : Vars.content.blocks()) {
            var record=block(b, unread, byReader); blocks.add(record);
            List<?> chain=(List<?>)record.get("classChain");
            byTop.merge(chain.size() >= 2 ? (String)chain.get(chain.size()-2) : (String)chain.get(0), 1, Integer::sum);
            if (buildable(b)) buildable++;
            if (b.canBeBuilt()) canBeBuilt++;
            if (b instanceof Floor floor) {
                var terrain=RuntimeJson.map("name", floor.name, "id", (int)floor.id, "class", named(floor.getClass()),
                    "overlay", floor.isOverlay(), "itemDrop", name(floor.itemDrop), "wallOre", floor.wallOre, "liquidDrop", name(floor.liquidDrop),
                    "liquidMultiplier", floor.liquidMultiplier, "isLiquid", floor.isLiquid, "attributes", attributes(floor.attributes));
                if (floor.isDeep()) terrain.put("isDeep", true);
                floors.add(terrain);
            }
        }
        for (Item item : Vars.content.items()) items.add(RuntimeJson.map("name", item.name, "id", (int)item.id, "hardness", item.hardness,
            "lowPriority", item.lowPriority, "planets", planets(item)));
        for (Liquid liquid : Vars.content.liquids()) liquids.add(RuntimeJson.map("name", liquid.name, "id", (int)liquid.id, "gas", liquid.gas, "planets", planets(liquid)));
        Map<String, Object> header=RuntimeJson.map("schemaVersion", SCHEMA_VERSION, "gameVersion", Version.buildString(),
            "versionNumber", Version.number, "versionBuild", Version.build, "versionRevision", Version.revision,
            "jarSha256", OfficialBoot.JAR_SHA256,
            "buildablePredicate", "Block.canBeBuilt() && requirements.length > 0",
            "units", "ticks are 1/60 s; *PerTick per game tick; itemsPerTrigger per consume trigger; range in world units (8 per tile) unless *Tiles",
            "counts", RuntimeJson.map("blocks", blocks.size(), "buildable", buildable, "canBeBuilt", canBeBuilt,
                "items", items.size(), "liquids", liquids.size(), "floors", floors.size(), "byTopClass", byTop, "byReader", byReader),
            "unreadFamilies", new ArrayList<Object>(unread));
        return RuntimeJson.map("header", header, "items", items, "liquids", liquids, "floors", floors, "blocks", blocks);
    }

    // ---- deterministic writer: top-level arrays one element per line ----
    static String document(Map<String, Object> export) {
        StringBuilder out=new StringBuilder("{\n");
        int i=0;
        for (var entry : export.entrySet()) {
            out.append(quote(entry.getKey())).append(": ");
            if (entry.getValue() instanceof List<?> list) {
                out.append("[\n");
                for (int j=0; j<list.size(); j++) { write(out, list.get(j)); out.append(j+1 < list.size() ? ",\n" : "\n"); }
                out.append("]");
            } else write(out, entry.getValue());
            out.append(++i < export.size() ? ",\n" : "\n");
        }
        return out.append("}\n").toString();
    }
    private static void write(StringBuilder out, Object v) {
        if (v == null) out.append("null");
        else if (v instanceof Map<?, ?> map) {
            out.append('{'); boolean first=true;
            for (var e : map.entrySet()) { if (!first) out.append(','); first=false; out.append(quote(e.getKey().toString())).append(':'); write(out, e.getValue()); }
            out.append('}');
        } else if (v instanceof List<?> list) {
            out.append('['); for (int i=0; i<list.size(); i++) { if (i > 0) out.append(','); write(out, list.get(i)); } out.append(']');
        } else if (v instanceof Float f) {
            if (!Float.isFinite(f)) throw new IllegalStateException("non-finite float in export: " + f);
            out.append(Float.toString(f));
        } else if (v instanceof Integer || v instanceof Boolean) out.append(v);
        else if (v instanceof String s) out.append(quote(s));
        else throw new IllegalStateException("unexpected export value " + v.getClass());
    }
    private static String quote(String s) {
        StringBuilder q=new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') q.append('\\').append(c);
            else if (c < 0x20) q.append(String.format("\\u%04x", (int)c));
            else q.append(c);
        }
        return q.append('"').toString();
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 2) throw new IllegalArgumentException("usage: BlockExportCli DATA_DIRECTORY OUTPUT_JSON");
        OfficialBoot.initialize(args[0]);
        Path output=Path.of(args[1]);
        if (output.getParent() != null) Files.createDirectories(output.getParent());
        Files.writeString(output, document(export()), StandardCharsets.UTF_8);
        System.exit(0);
    }

    private BlockExportCli() { }
}
