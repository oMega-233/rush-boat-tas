package worldobserver;

import arc.Core;
import arc.input.KeyCode;
import arc.math.geom.Vec2;
import arc.struct.Seq;
import arc.util.serialization.Jval;
import mindustry.Vars;
import mindustry.entities.units.BuildPlan;
import mindustry.gen.Unit;
import mindustry.input.Binding;
import mindustry.input.InputHandler;
import mindustry.world.Tile;

import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Executes one script at a time using the local player's normal movement and build queue. */
final class PlayerControl{
    private final Path enableMarker;
    private final Vec2 movement = new Vec2();
    private final Map<String, Map<String, Object>> recent = new LinkedHashMap<>();
    private final Set<BuildPlan> nativeQueue = Collections.newSetFromMap(new IdentityHashMap<>());
    private Run run;
    private boolean enabled;
    private Method flushPlans;

    PlayerControl(Path root){
        enableMarker = root.resolve("control.enabled");
    }

    boolean enabled(){
        return enabled;
    }

    void poll(String worldId){
        enabled = !Vars.headless && Files.isRegularFile(enableMarker);
        if(!enabled) stop("control-disabled");
        else if(active() && !run.worldId.equals(worldId)) stop("world-changed");
        else if(active() && (Vars.player == null || Vars.player.unit() != run.unit || Vars.player.dead())){
            stop("player-unit-changed");
        }
    }

    Map<String, Object> request(String command, String argument, String expectedWorld, String worldId, String token){
        poll(worldId);
        if(command.equals("control-estimate")){
            Unit unit = requirePlayer(expectedWorld, worldId);
            return Collections.singletonMap("estimate", BuildBudget.estimate(unit, ControlStep.parse(argument)).toString(Jval.Jformat.plain));
        }
        if(command.equals("control-run")){
            if(run != null && run.id.equals(token)) return status();
            if(recent.containsKey(token)) return past(token);
            if(!enabled) throw new IllegalStateException("Create control.enabled in the observer export folder to enable desktop control");
            if(active()) throw new IllegalStateException("Control run " + run.id + " is active");
            Unit unit = requirePlayer(expectedWorld, worldId);
            run = new Run(token, worldId, unit, ControlStep.parse(argument), Vars.state.tick);
        }else if(!argument.isEmpty() && (run == null || !run.id.equals(argument))){
            return past(argument);
        }else if(!command.equals("control-status")){
            if(argument.isEmpty()) throw new IllegalArgumentException("A run ID is required");
            if(command.equals("control-cancel")) stop("cancelled");
            else if(active()) setPaused(command.equals("control-pause"));
        }
        return status();
    }

    private static Unit requirePlayer(String expectedWorld, String worldId){
        if(worldId.isEmpty() || !worldId.equals(expectedWorld)) throw new IllegalArgumentException("The requested world is not active");
        if(Vars.player == null || Vars.player.dead()) throw new IllegalStateException("The local player has no unit");
        return Vars.player.unit();
    }

    private Map<String, Object> past(String id){
        Map<String, Object> previous = recent.get(id);
        if(previous == null) throw new IllegalArgumentException("Unknown control run " + id);
        Map<String, Object> result = new LinkedHashMap<>(previous);
        result.put("control_enabled", enabled ? 1 : 0);
        return result;
    }

    void keyboard(){
        if(!active()) return;
        if(Core.input.keyTap(KeyCode.f7) && !Core.scene.hasKeyboard()){
            setPaused(!run.paused);
            Vars.ui.showInfoToast(run.paused ? "TAS paused · F7 to resume" : "TAS resumed", 3f);
        }
        if(Core.input.keyTap(Binding.clearBuilding) || Core.input.keyRelease(Binding.breakBlock) ||
            Core.input.keyRelease(Binding.select)){
            // Control applies the edit after Logic.update, so also check the following game update.
            run.editThrough = Vars.state.updateId + 1;
        }
    }

    private void setPaused(boolean paused){
        run.paused = paused;
        if(paused){
            beginHold(Vars.state.tick);
            stopMining();
            suspendNativeBuild();
        }
    }

    private void suspendNativeBuild(){
        InputHandler input = Vars.control.input;
        if(!run.queued.isEmpty() && input.isBuilding && run.suspendedBuild == null){
            run.suspendedBuild = input;
            input.isBuilding = false;
            run.unit.updateBuilding(false);
        }
    }

    private void resumeNativeBuild(){
        if(run.suspendedBuild != null){
            run.suspendedBuild.isBuilding = true;
            run.suspendedBuild = null;
        }
    }

