package io.github.mindustrysim.game;

import arc.math.Mathf;
import arc.math.geom.Point2;
import arc.util.serialization.JsonValue;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.world.*;
import mindustry.world.blocks.ConstructBlock;
import mindustry.world.blocks.distribution.ItemBridge;
import java.io.*;
import java.util.*;

/**
 * The update and neighbour orders a real game produces (update-order audit 2026-11-13), as world keys of SharedWorldCli.
 * <ul>
 * <li>build: "setblock" (default: CasePlacement.blueprint, Tile.setBlock on air in list order, configs afterwards)
 *     | "construct" (per tile in list order: Build.beginPlace places a ConstructBuild, then ConstructBlock.constructed with
 *     the plan's config: Tile.setBlock over the ConstructBuild, configured, placed(); a builder that finishes one plan
 *     before it starts the next) | "paste" (construct in Schematics.toPlans order: a stable sort of the tile list by
 *     -schematicPriority, so power nodes go last; the case's fixture tiles (ids fixture-*) first: the supply exists
 *     before the paste is built)</li>
 * <li>hashSalt N: N identity hash codes drawn before placement. A fresh JVM repeats its identity-hash sequence, so the
 *     ObjectSet neighbour order (BUILDING-PROXIMITY-ORDER-1607) repeats; a salt gives another sample of it</li>
 * <li>reload: "none" | "start" (SaveIO.write + SaveIO.load of the whole world after placement and power links, before
 *     the warm-up: every load rebuilds in row-major tile order, neighbour lists redrawn from identity hashes) |
 *     "running" (the instrumented world runs reloadAfterTicks game ticks (default: warmupTicks) with its fixtures, is saved
 *     and loaded, then is instrumented again and runs the usual warm-up and windows). true = "start"</li>
 * <li>audit keys: planSort, fixturesFirst (each also implied by paste), playerPlaced (construct: Building.playerPlaced
 *     after each completion, ItemBridge autolink; receipt relinked), framesPerBlock (plain frames after each completion),
 *     preTicks (plain frames before a start reload), rebuild [ids] (after preTicks: break and construct again),
 *     recompute (every building's updateProximity in tile order without a save)</li>
 * </ul>
 * main: {@code --plan-order FILE.msch|BASE64-FILE DATA_DIR} prints the game's own reading of a delivered schematic: its
 * tile order (Schematics.read) and its plan order (Schematics.toPlans), one JSON line.
 */
public final class RealOrder {
    public enum Reload { NONE, START, RUNNING }

    public static final class Options {
        public String build="setblock"; public boolean planSort, fixturesFirst, playerPlaced, recompute;
        public int salt, framesPerBlock, preTicks; public Reload reload=Reload.NONE; public int reloadAfterTicks=-1;
        public List<String> rebuild=new ArrayList<>();
        public static Options of(JsonValue world) {
            Options o=new Options();
            o.build=world.getString("build","setblock");
            if (!List.of("setblock","construct","paste").contains(o.build)) throw new IllegalArgumentException("build "+o.build);
            boolean paste=o.build.equals("paste");
            o.planSort=world.getBoolean("planSort",paste); o.fixturesFirst=world.getBoolean("fixturesFirst",paste);
            o.playerPlaced=world.getBoolean("playerPlaced",false); o.recompute=world.getBoolean("recompute",false);
            o.salt=world.getInt("hashSalt",0); o.framesPerBlock=world.getInt("framesPerBlock",0); o.preTicks=world.getInt("preTicks",0);
            JsonValue r=world.get("reload");
            o.reload=r==null ? Reload.NONE : r.isBoolean() ? (r.asBoolean() ? Reload.START : Reload.NONE) : Reload.valueOf(r.asString().toUpperCase(Locale.ROOT));
            o.reloadAfterTicks=world.getInt("reloadAfterTicks",-1);
            if (world.has("rebuild")) for (JsonValue id:world.get("rebuild")) o.rebuild.add(id.asString());
            if (o.reload!=Reload.START && (o.preTicks>0 || !o.rebuild.isEmpty())) throw new IllegalArgumentException("preTicks and rebuild need reload start");
            return o;
        }
        public boolean constructs() { return !build.equals("setblock"); }
        public Map<String,Object> receipt() {
            return RuntimeJson.map("build",build,"planSort",planSort,"fixturesFirst",fixturesFirst,"hashSalt",salt,
                "reload",reload.name().toLowerCase(Locale.ROOT),"reloadAfterTicks",reloadAfterTicks,"playerPlaced",playerPlaced,
                "framesPerBlock",framesPerBlock,"preTicks",preTicks,"rebuild",rebuild,"recompute",recompute);
        }
    }

