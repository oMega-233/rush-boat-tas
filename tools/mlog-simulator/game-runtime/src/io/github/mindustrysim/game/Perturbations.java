package io.github.mindustrysim.game;

import mindustry.Vars;
import mindustry.ai.types.LogicAI;
import mindustry.content.Blocks;
import mindustry.game.Team;
import mindustry.gen.*;
import mindustry.logic.LAccess;
import mindustry.type.Item;
import mindustry.type.UnitType;
import mindustry.world.Block;
import mindustry.world.Tile;
import mindustry.world.blocks.logic.LogicBlock.LogicBuild;
import mindustry.world.blocks.logic.LogicBlock.LogicLink;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.*;

/**
 * Timed perturbations of a running world (mlog-asm SPEC 16.1): a TSV schedule {@code id at kind target args},
 * {@code at} in game seconds after warm-up. A probe calls {@link #apply} once per measured frame before
 * {@code Vars.logic.update()} and {@link #finish} at the end; {@link #receipt} gives
 * {@code id at frame kind status detail} rows (status applied or skipped with the reason).
 *
 * <p>Kinds (target column, then args, both in the order SPEC 16.1 lists them):
 * unit-kill SEL; unit-move SEL x,y; unit-spawn TYPE TEAM x,y [count]; unit-control SEL ai|reset;
 * unit-damage SEL fraction; block-remove x,y; block-place BLOCK x,y rotation TEAM; block-disable x,y;
 * block-damage x,y fraction; items-set x,y ITEM n; link-cut x,y NAME; processor-reset x,y.
 * Selector SEL: space-separated {@code team=T type=U bound=x,y|any|none flag=V index=k}; matches ordered by unit
 * id, {@code index} picks one (default all). Coordinates are tiles relative to the origin given at load; a team
 * is a name, a numeric id or {@code own} (the probe's team). Game calls (KB facts in the README):
 * kill = UnitComp.kill; damage = setProp(@health, health - fraction*maxHealth) as mlog setprop does (no armor,
 * shield or health multiplier; zero kills); move = setProp(@x/@y); control ai = the type's aiController,
 * reset = resetController (CommandAI on a player team); block-remove = Tile.setAir (no destruction event);
 * block-disable = enabled false with no disabler, so only a processor's control re-enables it;
 * link-cut = the processor's own Integer configuration handler (unlinks, re-enables what it disabled);
 * processor-reset = updateCode(code): variables cleared, links kept, @unit null.
 */
public final class Perturbations {
    public static final String HEADER="id\tat\tkind\ttarget\targs";
    static final Set<String> KINDS=Set.of("unit-kill","unit-move","unit-spawn","unit-control","unit-damage",
        "block-remove","block-place","block-disable","block-damage","items-set","link-cut","processor-reset");

    static final class Row {
        final String id, kind, target, args; final double at; final String[] a;
        boolean done; int frame=-1; String status, detail;
        Row(String id,double at,String kind,String target,String args){
            this.id=id; this.at=at; this.kind=kind; this.target=target; this.args=args;
            a=args.isBlank() ? new String[0] : args.trim().split("\\s+");
        }
    }

    public final String sha256;
    final List<Row> rows=new ArrayList<>();
    final int ox, oy; final Team own;
    int applied, skipped;

    Perturbations(String text,byte[] bytes,int ox,int oy,Team own){
        this.ox=ox; this.oy=oy; this.own=own; sha256=sha(bytes);
        Set<String> ids=new HashSet<>();
        int n=0;
        for (String line:text.split("\n",-1)) {
            n++;
            line=line.replace("\r","");
            if (line.isBlank() || line.startsWith("#") || line.startsWith("id\t")) continue;
            String[] c=line.split("\t",-1);
            if (c.length<4) throw new IllegalArgumentException("perturb line "+n+": need id at kind target [args]: "+line);
            String args=c.length>4 ? String.join(" ",Arrays.copyOfRange(c,4,c.length)).trim() : "";
            Row r=new Row(c[0].trim(),Double.parseDouble(c[1].trim()),c[2].trim(),c[3].trim(),args);
            if (!KINDS.contains(r.kind)) throw new IllegalArgumentException("perturb line "+n+": unknown kind "+r.kind);
            if (!ids.add(r.id)) throw new IllegalArgumentException("perturb line "+n+": duplicate id "+r.id);
            validate(r,n);
            rows.add(r);
        }
    }

    /** A schedule file; its SHA-256 is that of the file's bytes. */
    public static Perturbations load(Path file,int ox,int oy,Team own) throws IOException {
        byte[] bytes=Files.readAllBytes(file);
        return new Perturbations(new String(bytes,StandardCharsets.UTF_8),bytes,ox,oy,own);
    }

