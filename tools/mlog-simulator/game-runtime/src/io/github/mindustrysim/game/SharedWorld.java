package io.github.mindustrysim.game;

import arc.Events;
import arc.func.Cons;
import arc.math.geom.Rect;
import arc.util.Time;
import mindustry.Vars;
import mindustry.core.*;
import mindustry.game.EventType;
import mindustry.gen.Groups;
import mindustry.world.blocks.environment.Floor;
import java.util.*;
import java.util.function.*;

/** Native frame contracts are deliberately distinct; MERGED is for unit-free cases. */
public final class SharedWorld implements AutoCloseable {
    public enum Mode { PARTITIONED, MERGED }
    /** Per-building hooks around Building.update() (FlowProbe): null (default) runs the game's own updateEntities. */
    public interface BuildObserver { void before(mindustry.gen.Building b); void after(mindustry.gen.Building b); }
    public static final class EntityLogic extends Logic {
        public static BuildObserver observer;
        private static java.lang.reflect.Field groupIndex;
        public void frame() { updateEntities(); }
        /** With an observer: Logic.updateEntities (160.7, editor off) with Groups.build.update() replaced by the same
         *  loop (EntityGroup.update: for(index=0;index<size;index++) items[index].update(), index read back after each
         *  update because a removal adjusts it) plus the observer around each building update. */
        @Override protected void updateEntities() {
            BuildObserver o=observer;
            if (o==null) { super.updateEntities(); return; }
            Groups.updatePooling();
            Groups.bullet.updatePhysics();
            Groups.unit.updatePhysics();
            Groups.player.update();
            Groups.effect.update();
            Groups.all.update();
            Groups.unit.update();
            Groups.powerGraph.update();
            try {
                if (groupIndex==null) FlowProbe.offThread(() -> {   // off the world thread: no identity-hash use there
                    try { var f=mindustry.entities.EntityGroup.class.getDeclaredField("index"); f.setAccessible(true); groupIndex=f; }
                    catch (NoSuchFieldException e) { throw new IllegalStateException(e); }
                });
                var group=Groups.build; var array=group.rawSeq();
                for (groupIndex.setInt(group,0); groupIndex.getInt(group)<array.size; groupIndex.setInt(group,groupIndex.getInt(group)+1)) {
                    var b=array.items[groupIndex.getInt(group)];
                    o.before(b); b.update(); o.after(b);
                }
            } catch (IllegalAccessException e) { throw new IllegalStateException(e); }
            Groups.bullet.update();
            Groups.bullet.collide();
        }
    }
    public static final class Case {
        public final int team;
        public final Rect bounds;
        private final NativeEntityPartition entities;
        private final long constructionSeed, physicsSeed;
        private final boolean collide;
        private ProximityOrder proximity=ProximityOrder.NATIVE;
        private IntConsumer before = frame -> {}, after = frame -> {};
        private Case(int team, Rect bounds, NativeEntityPartition entities, long constructionSeed, long physicsSeed, boolean collide) {
            this.team=team; this.bounds=bounds; this.entities=entities;
            this.constructionSeed=constructionSeed; this.physicsSeed=physicsSeed; this.collide=collide;
        }
        public void activate() { if (entities != null) entities.activate(); }
        public void stabilizeProximity(ProximityOrder order) {
            activate(); order.apply(Groups.build); proximity=order;
        }
        private Map<String,Object> receipt() {
            return RuntimeJson.map("team",team,"constructionSeed",constructionSeed,"physicsSeed",physicsSeed,
                "collisionEnabled",collide,"proximityOrder",proximity.name());
        }
        public void hooks(IntConsumer before, IntConsumer after) { this.before=before; this.after=after; }
    }
    public record Grid(int columns, int rows, int cellWidth, int cellHeight) {
        public int x(int index) { return index % columns * cellWidth; }
        public int y(int index) { return index / columns * cellHeight; }
    }
    public static Grid allocate(int count, int columns, int cellWidth, int cellHeight) {
        return new Grid(columns,(count+columns-1)/columns,cellWidth,cellHeight);
    }
    public static void reset(boolean fireReset, Consumer<GameState> configure) {
        if (fireReset) Events.fire(new EventType.ResetEvent());
        Groups.clear(); Time.clear(); Time.setInternalTime(0); Time.time=Time.globalTime=0;
        Vars.state=new GameState(); configure.accept(Vars.state);
    }
    public static void resize(int width, int height, Floor floor) {
        Vars.world.setGenerating(true); Vars.world.resize(width,height).fill();
        if (floor != null) for (var tile:Vars.world.tiles) tile.setFloor(floor);
        Vars.world.setGenerating(false); Events.fire(new EventType.WorldLoadEvent());
    }

