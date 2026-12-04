package seamkit.build;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.jvm.toolchain.JavaLauncher;

/**
 * silentCheck (CLAUDE.md, "Silent-when-unused check"; R234): boots the loader's installed dedicated server twice, from
 * fresh copies of the template, once with the helper mod {@code seamkit_silentcheck} (and the loader's
 * {@link #getExtraMods() extra mods}) and once with the kit's production jar as well, then compares what the helper
 * dumped ({@link SilentRunCompare}), writes {@code report.txt} into {@link #getWorkDir()}, prints a summary, and fails
 * on any difference or failed guard. Each server gets {@link #getTimeoutSeconds()}; on timeout it is killed with
 * every process it started. The task never counts as up to date.
 */
public abstract class SilentCheckTask extends DefaultTask {
    /** The run names, in the order they run. */
    private static final List<String> RUNS = List.of("without", "with");

    /** How many differing lines per item the console summary shows; the report has them all. */
    private static final int SUMMARY_LINES = 50;

    /** {@code forge} or {@code fabric}. */
    @Input
    public abstract Property<String> getLoader();

    /** The complete server template (made by the loader's install task). */
    @Internal
    public abstract DirectoryProperty getTemplateDir();

    /** The kit's production jar. */
    @InputFile
    @PathSensitive(PathSensitivity.NAME_ONLY)
    public abstract RegularFileProperty getKitJar();

    /** The helper mod's production jar. */
    @InputFile
    @PathSensitive(PathSensitivity.NAME_ONLY)
    public abstract RegularFileProperty getHelperJar();

    /** Mods both runs get besides the helper (Fabric API on Fabric). */
    @InputFiles
    @PathSensitive(PathSensitivity.NAME_ONLY)
    public abstract ConfigurableFileCollection getExtraMods();

    /** The arguments after the {@code java} executable, the same for both runs. */
    @Input
    public abstract ListProperty<String> getLaunchArgs();

    /** {@code -Pseamkit.silentcheck.omitKit}: leaves the kit out of the {@code with} run, to prove the guard. */
    @Input
    public abstract Property<Boolean> getOmitKit();

    /** How long each server may run. */
    @Input
    public abstract Property<Integer> getTimeoutSeconds();

    /** The Java 17 toolchain launcher the servers run with. */
    @Nested
    public abstract Property<JavaLauncher> getJavaLauncher();

    /** {@code build/silentcheck}: the run directories and the report. */
    @Internal
    public abstract DirectoryProperty getWorkDir();

    /** Paths in messages are relative to this directory: the root project's. */
    @Internal
    public abstract DirectoryProperty getBaseDirectory();

    /** Never up to date: every invocation boots the servers again. */
    public SilentCheckTask() {
        getOutputs().upToDateWhen(task -> false);
    }

    /**
     * Runs both servers, compares them, writes the report and fails on any difference or failed guard. A run whose
     * server could not be started counts as {@code exit=none}; an interrupted run cancels the check at once. A failed
     * file operation (run directories, mods, report) fails the task with a message whose paths went through
     * {@link SilentRunCompare.PathNormaliser#forMessages}; the original exception is not attached, because Gradle
     * would print its message, raw paths and all.
     */
    @TaskAction
    public void check() {
        String loader = getLoader().get();
        JavaLauncher launcher = getJavaLauncher().get();
        SilentRunCompare.Env env = new SilentRunCompare.Env(Path.of(System.getProperty("user.home")),
                launcher.getMetadata().getInstallationPath().getAsFile().toPath(), File.separatorChar == '\\');
        Path base = getBaseDirectory().get().getAsFile().toPath();
        try {
            runAndCompare(loader, launcher, env, base);
        } catch (IOException | UncheckedIOException e) {
            throw new GradleException("silentCheck " + loader + ": a file operation failed: "
                    + SilentRunCompare.PathNormaliser.forMessages(base, env.home(), env.jdk(), env.ignoreCase())
                            .describe(e));
        }
    }

    /** The work of {@link #check()}: both runs, the comparison, the report and the verdict. */
    private void runAndCompare(String loader, JavaLauncher launcher, SilentRunCompare.Env env, Path base)
            throws IOException {
        Path template = getTemplateDir().get().getAsFile().toPath();
        Path work = getWorkDir().get().getAsFile().toPath();
        Files.createDirectories(work);
        Path report = work.resolve("report.txt");
        Files.deleteIfExists(report);
        String java = launcher.getExecutablePath().getAsFile().getAbsolutePath();

        List<SilentRunCompare.Run> runs = new ArrayList<>();
        for (String name : RUNS) {
            Path run = work.resolve(name);
            List<Path> mods = new ArrayList<>();
            mods.add(getHelperJar().get().getAsFile().toPath());
            for (File extra : getExtraMods().getFiles()) {
                mods.add(extra.toPath());
            }
            if (name.equals("with") && !getOmitKit().get()) {
                mods.add(getKitJar().get().getAsFile().toPath());
            }
            SilentServerSetup.prepare(template, run, SilentServerSetup.runFiles(loader.equals("forge")), mods);
            List<String> command = new ArrayList<>();
            command.add(java);
            command.addAll(getLaunchArgs().get());
            long start = System.nanoTime();
            String exit;
            try {
                exit = ServerProcess.run(command, run, run.resolve("console.txt"),
                        Duration.ofSeconds(getTimeoutSeconds().get()));
            } catch (IOException e) {
                // Only a process that could not be started; its message goes through the log's path rule too.
                getLogger().error("silentCheck {}: run {} did not start: {}", loader, name, SilentRunCompare
                        .PathNormaliser.of(run, env.home(), env.jdk(), env.ignoreCase()).apply(e.getMessage()));
                exit = "none";
            } catch (ServerProcess.CancelledException e) {
                // Interrupted (the build was cancelled): the server is already killed. No further run, no compare.
                throw new GradleException("silentCheck " + loader + ": cancelled during run " + name
                        + "; nothing was compared and no report was written.", e);
            }
            getLogger().lifecycle("silentCheck {}: run {} ended with exit={} after {} s ({} mods)", loader, name,
                    exit, Duration.ofNanos(System.nanoTime() - start).toSeconds(), mods.size());
            runs.add(new SilentRunCompare.Run(name, run, exit));
        }

        SilentRunCompare.Result result = SilentRunCompare.compare(loader, runs.get(0), runs.get(1), env,
                getKitJar().get().getAsFile().toPath());
        Files.writeString(report, result.text(), StandardCharsets.UTF_8);
        getLogger().lifecycle(result.summary(SUMMARY_LINES));
        String reportName = base.relativize(report).toString().replace('\\', '/');
        if (!result.passed()) {
            throw new GradleException("silentCheck " + loader + " failed on: " + String.join(", ",
                    result.failures()) + ". See " + reportName + ".");
        }
        getLogger().lifecycle("silentCheck {}: PASS, report in {}", loader, reportName);
    }
}
