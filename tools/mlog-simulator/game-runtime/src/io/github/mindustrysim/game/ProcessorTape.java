package io.github.mindustrysim.game;

import arc.util.Time;
import mindustry.ctype.MappableContent;
import mindustry.game.Team;
import mindustry.gen.*;
import mindustry.logic.*;
import mindustry.logic.LExecutor.*;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;

import java.io.*;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.GZIPOutputStream;

/**
 * Exact input and effect tape of selected processors on the official runtime (mlog-asm SPEC 16.3), replayed on the
 * stock {@code LExecutor} by {@link TapeReplay}. Generalises the Zenith probe's FactoryInstructionTape (same line
 * kinds) for any probe: {@link #attach} wraps one processor's instructions after its code is loaded, {@link
 * #observeWriters} wraps the {@code write} instructions of every other processor (external writes), and the probe
 * calls {@link #frame} once per frame before the game update and {@link #write} at the end. The hot path stores
 * primitives and references; values are formatted when the tape is written.
 *
 * <p>One gzip TSV per processor ({@code tape-LABEL.tsv.gz}):</p>
 * <pre>
 * H key value                     label, block, tile, thisx, thisy, privileged, programSha1 (code as executed),
 *                                 sourceSha256 (the file the probe loaded, before scene overrides), instructions,
 *                                 ipt, links, firstFrame, frames, inputs, effects, externalWrites, reloadedAtFrame
 * C line                          program as executed (tab and backslash escaped)
 * L name value                    link constants
 * V name value                    variables before the first taped instruction (@counter = next pc;
 *                                 @waitTime:PC and @textBuffer when not empty)
 * B frame count                   instructions executed per frame from this frame on
 * T frame tick                    game tick at this frame; +1 per frame until the next T
 * D frame delta                   Time.delta from this frame on
 * I frame pos pc[:slot] value     input slot, logged when it differs from the slot's last logged value
 * X frame pos name value          write by another processor, applied before instruction pos
 * E frame pos pc name args...     effect: operands evaluated before the instruction runs
 * O frame pos pc target key value write by this processor to another building (subset of E)
 * </pre>
 * Input slots of an instruction: its world-dependent outputs ({@link #outputs}), then every operand that is a
 * state global ({@code @time @tick @second @minute @waveNumber @waveTime @mapw @maph @server @client @client*}),
 * recorded before it runs. Effects ({@link #effect}): write to another building, control, every ucontrol
 * command (within and getBlock claim the unit as well), ulocate (it takes control of the unit), printflush, drawflush, message and the world
 * processor instructions. Values: shortest exact numbers, null, @content, =this, =block@x,y (tile relative to
 * the probe origin), =type#id (unit), =team:NAME, =Class:text, "text".
 */
public final class ProcessorTape {
    public static final int SLOTS = 8;
    public static final int INPUT = 1, EFFECT = 2, STATE = 4, STOP = 8, UNSUPPORTED = 16;
    static final String[] STATE_FIELDS = {"varTime", "varTick", "varSecond", "varMinute", "varWave", "varWaveTime",
        "varMapW", "varMapH", "varServer", "varClient", "varClientLocale", "varClientUnit", "varClientName",
        "varClientTeam", "varClientMobile", "varClientMusicPlaying", "varClientCurrentMusic"};
    private static Map<LVar, String> stateVars;
    private static final Map<Class<?>, Field[]> LVAR_FIELDS = new HashMap<>();
    static final Object NULL = new Object() { public String toString() { return "null"; } };

    // ------------------------------------------------------------------ instruction classification (shared with TapeReplay)

    private static Object stateKey;

