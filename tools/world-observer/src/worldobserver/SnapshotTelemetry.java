package worldobserver;

import arc.struct.IntSet;
import arc.util.serialization.Json;
import mindustry.Vars;
import mindustry.core.GameState;
import mindustry.game.Rules;
import mindustry.game.Rules.TeamRule;
import mindustry.game.Team;
import mindustry.gen.Building;
import mindustry.gen.Bullet;
import mindustry.gen.Entityc;
import mindustry.gen.Groups;
import mindustry.gen.Unit;
import mindustry.type.Item;
import mindustry.world.blocks.power.PowerGraph;
import mindustry.world.blocks.storage.CoreBlock.CoreBuild;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiConsumer;

import static mindustry.Vars.tilesize;
import static worldobserver.Observer.row;

/** Collects client-local world context on the game thread before snapshot publication. */
final class SnapshotTelemetry{
    static final int BULLET_CAP = 300;
    private static final Field[] GLOBAL_RULES = ruleFields(Rules.class);
    private static final Field[] TEAM_RULES = ruleFields(TeamRule.class);

    private final CaptureScope scope;
    private final IntSet touchedTeams = new IntSet();
    private final Map<PowerGraph, Members> graphs = new LinkedHashMap<>();
    private final Map<Team, Members> cores = new LinkedHashMap<>();

    SnapshotTelemetry(CaptureScope scope){
        this.scope = scope;
    }

    void team(Team team){
        if(scope.targeted()) touchedTeams.add(team.id);
    }

    void building(Building building){
        team(building.team);
        if(building.power != null && building.power.graph != null){
            graphs.computeIfAbsent(building.power.graph, graph -> new Members(building)).matched++;
        }
        if(building instanceof CoreBuild){
            cores.computeIfAbsent(building.team, team -> new Members(building)).matched++;
        }
    }

    void append(Map<String, String> tables){
        GameState state = Vars.state;
        StringBuilder coverage = new StringBuilder("key\tvalue\n");
        row(coverage, "game_state", state.getState());
        row(coverage, "game_mode", state.rules.mode());
        row(coverage, "wave", state.wave);
        row(coverage, "wave_countdown_seconds", state.wavetime / 60f);
        row(coverage, "tick", state.tick);
        row(coverage, "enemies", state.enemies);
        row(coverage, "paused", state.isPaused());
        row(coverage, "game_over", state.gameOver);
        row(coverage, "won", state.won);
        row(coverage, "server_tps", state.serverTps);
        row(coverage, "rules_scope", "world");
        row(coverage, "team_rules_scope", scope.targeted() ? "touched_teams" : "stored");
        row(coverage, "power_scope", scope.targeted() ? "touched_graphs" : "world");
        row(coverage, "power_graphs_written", graphs.size());
        row(coverage, "cores_scope", scope.targeted() ? "touched_teams" : "world");
        row(coverage, "cores_teams_written", cores.size());
        row(coverage, "bullets_scope", scope.targeted() ? "area" : "world");

        String bullets = bullets(coverage);
        IntSet cheatingTeams = new IntSet();
        String rules = rules(state.rules, cheatingTeams);
        tables.put("power.tsv", power(cheatingTeams));
        tables.put("cores.tsv", cores());
        tables.put("rules.tsv", rules);
        tables.put("bullets.tsv", bullets);
        tables.put("state.tsv", coverage.toString());
    }

    private String power(IntSet cheatingTeams){
        StringBuilder text = new StringBuilder("graph_id\tteam\tx\ty\tmembers\tmatched_members\tproducers\tconsumers\tbatteries\tinput_per_second\tdemand_per_second\tstored\tcapacity\tsatisfaction\tcheating\n");
        for(Map.Entry<PowerGraph, Members> entry : graphs.entrySet()){
            PowerGraph graph = entry.getKey();
            Members sample = entry.getValue();
            Building first = sample.first;
            // Use the graph update's own Time.delta, as the logic powerNet sensors do.
            float input = graph.getLastScaledPowerIn() * 60f;
            float demand = graph.getLastScaledPowerOut() * 60f;
            // The graph's cheat branch skips updating the rates and battery values.
            boolean cheating = !graph.consumers.isEmpty() && cheatingTeams.contains(graph.consumers.first().team.id);
            row(text, graph.getID(), first.team.id, first.tileX(), first.tileY(),
                graph.all.size, sample.matched, graph.producers.size, graph.consumers.size, graph.batteries.size,
                !cheating && Float.isFinite(input) ? input : "", !cheating && Float.isFinite(demand) ? demand : "",
                cheating ? "" : graph.getLastPowerStored(), cheating ? "" : graph.getLastCapacity(), graph.getSatisfaction(), cheating);
        }
        return text.toString();
    }

