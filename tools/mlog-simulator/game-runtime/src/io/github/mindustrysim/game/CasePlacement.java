package io.github.mindustrysim.game;

import arc.math.geom.*;
import arc.util.serialization.JsonValue;
import mindustry.Vars;
import mindustry.game.*;
import mindustry.gen.Building;
import java.util.*;

/** Only calls native placement/config handlers; terrain and fixture policies belong to callers. */
public final class CasePlacement {
    public record Placed(Map<String,Building> buildings, IdentityHashMap<Building,String> ids) { }
    public static Schematic rotate(Schematic source, int rotation) { return Schematics.rotate(source,Math.floorMod(rotation,4)); }
    public static Vec2 point(int width, int height, int rotation, int originX, int originY, float x, float y) {
        for (int i=0;i<Math.floorMod(rotation,4);i++) {
            float oldX=x; x=width/2-(y-height/2); y=height/2+(oldX-width/2);
            int swap=width; width=height; height=swap;
        }
        return new Vec2(x+originX,y+originY);
    }
    public static List<Building> place(Schematic schematic, int originX, int originY, Team team) {
        Schematics.place(schematic,originX+schematic.width/2,originY+schematic.height/2,team);
        List<Building> result=new ArrayList<>();
        for (var tile:schematic.tiles) {
            Building building=Vars.world.build(originX+tile.x,originY+tile.y);
            if (building==null || building.block!=tile.block) throw new AssertionError("Placement mismatch "+tile.block+" "+tile.x+","+tile.y);
            result.add(building);
        }
        return result;
    }
    public static Placed blueprint(List<JsonValue> tiles, int originX, int originY, Team team, boolean savedPowerLinks) {
        Map<String,Building> buildings=new LinkedHashMap<>(); IdentityHashMap<Building,String> ids=new IdentityHashMap<>();
        for (JsonValue tile:tiles) {
            var block=Vars.content.block(tile.getString("block"));
            if (block==null) throw new IllegalArgumentException("Unknown block "+tile.getString("block"));
            int x=originX+tile.getInt("x"),y=originY+tile.getInt("y");
            Vars.world.tile(x,y).setBlock(block,team,tile.getInt("rotation",0));
            Building building=Vars.world.build(x,y);
            if (building==null || building.block!=block || building.tileX()!=x || building.tileY()!=y) throw new IllegalStateException("Placement failed "+tile.getString("id"));
            buildings.put(tile.getString("id"),building); ids.put(building,tile.getString("id"));
        }
        for (JsonValue tile:tiles) configure(buildings.get(tile.getString("id")),tile.get("config"),savedPowerLinks);
        return new Placed(buildings,ids);
    }
    private static void configure(Building building, JsonValue config, boolean savedPowerLinks) {
        if (config==null) return;
        switch (config.getString("kind","null")) {
            case "point" -> { var p=config.get("value"); building.configureAny(new Point2(p.getInt("x"),p.getInt("y"))); }
            case "point-array" -> {
                if (!savedPowerLinks) return;
                var values=config.get("value"); Point2[] points=new Point2[values.size];
                for (int i=0;i<points.length;i++) { var p=values.get(i); points[i]=new Point2(p.getInt("x"),p.getInt("y")); }
                building.configureAny(points);
            }
            case "content" -> {
                String name=config.getString("contentName"); Object content;
                if ("liquid".equals(config.getString("contentType",""))) content=Vars.content.liquid(name);
                else { content=Vars.content.item(name); if (content==null) content=Vars.content.liquid(name); }
                if (content==null) throw new IllegalArgumentException("Unknown item/liquid "+name);
                building.configureAny(content);
            }
            case "logic" -> building.configureAny(logic(config));
        }
    }
    /** A processor config {kind: logic, code, links: [{name, x, y}] (x, y relative to the processor)} as the
     *  compressed bytes a schematic carries (LogicBlock.compress), so the case's processor runs that program. */
    static byte[] logic(JsonValue config) {
        var links=new arc.struct.Seq<mindustry.world.blocks.logic.LogicBlock.LogicLink>();
        JsonValue list=config.get("links");
        if (list!=null) for (JsonValue l:list) links.add(new mindustry.world.blocks.logic.LogicBlock.LogicLink(l.getInt("x"),l.getInt("y"),l.getString("name"),true));
        return mindustry.world.blocks.logic.LogicBlock.compress(config.getString("code",""),links);
    }
    private CasePlacement() { }
}