    void update(){
        if(!active()) return;
        if(Vars.player.dead() || Vars.player.unit() != run.unit){
            stop("player-unit-changed");
            return;
        }
        ControlStep step = run.steps.get(run.index);
        double tick = Vars.state.tick;
        run.lastTick = tick;
        if(Double.isNaN(run.stepTick)) run.stepTick = tick;
        try{
            boolean manual = Core.input.axis(Binding.moveX) != 0 || Core.input.axis(Binding.moveY) != 0 ||
                Core.input.keyDown(Binding.mouseMove);
            inspectQueue(run.paused || manual || Vars.state.updateId <= run.editThrough);
            if(run.paused || manual){
                run.override = run.paused ? "paused" : "manual";
                beginHold(tick);
                stopMining();
                if(!run.paused) suspendNativeBuild();
                return;
            }
            if(!Double.isNaN(run.holdTick)){
                if(!step.action.equals("move") && !(step.approach && run.buildSubmitted) &&
                    !moveTo(run.waypointX, run.waypointY, run.waypointRadius)){
                    if(Double.isNaN(run.recoveryTick)) run.recoveryTick = tick;
                    if(tick - run.recoveryTick >= step.timeout) finish("failed", "Could not return to the route waypoint");
                    else run.override = "recovering";
                    return;
                }
                endHold(tick);
                resumeNativeBuild();
            }
            if(Double.isNaN(run.actionTick)){
                run.waitingFor = step.unmetCondition(run.unit, run.results);
                if(run.waitingFor == null && step.waitForResources){
                    if(tick >= run.nextStockCheck){
                        BuildBudget budget = BuildBudget.quote(run.unit, eligiblePlans(step.plans()),
                            run.unit.x, run.unit.y, Collections.emptyMap());
                        run.stockShortage = BuildBudget.shortage(run.unit, budget.newSiteMaterials);
                        run.nextStockCheck = tick + 6;
                    }
                    run.waitingFor = run.stockShortage;
                }
                if(run.waitingFor != null){
                    if(tick - run.stepTick - run.waitOverride >= step.guardTimeout) finish("failed", "Condition timed out: " + run.waitingFor);
                    return;
                }
                run.actionTick = tick;
            }
            boolean completed;
            String next = step.next;
            switch(step.action){
                case "move":
                    completed = moveTo(step.x * Vars.tilesize, step.y * Vars.tilesize, step.radius * Vars.tilesize);
                    if(completed){
                        run.waypointX = step.x * Vars.tilesize;
                        run.waypointY = step.y * Vars.tilesize;
                        run.waypointRadius = step.radius * Vars.tilesize;
                    }
                    break;
                case "clear":
                case "build":
                case "place": {
                    completed = build(step);
                    boolean arrived = true;
                    if(step.approach){
                        arrived = moveTo(step.approachX * Vars.tilesize, step.approachY * Vars.tilesize,
                            step.approachRadius * Vars.tilesize);
                        if(arrived){
                            run.waypointX = step.approachX * Vars.tilesize;
                            run.waypointY = step.approachY * Vars.tilesize;
                            run.waypointRadius = step.approachRadius * Vars.tilesize;
                        }
                        completed = completed && arrived;
                    }
                    mineWhileWaiting(step, arrived && !completed && Vars.state.updateId > run.editThrough);
                    break;
                }
                case "wait":
                    completed = tick - run.actionTick - run.actionOverride >= step.ticks;
                    break;
                case "rally":
                    step.commandRally(Vars.player);
                    completed = true;
                    break;
                case "script":
                    Object target = step.program.evaluate(run.unit, run.results);
                    if(target != null) next = RouteProgram.string(target);
                    completed = true;
                    break;
                default:
                    completed = true;
            }
            if(completed){
                int nextIndex = ControlStep.nextIndex(run.steps, run.index, next);
                recordStep(run.skipped > 0 ? "completed-with-removals" : "completed");
                for(int index = run.index + 1; index < nextIndex; index++){
                    String id = run.steps.get(index).id;
                    run.results.put(id, "bypassed");
                    run.trace.add(traceStep(id, "bypassed", tick, tick, 0, 0, 0, 0));
                }
                run.queued.clear();
                run.index = nextIndex;
                run.stepTick = run.actionTick = Double.NaN;
                run.waitOverride = run.actionOverride = 0;
                run.buildSubmitted = false;
                run.miningOverridden = false;
                run.skipped = 0;
                run.nextStockCheck = 0;
                run.stockShortage = null;
                if(run.index == run.steps.size()) finish("completed", "");
            }else if(!step.action.equals("wait") && tick - run.actionTick - run.actionOverride >= step.timeout){
                finish("failed", "Action timed out: " + step.id);
            }
        }catch(Exception error){
            finish("failed", error.getMessage() == null ? error.toString() : error.getMessage());
        }
    }