    /** The order a case's tiles are built in: planSort (Schematics.toPlans: stable sort by -schematicPriority), then
     *  fixturesFirst (fixture-* tiles moved to the front, their order kept). A new list; tiles are shared. */
    public static List<JsonValue> planOrder(List<JsonValue> tiles, boolean planSort, boolean fixturesFirst) {
        List<JsonValue> out=new ArrayList<>(tiles);
        if (planSort) out.sort(Comparator.comparingInt(t -> -block(t).schematicPriority));   // List.sort is stable
        if (fixturesFirst) {
            List<JsonValue> first=new ArrayList<>(), rest=new ArrayList<>();
            for (JsonValue t:out) (t.getString("id","").startsWith("fixture-") ? first : rest).add(t);
            first.addAll(rest); out=first;
        }
        return out;
    }

    static Block block(JsonValue t) {
        Block b=Vars.content.block(t.getString("block"));
        if (b==null) throw new IllegalArgumentException("Unknown block "+t.getString("block"));
        return b;
    }

    /** Draws n identity hash codes on this thread (HotSpot's per-thread hash sequence advances). */
    public static void saltHashes(int n) { for (int i=0;i<n;i++) System.identityHashCode(new Object()); }

    /** One frame without fixtures or counters (Time.update + entity update). */
    public static void plainFrame() { arc.util.Time.update(); ((SharedWorld.EntityLogic)Vars.logic).frame(); }

    /** A blueprint tile's config as the construct path passes it (point-array power links are not applied, as the judge). */
    static Object config(JsonValue config) { return config(config,false); }
    /** savedPowerLinks (power mode port): a point-array config is the node's saved links (relative Point2[], as a paste
     *  passes them; a target not built yet, e.g. a later node or a cell outside the case, is dropped by the game). */
    static Object config(JsonValue config, boolean savedPowerLinks) {
        if (config==null) return null;
        switch (config.getString("kind","null")) {
            case "point-array": {
                if (!savedPowerLinks) return null;
                var values=config.get("value"); Point2[] points=new Point2[values.size];
                for (int i=0;i<points.length;i++) { var p=values.get(i); points[i]=new Point2(p.getInt("x"),p.getInt("y")); }
                return points;
            }
            case "point": { var p=config.get("value"); return new Point2(p.getInt("x"),p.getInt("y")); }
            case "content": {
                String name=config.getString("contentName");
                if ("liquid".equals(config.getString("contentType",""))) return Vars.content.liquid(name);
                Object c=Vars.content.item(name); return c!=null ? c : Vars.content.liquid(name);
            }
            case "logic": return CasePlacement.logic(config);
            default: return null;
        }
    }

    /** Result of a construct pass: completion order (tile ids), beginPlace refusals per block, bridge relinks. */
    public static final class Built {
        public final List<String> completed=new ArrayList<>(); public final Map<String,Integer> refused=new TreeMap<>();
        public final List<String> relinked=new ArrayList<>();
    }

