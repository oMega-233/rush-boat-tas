package worldobserver;

import arc.struct.IntFloatMap;
import arc.struct.IntIntMap;
import arc.struct.IntMap;
import arc.struct.IntSet;
import arc.struct.ObjectSet;
import mindustry.Vars;
import mindustry.ai.types.CommandAI;
import mindustry.ai.types.LogicAI;
import mindustry.core.Version;
import mindustry.entities.units.UnitController;
import mindustry.entities.bullet.BulletType;
import mindustry.entities.units.WeaponMount;
import mindustry.game.Rules;
import mindustry.game.Team;
import mindustry.game.Teams.TeamData;
import mindustry.gen.Building;
import mindustry.gen.Bullet;
import mindustry.gen.Entityc;
import mindustry.gen.Groups;
import mindustry.gen.Payloadc;
import mindustry.gen.Player;
import mindustry.gen.Posc;
import mindustry.gen.Unit;
import mindustry.type.Item;
import mindustry.world.blocks.ConstructBlock.ConstructBuild;
import mindustry.world.blocks.defense.turrets.Turret;
import mindustry.world.blocks.power.PowerGraph;
import mindustry.world.blocks.storage.CoreBlock;
import mindustry.io.SaveOptions;
import mindustry.world.Tile;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.stream.Stream;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Always-on flight recorder: compact unit/bullet/building/event frames (format 2) in gzip segments plus periodic
 * save keyframes, pruned to a rolling window. Reads the world on the game thread; compression and
 * file output run on a private writer thread. It never issues commands or network messages.
 */