    private boolean moveTo(float x, float y, float radius){
        movement.set(x, y).sub(run.unit);
        if(movement.len2() <= radius * radius){
            run.unit.approach(Vec2.ZERO);
            return run.unit.vel.isZero(.05f);
        }
        run.unit.movePref(movement.scl(.1f).limit(run.unit.speed()));
        return false;
    }

    private void mineWhileWaiting(ControlStep step, boolean canMine){
        if(step.mineWhileWaiting == null) return;
        Tile selected = run.unit.mineTile();
        if(run.miningTile != null && selected != run.miningTile) run.miningOverridden = true;
        if(!canMine || run.miningOverridden || (selected != null && selected != run.miningTile)){
            stopMining();
            return;
        }
        Tile target = IdleBuildMining.target(run.unit, step.mineWhileWaiting, run.miningTile);
        if(target == null){
            stopMining();
        }else{
            suspendNativeBuild();
            run.miningTile = target;
            run.unit.mineTile(target);
        }
    }

    private void stopMining(){
        if(run.miningTile == null) return;
        if(run.unit.mineTile() == run.miningTile) run.unit.mineTile(null);
        run.miningTile = null;
        resumeNativeBuild();
    }

    private void beginHold(double tick){
        if(Double.isNaN(run.holdTick)) run.holdTick = tick;
        run.recoveryTick = Double.NaN;
    }

    private void endHold(double tick){
        if(Double.isNaN(run.holdTick)) return;
        double duration = Math.max(0, tick - run.holdTick);
        if(Double.isNaN(run.actionTick)) run.waitOverride += duration;
        else run.actionOverride += duration;
        run.holdTick = run.recoveryTick = Double.NaN;
        run.override = "";
    }

    private void inspectQueue(boolean playerEditing){
        if(run.queued.isEmpty()) return;
        nativeQueue.clear();
        run.unit.plans().each(nativeQueue::add);
        for(Iterator<BuildPlan> plans = run.queued.iterator(); plans.hasNext();){
            BuildPlan plan = plans.next();
            if(nativeQueue.contains(plan)) continue;
            if(!BuildBudget.built(run.unit, plan)){
                if(!playerEditing) throw new IllegalStateException("Plan removed before completion at " + plan.x + "," + plan.y);
                run.removed.add(placementKey(plan));
                run.skipped++;
            }
            plans.remove();
        }
    }

    private static String placementKey(BuildPlan plan){
        return plan.block.name + "@" + plan.x + "," + plan.y + ":" + plan.rotation;
    }

    private Seq<BuildPlan> eligiblePlans(Seq<BuildPlan> plans){
        if(!run.removed.isEmpty()) plans.removeAll(plan -> run.removed.contains(placementKey(plan)));
        return plans;
    }

    private boolean build(ControlStep step) throws ReflectiveOperationException{
        Unit unit = run.unit;
        if(!run.buildSubmitted){
            if(!unit.canBuild()) throw new IllegalStateException("The local player's unit cannot build");
            InputHandler input = Vars.control.input;
            Seq<BuildPlan> plans = step.plans();
            int count = plans.size;
            eligiblePlans(plans);
            run.skipped += count - plans.size;
            plans.removeAll(plan -> BuildBudget.built(unit, plan));
            for(BuildPlan plan : plans){
                boolean valid = plan.breaking ? mindustry.world.Build.validBreak(unit.team, plan.x, plan.y) :
                    input.validPlace(plan.x, plan.y, plan.block, plan.rotation, null, true);
                if(!valid ||
                    unit.plans().indexOf(existing -> existing.x == plan.x && existing.y == plan.y) >= 0){
                    throw new IllegalStateException("Cannot queue " + plan.block.name + " at " + plan.x + "," + plan.y);
                }
            }
            if(plans.isEmpty()){
                run.buildSubmitted = true;
                return true;
            }
            // The native paste path copies configs, invokes onNewPlan, and maintains the input quadtree.
            if(flushPlans == null){
                flushPlans = InputHandler.class.getDeclaredMethod("flushPlans", Seq.class);
                flushPlans.setAccessible(true);
            }
            int previousSize = unit.plans().size;
            try{
                if(step.action.equals("clear")){
                    for(BuildPlan plan : plans) input.breakBlock(plan.x, plan.y);
                }else{
                    flushPlans.invoke(input, plans);
                }
            }finally{
                for(int i = previousSize; i < unit.plans().size; i++) run.queued.add(unit.plans().get(i));
            }
            if(run.queued.size() != plans.size) throw new IllegalStateException("Native input skipped one or more plans");
            run.buildSubmitted = true;
            if(!input.isBuilding){
                run.enabledBuilding = input;
                input.isBuilding = true;
            }
            return false;
        }
        return run.queued.isEmpty() || run.queued.stream().allMatch(plan -> BuildBudget.built(unit, plan));
    }

