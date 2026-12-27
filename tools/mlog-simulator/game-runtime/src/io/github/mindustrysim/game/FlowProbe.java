package io.github.mindustrysim.game;

import mindustry.Vars;
import mindustry.gen.Building;
import mindustry.gen.TimeItem;
import mindustry.gen.BufferItem;
import mindustry.type.*;
import mindustry.world.DirectionalItemBuffer;
import mindustry.world.ItemBuffer;
import mindustry.world.blocks.distribution.BufferedItemBridge;
import mindustry.world.blocks.distribution.ItemBridge;
import mindustry.world.blocks.distribution.Junction;
import mindustry.world.blocks.production.Drill;
import mindustry.world.blocks.production.SolidPump;
import mindustry.world.blocks.sandbox.ItemVoid;
import mindustry.world.blocks.sandbox.LiquidVoid;
import mindustry.world.blocks.storage.StorageBlock;
import mindustry.world.blocks.storage.Unloader;
import mindustry.world.consumers.*;
import mindustry.world.modules.ItemModule;
import java.lang.reflect.Field;
import java.util.*;

/**
 * Shortfall probes of one case (SharedWorldCli world/case key "probes"; off by default, nothing installed then).
 * Read-only with respect to game behaviour: delegating ItemModule / LiquidModule / junction buffer instances record
 * the native add/remove amounts, and SharedWorld.EntityLogic.observer brackets every Building.update() so each change
 * is attributed to the building being updated (the actor). No block content or build type is replaced.
 *
 * J1 consumers (the pre-update reference of the MachineMeter state record, which every window carries without probes;
 *   every building whose block has consumers; sampled every ``interval`` frames, weight delta x interval): before the
 *   building's update, the gate updateConsumption is about to apply (BuildingComp.updateConsumption):
 *   "disabled" (!enabled), "output-blocked" (shouldConsume false: GenericCrafter output full, SolidPump liquid full,
 *   Drill items full), "production-invalid", and per non-optional consumer with efficiency forced to 1 as the game
 *   does: "item:X" per ConsumeItems stack the stock lacks (consumeTriggerValid exempts), "liquid:Y" (efficiency < 1),
 *   "power", else the consumer class. Simultaneous limits count under each label; "binding" counts one label per
 *   sample (gate first, then the lowest-efficiency consumer); "notLimited" = gate open and every consumer at 1
 *   ("notLimitedExceptPower": the same with power limits ignored).
 * J2 edges: per actor update, an add on B and a remove of the same resource on A != B pair to edge A->B (dump,
 *   offload, moveLiquid, unloader trades, conveyor/bridge/router handoffs). Instant blocks (sorter, inverted sorter,
 *   overflow/underflow gate, liquid junction, unloader) never hold the item: they resolve to source -> final receiver
 *   and are not listed. An unmatched add on B by actor S is S->B (S produced it or released it from its own buffer);
 *   an unmatched remove on A by S != A is A->S; an unmatched remove on the actor itself is its own consumption
 *   (selfOut), or into an adjacent void (edge to the void), or into its own buffer (junction, bridge: internal).
 *   Hook-phase changes (CaseFixtures) use endpoint "fixture". Per building, Δstock = in - out + selfIn - selfOut
 *   (buffered carriers: stock includes their buffer and selfIn/selfOut stay 0).
 * J3 stock statistics per building and resource after each frame: min, max, ticks at zero, ticks at capacity.
 * J4 storages: acceptItem queries a full storage answered no (StorageBuild.acceptItem reads items.get): per querier
 *   and item (a blocked carrier asks about once per update, so it is a time measure) and ticks with any refusal.
 * J5 unloaders: per frame traded / clock (timer below the period) / noPair (fewer than 2 possible blocks) /
 *   noProvider (no unloadable neighbour holds a usable item) / refused (a provider holds one, no trade).
 * Game behaviour is unchanged (crafts equal with probes on and off, FlowProbeTest), but probes are NOT identity-hash
 * neutral: first-time JVM work on the world thread (lambda and string-concat bootstraps) draws identity hashes, so in
 * a process that runs several NATIVE worlds (salted real-order samples) the worlds after the first probed one get
 * other neighbour orders than an unprobed run with the same salts: other samples of the same distribution, not
 * replicas (measured 2026-11-13). Node keys and building lookups avoid identity hashes; reflection runs off-thread.
 */