    private String cores(){
        StringBuilder text = new StringBuilder("team\tteam_name\tx\ty\tcores\tmatched_cores\tcapacity\ttotal_items\titems\n");
        for(Map.Entry<Team, Members> entry : cores.entrySet()){
            Team team = entry.getKey();
            Members sample = entry.getValue();
            CoreBuild core = (CoreBuild)sample.first;
            StringBuilder items = new StringBuilder();
            long total = 0;
            // Every core on the team uses the same item module, including linked storage.
            for(Item item : Vars.content.items()){
                int amount = core.items.get(item);
                if(amount == 0) continue;
                if(items.length() > 0) items.append(',');
                items.append(item.name).append('=').append(amount);
                total += amount;
            }
            row(text, team.id, team.name, core.tileX(), core.tileY(), Vars.state.teams.getOrNull(team).cores.size,
                sample.matched, core.storageCapacity, total, items);
        }
        return text.toString();
    }

    private String rules(Rules rules, IntSet cheatingTeams){
        StringBuilder text = new StringBuilder("scope\tteam\tkey\ttype\tvalue\n");
        ruleRows(text, "global", "", rules, GLOBAL_RULES);
        eachTeamRule(rules, (id, rule) -> {
            if(rule.cheat) cheatingTeams.add(id);
            if(!scope.targeted() || touchedTeams.contains(id)) ruleRows(text, "team", Integer.toString(id), rule, TEAM_RULES);
        });
        return text.toString();
    }

    static void eachTeamRule(Rules rules, BiConsumer<Integer, TeamRule> visitor){
        // TeamRules.get creates missing entries. Read the existing entries through its writer hook.
        rules.teams.write(new Json(){
            @Override
            public void writeValue(String team, Object value, Class knownType){
                visitor.accept(Integer.parseInt(team), (TeamRule)value);
            }
        });
    }

    private static void ruleRows(StringBuilder text, String scope, String team, Object rules, Field[] fields){
        for(Field field : fields){
            try{
                Object value = field.get(rules);
                if(value instanceof Team) value = ((Team)value).id;
                row(text, scope, team, field.getName(), field.getType().getSimpleName(), value);
            }catch(IllegalAccessException error){
                throw new IllegalStateException(error);
            }
        }
    }

    private static Field[] ruleFields(Class<?> type){
        return Arrays.stream(type.getFields())
            .filter(field -> !Modifier.isStatic(field.getModifiers()))
            .filter(field -> field.getType().isPrimitive() || field.getType() == String.class || field.getType() == Team.class)
            .sorted(Comparator.comparing(Field::getName))
            .toArray(Field[]::new);
    }

    private String bullets(StringBuilder coverage){
        StringBuilder text = new StringBuilder("id\ttype\ttype_id\tteam\tx\ty\trotation\taim_x\taim_y\towner\towner_type\towner_id\n");
        int matched = 0, written = 0;
        for(Bullet bullet : Groups.bullet){
            float x = bullet.x / tilesize, y = bullet.y / tilesize;
            if(!scope.contains(x, y)) continue;
            team(bullet.team);
            matched++;
            if(written >= BULLET_CAP || bullet.type == null) continue;
            Entityc owner = bullet.owner;
            boolean hasAim = bullet.aimX != -1f || bullet.aimY != -1f;
            row(text, bullet.id, className(bullet.type), bullet.type.id, bullet.team.id,
                x, y, bullet.rotation(), hasAim ? bullet.aimX / tilesize : "", hasAim ? bullet.aimY / tilesize : "",
                ownerRef(owner), ownerType(owner), owner == null ? "" : owner.id());
            written++;
        }
        row(coverage, "bullets_total", Groups.bullet.size());
        row(coverage, "bullets_matched", matched);
        row(coverage, "bullets_written", written);
        row(coverage, "bullets_cap", BULLET_CAP);
        return text.toString();
    }

    private static String ownerRef(Entityc owner){
        if(owner instanceof Unit) return "u:" + owner.id();
        if(owner instanceof Building){
            Building building = (Building)owner;
            return "b:" + building.tileX() + "," + building.tileY();
        }
        return owner == null ? "" : "e:" + owner.id();
    }

    private static String ownerType(Entityc owner){
        if(owner instanceof Unit) return ((Unit)owner).type.name;
        if(owner instanceof Building) return ((Building)owner).block.name;
        return owner == null ? "" : className(owner);
    }

    private static String className(Object value){
        Class<?> type = value.getClass();
        while(type.isAnonymousClass()) type = type.getSuperclass();
        return type.getSimpleName();
    }

    private static final class Members{
        private final Building first;
        private int matched;

        private Members(Building first){
            this.first = first;
        }
    }
}