    /** The builder's completion path, one plan after another, in list order. */
    public static Built construct(List<JsonValue> tiles, int ox, int oy, Team team, boolean player, int framesPerBlock) {
        return construct(tiles,ox,oy,team,player,framesPerBlock,false);
    }
    /** savedPowerLinks: nodes get their saved links as the plan config (power mode port). */
    public static Built construct(List<JsonValue> tiles, int ox, int oy, Team team, boolean player, int framesPerBlock, boolean savedPowerLinks) {
        Built out=new Built();
        for (Block b:Vars.content.blocks()) if (b instanceof ItemBridge bridge) bridge.lastBuild=null;
        for (JsonValue t:tiles) {
            Block block=block(t);
            int x=ox+t.getInt("x"), y=oy+t.getInt("y"), rot=t.getInt("rotation",0);
            Tile tile=Vars.world.tile(x,y);
            Object cfg=config(t.get("config"),savedPowerLinks);
            mindustry.world.Build.beginPlace(null,block,team,x,y,rot,null);
            if (tile.build!=null && tile.build.block==block) {     // an instantBuild block completed inside beginPlace
                if (cfg!=null) tile.build.configured(null,cfg);
                out.completed.add(t.getString("id"));
                continue;
            }
            if (!(tile.build instanceof ConstructBlock.ConstructBuild)) {
                // validPlace refused (e.g. sandbox-only fixture blocks outside sandbox rules): Build.beginPlace's own body
                out.refused.merge(block.name,1,Integer::sum);
                Block previous=tile.block(); Block sub=ConstructBlock.get(block.size);
                tile.setBlock(sub,team,rot);
                ((ConstructBlock.ConstructBuild)tile.build).setConstruct(previous.size==sub.size ? previous : Blocks.air,block);
            }
            ConstructBlock.constructed(tile,block,null,(byte)rot,team,cfg);
            if (tile.build==null || tile.build.block!=block) throw new IllegalStateException("construct failed "+t.getString("id"));
            out.completed.add(t.getString("id"));
            for (int f=0;f<framesPerBlock;f++) plainFrame();
            if (player) {
                Map<Building,Integer> before=new IdentityHashMap<>();
                List<ItemBridge.ItemBridgeBuild> bridges=new ArrayList<>();
                for (JsonValue o:tiles) if (Vars.world.build(ox+o.getInt("x"),oy+o.getInt("y")) instanceof ItemBridge.ItemBridgeBuild ib) { bridges.add(ib); before.put(ib,ib.link); }
                tile.build.playerPlaced(cfg);
                for (var ib:bridges) if (before.get(ib)!=ib.link)
                    out.relinked.add((ib.tileX()-ox)+","+(ib.tileY()-oy)+" "+Point2.x(before.get(ib))+":"+Point2.y(before.get(ib))+"->"+(Point2.x(ib.link)-ox)+","+(Point2.y(ib.link)-oy)+" by "+t.getString("id"));
            }
        }
        return out;
    }

    /** Places a case's tiles (already in build order) by the chosen path. */
    public static Built place(Options o, List<JsonValue> tiles, int ox, int oy, Team team) { return place(o,tiles,ox,oy,team,false); }
    /** savedPowerLinks (power mode port): node point-array configs applied as a paste does. The construct paths pass them
     *  as the plan config (paste builds nodes last; placed() autolinks a node left without links, POWER-PLACED-AUTOLINK-1607);
     *  setblock places every other tile first, then each node in list order: setBlock, its config, placed(). */
    public static Built place(Options o, List<JsonValue> tiles, int ox, int oy, Team team, boolean savedPowerLinks) {
        if (o.constructs()) return construct(tiles,ox,oy,team,o.playerPlaced,o.framesPerBlock,savedPowerLinks);
        if (savedPowerLinks) {
            List<JsonValue> rest=new ArrayList<>(), nodes=new ArrayList<>();
            for (JsonValue t:tiles) (block(t) instanceof mindustry.world.blocks.power.PowerNode ? nodes : rest).add(t);
            CasePlacement.blueprint(rest,ox,oy,team,true);
            for (JsonValue t:nodes) { CasePlacement.blueprint(List.of(t),ox,oy,team,true); Vars.world.build(ox+t.getInt("x"),oy+t.getInt("y")).placed(); }
        } else
        CasePlacement.blueprint(tiles,ox,oy,team,savedPowerLinks);
        Built out=new Built(); for (JsonValue t:tiles) out.completed.add(t.getString("id"));
        return out;
    }

