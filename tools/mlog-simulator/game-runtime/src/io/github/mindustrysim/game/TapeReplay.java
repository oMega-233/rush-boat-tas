package io.github.mindustrysim.game;

import arc.util.Time;
import mindustry.Vars;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.logic.*;
import mindustry.logic.LExecutor.*;
import mindustry.type.UnitType;
import mindustry.world.Block;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

/**
 * Forced replay of processor programs against a {@link ProcessorTape} on the stock {@code LExecutor} (mlog-asm SPEC
 * 16.4). Inputs and effects are never executed against a world: an input instruction gets its outputs from the
 * tape, an effect is logged with its evaluated operands (internal buffers are cleared as the stock instruction
 * does), a write into the processor itself sets the variable, every other instruction runs as stock code. Objects
 * are interned placeholders keyed by the tape's identity string (unit types and blocks as unadded game objects, so
 * {@code print}, {@code op equal} and {@code jump} behave as on the native object); content values are the real
 * content.
 *
 * <ol>
 * <li>Frame mode, the taped program: the tape's instruction budget per frame, input slots step-held by (frame,
 *     pos), external writes at (frame, pos). Its effects must equal the tape's E lines ({@code frameSelfCheck}).
 *     It also builds the input stream of every key and anchors each external write to the previous event (input or
 *     effect occurrence) plus the instructions run since.</li>
 * <li>Occurrence mode, each {@code --program}: the k-th execution of an input key gets the k-th recorded values; an
 *     external write is applied at its anchor's offset, at the latest before the next event. Keys are
 *     {@code group#k} (inputs) and {@code group#ek} (effects), k the ordinal of that kind of instruction within the
 *     map group (source line and block) in pc order. A group whose keyed instructions differ from the taped
 *     program's (count or instruction class) is ambiguous; executing it stops the replay. A replay stops when a
 *     key's stream is exhausted (the native run ended), at {@code stop}, at an unsupported instruction or at the
 *     instruction cap.</li>
 * </ol>
 *
 * Arguments: {@code --tape T --out DIR [--data DIR] [--base-groups G] [--program NAME CODE GROUPS]... [--cap-factor F]}.
 * GROUPS files are {@code pc<TAB>group}. Writes {@code frame-effects.tsv.gz}, {@code effects-NAME.tsv.gz}
 * ({@code seq pc name args...}), {@code keys-NAME.tsv} ({@code pc kind key status}) and {@code replay.tsv}.
 */
public final class TapeReplay {

    // ------------------------------------------------------------------ tape

    static final class Tape {
        final Map<String, String> header = new LinkedHashMap<>();
        final StringBuilder code = new StringBuilder();
        final List<String[]> links = new ArrayList<>(), vars = new ArrayList<>();
        final TreeMap<Integer, Integer> budget = new TreeMap<>();
        final TreeMap<Integer, Float> delta = new TreeMap<>();
        // input events per slot key (pc * SLOTS + slot), in (frame, pos) order
        final Map<Integer, List<long[]>> inputKeys = new HashMap<>();
        final Map<Integer, List<String>> inputValues = new HashMap<>();
        final List<Object[]> external = new ArrayList<>();      // {long key, String name, String value}
        final List<String> effects = new ArrayList<>();          // "pc\tname\targs"
        final List<long[]> effectAt = new ArrayList<>();
        int firstFrame, frames;
        boolean codeStarted;