    /** Inline schedule text; its SHA-256 is that of the UTF-8 text. */
    public static Perturbations parse(String text,int ox,int oy,Team own){
        return new Perturbations(text,text.getBytes(StandardCharsets.UTF_8),ox,oy,own);
    }

    public int rows(){ return rows.size(); }
    public int applied(){ return applied; }
    public int skipped(){ return skipped; }

    /** Applies every row that is due ({@code seconds >= at}) and not yet done, in file order. */
    public void apply(double seconds,int frame){
        for (Row r:rows) {
            if (r.done || seconds<r.at-1e-4) continue;   // float clocks: 120 frames of 1/60 sum to 1.9999998
            r.done=true; r.frame=frame;
            String why;
            try { why=run(r); }
            catch (RuntimeException e) { why="skip:error "+e.getClass().getSimpleName()+": "+e.getMessage(); }
            if (why.startsWith("skip:")) { r.status="skipped"; r.detail=why.substring(5); skipped++; }
            else { r.status="applied"; r.detail=why; applied++; }
        }
    }

    /** Rows never due are skipped as not reached. */
    public void finish(double seconds){
        for (Row r:rows) if (!r.done) {
            r.done=true; r.status="skipped"; r.detail=String.format(Locale.ROOT,"not reached (run ended at %.3f s)",seconds); skipped++;
        }
    }

    public List<String> receipt(){
        List<String> out=new ArrayList<>(); out.add("id\tat\tframe\tkind\tstatus\tdetail");
        for (Row r:rows) out.add(String.join("\t",r.id,num(r.at),String.valueOf(r.frame),r.kind,
            r.status==null ? "pending" : r.status,clean(r.detail==null ? "" : r.detail)));
        return out;
    }

    public void write(Path file) throws IOException { Files.write(file,receipt()); }

    /** Receipt rows as maps (JSON consumers). */
    public List<Map<String,Object>> receiptMaps(){
        List<Map<String,Object>> out=new ArrayList<>();
        for (Row r:rows) {
            Map<String,Object> m=new LinkedHashMap<>();
            m.put("id",r.id); m.put("at",r.at); m.put("frame",r.frame); m.put("kind",r.kind);
            m.put("status",r.status==null ? "pending" : r.status); m.put("detail",r.detail==null ? "" : r.detail);
            out.add(m);
        }
        return out;
    }

    // ---------------------------------------------------------------- rows

    void validate(Row r,int n){
        try {
            switch (r.kind) {
                case "unit-kill" -> selector(r.target);
                case "unit-move" -> { selector(r.target); need(r,1); xy(r.a[0]); }
                case "unit-spawn" -> { need(r,2); unitType(r.target); team(r.a[0]); xy(r.a[1]); if (r.a.length>2) Integer.parseInt(r.a[2]); }
                case "unit-control" -> { selector(r.target); need(r,1); if (!r.a[0].equals("ai") && !r.a[0].equals("reset")) throw new IllegalArgumentException("ai or reset"); }
                case "unit-damage" -> { selector(r.target); need(r,1); Double.parseDouble(r.a[0]); }
                case "block-remove","block-disable","processor-reset" -> xy(r.target);
                case "block-place" -> { block(r.target); need(r,3); xy(r.a[0]); Integer.parseInt(r.a[1]); team(r.a[2]); }
                case "block-damage" -> { xy(r.target); need(r,1); Double.parseDouble(r.a[0]); }
                case "items-set" -> { xy(r.target); need(r,2); item(r.a[0]); Integer.parseInt(r.a[1]); }
                case "link-cut" -> { xy(r.target); need(r,1); }
                default -> throw new IllegalArgumentException("unknown kind");
            }
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("perturb line "+n+" ("+r.id+" "+r.kind+"): "+e.getMessage(),e);
        }
    }