    /** State globals by identity (GlobalVars' private statics, reassigned by every GlobalVars.init). */
    static synchronized Map<LVar, String> stateVars() {
        Object key = null;
        try { Field x = GlobalVars.class.getDeclaredField("varTime"); x.setAccessible(true); key = x.get(null); }
        catch (ReflectiveOperationException ignored) { }
        if (stateVars == null || stateVars.isEmpty() || key != stateKey) {
            stateKey = key;
            Map<LVar, String> m = new IdentityHashMap<>();
            for (String f : STATE_FIELDS) {
                try { Field x = GlobalVars.class.getDeclaredField(f); x.setAccessible(true); LVar v = (LVar)x.get(null); if (v != null) m.put(v, v.name); }
                catch (ReflectiveOperationException ignored) { }
            }
            stateVars = m;
        }
        return stateVars;
    }

    static Field[] lvarFields(Class<?> c) {
        return LVAR_FIELDS.computeIfAbsent(c, k -> {
            List<Field> out = new ArrayList<>();
            for (Field f : k.getDeclaredFields()) if (!Modifier.isStatic(f.getModifiers()) && f.getType() == LVar.class) { f.setAccessible(true); out.add(f); }
            return out.toArray(new Field[0]);
        });
    }

    static LVar get(Field f, Object o) { try { return (LVar)f.get(o); } catch (IllegalAccessException e) { throw new IllegalStateException(e); } }

    /** World-dependent outputs of an input instruction, or null. */
    public static LVar[] outputs(LInstruction i, LExecutor exec) {
        if (i instanceof ReadI r) return new LVar[]{r.output};
        if (i instanceof SenseI s) return new LVar[]{s.to};
        if (i instanceof GetLinkI g) return new LVar[]{g.output};
        if (i instanceof UnitLocateI u) return new LVar[]{u.outX, u.outY, u.outFound, u.outBuild};
        if (i instanceof RadarI r) return new LVar[]{r.output};
        if (i instanceof UnitBindI) return new LVar[]{exec.unit};
        if (i instanceof OpI o && o.op == LogicOp.rand) return new LVar[]{o.dest};
        if (i instanceof FetchI f) return new LVar[]{f.result};
        if (i instanceof GetBlockI g) return new LVar[]{g.dest};
        if (i instanceof GetFlagI g) return new LVar[]{g.result};
        if (i instanceof SpawnUnitI s) return new LVar[]{s.result};
        if (i instanceof SpawnBulletI b) return new LVar[]{b.result};
        if (i instanceof FlushMessageI m) return new LVar[]{m.outSuccess};
        if (i instanceof CutsceneI c && (c.action == CutsceneAction.active || c.action == CutsceneAction.getHud)) return new LVar[]{c.p1};
        if (i instanceof UnitControlI c) {
            if (c.type == LUnitControl.getBlock) return new LVar[]{c.p3, c.p4, c.p5};
            if (c.type == LUnitControl.within) return new LVar[]{c.p4};
        }
        return null;
    }

    /** Acts on the world or another building (a write is an effect unless it targets the processor itself). */
    public static boolean effect(LInstruction i) {
        if (i instanceof UnitControlI) return true;   // within too: it claims a unit already under LogicAI
        if (i instanceof CutsceneI c) return c.action != CutsceneAction.active && c.action != CutsceneAction.getHud;
        return i instanceof WriteI || i instanceof ControlI || i instanceof UnitLocateI || i instanceof DrawFlushI
            || i instanceof PrintFlushI || i instanceof FlushMessageI || i instanceof SetBlockI || i instanceof SetPropI
            || i instanceof SpawnUnitI || i instanceof SpawnBulletI || i instanceof EffectI || i instanceof ExplosionI
            || i instanceof SetRuleI || i instanceof SetWeatherI || i instanceof SpawnWaveI || i instanceof SetFlagI
            || i instanceof ApplyEffectI || i instanceof PlaySoundI || i instanceof PlayMusicI || i instanceof SetMarkerI
            || i instanceof MakeMarkerI || i instanceof SyncI || i instanceof ClientDataI || i instanceof SetRateI;
    }

