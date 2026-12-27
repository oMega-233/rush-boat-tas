package worldobserver;

import arc.math.geom.Vec2;
import arc.struct.IntSeq;
import arc.struct.IntSet;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import mindustry.Vars;
import mindustry.ai.UnitCommand;
import mindustry.ai.UnitStance;
import mindustry.ai.types.CommandAI;
import mindustry.content.UnitTypes;
import mindustry.gen.Building;
import mindustry.gen.Call;
import mindustry.gen.Groups;
import mindustry.gen.Player;
import mindustry.type.Item;
import mindustry.world.blocks.ConstructBlock.ConstructBuild;
import mindustry.world.blocks.production.Drill;
import mindustry.world.blocks.production.GenericCrafter;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;

/**
 * Choose one batch of ordinary player withdrawals for a single deposit.
 * The caller owns the deposit clock shared with air, boost, compressor and dock loads.
 * A source rectangle selects drills and factories making the requested item.
 * The optional last column allows selecting a core for a reachable pickup.
 */
final class Haul {
    record Rule(int first, int stop, Item item, int[] from, int[] to,
                int trigger, int minimum, double weight, int reserve, CoreBuild via){}
    record Trip(Item item, Building dest, List<Building> sources, int count, CoreBuild via, double score){
        int collect(Player player){
            var unit = player.unit();
            if(!reachable(player, null, dest) || !dest.allowDeposit() || dest.acceptStack(item, count, unit) < count)
                throw new IllegalStateException("Cannot deliver after selecting the core");
            sources.sort(Comparator.comparingInt((Building b) -> -b.items.get(item)).thenComparingInt(Building::pos));
            int pickups = 0;
            for(var b : sources){
                if(unit.stack.amount == count) break;
                if(!reachable(player, null, b) || !b.canWithdraw()) throw new IllegalStateException("Unreachable source");
                int amount = Math.min(Math.min(count - unit.stack.amount, b.items.get(item)), unit.maxAccepted(item));
                if(amount <= 0) continue;
                Call.requestItem(player, b, item, amount);
                pickups++;
            }
            if(unit.stack.amount != count || unit.item() != item) throw new IllegalStateException("Incomplete withdrawal");
            return pickups;
        }
    }

    private final List<Rule> rules = new ArrayList<>();
    private final Map<Integer, CoreBuild> jumps = new HashMap<>();
    private final Map<Integer, List<int[]>> idle = new HashMap<>();
    private record Order(UnitCommand command, Vec2 target, boolean hold){}
    private final Map<Integer, Order> orders = new HashMap<>();
    private final IntSet commanded = new IntSet();
    private Order order;

    Haul(Path path, List<ControlStep> steps) throws IOException {
        var ids = steps.stream().map(s -> s.id).toList();
        for(var line : Files.readAllLines(path)){
            var plain = line.split("#", 2)[0].trim();
            if(plain.isEmpty()) continue;
            String[] f = plain.split("\\s+");
            if(f[0].equals("idle")){
                if(f.length != 3) throw new IllegalArgumentException("Bad unloader order: " + line);
                int step = ids.indexOf(f[1]);
                var pos = point(f[2]);
                if(step < 0 || pos.length != 2 || Vars.world.tile(pos[0], pos[1]) == null)
                    throw new IllegalArgumentException("Invalid unloader order: " + line);
                idle.computeIfAbsent(step, ignored -> new ArrayList<>()).add(pos);
                continue;
            }
            if(f[0].equals("poly")){
                if(f.length != 3) throw new IllegalArgumentException("Bad Poly order: " + line);
                int step = ids.indexOf(f[1]);
                Order next = switch(f[2]){
                    case "assist", "hold" -> new Order(UnitCommand.assistCommand, null, f[2].equals("hold"));
                    case "rebuild" -> new Order(UnitCommand.rebuildCommand, null, false);
                    default -> {
                        var p = point(f[2]);
                        if(p.length != 2 || Vars.world.tile(p[0], p[1]) == null)
                            throw new IllegalArgumentException("Invalid Poly target: " + line);
                        yield new Order(UnitCommand.moveCommand, new Vec2(p[0] * Vars.tilesize, p[1] * Vars.tilesize), false);
                    }
                };
                if(step < 0 || orders.put(step, next) != null)
                    throw new IllegalArgumentException("Invalid Poly order: " + line);
                continue;
            }
            if(f.length == 3 && f[0].equals("select")){
                int step = ids.indexOf(f[1]);
                if(step < 0 || jumps.put(step, core(f[2])) != null)
                    throw new IllegalArgumentException("Invalid core selection: " + line);
                continue;
            }
            if(f.length != 9 && f.length != 10) throw new IllegalArgumentException("Bad haul row: " + line);
            int first = f[0].equals("-") ? 0 : ids.indexOf(f[0]);
            int stop = f[1].equals("-") ? ids.size() : ids.indexOf(f[1]);
            var item = Vars.content.item(f[2]);
            var source = point(f[3]);
            var dest = point(f[4]);
            var rule = new Rule(first, stop, item, source, dest, Integer.parseInt(f[5]),
                Integer.parseInt(f[6]), Double.parseDouble(f[7]), Integer.parseInt(f[8]),
                f.length == 10 ? core(f[9]) : null);
            if(first < 0 || first >= stop || item == null || rule.minimum < 1 || rule.reserve < 0 ||
                rule.trigger < 0 || !(rule.weight > 0) || !Double.isFinite(rule.weight) ||
                dest.length == 4 || source.length + dest.length == 0){
                throw new IllegalArgumentException("Invalid haul rule: " + line);
            }
            rules.add(rule);
        }
    }

