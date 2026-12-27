import arc.Core;
import arc.mock.MockGraphics;
import arc.util.Time;
import io.github.mindustrysim.game.OfficialBoot;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.zip.InflaterInputStream;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.content.Liquids;
import mindustry.content.UnitTypes;
import mindustry.core.GameState;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Groups;
import mindustry.io.SaveIO;
import mindustry.world.Block;
import mindustry.world.Build;
import mindustry.world.blocks.units.Reconstructor.ReconstructorBuild;
import mindustry.world.blocks.units.UnitFactory.UnitFactoryBuild;

/** Saturated component fixture for the eastern payload chain and ship exit. */
public final class HarborProbe {
    private static final Team team = Team.sharded;

    public static void main(String[] args) throws Exception {
        boolean sharedDome = args.length == 3 && args[2].equals("--shared-dome");
        boolean northHarbor = args.length == 3 && args[2].equals("--north-harbor");
        int offset = northHarbor ? 36 : 0;
        boolean harborDome = sharedDome || northHarbor;
        OfficialBoot.initialize(args[1]);
        Core.graphics = new MockGraphics() {
            @Override public float getDeltaTime() { return 1f / 60f; }
        };
        try (var in = new InflaterInputStream(Files.newInputStream(Path.of(args[0])))) {
            SaveIO.load(in, Vars.world.context);
        }
        Vars.state.rules.unitBuildSpeedMultiplier = 2f;
        Vars.state.set(GameState.State.playing);
        Vars.state.teams.updateTeamStats();
        var naval = (UnitFactoryBuild) place(Blocks.navalFactory, 71, 35 + offset, 3);
        naval.currentPlan = 0;
        var additive = place(Blocks.additiveReconstructor, 71, 32 + offset, 3);
        var multiplicative = place(Blocks.multiplicativeReconstructor, 71, 28 + offset, 0);
        var exponential = (ReconstructorBuild) place(Blocks.exponentialReconstructor, 77, 28 + offset, 0);
        var dome = harborDome ? place(Blocks.overdriveDome, 66, 35 + offset, 0) : place(Blocks.overdriveDome, 67, 33, 0);
        var source = harborDome ? place(Blocks.powerSource, 69, 36 + offset, 0) : place(Blocks.powerSource, 66, 35, 0);
        for (var build : new Building[]{naval, additive, multiplicative, exponential, dome}) {
            source.power.graph.addGraph(build.power.graph);
        }
        var coverage = new ArrayList<Building>();
        if (sharedDome) {
            for (int x : new int[]{64, 67, 70, 73, 76}) {
                for (int y : new int[]{12, 16, 20}) coverage.add(place(Blocks.plastaniumCompressor, x, y, 0));
            }
            for (int y : new int[]{12, 15}) coverage.add(place(Blocks.impulsePump, 61, y, 0));
            for (int x : new int[]{75, 78}) {
                for (int y : new int[]{32, 35, 38}) coverage.add(place(Blocks.cryofluidMixer, x, y, 0));
            }
            for (var build : coverage) source.power.graph.addGraph(build.power.graph);
        }

        var released = new HashSet<Integer>();
        float last = 0f, lowBoost = Float.POSITIVE_INFINITY;
        int first = -1;
        System.out.println("kind\tframe\ttick\tdetail");
        for (int frame = 1; frame <= 7200 && released.size() < 3; frame++) {
            topUp(naval, Items.silicon, Items.metaglass);
            topUp(additive, Items.silicon, Items.graphite);
            topUp(multiplicative, Items.silicon, Items.titanium, Items.metaglass);
            topUp(exponential, Items.silicon, Items.titanium, Items.plastanium);
            topUp(dome, Items.silicon, Items.phaseFabric);
            exponential.liquids.set(Liquids.cryofluid, 600f);
            Vars.logic.update();
            if (frame == 1200) {
                for (var build : coverage) {
                    System.out.printf("coverage\t%d\t%.1f\t%s %d,%d boost=%.3f%n", frame, Vars.state.tick,
                        build.block.name, build.tileX(), build.tileY(), build.timeScale());
                    if (build.timeScale() < 2.49f) throw new IllegalStateException("Uncovered " + build);
                }
            }
            if (exponential.progress > last) {
                if (first < 0) {
                    first = frame;
                    System.out.printf("upgrade-start\t%d\t%.1f\tboost=%.3f%n", frame, Vars.state.tick, exponential.timeScale());
                }
                lowBoost = Math.min(lowBoost, exponential.timeScale());
            }
            last = exponential.progress;
            for (var unit : Groups.unit) {
                if (unit.team == team && unit.type == UnitTypes.sei && released.add(unit.id)) {
                    System.out.printf("release\t%d\t%.1f\ttile=%.2f,%.2f%n", frame, Vars.state.tick, unit.x / 8f, unit.y / 8f);
                    unit.command().commandPosition(new arc.math.geom.Vec2(95 * 8, (28 + offset) * 8));
                }
            }
            if (frame % 600 == 0 || released.size() == 3) {
                System.out.printf("sample\t%d\t%.1f\tT1=%.1f T2=%.1f T3=%.1f T4=%.1f boost=%.3f power=%.3f%n",
                    frame, Vars.state.tick, naval.progress, ((ReconstructorBuild)additive).progress,
                    ((ReconstructorBuild)multiplicative).progress, exponential.progress,
                    exponential.timeScale(), exponential.power.status);
            }
        }
        if (released.size() != 3 || lowBoost < 2.49f) throw new IllegalStateException("Released " + released.size() + ", min boost " + lowBoost);
    }

    private static void topUp(Building building, mindustry.type.Item... items) {
        for (var item : items) building.items.set(item, building.getMaximumAccepted(item));
    }

    private static Building place(Block block, int x, int y, int rotation) {
        if (block != Blocks.powerSource && !Build.validPlaceIgnoreUnits(block, team, x, y, rotation, true, true)) {
            throw new IllegalArgumentException(block.name + " cannot be placed at " + x + "," + y);
        }
        Vars.world.tile(x, y).setBlock(block, team, rotation);
        return Vars.world.build(x, y);
    }
}