public final class FlowProbe {
    static final int FIXTURE=-1, OUTSIDE=-2, LIQ=1000;
    /** By entity id, never by identity hash (see Node.hashCode). */
    static final arc.struct.IntMap<Node> NODES=new arc.struct.IntMap<>();
    static Node actor; static boolean probing; static long frame;
    // event buffer of the current actor update
    static Node[] evNode=new Node[256]; static int[] evRes=new int[256]; static double[] evAmt=new double[256]; static int evN;

    static final class Node {
        final String id; final Building b; final FlowProbe owner; final int index;
        final boolean buffered, storage, unloader; Node voidItem, voidLiquid;
        final int[] tracked=new int[16]; int nTracked;
        Node(String id, Building b, FlowProbe owner, int index) {
            this.id=id; this.b=b; this.owner=owner; this.index=index;
            buffered=b instanceof Junction.JunctionBuild || b instanceof ItemBridge.ItemBridgeBuild;
            storage=b.block instanceof StorageBlock; unloader=b instanceof Unloader.UnloaderBuild;
        }
        /** Not the identity hash: an identity hash request advances the JVM's hash sequence, which the game's
         *  ObjectSet neighbour orders of LATER worlds (NATIVE, salted samples) depend on; probes must not shift them. */
        @Override public int hashCode() { return index*7919+id.hashCode(); }
        void track(int res) { for (int i=0;i<nTracked;i++) if (tracked[i]==res) return; if (nTracked<tracked.length) tracked[nTracked++]=res; }
    }

    static void event(Node n, int res, double amount) {
        if (amount==0 || probing) return;
        if (evN==evNode.length) { evNode=Arrays.copyOf(evNode,evN*2); evRes=Arrays.copyOf(evRes,evN*2); evAmt=Arrays.copyOf(evAmt,evN*2); }
        evNode[evN]=n; evRes[evN]=res; evAmt[evN]=amount; evN++;
    }

    /** Delegating item module: records every native change; on storages also counts refused acceptItem queries. */
    static final class ItemTap extends ItemModule {
        Node node;
        @Override public void add(Item item, int amount) { super.add(item,amount); if (node!=null) event(node,item.id,amount); }
        @Override public void remove(Item item, int amount) { int a=Math.min(amount,get(item)); super.remove(item,amount); if (node!=null) event(node,item.id,-a); }
        @Override public Item take() { Item i=super.take(); if (i!=null && node!=null) event(node,i.id,-1); return i; }
        @Override public void set(Item item, int amount) { int d=amount-get(item); super.set(item,amount); if (node!=null) event(node,item.id,d); }
        @Override public void clear() { if (node!=null) for (Item i:Vars.content.items()) { int v=get(i); if (v!=0) event(node,i.id,-v); } super.clear(); }
        @Override public int get(Item item) {
            int v=super.get(item);
            if (node!=null && node.storage && !probing && actor!=null && actor!=node && !actor.unloader && node.owner==actor.owner) {
                if (v>=node.b.getMaximumAccepted(item)) node.owner.refusal(node,actor,item.id);
            }
            return v;
        }
    }
    static final class JunctionTap extends DirectionalItemBuffer {
        final Node node;
        JunctionTap(int capacity, Node node) { super(capacity); this.node=node; }
        @Override public void accept(int buffer, Item item) { boolean ok=accepts(buffer); super.accept(buffer,item); if (ok) event(node,item.id,1); }
    }