    private final Mode mode;
    private final Runnable updateEntities;
    private final NativePhysicsPartition physics;
    private final mindustry.async.PhysicsProcess previousPhysics;
    private final List<Case> cases=new ArrayList<>();
    private final List<Runnable> removeEvents=new ArrayList<>();
    private int frame;

    public SharedWorld(Mode mode, Runnable updateEntities) throws Exception {
        OfficialBoot.verifyRuntime();
        this.mode=mode; this.updateEntities=updateEntities;
        previousPhysics=Vars.unitPhysics;
        physics=mode==Mode.PARTITIONED ? new NativePhysicsPartition() : null;
        if (physics != null) Vars.unitPhysics=physics;
    }
    public Case addCase(int team, Rect bounds, long constructionSeed, long physicsSeed, boolean collide) throws Exception {
        if (mode==Mode.PARTITIONED && cases.stream().anyMatch(test->test.team==team))
            throw new IllegalArgumentException("PARTITIONED cases require distinct teams");
        NativeEntityPartition entities=mode==Mode.PARTITIONED ? NativeEntityPartition.create(constructionSeed,bounds) : null;
        Case test=new Case(team,bounds,entities,constructionSeed,physicsSeed,collide);
        if (physics != null) physics.attach(team,bounds,physicsSeed,collide);
        cases.add(test); return test;
    }
    /** Apply once after every case block AND fixture is placed. MERGED shares one group: sort every building once. */
    public void stabilizeProximity(ProximityOrder order) {
        if (mode==Mode.PARTITIONED) { for (Case test:cases) test.stabilizeProximity(order); return; }
        Set<mindustry.gen.Building> all=Collections.newSetFromMap(new IdentityHashMap<>());
        for (var tile:Vars.world.tiles) if (tile.build!=null) all.add(tile.build);
        order.apply(all);
        for (Case test:cases) test.proximity=order;
    }
    public <T> void on(Class<T> type, Cons<T> listener) {
        Events.on(type,listener); removeEvents.add(() -> Events.remove(type,listener));
    }
    /** Per-case team statistics each frame; a probe may install a cheaper equivalent (Teams.updateTeamStats by default). */
    public static Runnable teamStats = () -> Vars.state.teams.updateTeamStats();

    public void frame() {
        for (Case test:cases) {
            test.activate(); test.before.accept(frame);
            if (physics != null) physics.begin(test.team);
        }
        Time.update();
        if (mode==Mode.PARTITIONED) {
            Vars.state.tick++;
            for (Case test:cases) {
                test.activate(); teamStats.run(); Vars.logicVars.update();
                updateEntities.run(); test.after.accept(frame);
            }
        } else {
            if (!Groups.unit.isEmpty()) throw new IllegalStateException("MERGED mode requires unit-free cases; use PARTITIONED");
            // Logic.update (160.7): state.tick advances by the frame time (graphics delta x 60, here the frame's
            // Time.delta), updateId once per frame (HeatConductor/RegenProjector guards), team stats, then the logic
            // globals (@time/@tick/@second) from state.tick before any building updates.
            Vars.state.tick+=Time.delta; Vars.state.updateId++;
            teamStats.run(); Vars.logicVars.update();
            updateEntities.run();
            for (Case test:cases) test.after.accept(frame);
        }
        frame++;
    }
    public void finish() throws Exception { if (physics != null) physics.finish(); }
    public Map<String,Object> receipt() {
        return RuntimeJson.map("engine","official-game-classes","gameVersion",mindustry.core.Version.buildString(),"jarSha256",OfficialBoot.JAR_SHA256,
            "mode",mode.name(),"frames",frame,"cases",cases.size(),"caseSettings",cases.stream().map(Case::receipt).toList(),"frameContract",mode==Mode.PARTITIONED
                ? "case before+physics; Time.update+tick++; case teamStats+logicVars+entities+after"
                : "all before; Time.update+tick+=delta+updateId++; teamStats+logicVars; entities once; all after");
    }
    @Override public void close() throws Exception {
        try { finish(); } finally { for (Runnable remove:removeEvents) remove.run(); removeEvents.clear(); if (physics!=null) Vars.unitPhysics=previousPhysics; }
    }
}
