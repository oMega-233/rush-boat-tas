package worldobserver;

import arc.math.Mathf;
import arc.util.Structs;
import arc.util.io.Writes;
import mindustry.Vars;
import mindustry.gen.Building;
import mindustry.io.SaveIO;
import mindustry.io.SaveOptions;
import mindustry.io.SaveVersion;
import mindustry.io.TypeIO;
import mindustry.logic.LExecutor;
import mindustry.logic.LVar;
import mindustry.world.Tile;
import mindustry.world.blocks.logic.LogicBlock;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicLink;

import java.io.ByteArrayOutputStream;
import java.io.DataOutput;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.IdentityHashMap;

/**
 * The game's current save format with a cheaper map region. The game's own {@code LogicBuild.write} deflates each
 * processor's whole program on every save (about 0.3 ms per processor; 0.6 s for 1900 processors). Programs and
 * links rarely change, so this writer keeps each processor's compressed program between keyframes and writes the
 * remaining processor fields exactly as the game does. Every other region and every other building uses the
 * game's own writer.
 *
 * <p>The fast path stays off until {@link #verify} has compared this map region byte for byte with the game's own
 * on the live world; a mismatch (another game build or a mod that changes processor saves) turns it off for the
 * process, and keyframes fall back to the game's writer.
 */
final class KeyframeSave extends SaveVersion{
    /** Processor fields written by this class correspond to {@code LogicBuild.version()} 5. */
    private static final int LOGIC_VERSION = 5;

    private IdentityHashMap<Building, Program> programs = new IdentityHashMap<>(), next = new IdentityHashMap<>();
    /** "pending" until the first verification, then "on" or "off:REASON". */
    private String state;
    /** Processors written through the fast path since the last {@link #verify}. */
    private int fastWrites;

    private KeyframeSave(int version, String state){
        super(version);
        this.state = state;
    }

    /** Uses the fast path only where the game's newest save class adds nothing to {@link SaveVersion}. */
    static KeyframeSave create(){
        SaveVersion game = SaveIO.getSaveWriter();
        Class<?> type = game.getClass();
        boolean plain = type.getSuperclass() == SaveVersion.class && type.getDeclaredMethods().length == 0;
        return new KeyframeSave(game.version, plain ? "pending" : "off:save-class-" + type.getSimpleName());
    }

    String state(){ return state; }

    boolean fast(){ return state.equals("on"); }

    /**
     * Compares this map region with the game's own on the current world (same tick, no update between) and
     * enables the fast path when they are identical and at least one processor took it; a world without
     * processors proves nothing and leaves the check pending. Costs one ordinary game save of the map region.
     */
    void verify() throws IOException{
        if(!state.equals("pending")) return;
        byte[] game = region(SaveIO.getSaveWriter());
        fastWrites = 0;
        byte[] ours = region(this);
        int at = mismatch(game, ours);
        if(at >= 0){
            state = "off:map-region-differs-at-" + at;
            programs.clear();
        }else if(fastWrites > 0) state = "on";
    }

    static byte[] region(SaveVersion version) throws IOException{
        ByteArrayOutputStream raw = new ByteArrayOutputStream(1 << 20);
        DataOutputStream stream = new DataOutputStream(raw);
        version.writeRegion("map", stream, version::writeMap);
        stream.flush();
        return raw.toByteArray();
    }

    static int mismatch(byte[] a, byte[] b){
        int n = Math.min(a.length, b.length);
        for(int i = 0; i < n; i++) if(a[i] != b[i]) return i;
        return a.length == b.length ? -1 : n;
    }

    /** One whole save; the map region takes the fast path only once verified. */
    void writeSave(DataOutputStream stream, SaveOptions options) throws IOException{
        stream.write(SaveIO.header);
        stream.writeInt(version);
        if(fast()) write(stream, options);
        else SaveIO.getSaveWriter().write(stream, options);
    }