    /** A power source at (x, y) laser-linked to the given buildings (CaseFixtures.linkPower without the fixture). */
    public static Building powerSource(int x, int y, Team team, Collection<Building> buildings) {
        Tile supply=Vars.world.tile(x,y); supply.setBlock(Blocks.powerSource,team,0);
        Building source=supply.build;
        for (Building b:buildings) if (b.power!=null && b!=source) { source.power.links.addUnique(b.pos()); b.power.links.addUnique(source.pos()); }
        source.power.graph.reflow(source);
        return source;
    }

    /** Breaks the given tiles (Tile.remove, as deconstructFinish) and builds them again through the construct path. */
    public static void rebuild(List<JsonValue> again, int ox, int oy, Team team) {
        for (JsonValue t:again) Vars.world.tile(ox+t.getInt("x"),oy+t.getInt("y")).remove();
        construct(again,ox,oy,team,false,0);
        Building supply=Vars.world.build(ox-3,oy-2);
        if (supply!=null && supply.block==Blocks.powerSource) for (JsonValue t:again) {
            Building b=Vars.world.build(ox+t.getInt("x"),oy+t.getInt("y"));
            if (b.power!=null) { supply.power.links.addUnique(b.pos()); b.power.links.addUnique(supply.pos()); supply.power.graph.reflow(supply); }
        }
    }

    /** Every building's updateProximity in tile order (World.endMapLoad's loop) without a save. */
    public static void recompute() { for (Tile t:Vars.world.tiles) if (t.build!=null) t.build.updateProximity(); }

    /** A real SaveIO save and load of the whole world (returns the save size in bytes). Fog stays off. */
    public static int reload(long seed) throws IOException {
        ByteArrayOutputStream saved=new ByteArrayOutputStream();
        mindustry.io.SaveIO.write(saved,new mindustry.io.SaveOptions());
        Mathf.rand.setSeed(seed);
        mindustry.io.SaveIO.load(new ByteArrayInputStream(saved.toByteArray()),Vars.world.context);
        Vars.state.rules.fog=false;
        return saved.size();
    }

    /** Tile ids of the given buildings in Groups.build order (the update order). */
    public static List<String> updateOrder(Map<Building,String> ids) {
        List<String> out=new ArrayList<>();
        mindustry.gen.Groups.build.each(b -> { String id=ids.get(b); if (id!=null) out.add(id); });
        return out;
    }

    public static void main(String[] args) throws Exception {
        if (args.length!=3 || !args[0].equals("--plan-order")) throw new IllegalArgumentException("usage: --plan-order FILE DATA_DIR");
        OfficialBoot.initialize(args[2]);
        var file=java.nio.file.Path.of(args[1]);
        byte[] bytes=java.nio.file.Files.readAllBytes(file);
        boolean msch=bytes.length>=4 && bytes[0]=='m' && bytes[1]=='s' && bytes[2]=='c' && bytes[3]=='h';
        mindustry.game.Schematic s=msch ? mindustry.game.Schematics.read(new ByteArrayInputStream(bytes))
            : mindustry.game.Schematics.readBase64(new String(bytes,java.nio.charset.StandardCharsets.US_ASCII).trim());
        List<Object> tiles=new ArrayList<>(), plans=new ArrayList<>();
        for (var t:s.tiles) tiles.add(RuntimeJson.map("block",t.block.name,"x",(int)t.x,"y",(int)t.y,"rotation",(int)t.rotation));
        int cx=s.width/2, cy=s.height/2;      // toPlans centres on (x, y): plans at t + (x, y) - size/2, so (size/2) keeps tile coordinates
        for (var p:new mindustry.game.Schematics().toPlans(s,cx,cy,false))
            plans.add(RuntimeJson.map("block",p.block.name,"x",p.x,"y",p.y,"rotation",p.rotation));
        System.out.println(RuntimeJson.json(RuntimeJson.map("format",msch ? "msch" : "base64","width",s.width,"height",s.height,
            "gameVersion",mindustry.core.Version.buildString(),"jarSha256",OfficialBoot.JAR_SHA256,"tiles",tiles,"plans",plans)));
        System.exit(0);
    }
    private RealOrder() { }
}
