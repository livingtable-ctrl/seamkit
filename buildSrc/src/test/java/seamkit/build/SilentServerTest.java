package seamkit.build;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The parts of silentCheck that set up and run a server: the template install (ServerTemplate), the run directory
 * (SilentServerSetup) and the process with its timeout (ServerProcess). The processes here are small Java programs
 * run from source by the test's own JVM.
 */
class SilentServerTest {
    @TempDir
    Path dir;

    // ---- ServerTemplate ----

    @Test
    void installWritesMarkerLastAndRenames() throws IOException {
        Path template = dir.resolve("templates/forge-1.20.1-47.1.3");
        List<String> seen = new ArrayList<>();
        boolean installed = ServerTemplate.ensure(template, List.of("run.sh"), tmp -> {
            seen.add(tmp.getFileName().toString());
            assertFalse(Files.exists(tmp.resolve(ServerTemplate.MARKER)));
            assertFalse(Files.exists(template));
            Files.writeString(tmp.resolve("run.sh"), "x");
        });
        assertTrue(installed);
        assertEquals(List.of("forge-1.20.1-47.1.3.tmp"), seen);
        assertTrue(ServerTemplate.isComplete(template));
        assertTrue(Files.exists(template.resolve("run.sh")));
        assertFalse(Files.exists(dir.resolve("templates/forge-1.20.1-47.1.3.tmp")));
    }

    @Test
    void completeTemplateIsReused() throws IOException {
        Path template = dir.resolve("fabric-1.20.1-0.20.1");
        ServerTemplate.ensure(template, List.of(), tmp -> Files.writeString(tmp.resolve("a"), "1"));
        boolean again = ServerTemplate.ensure(template, List.of(), tmp -> {
            throw new AssertionError("a complete template must not be installed again");
        });
        assertFalse(again);
        assertEquals("1", Files.readString(template.resolve("a")));
    }

    @Test
    void incompleteTemplateIsReplaced() throws IOException {
        Path template = dir.resolve("t");
        Files.createDirectories(template);
        Files.writeString(template.resolve("stale"), "x");
        // A leftover temp dir from a killed install is cleared too.
        Files.createDirectories(dir.resolve("t.tmp"));
        Files.writeString(dir.resolve("t.tmp/half"), "x");
        assertTrue(ServerTemplate.ensure(template, List.of(), tmp -> {
            assertFalse(Files.exists(tmp.resolve("half")));
            Files.writeString(tmp.resolve("fresh"), "y");
        }));
        assertFalse(Files.exists(template.resolve("stale")));
        assertTrue(Files.exists(template.resolve("fresh")));
    }

    @Test
    void failedInstallLeavesNoTemplate() {
        Path template = dir.resolve("t");
        assertThrows(IOException.class, () -> ServerTemplate.ensure(template, List.of(), tmp -> {
            Files.writeString(tmp.resolve("half"), "x");
            throw new IOException("installer exited 1");
        }));
        assertFalse(ServerTemplate.isComplete(template));
        assertFalse(Files.exists(template));
    }

    @Test
    void missingRequiredFileFails() {
        Path template = dir.resolve("t");
        IOException e = assertThrows(IOException.class, () -> ServerTemplate.ensure(template,
                List.of("libraries/net/minecraftforge/forge/1.20.1-47.1.3/win_args.txt"),
                tmp -> Files.writeString(tmp.resolve("run.bat"), "x")));
        assertTrue(e.getMessage().contains("win_args.txt"), e.getMessage());
        assertFalse(Files.exists(template));
    }

    // ---- SilentServerSetup ----

    @Test
    void runDirIsFreshCopyWithoutMarker() throws IOException {
        Path template = dir.resolve("template");
        ServerTemplate.ensure(template, List.of(), tmp -> {
            Files.createDirectories(tmp.resolve("libraries/a"));
            Files.writeString(tmp.resolve("libraries/a/b.jar"), "lib");
        });
        Path run = dir.resolve("build/silentcheck/with");
        Files.createDirectories(run.resolve("world"));
        Files.writeString(run.resolve("world/level.dat"), "old");
        Path kit = Files.writeString(dir.resolve("seamkit.jar"), "kit");
        Path helper = Files.writeString(dir.resolve("helper.jar"), "helper");
        SilentServerSetup.prepare(template, run, Map.of("eula.txt", "eula=true\n"), List.of(helper, kit));
        assertEquals(List.of("eula.txt", "libraries/a/b.jar", "mods/helper.jar", "mods/seamkit.jar"), files(run));
        assertEquals("lib", Files.readString(run.resolve("libraries/a/b.jar")));
    }