    /** Flush the buffered events of the finished actor update (resolution in the class docstring). */
    static void flush() {
        int n=evN; if (n==0) return; evN=0;
        Node a=actor;
        // pending unmatched adds / removes, per event index, with remaining amounts
        double[] left=new double[n];
        for (int i=0;i<n;i++) {
            double amt=evAmt[i]; Node x=evNode[i]; int r=evRes[i];
            double need=Math.abs(amt);
            for (int j=i-1;j>=0 && need>1e-9;j--) {
                if (left[j]<=1e-9 || evRes[j]!=r || evNode[j]==x || evNode[j].owner!=x.owner) continue;
                if ((evAmt[j]>0)==(amt>0)) continue;
                double m=Math.min(need,left[j]);
                if (amt>0) x.owner.edge(evNode[j].index,x.index,r,m); else x.owner.edge(x.index,evNode[j].index,r,m);
                left[j]-=m; need-=m;
            }
            left[i]=need;
        }
        for (int i=0;i<n;i++) {
            if (left[i]<=1e-9) continue;
            Node x=evNode[i]; FlowProbe p=x.owner; int r=evRes[i]; double m=left[i];
            boolean own=a!=null && a.owner==p;
            if (evAmt[i]>0) {
                if (!own) p.edge(a==null ? FIXTURE : OUTSIDE,x.index,r,m);
                else if (a==x) p.self(x,r,m,0);
                else { p.edge(a.index,x.index,r,m); if (!a.buffered) p.self(a,r,m,0); }
            } else {
                if (!own) p.edge(x.index,a==null ? FIXTURE : OUTSIDE,r,m);
                else if (a==x) {
                    Node v=r>=LIQ ? x.voidLiquid : x.voidItem;
                    if (x.buffered) { }                                   // into its own buffer
                    else if (v!=null && !consumes(x.b,r)) p.edge(x.index,v.index,r,m);
                    else p.self(x,r,0,m);
                } else { p.edge(x.index,a.index,r,m); if (!a.buffered) p.self(a,r,0,m); }
            }
        }
    }
    static boolean consumes(Building b, int r) {
        return r>=LIQ ? b.block.consumesLiquid(Vars.content.liquid(r-LIQ)) : b.block.consumesItem(Vars.content.item(r));
    }

    /** The world-wide observer: actor bracket, J1 and J5 pre/post probes. Installed while any case is probed. */
    static final SharedWorld.BuildObserver OBSERVER=new SharedWorld.BuildObserver() {
        public void before(Building b) {
            flush(); Node n=NODES.get(b.id); if (n!=null && n.b!=b) n=null; actor=n;
            if (n!=null) { probing=true; try { n.owner.before(n); } finally { probing=false; } }
        }
        public void after(Building b) {
            flush(); Node n=actor; actor=null;
            if (n!=null) { probing=true; try { n.owner.after(n); } finally { probing=false; } }
        }
    };
    static int installed; static FlowProbe first;
    /** Drop every probe of the world (world start, before a re-instrumentation after a reload, world end). */
    static void resetAll() { SharedWorld.EntityLogic.observer=null; NODES.clear(); installed=0; first=null; evN=0; actor=null; probing=false; frame=0; }
    void install() { if (installed++==0) { SharedWorld.EntityLogic.observer=OBSERVER; first=this; } }
    void close() {
        for (Node n:nodes) NODES.remove(n.b.id);
        if (--installed==0) { SharedWorld.EntityLogic.observer=null; NODES.clear(); evN=0; actor=null; first=null; }
    }

    // ---------------------------------------------------------------- per case
    final List<Node> nodes=new ArrayList<>(); final int interval;
    final Map<Long,double[]> edges=new HashMap<>(), selfs=new HashMap<>();
    final Map<Node,Consumer> consumers=new LinkedHashMap<>();
    final Map<Node,UnloaderRow> unloaders=new LinkedHashMap<>();
    final Map<Long,double[]> stocks=new HashMap<>();          // (node,res) -> min, max, zeroTicks, capTicks
    final Map<Long,long[]> refusals=new HashMap<>();           // (storage, querier, item) -> queries
    final Map<Long,double[]> refusedTicks=new HashMap<>();     // (storage, item) -> ticks with a refusal
    final Map<Long,Long> refusedFrame=new HashMap<>();
    static Field bridgeBuffer, itemBufferEntries, itemBufferIndex;

    static final class Consumer { double ticks, notLimited, notLimitedPower; final Map<String,Double> limits=new TreeMap<>(), binding=new TreeMap<>(); }
    static final class UnloaderRow { float before; boolean ready, provider, pair; final double[] ticks=new double[5]; }
    static final String[] UNLOADER_STATES={"traded","clock","noPair","noProvider","refused"};

