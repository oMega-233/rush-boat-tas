package io.github.mindustrysim.game;

import mindustry.gen.Building;
import java.util.Comparator;

/** Apply once, after all case blocks AND fixtures have been placed. */
public enum ProximityOrder {
    NATIVE, STABLE;
    public void apply(Iterable<Building> buildings) {
        if (this == STABLE) for (Building building:buildings)
            building.proximity.sort(Comparator.comparingInt(Building::tileX).thenComparingInt(Building::tileY));
    }
}