    String run(Row r){
        return switch (r.kind) {
            case "unit-kill" -> units(r,u -> { u.kill(); return "killed"; });
            case "unit-move" -> { int[] p=xy(r.a[0]); yield units(r,u -> { u.setProp(LAccess.x,p[0]); u.setProp(LAccess.y,p[1]); return "moved to "+p[0]+","+p[1]; }); }
            case "unit-damage" -> { double f=Double.parseDouble(r.a[0]); yield units(r,u -> {
                double before=u.health; u.setProp(LAccess.health,u.health-f*u.maxHealth);
                return String.format(Locale.ROOT,"health %.0f->%.0f",before,(double)Math.max(0,u.health)); }); }
            case "unit-control" -> units(r,u -> {
                String from=controller(u.controller());
                if (r.a[0].equals("ai")) u.controller(u.type.aiController.get()); else u.resetController();
                return from+"->"+controller(u.controller()); });
            case "unit-spawn" -> spawn(r);
            case "block-remove" -> remove(r);
            case "block-place" -> place(r);
            case "block-disable" -> { Building b=build(r.target); if (b==null) yield "skip:no building at "+r.target;
                boolean was=b.enabled; b.enabled=false; b.lastDisabler=null; yield desc(b)+" enabled "+was+"->false"; }
            case "block-damage" -> { Building b=build(r.target); if (b==null) yield "skip:no building at "+r.target;
                double f=Double.parseDouble(r.a[0]), before=b.health; b.setProp(LAccess.health,b.health-f*b.maxHealth);
                yield String.format(Locale.ROOT,"%s health %.0f->%.0f%s",desc(b),before,(double)Math.max(0,b.health),b.isValid() ? "" : " destroyed"); }
            case "items-set" -> { Building b=build(r.target); if (b==null) yield "skip:no building at "+r.target;
                if (b.items==null || !b.block.hasItems) yield "skip:"+desc(b)+" holds no items";
                Item item=item(r.a[0]); int n=Integer.parseInt(r.a[1]), before=b.items.get(item); b.items.set(item,n);
                yield desc(b)+" "+item.name+" "+before+"->"+n; }
            case "link-cut" -> linkCut(r);
            case "processor-reset" -> { Building b=build(r.target);
                if (!(b instanceof LogicBuild lb)) yield "skip:no processor at "+r.target+(b==null ? "" : " ("+b.block.name+")");
                lb.updateCode(lb.code); yield desc(b)+" code reloaded, variables cleared"; }
            default -> "skip:unknown kind";
        };
    }

    interface UnitAction { String act(Unit u); }

    String units(Row r,UnitAction action){
        List<Unit> found=select(r.target);
        if (found.isEmpty()) return "skip:no unit matches "+r.target;
        List<String> parts=new ArrayList<>();
        for (Unit u:found) parts.add(unitDesc(u)+" "+action.act(u));
        return String.join("; ",parts);
    }

    String spawn(Row r){
        UnitType type=unitType(r.target); Team t=team(r.a[0]); int[] p=xy(r.a[1]); int count=r.a.length>2 ? Integer.parseInt(r.a[2]) : 1;
        if (Vars.world.tile(p[0],p[1])==null) return "skip:tile "+p[0]+","+p[1]+" outside the world";
        List<String> ids=new ArrayList<>();
        for (int k=0;k<count;k++) ids.add(String.valueOf(type.spawn(t,p[0]*Vars.tilesize,p[1]*Vars.tilesize).id));
        return count+" "+type.name+" "+t.name+" at "+p[0]+","+p[1]+" ids "+String.join(",",ids);
    }

    String remove(Row r){
        int[] p=xy(r.target); Tile tile=Vars.world.tile(p[0],p[1]);
        if (tile==null) return "skip:tile "+p[0]+","+p[1]+" outside the world";
        if (tile.build!=null) { String d=desc(tile.build); tile.build.tile.setAir(); return "removed "+d; }
        if (tile.block()!=Blocks.air) { String d=tile.block().name+"/static"; tile.setAir(); return "removed "+d; }
        return "skip:no block at "+p[0]+","+p[1];
    }

    String place(Row r){
        Block block=block(r.target); int[] p=xy(r.a[0]); int rot=Integer.parseInt(r.a[1]); Team t=team(r.a[2]);
        int lo=-(block.size-1)/2;
        for (int dx=0;dx<block.size;dx++) for (int dy=0;dy<block.size;dy++) {
            Tile tile=Vars.world.tile(p[0]+lo+dx,p[1]+lo+dy);
            if (tile==null) return "skip:footprint leaves the world at "+(p[0]+lo+dx)+","+(p[1]+lo+dy);
            if (tile.build!=null) return "skip:occupied by "+desc(tile.build);
            if (tile.block()!=Blocks.air) return "skip:occupied by "+tile.block().name+"/static";
        }
        Tile tile=Vars.world.tile(p[0],p[1]);
        tile.setBlock(block,t,rot);
        return "placed "+(tile.build==null ? block.name : desc(tile.build));
    }

    String linkCut(Row r){
        Building b=build(r.target);
        if (!(b instanceof LogicBuild lb)) return "skip:no processor at "+r.target+(b==null ? "" : " ("+b.block.name+")");
        String name=r.a[0];
        LogicLink link=null; for (LogicLink l:lb.links) if (l.name.equals(name)) link=l;
        if (link==null) return "skip:"+desc(b)+" has no link "+name;
        Building target=Vars.world.build(link.x,link.y);
        if (!link.valid || target==null || !lb.validLink(target)) return "skip:link "+name+" of "+desc(b)+" is not valid";
        int before=lb.links.size;
        lb.configured(null,Integer.valueOf(target.pos()));    // LogicBlock's Integer handler: an existing link is removed
        return desc(b)+" unlinked "+name+" ("+desc(target)+") links "+before+"->"+lb.links.size;
    }

