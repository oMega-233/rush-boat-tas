package worldobserver;

import arc.files.Fi;
import arc.math.geom.Point2;
import arc.struct.Seq;
import arc.struct.StringMap;
import arc.util.serialization.Jval;
import io.github.mindustrysim.game.OfficialBoot;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.entities.units.BuildPlan;
import mindustry.game.Schematic;
import mindustry.game.Schematics;
import mindustry.io.SaveIO;
import mindustry.type.Item;
import mindustry.world.Block;

/**
 * Route as editable text. dump ROUTE.json TABLE, pack TABLE ROUTE.json, both after DATA_DIR SAVE.
 * A wait line is "@ id wait - - ticks" and has no block rows.
 * A step line is "@ id action approachX approachY [mine]". Each block line below it is
 * "block x y rotation [item|x,y|x,y;x,y..]" with absolute link targets.
 */
public final class RouteTable {
    public static void main(String[] args) throws Exception {
        OfficialBoot.initialize(args[0]);
        Vars.schematics = new Schematics();
        SaveIO.load(new Fi(args[1]));
        if(args[2].equals("dump")) dump(args[3], args[4]);
        else for(int i = 3; i + 1 < args.length; i += 2) pack(args[i], args[i + 1]);
    }

    private static void dump(String route, String table) throws Exception {
        String source = Files.readString(Path.of(route));
        var raw = Jval.read(source).asArray();
        var steps = ControlStep.parse(source);
        try(var out = new PrintWriter(table)){
            for(int i = 0; i < steps.size(); i++){
                var step = steps.get(i);
                var entry = raw.get(i);
                if(step.action.equals("wait")){
                    out.printf("@ %s wait - - %d%n", step.id, step.ticks);
                    continue;
                }
                out.printf("@ %s %s %s %s %s%n", step.id, step.action, step.approach ? num(step.approachX) : "-",
                    step.approach ? num(step.approachY) : "-", entry.getString("mine_while_waiting", "-"));
                if(step.action.equals("rally")){
                    out.printf("rally %d %d 0 %s,%s%n", (int)step.x, (int)step.y,
                        num(step.rallyTarget.x / 8), num(step.rallyTarget.y / 8));
                    continue;
                }
                for(var plan : step.plans()){
                    String config = "";
                    if(plan.config instanceof Item item) config = item.name;
                    else if(plan.config instanceof Point2 p) config = (plan.x + p.x) + "," + (plan.y + p.y);
                    else if(plan.config instanceof Point2[] links){
                        var parts = new ArrayList<String>();
                        for(var p : links) parts.add((plan.x + p.x) + "," + (plan.y + p.y));
                        config = String.join(";", parts) + (parts.size() == 1 ? ";" : "");
                    }else if(plan.config instanceof Integer n) config = "=" + n; // unit factory plan
                    else if(plan.config != null) throw new IllegalArgumentException("config " + plan.config);
                    out.printf("%s %d %d %d %s%n", plan.block.name, plan.x, plan.y, plan.rotation, config);
                }
            }
        }
    }

    private static String num(float value){
        return value == (int)value ? "" + (int)value : "" + value;
    }

    static void pack(String table, String route) throws Exception {
        var result = Jval.newArray();
        String[] head = null;
        var body = new ArrayList<String[]>();
        for(String line : Files.readAllLines(Path.of(table))){
            line = line.split("#", 2)[0].trim();
            if(line.isEmpty()) continue;
            if(line.startsWith("@")){
                if(head != null) result.add(step(head, body));
                head = line.split("\\s+");
                body.clear();
            }else body.add(line.split("\\s+"));
        }
        result.add(step(head, body));
        Files.writeString(Path.of(route), result.toString(Jval.Jformat.plain));
    }

