package seamkit.build;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * One silentCheck run directory (R224): a fresh copy of the server template (without its marker), the files every
 * run gets ({@link #runFiles}), and the mods. Both runs of a loader get the same files; only the mods differ.
 */
public final class SilentServerSetup {
    /**
     * server.properties for both runs, in this order. {@code server-port=0} lets the system pick a free port;
     * {@code server-ip=127.0.0.1} keeps the server on loopback only (R247).
     */
    private static final List<String> SERVER_PROPERTIES = List.of(
            "online-mode=false",
            "level-type=minecraft\\:flat",
            "level-seed=seamkit",
            "generate-structures=false",
            "spawn-protection=0",
            "max-tick-time=-1",
            "enable-rcon=false",
            "enable-query=false",
            "spawn-monsters=false",
            "spawn-animals=false",
            "spawn-npcs=false",
            "server-port=0",
            "server-ip=127.0.0.1",
            "view-distance=2",
            "simulation-distance=2",
            "sync-chunk-writes=true");

    private SilentServerSetup() {}

    /**
     * The files written into every run, by path relative to the run directory: {@code eula.txt} (1.20.1 reads the
     * EULA only from it), {@code server.properties} and, on Forge, {@code config/fml.toml} with the version check off.
     */
    public static Map<String, String> runFiles(boolean forge) {
        Map<String, String> files = new LinkedHashMap<>();
        files.put("eula.txt", "eula=true\n");
        files.put("server.properties", String.join("\n", SERVER_PROPERTIES) + "\n");
        if (forge) {
            files.put("config/fml.toml", "versionCheck = false\n");
        }
        return files;
    }

    /**
     * Deletes {@code run}, copies {@code template} into it (all but the template marker), writes {@code files} (UTF-8,
     * as given) and copies each of {@code mods} into {@code mods/} under its own file name.
     */
    public static void prepare(Path template, Path run, Map<String, String> files, List<Path> mods)
            throws IOException {
        if (!ServerTemplate.isComplete(template)) {
            throw new IOException("The server template " + template.getFileName() + " is not complete.");
        }
        Set<String> names = new HashSet<>();
        for (Path mod : mods) {
            if (!names.add(mod.getFileName().toString())) {
                throw new IOException("Two mods share the file name " + mod.getFileName() + ".");
            }
            if (!Files.isRegularFile(mod)) {
                throw new IOException("The mod jar " + mod.getFileName() + " does not exist.");
            }
        }
        ServerTemplate.deleteRecursively(run);
        Files.createDirectories(run);
        try (Stream<Path> walk = Files.walk(template)) {
            for (Path source : (Iterable<Path>) walk::iterator) {
                Path relative = template.relativize(source);
                if (relative.toString().equals(ServerTemplate.MARKER)) {
                    continue;
                }
                Path target = run.resolve(relative.toString());
                if (Files.isDirectory(source)) {
                    Files.createDirectories(target);
                } else {
                    Files.copy(source, target);
                }
            }
        }
        for (Map.Entry<String, String> file : files.entrySet()) {
            Path target = run.resolve(file.getKey());
            Files.createDirectories(target.getParent());
            Files.writeString(target, file.getValue(), StandardCharsets.UTF_8);
        }
        Path modsDir = Files.createDirectories(run.resolve("mods"));
        for (Path mod : mods) {
            Files.copy(mod, modsDir.resolve(mod.getFileName().toString()));
        }
    }
}