    public FlowProbe(Map<String,Building> buildings, Map<Building,String> ids, int interval) throws ReflectiveOperationException {
        this.interval=Math.max(1,interval);
        if (bridgeBuffer==null) offThread(() -> {
            try {
                bridgeBuffer=BufferedItemBridge.BufferedItemBridgeBuild.class.getDeclaredField("buffer"); bridgeBuffer.setAccessible(true);
                itemBufferEntries=ItemBuffer.class.getDeclaredField("buffer"); itemBufferEntries.setAccessible(true);
                itemBufferIndex=ItemBuffer.class.getDeclaredField("index"); itemBufferIndex.setAccessible(true);
            } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
        });
        List<Building> all=new ArrayList<>(buildings.values());
        for (Building b:ids.keySet()) if (!all.contains(b)) all.add(b);
        for (Building b:all) {
            Node n=new Node(ids.getOrDefault(b,b.block.name+"@"+b.tileX()+","+b.tileY()),b,this,nodes.size());
            nodes.add(n); NODES.put(b.id,n);
            if (b.items!=null) { ItemTap tap=new ItemTap(); tap.set(b.items); b.items=tap; tap.node=n; }
            if (b.liquids!=null) LiquidLedger.meter(b).tap=n;
            if (b instanceof Junction.JunctionBuild j) {
                JunctionTap t=new JunctionTap(((Junction)b.block).capacity,n);
                for (int i=0;i<4;i++) System.arraycopy(j.buffer.buffers[i],0,t.buffers[i],0,j.buffer.buffers[i].length);
                System.arraycopy(j.buffer.indexes,0,t.indexes,0,j.buffer.indexes.length);
                j.buffer=t;
            }
            if (b.block.hasConsumers || b instanceof Drill.DrillBuild || b instanceof SolidPump.SolidPumpBuild) consumers.put(n,new Consumer());
            if (n.unloader) unloaders.put(n,new UnloaderRow());
            for (Consume c:b.block.nonOptionalConsumers) {
                if (c instanceof ConsumeItems ci) for (ItemStack s:ci.items) n.track(s.item.id);
                if (c instanceof ConsumeLiquid cl) n.track(LIQ+cl.liquid.id);
                if (c instanceof ConsumeLiquids cl) for (LiquidStack s:cl.liquids) n.track(LIQ+s.liquid.id);
            }
        }
        for (Node n:nodes) for (Building o:n.b.proximity) {
            Node v=NODES.get(o.id); if (v==null || v.owner!=this || v.b!=o) continue;
            if (o.block instanceof ItemVoid) n.voidItem=v;
            if (o.block instanceof LiquidVoid) n.voidLiquid=v;
        }
        install();
    }

    /** Run one-time JVM work (reflection lookups hash Class objects) on a helper thread: identity hashes come from a
     *  per-thread sequence, so the world thread's sequence, and the NATIVE neighbour orders of later worlds, stay
     *  those of a run without probes. */
    static void offThread(Runnable work) {
        Throwable[] error={null};
        Thread t=new Thread(() -> { try { work.run(); } catch (Throwable e) { error[0]=e; } });
        t.start();
        try { t.join(); } catch (InterruptedException e) { throw new IllegalStateException(e); }
        if (error[0]!=null) throw new IllegalStateException(error[0]);
    }

    static long key(int a, int b, int r) { return ((long)(a+3)<<42)|((long)(b+3)<<21)|r; }
    void edge(int from, int to, int r, double m) {
        edges.computeIfAbsent(key(from,to,r),k->new double[1])[0]+=m;
        if (from>=0) nodes.get(from).track(r);
        if (to>=0) nodes.get(to).track(r);
    }
    void self(Node n, int r, double in, double out) { double[] v=selfs.computeIfAbsent(key(n.index,0,r),k->new double[2]); v[0]+=in; v[1]+=out; n.track(r); }
    void refusal(Node storage, Node querier, int item) {
        refusals.computeIfAbsent(key(storage.index,querier.index,item),k->new long[1])[0]++;
        long k=key(storage.index,0,item);
        if (!Long.valueOf(frame).equals(refusedFrame.put(k,frame))) refusedTicks.computeIfAbsent(k,x->new double[1])[0]+=arc.util.Time.delta;
    }

