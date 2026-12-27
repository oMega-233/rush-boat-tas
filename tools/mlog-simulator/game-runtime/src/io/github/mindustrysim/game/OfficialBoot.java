package io.github.mindustrysim.game;

import arc.struct.Seq;
import arc.math.Rand;
import mindustry.Vars;
import mindustry.async.PhysicsProcess;
import java.lang.reflect.Field;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.HexFormat;

/** One content load and one instrumentation installation per JVM. */
public final class OfficialBoot {
    // dependencies/mindustry-runtime/160.8/source.json; verify the loaded jar, not a caller's path.
    public static final String JAR_SHA256 = "faeaf247a8b622de940181a96cb21cb20692d3c3da4e8ac3f79cb4af5059aa6c";
    private static boolean verified;

    /** Reuse the sole legacy bootstrap body without changing its lambda linkage sites. */
    public static void initialize(String dataDirectory) {
        verifyRuntime();
        GameLogisticsCli.initialize(dataDirectory);
    }

    /** Fail before loading content if either the binary or the private physics ABI drifted. */
    public static synchronized void verifyRuntime() {
        if(verified)return;
        try {
            Path jar = Path.of(Vars.class.getProtectionDomain().getCodeSource().getLocation().toURI());
            String actual = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(jar)));
            if (!JAR_SHA256.equals(actual)) throw new IllegalStateException("Expected Mindustry 160.8 jar sha256 " + JAR_SHA256 + "; loaded " + jar + " sha256 " + actual);
            field(PhysicsProcess.class, "physics", PhysicsProcess.PhysicsWorld[].class);
            field(PhysicsProcess.class, "futures", Seq.class);
            field(PhysicsProcess.PhysicsWorld.class, "rand", Rand.class);
            verified=true;
        } catch (Exception e) {
            throw new IllegalStateException("Official runtime 160.8 jar/private-field guard failed", e);
        }
    }

    private static void field(Class<?> owner, String name, Class<?> type) throws Exception {
        Field field = owner.getDeclaredField(name);
        if (field.getType() != type) throw new IllegalStateException(owner.getName() + "." + name + " must be " + type.getName());
        field.setAccessible(true);
    }
    private OfficialBoot() { }
}
