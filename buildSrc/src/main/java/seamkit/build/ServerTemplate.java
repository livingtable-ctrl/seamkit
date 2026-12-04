package seamkit.build;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.List;

/**
 * An installed server, kept as a template that silentCheck copies for each run (R223). A template is complete only
 * when its marker file exists. The install goes into a sibling directory ({@code <name>.tmp}), the marker is written
 * last, and only then is the directory renamed into place, so an install that was killed never looks complete. A
 * complete template is reused as it is; the versions are part of its directory name.
 */
public final class ServerTemplate {
    /** The marker file, written last. Its presence is the only sign of a complete template. */
    public static final String MARKER = ".seamkit-template-complete";

    private ServerTemplate() {}

    /** Installs a server into an empty directory. */
    @FunctionalInterface
    public interface Installer {
        /** Installs into {@code dir}, which exists and is empty. Throws if the install fails. */
        void install(Path dir) throws IOException;
    }

    /** Whether {@code template} is a complete template. */
    public static boolean isComplete(Path template) {
        return Files.isRegularFile(template.resolve(MARKER));
    }

    /**
     * Makes sure {@code template} is a complete template: reuses it if it is, otherwise installs it afresh. After the
     * install every path in {@code required} (relative, {@code /}-separated) must exist, or the install fails and no
     * template is left behind.
     *
     * @return true if it installed, false if it reused a complete template
     */
    public static boolean ensure(Path template, List<String> required, Installer installer) throws IOException {
        if (isComplete(template)) {
            return false;
        }
        Path tmp = template.resolveSibling(template.getFileName() + ".tmp");
        deleteRecursively(tmp);
        Files.createDirectories(tmp);
        try {
            installer.install(tmp);
            for (String path : required) {
                if (!Files.exists(tmp.resolve(path))) {
                    throw new IOException("The server install did not create " + path + ".");
                }
            }
            Files.writeString(tmp.resolve(MARKER), "complete\n", StandardCharsets.UTF_8);
            deleteRecursively(template);
            Files.move(tmp, template);
        } catch (IOException | RuntimeException e) {
            deleteRecursively(tmp);
            throw e;
        }
        return true;
    }

    /** Deletes a file or a directory tree; nothing if it does not exist. */
    static void deleteRecursively(Path root) throws IOException {
        if (!Files.exists(root)) {
            return;
        }
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            /** Deletes the file. */
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            /** Deletes the directory once it is empty; a failure inside it is thrown on. */
            @Override
            public FileVisitResult postVisitDirectory(Path dir, IOException exc) throws IOException {
                if (exc != null) {
                    throw exc;
                }
                Files.delete(dir);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
