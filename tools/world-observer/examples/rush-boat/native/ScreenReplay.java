package worldobserver;

import arc.util.Time;
import io.github.mindustrysim.game.OfficialBoot;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import mindustry.Vars;
import mindustry.game.Schematics;

/** Reuse content for trial selection only. Always qualify finalists in fresh JVMs. */
public final class ScreenReplay {
    public static void main(String[] args) throws Exception {
        var sync = new FishSync();
        sync.init();
        OfficialBoot.initialize(args[0]);
        Vars.schematics = new Schematics();
        var input = new BufferedReader(new InputStreamReader(System.in));
        var output = System.out;
        output.println("READY");
        for(String line; (line = input.readLine()) != null; ){
            String[] job = line.split("\t");
            var dir = Path.of(job[1]);
            var json = dir.resolve("route.json");
            try(var log = new PrintStream(Files.newOutputStream(dir.resolve("events.tsv")))){
                System.setOut(log);
                sync.resetDraws(Long.parseLong(job[2]));
                Vars.player = null;
                Time.setInternalTime(0);
                Time.time = Time.globalTime = 0;
                Time.delta = 1;
                RouteTable.pack(job[0], json.toString());
                var flags = new ArrayList<>(List.of(args[1], json.toString(), args[0], job[3], "28,28",
                    "--local-player", "--stop-after-sei", job[4], "--batch-drills", "--switch-dock",
                    "--supply-poly", "--pyratite-feed", "26,25,25,21,12,8", "--coal-gate", "67,26,40,80",
                    "--kiln-gate", "61,64,100,220", "--haul", job[5]));
                var limits = new HashMap<Integer, List<String>>();
                for(int i = 7; i < job.length; i++){
                    String[] limit = job[i].split("=");
                    limits.computeIfAbsent(Integer.parseInt(limit[1]), k -> new ArrayList<>()).add(limit[0]);
                }
                EconomyProbe.replay(flags.toArray(new String[0]), true, limits, job[6]);
                if(log.checkError()) throw new java.io.IOException("Cannot write events");
            }catch(Exception e){
                e.printStackTrace();
                output.println("FAILED " + e);
                // Do not reuse a possibly incomplete world.
                System.exit(1);
            }finally{
                System.setOut(output);
            }
            output.println("DONE");
        }
        System.exit(0);
    }
}
