package seamkit.build;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.gradle.api.GradleException;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.workers.WorkAction;
import org.gradle.workers.WorkParameters;

/**
 * verifyNoMixins' work, run in the isolated worker class loader that holds ASM (see {@link VerifyNoMixinsTask}).
 * Writes the report only when every jar passed; otherwise the build fails with every finding listed.
 */
public abstract class NoMixinScanAction implements WorkAction<NoMixinScanAction.Parameters> {
    /** What the task hands over. */
    public interface Parameters extends WorkParameters {
        ConfigurableFileCollection getJars();

        DirectoryProperty getBaseDirectory();

        DirectoryProperty getTemporaryDirectory();

        RegularFileProperty getReport();
    }

    @Override
    public void execute() {
        Parameters parameters = getParameters();
        Path base = parameters.getBaseDirectory().get().getAsFile().toPath();
        Path temp = parameters.getTemporaryDirectory().get().getAsFile().toPath();
        Path report = parameters.getReport().get().getAsFile().toPath();
        List<Path> jars = new ArrayList<>();
        for (File jar : parameters.getJars().getFiles()) {
            jars.add(jar.toPath());
        }
        try {
            Files.deleteIfExists(report);
            Files.createDirectories(temp);
            List<String> summary = NoMixinScanner.verify(jars, temp, jar -> display(base, jar));
            Files.createDirectories(report.getParent());
            Files.write(report, summary, StandardCharsets.UTF_8);
        } catch (IllegalStateException e) {
            throw new GradleException(e.getMessage());
        } catch (IOException e) {
            throw new UncheckedIOException(
                    "verifyNoMixins could not prepare its folders or write its report: " + e.getMessage(), e);
        }
    }

    /** The jar relative to the module, or (on another Windows drive, where there is no relative path) its name. */
    static String display(Path base, Path jar) {
        try {
            return base.relativize(jar.toAbsolutePath()).toString().replace(File.separatorChar, '/');
        } catch (IllegalArgumentException e) {
            return jar.getFileName().toString();
        }
    }
}