    boolean sampled() { return frame%interval==0; }

    void before(Node n) {
        Consumer c=consumers.get(n);
        if (c!=null && sampled()) consumerSample(n.b,c,arc.util.Time.delta*interval);
        UnloaderRow u=unloaders.get(n);
        if (u!=null) {
            var ub=(Unloader.UnloaderBuild)n.b; Unloader block=(Unloader)ub.block;
            u.before=ub.unloadTimer; u.ready=ub.unloadTimer+ub.delta()>=block.speed; u.pair=ub.possibleBlocks.size>=2;
            u.provider=false;
            for (Building o:ub.proximity) if (o.canUnload() && o.items!=null && (ub.sortItem!=null ? o.items.has(ub.sortItem) : o.items.any())) { u.provider=true; break; }
        }
    }
    void after(Node n) {
        UnloaderRow u=unloaders.get(n);
        if (u!=null) {
            var ub=(Unloader.UnloaderBuild)n.b; float speed=((Unloader)ub.block).speed;
            boolean traded=(u.before+ub.delta()-ub.unloadTimer)/speed>=0.5;
            int s=traded ? 0 : !u.ready ? 1 : !u.pair ? 2 : !u.provider ? 3 : 4;
            u.ticks[s]+=arc.util.Time.delta;
        }
    }

    static String label(Consume cons) { return MachineMeter.label(cons); }

    /** J1 sample of one building, as updateConsumption is about to compute it. */
    static void consumerSample(Building b, Consumer c, double w) {
        c.ticks+=w;
        List<String> limits=new ArrayList<>(4); String binding=null;
        if (!b.enabled) { limits.add("disabled"); binding="disabled"; }
        else {
            if (!b.shouldConsume()) { limits.add("output-blocked"); binding="output-blocked"; }
            else if (!b.productionValid()) { limits.add("production-invalid"); binding="production-invalid"; }
            float e=b.efficiency, oe=b.optionalEfficiency; b.efficiency=b.optionalEfficiency=1f;
            float min=1f; String minLabel=null;
            try {
                if (b.block.hasConsumers && !b.cheating()) for (Consume cons:b.block.nonOptionalConsumers) {
                    float r=cons.efficiency(b);
                    if (cons instanceof ConsumeItems ci && !b.consumeTriggerValid()) {
                        float mul=ci.multiplier.get(b);
                        for (ItemStack s:ci.items) if (b.items.get(s.item)<Math.round(s.amount*mul)) { String l="item:"+s.item.name; limits.add(l); if (minLabel==null || r<min) { min=r; minLabel=l; } }
                    } else if (r<1f-1e-6f) {
                        String l;
                        if (cons instanceof ConsumeLiquids ls) {
                            l=null;
                            for (LiquidStack s:ls.liquids) if (b.liquids.get(s.liquid)<s.amount*b.edelta()*ls.multiplier.get(b)) { String x="liquid:"+s.liquid.name; limits.add(x); if (l==null) l=x; }
                            if (l==null) { l=label(cons); limits.add(l); }
                        } else { l=label(cons); limits.add(l); }
                        if (minLabel==null || r<min) { min=r; minLabel=l; }
                    }
                }
            } finally { b.efficiency=e; b.optionalEfficiency=oe; }
            if (binding==null) binding=minLabel;
        }
        if (limits.isEmpty()) c.notLimited+=w;
        if (limits.isEmpty() || limits.stream().allMatch("power"::equals)) c.notLimitedPower+=w;
        for (String l:new LinkedHashSet<>(limits)) c.limits.merge(l,w,Double::sum);
        c.binding.merge(binding==null ? "none" : binding,w,Double::sum);
    }

    /** CaseFixtures hooks: flush hook-phase changes; after the frame, J3 stock statistics. */
    public void beforeFrame() { flush(); if (this==first) frame++; }
    public void afterFrame() {
        flush();
        double d=arc.util.Time.delta;
        for (Node n:nodes) for (int i=0;i<n.nTracked;i++) {
            int r=n.tracked[i]; double v=stock(n,r), cap=capacity(n,r);
            double[] s=stocks.get(key(n.index,0,r));
            if (s==null) { s=new double[]{v,v,0,0}; stocks.put(key(n.index,0,r),s); }
            s[0]=Math.min(s[0],v); s[1]=Math.max(s[1],v);
            if (r>=LIQ ? v<1e-3 : v==0) s[2]+=d;
            if (cap>0 && (r>=LIQ ? v>=cap-0.01 : v>=cap)) s[3]+=d;
        }
    }

