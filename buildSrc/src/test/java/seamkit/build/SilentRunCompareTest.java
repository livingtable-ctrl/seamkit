package seamkit.build;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The comparison behind silentCheck (SilentRunCompare): two run directories, laid out as the helper mod and the
 * server leave them, are compared, and every difference, every failed false-pass guard and every log rule is checked
 * here on small hand-written runs. The report format is R237's.
 */
class SilentRunCompareTest {
    private static final String FABRIC_DONE = "[22:01:05] [Server thread/INFO]: Done (2.345s)! For help, type \"help\"";
    private static final String FORGE_LINE = "[03Dec2026 22:01:02.345] [modloading-worker-0/INFO] "
            + "[ne.mi.co.ForgeMod/FORGEMOD]: Forge mod loading, version 47.1.3, for MC 1.20.1 with MCP 20230612.114412";

    @TempDir
    Path dir;

    private Path without;
    private Path with;
    private SilentRunCompare.Env env;
    private Path kitJar;

    @BeforeEach
    void setUp() throws IOException {
        without = dir.resolve("work").resolve("without");
        with = dir.resolve("work").resolve("with");
        writeRun(without, false);
        writeRun(with, true);
        env = new SilentRunCompare.Env(dir.resolve("home"), dir.resolve("jdk"), true);
        kitJar = jar("seamkit.jar", "META-INF/mods.toml", "pack.mcmeta", "io/github/X.class");
    }

    /** A complete, healthy run: the helper's five files, a saved-data file, a config file and a log with Done. */
    private static void writeRun(Path run, boolean kit) throws IOException {
        write(run.resolve("silentcheck/registries.txt"), "minecraft:item key minecraft:stone",
                "minecraft:item registry", "minecraft:item tag #minecraft:logs");
        write(run.resolve("silentcheck/channels.txt"), "channel play fabric:registry/sync");
        write(run.resolve("silentcheck/commands.txt"), "help", "stop");
        write(run.resolve("silentcheck/packs.txt"), "fabric", "vanilla");
        write(run.resolve("silentcheck/loaded.txt"), kit ? "seamkit=true" : "seamkit=false");
        write(run.resolve("world/data/raids.dat"), "x");
        write(run.resolve("config/fml.toml"), "versionCheck = false");
        write(run.resolve("logs/latest.log"),
                "[22:01:00] [main/INFO]: Loading Minecraft 1.20.1 with Fabric Loader 0.20.1",
                "[22:01:00] [main/INFO]: Loading " + (kit ? 4 : 3) + " mods:",
                "\t- fabricloader 0.20.1",
                "\t- java 17",
                "\t- minecraft 1.20.1",
                kit ? "\t- seamkit 0.1.0+1.20.1" : "\t- seamkit_silentcheck 0.1.0",
                kit ? "\t- seamkit_silentcheck 0.1.0" : null,
                "[22:01:03] [Server thread/INFO]: Starting Minecraft server on 127.0.0.1:0",
                "[22:01:04] [Worker-Main-3/INFO]: Preparing spawn area: " + (kit ? 12 : 37) + "%",
                "[22:01:04] [Server thread/INFO]: Time elapsed: " + (kit ? 812 : 640) + " ms",
                kit ? FABRIC_DONE.replace("2.345", "3.1") : FABRIC_DONE);
    }

    private static void write(Path file, String... lines) throws IOException {
        Files.createDirectories(file.getParent());
        StringBuilder text = new StringBuilder();
        for (String line : lines) {
            if (line != null) {
                text.append(line).append('\n');
            }
        }
        Files.writeString(file, text.toString(), StandardCharsets.UTF_8);
    }

    private static void append(Path file, String line) throws IOException {
        Files.writeString(file, Files.readString(file, StandardCharsets.UTF_8) + line + "\n", StandardCharsets.UTF_8);
    }

    private SilentRunCompare.Result compare() {
        return compare("0", "0");
    }

    private SilentRunCompare.Result compare(String withoutExit, String withExit) {
        return compare("fabric", withoutExit, withExit);
    }

    private SilentRunCompare.Result compare(String loader, String withoutExit, String withExit) {
        return SilentRunCompare.compare(loader, new SilentRunCompare.Run("without", without, withoutExit),
                new SilentRunCompare.Run("with", with, withExit), env, kitJar);
    }

