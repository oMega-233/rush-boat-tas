package io.github.mindustrysim.game;

import arc.math.*;
import arc.math.geom.Rect;
import mindustry.entities.EntityGroup;
import mindustry.gen.*;

/** One tile world and clock; native entity iteration and RNG stay instance-local. */
final class NativeEntityPartition {
    private final EntityGroup<Entityc> all=Groups.all;
    private final EntityGroup<Building> build=Groups.build;
    private final EntityGroup<Bullet> bullet=Groups.bullet;
    private final EntityGroup<Drawc> draw=Groups.draw;
    private final EntityGroup<EffectState> effect=Groups.effect;
    private final EntityGroup<Player> player=Groups.player;
    private final EntityGroup<PowerGraphUpdaterc> powerGraph=Groups.powerGraph;
    private final EntityGroup<Syncc> sync=Groups.sync;
    private final EntityGroup<Unit> unit=Groups.unit;
    private final EntityGroup<WeatherState> weather=Groups.weather;
    private final Rand random;

    private NativeEntityPartition(long seed){random=new Rand(seed);}

    static NativeEntityPartition create(long seed,Rect bounds){
        Groups.init();Groups.resize(bounds.x,bounds.y,bounds.width,bounds.height);
        var result=new NativeEntityPartition(seed);result.activate();return result;
    }

    void activate(){
        Groups.all=all;Groups.build=build;Groups.bullet=bullet;Groups.draw=draw;
        Groups.effect=effect;Groups.player=player;Groups.powerGraph=powerGraph;
        Groups.sync=sync;Groups.unit=unit;Groups.weather=weather;
        Mathf.rand=random;
    }
}