    // ---------------------------------------------------------------- selectors

    List<Unit> select(String sel){
        Map<String,String> q=selector(sel);
        Team t=q.containsKey("team") ? team(q.get("team")) : null;
        UnitType type=q.containsKey("type") ? unitType(q.get("type")) : null;
        String bound=q.get("bound");
        Building ctrl=bound==null || bound.equals("any") || bound.equals("none") ? null : build(bound);
        if (bound!=null && !bound.equals("any") && !bound.equals("none") && ctrl==null) return List.of();
        List<Unit> out=new ArrayList<>();
        for (Unit u:Groups.unit) {
            if (!u.isValid()) continue;
            if (t!=null && u.team!=t) continue;
            if (type!=null && u.type!=type) continue;
            if (q.containsKey("flag") && u.flag!=Double.parseDouble(q.get("flag"))) continue;
            if (bound!=null) {
                Building c=u.controller() instanceof LogicAI ai ? ai.controller : null;
                if (bound.equals("any") ? c==null : bound.equals("none") ? c!=null : c!=ctrl) continue;
            }
            out.add(u);
        }
        out.sort(Comparator.comparingInt(u -> u.id));
        if (q.containsKey("index")) {
            int k=Integer.parseInt(q.get("index"));
            return k>=0 && k<out.size() ? List.of(out.get(k)) : List.of();
        }
        return out;
    }

    static final Set<String> SELECTOR_KEYS=Set.of("team","type","bound","flag","index");

    static Map<String,String> selector(String sel){
        Map<String,String> q=new LinkedHashMap<>();
        if (sel.equals("*") || sel.equals("all")) return q;
        for (String part:sel.trim().split("\\s+")) {
            int e=part.indexOf('=');
            if (e<=0 || !SELECTOR_KEYS.contains(part.substring(0,e))) throw new IllegalArgumentException("selector term "+part+" (team= type= bound= flag= index=, or *)");
            q.put(part.substring(0,e),part.substring(e+1));
        }
        return q;
    }

    // ---------------------------------------------------------------- lookups

    void need(Row r,int n){ if (r.a.length<n) throw new IllegalArgumentException("needs "+n+" args, got '"+r.args+"'"); }

    int[] xy(String s){
        String[] q=s.split(",");
        if (q.length!=2) throw new IllegalArgumentException("x,y expected: "+s);
        return new int[]{ox+Integer.parseInt(q[0].trim()),oy+Integer.parseInt(q[1].trim())};
    }

    Building build(String s){ int[] p=xy(s); return Vars.world.build(p[0],p[1]); }

    Team team(String s){
        if (s.equals("own")) return own;
        if (s.matches("\\d+")) return Team.get(Integer.parseInt(s));
        for (Team t:Team.all) if (t!=null && t.name.equals(s)) return t;
        throw new IllegalArgumentException("unknown team "+s);
    }

    static UnitType unitType(String s){
        UnitType t=Vars.content.unit(s.startsWith("@") ? s.substring(1) : s);
        if (t==null) throw new IllegalArgumentException("unknown unit type "+s);
        return t;
    }

    static Block block(String s){
        Block b=Vars.content.block(s.startsWith("@") ? s.substring(1) : s);
        if (b==null) throw new IllegalArgumentException("unknown block "+s);
        return b;
    }

    static Item item(String s){
        Item i=Vars.content.item(s.startsWith("@") ? s.substring(1) : s);
        if (i==null) throw new IllegalArgumentException("unknown item "+s);
        return i;
    }

    String desc(Building b){ return b.block.name+"/"+b.team.name+"@"+(b.tileX()-ox)+","+(b.tileY()-oy); }

    String unitDesc(Unit u){
        return String.format(Locale.ROOT,"unit %d %s/%s@%.1f,%.1f",u.id,u.type.name,u.team.name,u.x/Vars.tilesize-ox,u.y/Vars.tilesize-oy);
    }

    static String controller(Object c){
        if (c instanceof LogicAI ai) return "LogicAI"+(ai.controller==null ? "" : "("+ai.controller.tileX()+","+ai.controller.tileY()+")");
        return c==null ? "null" : c.getClass().getSimpleName();
    }

    static String num(double v){ return v==Math.rint(v) ? String.valueOf((long)v) : String.valueOf(v); }
    static String clean(String s){ return s.replace('\t',' ').replace('\n',' '); }

    static String sha(byte[] bytes){
        try {
            var d=MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder s=new StringBuilder(); for (byte x:d) s.append(String.format("%02x",x)); return s.toString();
        } catch (Exception e) { throw new IllegalStateException(e); }
    }
}
