package seamkit.build;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.jvm.toolchain.JavaLauncher;

/**
 * Installs a dedicated server template for silentCheck (R223), once: {@link ServerTemplate} reuses a complete
 * template and otherwise installs into a temporary sibling directory that becomes the template only when the install
 * is complete. The installer is a plain Java jar, run with {@link #getJavaLauncher()} in its own working directory
 * ({@code <template>.installer}, beside the template), so a log it writes there never lands elsewhere. After a
 * successful install that directory is deleted; after a failed one it stays, for a look at the installer's own log,
 * until the next install attempt, which deletes it first. The installer's console output goes to
 * {@link #getLogFile()}. Messages name files by file name, or by their path relative to {@link #getBaseDirectory()};
 * a failed file operation fails the task with its message's paths replaced as in
 * {@link SilentRunCompare.PathNormaliser#forMessages}; the original exception is not attached, because Gradle
 * would print its message, raw paths and all.
 *
 * <p>The template is not a declared output (it holds thousands of files); the task always runs and decides by the
 * template's marker.
 */
public abstract class InstallServerTemplateTask extends DefaultTask {
    /** The text in {@link #getInstallerArgs()} that stands for the directory to install into. */
    public static final String DIR = "{dir}";

    /** How long an install may take before it is killed. */
    private static final Duration TIMEOUT = Duration.ofMinutes(20);

    /** The installer jar: exactly one file. */
    @InputFiles
    @PathSensitive(PathSensitivity.NAME_ONLY)
    public abstract ConfigurableFileCollection getInstaller();

    /** The installer's arguments; {@value #DIR} is replaced with the absolute install directory. */
    @Input
    public abstract ListProperty<String> getInstallerArgs();

    /** Paths (relative, {@code /}-separated) that a complete install must have created. */
    @Input
    public abstract ListProperty<String> getRequiredFiles();

    /** The template directory; its name carries the versions. */
    @Internal
    public abstract DirectoryProperty getTemplateDir();

    /** The Java 17 toolchain launcher the installer runs with. */
    @Nested
    public abstract Property<JavaLauncher> getJavaLauncher();

    /** Where the installer's console output goes. */
    @Internal
    public abstract RegularFileProperty getLogFile();

    /** Paths in messages are relative to this directory: the root project's. */
    @Internal
    public abstract DirectoryProperty getBaseDirectory();

    /** Always runs: whether there is work is the template marker's call. */
    public InstallServerTemplateTask() {
        getOutputs().upToDateWhen(task -> false);
    }

    /**
     * Installs the template unless a complete one is there, and logs which of the two happened. An installer that
     * fails, and a failed file operation, fail the task.
     */
    @TaskAction
    public void install() {
        JavaLauncher launcher = getJavaLauncher().get();
        Path base = getBaseDirectory().get().getAsFile().toPath();
        Path template = getTemplateDir().get().getAsFile().toPath();
        File installer = getInstaller().getSingleFile();
        Path log = getLogFile().get().getAsFile().toPath();
        long start = System.nanoTime();
        boolean installed;
        try {
            Files.createDirectories(log.getParent());
            installed = ServerTemplate.ensure(template, getRequiredFiles().get(), dir -> {
                Path work = dir.resolveSibling(template.getFileName() + ".installer");
                ServerTemplate.deleteRecursively(work);
                Files.createDirectories(work);
                List<String> command = new ArrayList<>();
                command.add(launcher.getExecutablePath().getAsFile().getAbsolutePath());
                command.add("-jar");
                command.add(installer.getAbsolutePath());
                for (String arg : getInstallerArgs().get()) {
                    command.add(arg.replace(DIR, dir.toAbsolutePath().toString()));
                }
                String exit = ServerProcess.run(command, work, log, TIMEOUT);
                if (!"0".equals(exit)) {
                    throw new GradleException("The server installer " + installer.getName() + " ended with exit="
                            + exit + "; its output is in " + base.relativize(log).toString().replace('\\', '/')
                            + ".");
                }
                ServerTemplate.deleteRecursively(work);
            });
        } catch (IOException | UncheckedIOException e) {
            throw new GradleException(getPath() + ": a file operation failed: "
                    + SilentRunCompare.PathNormaliser.forMessages(base, Path.of(System.getProperty("user.home")),
                            launcher.getMetadata().getInstallationPath().getAsFile().toPath(),
                            File.separatorChar == '\\').describe(e));
        }
        if (installed) {
            long seconds = Duration.ofNanos(System.nanoTime() - start).toSeconds();
            getLogger().lifecycle("{}: installed the server template {} ({} MB) in {} s", getPath(),
                    template.getFileName(), size(template) / (1024 * 1024), seconds);
        } else {
            getLogger().lifecycle("{}: reusing the server template {}", getPath(), template.getFileName());
        }
    }

    private static long size(Path root) {
        try (Stream<Path> walk = Files.walk(root)) {
            return walk.filter(Files::isRegularFile).mapToLong(p -> p.toFile().length()).sum();
        } catch (IOException e) {
            throw new GradleException("Cannot measure " + root.getFileName() + ": "
                    + e.getClass().getSimpleName() + ".");
        }
    }
}