    List<int[]> idleAt(int step){
        return idle.getOrDefault(step, List.of());
    }

    CoreBuild start(int step){
        return jumps.get(step);
    }

    /** Issue each order once, including to Polys deployed while it is in force. */
    String commandPolys(int step, Player player){
        var next = orders.get(step);
        if(next != null && next != order){
            order = next;
            commanded.clear();
        }
        if(order == null) return null;
        IntSeq group = null;
        for(var unit : Groups.unit){
            if(unit.team != player.team() || unit.type != UnitTypes.poly ||
                !(unit.controller() instanceof CommandAI) || !commanded.add(unit.id)) continue;
            if(group == null) group = new IntSeq();
            group.add(unit.id);
        }
        if(group == null) return null;
        int[] ids = group.toArray();
        // Hold position is available in assist mode. The separate stop stance
        // clears the command queue and does not pin a builder at its work site.
        for(int id : ids){
            if(!order.hold && Groups.unit.getByID(id).command().hasStance(UnitStance.holdPosition))
                Call.setUnitStance(player, new int[]{id}, UnitStance.holdPosition, false);
        }
        if(order.target != null){
            Call.commandUnits(player, ids, null, null, order.target.cpy(), false, true);
        }else{
            Call.setUnitCommand(player, ids, order.command);
            if(order.hold) Call.setUnitStance(player, ids, UnitStance.holdPosition, true);
        }
        for(int id : ids){
            var unit = Groups.unit.getByID(id);
            if(unit.command().currentCommand() != order.command ||
                unit.command().hasStance(UnitStance.holdPosition) != order.hold)
                throw new IllegalStateException("Poly rejected order " + order.command.name);
        }
        return (order.hold ? "hold" : order.command.name) + (order.target == null ? "" : order.target) + "/" + ids.length;
    }

    boolean usesSelection(){
        return !jumps.isEmpty() || rules.stream().anyMatch(r -> r.via != null);
    }

    private static CoreBuild core(String target){
        var pos = point(target);
        if(pos.length != 2 || !(Vars.world.build(pos[0], pos[1]) instanceof CoreBuild core))
            throw new IllegalArgumentException("Not a core: " + target);
        return core;
    }

    private static int[] point(String value){
        if(value.equals("core")) return new int[0];
        int[] v = java.util.Arrays.stream(value.split(",")).mapToInt(Integer::parseInt).toArray();
        if(v.length != 2 && v.length != 4) throw new IllegalArgumentException("Invalid endpoint " + value);
        return v;
    }

    private static Building resolve(int[] pos, CoreBuild core){
        return pos.length == 0 ? core : Vars.world.build(pos[0], pos[1]);
    }

    private static boolean reachable(Player player, CoreBuild via, Building b){
        return b != null && b.team == player.team() && b.interactable(player.team()) &&
            b.items != null && !(b instanceof ConstructBuild) &&
            (via == null ? player.within(b, Vars.itemTransferRange) : via.within(b, Vars.itemTransferRange));
    }

    Trip plan(int step, Player player, boolean canSelect){
        if(player.unit().stack.amount != 0) return null;
        Trip best = null;
        for(var r : rules){
            if(step < r.first || step >= r.stop) continue;
            best = consider(r, player, null, best);
            if(canSelect && r.via != null) best = consider(r, player, r.via, best);
        }
        return best;
    }

    private static Trip consider(Rule r, Player player, CoreBuild via, Trip best){
        var unit = player.unit();
        var core = via == null ? unit.closestCore() : via;
        var dst = resolve(r.to, core);
        if(!reachable(player, via, dst) || !dst.allowDeposit()) return best;
        int stock = dst.items.get(r.item);
        if(stock > r.trigger) return best;
        int space = dst.acceptStack(r.item, unit.maxAccepted(r.item), unit);
        if(space < r.minimum) return best;
        var src = new ArrayList<Building>();
        int total = 0;
        if(r.from.length == 4){
            for(var b : Groups.build){
                // Never withdraw the ingredients a factory needs to continue running.
                if(!(b.block instanceof Drill) && !(b.block instanceof GenericCrafter crafter &&
                    crafter.outputItem != null && crafter.outputItem.item == r.item)) continue;
                if(b.tileX() < r.from[0] || b.tileX() > r.from[2]
                    || b.tileY() < r.from[1] || b.tileY() > r.from[3] || !reachable(player, via, b)
                    || !b.canWithdraw() || b == dst) continue;
                int num = b.items.get(r.item);
                if(num > 0){
                    src.add(b);
                    total += num;
                }
            }
        }else{
            var b = resolve(r.from, core);
            if(!reachable(player, via, b) || !b.canWithdraw() || b == dst) return best;
            src.add(b);
            total = b.items.get(r.item);
        }
        int n = Math.min(total - r.reserve, space);
        if(n < r.minimum) return best;
        // A detour has to beat the best local option to justify a missed build update.
        double score = r.weight * (1 - stock / (r.trigger + 1.)) * (1 + n / (double)space);
        if(via != null) score *= .92;
        return best == null || score > best.score ? new Trip(r.item, dst, src, n, via, score) : best;
    }
}