    static double stock(Node n, int r) {
        Building b=n.b;
        if (r>=LIQ) return b.liquids==null ? 0 : b.liquids.get(Vars.content.liquid(r-LIQ));
        double v=b.items==null ? 0 : b.items.get(r);
        try {
            if (b instanceof Junction.JunctionBuild j) for (int lane=0;lane<4;lane++) for (int k=0;k<j.buffer.indexes[lane];k++) if (BufferItem.item(j.buffer.buffers[lane][k])==r) v++;
            if (b instanceof BufferedItemBridge.BufferedItemBridgeBuild) {
                ItemBuffer buf=(ItemBuffer)bridgeBuffer.get(b); long[] e=(long[])itemBufferEntries.get(buf); int idx=itemBufferIndex.getInt(buf);
                for (int k=0;k<idx;k++) if (TimeItem.item(e[k])==r) v++;
            }
        } catch (IllegalAccessException e) { throw new IllegalStateException(e); }
        return v;
    }
    static double capacity(Node n, int r) {
        Building b=n.b;
        if (r>=LIQ) return b.block.liquidCapacity;
        if (b instanceof Junction.JunctionBuild) return 4*((Junction)b.block).capacity;
        if (b instanceof BufferedItemBridge.BufferedItemBridgeBuild) return b.block.itemCapacity+((BufferedItemBridge)b.block).bufferCapacity;
        return b.getMaximumAccepted(Vars.content.item(r));
    }

    // ---------------------------------------------------------------- marks and windows
    public static final class Mark {
        Map<Long,Double> edges=new HashMap<>(), selfIn=new HashMap<>(), selfOut=new HashMap<>(), refused=new HashMap<>(), refusedTicks=new HashMap<>();
        Map<Long,double[]> stocks=new HashMap<>(), levels=new HashMap<>();
        Map<Node,double[]> consumer=new HashMap<>(); Map<Node,Map<String,Double>> limits=new HashMap<>(), binding=new HashMap<>();
        Map<Node,double[]> unloader=new HashMap<>();
    }
    /** Cumulative counters now; J3 min/max restart here (a window's statistics are those of the following mark). */
    public Mark mark() {
        Mark m=new Mark();
        edges.forEach((k,v) -> m.edges.put(k,v[0]));
        selfs.forEach((k,v) -> { m.selfIn.put(k,v[0]); m.selfOut.put(k,v[1]); });
        refusals.forEach((k,v) -> m.refused.put(k,(double)v[0]));
        refusedTicks.forEach((k,v) -> m.refusedTicks.put(k,v[0]));
        stocks.forEach((k,v) -> m.stocks.put(k,v.clone()));
        for (Node n:nodes) for (int i=0;i<n.nTracked;i++) { int r=n.tracked[i]; m.levels.put(key(n.index,0,r),new double[]{stock(n,r)}); }
        stocks.clear();
        consumers.forEach((n,c) -> { m.consumer.put(n,new double[]{c.ticks,c.notLimited,c.notLimitedPower}); m.limits.put(n,new TreeMap<>(c.limits)); m.binding.put(n,new TreeMap<>(c.binding)); });
        unloaders.forEach((n,u) -> m.unloader.put(n,u.ticks.clone()));
        return m;
    }
    String name(int index) { return index==FIXTURE ? "fixture" : index==OUTSIDE ? "outside" : nodes.get(index).id; }
    static String res(int r) { return r>=LIQ ? Vars.content.liquid(r-LIQ).name : Vars.content.item(r).name; }
    static int from(long k) { return (int)(k>>>42)-3; }
    static int to(long k) { return (int)((k>>>21)&((1<<21)-1))-3; }
    static int resOf(long k) { return (int)(k&((1<<21)-1)); }