    /** Copy of {@code SaveVersion.writeMap}, except processors go through {@link #writeBuilding}. */
    @Override
    public void writeMap(DataOutput stream) throws IOException{
        int width = Vars.world.width(), size = width * Vars.world.height();
        stream.writeShort(width);
        stream.writeShort(Vars.world.height());

        for(int i = 0; i < size; i++){
            Tile tile = Vars.world.tiles.geti(i);
            stream.writeShort(tile.floorID());
            stream.writeShort(tile.overlayID());
            int consecutives = 0;
            for(int j = i + 1; j < size && consecutives < 255; j++){
                Tile nextTile = Vars.world.tiles.geti(j);
                if(nextTile.floorID() != tile.floorID() || nextTile.overlayID() != tile.overlayID()) break;
                consecutives++;
            }
            stream.writeByte(consecutives);
            i += consecutives;
        }

        for(int i = 0; i < size; i++){
            Tile tile = Vars.world.tiles.geti(i);
            stream.writeShort(tile.blockID());
            boolean savedata = tile.shouldSaveData();
            stream.writeByte((byte)((tile.build != null ? 1 : 0) | (savedata ? 4 : 0)));
            if(savedata){
                stream.writeByte(tile.data);
                stream.writeByte(tile.floorData);
                stream.writeByte(tile.overlayData);
                stream.writeInt(tile.extraData);
            }
            if(tile.build != null){
                if(tile.isCenter()){
                    stream.writeBoolean(true);
                    Building build = tile.build;
                    writeChunk(stream, out -> {
                        out.b(build.version());
                        writeBuilding(build, out);
                    });
                }else{
                    stream.writeBoolean(false);
                }
            }else if(!savedata){
                int consecutives = 0;
                for(int j = i + 1; j < size && consecutives < 255; j++){
                    Tile nextTile = Vars.world.tiles.geti(j);
                    if(nextTile.blockID() != tile.blockID() || savedata != nextTile.shouldSaveData()) break;
                    consecutives++;
                }
                stream.writeByte(consecutives);
                i += consecutives;
            }
        }
        // Drop programs of processors that no longer exist.
        IdentityHashMap<Building, Program> used = next;
        next = programs;
        next.clear();
        programs = used;
    }

    private void writeBuilding(Building build, Writes out){
        if(build.getClass() != LogicBuild.class || build.version() != LOGIC_VERSION){
            build.writeAll(out);
            return;
        }
        LogicBuild logic = (LogicBuild)build;
        Program program = programs.get(build);
        if(program == null || !program.matches(logic)) program = new Program(logic);
        next.put(build, program);
        fastWrites++;
        build.writeBase(out);
        writeLogic(logic, program.compressed, out);
    }

    /** Copy of {@code LogicBuild.write} (version 5) with the compressed program supplied. */
    private static void writeLogic(LogicBuild build, byte[] compressed, Writes write){
        write.i(compressed.length);
        write.b(compressed);

        LExecutor executor = build.executor;
        boolean writeUnit = executor.unit != null && executor.unit.objval != null;
        int count = Structs.count(executor.vars, v -> !(v.isobj && v.objval == null)) + (writeUnit ? 1 : 0);
        write.i(count);
        if(writeUnit){
            write.str("@unit");
            TypeIO.writeObject(write, executor.unit.objval);
        }
        for(LVar v : executor.vars){
            if(v.isobj && v.objval == null) continue;
            write.str(v.name);
            TypeIO.writeObject(write, v.isobj ? v.objval : v.numval);
        }

        write.i(0); // no memory

        LogicBlock block = (LogicBlock)build.block;
        if(block.privileged) write.s(Mathf.clamp(build.ipt, 1, block.maxInstructionsPerTick));
        else write.s(build.ipt == block.instructionsPerTick ? 0 : Mathf.clamp(build.ipt, 1, block.instructionsPerTick));

        TypeIO.writeString(write, build.tag);
        write.s(build.iconTag);

        int waits = 0;
        for(Object instruction : executor.instructions) if(instruction instanceof LExecutor.WaitI) waits++;
        write.s(waits);
        for(int i = 0; i < executor.instructions.length; i++){
            if(executor.instructions[i] instanceof LExecutor.WaitI){
                write.s(i);
                write.f(((LExecutor.WaitI)executor.instructions[i]).curTime);
            }
        }

        write.f(build.accumulator);
    }

    /** A processor's compressed program and the code and links it was made from. */
    private static final class Program{
        final String code;
        final int[] xy;
        final String[] names;
        final byte[] compressed;

        Program(LogicBuild build){
            code = build.code;
            int n = build.links.size;
            xy = new int[n * 2];
            names = new String[n];
            for(int i = 0; i < n; i++){
                LogicLink link = build.links.get(i);
                xy[i * 2] = link.x; xy[i * 2 + 1] = link.y; names[i] = link.name;
            }
            compressed = LogicBlock.compress(code, build.links);
        }

        /** Code strings are replaced, never edited, so identity is enough; links are mutable and compared. */
        boolean matches(LogicBuild build){
            if(build.code != code || build.links.size != names.length) return false;
            for(int i = 0; i < names.length; i++){
                LogicLink link = build.links.get(i);
                if(link.x != xy[i * 2] || link.y != xy[i * 2 + 1] || !link.name.equals(names[i])) return false;
            }
            return true;
        }
    }

}