final class Flight{
    static final String FORMAT = "2";
    private final Path root;
    private final ThreadPoolExecutor writer = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS,
        new ArrayBlockingQueue<Runnable>(64), runnable -> {
            Thread thread = new Thread(runnable, "world-observer-flight"); thread.setDaemon(true); return thread;
        });
    private long dropped;
    private final IntFloatMap health = new IntFloatMap();
    private final IntIntMap blocks = new IntIntMap(), rotations = new IntIntMap();
    private final IntSet present = new IntSet();
    private final IntSet typesSeen = new IntSet();
    private final StringBuilder text = new StringBuilder(1 << 16);
    // format 2 state (game thread)
    private final StringBuilder events = new StringBuilder(1 << 12);
    private final IntMap<Unit> lastUnits = new IntMap<>();
    private final IntMap<int[]> ext = new IntMap<>();
    private final IntSet seenUnits = new IntSet(), endedUnits = new IntSet(), players = new IntSet(), playersNow = new IntSet();
    private final IntIntMap attrs = new IntIntMap(), turrets = new IntIntMap();
    private final IntSet disabled = new IntSet(), bulletTypesSeen = new IntSet();
    private final ObjectSet<PowerGraph> graphs = new ObjectSet<>();
    private final String[] rules = new String[RULE_FIELDS.length];
    private long nextSlow, droppedEvents;
    private static final int EMPTY_ATTRS = attrHash(new arc.struct.Bits().hashCode(), -1, 0, 0);
    private static final java.lang.reflect.Field[] RULE_FIELDS = ruleFields();

    // Configuration from flight.cfg, refreshed by the flight reload command.
    private static final List<String> CONFIG_KEYS = java.util.Arrays.asList("enabled", "hz", "keySeconds", "retainMinutes", "keepFlights", "bulletCap");
    private boolean enabled = true;
    private float hz = 2f;
    private int keySeconds = 300, retainMinutes = 30, keepFlights = 8, bulletCap = 300;

    private String configError = "";

    private Path dir;
    private String worldId = "";
    private final String processId = UUID.randomUUID().toString();
    private long nextWorldId, nextRecording;
    private long nextBuildingScan;
    private long frameSeq, nextFrame, nextKey, nextStatus, startedWall;
    private long gapFirst, gapFirstWall, gapLastWall;
    private int segment;
    private long frames, frameNanos, maxFrameNanos, lastKeyNanos, keys, baseFrames, baseNanos;
    private long unitNanos, bulletNanos, buildingNanos, slowNanos;
    private String lastKey = "";
    /** Keyframe writer (game thread); created on first use, after the game's save classes exist. */
    private KeyframeSave saver;
    private int keyBytes = 1 << 20;
    private volatile String lastSave = "";
    private volatile String failure;

    // writer-thread state
    private Writer out;
    private Path outputDir;

    Flight(Path observerRoot){
        root = observerRoot.resolve("flight");
        readConfig();
    }

    boolean enabled(){ return enabled; }
    void setEnabled(boolean on){
        enabled = on;
        if(!on) close("disabled");
        status(System.currentTimeMillis());
    }

    String readConfig(){
        Properties p = new Properties();
        Path cfg = root.getParent().resolve("flight.cfg");
        try{
            try(java.io.Reader r = Files.newBufferedReader(cfg, StandardCharsets.UTF_8)){ p.load(r); }
            catch(java.nio.file.NoSuchFileException missing){}
            for(String key : p.stringPropertyNames()){
                if(!CONFIG_KEYS.contains(key)) throw new IllegalArgumentException("unknown setting " + key);
            }
            String enabledValue = prop(p, "enabled", "true");
            if(!enabledValue.equalsIgnoreCase("true") && !enabledValue.equalsIgnoreCase("false")){
                throw new IllegalArgumentException("enabled must be true or false");
            }
            float newHz;
            try{ newHz = Float.parseFloat(prop(p, "hz", "2")); }
            catch(NumberFormatException error){ throw new IllegalArgumentException("hz must be a number"); }
            if(!Float.isFinite(newHz) || newHz < 0.1f || newHz > 10f) throw new IllegalArgumentException("hz must be between 0.1 and 10");
            int newKeySeconds = intSetting(p, "keySeconds", 300, 30);
            int newRetainMinutes = intSetting(p, "retainMinutes", 30, 2);
            int newKeepFlights = intSetting(p, "keepFlights", 8, 1);
            int newBulletCap = intSetting(p, "bulletCap", 300, 0);
            long clock = monotonicMs();
            if(dir != null && hz != newHz) nextFrame = clock + interval(newHz);
            if(dir != null && keys > 0 && keySeconds != newKeySeconds) nextKey = clock + newKeySeconds * 1000L;
            enabled = Boolean.parseBoolean(enabledValue);
            hz = newHz;
            keySeconds = newKeySeconds;
            retainMinutes = newRetainMinutes;
            keepFlights = newKeepFlights;
            bulletCap = newBulletCap;
            configError = "";
        }catch(IOException | IllegalArgumentException error){
            configError = error.getMessage();
            status(System.currentTimeMillis());
            return configError;
        }
        if(!enabled) close("disabled");
        status(System.currentTimeMillis());
        return null;
    }

    private static String prop(Properties p, String key, String fallback){
        return System.getProperty("world-observer.flight." + key, p.getProperty(key, fallback)).trim();
    }

    private static int intSetting(Properties p, String key, int fallback, int minimum){
        int value;
        try{ value = Integer.parseInt(prop(p, key, Integer.toString(fallback))); }
        catch(NumberFormatException error){ throw new IllegalArgumentException(key + " must be an integer"); }
        if(value < minimum) throw new IllegalArgumentException(key + " must be at least " + minimum);
        return value;
    }

    private static boolean inWorld(){
        return Vars.state != null && Vars.state.isGame() && Vars.world.width() > 0;
    }

    String worldId(){
        if(!inWorld()) return "";
        if(worldId.isEmpty()) worldId = processId + "-" + ++nextWorldId;
        return worldId;
    }

    private static long monotonicMs(){ return TimeUnit.NANOSECONDS.toMillis(System.nanoTime()); }
    private static long interval(float rate){ return Math.round(1000.0 / rate); }

    /** Called once per game update. */
    void update(){
        update(monotonicMs(), System.currentTimeMillis());
    }

    void update(long clock, long now){
        try{
            if(!inWorld()) end("left-world");
            else if(!enabled || failure != null) close(failure == null ? "disabled" : "error");
            else{
                if(dir == null) begin(clock, now);
                if(dir != null){
                    boolean key = clock >= nextKey && writer.getQueue().remainingCapacity() >= 3;
                    if(key || clock >= nextFrame){
                        boolean accepted = frame(clock, now, key || segment == 0 || gapFirst != 0);
                        nextFrame = clock + interval(hz);
                        if(key){
                            // Retry at a normal sample if either payload could not be queued.
                            nextKey = accepted && keyframe(now, null, null) ? clock + keySeconds * 1000L : nextFrame;
                        }
                    }
                }
            }
            if(clock >= nextStatus && status(now)) nextStatus = clock + 5000;
        }catch(Exception error){ fail(error); }
    }

    /** World changed: close the current flight; the next update opens a new one. */
    void end(String reason){
        close(reason);
        worldId = "";
    }

    private void close(String reason){
        if(dir == null) return;
        Path closing = dir;
        long now = System.currentTimeMillis();
        String gap = gapRow(frameSeq);
        String tail = events.length() == 0 ? "" : "TAIL\n" + events;
        String line = gap + tail + "E\t" + now + "\t" + reason + "\n";
        int finalSegment = segment;
        long lostFrames = dropped, lostEvents = droppedEvents;
        dir = null;
        events.setLength(0);
        String body = statusBody(now);
        // A recording reserves one queue slot from begin through close.
        if(!enqueue(closing, () -> {
            if(failure == null){
                if(finalSegment == 0) openBaseline(closing, 1, 0, now, 0);
                if(!gap.isEmpty()) appendIndex(closing, gap);
                write(closing, line);
            }
            if(closing.equals(outputDir)) closeSegment();
            String terminal = failure == null ? reason : "error";
            atomic(closing.resolve("terminal.tsv"), "key\tvalue\nended_ms\t" + now + "\nreason\t" + terminal +
                "\ndropped_writes\t" + lostFrames + "\ndropped_events\t" + lostEvents + "\n");
            atomic(closing.resolve("ended.txt"), terminal + "\n");
            if(failure == null) writeStatus(body);
            else persistFailure(closing);
        })) fail(new IllegalStateException("flight close queue reservation lost"));
    }

    void marker(String note){
        if(!recordingEvents()) return;
        events.append("M\t").append(System.currentTimeMillis()).append('\t').append(Observer.clean(note)).append('\n');
    }

    /** Legacy callers receive the queued destination. Request callbacks wait for both files. */
    String save(String name){
        return requestSave(name, null, (path, error) -> {});
    }

    void save(String name, String requestId, BiConsumer<Path, String> done){
        requestSave(name, requestId, done);
    }

    private String requestSave(String name, String requestId, BiConsumer<Path, String> done){
        if(!inWorld()){ done.accept(null, "no-world"); return null; }
        if(writer.getQueue().remainingCapacity() <= 1){ done.accept(null, "save-busy"); return null; }
        long now = System.currentTimeMillis();
        String safe = name == null || name.trim().isEmpty() ? new SimpleDateFormat("yyyyMMdd-HHmmss").format(new Date(now)) :
            name.trim().replaceAll("[^A-Za-z0-9._-]", "_");
        if(requestId != null) safe = safe.substring(0, Math.min(safe.length(), 80)) + "-" + UUID.randomUUID();
        Path target = root.getParent().resolve("saves").resolve(safe + ".msav");
        try{
            if(keyframe(now, target, done)) return target.toString();
        }catch(Exception error){
            done.accept(null, "save-failed:" + error);
            return null;
        }
        done.accept(null, "save-busy");
        return null;
    }

    private void begin(long clock, long now){
        if(writer.getQueue().remainingCapacity() <= 1) return;
        String map = Vars.state.map == null ? "map" : Vars.state.map.name().replaceAll("\\[[^\\]]*\\]", "").replaceAll("[^A-Za-z0-9._-]+", "_");
        if(map.length() > 40) map = map.substring(0, 40);
        String world = worldId();
        Path d = root.resolve(new SimpleDateFormat("yyyyMMdd-HHmmss-SSS").format(new Date(now)) + "-" + map + "-" + processId + "-" + ++nextRecording);
        int keep = keepFlights;
        String info = "key\tvalue\nformat\t" + FORMAT + "\nobserver_version\t" + Observer.VERSION +
            "\nworld_id\t" + world + "\ngame_version\t" + Version.buildString() + "\nrole\t" + role() +
            "\nmap\t" + Observer.clean(Vars.state.map == null ? "" : Vars.state.map.name()) + "\nwidth\t" + Vars.world.width() +
            "\nheight\t" + Vars.world.height() + "\nstarted_ms\t" + now + "\nhz\t" + hz + "\nbullet_cap\t" + bulletCap + "\nplayer_team\t" +
            (Vars.player == null ? "" : Vars.player.team().id) + "\n";
        if(!submit(d, () -> {
            Files.createDirectories(root);
            Files.createDirectory(d);
            atomic(d.resolve("flight.tsv"), info);
            pruneFlights(d, keep);
        })) return;
        dir = d;
        startedWall = now;
        frameSeq = 0; segment = 0; frames = frameNanos = maxFrameNanos = keys = baseFrames = baseNanos = 0;
        unitNanos = bulletNanos = buildingNanos = slowNanos = 0;
        lastKey = ""; lastKeyNanos = 0; gapFirst = 0;
        health.clear(); blocks.clear(); rotations.clear(); typesSeen.clear();
        events.setLength(0); lastUnits.clear(); ext.clear(); endedUnits.clear(); players.clear(); attrs.clear(); turrets.clear(); disabled.clear();
        java.util.Arrays.fill(rules, null); dropped = droppedEvents = 0;
        nextFrame = clock; nextKey = clock + 5000; nextStatus = clock; nextSlow = clock; nextBuildingScan = clock;
    }

    private boolean frame(long clock, long now, boolean baseline){
        frameSeq++;
        if(writer.getQueue().remainingCapacity() <= 1) return dropFrame(now);
        long start = System.nanoTime();
        StringBuilder t = text; t.setLength(0);
        String gap = gapRow(frameSeq - 1);
        t.append(gap);
        long tick = Math.round(Vars.state.tick);
        t.append("F\t").append(frameSeq).append('\t').append(now).append('\t').append(tick).append('\n');
        if(baseline){
            ext.clear(); attrs.clear(); typesSeen.clear(); bulletTypesSeen.clear(); turrets.clear(); disabled.clear();
            blocks.clear(); rotations.clear(); health.clear(); java.util.Arrays.fill(rules, null);
        }
        // event rows collected on the game thread since the previous frame
        t.append(events);
        seenUnits.clear();
        for(Unit unit : Groups.unit){
            if(typesSeen.add(unit.type.id)){
                t.append("T\t").append(unit.type.name).append('\t').append(r1(unit.hitSize / 8f)).append('\t')
                    .append(unit.type.flying ? 1 : 0).append('\t').append(Math.round(unit.maxHealth)).append('\n');
            }
            UnitController c = unit.controller();
            char kind = c instanceof LogicAI ? 'L' : c instanceof CommandAI ? 'C' : c instanceof Player ? 'P' : unit.isPlayer() ? 'P' : 'A';
            Building owner = c instanceof LogicAI ? ((LogicAI)c).controller : null;
            float tx = Float.NaN, ty = Float.NaN;
            if(c instanceof LogicAI){ tx = ((LogicAI)c).moveX / 8f; ty = ((LogicAI)c).moveY / 8f; }
            else if(c instanceof CommandAI && ((CommandAI)c).targetPos != null){ tx = ((CommandAI)c).targetPos.x / 8f; ty = ((CommandAI)c).targetPos.y / 8f; }
            int fire = unit.isShooting ? 1 : 0;
            for(WeaponMount m : unit.mounts) if(m.shoot){ fire |= 2; break; }
            if(unit.dead) fire |= 4;
            t.append("U\t").append(unit.id).append('\t').append(unit.type.name).append('\t').append(unit.team.id).append('\t')
                .append(r1(unit.x / 8f)).append('\t').append(r1(unit.y / 8f)).append('\t').append(Math.round(unit.health)).append('\t')
                .append(num(unit.flag)).append('\t').append(kind).append('\t')
                .append(owner == null ? "" : owner.tileX() + "," + owner.tileY()).append('\t')
                .append(Float.isNaN(tx) ? "" : r1(tx)).append('\t').append(Float.isNaN(ty) ? "" : r1(ty));
            // format 2: rotation (10 degree steps), aim point, fire bits, shield, elevation; a cell is empty when the
            // value equals the unit's previous U row in this segment, so idle units add only six tabs
            int[] last = ext.get(unit.id);
            if(last == null){ last = new int[]{Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE}; ext.put(unit.id, last); }
            cell(t, last, 0, rot10(unit.rotation), false); cell(t, last, 1, Math.round(unit.aimX / 0.8f), true); cell(t, last, 2, Math.round(unit.aimY / 0.8f), true);
            cell(t, last, 3, fire, false); cell(t, last, 4, Math.round(unit.shield), false); cell(t, last, 5, Math.round(unit.elevation * 10f), true);
            t.append('\n');
            int item = unit.stack.amount > 0 ? unit.stack.item.id : -1;
            int payloads = unit instanceof Payloadc ? ((Payloadc)unit).payloads().size : 0;
            int bits = unit.statusBits() == null ? 0 : unit.statusBits().hashCode();
            // carried amounts are compared in quarters of the capacity, so mining does not write a row per frame
            int cap = Math.max(1, unit.type.itemCapacity), amount = unit.stack.amount;
            int h = attrHash(bits, item, amount <= 0 ? 0 : amount >= cap ? 5 : 1 + amount * 4 / cap, payloads);
            if(h != attrs.get(unit.id, EMPTY_ATTRS)){
                attrs.put(unit.id, h);
                t.append("A\t").append(unit.id).append('\t');
                statuses(t, unit);
                t.append('\t').append(item < 0 ? "" : unit.stack.item.name).append('\t').append(item < 0 ? 0 : unit.stack.amount).append('\t').append(payloads).append('\n');
            }
            seenUnits.add(unit.id);
            lastUnits.put(unit.id, unit);
        }
        // units gone without a destroy event (despawn, payload pickup, fog, removal from a snapshot)
        if(lastUnits.size > seenUnits.size){
            IntSet gone = new IntSet();
            for(IntMap.Entry<Unit> e : lastUnits) if(!seenUnits.contains(e.key)) gone.add(e.key);
            IntSet.IntSetIterator it = gone.iterator();
            while(it.hasNext){
                int id = it.next(); Unit u = lastUnits.remove(id); attrs.remove(id, 0); ext.remove(id);
                if(!endedUnits.remove(id)) unitEndRow(t, now, u, "gone");
            }
        }
        playersNow.clear();
        for(Player player : Groups.player){
            playersNow.add(player.id);
            if(players.add(player.id)) t.append("J\t").append(player.id).append('\t').append(player.team().id).append("\tjoin\n");
            t.append("P\t").append(player.id).append('\t').append(player.team().id).append('\t')
                .append(player.unit() == null ? "" : player.unit().id).append('\t').append(r1(player.x / 8f)).append('\t').append(r1(player.y / 8f)).append('\n');
        }
        if(players.size > playersNow.size){
            IntSet left = new IntSet();
            IntSet.IntSetIterator it = players.iterator();
            while(it.hasNext){ int id = it.next(); if(!playersNow.contains(id)) left.add(id); }
            it = left.iterator();
            while(it.hasNext){ int id = it.next(); players.remove(id); t.append("J\t").append(id).append("\t\tleave\n"); }
        }
        long t1 = System.nanoTime();
        unitNanos += t1 - start;
        bullets(t);
        long t2 = System.nanoTime();
        bulletNanos += t2 - t1;
        boolean slow = baseline || clock >= nextSlow;
        if(slow) nextSlow = clock + 5000;
        // Buildings: a full baseline at the start of each segment, otherwise changes about once per second.
        boolean scan = baseline || clock >= nextBuildingScan;
        if(scan) nextBuildingScan = clock + 950;
        if(scan) present.clear();
        if(slow) graphs.clear();
        if(scan || slow) for(TeamData data : Vars.state.teams.present){
            for(Building b : data.buildings){
                if(slow && b.power != null && b.power.graph != null) graphs.add(b.power.graph);
                if(!scan) continue;
                int pos = b.pos();
                present.add(pos);
                int id = (b.block.id << 8) | (b.team.id & 0xff);
                float hp = b.health;
                int known = blocks.get(pos, -1);
                if(known != id || rotations.get(pos, -1) != b.rotation){
                    blocks.put(pos, id); health.put(pos, hp);
                    rotations.put(pos, b.rotation);
                    if(known != id){ turrets.remove(pos, 0); disabled.remove(pos); }
                    t.append("B\t").append(b.tileX()).append('\t').append(b.tileY()).append('\t').append(b.block.name).append('\t')
                        .append(b.team.id).append('\t').append(b.block.size).append('\t').append(b.rotation).append('\t')
                        .append(Math.round(hp)).append('\t').append(Math.round(b.maxHealth)).append('\n');
                }else if(Math.abs(health.get(pos, hp) - hp) >= 1f){
                    health.put(pos, hp);
                    t.append("H\t").append(b.tileX()).append('\t').append(b.tileY()).append('\t').append(Math.round(hp)).append('\n');
                }
                if(!b.enabled){
                    if(disabled.add(pos)) t.append("N\t").append(b.tileX()).append('\t').append(b.tileY()).append("\t0\n");
                }else if(disabled.remove(pos)) t.append("N\t").append(b.tileX()).append('\t').append(b.tileY()).append("\t1\n");
                if(b instanceof Turret.TurretBuild) turret(t, (Turret.TurretBuild)b, pos);
            }
        }
        if(scan && blocks.size > present.size){
            IntSet removed = new IntSet();
            for(IntIntMap.Entry e : blocks) if(!present.contains(e.key)) removed.add(e.key);
            IntSet.IntSetIterator it = removed.iterator();
            while(it.hasNext){
                int pos = it.next(); blocks.remove(pos, 0); rotations.remove(pos, 0); health.remove(pos, 0); turrets.remove(pos, 0); disabled.remove(pos);
                t.append("X\t").append(arc.math.geom.Point2.x(pos)).append('\t').append(arc.math.geom.Point2.y(pos)).append('\n');
            }
        }
        long t3 = System.nanoTime();
        buildingNanos += t3 - t2;
        if(slow) slowRows(t);
        slowNanos += System.nanoTime() - t3;
        String payload = t.toString();
        Path d = dir;
        int target = baseline ? segment + 1 : segment;
        long seq = frameSeq;
        if(!submit(d, () -> {
            if(failure != null) return;
            if(baseline){
                if(!gap.isEmpty()) appendIndex(d, gap);
                openBaseline(d, target, seq, now, tick);
            }
            write(d, payload);
        })) return dropFrame(now);
        segment = target;
        gapFirst = 0;
        events.setLength(0);
        long elapsed = System.nanoTime() - start;
        frames++; frameNanos += elapsed; maxFrameNanos = Math.max(maxFrameNanos, elapsed);
        if(baseline){ baseFrames++; baseNanos += elapsed; }
        return true;
    }

    private boolean dropFrame(long now){
        if(gapFirst == 0){ gapFirst = frameSeq; gapFirstWall = now; }
        gapLastWall = now;
        dropped++;
        return false;
    }

    private String gapRow(long last){
        return gapFirst == 0 ? "" : "GAP\t" + gapFirst + "\t" + last + "\t" + gapFirstWall + "\t" + gapLastWall + "\n";
    }

    /** One carried-forward format 2 cell: empty when unchanged; tenths are written as a decimal. */
    private static void cell(StringBuilder t, int[] last, int i, int value, boolean tenths){
        t.append('\t');
        if(last[i] == value) return;
        last[i] = value;
        if(!tenths){ t.append(value); return; }
        if(value < 0){ t.append('-'); value = -value; }
        t.append(value / 10).append('.').append(value % 10);
    }

    private static int rot10(float degrees){ return Math.round(((degrees % 360f) + 360f) % 360f / 10f) * 10 % 360; }

    private static String className(Object value){
        Class<?> c = value.getClass();
        while(c.isAnonymousClass() && c.getSuperclass() != null) c = c.getSuperclass();
        return c.getSimpleName();
    }

    private static int attrHash(int statusBits, int item, int amount, int payloads){
        return ((statusBits * 31 + item) * 31 + amount) * 31 + payloads;
    }

    private static void statuses(StringBuilder t, Unit unit){
        arc.struct.Bits bits = unit.statusBits();
        if(bits == null) return;
        boolean first = true;
        for(int i = bits.nextSetBit(0); i >= 0; i = bits.nextSetBit(i + 1)){
            mindustry.type.StatusEffect effect = Vars.content.getByID(mindustry.ctype.ContentType.status, i);
            if(effect == null) continue;
            if(!first) t.append(',');
            t.append(effect.name); first = false;
        }
    }

    /** Bounded bullet sample: the first bulletCap bullets of the group, plus the total. */
    private void bullets(StringBuilder t){
        int total = Groups.bullet.size();
        if(total == 0 || bulletCap == 0){ if(total > 0) t.append("Q\t").append(total).append("\t0\n"); return; }
        int written = 0;
        for(Bullet b : Groups.bullet){
            if(written >= bulletCap) break;
            BulletType type = b.type;
            if(type == null) continue;
            Entityc owner = b.owner;
            if(bulletTypesSeen.add(type.id)){
                String source = owner instanceof Unit ? ((Unit)owner).type.name : owner instanceof Building ? ((Building)owner).block.name : "";
                t.append("Y\t").append(type.id).append('\t').append(className(type)).append('\t').append(r1(type.damage)).append('\t')
                    .append(r1(type.splashDamage)).append('\t').append(r1(Math.max(0f, type.splashDamageRadius) / 8f)).append('\t').append(r1(type.speed)).append('\t')
                    .append(r1(type.lifetime)).append('\t').append(source).append('\n');
            }
            t.append("R\t").append(b.id).append('\t').append(type.id).append('\t').append(b.team.id).append('\t')
                .append(r1(b.x / 8f)).append('\t').append(r1(b.y / 8f)).append('\t').append(Math.round(b.rotation())).append('\t')
                .append(r1(b.aimX / 8f)).append('\t').append(r1(b.aimY / 8f)).append('\t');
            ref(t, owner);
            t.append('\n');
            written++;
        }
        t.append("Q\t").append(total).append('\t').append(written).append('\n');
    }

    private static void ref(StringBuilder t, Object entity){
        if(entity instanceof Unit) t.append(((Unit)entity).id);
        else if(entity instanceof Building) t.append("b:").append(((Building)entity).tileX()).append(',').append(((Building)entity).tileY());
    }

    /** Turret aim/target state as the client simulates it; written when it changes (rotation in 3 degree steps). */
    private void turret(StringBuilder t, Turret.TurretBuild b, int pos){
        Posc target = b.target;
        int targetKey = target instanceof Unit ? ((Unit)target).id : target instanceof Building ? -2 - ((Building)target).pos() : -1;
        int h = ((Math.round(b.rotation / 3f) * 31 + (b.isShooting ? 1 : 0)) * 31 + b.totalAmmo) * 31 + targetKey;
        if(turrets.get(pos, 0x7fffffff) == h) return;
        turrets.put(pos, h);
        t.append("G\t").append(b.tileX()).append('\t').append(b.tileY()).append('\t').append(Math.round(b.rotation)).append('\t')
            .append(b.isShooting ? 1 : 0).append('\t').append(b.totalAmmo).append('\t');
        ref(t, target);
        t.append('\n');
    }

    /** Every five seconds (and at each segment start): wave/state, power graphs, core items, rule changes. */
    private void slowRows(StringBuilder t){
        t.append("V\t").append(Vars.state.wave).append('\t').append(Math.round(Vars.state.wavetime / 60f)).append('\t').append(Vars.state.enemies).append('\t')
            .append(Groups.unit.size()).append('\t').append(Groups.bullet.size()).append('\t').append(Vars.state.isPaused() ? 1 : 0).append('\t')
            .append(Vars.state.gameOver ? 1 : 0).append('\n');
        int eligible = 0, written = 0;
        Rules r = Vars.state.rules;
        IntSet cheatingTeams = new IntSet();
        SnapshotTelemetry.eachTeamRule(r, (id, rule) -> { if(rule.cheat) cheatingTeams.add(id); });
        for(PowerGraph g : graphs){
            // Use rates computed with the delta of the graph's own update. Input includes transfers.
            boolean cheating = !g.consumers.isEmpty() && cheatingTeams.contains(g.consumers.first().team.id);
            float input = g.getLastScaledPowerIn() * 60f, needed = g.getLastScaledPowerOut() * 60f;
            if(g.all.size < 2 && !cheating && input == 0f && needed == 0f) continue;
            eligible++;
            if(written >= 400) continue;
            written++;
            Building first = g.all.isEmpty() ? null : g.all.first();
            t.append("W\t").append(g.getID()).append('\t').append(first == null ? "" : first.tileX() + "," + first.tileY()).append('\t').append(g.all.size).append('\t')
                .append(!cheating && Float.isFinite(input) ? Float.toString(input) : "").append('\t')
                .append(!cheating && Float.isFinite(needed) ? Float.toString(needed) : "").append('\t')
                .append(cheating ? "" : Long.toString(Math.round((double)g.getLastPowerStored()))).append('\t')
                .append(cheating ? "" : Long.toString(Math.round((double)g.getLastCapacity()))).append('\t')
                .append(Math.round(g.getSatisfaction() * 100f)).append('\n');
        }
        t.append("WQ\t").append(graphs.size).append('\t').append(eligible).append('\t').append(written).append('\n');
        graphs.clear();
        for(TeamData data : Vars.state.teams.present){
            CoreBlock.CoreBuild core = data.core();
            if(core == null || core.items == null) continue;
            t.append("I\t").append(data.team.id).append('\t').append(core.tileX()).append(',').append(core.tileY()).append('\t').append(data.cores.size).append('\t');
            boolean first = true;
            for(Item item : Vars.content.items()){
                int amount = core.items.get(item);
                if(amount <= 0) continue;
                if(!first) t.append(',');
                t.append(item.name).append('=').append(amount); first = false;
            }
            t.append('\n');
        }
        for(int i = 0; i < RULE_FIELDS.length; i++){
            String value;
            try{
                Object v = RULE_FIELDS[i].get(r);
                value = v instanceof Team ? Integer.toString(((Team)v).id) : String.valueOf(v);
            }catch(IllegalAccessException error){ continue; }
            if(!value.equals(rules[i])){
                rules[i] = value;
                t.append("O\t").append(RULE_FIELDS[i].getName()).append('\t').append(Observer.clean(value)).append('\n');
            }
        }
    }

    private static java.lang.reflect.Field[] ruleFields(){
        List<java.lang.reflect.Field> out = new ArrayList<>();
        for(java.lang.reflect.Field f : Rules.class.getFields()){
            if(java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
            Class<?> type = f.getType();
            if(type.isPrimitive() || type == String.class || type == Team.class) out.add(f);
        }
        out.sort(Comparator.comparing(java.lang.reflect.Field::getName));
        return out.toArray(new java.lang.reflect.Field[0]);
    }

    private void unitEndRow(StringBuilder t, long wall, Unit u, String reason){
        t.append("D\t").append(wall).append('\t').append(u.id).append('\t').append(u.type.name).append('\t').append(u.team.id).append('\t')
            .append(r1(u.x / 8f)).append('\t').append(r1(u.y / 8f)).append('\t').append(Math.round(u.health)).append('\t').append(reason).append('\n');
    }

    // ---- game-thread event hooks (registered by WorldObserver); rows go into the next frame ----

    private boolean recordingEvents(){
        if(dir == null || failure != null) return false;
        if(events.length() >= 256 * 1024){ droppedEvents++; return false; }
        return true;
    }

    /** UnitDestroyEvent: fires on clients when the server's death call destroys the unit (or a wreck lands). */
    void unitDestroyed(Unit unit){
        if(unit == null || !recordingEvents()) return;
        endedUnits.add(unit.id);
        unitEndRow(events, System.currentTimeMillis(), unit, "destroyed");
    }

    void blockEvent(Tile tile, String reason, Unit unit){
        if(tile == null || !recordingEvents()) return;
        Building b = tile.build;
        String block = b == null ? tile.block().name : b.block.name;
        if(reason.equals("deconstructed") && b instanceof ConstructBuild && ((ConstructBuild)b).current != null){
            block = ((ConstructBuild)b).current.name;
        }
        events.append("Z\t").append(System.currentTimeMillis()).append('\t').append(tile.x).append('\t').append(tile.y).append('\t')
            .append(block).append('\t').append(b == null ? tile.team().id : b.team.id).append('\t').append(reason).append('\t');
        ref(events, unit);
        events.append('\n');
    }

    void chat(Player player, String message){
        if(message == null || !recordingEvents()) return;
        events.append("C\t").append(System.currentTimeMillis()).append('\t').append(player == null ? "" : player.id).append('\t')
            .append(player == null ? "" : player.team().id).append('\t').append(Observer.clean(message.length() > 400 ? message.substring(0, 400) : message)).append('\n');
    }

    void config(Building build, Player player, Object value){
        if(build == null || !recordingEvents()) return;
        String v;
        if(value == null) v = "";
        else if(value instanceof byte[]) v = "bytes:" + ((byte[])value).length;
        else if(value instanceof mindustry.ctype.MappableContent) v = ((mindustry.ctype.MappableContent)value).name;
        else if(value instanceof Building) v = "b:" + ((Building)value).tileX() + "," + ((Building)value).tileY();
        else if(value instanceof Unit) v = "u:" + ((Unit)value).id;
        else if(value instanceof arc.math.geom.Point2[]) v = "points:" + ((arc.math.geom.Point2[])value).length;
        else v = String.valueOf(value);
        if(v.length() > 80) v = v.substring(0, 80) + "...";
        events.append("K\t").append(System.currentTimeMillis()).append('\t').append(build.tileX()).append('\t').append(build.tileY()).append('\t')
            .append(build.block.name).append('\t').append(player == null ? "" : player.id).append('\t').append(Observer.clean(v)).append('\n');
    }

    void unitControl(Player player, Unit unit){
        if(player == null || !recordingEvents()) return;
        events.append("L\t").append(System.currentTimeMillis()).append('\t').append(player.id).append('\t');
        ref(events, unit);
        events.append('\n');
    }

    /** Serialises the world on the game thread (no SaveWriteEvent, {@link KeyframeSave}); compression and output run on the writer. */
    private boolean keyframe(long now, Path copy, BiConsumer<Path, String> done) throws IOException{
        if(writer.getQueue().remainingCapacity() <= 1) return false;
        long start = System.nanoTime();
        if(saver == null) saver = KeyframeSave.create();
        saver.verify();
        ByteArrayOutputStream raw = new ByteArrayOutputStream(keyBytes);
        DataOutputStream stream = new DataOutputStream(raw);
        saver.writeSave(stream, new SaveOptions());
        stream.flush();
        keyBytes = Math.max(keyBytes, raw.size() + (raw.size() >> 4));
        Path d = failure == null ? dir : null;
        boolean terrain = keys == 0 || copy != null;
        int w = Vars.world.width(), h = Vars.world.height();
        int[] colors = terrain ? terrainColors(w, h) : null;
        long elapsed = System.nanoTime() - start;
        String name = String.format("key-%06d-%05d.msav", frameSeq, keys + 1);
        String index = "K\t" + frameSeq + "\t" + now + "\t" + Math.round(Vars.state.tick) + "\t" + name + "\t" + (elapsed / 1000) + "\n";
        int retain = retainMinutes;
        if(!submit(d, () -> {
            byte[] packed, image;
            try{
                packed = deflate(raw);
                image = colors == null ? null : png(colors, w, h);
            }catch(IOException | RuntimeException error){
                if(copy != null) done.accept(null, "save-failed:" + error);
                if(d != null) throw error;
                return;
            }
            if(copy != null){
                String error = null;
                try{
                    Files.createDirectories(copy.getParent());
                    String basename = copy.getFileName().toString();
                    Path png = copy.resolveSibling(basename.substring(0, basename.length() - ".msav".length()) + "-terrain.png");
                    atomicBytes(png, image);
                    atomicBytes(copy, packed);
                    lastSave = copy.toString();
                }catch(IOException | RuntimeException problem){ error = "save-failed:" + problem; }
                done.accept(error == null ? copy : null, error);
            }
            if(d != null && failure == null){
                atomicBytes(d.resolve(name), packed);
                if(image != null) atomicBytes(d.resolve("terrain.png"), image);
                appendIndex(d, index);
                prune(d, now, retain);
            }
        })) return false;
        if(d != null){
            keys++;
            lastKeyNanos = elapsed;
            lastKey = name;
        }
        return true;
    }

    /** Floor colour, or the static wall colour; team buildings are left to the frames. */
    private static int[] terrainColors(int w, int h){
        int[] c = new int[w * h];
        for(int y = 0; y < h; y++) for(int x = 0; x < w; x++){
            Tile tile = Vars.world.tile(x, y);
            int rgba;
            if(tile.build == null && tile.block() != mindustry.content.Blocks.air) rgba = tile.block().mapColor.rgba();
            else rgba = tile.floor().mapColor.rgba();
            if(tile.floor().isDeep()) rgba = darken(rgba);
            c[(h - 1 - y) * w + x] = rgba;
        }
        return c;
    }

    private static int darken(int rgba){
        int r = (rgba >>> 24) & 0xff, g = (rgba >>> 16) & 0xff, b = (rgba >>> 8) & 0xff;
        return ((r * 3 / 4) << 24) | ((g * 3 / 4) << 16) | ((b * 3 / 4) << 8) | 0xff;
    }

    private boolean status(long now){
        if(failure != null) return true;
        String body = statusBody(now);
        return submit(dir, () -> { if(failure == null) writeStatus(body); });
    }

    private String statusBody(long now){
        StringBuilder s = new StringBuilder("key\tvalue\n");
        Observer.row(s, "flight", enabled ? (dir == null ? "waiting-for-world" : "recording") : "off");
        Observer.row(s, "dir", dir == null ? "" : dir.getFileName());
        Observer.row(s, "started_ms", dir == null ? 0 : startedWall);
        Observer.row(s, "wall_ms", now);
        Observer.row(s, "config_error", configError);
        Observer.row(s, "hz", hz); Observer.row(s, "key_seconds", keySeconds); Observer.row(s, "retain_minutes", retainMinutes);
        Observer.row(s, "keep_flights", keepFlights); Observer.row(s, "bullet_cap", bulletCap);
        Observer.row(s, "frames", frames); Observer.row(s, "segments", segment); Observer.row(s, "keyframes", keys);
        Observer.row(s, "frame_mean_us", frames == 0 ? 0 : frameNanos / frames / 1000);
        Observer.row(s, "frame_max_us", maxFrameNanos / 1000);
        Observer.row(s, "frame_steady_mean_us", frames == baseFrames ? 0 : (frameNanos - baseNanos) / (frames - baseFrames) / 1000);
        Observer.row(s, "baseline_mean_us", baseFrames == 0 ? 0 : baseNanos / baseFrames / 1000);
        Observer.row(s, "frame_parts_us", frames == 0 ? "" : "units=" + unitNanos / frames / 1000 + " bullets=" + bulletNanos / frames / 1000 +
            " buildings=" + buildingNanos / frames / 1000 + " slow=" + slowNanos / frames / 1000);
        Observer.row(s, "last_key", lastKey); Observer.row(s, "last_key_ms", lastKeyNanos / 1000000.0);
        Observer.row(s, "key_fast", saver == null ? "" : saver.state());
        Observer.row(s, "last_save", lastSave);
        Observer.row(s, "dropped_writes", dropped);
        Observer.row(s, "dropped_events", droppedEvents);
        return s.toString();
    }

    private void writeStatus(String body) throws IOException{
        Files.createDirectories(root);
        atomic(root.resolve("status.tsv"), body);
    }

    /** Recording callbacks share this failure path without waiting on the writer. */
    void fail(Exception error){
        if(failure != null) return;
        failure = error.toString();
        arc.util.Log.err("World Observer flight recorder stopped", error);
        if(dir != null) close("error");
        else enqueue(null, () -> persistFailure(null));
    }

    private interface Task{ void run() throws IOException; }

    private boolean submit(Path d, Task task){
        return writer.getQueue().remainingCapacity() > 1 && enqueue(d, task);
    }

    private boolean enqueue(Path d, Task task){
        try{
            writer.execute(() -> {
                try{ task.run(); }
                catch(Exception error){
                    if(failure == null) failure = error.toString();
                    arc.util.Log.err("World Observer flight writer failed", error);
                    try{ closeSegment(); }
                    catch(IOException closeError){ arc.util.Log.err(closeError); }
                    persistFailure(d);
                }
            });
            return true;
        }catch(RejectedExecutionException full){ return false; }
    }

    // Shutdown/tests may wait. Game event callbacks never use this barrier.
    void await() throws Exception{
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        FutureTask<Void> barrier = new FutureTask<>(() -> null);
        writer.prestartCoreThread();
        if(!writer.getQueue().offer(barrier, 20, TimeUnit.SECONDS)) throw new java.util.concurrent.TimeoutException("flight writer queue");
        barrier.get(Math.max(0L, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
    }

    // ---- writer thread ----

    private void persistFailure(Path d){
        if(d != null){
            try{
                atomic(d.resolve("error.txt"), failure + "\n");
                if(!Files.exists(d.resolve("ended.txt"))) atomic(d.resolve("ended.txt"), "error\n");
            }
            catch(IOException error){ arc.util.Log.err(error); }
        }
        try{
            Files.createDirectories(root);
            atomic(root.resolve("error.txt"), failure + "\n");
            StringBuilder s = new StringBuilder("key\tvalue\n");
            Observer.row(s, "flight", "error");
            Observer.row(s, "dir", d == null ? "" : d.getFileName());
            Observer.row(s, "wall_ms", System.currentTimeMillis());
            Observer.row(s, "error", failure);
            writeStatus(s.toString());
        }catch(IOException error){ arc.util.Log.err(error); }
    }

    private void openBaseline(Path d, int segment, long seq, long now, long tick) throws IOException{
        closeSegment();
        Path file = d.resolve(String.format("frames-%05d.tsv.gz", segment));
        OutputStream stream = new GZIPOutputStream(Files.newOutputStream(file), 1 << 16, true);
        out = new java.io.OutputStreamWriter(stream, StandardCharsets.UTF_8);
        outputDir = d;
        out.write("# world-observer flight format=" + FORMAT + "\n");
        appendIndex(d, "S\t" + segment + "\t" + seq + "\t" + now + "\t" + tick + "\n");
    }

    private void write(Path d, String payload) throws IOException{
        if(!d.equals(outputDir)) throw new IOException("No open flight segment for " + d.getFileName());
        out.write(payload);
        out.flush();
    }

    private void closeSegment() throws IOException{
        Writer closing = out;
        out = null;
        outputDir = null;
        if(closing != null) closing.close();
    }

    private static void appendIndex(Path d, String line) throws IOException{
        Files.write(d.resolve("index.tsv"), line.getBytes(StandardCharsets.UTF_8),
            java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
    }

    /** Retain the segment and last preceding keyframe at the rolling window boundary. */
    private static void prune(Path d, long now, int retainMinutes) throws IOException{
        long cutoff = now - retainMinutes * 60000L;
        Path index = d.resolve("index.tsv");
        List<String> lines = Files.readAllLines(index, StandardCharsets.UTF_8);
        List<String> keep = new ArrayList<>();
        List<Path> remove = new ArrayList<>();
        int anchorKey = -1;
        long anchorTime = Long.MIN_VALUE;
        for(int i = 0; i < lines.size(); i++){
            String[] f = lines.get(i).split("\t");
            if(!f[0].equals("K")) continue;
            long wall = Long.parseLong(f[2]);
            if(wall <= cutoff && wall >= anchorTime){ anchorKey = i; anchorTime = wall; }
        }
        long nextSegment = Long.MAX_VALUE;
        for(int i = lines.size() - 1; i >= 0; i--){
            String line = lines.get(i);
            String[] f = line.split("\t");
            if(f[0].equals("S")){
                if(nextSegment <= cutoff) remove.add(d.resolve(String.format("frames-%05d.tsv.gz", Integer.parseInt(f[1]))));
                else keep.add(line);
                nextSegment = Long.parseLong(f[3]);
            }else if(f[0].equals("K") && Long.parseLong(f[2]) < cutoff && i != anchorKey){
                remove.add(d.resolve(f[4]));
            }else if(!f[0].equals("GAP") || Long.parseLong(f[4]) >= cutoff) keep.add(line);
        }
        if(keep.size() == lines.size()) return;
        java.util.Collections.reverse(keep);
        atomic(index, String.join("\n", keep) + "\n");
        for(Path path : remove) Files.deleteIfExists(path);
    }

    private static final java.util.regex.Pattern FLIGHT_NAME = java.util.regex.Pattern.compile(
        "\\d{8}-\\d{6}-(?:[A-Za-z0-9._-]{0,40}|\\d{3}-[A-Za-z0-9._-]{0,40}-[a-f0-9-]{36}-\\d+)");

    private static Long ownedFlightStart(Path path){
        if(!FLIGHT_NAME.matcher(path.getFileName().toString()).matches() || Files.isSymbolicLink(path)) return null;
        if(Files.exists(path.resolve("window.txt"), java.nio.file.LinkOption.NOFOLLOW_LINKS)) return null;
        Path meta = path.resolve("flight.tsv");
        if(!Files.isRegularFile(meta, java.nio.file.LinkOption.NOFOLLOW_LINKS)) return null;
        try{
            List<String> lines = Files.readAllLines(meta, StandardCharsets.UTF_8);
            if(lines.isEmpty() || !lines.get(0).equals("key\tvalue") ||
                !(lines.contains("format\t1") || lines.contains("format\t2")) ||
                lines.stream().noneMatch(line -> line.startsWith("game_version\t"))) return null;
            for(String line : lines) if(line.startsWith("started_ms\t")) return Long.parseLong(line.substring("started_ms\t".length()));
        }catch(IOException | NumberFormatException error){ return null; }
        return null;
    }

    private void pruneFlights(Path current, int keep) throws IOException{
        try(Stream<Path> list = Files.list(root)){
            java.util.Map<Path, Long> start = new java.util.HashMap<>();
            list.filter(path -> !current.equals(path)).forEach(path -> {
                Long wall = ownedFlightStart(path);
                if(wall != null) start.put(path, wall);
            });
            Path[] dirs = start.keySet().stream()
                .sorted(Comparator.comparingLong((Path path) -> start.get(path)).thenComparing(Path::getFileName))
                .toArray(Path[]::new);
            for(int i = 0; i < dirs.length - keep + 1; i++) deleteTree(dirs[i]);
        }
    }

    private static byte[] deflate(ByteArrayOutputStream raw) throws IOException{
        ByteArrayOutputStream z = new ByteArrayOutputStream(raw.size() / 3 + 64);
        try(DeflaterOutputStream d = new DeflaterOutputStream(z, new Deflater(1), 1 << 16)){ raw.writeTo(d); }
        return z.toByteArray();
    }

    /** Minimal RGB PNG encoder (no image library on either side). */
    static byte[] png(int[] rgba, int w, int h) throws IOException{
        ByteArrayOutputStream rows = new ByteArrayOutputStream(w * h * 3 + h);
        for(int y = 0; y < h; y++){
            rows.write(0);
            for(int x = 0; x < w; x++){ int c = rgba[y * w + x]; rows.write(c >>> 24); rows.write(c >>> 16); rows.write(c >>> 8); }
        }
        ByteArrayOutputStream z = new ByteArrayOutputStream();
        try(DeflaterOutputStream d = new DeflaterOutputStream(z, new Deflater(6))){ rows.writeTo(d); }
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        png.write(new byte[]{(byte)0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'});
        ByteArrayOutputStream ihdr = new ByteArrayOutputStream();
        DataOutputStream ih = new DataOutputStream(ihdr);
        ih.writeInt(w); ih.writeInt(h); ih.write(8); ih.write(2); ih.write(0); ih.write(0); ih.write(0);
        chunk(png, "IHDR", ihdr.toByteArray());
        chunk(png, "IDAT", z.toByteArray());
        chunk(png, "IEND", new byte[0]);
        return png.toByteArray();
    }

    private static void chunk(ByteArrayOutputStream png, String type, byte[] data) throws IOException{
        DataOutputStream out = new DataOutputStream(png);
        out.writeInt(data.length);
        byte[] t = type.getBytes(StandardCharsets.US_ASCII);
        out.write(t); out.write(data);
        CRC32 crc = new CRC32(); crc.update(t); crc.update(data);
        out.writeInt((int)crc.getValue());
    }

    private static void atomic(Path path, String text) throws IOException{ atomicBytes(path, text.getBytes(StandardCharsets.UTF_8)); }

    private static void atomicBytes(Path path, byte[] bytes) throws IOException{
        Path temporary = path.resolveSibling(path.getFileName() + ".tmp");
        Files.write(temporary, bytes);
        try{ Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
        catch(java.nio.file.AtomicMoveNotSupportedException unsupported){ Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING); }
    }

    private static void deleteTree(Path path) throws IOException{
        try(Stream<Path> stream = Files.walk(path)){
            for(Path file : (Iterable<Path>)stream.sorted(Comparator.reverseOrder())::iterator) Files.delete(file);
        }
    }

    private static String r1(float v){ return Float.toString(Math.round(v * 10f) / 10f); }
    private static String num(double v){ return v == Math.rint(v) && Math.abs(v) < 1e15 ? Long.toString((long)v) : Double.toString(v); }
    private static String role(){ return Vars.net.client() ? "client" : Vars.net.server() ? "server" : "singleplayer"; }
}