    @Test
    void runFilesAreTheRuling() {
        Map<String, String> fabric = SilentServerSetup.runFiles(false);
        assertEquals(List.of("eula.txt", "server.properties"), new ArrayList<>(fabric.keySet()));
        assertEquals("eula=true\n", fabric.get("eula.txt"));
        List<String> properties = List.of(fabric.get("server.properties").split("\n"));
        assertEquals(List.of("online-mode=false", "level-type=minecraft\\:flat", "level-seed=seamkit",
                "generate-structures=false", "spawn-protection=0", "max-tick-time=-1", "enable-rcon=false",
                "enable-query=false", "spawn-monsters=false", "spawn-animals=false", "spawn-npcs=false",
                "server-port=0", "server-ip=127.0.0.1", "view-distance=2", "simulation-distance=2",
                "sync-chunk-writes=true"), properties);
        Map<String, String> forge = SilentServerSetup.runFiles(true);
        assertEquals(List.of("eula.txt", "server.properties", "config/fml.toml"), new ArrayList<>(forge.keySet()));
        assertEquals("versionCheck = false\n", forge.get("config/fml.toml"));
        assertEquals(fabric.get("server.properties"), forge.get("server.properties"));
    }

    @Test
    void duplicateModNameFails() throws IOException {
        Path template = dir.resolve("template");
        ServerTemplate.ensure(template, List.of(), tmp -> { });
        Path a = Files.createDirectories(dir.resolve("a")).resolve("x.jar");
        Path b = Files.createDirectories(dir.resolve("b")).resolve("x.jar");
        Files.writeString(a, "a");
        Files.writeString(b, "b");
        assertThrows(IOException.class, () -> SilentServerSetup.prepare(template, dir.resolve("run"),
                new LinkedHashMap<>(), List.of(a, b)));
    }

    private static List<String> files(Path root) throws IOException {
        try (Stream<Path> walk = Files.walk(root)) {
            return walk.filter(Files::isRegularFile)
                    .map(p -> root.relativize(p).toString().replace('\\', '/'))
                    .sorted()
                    .collect(Collectors.toList());
        }
    }

    // ---- ServerProcess ----

    private Path program(String name, String body) throws IOException {
        Path source = dir.resolve(name + ".java");
        Files.writeString(source, "public class " + name + " { public static void main(String[] args) "
                + "throws Exception { " + body + " } }", StandardCharsets.UTF_8);
        return source;
    }

    private static String java() {
        return ProcessHandle.current().info().command().orElseThrow();
    }

    @Test
    void exitCodeAndOutputAreKept() throws IOException {
        Path source = program("Exit3", "System.out.println(\"hello \" + new java.io.File(\".\").getCanonicalFile()"
                + ".getName()); System.exit(3);");
        Path work = Files.createDirectories(dir.resolve("work"));
        Path console = dir.resolve("console.txt");
        String exit = ServerProcess.run(List.of(java(), source.toString()), work, console, Duration.ofMinutes(2));
        assertEquals("3", exit);
        assertTrue(Files.readString(console).contains("hello work"), Files.readString(console));
    }

    @Test
    void timeoutKillsProcessAndChildren() throws IOException, InterruptedException {
        Path child = program("Sleeper", "Thread.sleep(120_000);");
        Path pidFile = dir.resolve("child.pid");
        Path parent = program("Parent", "Process p = new ProcessBuilder(\"" + java().replace("\\", "\\\\")
                + "\", \"" + child.toString().replace("\\", "\\\\") + "\").start(); "
                + "java.nio.file.Files.writeString(java.nio.file.Path.of(\"" + pidFile.toString().replace("\\", "\\\\")
                + "\"), Long.toString(p.pid())); Thread.sleep(120_000);");
        long start = System.nanoTime();
        String exit = ServerProcess.run(List.of(java(), parent.toString()), dir, dir.resolve("console.txt"),
                Duration.ofSeconds(20));
        assertEquals("timeout", exit);
        assertTrue(Duration.ofNanos(System.nanoTime() - start).toSeconds() < 60);
        assertTrue(Files.exists(pidFile), "the parent never started its child");
        Optional<ProcessHandle> handle = ProcessHandle.of(Long.parseLong(Files.readString(pidFile).trim()));
        if (handle.isPresent()) {
            // Killing is asynchronous: allow it a few seconds, far less than the child's own sleep.
            try {
                handle.get().onExit().get(10, TimeUnit.SECONDS);
            } catch (TimeoutException | InterruptedException | ExecutionException e) {
                fail("the child is still running 10 s after the timeout");
            }
        }
        deleteWhenReleased(dir.resolve("console.txt"));
    }

    // ---- Fix round 2: M1, L-a, I-d ----