        Tape(Path file) throws IOException {
            InputStream in = Files.newInputStream(file);
            if (file.toString().endsWith(".gz")) in = new GZIPInputStream(in, 1 << 16);
            try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8), 1 << 16)) {
                for (String line; (line = r.readLine()) != null; ) {
                    if (line.isEmpty() || line.charAt(0) == '#') continue;
                    String[] c = line.split("\t", -1);
                    switch (c[0]) {
                        case "H" -> header.put(c[1], c[2]);
                        case "C" -> { if (codeStarted) code.append('\n'); codeStarted = true; code.append(unescapeCode(line.substring(2))); }
                        case "L" -> links.add(new String[]{c[1], c[2]});
                        case "V" -> vars.add(new String[]{c[1], c[2]});
                        case "B" -> budget.put(Integer.parseInt(c[1]), Integer.parseInt(c[2]));
                        case "D" -> delta.put(Integer.parseInt(c[1]), Float.parseFloat(c[2]));
                        case "T", "O" -> { }
                        case "I" -> {
                            String[] ps = c[3].split(":");
                            int k = Integer.parseInt(ps[0]) * ProcessorTape.SLOTS + (ps.length > 1 ? Integer.parseInt(ps[1]) : 0);
                            inputKeys.computeIfAbsent(k, x -> new ArrayList<>()).add(new long[]{ProcessorTape.key(Integer.parseInt(c[1]), Integer.parseInt(c[2]))});
                            inputValues.computeIfAbsent(k, x -> new ArrayList<>()).add(c[4]);
                        }
                        case "X" -> external.add(new Object[]{ProcessorTape.key(Integer.parseInt(c[1]), Integer.parseInt(c[2])), c[3], c[4]});
                        case "E" -> {
                            effectAt.add(new long[]{Integer.parseInt(c[1]), Integer.parseInt(c[2])});
                            effects.add(String.join("\t", Arrays.copyOfRange(c, 3, c.length)));
                        }
                        default -> throw new IOException(file + ": unknown line kind " + c[0]);
                    }
                }
            }
            firstFrame = Integer.parseInt(header.getOrDefault("firstFrame", "0"));
            frames = Integer.parseInt(header.getOrDefault("frames", "0"));
        }

        String h(String key, String fallback) { return header.getOrDefault(key, fallback); }
    }

    static String unescapeCode(String s) {
        StringBuilder out = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '\\' && i + 1 < s.length()) {
                char nx = s.charAt(++i);
                out.append(nx == 't' ? '\t' : nx == 'r' ? '\r' : nx);
            } else out.append(ch);
        }
        return out.toString();
    }

    // ------------------------------------------------------------------ placeholders

    static final class Placeholders implements ProcessorTape.Namer {
        final Map<String, Object> byName = new HashMap<>();
        final IdentityHashMap<Object, String> names = new IdentityHashMap<>();
        final Block thisBlock;
        final Object self;

        Placeholders(String block) {
            thisBlock = Vars.content.block(block);
            self = intern("=this");
        }

        public String name(Object o) { return names.get(o); }

        /** Parses a tape value: Double, ProcessorTape.NULL, String or an object. */
        Object parse(String v) {
            if (v.equals("null")) return ProcessorTape.NULL;
            char c0 = v.charAt(0);
            if (c0 == '"') return unquote(v);
            if (c0 == '@') {
                LVar g = Vars.logicVars.get(v);
                if (g != null && g.isobj && g.objval != null) return g.objval;
                return intern("=" + v);
            }
            if (c0 == '=') return intern(v);
            return Double.parseDouble(v);
        }

        Object intern(String id) {
            Object o = byName.get(id);
            if (o != null) return o;
            o = create(id);
            byName.put(id, o); names.put(o, id);
            return o;
        }

        Object create(String id) {
            try {
                if (id.equals("=this")) return building(thisBlock);
                if (id.startsWith("=team:")) { for (Team t : Team.all) if (t.name.equals(id.substring(6))) return t; }
                int at = id.lastIndexOf('@'), hash = id.lastIndexOf('#');
                if (at > 1 && id.indexOf(':') < 0) { Block b = Vars.content.block(id.substring(1, at)); if (b != null) return building(b); }
                if (hash > 1 && id.indexOf(':') < 0) { UnitType t = Vars.content.unit(id.substring(1, hash)); if (t != null) return t.create(Team.derelict); }
            } catch (RuntimeException ignored) { }
            return new Object() { public String toString() { return id; } };
        }

        static Object building(Block b) {
            if (b == null) return new Object();
            Building build = b.newBuilding();
            build.block = b;
            return build;
        }
    }

    static String unquote(String v) {
        StringBuilder out = new StringBuilder(v.length());
        for (int i = 1; i < v.length() - 1; i++) {
            char ch = v.charAt(i);
            if (ch == '\\' && i + 1 < v.length() - 1) {
                char nx = v.charAt(++i);
                out.append(nx == 't' ? '\t' : nx == 'n' ? '\n' : nx == 'r' ? '\r' : nx);
            } else out.append(ch);
        }
        return out.toString();
    }

    static void assign(LVar v, Object value) {
        if (value instanceof Double d) { v.isobj = false; v.numval = d; v.objval = null; }
        else { v.isobj = true; v.objval = value == ProcessorTape.NULL ? null : value; }
    }

    // ------------------------------------------------------------------ machine

    static final int STOPPED = 1, EXHAUSTED = 2, UNSUPPORTED = 3, AMBIGUOUS = 4, UNKNOWN_KEY = 5, CAP = 6, END = 7;

    final class Machine {
        final String name;
        final LExecutor exec = new LExecutor();
        final LInstruction[] ins;
        final int n;
        final int[] kind, outCount, buffers;
        final LVar[][] slots, args;
        final String[] effectNames;
        final List<String> effects = new ArrayList<>();
        long executed;

        Machine(String name, String code, boolean sameProgram) {
            this.name = name; this.sameProgram = sameProgram;
            boolean privileged = Boolean.parseBoolean(tape.h("privileged", "false"));
            LAssembler asm = LAssembler.assemble(code, privileged);
            for (String[] l : tape.links) asm.putConst(l[0], valueObject(ph.parse(l[1])));
            asm.putConst("@links", Integer.parseInt(tape.h("links", "0")));
            asm.getVar("@this").setconst(ph.self);
            asm.putConst("@thisx", Integer.parseInt(tape.h("thisx", "0")));
            asm.putConst("@thisy", Integer.parseInt(tape.h("thisy", "0")));
            exec.privileged = privileged;
            exec.load(asm);
            exec.ipt.numval = Double.parseDouble(tape.h("ipt", "1"));
            ins = exec.instructions; n = ins.length;
            kind = new int[n]; outCount = new int[n]; buffers = new int[n]; slots = new LVar[n][]; args = new LVar[n][]; effectNames = new String[n];
            for (int i = 0; i < n; i++) {
                kind[i] = ProcessorTape.kind(ins[i], exec);
                slots[i] = ProcessorTape.slots(ins[i], exec);
                outCount[i] = ProcessorTape.outputCount(ins[i], exec);
                if ((kind[i] & ProcessorTape.EFFECT) != 0) { args[i] = ProcessorTape.effectArgs(ins[i], exec); effectNames[i] = ProcessorTape.effectName(ins[i]); buffers[i] = ProcessorTape.effectBuffer(ins[i]); }
            }
            for (String[] v : tape.vars) initial(v[0], v[1]);
        }

        Object valueObject(Object parsed) { return parsed instanceof Double d ? d : parsed == ProcessorTape.NULL ? null : parsed; }

        void initial(String name, String value) {
            if (name.startsWith("@waitTime:")) { int pc = Integer.parseInt(name.substring(10)); if (pc < n && ins[pc] instanceof WaitI w && sameProgram) w.curTime = Float.parseFloat(value); return; }
            if (name.equals("@textBuffer")) { exec.textBuffer.append(unquote(value)); return; }
            if (name.equals("@unit")) { assign(exec.unit, ph.parse(value)); return; }
            if (name.equals("@counter")) { exec.counter.isobj = false; exec.counter.numval = sameProgram ? Double.parseDouble(value) : 0; return; }
            LVar v = exec.optionalVar(name);
            if (v != null && !v.constant) assign(v, ph.parse(value));
        }

        final boolean sameProgram;

        /** Next pc, as stock runOnce. */
        int fetch() {
            if (exec.counter.numval >= n || exec.counter.numval < 0) exec.counter.numval = 0;
            exec.counter.isobj = false;
            return (int)(exec.counter.numval++);
        }

        /** Runs pc (already fetched) with served slot values (or null). */
        int run(int pc, Object[] served) {
            executed++;
            int k = kind[pc];
            LInstruction i = ins[pc];
            if ((k & ProcessorTape.UNSUPPORTED) != 0) return UNSUPPORTED;
            if (served != null) for (int s = outCount[pc]; s < slots[pc].length; s++) assign(slots[pc][s], served[s]);
            if ((k & ProcessorTape.EFFECT) != 0) {
                if (i instanceof WriteI w && w.target.obj() == ph.self) {
                    if (w.position.isobj && w.position.objval instanceof String varName) {
                        LVar at = exec.optionalVar(varName);
                        if (at != null && !at.constant) at.set(w.value);
                    }
                } else {
                    StringBuilder s = new StringBuilder().append(pc).append('\t').append(effectNames[pc]);
                    for (LVar a : args[pc]) s.append('\t').append(ProcessorTape.format(ProcessorTape.value(a), ph));
                    if (buffers[pc] != 0) s.append('\t').append(ProcessorTape.format(ProcessorTape.buffer(buffers[pc], exec), ph));
                    effects.add(s.toString());
                }
                if (i instanceof PrintFlushI || i instanceof FlushMessageI) exec.textBuffer.setLength(0);
                if (i instanceof DrawFlushI) exec.graphicsBuffer.clear();
            }
            if ((k & ProcessorTape.INPUT) != 0) {
                for (int s = 0; s < outCount[pc]; s++) assign(slots[pc][s], served[s]);
            } else if ((k & ProcessorTape.EFFECT) == 0) {
                i.run(exec);
                if ((k & ProcessorTape.STOP) != 0 && !frameMode) return STOPPED;
            }
            return 0;
        }

        boolean frameMode;
    }

    // ------------------------------------------------------------------ keys

    final class Keys {
        final String[] key;           // per pc: input key (group#k) or effect key (group#ek), in the taped program's numbering
        final String[] status;        // per pc: ok, aligned, unmatched, ambiguous
        /** Per group: fingerprints and keys of its keyed and effect pcs, in pc order. */
        final Map<String, List<String[]>> groups = new LinkedHashMap<>();
        int aligned, unmatched, ambiguous;

        /** Keys of the taped program (base == null) or of another program aligned to the taped program's keys. */
        Keys(Machine m, String[] groupOf, Keys base) {
            key = new String[m.n]; status = new String[m.n];
            Map<String, List<Integer>> pcs = new LinkedHashMap<>();
            for (int pc = 0; pc < m.n; pc++) {
                int k = m.kind[pc];
                if ((k & (ProcessorTape.INPUT | ProcessorTape.STATE | ProcessorTape.EFFECT)) == 0) continue;
                String g = groupOf == null || pc >= groupOf.length || groupOf[pc] == null ? "pc:" + pc : groupOf[pc];
                pcs.computeIfAbsent(g, x -> new ArrayList<>()).add(pc);
            }
            for (var e : pcs.entrySet()) {
                String g = e.getKey(); List<Integer> list = e.getValue();
                String[] fp = new String[list.size()];
                for (int j = 0; j < fp.length; j++) fp[j] = fingerprint(m, list.get(j));
                if (base == null) {
                    int inputs = 0, effects = 0;
                    List<String[]> rows = new ArrayList<>();
                    for (int j = 0; j < fp.length; j++) {
                        int pc = list.get(j);
                        boolean keyed = (m.kind[pc] & (ProcessorTape.INPUT | ProcessorTape.STATE)) != 0;
                        key[pc] = keyed ? g + "#" + (++inputs) : g + "#e" + (++effects);
                        status[pc] = "ok";
                        rows.add(new String[]{fp[j], key[pc]});
                    }
                    groups.put(g, rows);
                    continue;
                }
                List<String[]> want = base.groups.get(g);
                if (want == null) { for (int pc : list) status[pc] = "unmatched"; unmatched += list.size(); continue; }
                String[] bf = new String[want.size()];
                for (int j = 0; j < bf.length; j++) bf[j] = want.get(j)[0];
                if (Arrays.equals(fp, bf)) { for (int j = 0; j < fp.length; j++) { key[list.get(j)] = want.get(j)[1]; status[list.get(j)] = "ok"; } continue; }
                int[] match = align(fp, bf);
                if (match == null) { for (int pc : list) status[pc] = "ambiguous"; ambiguous += list.size(); continue; }
                for (int j = 0; j < fp.length; j++) {
                    int pc = list.get(j);
                    if (match[j] < 0) { status[pc] = "unmatched"; unmatched++; }
                    else { key[pc] = want.get(match[j])[1]; status[pc] = "aligned"; aligned++; }
                }
            }
        }

        /** Instruction class, command, and the names of the written and state-global variables. */
        String fingerprint(Machine m, int pc) {
            LInstruction i = m.ins[pc];
            StringBuilder s = new StringBuilder(kindLetters(m.kind[pc])).append(':').append(i.getClass().getSimpleName());
            if (i instanceof UnitControlI c) s.append('.').append(c.type.name());
            if (i instanceof ControlI c) s.append('.').append(c.type.name());
            if (i instanceof OpI o) s.append('.').append(o.op.name());
            if (m.slots[pc] != null) for (LVar v : m.slots[pc]) s.append(' ').append(v == null ? "-" : v.name);
            return s.toString();
        }
    }

    /**
     * Longest common subsequence of a (program) in b (taped program): match[i] = index in b or -1; null when the
     * longest alignment is not unique (two different index sets reach the same length).
     */
    static int[] align(String[] a, String[] b) {
        int n = a.length, m = b.length;
        int[][] len = new int[n + 1][m + 1];
        long[][] count = new long[n + 1][m + 1];
        for (int i = 0; i <= n; i++) count[i][0] = 1;
        for (int j = 0; j <= m; j++) count[0][j] = 1;
        for (int i = 1; i <= n; i++) for (int j = 1; j <= m; j++) {
            if (a[i - 1].equals(b[j - 1])) {
                // Matchings that use this pair, plus those of the same length that skip a[i-1] or b[j-1].
                len[i][j] = len[i - 1][j - 1] + 1;
                long c = count[i - 1][j - 1];
                if (len[i - 1][j] == len[i][j]) c += count[i - 1][j];
                if (len[i][j - 1] == len[i][j]) c += count[i][j - 1];
                count[i][j] = Math.min(c, 1L << 40);
            } else {
                len[i][j] = Math.max(len[i - 1][j], len[i][j - 1]);
                long c = 0;
                if (len[i - 1][j] == len[i][j]) c += count[i - 1][j];
                if (len[i][j - 1] == len[i][j]) c += count[i][j - 1];
                if (len[i - 1][j] == len[i][j] && len[i][j - 1] == len[i][j] && len[i - 1][j - 1] == len[i][j]) c -= count[i - 1][j - 1];
                count[i][j] = Math.min(c, 1L << 40);
            }
        }
        if (count[n][m] != 1) return null;
        int[] match = new int[n];
        Arrays.fill(match, -1);
        for (int i = n, j = m; i > 0 && j > 0; ) {
            if (a[i - 1].equals(b[j - 1]) && len[i][j] == len[i - 1][j - 1] + 1) { match[i - 1] = j - 1; i--; j--; }
            else if (len[i - 1][j] == len[i][j]) i--;
            else j--;
        }
        return match;
    }

    // ------------------------------------------------------------------ driver

    Tape tape;
    Placeholders ph;
    final Map<String, Integer> eventIds = new HashMap<>();
    final List<List<Object[]>> streams = new ArrayList<>();          // per event id: occurrence values (inputs only)
    final Map<Long, List<Object[]>> anchoredX = new HashMap<>();      // (event id << 32 | occurrence) -> {offset, name, value}

    static long anchor(int event, int occurrence) { return ((long)event << 32) | (occurrence & 0xffffffffL); }

    int eventId(String key) { return eventIds.computeIfAbsent(key, k -> { streams.add(new ArrayList<>()); return streams.size() - 1; }); }

    /** Frame mode on the taped program; returns {status, matched effects}. */
    Object[] frameMode(Machine m, Keys keys) {
        m.frameMode = true;
        int slotsTotal = m.n * ProcessorTape.SLOTS;
        int[] cursor = new int[slotsTotal];
        Object[][] current = new Object[m.n][];
        Map<Integer, List<long[]>> ik = tape.inputKeys;
        long[][] slotKeys = new long[slotsTotal][];
        Object[][] slotValues = new Object[slotsTotal][];
        for (var e : ik.entrySet()) {
            int k = e.getKey();
            if (k >= slotsTotal) throw new IllegalStateException("tape slot outside program: " + k);
            List<long[]> keysList = e.getValue(); List<String> vals = tape.inputValues.get(k);
            slotKeys[k] = new long[keysList.size()]; slotValues[k] = new Object[keysList.size()];
            for (int j = 0; j < keysList.size(); j++) { slotKeys[k][j] = keysList.get(j)[0]; slotValues[k][j] = ph.parse(vals.get(j)); }
        }
        Object[] held = new Object[slotsTotal];
        int xi = 0;
        int lastEvent = -1, lastOcc = 0; long since = 0;
        Map<Integer, Integer> occById = new HashMap<>();
        int status = END;
        float delta = 1;
        outer:
        for (int i = 0; i < tape.frames; i++) {
            int f = tape.firstFrame + i;
            var b = tape.budget.floorEntry(f); int count = b == null ? 0 : b.getValue();
            var d = tape.delta.floorEntry(f); if (d != null) delta = d.getValue();
            Time.delta = delta;
            for (int p = 0; p < count; p++) {
                long now = ProcessorTape.key(f, p);
                while (xi < tape.external.size() && (Long)tape.external.get(xi)[0] <= now) { xi = applyX(m, xi, lastEvent, lastOcc, since); }
                int pc = m.fetch();
                Object[] served = null;
                LVar[] sl = m.slots[pc];
                if (sl != null) {
                    served = new Object[sl.length];
                    for (int s = 0; s < sl.length; s++) {
                        int k = pc * ProcessorTape.SLOTS + s;
                        long[] ks = slotKeys[k];
                        if (ks != null) while (cursor[k] < ks.length && ks[cursor[k]] <= now) held[k] = slotValues[k][cursor[k]++];
                        if (held[k] == null) { status = UNKNOWN_KEY; System.err.println("frame mode: slot " + pc + ":" + s + " has no value at frame " + f + " pos " + p); break outer; }
                        served[s] = held[k];
                    }
                }
                int r = m.run(pc, served);
                if (r != 0) { status = r; break outer; }
                if (keys.key[pc] != null) {
                    int ev = eventId(keys.key[pc]);
                    int o = occById.merge(ev, 1, Integer::sum);
                    if (served != null && (m.kind[pc] & (ProcessorTape.INPUT | ProcessorTape.STATE)) != 0) streams.get(ev).add(served);
                    lastEvent = ev; lastOcc = o; since = 0;
                } else since++;
            }
            while (xi < tape.external.size() && (Long)tape.external.get(xi)[0] <= ProcessorTape.key(f, (1 << 24) - 1)) xi = applyX(m, xi, lastEvent, lastOcc, since);
        }
        return new Object[]{status};
    }

    int applyX(Machine m, int xi, int lastEvent, int lastOcc, long since) {
        Object[] x = tape.external.get(xi);
        String name = (String)x[1]; Object value = ph.parse((String)x[2]);
        LVar v = m.exec.optionalVar(name);
        if (v != null && !v.constant) assign(v, value);
        anchoredX.computeIfAbsent(anchor(lastEvent, lastOcc), k -> new ArrayList<>()).add(new Object[]{since, name, value});
        return xi + 1;
    }

    /** Occurrence mode; returns {status, detail}. */
    Object[] occurrenceMode(Machine m, Keys keys, Keys base, long cap) {
        int[] ids = new int[m.n];
        for (int pc = 0; pc < m.n; pc++) ids[pc] = keys.key[pc] == null ? -1 : eventId(keys.key[pc]);   // effect keys never seen natively still count
        int[] occ = new int[eventIds.size() + m.n + 1];
        ArrayDeque<Object[]> pending = new ArrayDeque<>();
        List<Object[]> start = anchoredX.get(anchor(-1, 0));
        if (start != null) pending.addAll(start);
        long since = 0;
        Time.delta = tape.delta.isEmpty() ? 1f : tape.delta.firstEntry().getValue();
        while (true) {
            if (m.executed >= cap) return new Object[]{CAP, "instruction cap " + cap};
            while (!pending.isEmpty() && (Long)pending.peekFirst()[0] <= since) applyPending(m, pending.pollFirst());
            int pc = m.fetch();
            if (keys.status[pc] != null && keys.key[pc] == null)
                return new Object[]{"ambiguous".equals(keys.status[pc]) ? AMBIGUOUS : UNKNOWN_KEY, "pc " + pc + " (" + keys.status[pc] + " in its group)"};
            if (keys.key[pc] != null) {
                while (!pending.isEmpty()) applyPending(m, pending.pollFirst());
                int ev = ids[pc];
                if (ev >= occ.length) occ = Arrays.copyOf(occ, ev + 16);
                int o = ++occ[ev];
                Object[] served = null;
                if ((m.kind[pc] & (ProcessorTape.INPUT | ProcessorTape.STATE)) != 0) {
                    List<Object[]> stream = ev < streams.size() ? streams.get(ev) : List.of();
                    if (o > stream.size()) return new Object[]{EXHAUSTED, "pc " + pc + " key " + keys.key[pc] + " occurrence " + o + " of " + stream.size()};
                    served = stream.get(o - 1);
                    if (served.length != m.slots[pc].length) return new Object[]{AMBIGUOUS, "pc " + pc + " key " + keys.key[pc] + " slot count"};
                }
                int r = m.run(pc, served);
                if (r != 0) return new Object[]{r, "pc " + pc};
                List<Object[]> xs = anchoredX.get(anchor(ev, o));
                if (xs != null) pending.addAll(xs);
                since = 0;
            } else {
                int r = m.run(pc, null);
                if (r != 0) return new Object[]{r, "pc " + pc};
                since++;
            }
        }
    }

    void applyPending(Machine m, Object[] x) {
        LVar v = m.exec.optionalVar((String)x[1]);
        if (v != null && !v.constant) assign(v, x[2]);
    }

    static String[] readGroups(Path file, int n) throws IOException {
        String[] g = new String[n];
        for (String line : Files.readAllLines(file)) {
            if (line.isEmpty() || line.startsWith("pc\t")) continue;
            int t = line.indexOf('\t');
            int pc = Integer.parseInt(line.substring(0, t));
            if (pc < n) g[pc] = line.substring(t + 1);
        }
        return g;
    }

    static String statusName(int s) {
        return switch (s) { case STOPPED -> "stop"; case EXHAUSTED -> "exhausted"; case UNSUPPORTED -> "unsupported"; case AMBIGUOUS -> "ambiguous";
            case UNKNOWN_KEY -> "unknown-key"; case CAP -> "cap"; case END -> "end"; default -> "error"; };
    }

    static void writeLines(Path file, List<String> lines, String header) throws IOException {
        try (Writer w = new BufferedWriter(new OutputStreamWriter(new GZIPOutputStream(Files.newOutputStream(file), 1 << 16), StandardCharsets.UTF_8))) {
            w.write(header + "\n");
            for (int i = 0; i < lines.size(); i++) w.write(i + "\t" + lines.get(i) + "\n");
        }
    }

    static String kindLetters(int k) {
        StringBuilder s = new StringBuilder();
        if ((k & ProcessorTape.INPUT) != 0) s.append('I');
        if ((k & ProcessorTape.STATE) != 0) s.append('S');
        if ((k & ProcessorTape.EFFECT) != 0) s.append('E');
        return s.toString();
    }

    public static void main(String[] args) throws Exception {
        Path tapePath = null, out = null, baseGroups = null; String data = "tmp/mlog-asm-diverge/game-data"; double capFactor = 3;
        List<String[]> programs = new ArrayList<>();
        for (int i = 0; i < args.length; i++) switch (args[i]) {
            case "--tape" -> tapePath = Path.of(args[++i]);
            case "--out" -> out = Path.of(args[++i]);
            case "--data" -> data = args[++i];
            case "--base-groups" -> baseGroups = Path.of(args[++i]);
            case "--program" -> programs.add(new String[]{args[++i], args[++i], args[++i]});
            case "--cap-factor" -> capFactor = Double.parseDouble(args[++i]);
            default -> throw new IllegalArgumentException("unknown argument " + args[i]);
        }
        if (tapePath == null || out == null) throw new IllegalArgumentException("--tape and --out are required");
        Files.createDirectories(out);
        long t0 = System.nanoTime();
        OfficialBoot.initialize(Path.of(data).toAbsolutePath().toString());
        double boot = (System.nanoTime() - t0) / 1e9;
        TapeReplay r = new TapeReplay();
        r.tape = new Tape(tapePath);
        r.ph = new Placeholders(r.tape.h("block", "logic-processor"));
        List<String> report = new ArrayList<>();
        report.add("name\tmode\tinstructions\teffects\tnativeEffects\tstatus\tdetail\tseconds");
        String baseCode = r.tape.code.toString();
        if (!ProcessorTape.sha1(baseCode).equals(r.tape.h("programSha1", ""))) throw new IllegalStateException("tape code does not match its programSha1");

        // 1. frame mode on the taped program
        long t1 = System.nanoTime();
        Machine base = r.new Machine("tape", baseCode, true);
        Keys baseKeys = r.new Keys(base, baseGroups == null ? null : readGroups(baseGroups, base.n), null);
        Object[] fr = r.frameMode(base, baseKeys);
        double frameSeconds = (System.nanoTime() - t1) / 1e9;
        int matched = 0, native_ = r.tape.effects.size();
        while (matched < Math.min(native_, base.effects.size()) && base.effects.get(matched).equals(r.tape.effects.get(matched))) matched++;
        boolean exact = matched == native_ && base.effects.size() == native_ && (int)fr[0] == END;
        writeLines(out.resolve("frame-effects.tsv.gz"), base.effects, "seq\tpc\tname\targs");
        report.add("tape\tframe\t" + base.executed + "\t" + base.effects.size() + "\t" + native_ + "\t" + (exact ? "exact" : "mismatch") + "\t"
            + (exact ? "-" : "first difference at effect " + matched + " (" + statusName((int)fr[0]) + ")") + "\t" + String.format(Locale.ROOT, "%.3f", frameSeconds));
        System.out.println("frameSelfCheck\t" + (exact ? "exact" : "mismatch") + "\t" + matched + "/" + native_ + "\tinstructions\t" + base.executed);
        if (!exact && matched < native_) {
            System.out.println("frameFirstDifference\tnative\t" + r.tape.effects.get(matched));
            System.out.println("frameFirstDifference\treplay\t" + (matched < base.effects.size() ? base.effects.get(matched) : "-"));
        }
        long cap = (long)(Math.max(base.executed, 1000) * capFactor);

        // 2. occurrence mode on each program
        for (String[] p : programs) {
            long t2 = System.nanoTime();
            String code = Files.readString(Path.of(p[1]));
            Machine m = r.new Machine(p[0], code, ProcessorTape.sha1(code).equals(r.tape.h("programSha1", "")));
            Keys k = r.new Keys(m, readGroups(Path.of(p[2]), m.n), baseKeys);
            Object[] res = r.occurrenceMode(m, k, baseKeys, cap);
            double seconds = (System.nanoTime() - t2) / 1e9;
            writeLines(out.resolve("effects-" + p[0] + ".tsv.gz"), m.effects, "seq\tpc\tname\targs");
            List<String> kl = new ArrayList<>(); kl.add("pc\tkind\tkey\tstatus");
            for (int pc = 0; pc < m.n; pc++) if (k.status[pc] != null) kl.add(pc + "\t" + kindLetters(m.kind[pc]) + "\t" + (k.key[pc] == null ? "-" : k.key[pc]) + "\t" + k.status[pc]);
            Files.write(out.resolve("keys-" + p[0] + ".tsv"), kl);
            String keyNote = "; keys aligned " + k.aligned + ", unmatched " + k.unmatched + ", ambiguous " + k.ambiguous;
            report.add(p[0] + "\toccurrence\t" + m.executed + "\t" + m.effects.size() + "\t" + native_ + "\t" + statusName((int)res[0]) + "\t" + res[1] + keyNote + "\t" + String.format(Locale.ROOT, "%.3f", seconds));
            System.out.println("replay\t" + p[0] + "\t" + statusName((int)res[0]) + "\t" + res[1] + "\teffects\t" + m.effects.size() + "\tinstructions\t" + m.executed
                + "\tseconds\t" + String.format(Locale.ROOT, "%.3f", seconds));
        }
        List<String> kl = new ArrayList<>(); kl.add("pc\tkind\tkey\tstatus");
        for (int pc = 0; pc < base.n; pc++) if (baseKeys.key[pc] != null) kl.add(pc + "\t" + kindLetters(base.kind[pc]) + "\t" + baseKeys.key[pc] + "\tok");
        Files.write(out.resolve("keys-tape.tsv"), kl);
        Files.write(out.resolve("replay.tsv"), report);
        System.out.println(String.format(Locale.ROOT, "bootSeconds\t%.2f\tframeSeconds\t%.3f", boot, frameSeconds));
        System.exit(0);
    }
}
