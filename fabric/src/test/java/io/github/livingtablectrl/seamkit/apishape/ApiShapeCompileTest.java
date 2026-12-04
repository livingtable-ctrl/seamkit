package io.github.livingtablectrl.seamkit.apishape;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Proves that the API-shape compile check can fail. The {@code apishape} source set of {@code common} holds copies of
 * real 1.21 call sites (Bibliocraft Legacy), changed only in their imports and the rows of
 * {@code NOTES/api-differences.md}; {@code :common:compileApishapeJava} compiles them against the kit on every build.
 * This test compiles the same sources with {@code javax.tools} against the test classpath (the kit and Minecraft),
 * once unchanged and once with one kit call renamed, the way a renamed kit method would break a port.
 */
class ApiShapeCompileTest {
    /** The copied file whose kit call the planted fault renames. */
    private static final String TARGET =
            "com/github/minecraftschurlimods/bibliocraft/client/screen/ClipboardScreen.java";
    private static final String CALL = "Components.get(";
    private static final String RENAMED = "Components.getValue(";

    @TempDir
    Path temp;

    @Test
    void unchangedFileCompiles() {
        Result result = compile(copyOfSources(null));
        assertTrue(result.success(), () -> "the unchanged API-shape copies must compile:\n" + result.errors());
        assertEquals(List.of(), result.errors());
    }

    @Test
    void renamedMethodBreaksCompile() {
        // The fault must be real: the target holds the call exactly once, and the unchanged copy compiles.
        String original = read(sourceRoot().resolve(TARGET));
        assertEquals(1, count(original, CALL), () -> TARGET + " must hold exactly one " + CALL);
        Result control = compile(copyOfSources(null));
        assertTrue(control.success(), () -> "control compile failed, so the planted fault proves nothing:\n"
                + control.errors());

        Result result = compile(copyOfSources(original.replace(CALL, RENAMED)));
        assertFalse(result.success(), "renaming Components.get to Components.getValue must break the compile");
        assertEquals(1, result.errors().size(), () -> "expected exactly the renamed call to fail:\n" + result.errors());
        String error = result.errors().get(0);
        assertTrue(error.startsWith(TARGET.substring(TARGET.lastIndexOf('/') + 1) + ":"),
                () -> "the error must be in " + TARGET + ": " + error);
        assertTrue(error.contains("getValue"), () -> "the error must name the renamed method: " + error);
    }

    /** Copies the whole source set into a temporary folder, replacing {@link #TARGET}'s text when one is given. */
    private Path copyOfSources(String targetText) {
        Path from = sourceRoot();
        Path to = temp.resolve(targetText == null ? "unchanged" : "renamed");
        try (Stream<Path> files = Files.walk(from)) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                Path dest = to.resolve(from.relativize(file).toString());
                Files.createDirectories(dest.getParent());
                Files.copy(file, dest);
            }
            if (targetText != null) {
                Files.writeString(to.resolve(TARGET), targetText, StandardCharsets.UTF_8);
            }
            // The JetBrains annotations are compile-only in the mod modules, so the test runtime classpath lacks
            // them. They are not kit API; a source stand-in lets the copies that use @Nullable compile here.
            Path nullable = to.resolve("org/jetbrains/annotations/Nullable.java");
            Files.createDirectories(nullable.getParent());
            Files.writeString(nullable, "package org.jetbrains.annotations;\n"
                    + "@java.lang.annotation.Retention(java.lang.annotation.RetentionPolicy.CLASS)\n"
                    + "public @interface Nullable {}\n", StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return to;
    }

    private Result compile(Path sources) {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        assertNotNull(compiler, "the tests must run on a JDK, not a JRE");
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        List<Path> files;
        // The stand-in must not hide a real annotations jar: use it only where the classpath has none.
        if (getClass().getClassLoader().getResource("org/jetbrains/annotations/Nullable.class") != null) {
            try {
                Files.delete(sources.resolve("org/jetbrains/annotations/Nullable.java"));
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        try (Stream<Path> walk = Files.walk(sources)) {
            files = walk.filter(p -> p.toString().endsWith(".java")).sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        assertFalse(files.isEmpty(), "no API-shape sources found under " + sources);
        Path out = sources.resolveSibling(sources.getFileName() + "-classes");
        List<String> options = List.of("-classpath", System.getProperty("java.class.path"), "-d", out.toString(),
                "-encoding", "UTF-8", "-proc:none", "-implicit:none", "-nowarn");
        boolean success;
        try (StandardJavaFileManager manager =
                compiler.getStandardFileManager(diagnostics, Locale.ROOT, StandardCharsets.UTF_8)) {
            Files.createDirectories(out);
            success = compiler.getTask(null, manager, diagnostics, options, null,
                    manager.getJavaFileObjectsFromPaths(files)).call();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        List<String> errors = new ArrayList<>();
        for (Diagnostic<? extends JavaFileObject> d : diagnostics.getDiagnostics()) {
            if (d.getKind() == Diagnostic.Kind.ERROR) {
                String file = d.getSource() == null ? "?" : Path.of(d.getSource().toUri()).getFileName().toString();
                errors.add(file + ":" + d.getLineNumber() + ": " + d.getMessage(Locale.ROOT));
            }
        }
        return new Result(success, errors);
    }

    /** {@code common/src/apishape/java}, found from the working folder (the Gradle test task runs in fabric). */
    private static Path sourceRoot() {
        Path dir = Path.of("").toAbsolutePath();
        while (dir != null && !Files.isRegularFile(dir.resolve("settings.gradle"))) {
            dir = dir.getParent();
        }
        assertNotNull(dir, "no settings.gradle above " + Path.of("").toAbsolutePath());
        Path root = dir.resolve("common/src/apishape/java");
        assertTrue(Files.isDirectory(root), "missing " + root);
        return root;
    }

    private static String read(Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static int count(String text, String part) {
        int n = 0;
        for (int i = text.indexOf(part); i >= 0; i = text.indexOf(part, i + part.length())) {
            n++;
        }
        return n;
    }

    private record Result(boolean success, List<String> errors) {
        @Override
        public String toString() {
            return errors.stream().collect(Collectors.joining("\n"));
        }
    }
}