    /** Window receipt between two marks (keys in the class docstring). */
    public Map<String,Object> window(Mark a, Mark b) {
        List<Object> itemEdges=new ArrayList<>(), liquidEdges=new ArrayList<>();
        new TreeMap<>(b.edges).forEach((k,v) -> {
            double d=v-a.edges.getOrDefault(k,0.0); if (Math.abs(d)<1e-9) return;
            (resOf(k)>=LIQ ? liquidEdges : itemEdges).add(List.of(name(from(k)),name(to(k)),res(resOf(k)),d));
        });
        Map<String,Object> self=new TreeMap<>();
        b.selfIn.forEach((k,v) -> {
            double in=v-a.selfIn.getOrDefault(k,0.0), out=b.selfOut.get(k)-a.selfOut.getOrDefault(k,0.0);
            if (Math.abs(in)<1e-9 && Math.abs(out)<1e-9) return;
            ((Map<String,Object>)self.computeIfAbsent(name(from(k)),x->new TreeMap<>())).put(res(resOf(k)),List.of(in,out));
        });
        Map<String,Object> stock=new TreeMap<>();
        b.stocks.forEach((k,s) -> {
            Node n=nodes.get(from(k)); int r=resOf(k);
            double start=a.levels.containsKey(k) ? a.levels.get(k)[0] : 0, end=b.levels.containsKey(k) ? b.levels.get(k)[0] : 0;
            ((Map<String,Object>)stock.computeIfAbsent(n.id,x->new TreeMap<>())).put(res(r),
                List.of(s[0],s[1],s[2],s[3],capacity(n,r),start,end));
        });
        Map<String,Object> cons=new LinkedHashMap<>();
        b.consumer.forEach((n,v) -> {
            double[] o=a.consumer.getOrDefault(n,new double[3]); double t=v[0]-o[0]; if (t<=0) return;
            Map<String,Object> lim=new TreeMap<>(), bind=new TreeMap<>();
            b.limits.get(n).forEach((l,x) -> { double d=x-a.limits.getOrDefault(n,Map.of()).getOrDefault(l,0.0); if (d>0) lim.put(l,d); });
            b.binding.get(n).forEach((l,x) -> { double d=x-a.binding.getOrDefault(n,Map.of()).getOrDefault(l,0.0); if (d>0) bind.put(l,d); });
            String top=null; double best=0; for (var e:bind.entrySet()) if (!e.getKey().equals("none") && (Double)e.getValue()>best) { best=(Double)e.getValue(); top=e.getKey(); }
            cons.put(n.id,RuntimeJson.map("block",n.b.block.name,"sampledTicks",t,"notLimitedTicks",v[1]-o[1],"notLimitedExceptPowerTicks",v[2]-o[2],"limits",lim,"binding",bind,"bindingLabel",top));
        });
        Map<String,Object> storages=new TreeMap<>();
        b.refused.forEach((k,v) -> {
            double d=v-a.refused.getOrDefault(k,0.0); if (d<=0) return;
            var row=(Map<String,Object>)storages.computeIfAbsent(name(from(k)),x->new TreeMap<>());
            ((Map<String,Object>)row.computeIfAbsent("refusedQueries",x->new TreeMap<>())).put(name(to(k))+">"+res(resOf(k)),d);
        });
        b.refusedTicks.forEach((k,v) -> {
            double d=v-a.refusedTicks.getOrDefault(k,0.0); if (d<=0) return;
            var row=(Map<String,Object>)storages.computeIfAbsent(name(from(k)),x->new TreeMap<>());
            ((Map<String,Object>)row.computeIfAbsent("refusedTicks",x->new TreeMap<>())).put(res(resOf(k)),d);
        });
        Map<String,Object> unl=new LinkedHashMap<>();
        b.unloader.forEach((n,v) -> {
            double[] o=a.unloader.getOrDefault(n,new double[5]); Map<String,Object> row=new LinkedHashMap<>();
            for (int i=0;i<5;i++) row.put(UNLOADER_STATES[i],v[i]-o[i]);
            unl.put(n.id,row);
        });
        return RuntimeJson.map("interval",interval,"itemEdges",itemEdges,"liquidEdges",liquidEdges,"self",self,"stocks",stock,
            "consumers",cons,"storages",storages,"unloaderStates",unl);
    }
}
