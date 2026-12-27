package io.github.mindustrysim.game;

import arc.math.Rand;
import arc.math.geom.Rect;
import arc.struct.Seq;
import mindustry.async.PhysicsProcess;
import mindustry.gen.Unit;
import java.lang.reflect.Field;
import java.util.*;
import java.util.concurrent.Future;

/** Routes native physics additions; each instance retains all four native layers. */
final class NativePhysicsPartition extends PhysicsProcess {
    private record Shard(PhysicsProcess process,boolean enabled){}
    private final Map<Integer,Shard> shards=new HashMap<>();
    private final Field worlds,random,futures;

    NativePhysicsPartition() throws Exception {
        worlds=PhysicsProcess.class.getDeclaredField("physics");worlds.setAccessible(true);
        random=PhysicsWorld.class.getDeclaredField("rand");random.setAccessible(true);
        futures=PhysicsProcess.class.getDeclaredField("futures");futures.setAccessible(true);
    }

    void attach(int team,Rect bounds,long seed,boolean collide) throws Exception {
        PhysicsProcess process=new PhysicsProcess();process.init();
        PhysicsWorld[] local=new PhysicsWorld[layers];
        for(int i=0;i<layers;i++){
            local[i]=new PhysicsWorld(bounds);((Rand)random.get(local[i])).setSeed(seed+i);
        }
        worlds.set(process,local);
        shards.put(team,new Shard(process,collide));
    }

    @Override public void add(Unit unit){
        Shard shard=shards.get(unit.team.id);
        if(shard!=null)shard.process.add(unit);
    }

    void begin(int team){
        Shard shard=shards.get(team);if(shard.enabled)shard.process.begin();
    }

    void finish() throws Exception {
        for(Shard shard:shards.values())for(Object task:(Seq<?>)futures.get(shard.process))((Future<?>)task).get();
    }
}
