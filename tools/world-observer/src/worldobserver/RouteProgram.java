package worldobserver;

import arc.util.serialization.Jval;
import mindustry.Vars;
import mindustry.gen.Building;
import mindustry.gen.Unit;
import mindustry.type.Item;
import mindustry.world.Block;

import java.util.Map;
import java.util.Objects;

/** Evaluates a bounded expression against current game and route state. */
final class RouteProgram{
    private final Jval expression;

    RouteProgram(Jval expression){
        check(expression, 0);
        this.expression = expression;
    }

    private static void check(Jval node, int depth){
        if(depth > 16) throw new IllegalArgumentException("Script expression nesting exceeds 16");
        if(node.isString() || node.isBoolean() || node.isNull()) return;
        if(node.isNumber() && node.asDouble() == node.asInt()) return;
        if(!node.isArray() || node.asArray().isEmpty() || !node.asArray().first().isString()){
            throw new IllegalArgumentException("Invalid script expression");
        }
        Jval.JsonArray parts = node.asArray();
        String op = parts.first().asString();
        int count = parts.size - 1;
        boolean valid;
        switch(op){
            case "tick": valid = count == 0; break;
            case "not": case "negate": case "core": case "done": case "step_state":
                valid = count == 1; break;
            case "+": case "-": case "*": case "//": case "%": case "==": case "!=":
            case "<": case "<=": case ">": case ">=":
                valid = count == 2; break;
            case "if": valid = count == 3; break;
            case "built": valid = count == 3 || count == 4; break;
            case "and": case "or": valid = count >= 2 && count <= 16; break;
            default: valid = false;
        }
        if(!valid) throw new IllegalArgumentException("Invalid arguments for script operation " + op);
        for(int i = 1; i < parts.size; i++) check(parts.get(i), depth + 1);
    }

    Object evaluate(Unit unit, Map<String, String> results){
        return evaluate(expression, unit, results);
    }

    private static Object evaluate(Jval node, Unit unit, Map<String, String> results){
        if(node.isBoolean()) return node.asBool();
        if(node.isString()) return node.asString();
        if(node.isNumber()) return (long)node.asInt();
        if(node.isNull()) return null;
        Jval.JsonArray parts = node.asArray();
        String op = parts.first().asString();
        if(op.equals("tick")) return (long)Vars.state.tick;
        if(op.equals("and") || op.equals("or")){
            boolean any = op.equals("or");
            for(int i = 1; i < parts.size; i++){
                if(isTrue(evaluate(parts.get(i), unit, results)) == any) return any;
            }
            return !any;
        }
        Object first = evaluate(parts.get(1), unit, results);
        switch(op){
            case "if":
                return evaluate(parts.get(isTrue(first) ? 2 : 3), unit, results);
            case "not": return !isTrue(first);
            case "negate": return Math.negateExact(integer(first));
            case "core":{
                String itemName = string(first);
                Item item = Vars.content.item(itemName);
                if(item == null) throw new IllegalArgumentException("Unknown script item: " + itemName);
                Building core = unit.core();
                return core == null ? 0L : (long)core.items.get(item);
            }
            case "step_state": return results.getOrDefault(string(first), "pending");
            case "done": return "completed".equals(results.get(string(first)));
        }
        Object second = evaluate(parts.get(2), unit, results);
        if(op.equals("built")){
            String blockName = string(evaluate(parts.get(3), unit, results));
            Block block = Vars.content.block(blockName);
            if(block == null) throw new IllegalArgumentException("Unknown script block: " + blockName);
            int rotation = parts.size == 5 ? Math.toIntExact(integer(evaluate(parts.get(4), unit, results))) : -1;
            if(rotation < -1 || rotation > 3) throw new IllegalArgumentException("Script rotation out of bounds");
            return ControlStep.matchesBuilding(unit, Math.toIntExact(integer(first)), Math.toIntExact(integer(second)), block, rotation);
        }
        if(op.equals("==")) return Objects.equals(first, second);
        if(op.equals("!=")) return !Objects.equals(first, second);
        long left = integer(first), right = integer(second);
        switch(op){
            case "+": return Math.addExact(left, right);
            case "-": return Math.subtractExact(left, right);
            case "*": return Math.multiplyExact(left, right);
            case "//": return Math.floorDiv(left, right);
            case "%": return Math.floorMod(left, right);
            case "<": return left < right;
            case "<=": return left <= right;
            case ">": return left > right;
            default: return left >= right;
        }
    }

    static boolean isTrue(Object value){
        if(!(value instanceof Boolean)) throw new IllegalArgumentException("Script condition must return a boolean");
        return (Boolean)value;
    }

    static String string(Object value){
        if(!(value instanceof String)) throw new IllegalArgumentException("Script expected a string");
        return (String)value;
    }

    private static long integer(Object value){
        if(!(value instanceof Long)) throw new IllegalArgumentException("Script expected an integer");
        return (Long)value;
    }
}
