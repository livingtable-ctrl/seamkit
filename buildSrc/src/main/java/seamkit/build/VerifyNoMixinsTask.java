package seamkit.build;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Properties;
import javax.inject.Inject;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.tasks.Classpath;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.workers.WorkQueue;
import org.gradle.workers.WorkerExecutor;

/**
 * verifyNoMixins: fails the build if any jar the module builds carries a mixin, an access transformer or widener, or
 * a coremod (CLAUDE.md, "No-mixin check"). The root build.gradle registers it on :forge, :fabric and :common and makes
 * {@code check} depend on it. What counts as a finding is {@link NoMixinScanner}'s Javadoc.
 *
 * <p>The scan uses ASM, which runs in a worker with an isolated class loader whose classpath is
 * {@link #getScannerClasspath()}, so buildSrc never puts its own ASM in front of Fabric Loom's. Each scanned jar is
 * also copied with planted faults and rescanned (the self-test), so a scanner that stops catching something fails
 * the build. The report lists every jar that passed, and the task prints it.
 */
public abstract class VerifyNoMixinsTask extends DefaultTask {
    /** Every jar to scan: all of the module's archive tasks, and its shipped jar task named outright. */
    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract ConfigurableFileCollection getJars();

    /** The scanner's runtime classpath: ASM, at {@link #asmNotation()}. */
    @Classpath
    public abstract ConfigurableFileCollection getScannerClasspath();

    /** Jars are named relative to this directory in messages: the module's directory. */
    @Internal
    public abstract DirectoryProperty getBaseDirectory();

    /** One "clean ..." line per scanned jar. */
    @OutputFile
    public abstract RegularFileProperty getReport();

    @Inject
    protected abstract WorkerExecutor getWorkerExecutor();

    /** The ASM dependency notation for the scanner classpath, the version buildSrc compiles against. */
    public static String asmNotation() {
        Properties properties = new Properties();
        try (InputStream in = VerifyNoMixinsTask.class.getResourceAsStream("scanner.properties")) {
            if (in == null) {
                throw new GradleException("buildSrc is missing seamkit/build/scanner.properties.");
            }
            properties.load(in);
        } catch (IOException e) {
            throw new GradleException("Cannot read seamkit/build/scanner.properties.", e);
        }
        String notation = properties.getProperty("asm", "");
        if (!notation.startsWith("org.ow2.asm:asm:") || notation.contains("${")) {
            throw new GradleException("seamkit/build/scanner.properties has no expanded ASM version: '"
                    + notation + "'.");
        }
        return notation;
    }

    @TaskAction
    public void verify() throws IOException {
        WorkQueue queue = getWorkerExecutor().classLoaderIsolation(spec ->
                spec.getClasspath().from(getScannerClasspath()));
        queue.submit(NoMixinScanAction.class, parameters -> {
            parameters.getJars().from(getJars());
            parameters.getBaseDirectory().set(getBaseDirectory());
            parameters.getTemporaryDirectory().set(getTemporaryDir());
            parameters.getReport().set(getReport());
        });
        queue.await();
        List<String> lines = Files.readAllLines(getReport().get().getAsFile().toPath(), StandardCharsets.UTF_8);
        for (String line : lines) {
            getLogger().lifecycle("verifyNoMixins: {}", line);
        }
    }
}