    void stop(String detail){
        if(active()) finish("cancelled", detail);
    }

    private void finish(String state, String detail){
        Unit current = Vars.player == null ? null : Vars.player.unit();
        if(!state.equals("completed")){
            endHold(run.lastTick);
            if(!Double.isNaN(run.stepTick)) recordStep(state);
            for(BuildPlan plan : run.queued){
                run.unit.plans().remove(plan, true);
                if(current != null && current != run.unit) current.plans().remove(plan, true);
            }
        }
        run.queued.clear();
        stopMining();
        resumeNativeBuild();
        if(run.enabledBuilding != null) run.enabledBuilding.isBuilding = false;
        run.state = state;
        run.detail = detail;
        recent.put(run.id, status());
        if(recent.size() > 16) recent.remove(recent.keySet().iterator().next());
    }

    private void recordStep(String result){
        ControlStep step = run.steps.get(run.index);
        boolean acted = !Double.isNaN(run.actionTick);
        run.results.put(step.id, result);
        double waiting = Math.max(0, (acted ? run.actionTick : run.lastTick) - run.stepTick - run.waitOverride);
        double acting = acted ? Math.max(0, run.lastTick - run.actionTick - run.actionOverride) : 0;
        run.trace.add(traceStep(step.id, result, run.stepTick, run.lastTick, waiting, acting,
            run.waitOverride + run.actionOverride, run.skipped));
    }

    private static Jval traceStep(String id, String result, double entered, double ended, double waiting,
                                  double acting, double override, int removed){
        return Jval.newObject().put("id", id).put("result", result).put("entered_tick", entered)
            .put("ended_tick", ended).put("wait_ticks", waiting).put("action_ticks", acting)
            .put("override_ticks", override).put("removed_plans", removed);
    }

    private boolean active(){
        return run != null && run.state.equals("running");
    }

    private Map<String, Object> status(){
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("control_enabled", enabled ? 1 : 0);
        fields.put("control_state", run == null ? "idle" : run.state);
        if(run != null){
            fields.put("run_id", run.id);
            fields.put("run_world_id", run.worldId);
            fields.put("unit_id", run.unit.id);
            fields.put("step", Math.min(run.index + 1, run.steps.size()));
            fields.put("steps", run.steps.size());
            fields.put("action", run.index < run.steps.size() ? run.steps.get(run.index).action : "");
            fields.put("step_id", run.steps.get(Math.min(run.index, run.steps.size() - 1)).id);
            fields.put("step_phase", !active() ? "finished" : run.paused ? "paused" : !run.override.isEmpty() ?
                run.override : Double.isNaN(run.actionTick) ? "waiting" : run.miningTile != null ? "mining" : "acting");
            fields.put("waiting_for", run.waitingFor == null ? "" : run.waitingFor);
            fields.put("start_tick", run.startTick);
            if(!active()) fields.put("end_tick", run.lastTick);
            fields.put("control_detail", run.detail);
            fields.put("step_trace", run.trace.toString(Jval.Jformat.plain));
        }
        return fields;
    }

    private static final class Run{
        final String id, worldId;
        final Unit unit;
        final List<ControlStep> steps;
        final double startTick;
        final List<BuildPlan> queued = new ArrayList<>();
        final Set<String> removed = new HashSet<>();
        final Map<String, String> results = new LinkedHashMap<>();
        final Jval trace = Jval.newArray();
        int index, skipped;
        long editThrough = -1;
        boolean paused, buildSubmitted, miningOverridden;
        float waypointX, waypointY, waypointRadius = Vars.tilesize * .75f;
        double holdTick = Double.NaN, recoveryTick = Double.NaN, waitOverride, actionOverride;
        double stepTick = Double.NaN, actionTick = Double.NaN, nextStockCheck, lastTick;
        String waitingFor, stockShortage, override = "";
        InputHandler enabledBuilding, suspendedBuild;
        Tile miningTile;
        String state = "running", detail = "";

        Run(String id, String worldId, Unit unit, List<ControlStep> steps, double startTick){
            this.id = id;
            this.worldId = worldId;
            this.unit = unit;
            this.waypointX = unit.x;
            this.waypointY = unit.y;
            this.steps = steps;
            this.startTick = startTick;
            this.lastTick = startTick;
        }
    }
}