    static boolean pure(LInstruction i) {
        return i instanceof SetI || i instanceof OpI || i instanceof SelectI || i instanceof EndI || i instanceof NoopI
            || i instanceof DrawI || i instanceof PrintI || i instanceof PrintCharI || i instanceof FormatI || i instanceof JumpI
            || i instanceof WaitI || i instanceof LookupI || i instanceof PackColorI || i instanceof UnpackColorI;
    }

    /** Operands that are state globals (deduplicated, in field order). */
    public static LVar[] stateReads(LInstruction i) {
        Map<LVar, String> state = stateVars();
        List<LVar> out = new ArrayList<>();
        for (Field f : lvarFields(i.getClass())) { LVar v = get(f, i); if (v != null && state.containsKey(v) && !out.contains(v)) out.add(v); }
        return out.isEmpty() ? null : out.toArray(new LVar[0]);
    }

    public static int kind(LInstruction i, LExecutor exec) {
        int k = 0;
        if (outputs(i, exec) != null) k |= INPUT;
        if (effect(i)) k |= EFFECT;
        if (stateReads(i) != null) k |= STATE;
        if (i instanceof StopI) k |= STOP;
        if (k == 0 && !pure(i)) k |= UNSUPPORTED;
        return k;
    }

    /** Slots: outputs, then state-global reads. */
    public static LVar[] slots(LInstruction i, LExecutor exec) {
        LVar[] o = outputs(i, exec), s = stateReads(i);
        if (o == null && s == null) return null;
        LVar[] all = new LVar[(o == null ? 0 : o.length) + (s == null ? 0 : s.length)];
        int n = 0;
        if (o != null) for (LVar v : o) all[n++] = v;
        if (s != null) for (LVar v : s) all[n++] = v;
        if (all.length > SLOTS) throw new IllegalStateException("instruction with more than " + SLOTS + " input slots: " + i.getClass().getSimpleName());
        return all;
    }

    public static int outputCount(LInstruction i, LExecutor exec) { LVar[] o = outputs(i, exec); return o == null ? 0 : o.length; }

    static int controlArgs(LAccess a) {
        return switch (a.name()) { case "enabled", "config", "configure", "color" -> 1; case "shoot" -> 3; case "shootp" -> 2; default -> 4; };
    }

    static int unitArgs(LUnitControl c) {
        return switch (c.name()) {
            case "idle", "stop", "autoPathfind", "unbind", "payDrop", "payEnter" -> 0;
            case "boost", "flag", "payTake" -> 1;
            case "move", "pathfind", "targetp", "itemDrop", "mine", "deconstruct", "getBlock" -> 2;
            case "approach", "target", "itemTake", "within" -> 3;
            default -> 5;
        };
    }