    /** A jar with the given entries, each holding a byte. */
    private Path jar(String name, String... entries) throws IOException {
        Path jar = dir.resolve(name);
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(jar))) {
            for (String entry : entries) {
                out.putNextEntry(new ZipEntry(entry));
                out.write(1);
                out.closeEntry();
            }
        }
        return jar;
    }

    private static List<String> normalise(String... lines) {
        return SilentRunCompare.normaliseLog(List.of(lines), SilentRunCompare.PathNormaliser.NONE);
    }

    private static void assertItem(SilentRunCompare.Result result, String item, String state) {
        String prefix = "item " + item + ": " + state;
        assertTrue(result.lines().stream().anyMatch(l -> l.equals(prefix) || l.startsWith(prefix + " ")),
                () -> "no '" + prefix + "' line in:\n" + String.join("\n", result.lines()));
    }

    /** The lines of one "== item" section of the report. */
    private static List<String> section(SilentRunCompare.Result result, String item) {
        List<String> lines = result.lines();
        int start = lines.indexOf("== " + item);
        List<String> out = new ArrayList<>();
        if (start < 0) {
            return out;
        }
        for (int i = start + 1; i < lines.size() && !lines.get(i).startsWith("== "); i++) {
            out.add(lines.get(i));
        }
        return out;
    }

    private static void assertFailsOn(SilentRunCompare.Result result, String item, String onlyInWith) {
        assertFalse(result.passed(), () -> String.join("\n", result.lines()));
        assertEquals("silentCheck fabric: FAIL", result.lines().get(0));
        assertItem(result, item, "differs");
        assertTrue(section(result, item).contains("only in with: " + onlyInWith),
                () -> "section " + item + " lacks the line:\n" + String.join("\n", result.lines()));
        assertTrue(result.failures().contains(item), () -> "failures: " + result.failures());
    }

    @Test
    void identicalRunsPass() {
        SilentRunCompare.Result result = compare();
        assertTrue(result.passed(), () -> String.join("\n", result.lines()));
        assertEquals(List.of(
                "silentCheck fabric: PASS",
                "run without: exit=0 loaded=seamkit=false error=no done=yes",
                "run with: exit=0 loaded=seamkit=true error=no done=yes",
                "item registries.txt: equal without=3 with=3",
                "item channels.txt: equal without=1 with=1",
                "item commands.txt: equal without=2 with=2",
                "item packs.txt: equal without=2 with=2",
                "item world/data: equal without=1 with=1",
                "item config: equal without=1 with=1",
                "item latest.log: equal without=4 with=4"), result.lines());
        assertEquals(List.of(), result.failures());
    }

    @Test
    void extraRegistryKeyFails() throws IOException {
        write(with.resolve("silentcheck/registries.txt"), "minecraft:item key minecraft:stone",
                "minecraft:item key seamkit:planted", "minecraft:item registry", "minecraft:item tag #minecraft:logs");
        assertFailsOn(compare(), "registries.txt", "minecraft:item key seamkit:planted");
    }

    @Test
    void extraTagFails() throws IOException {
        write(with.resolve("silentcheck/registries.txt"), "minecraft:item key minecraft:stone",
                "minecraft:item registry", "minecraft:item tag #minecraft:logs", "minecraft:item tag #seamkit:x");
        assertFailsOn(compare(), "registries.txt", "minecraft:item tag #seamkit:x");
    }

    @Test
    void extraChannelFails() throws IOException {
        append(with.resolve("silentcheck/channels.txt"), "channel play seamkit:planted");
        assertFailsOn(compare(), "channels.txt", "channel play seamkit:planted");
    }

    @Test
    void extraCommandFails() throws IOException {
        append(with.resolve("silentcheck/commands.txt"), "seamkit");
        assertFailsOn(compare(), "commands.txt", "seamkit");
    }

    @Test
    void extraPackFails() throws IOException {
        append(with.resolve("silentcheck/packs.txt"), "seamkit");
        assertFailsOn(compare(), "packs.txt", "seamkit");
    }

    @Test
    void extraSavedDataFails() throws IOException {
        write(with.resolve("world/data/seamkit_attachments.dat"), "x");
        assertFailsOn(compare(), "world/data", "data/seamkit_attachments.dat");
    }

    @Test
    void extraDimensionSavedDataFails() throws IOException {
        // Files outside a data/ folder are not saved data.
        write(with.resolve("world/DIM-1/region/r.0.0.mca"), "x");
        write(with.resolve("world/session.lock"), "x");
        SilentRunCompare.Result outside = compare();
        assertTrue(outside.passed(), () -> String.join("\n", outside.lines()));
        // Every dimension's data/ folder counts, nested ones included.
        write(with.resolve("world/DIM-1/data/seamkit_end.dat"), "x");
        assertFailsOn(compare(), "world/data", "DIM-1/data/seamkit_end.dat");
        write(without.resolve("world/DIM-1/data/seamkit_end.dat"), "x");
        assertTrue(compare().passed());
        write(with.resolve("world/dimensions/seamkit/void/data/seamkit_void.dat"), "x");
        assertFailsOn(compare(), "world/data", "dimensions/seamkit/void/data/seamkit_void.dat");
        assertItem(compare(), "world/data", "differs without=2 with=3");
    }

    @Test
    void extraConfigFileFails() throws IOException {
        write(with.resolve("config/seamkit-common.toml"), "x");
        assertFailsOn(compare(), "config", "config/seamkit-common.toml");
        assertItem(compare(), "config", "differs without=1 with=2");
        Files.delete(with.resolve("config/seamkit-common.toml"));
        assertTrue(compare().passed());
        // Forge's per-world server configs count too.
        write(with.resolve("world/serverconfig/seamkit-server.toml"), "x");
        assertFailsOn(compare(), "config", "world/serverconfig/seamkit-server.toml");
        // The config item stands between world/data and latest.log, in the report and in its sections.
        SilentRunCompare.Result result = compare();
        List<String> items = result.lines().stream().filter(l -> l.startsWith("item ")).map(l -> l.split(":")[0])
                .collect(java.util.stream.Collectors.toList());
        assertEquals(List.of("item registries.txt", "item channels.txt", "item commands.txt", "item packs.txt",
                "item world/data", "item config", "item latest.log"), items);
    }

    @Test
    void extraLogLineFails() throws IOException {
        append(with.resolve("logs/latest.log"), "[22:01:01] [main/INFO]: SEAMKIT_PLANTED eager registration");
        assertFailsOn(compare(), "latest.log", "INFO: SEAMKIT_PLANTED eager registration");
        assertItem(compare(), "latest.log", "differs without=4 with=5");
    }

    @Test
    void duplicateLogLineCountMatters() throws IOException {
        String line = "[22:01:01] [main/WARN]: Something odd";
        append(without.resolve("logs/latest.log"), line);
        append(with.resolve("logs/latest.log"), line);
        assertTrue(compare().passed());
        append(with.resolve("logs/latest.log"), line.replace("22:01:01", "22:01:02"));
        assertFailsOn(compare(), "latest.log", "WARN: Something odd");
        assertEquals(List.of("only in with: WARN: Something odd"), section(compare(), "latest.log"));
    }

    @Test
    void logLineOrderDoesNotMatter() throws IOException {
        append(without.resolve("logs/latest.log"), "[22:01:01] [Worker-Main-1/INFO]: first");
        append(without.resolve("logs/latest.log"), "[22:01:01] [Worker-Main-2/INFO]: second");
        append(with.resolve("logs/latest.log"), "[22:01:01] [Worker-Main-7/INFO]: second");
        append(with.resolve("logs/latest.log"), "[22:01:02] [Worker-Main-1/INFO]: first");
        SilentRunCompare.Result result = compare();
        assertTrue(result.passed(), () -> String.join("\n", result.lines()));
    }

    @Test
    void forgePrefixIsStripped() {
        assertEquals(List.of("INFO [ne.mi.co.ForgeMod/FORGEMOD]: Forge mod loading, version 47.1.3, for MC 1.20.1 "
                + "with MCP 20230612.114412"), normalise(FORGE_LINE));
        // A thread name with a slash and spaces, and an empty marker.
        assertEquals(List.of("WARN [minecraft/DedicatedServer]: x"),
                normalise("[03Dec2026 22:01:02.345] [Server thread/a/WARN] [minecraft/DedicatedServer]: x"));
    }

    @Test
    void fabricPrefixIsStripped() {
        assertEquals(List.of("INFO: Starting Minecraft server on 127.0.0.1:0"),
                normalise("[22:01:03] [Server thread/INFO]: Starting Minecraft server on 127.0.0.1:0"));
        assertEquals(List.of("ERROR: boom"), normalise("[09:00:00] [Worker-Main-12/ERROR]: boom"));
    }

    @Test
    void continuationLineIsKeptWhole() {
        assertEquals(List.of("ERROR: boom", "java.lang.IllegalStateException: [22:01:03] x",
                        "\tat a.b.C.d(C.java:1)", ""),
                normalise("[22:01:03] [main/ERROR]: boom", "java.lang.IllegalStateException: [22:01:03] x",
                        "\tat a.b.C.d(C.java:1)", ""));
    }

    @Test
    void runDirPathIsNormalised() {
        Path run = dir.resolve("work").resolve("with");
        Path home = dir.resolve("home");
        Path jdk = dir.resolve("jdk");
        SilentRunCompare.PathNormaliser paths = SilentRunCompare.PathNormaliser.of(run, home, jdk, true);
        String back = run.toString().replace('/', '\\');
        String forward = run.toString().replace('\\', '/');
        List<String> out = SilentRunCompare.normaliseLog(List.of(
                "[22:01:00] [main/INFO]: dir " + back + "\\mods",
                "[22:01:00] [main/INFO]: dir " + forward.toUpperCase(java.util.Locale.ROOT) + "/mods",
                "[22:01:00] [main/INFO]: home " + home + "/x and " + jdk.toString().replace('\\', '/') + "/bin"),
                paths);
        assertEquals(List.of("INFO: dir <run>\\mods", "INFO: dir <run>/mods", "INFO: home <home>/x and <jdk>/bin"),
                out);
        // Forge writes some paths as URLs: forward slashes, a slash before the drive, spaces as %20.
        Path spaced = dir.resolve("my mods").resolve("with");
        String url = "union:/" + spaced.toString().replace('\\', '/').replace(" ", "%20") + "/libraries/a.jar%2363!/";
        assertEquals(List.of("INFO [mixin/]: Source=union:/<run>/libraries/a.jar%23<n>!/"),
                SilentRunCompare.normaliseLog(List.of("[03Dec2026 22:17:58.137] [main/INFO] [mixin/]: Source=" + url),
                SilentRunCompare.PathNormaliser.of(spaced, home, jdk, true)));
        // Case matters when the file system's does.
        SilentRunCompare.PathNormaliser exact = SilentRunCompare.PathNormaliser.of(run, home, jdk, false);
        String upper = forward.toUpperCase(java.util.Locale.ROOT);
        if (!upper.equals(forward)) {
            assertEquals(List.of("INFO: " + upper), SilentRunCompare.normaliseLog(
                    List.of("[22:01:00] [main/INFO]: " + upper), exact));
        }
    }

    @Test
    void modListLinesAreDropped() {
        assertEquals(List.of("INFO: Loading Minecraft 1.20.1 with Fabric Loader 0.20.1", "INFO: after"),
                normalise("[22:01:00] [main/INFO]: Loading Minecraft 1.20.1 with Fabric Loader 0.20.1",
                        "[22:01:00] [main/INFO]: Loading 52 mods:",
                        "\t- fabric-api 0.92.6+1.20.1",
                        "\t   |-- fabric-api-base 0.4.31+1802ada577",
                        "\t   \\-- fabric-transitive-access-wideners-v1 4.3.1+1880499877",
                        "\t- seamkit 0.1.0+1.20.1",
                        "[22:01:00] [main/INFO]: after"));
        // The entry pattern applies only right after the header.
        assertEquals(List.of("INFO: x", "\t- seamkit 0.1.0+1.20.1"),
                normalise("[22:01:00] [main/INFO]: x", "\t- seamkit 0.1.0+1.20.1"));
    }

    @Test
    void seamkitLineIsNeverDropped() {
        assertEquals(List.of("INFO: SEAMKIT_PLANTED eager registration"),
                normalise("[22:01:00] [main/INFO]: SEAMKIT_PLANTED eager registration"));
        // Inside the mod list, a line that is not list-shaped ends the list and is kept.
        assertEquals(List.of("INFO: seamkit says hello"),
                normalise("[22:01:00] [main/INFO]: Loading 2 mods:", "\t- minecraft 1.20.1",
                        "[22:01:00] [main/INFO]: seamkit says hello"));
        // The drop rules for load-dependent lines keep a line that names the kit.
        assertEquals(List.of("WARN: Can't keep up! seamkit is busy"),
                normalise("[22:01:00] [Server thread/WARN]: Can't keep up! seamkit is busy"));
        assertEquals(List.of("INFO: Preparing spawn area: 5% seamkit"),
                normalise("[22:01:00] [Worker-Main-1/INFO]: Preparing spawn area: 5% seamkit"));
    }

    @Test
    void timingNumbersAreNormalised() {
        assertEquals(List.of("INFO: Done (<n>s)! For help, type \"help\"", "INFO: Time elapsed: <n> ms",
                        "INFO [minecraft/DedicatedServer]: Done (<n>s)! For help, type \"help\""),
                normalise(FABRIC_DONE, "[22:01:04] [Server thread/INFO]: Time elapsed: 1234 ms",
                        "[03Dec2026 22:01:02.345] [Server thread/INFO] [minecraft/DedicatedServer]: "
                                + "Done (12.5s)! For help, type \"help\"",
                        "[22:01:04] [Worker-Main-3/INFO]: Preparing spawn area: 0%",
                        "[22:01:04] [Worker-Main-3/INFO]: Preparing spawn area: 100%"));
    }

    @Test
    void biomeModificationCountsAreKept() {
        assertEquals(List.of("INFO: Applied 0 biome modifications to 0 of 64 new biomes in <time>"),
                normalise("[22:01:04] [Server thread/INFO]: Applied 0 biome modifications to 0 of 64 new biomes "
                        + "in 1.234 ms"));
        assertEquals(List.of("INFO: Applied 1 biome modifications to 3 of 64 new biomes in <time>"),
                normalise("[22:01:04] [Server thread/INFO]: Applied 1 biome modifications to 3 of 64 new biomes "
                        + "in 12 ms"));
    }

    @Test
    void cantKeepUpIsDropped() {
        assertEquals(List.of(), normalise("[22:01:04] [Server thread/WARN]: Can't keep up! Is the server overloaded? "
                + "Running 2112ms or 42 ticks behind"));
    }

    @Test
    void unlistedWarnIsKept() {
        assertEquals(List.of("WARN: Ambiguity between arguments [teleport, location] and [teleport, destination]"),
                normalise("[22:01:04] [Server thread/WARN]: Ambiguity between arguments [teleport, location] and "
                        + "[teleport, destination]"));
    }

    @Test
    void missingOutputFileFails() throws IOException {
        Files.delete(with.resolve("silentcheck/commands.txt"));
        SilentRunCompare.Result result = compare();
        assertFalse(result.passed());
        assertTrue(result.lines().contains("guard: with commands.txt is missing"), () -> String.join("\n",
                result.lines()));
        assertItem(result, "commands.txt", "missing without=2 with=-");
        // Every item line is still there.
        assertEquals(7, result.lines().stream().filter(l -> l.startsWith("item ")).count());
    }

    @Test
    void emptyOutputFileFails() throws IOException {
        Files.writeString(without.resolve("silentcheck/channels.txt"), "");
        Files.writeString(with.resolve("silentcheck/channels.txt"), "");
        SilentRunCompare.Result result = compare();
        assertFalse(result.passed());
        assertTrue(result.lines().contains("guard: without channels.txt is empty"));
        assertTrue(result.lines().contains("guard: with channels.txt is empty"));
    }

    @Test
    void helperErrorFileFails() throws IOException {
        write(without.resolve("silentcheck/error.txt"), "java.lang.IllegalStateException: no field instances");
        SilentRunCompare.Result result = compare();
        assertFalse(result.passed());
        assertTrue(result.lines().contains("run without: exit=0 loaded=seamkit=false error=yes done=yes"));
        assertTrue(result.lines().contains("guard: without error.txt exists"));
    }

    @Test
    void missingDoneLineFails() throws IOException {
        Path log = with.resolve("logs/latest.log");
        List<String> lines = new ArrayList<>(Files.readAllLines(log, StandardCharsets.UTF_8));
        lines.removeIf(l -> l.contains("Done ("));
        Files.write(log, lines, StandardCharsets.UTF_8);
        SilentRunCompare.Result result = compare();
        assertFalse(result.passed());
        assertTrue(result.lines().contains("run with: exit=0 loaded=seamkit=true error=no done=no"));
        assertTrue(result.lines().contains("guard: with latest.log has no Done line"));
        // A missing log is its own guard, and the item says so.
        Files.delete(log);
        SilentRunCompare.Result missing = compare();
        assertTrue(missing.lines().contains("guard: with logs/latest.log is missing"));
        assertItem(missing, "latest.log", "missing");
        // A non-zero exit and a timeout fail too.
        assertTrue(compare("1", "0").lines().contains("guard: without exit=1"));
        assertTrue(compare("0", "timeout").lines().contains("guard: with exit=timeout"));
    }

    @Test
    void withoutRunWithKitFails() throws IOException {
        write(without.resolve("silentcheck/loaded.txt"), "seamkit=true");
        SilentRunCompare.Result result = compare();
        assertFalse(result.passed());
        assertTrue(result.lines().contains("guard: without loaded.txt is seamkit=true"));
        assertTrue(result.failures().contains("without loaded.txt is seamkit=true"));
    }

    @Test
    void blankLoadedFileFails() throws IOException {
        write(with.resolve("silentcheck/loaded.txt"), "  ", "\t");
        SilentRunCompare.Result result = compare();
        assertFalse(result.passed());
        assertTrue(result.lines().contains("guard: with loaded.txt is blank"), () -> String.join("\n",
                result.lines()));
        assertTrue(result.lines().contains("run with: exit=0 loaded=missing error=no done=yes"));
        assertTrue(result.failures().contains("with loaded.txt is blank"), () -> "failures: " + result.failures());
        // A file holding only a line end is blank as well.
        Files.writeString(without.resolve("silentcheck/loaded.txt"), "\n");
        assertTrue(compare().lines().contains("guard: without loaded.txt is blank"));
    }

    @Test
    void withRunWithoutKitFails() throws IOException {
        write(with.resolve("silentcheck/loaded.txt"), "seamkit=false");
        SilentRunCompare.Result result = compare();
        assertFalse(result.passed());
        assertTrue(result.lines().contains("guard: with loaded.txt is seamkit=false"));
        assertTrue(result.lines().contains("run with: exit=0 loaded=seamkit=false error=no done=yes"));
        // Items are compared all the same.
        assertItem(result, "registries.txt", "equal");
    }

    @Test
    void reportNamesBothSides() throws IOException {
        append(with.resolve("silentcheck/commands.txt"), "seamkit");
        write(without.resolve("silentcheck/packs.txt"), "fabric", "only_without", "vanilla");
        append(without.resolve("logs/latest.log"), "[22:01:01] [main/INFO]: gone " + without.resolve("x"));
        SilentRunCompare.Result result = compare();
        assertFalse(result.passed());
        assertEquals(List.of("commands.txt", "packs.txt", "latest.log"), result.failures());
        assertEquals(List.of("only in with: seamkit"), section(result, "commands.txt"));
        assertEquals(List.of("only in without: only_without"), section(result, "packs.txt"));
        assertEquals(List.of("only in without: INFO: gone <run>" + without.getFileSystem().getSeparator() + "x"),
                section(result, "latest.log"));
        // Sections follow the item order, after every item line.
        int lastItem = 0;
        for (int i = 0; i < result.lines().size(); i++) {
            if (result.lines().get(i).startsWith("item ")) {
                lastItem = i;
            }
        }
        assertTrue(result.lines().indexOf("== commands.txt") > lastItem);
        assertTrue(result.lines().indexOf("== packs.txt") < result.lines().indexOf("== latest.log"));
        // The report text is LF-only and ends with a newline.
        String text = result.text();
        assertFalse(text.contains("\r"));
        assertTrue(text.endsWith("\n"));
        // The summary caps each section.
        assertTrue(result.summary(0).contains("commands.txt: 1 differing lines (showing 0)"), result.summary(0));
    }

    // ---- R242-R246 ----

    /** Turns the fixture runs into Forge-shaped ones: Forge's packs in both, the kit's own pack in with. */
    private void forgePacks(String... extraWith) throws IOException {
        write(without.resolve("silentcheck/packs.txt"), "mod:forge", "mod:seamkit_silentcheck", "vanilla");
        List<String> withPacks = new ArrayList<>(List.of("mod:forge", "mod:seamkit_silentcheck", "vanilla"));
        withPacks.addAll(List.of(extraWith));
        withPacks.sort(null);
        write(with.resolve("silentcheck/packs.txt"), withPacks.toArray(new String[0]));
    }

    @Test
    void forgeKitPackIsAllowed() throws IOException {
        forgePacks("mod:seamkit");
        SilentRunCompare.Result result = compare("forge", "0", "0");
        assertTrue(result.passed(), () -> String.join("\n", result.lines()));
        assertEquals("silentCheck forge: PASS", result.lines().get(0));
        assertTrue(result.lines().contains("item packs.txt: equal without=3 with=4 allowed=1"));
        int allowed = result.lines().indexOf("allowed: packs.txt with: mod:seamkit");
        int lastItem = result.lines().indexOf("item latest.log: equal without=4 with=4");
        assertTrue(allowed > lastItem && lastItem > 0, () -> String.join("\n", result.lines()));
        assertEquals(1, result.lines().stream().filter(l -> l.startsWith("allowed: ")).count());
        assertEquals(List.of(), result.failures());
        // Without the kit's pack, nothing is allowed and no line says so.
        forgePacks();
        SilentRunCompare.Result plain = compare("forge", "0", "0");
        assertTrue(plain.lines().contains("item packs.txt: equal without=3 with=3"));
        assertTrue(plain.lines().stream().noneMatch(l -> l.contains("allowed")));
    }

    @Test
    void forgeKitPackWithDataFails() throws IOException {
        forgePacks("mod:seamkit");
        kitJar = jar("seamkit-data.jar", "META-INF/mods.toml", "data/seamkit/loot_tables/x.json");
        SilentRunCompare.Result result = compare("forge", "0", "0");
        assertFalse(result.passed());
        assertTrue(result.lines().contains("guard: kit jar has data/"), () -> String.join("\n", result.lines()));
        assertItem(result, "packs.txt", "differs without=3 with=4");
        assertTrue(result.lines().stream().noneMatch(l -> l.contains("allowed")));
        // assets/ counts the same, and the guard holds even when the packs are equal.
        forgePacks();
        kitJar = jar("seamkit-assets.jar", "assets/seamkit/lang/en_us.json");
        SilentRunCompare.Result assets = compare("forge", "0", "0");
        assertFalse(assets.passed());
        assertTrue(assets.lines().contains("guard: kit jar has assets/"));
    }

    @Test
    void otherForgePackLineFails() throws IOException {
        forgePacks("mod:seamkit", "mod:other");
        SilentRunCompare.Result result = compare("forge", "0", "0");
        assertFalse(result.passed());
        assertItem(result, "packs.txt", "differs without=3 with=5");
        assertTrue(section(result, "packs.txt").contains("only in with: mod:other"));
        assertTrue(result.lines().stream().noneMatch(l -> l.contains("allowed")));
        // A different pack name in the kit's place, or the kit's pack only in without, is not allowed either.
        forgePacks("mod:seamkit2");
        assertFalse(compare("forge", "0", "0").passed());
        write(without.resolve("silentcheck/packs.txt"), "mod:forge", "mod:seamkit", "mod:seamkit_silentcheck",
                "vanilla");
        write(with.resolve("silentcheck/packs.txt"), "mod:forge", "mod:seamkit_silentcheck", "vanilla");
        assertFalse(compare("forge", "0", "0").passed());
    }

    @Test
    void fabricKitPackFails() throws IOException {
        forgePacks("mod:seamkit");
        SilentRunCompare.Result result = compare("fabric", "0", "0");
        assertFalse(result.passed());
        assertItem(result, "packs.txt", "differs without=3 with=4");
        assertTrue(section(result, "packs.txt").contains("only in with: mod:seamkit"));
        assertTrue(result.lines().stream().noneMatch(l -> l.contains("allowed")));
    }

    @Test
    void unionJarIndexIsNormalised() {
        Path run = dir.resolve("work").resolve("with");
        String url = "union:/" + run.toString().replace('\\', '/') + "/libraries/server-srg.jar%23105!/assets/x";
        assertEquals(List.of("WARN [a.B/]: Assets URL '" + "union:/<run>/libraries/server-srg.jar%23<n>!/assets/x"
                        + "' uses unexpected schema"),
                SilentRunCompare.normaliseLog(List.of("[03Dec2026 22:22:33.807] [main/WARN] [a.B/]: Assets URL '"
                        + url + "' uses unexpected schema"),
                        SilentRunCompare.PathNormaliser.of(run, null, null, true)));
        // Two URLs in one line; a %23 number outside a union: URL stays.
        assertEquals(List.of("INFO: union:/a.jar%23<n>!/x union:/b.jar%23<n>!/y file:/c.jar%2312!/z"),
                normalise("[22:01:00] [main/INFO]: union:/a.jar%2301!/x union:/b.jar%2399!/y file:/c.jar%2312!/z"));
    }

    @Test
    void biomeTimingUnitsAreNormalised() {
        String head = "[22:01:04] [main/INFO]: Applied 0 biome modifications to 0 of 64 new biomes in ";
        String want = "INFO: Applied 0 biome modifications to 0 of 64 new biomes in <time>";
        for (String time : List.of("1.822 ms", "970.4 \u00B5s", "970.4 \u03BCs", "970.4 ?s", "970.4 \uFFFDs",
                "812 ns", "1.2 s")) {
            assertEquals(List.of(want), normalise(head + time), time);
        }
        // Only that line, and the counts stay.
        assertEquals(List.of("INFO: Applied 2 biome modifications to 5 of 64 new biomes in <time>"),
                normalise(head.replace("0 biome", "2 biome").replace("to 0 of", "to 5 of") + "3 ms"));
        assertEquals(List.of("INFO: Loaded 7 things in 970.4 ?s"),
                normalise("[22:01:04] [main/INFO]: Loaded 7 things in 970.4 ?s"));
        assertEquals(List.of("INFO: Applied 0 biome modifications to 0 of 64 new biomes in 9 hours"),
                normalise(head + "9 hours"));
    }

    @Test
    void jdkUnderHomeBecomesJdk() {
        Path home = dir.resolve("home");
        Path jdk = home.resolve(".gradle").resolve("jdks").resolve("temurin-17");
        Path run = dir.resolve("work").resolve("with");
        SilentRunCompare.PathNormaliser paths = SilentRunCompare.PathNormaliser.of(run, home, jdk, true);
        assertEquals(List.of("INFO: java <jdk>/bin/java, cache <home>/.gradle/caches"),
                SilentRunCompare.normaliseLog(List.of("[22:01:00] [main/INFO]: java "
                        + jdk.toString().replace('\\', '/') + "/bin/java, cache "
                        + home.toString().replace('\\', '/') + "/.gradle/caches"), paths));
    }

    // ---- Fix round 2: M2/R250, M3, R252 ----

    @Test
    void fabricKitJarWithDataFails() throws IOException {
        kitJar = jar("seamkit-fabric-data.jar", "fabric.mod.json", "data/seamkit/tags/items/x.json");
        SilentRunCompare.Result result = compare();
        assertFalse(result.passed(), () -> String.join("\n", result.lines()));
        assertTrue(result.lines().contains("guard: kit jar has data/"), () -> String.join("\n", result.lines()));
        assertTrue(result.failures().contains("kit jar has data/"), () -> "failures: " + result.failures());
        // Every item is still compared and equal; only the guard fails.
        assertEquals(7, result.lines().stream().filter(l -> l.startsWith("item ") && l.contains(": equal ")).count());
    }

    @Test
    void fabricKitJarWithAssetsFails() throws IOException {
        kitJar = jar("seamkit-fabric-assets.jar", "fabric.mod.json", "assets/seamkit/icon.png");
        SilentRunCompare.Result result = compare();
        assertFalse(result.passed(), () -> String.join("\n", result.lines()));
        assertTrue(result.lines().contains("guard: kit jar has assets/"), () -> String.join("\n", result.lines()));
        assertFalse(result.lines().contains("guard: kit jar has data/"));
    }

    @Test
    void localisedForgeDateIsStripped() {
        // A French locale writes the month as "d\u00E9c." (with a dot), German as "Dez."; any date text strips.
        assertEquals(List.of("INFO [ne.mi.co.ForgeMod/FORGEMOD]: hello"),
                normalise("[03d\u00E9c.2026 22:01:02.345] [main/INFO] [ne.mi.co.ForgeMod/FORGEMOD]: hello"));
        assertEquals(List.of("WARN [minecraft/DedicatedServer]: x"),
                normalise("[03Dez.2026 22:01:02.345] [Server thread/WARN] [minecraft/DedicatedServer]: x"));
        // A vanilla line is still the vanilla rule's, even when its message starts with a bracket.
        assertEquals(List.of("INFO: [Not Secure] [Server] hi"),
                normalise("[22:01:03] [Server thread/INFO]: [Not Secure] [Server] hi"));
    }

    @Test
    void extraDefaultConfigFileFails() throws IOException {
        write(with.resolve("defaultconfigs/seamkit-server.toml"), "x");
        assertFailsOn(compare(), "config", "defaultconfigs/seamkit-server.toml");
        assertItem(compare(), "config", "differs without=1 with=2");
        write(without.resolve("defaultconfigs/seamkit-server.toml"), "x");
        assertTrue(compare().passed());
    }

    // ---- Polish round: L1 ----

    @Test
    void fileWorkFailureMessageHasNoLocalPath() {
        Path home = dir.resolve("home");
        Path jdk = home.resolve(".gradle").resolve("jdks").resolve("temurin-17");
        Path project = dir.resolve("my project");
        SilentRunCompare.PathNormaliser paths = SilentRunCompare.PathNormaliser.forMessages(project, home, jdk, true);
        Path mod = project.resolve("forge").resolve("build").resolve("silentcheck").resolve("with").resolve("x.jar");
        Path cached = home.resolve(".gradle").resolve("caches").resolve("y.jar");
        // As the tasks get it: a file-system failure, here wrapped the way a stream walk wraps it.
        String message = paths.describe(new UncheckedIOException(new FileSystemException(mod.toString(),
                cached.toString(), "copy failed, java is " + jdk.resolve("bin").resolve("java"))));
        String slashed = message.replace('\\', '/');
        assertEquals("FileSystemException: <project>/forge/build/silentcheck/with/x.jar -> "
                + "<home>/.gradle/caches/y.jar: copy failed, java is <jdk>/bin/java", slashed);
        for (String local : List.of(dir.toString(), dir.toString().replace('\\', '/'), "my project")) {
            assertFalse(message.contains(local), message);
        }
    }
}