    /** Waits up to a minute for a program to write its pid into {@code file}, and returns it. */
    private static long awaitPid(Path file) throws IOException, InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.MINUTES.toNanos(1);
        while (System.nanoTime() < deadline) {
            if (Files.exists(file)) {
                String text = Files.readString(file).trim();
                if (text.endsWith(";")) {
                    return Long.parseLong(text.substring(0, text.length() - 1));
                }
            }
            Thread.sleep(100);
        }
        throw new AssertionError("no pid in " + file.getFileName() + " after a minute");
    }

    /** A program that writes {@code <its pid>;} into {@code pidFile}, then sleeps two minutes. */
    private Path pidSleeper(String name, Path pidFile) throws IOException {
        return program(name, "java.nio.file.Files.writeString(java.nio.file.Path.of(\""
                + pidFile.toString().replace("\\", "\\\\") + "\"), ProcessHandle.current().pid() + \";\"); "
                + "Thread.sleep(120_000);");
    }

    /** Fails unless the process {@code pid} is gone within ten seconds; kills it first if it is not. */
    private static void assertGone(long pid, String what) {
        Optional<ProcessHandle> handle = ProcessHandle.of(pid);
        if (handle.isEmpty()) {
            return;
        }
        try {
            handle.get().onExit().get(10, TimeUnit.SECONDS);
        } catch (TimeoutException | InterruptedException | ExecutionException e) {
            handle.get().destroyForcibly();
            fail(what + " is still running 10 s later");
        }
    }

    /**
     * Deletes {@code files}, retrying for up to 30 s: Windows may keep a killed process's output file open for a
     * moment after the process has ended, and the temporary directory's cleanup would then fail.
     */
    private static void deleteWhenReleased(Path... files) throws IOException, InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        for (Path file : files) {
            while (true) {
                try {
                    Files.deleteIfExists(file);
                    break;
                } catch (FileSystemException e) {
                    if (System.nanoTime() > deadline) {
                        throw e;
                    }
                    Thread.sleep(200);
                }
            }
        }
    }

    @Test
    void interruptedRunStopsTheCheck() throws Exception {
        Path pidFile = dir.resolve("sleeper.pid");
        Path sleeper = pidSleeper("InterruptedSleeper", pidFile);
        AtomicReference<Throwable> thrown = new AtomicReference<>();
        AtomicReference<String> exit = new AtomicReference<>();
        AtomicBoolean stillInterrupted = new AtomicBoolean();
        Thread runner = new Thread(() -> {
            try {
                exit.set(ServerProcess.run(List.of(java(), sleeper.toString()), dir, dir.resolve("console.txt"),
                        Duration.ofMinutes(2)));
            } catch (Throwable t) {
                thrown.set(t);
            }
            stillInterrupted.set(Thread.currentThread().isInterrupted());
        });
        runner.start();
        long pid = awaitPid(pidFile);
        runner.interrupt();
        runner.join(TimeUnit.MINUTES.toMillis(1));
        assertFalse(runner.isAlive(), "the run did not end after the interrupt");
        assertEquals(null, exit.get(), "an interrupted run has no exit code");
        Throwable t = thrown.get();
        // Cancelled, not "did not start": the task maps only an IOException to exit=none.
        assertTrue(t instanceof ServerProcess.CancelledException, () -> "thrown: " + t);
        assertFalse(t instanceof IOException);
        assertTrue(t.getMessage().contains("cancelled"), t.getMessage());
        assertTrue(t.getCause() instanceof InterruptedException);
        assertTrue(stillInterrupted.get(), "the interrupt flag was not restored");
        assertGone(pid, "the interrupted server");
        deleteWhenReleased(dir.resolve("console.txt"));
    }

    @Test
    void startFailureMessageHasNoLocalPath() throws IOException {
        Path work = Files.createDirectories(dir.resolve("run dir"));
        Path missing = dir.resolve("no such jdk").resolve("bin").resolve("java-missing");
        IOException e = assertThrows(IOException.class, () -> ServerProcess.run(List.of(missing.toString(), "-jar",
                "server.jar"), work, dir.resolve("console.txt"), Duration.ofSeconds(30)));
        String message = e.getMessage();
        assertTrue(message.contains("java-missing"), message);
        String home = System.getProperty("user.home");
        for (String local : List.of(dir.toString(), home, dir.getRoot().toString() + dir.getName(0))) {
            assertFalse(message.contains(local), message);
            assertFalse(message.contains(local.replace(java.io.File.separatorChar, '/')), message);
        }
    }

    // ---- Polish round: L1, L2 ----

    @Test
    void startFailureWithOutsideOutputHasNoLocalPath() throws IOException {
        Path work = Files.createDirectories(dir.resolve("run dir"));
        // The output file's directory does not exist, so the start fails on the output, outside the run dir.
        Path output = dir.resolve("elsewhere").resolve("missing dir").resolve("console-out.txt");
        IOException e = assertThrows(IOException.class, () -> ServerProcess.run(List.of(java(), "-version"), work,
                output, Duration.ofSeconds(30)));
        String message = e.getMessage();
        assertTrue(message.contains("console-out.txt"), message);
        String home = System.getProperty("user.home");
        for (String local : List.of(dir.toString(), home, "missing dir", "elsewhere")) {
            assertFalse(message.contains(local), message);
            assertFalse(message.contains(local.replace(java.io.File.separatorChar, '/')), message);
        }
    }

    @Test
    void runDuringShutdownKillsServerAndCancels() throws Exception {
        Path pidFile = dir.resolve("late.pid");
        Path server = pidSleeper("LateSleeper", pidFile);
        Path result = dir.resolve("result.txt");
        // A JVM (standing in for Gradle) starts a server from its own shutdown hook, when no hook can be added.
        Path gradle = program("ShuttingDownGradle", "Runtime.getRuntime().addShutdownHook(new Thread(() -> { "
                + "String outcome; try { outcome = \"exit=\" + seamkit.build.ServerProcess.run("
                + "java.util.List.of(args[0], args[1]), java.nio.file.Path.of(\".\"), java.nio.file.Path.of(args[3]), "
                + "java.time.Duration.ofMinutes(2)); } catch (Throwable t) { outcome = t.getClass().getName() + \" \" "
                + "+ t.getMessage(); } try { java.nio.file.Files.writeString(java.nio.file.Path.of(args[4]), "
                + "outcome); } catch (Exception e) { } })); System.exit(0);");
        String classes = Path.of(ServerProcess.class.getProtectionDomain().getCodeSource().getLocation().toURI())
                .toString();
        String exit = ServerProcess.run(List.of(java(), "-cp", classes, gradle.toString(), java(), server.toString(),
                pidFile.toString(), dir.resolve("server-console.txt").toString(), result.toString()), dir,
                dir.resolve("console.txt"), Duration.ofMinutes(2));
        String outcome = Files.exists(result) ? Files.readString(result) : "no result";
        boolean cancelled = outcome.startsWith(ServerProcess.CancelledException.class.getName() + " ");
        if (!cancelled) {
            // The server was left running: stop it, so its open output file does not outlive the test.
            ProcessHandle.of(awaitPid(pidFile)).ifPresent(ProcessHandle::destroyForcibly);
        } else if (Files.exists(pidFile) && Files.readString(pidFile).trim().endsWith(";")) {
            // It may have been killed before it wrote its pid; if it wrote it, it must be gone.
            assertGone(awaitPid(pidFile), "the server started during shutdown");
        }
        deleteWhenReleased(dir.resolve("console.txt"), dir.resolve("server-console.txt"));
        assertEquals("0", exit);
        assertTrue(cancelled, outcome);
        assertTrue(outcome.contains("cancelled"), outcome);
    }

    @Test
    void jvmExitKillsRunningServer() throws Exception {
        Path pidFile = dir.resolve("server.pid");
        Path server = pidSleeper("OrphanSleeper", pidFile);
        // A JVM (standing in for Gradle) runs the server through ServerProcess and exits while it runs.
        Path gradle = program("ExitingGradle", "java.nio.file.Path pid = java.nio.file.Path.of(args[2]); "
                + "Thread exit = new Thread(() -> { try { while (!java.nio.file.Files.exists(pid) "
                + "|| !java.nio.file.Files.readString(pid).endsWith(\";\")) { Thread.sleep(100); } } "
                + "catch (Exception e) { } System.exit(0); }); exit.setDaemon(true); exit.start(); "
                + "seamkit.build.ServerProcess.run(java.util.List.of(args[0], args[1]), java.nio.file.Path.of(\".\"), "
                + "java.nio.file.Path.of(args[3]), java.time.Duration.ofMinutes(2));");
        String classes = Path.of(ServerProcess.class.getProtectionDomain().getCodeSource().getLocation().toURI())
                .toString();
        String exit = ServerProcess.run(List.of(java(), "-cp", classes, gradle.toString(), java(), server.toString(),
                pidFile.toString(), dir.resolve("server-console.txt").toString()), dir, dir.resolve("console.txt"),
                Duration.ofMinutes(2));
        assertEquals("0", exit, () -> {
            try {
                return Files.readString(dir.resolve("console.txt"));
            } catch (IOException e) {
                return e.toString();
            }
        });
        assertGone(awaitPid(pidFile), "the server of the JVM that exited");
        deleteWhenReleased(dir.resolve("console.txt"), dir.resolve("server-console.txt"));
    }
}
