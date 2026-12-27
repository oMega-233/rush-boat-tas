package worldobserver;

import arc.Events;
import arc.ApplicationListener;
import arc.Core;
import mindustry.game.EventType.BlockBuildEndEvent;
import mindustry.game.EventType.BlockDestroyEvent;
import mindustry.game.EventType.ConfigEvent;
import mindustry.game.EventType.PlayerChatEvent;
import mindustry.game.EventType.ResetEvent;
import mindustry.game.EventType.UnitControlEvent;
import mindustry.game.EventType.UnitDestroyEvent;
import mindustry.game.EventType.Trigger;
import mindustry.game.EventType.WorldLoadEvent;
import mindustry.mod.Mod;

/** Registers telemetry and an opt-in local player-control executor. */
public final class WorldObserver extends Mod{
    private Observer observer;

    @Override public void init(){
        observer = new Observer();
        Events.on(ResetEvent.class, event -> endWorld("world-reset"));
        Events.on(WorldLoadEvent.class, event -> endWorld("world-load"));
        flightHooks(observer.flight());
        Events.run(Trigger.update, () -> {
            observer.poll();
            observer.playerControl().keyboard();
            observer.flight().update();
            observer.sample("before-update");
        });
        Events.run(Trigger.beforeGameUpdate, () -> observer.playerControl().update());
        Events.run(Trigger.afterGameUpdate, () -> observer.sample("after-update"));
        Events.run(Trigger.postDraw, () -> observer.sample("after-draw"));
        Core.app.addListener(new ApplicationListener(){
            @Override public void dispose(){
                endWorld("game-exit");
                try{ observer.awaitWrites(); }catch(Exception error){ arc.util.Log.err(error); }
            }
        });
    }

    private void endWorld(String reason){
        observer.playerControl().stop(reason);
        observer.end(reason);
        observer.flight().end(reason);
    }

    /** Flight recorder event rows; read-only listeners that never cancel or alter the event. */
    static void flightHooks(Flight flight){
        Events.on(UnitDestroyEvent.class, event -> observe(flight, () -> flight.unitDestroyed(event.unit)));
        Events.on(BlockDestroyEvent.class, event -> observe(flight, () -> flight.blockEvent(event.tile, "destroyed", null)));
        Events.on(BlockBuildEndEvent.class, event -> observe(flight, () -> flight.blockEvent(event.tile, event.breaking ? "deconstructed" : "built", event.unit)));
        Events.on(PlayerChatEvent.class, event -> observe(flight, () -> flight.chat(event.player, event.message)));
        Events.on(ConfigEvent.class, event -> observe(flight, () -> flight.config(event.tile, event.player, event.value)));
        Events.on(UnitControlEvent.class, event -> observe(flight, () -> flight.unitControl(event.player, event.unit)));
    }

    private static void observe(Flight flight, Runnable event){
        try{ event.run(); }
        catch(RuntimeException error){ flight.fail(error); }
    }
}