    /** Effect name: opcode plus its keywords. */
    public static String effectName(LInstruction i) {
        if (i instanceof WriteI) return "write";
        if (i instanceof ControlI c) return "control." + c.type.name();
        if (i instanceof UnitControlI c) return "ucontrol." + c.type.name();
        if (i instanceof UnitLocateI u) return "ulocate." + u.locate.name() + (u.locate == LLocate.building ? "." + u.flag.name() : "");
        if (i instanceof DrawFlushI) return "drawflush";
        if (i instanceof PrintFlushI) return "printflush";
        if (i instanceof FlushMessageI m) return "message." + m.type.name();
        StringBuilder s = new StringBuilder(i.getClass().getSimpleName().replaceAll("I$", "").toLowerCase(Locale.ROOT));
        for (Field f : i.getClass().getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) || f.getType() == LVar.class) continue;
            try { f.setAccessible(true); Object v = f.get(i); s.append('.').append(v instanceof Enum<?> e ? e.name() : String.valueOf(v)); }
            catch (ReflectiveOperationException ignored) { }
        }
        return s.toString();
    }

    /** Evaluated operands of an effect, in token order (unused trailing operands of a command left out). */
    public static LVar[] effectArgs(LInstruction i, LExecutor exec) {
        if (i instanceof WriteI w) return new LVar[]{w.target, w.position, w.value};
        if (i instanceof ControlI c) return Arrays.copyOf(new LVar[]{c.target, c.p1, c.p2, c.p3, c.p4}, 1 + controlArgs(c.type));
        if (i instanceof UnitControlI c) return Arrays.copyOf(new LVar[]{exec.unit, c.p1, c.p2, c.p3, c.p4, c.p5}, 1 + unitArgs(c.type));
        if (i instanceof UnitLocateI u) return switch (u.locate) {
            case building -> new LVar[]{exec.unit, u.enemy};
            case ore -> new LVar[]{exec.unit, u.ore};
            default -> new LVar[]{exec.unit};
        };
        if (i instanceof DrawFlushI d) return new LVar[]{d.target};
        if (i instanceof PrintFlushI p) return new LVar[]{p.target};
        if (i instanceof FlushMessageI m) return new LVar[]{m.duration};
        LVar[] outs = outputs(i, exec);
        List<LVar> args = new ArrayList<>();
        for (Field f : lvarFields(i.getClass())) {
            LVar v = get(f, i);
            boolean out = false;
            if (outs != null) for (LVar o : outs) out |= o == v;
            if (!out) args.add(v);
        }
        return args.toArray(new LVar[0]);
    }

    /** 1: the text buffer is part of the effect, 2: the graphics buffer, 0: neither. */
    public static int effectBuffer(LInstruction i) {
        return i instanceof PrintFlushI || i instanceof FlushMessageI ? 1 : i instanceof DrawFlushI ? 2 : 0;
    }

    static Object value(LVar v) {
        if (v == null) return NULL;
        if (!v.isobj) return v.numval;
        return v.objval == null ? NULL : v.objval;
    }

    static Object buffer(int kind, LExecutor exec) {
        if (kind == 1) return exec.textBuffer.toString();
        long h = 1125899906842597L;
        for (int k = 0; k < exec.graphicsBuffer.size; k++) h = 31 * h + exec.graphicsBuffer.get(k);
        return exec.graphicsBuffer.size + ":" + Long.toHexString(h);
    }

    // ------------------------------------------------------------------ formatting (write time only; shared with TapeReplay)

    public static String number(double v) { return Math.abs(v) < 1e15 && v == Math.rint(v) ? Long.toString((long)v) : Double.toString(v); }

    public static String quote(String s) {
        return "\"" + s.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n").replace("\r", "\\r").replace("\"", "\\\"") + "\"";
    }

    public static String escapeCode(String line) { return line.replace("\\", "\\\\").replace("\t", "\\t").replace("\r", "\\r"); }

    /** Names objects: placeholders (replay) or this build / origin-relative tiles (native). */
    public interface Namer { String name(Object o); }

    public static String format(Object v, Namer namer) {
        if (v == null || v == NULL) return "null";
        if (v instanceof Double d) return Double.isNaN(d) || Double.isInfinite(d) ? "null" : number(d);
        String named = namer == null ? null : namer.name(v);
        if (named != null) return named;
        if (v instanceof MappableContent c) return "@" + c.name;
        if (v instanceof LAccess a) return "@" + a.name();
        if (v instanceof CharSequence s) return quote(s.toString());
        if (v instanceof Unit u) return "=" + u.type.name + "#" + u.id;
        if (v instanceof Team t) return "=team:" + t.name;
        return "=" + v.getClass().getSimpleName() + ":" + String.valueOf(v).replace('\t', ' ').replace('\n', ' ');
    }

    public static String sha1(String text) { return digest("SHA-1", text); }
    public static String sha256(String text) { return digest("SHA-256", text); }
    static String digest(String algorithm, String text) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance(algorithm).digest(text.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    // ------------------------------------------------------------------ recorder

    public final class Track {
        public final String label;
        final LogicBuild build;
        final String sourceSha256, code;
        final LInstruction[] originals, wrapped;
        final int n;
        final int[] kind;
        final LVar[][] slots, args;
        final String[] names;
        final int[] buffers;
        final boolean[] seen, lastObj;
        final long[] lastBits;
        final Object[] lastRef;
        int curFrame = Integer.MIN_VALUE, pos, firstFrame, lastFrameIndex = -1, reloadedAt = -1;
        boolean started, stopped;
        int[] count = new int[4096];
        double[] tick = new double[4096];
        float[] delta = new float[4096];
        int events;
        int[] iFrame = new int[1024], iPos = new int[1024], iSlot = new int[1024];
        boolean[] iObj = new boolean[1024];
        double[] iNum = new double[1024];
        Object[] iRef = new Object[1024];
        int effects;
        int[] eFrame = new int[256], ePos = new int[256], ePc = new int[256];
        Object[][] eVals = new Object[256][];
        final List<Object[]> external = new ArrayList<>(), own = new ArrayList<>();
        final List<String[]> initial = new ArrayList<>();

        Track(String label, LogicBuild build, String sourceText) {
            this.label = label; this.build = build;
            namer = o -> {
                if (o == build) return "=this";
                if (o instanceof Building b) return "=" + b.block.name + "@" + (b.tileX() - originX) + "," + (b.tileY() - originY);
                return null;
            };
            code = build.code; sourceSha256 = sourceText == null ? null : sha256(sourceText);
            LExecutor exec = build.executor;
            originals = exec.instructions; n = originals.length;
            kind = new int[n]; slots = new LVar[n][]; args = new LVar[n][]; names = new String[n]; buffers = new int[n];
            for (int i = 0; i < n; i++) {
                kind[i] = kind(originals[i], exec);
                slots[i] = slots(originals[i], exec);
                if ((kind[i] & EFFECT) != 0) { args[i] = effectArgs(originals[i], exec); names[i] = effectName(originals[i]); buffers[i] = effectBuffer(originals[i]); }
            }
            seen = new boolean[n * SLOTS]; lastObj = new boolean[n * SLOTS]; lastBits = new long[n * SLOTS]; lastRef = new Object[n * SLOTS];
            wrapped = new LInstruction[n];
            for (int i = 0; i < n; i++) {
                final int pc = i; final LInstruction original = originals[i];
                final boolean writes = original instanceof WriteI;
                wrapped[i] = kind[i] == 0 && !writes
                    ? ex -> { before(); original.run(ex); after(); }
                    : ex -> { before(); pre(pc); original.run(ex); post(pc, original); if (writes) writeObserved(build, (WriteI)original); after(); };
            }
            exec.instructions = wrapped;
        }

        void before() {
            int frame = ProcessorTape.this.frame;
            if (frame == curFrame) return;
            if (!started) { started = true; firstFrame = frame; snapshot(); }
            curFrame = frame; pos = 0;
            int index = frame - firstFrame;
            if (index >= count.length) {
                int size = Math.max(index + 1, count.length * 2);
                count = Arrays.copyOf(count, size); tick = Arrays.copyOf(tick, size); delta = Arrays.copyOf(delta, size);
            }
            LVar t = stateVar("@tick");
            tick[index] = t == null ? mindustry.Vars.state.tick : t.numval;
            delta[index] = Time.delta;
            lastFrameIndex = index;
        }

        void after() { pos++; count[curFrame - firstFrame]++; }

        /** Effect operands and state globals, before the instruction runs. */
        void pre(int pc) {
            int k = kind[pc];
            if ((k & EFFECT) != 0) {
                LInstruction i = originals[pc];
                if (!(i instanceof WriteI w && w.target.obj() == build)) {
                    LVar[] a = args[pc];
                    Object[] vals = new Object[a.length + (buffers[pc] == 0 ? 0 : 1)];
                    for (int s = 0; s < a.length; s++) vals[s] = value(a[s]);
                    if (buffers[pc] != 0) vals[a.length] = buffer(buffers[pc], build.executor);
                    if (effects == eFrame.length) growEffects();
                    eFrame[effects] = curFrame; ePos[effects] = pos; ePc[effects] = pc; eVals[effects] = vals; effects++;
                }
                if (i instanceof WriteI w && w.target.obj() instanceof Building b && b != build)
                    own.add(new Object[]{curFrame, pos, pc, b, value(w.position), value(w.value)});
            }
            if ((k & STATE) != 0) {
                LVar[] s = slots[pc];
                for (int j = outputCount(originals[pc], build.executor); j < s.length; j++) log(pc, j, s[j]);
            }
        }

        void post(int pc, LInstruction original) {
            if ((kind[pc] & INPUT) == 0) return;
            LVar[] s = slots[pc];
            for (int j = 0, m = outputCount(original, build.executor); j < m; j++) log(pc, j, s[j]);
        }

        void log(int pc, int slot, LVar v) {
            int k = pc * SLOTS + slot;
            boolean obj = v.isobj;
            if (seen[k] && obj == lastObj[k] && (obj ? v.objval == lastRef[k] : Double.doubleToRawLongBits(v.numval) == lastBits[k])) return;
            seen[k] = true; lastObj[k] = obj;
            if (obj) lastRef[k] = v.objval; else lastBits[k] = Double.doubleToRawLongBits(v.numval);
            if (events == iFrame.length) growInputs();
            iFrame[events] = curFrame; iPos[events] = pos; iSlot[events] = k; iObj[events] = obj;
            iNum[events] = v.numval; iRef[events] = obj ? v.objval : null; events++;
        }

        void externalWrite(LVar position, int frame) {
            if (!started || stopped || !(position.isobj && position.objval instanceof String name)) return;
            LVar at = build.executor.optionalVar(name);
            if (at == null || at.constant) return;
            external.add(new Object[]{frame, frame == curFrame ? pos : 0, name, value(at)});
        }

        /** Stops at a code reload (updateCode replaced the instruction array). */
        void check(int frame) {
            if (!stopped && build.executor.instructions != wrapped) { stopped = true; reloadedAt = frame; }
        }

        private void growInputs() {
            int size = iFrame.length * 2;
            iFrame = Arrays.copyOf(iFrame, size); iPos = Arrays.copyOf(iPos, size); iSlot = Arrays.copyOf(iSlot, size);
            iObj = Arrays.copyOf(iObj, size); iNum = Arrays.copyOf(iNum, size); iRef = Arrays.copyOf(iRef, size);
        }

        private void growEffects() {
            int size = eFrame.length * 2;
            eFrame = Arrays.copyOf(eFrame, size); ePos = Arrays.copyOf(ePos, size); ePc = Arrays.copyOf(ePc, size); eVals = Arrays.copyOf(eVals, size);
        }

        private void snapshot() {
            LExecutor exec = build.executor;
            for (LVar v : exec.vars) {
                if (v.name == null || v.constant) continue;
                // runOnce has already advanced @counter past the instruction about to run.
                initial.add(new String[]{v.name, v == exec.counter ? number(exec.counter.numval - 1) : format(value(v), namer)});
            }
            if (exec.unit != null && exec.unit.objval != null) initial.add(new String[]{"@unit", format(value(exec.unit), namer)});
            for (int pc = 0; pc < n; pc++) if (originals[pc] instanceof WaitI w && w.curTime != 0) initial.add(new String[]{"@waitTime:" + pc, number(w.curTime)});
            if (exec.textBuffer.length() > 0) initial.add(new String[]{"@textBuffer", quote(exec.textBuffer.toString())});
        }

        final Namer namer;

        String fmt(boolean obj, double num, Object ref) { return obj ? format(ref == null ? NULL : ref, namer) : format(num, namer); }

        /** Writes {@code dir/tape-LABEL.tsv.gz}; returns the receipt entry. */
        Map<String, Object> write(Path dir) throws IOException {
            Path file = dir.resolve("tape-" + label + ".tsv.gz");
            int frames = lastFrameIndex + 1;
            try (Writer out = new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(file), 1 << 16), StandardCharsets.UTF_8), 1 << 16)) {
                out.write("# processor tape v2 (mlog-asm SPEC 16.3): H header, C code, L links, V initial variables, B budget, T ticks, D delta, I inputs, X external writes, E effects, O own writes\n");
                h(out, "label", label); h(out, "block", build.block.name);
                h(out, "tile", (build.tileX() - originX) + "," + (build.tileY() - originY));
                h(out, "thisx", Integer.toString(build.tileX())); h(out, "thisy", Integer.toString(build.tileY()));
                h(out, "privileged", Boolean.toString(build.executor.privileged));
                h(out, "programSha1", sha1(code));
                if (sourceSha256 != null) h(out, "sourceSha256", sourceSha256);
                h(out, "instructions", Integer.toString(n)); h(out, "ipt", number(build.ipt));
                h(out, "links", Integer.toString(build.executor.links.length));
                h(out, "firstFrame", Integer.toString(firstFrame)); h(out, "frames", Integer.toString(frames));
                h(out, "inputs", Integer.toString(events)); h(out, "effects", Integer.toString(effects));
                h(out, "externalWrites", Integer.toString(external.size()));
                if (reloadedAt >= 0) h(out, "reloadedAtFrame", Integer.toString(reloadedAt));
                for (String line : code.split("\n", -1)) out.write("C\t" + escapeCode(line) + "\n");
                for (var link : build.links) {
                    if (!link.valid) continue;
                    LVar v = build.executor.optionalVar(link.name);
                    if (v != null && v.constant) out.write("L\t" + link.name + "\t" + format(value(v), namer) + "\n");
                }
                for (String[] row : initial) out.write("V\t" + row[0] + "\t" + row[1] + "\n");
                int previous = -1; double expected = Double.NaN; float lastDelta = Float.NaN;
                for (int i = 0; i < frames; i++) {
                    int f = firstFrame + i;
                    if (count[i] != previous) { out.write("B\t" + f + "\t" + count[i] + "\n"); previous = count[i]; }
                    if (count[i] > 0 && Double.doubleToRawLongBits(tick[i]) != Double.doubleToRawLongBits(expected)) out.write("T\t" + f + "\t" + number(tick[i]) + "\n");
                    if (count[i] > 0) expected = tick[i] + 1; else expected = Double.NaN;
                    if (count[i] > 0 && Float.floatToRawIntBits(delta[i]) != Float.floatToRawIntBits(lastDelta)) { out.write("D\t" + f + "\t" + number(delta[i]) + "\n"); lastDelta = delta[i]; }
                }
                // Merge X, E, I, O in (frame, pos) order; X applies before the instruction, E is captured before it runs.
                int xi = 0, ei = 0, ii = 0, oi = 0;
                while (xi < external.size() || ei < effects || ii < events || oi < own.size()) {
                    long kx = xi < external.size() ? key((Integer)external.get(xi)[0], (Integer)external.get(xi)[1]) : Long.MAX_VALUE;
                    long ke = ei < effects ? key(eFrame[ei], ePos[ei]) : Long.MAX_VALUE;
                    long kin = ii < events ? key(iFrame[ii], iPos[ii]) : Long.MAX_VALUE;
                    long ko = oi < own.size() ? key((Integer)own.get(oi)[0], (Integer)own.get(oi)[1]) : Long.MAX_VALUE;
                    long min = Math.min(Math.min(kx, ke), Math.min(kin, ko));
                    if (kx == min) {
                        Object[] x = external.get(xi++);
                        out.write("X\t" + x[0] + "\t" + x[1] + "\t" + x[2] + "\t" + format(x[3], namer) + "\n");
                    } else if (ke == min) {
                        StringBuilder s = new StringBuilder("E\t").append(eFrame[ei]).append('\t').append(ePos[ei]).append('\t').append(ePc[ei]).append('\t').append(names[ePc[ei]]);
                        for (Object v : eVals[ei]) s.append('\t').append(format(v, namer));
                        out.write(s.append('\n').toString()); ei++;
                    } else if (kin == min) {
                        int k = iSlot[ii], pc = k / SLOTS, slot = k % SLOTS;
                        out.write("I\t" + iFrame[ii] + "\t" + iPos[ii] + "\t" + pc + (slot == 0 ? "" : ":" + slot) + "\t" + fmt(iObj[ii], iNum[ii], iRef[ii]) + "\n");
                        ii++;
                    } else {
                        Object[] o = own.get(oi++);
                        out.write("O\t" + o[0] + "\t" + o[1] + "\t" + o[2] + "\t" + format(o[3], namer).substring(1) + "\t" + format(o[4], namer) + "\t" + format(o[5], namer) + "\n");
                    }
                }
            }
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("file", file.getFileName().toString()); r.put("frames", frames); r.put("instructions", Arrays.stream(count, 0, Math.max(frames, 0)).asLongStream().sum());
            r.put("inputs", events); r.put("effects", effects); r.put("externalWrites", external.size()); r.put("programSha1", sha1(code));
            if (reloadedAt >= 0) r.put("reloadedAtFrame", reloadedAt);
            return r;
        }
    }

    static <T> T last(List<T> list) { return list.get(list.size() - 1); }
    static void h(Writer out, String key, String value) throws IOException { out.write("H\t" + key + "\t" + value + "\n"); }
    static long key(int frame, int pos) { return ((long)frame << 24) | pos; }
    static LVar stateVar(String name) {
        for (var e : stateVars().entrySet()) if (e.getValue().equals(name)) return e.getKey();
        return null;
    }

    // ------------------------------------------------------------------ tape of several processors

    final int originX, originY;
    final List<Track> tracks = new ArrayList<>();
    int frame;

    public ProcessorTape(int originX, int originY) { this.originX = originX; this.originY = originY; }

    /** Wraps a processor whose code is loaded; sourceText is the file the probe loaded (null if none). */
    public Track attach(String label, LogicBuild build, String sourceText) {
        for (Track t : tracks) if (t.build == build) return t;
        Track t = new Track(label, build, sourceText);
        tracks.add(t);
        return t;
    }

    /** Wraps the write instructions of every other processor, so writes into a taped processor become X lines. */
    public void observeWriters(Iterable<? extends Building> builds) {
        for (Building b : builds) {
            if (!(b instanceof LogicBuild lb) || track(lb) != null) continue;
            LInstruction[] ins = lb.executor.instructions;
            for (int i = 0; i < ins.length; i++) if (ins[i] instanceof WriteI w) ins[i] = ex -> { w.run(ex); writeObserved(lb, w); };
        }
    }

    Track track(LogicBuild b) { for (Track t : tracks) if (t.build == b) return t; return null; }

    void writeObserved(LogicBuild writer, WriteI write) {
        Object target = write.target.obj();
        if (target != writer) for (Track t : tracks) if (t.build == target) t.externalWrite(write.position, frame);
    }

    /** Call once per frame before the game update. */
    public void frame(int frame) {
        this.frame = frame;
        for (Track t : tracks) t.check(frame);
    }

    public boolean isEmpty() { return tracks.isEmpty(); }

    /** Writes one tape per processor into dir; returns label -> receipt. */
    public Map<String, Map<String, Object>> write(Path dir) throws IOException {
        Files.createDirectories(dir);
        Map<String, Map<String, Object>> out = new LinkedHashMap<>();
        for (Track t : tracks) out.put(t.label, t.write(dir));
        return out;
    }
}