    private static Jval step(String[] head, ArrayList<String[]> body) throws Exception {
        var step = Jval.newObject().put("id", head[1]).put("action", head[2]).put("timeout_ticks", 72000);
        if(!head[3].equals("-")) step.put("approach", Jval.newObject().put("x", Float.parseFloat(head[3])).put("y", Float.parseFloat(head[4])));
        switch(head[2]){
            case "wait" -> {
                if(head.length != 6 || !head[3].equals("-") || !head[4].equals("-") || !body.isEmpty())
                    throw new IllegalArgumentException("Expected @ id wait - - ticks without block rows");
                int ticks = Integer.parseInt(head[5]);
                if(ticks < 0 || ticks > 216000) throw new IllegalArgumentException("Invalid wait duration");
                step.put("ticks", ticks);
            }
            case "rally" -> {
                String[] target = body.get(0)[4].split(",");
                step.put("x", Integer.parseInt(body.get(0)[1])).put("y", Integer.parseInt(body.get(0)[2]));
                step.put("target", Jval.newObject().put("x", Float.parseFloat(target[0])).put("y", Float.parseFloat(target[1])));
            }
            case "clear" -> {
                var sites = Jval.newArray();
                for(var row : body) sites.add(Jval.newArray().add(Integer.parseInt(row[1])).add(Integer.parseInt(row[2])).add(row[0]));
                step.put("sites", sites);
            }
            case "place", "build" -> {
                step.put("wait_for_resources", false);
                if(head.length > 5 && !head[5].equals("-")) step.put("mine_while_waiting", head[5]);
                if(head[2].equals("place")){
                    var row = body.get(0);
                    step.put("block", row[0]).put("x", Integer.parseInt(row[1])).put("y", Integer.parseInt(row[2])).put("rotation", Integer.parseInt(row[3]));
                }else schematic(step, body);
            }
            default -> throw new IllegalArgumentException("Unsupported action " + head[2]);
        }
        return step;
    }

    private static void schematic(Jval step, ArrayList<String[]> body) throws Exception {
        int x0 = Integer.MAX_VALUE, y0 = x0, x1 = 0, y1 = 0;
        for(var row : body){
            Block block = Vars.content.block(row[0]);
            if(block == null || block == Blocks.air) throw new IllegalArgumentException("Unknown block " + row[0]);
            int x = Integer.parseInt(row[1]), y = Integer.parseInt(row[2]), low = (block.size - 1) / 2, high = block.size / 2;
            x0 = Math.min(x0, x - low); y0 = Math.min(y0, y - low);
            x1 = Math.max(x1, x + high); y1 = Math.max(y1, y + high);
        }
        var tiles = new Seq<Schematic.Stile>();
        for(var row : body){
            Block block = Vars.content.block(row[0]);
            int x = Integer.parseInt(row[1]), y = Integer.parseInt(row[2]);
            Object config = null;
            if(row.length > 4){
                String[] links = row[4].split(";");
                if(row[4].startsWith("=")) config = Integer.parseInt(row[4].substring(1));
                else if(!row[4].contains(",")) config = Vars.content.item(row[4]);
                else if(!row[4].contains(";")) config = point(links[0], x, y);
                else{
                    var points = new Point2[links.length];
                    for(int i = 0; i < links.length; i++) points[i] = point(links[i], x, y);
                    config = points;
                }
            }
            tiles.add(new Schematic.Stile(block, x - x0, y - y0, config, Byte.parseByte(row.length > 3 ? row[3] : "0")));
        }
        int width = x1 - x0 + 1, height = y1 - y0 + 1;
        var schematic = new Schematic(tiles, StringMap.of("name", step.getString("id")), width, height);
        // toPlans centers the schematic at size / 2.
        step.put("x", x0 + width / 2).put("y", y0 + height / 2).put("schematic", Vars.schematics.writeBase64(schematic));
    }

    private static Point2 point(String text, int x, int y){
        String[] parts = text.split(",");
        return new Point2(Integer.parseInt(parts[0]) - x, Integer.parseInt(parts[1]) - y);
    }
}
