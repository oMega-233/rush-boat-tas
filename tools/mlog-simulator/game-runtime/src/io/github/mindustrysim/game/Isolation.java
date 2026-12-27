package io.github.mindustrysim.game;

import mindustry.Vars;
import mindustry.gen.Building;
import java.util.*;

/** Structural copy isolation, including non-updating storages and fixture buildings. */
public final class Isolation {
    public record Report(int crossCopyProximity, int crossCopyPowerLinks, int crossCopyPowerGraphs, int unownedBuildings) {
        public boolean isolated() { return crossCopyProximity==0 && crossCopyPowerLinks==0 && crossCopyPowerGraphs==0 && unownedBuildings==0; }
        public void requireIsolated() { if (!isolated()) throw new IllegalStateException("Shared-world isolation failed: " + this); }
        public Map<String,Object> receipt() { return RuntimeJson.map("crossCopyProximity",crossCopyProximity,"crossCopyPowerLinks",crossCopyPowerLinks,"crossCopyPowerGraphs",crossCopyPowerGraphs,"unownedBuildings",unownedBuildings); }
    }
    public static Report check(List<? extends Collection<Building>> copies) {
        IdentityHashMap<Building,Integer> owner=new IdentityHashMap<>();
        for (int i=0;i<copies.size();i++) for (Building building:copies.get(i)) {
            Integer previous=owner.put(building,i);
            if (previous!=null && previous!=i) throw new IllegalStateException("Building belongs to two cases");
        }
        int proximity=0,power=0,graphs=0,unowned=0;
        IdentityHashMap<Object,Integer> graphOwner=new IdentityHashMap<>();
        for (var tile:Vars.world.tiles) {
            Building building=tile.build;
            if (building==null || building.tile!=tile) continue;
            Integer copy=owner.get(building);
            if (copy==null) { unowned++; continue; }
            for (Building neighbor:building.proximity) if (!copy.equals(owner.get(neighbor))) proximity++;
            if (building.power!=null) {
                for (int i=0;i<building.power.links.size;i++) {
                    Building other=Vars.world.build(building.power.links.get(i));
                    if (other!=null && !copy.equals(owner.get(other))) power++;
                }
                Integer previous=graphOwner.putIfAbsent(building.power.graph,copy);
                if (previous!=null && !copy.equals(previous)) graphs++;
            }
        }
        return new Report(proximity,power,graphs,unowned);
    }
    private Isolation() { }
}
