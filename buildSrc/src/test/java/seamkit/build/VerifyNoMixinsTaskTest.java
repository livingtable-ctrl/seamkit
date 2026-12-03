package seamkit.build;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * The scan behind verifyNoMixins (NoMixinScanner). Every rule in NoMixinScanner's Javadoc has a planted fault here: a
 * jar built in the test with one plain class, plus exactly one forbidden thing, must fail with a finding that names
 * the entry. The planted jars and classes are built by this test's own helpers, not by the scanner's self-test code.
 */
class VerifyNoMixinsTaskTest {
    private static final String PLAIN = "seamkit_test/Plain.class";
    private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";

    @TempDir
    Path dir;

    @Test
    void cleanJarPasses() throws IOException {
        Path jar = jar("clean.jar", base());
        assertEquals(List.of(), NoMixinScanner.scan(jar, dir));
        List<String> summary = NoMixinScanner.verify(List.of(jar), dir, p -> p.getFileName().toString());
        assertEquals(List.of("clean clean.jar (self-test: 8 of 8 planted faults caught)"), summary);
    }

    @Test
    void plantedMixinConfigFails() throws IOException {
        assertFinding(with("seamkit.mixins.json", "{\"package\": \"a\", \"mixins\": []}"),
                "seamkit.mixins.json", "mixin config");
        assertFinding(with("mixins.seamkit.json", "{}"), "mixins.seamkit.json", "mixin config");
        // Named anything, but shaped like a mixin config.
        assertFinding(with("assets/seamkit/odd.json", "{\"package\": \"a.b\",\n \"client\" : [\"X\"]}"),
                "assets/seamkit/odd.json", "mixin config");
        assertFinding(with("seamkit-refmap.json", "{\"mappings\": {}}"), "seamkit-refmap.json", "mixin refmap");
    }

    @Test
    void plantedAccessWidenerFails() throws IOException {
        assertFinding(with("seamkit.accesswidener", "accessWidener v2 named\n"), "seamkit.accesswidener",
                "access widener");
        assertFinding(with("seamkit.classtweaker", "classTweaker v1 named\n"), "seamkit.classtweaker",
                "access widener");
        // The name alone, with no header (an empty or comment-only file).
        assertFinding(with("seamkit.accesswidener", "# nothing yet\n"), "seamkit.accesswidener",
                "access widener");
        // Any name: the header gives it away.
        assertFinding(with("data/x.txt", "accessWidener\tv1\tnamed\n"), "data/x.txt", "access widener");
        assertFinding(with("data/y.txt", "classTweaker v1 named\n"), "data/y.txt", "access widener");
    }

    @Test
    void plantedMixinAnnotationFails() throws IOException {
        assertFinding(withBytes("seamkit_test/M.class", annotatedClass("seamkit_test/M", MIXIN, false)),
                "seamkit_test/M.class", "@org.spongepowered.asm.mixin.Mixin");
        // Runtime-visible, and another annotation from the mixin package.
        assertFinding(withBytes("seamkit_test/V.class", annotatedClass("seamkit_test/V", MIXIN, true)),
                "seamkit_test/V.class", "@org.spongepowered.asm.mixin.Mixin");
        assertFinding(withBytes("seamkit_test/P.class",
                annotatedClass("seamkit_test/P", "Lorg/spongepowered/asm/mixin/Pseudo;", false)),
                "seamkit_test/P.class", "@org.spongepowered.asm.mixin.Pseudo");
        // A multi-release copy is scanned too.
        assertFinding(withBytes("META-INF/versions/17/seamkit_test/M.class",
                annotatedClass("seamkit_test/M", MIXIN, false)),
                "META-INF/versions/17/seamkit_test/M.class", "Mixin");
    }

    @Test
    void plantedMixinApiReferenceFails() throws IOException {
        // A method-level injector annotation, with no @Mixin on the class.
        ClassWriter injector = new ClassWriter(0);
        injector.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "seamkit_test/I", null, "java/lang/Object", null);
        MethodVisitor method = injector.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "m", "()V", null, null);
        method.visitAnnotation("Lorg/spongepowered/asm/mixin/injection/Inject;", false).visitEnd();
        method.visitEnd();
        injector.visitEnd();
        assertFinding(withBytes("seamkit_test/I.class", injector.toByteArray()), "seamkit_test/I.class",
                "references the Mixin API");
        // A call that adds a mixin config at run time.
        ClassWriter caller = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        caller.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "seamkit_test/C", null, "java/lang/Object", null);
        MethodVisitor code = caller.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "m", "()V", null, null);
        code.visitCode();
        code.visitLdcInsn("a.mixins.json");
        code.visitMethodInsn(Opcodes.INVOKESTATIC, "org/spongepowered/asm/mixin/Mixins", "addConfiguration",
                "(Ljava/lang/String;)V", false);
        code.visitInsn(Opcodes.RETURN);
        code.visitMaxs(0, 0);
        code.visitEnd();
        caller.visitEnd();
        assertFinding(withBytes("seamkit_test/C.class", caller.toByteArray()), "seamkit_test/C.class",
                "references the Mixin API");
    }

    @Test
    void plainAnnotationPasses() throws IOException {
        Path jar = jar("plain-annotation.jar", withBytes("seamkit_test/D.class",
                annotatedClass("seamkit_test/D", "Ljava/lang/Deprecated;", true)));
        assertEquals(List.of(), NoMixinScanner.scan(jar, dir));
    }

    @Test
    void plantedMixinPluginInterfaceFails() throws IOException {
        assertFinding(withBytes("seamkit_test/Plugin.class", implementing("seamkit_test/Plugin",
                "org/spongepowered/asm/mixin/extensibility/IMixinConfigPlugin")),
                "seamkit_test/Plugin.class", "mixin type org.spongepowered.asm.mixin.extensibility");
    }

    @Test
    void plantedMixinSuperclassFails() throws IOException {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "seamkit_test/S", null,
                "org/spongepowered/asm/mixin/transformer/ext/Base", null);
        writer.visitEnd();
        assertFinding(withBytes("seamkit_test/S.class", writer.toByteArray()), "seamkit_test/S.class",
                "extends or implements mixin type org.spongepowered.asm.mixin.transformer.ext.Base");
    }

    @Test
    void plantedManifestMixinConfigsFails() throws IOException {
        assertFinding(with("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\nMixinConfigs: seamkit.mixins.json\r\n"),
                "META-INF/MANIFEST.MF", "MixinConfigs");
        assertFinding(with("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\nFMLAT: seamkit_at.cfg\r\n"),
                "META-INF/MANIFEST.MF", "FMLAT");
        // Attribute names are not case-sensitive, and a per-entry section counts too.
        assertFinding(with("META-INF/MANIFEST.MF",
                "Manifest-Version: 1.0\r\n\r\nName: a/B.class\r\nmixinconnector: a.C\r\n"),
                "META-INF/MANIFEST.MF", "MixinConnector");
        assertFinding(with("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\nFMLCorePlugin: a.B\r\n"),
                "META-INF/MANIFEST.MF", "FMLCorePlugin");
        // A manifest that cannot be parsed is a finding, not a pass.
        assertFinding(with("META-INF/MANIFEST.MF", "Manifest-Version: 1.0\r\nno colon on this line\r\n"),
                "META-INF/MANIFEST.MF", "manifest cannot be read");
    }

    @Test
    void cleanManifestAndModFilesPass() throws IOException {
        Map<String, byte[]> entries = base();
        entries.put("META-INF/MANIFEST.MF", utf8("Manifest-Version: 1.0\r\nAutomatic-Module-Name: a.b\r\n"));
        entries.put("fabric.mod.json", utf8("{\"schemaVersion\": 1, \"id\": \"seamkit\", \"entrypoints\": "
                + "{\"main\": [\"a.B\"]}, \"custom\": {\"modmenu\": {}}}"));
        entries.put("META-INF/mods.toml", utf8("modLoader=\"javafml\"\n[[mods]]\nmodId=\"seamkit\"\n"
                + "[[dependencies.seamkit]]\nmodId=\"forge\"\n"));
        entries.put("pack.mcmeta", utf8("{\"pack\": {\"description\": \"x\", \"pack_format\": 15}}"));
        assertEquals(List.of(), NoMixinScanner.scan(jar("clean-mod.jar", entries), dir));
    }

    @Test
    void plantedFabricModJsonMixinsKeyFails() throws IOException {
        assertFinding(with("fabric.mod.json", "{\"schemaVersion\": 1, \"mixins\" : [\"seamkit.mixins.json\"]}"),
                "fabric.mod.json", "\"mixins\"");
        assertFinding(with("fabric.mod.json", "{\"entrypoints\": {\"mm:early_risers\": [\"a.B\"]}}"),
                "fabric.mod.json", "\"mm:early_risers\"");
    }

    @Test
    void plantedFabricModJsonAccessWidenerKeyFails() throws IOException {
        assertFinding(with("fabric.mod.json", "{\"schemaVersion\": 1, \"accessWidener\": \"seamkit.aw\"}"),
                "fabric.mod.json", "\"accessWidener\"");
    }

    @Test
    void plantedQuiltAndModsTomlKeysFail() throws IOException {
        assertFinding(with("quilt.mod.json", "{\"mixin\": \"a.json\"}"), "quilt.mod.json", "\"mixin\"");
        assertFinding(with("quilt.mod.json", "{\"access_widener\": \"a.aw\"}"), "quilt.mod.json",
                "\"access_widener\"");
        assertFinding(with("META-INF/mods.toml", "modLoader=\"javafml\"\n[[mixins]]\nconfig=\"a.json\"\n"),
                "META-INF/mods.toml", "[[mixins]]");
        assertFinding(with("META-INF/neoforge.mods.toml", "  [[ accessTransformers ]]\nfile=\"a.cfg\"\n"),
                "META-INF/neoforge.mods.toml", "[[accessTransformers]]");
    }

    @Test
    void plantedAccessTransformerFails() throws IOException {
        assertFinding(with("META-INF/accesstransformer.cfg", "public a.B\n"), "META-INF/accesstransformer.cfg",
                "access transformer");
        assertFinding(with("META-INF/seamkit_at.cfg", "public a.B\n"), "META-INF/seamkit_at.cfg",
                "access transformer");
    }

    @Test
    void plantedCoremodFails() throws IOException {
        assertFinding(with("META-INF/coremods.json", "{\"x\": \"x.js\"}"), "META-INF/coremods.json", "coremod");
        assertFinding(with("META-INF/services/cpw.mods.modlauncher.api.ITransformationService", "a.B\n"),
                "META-INF/services/cpw.mods.modlauncher.api.ITransformationService", "launch-time service");
        assertFinding(with("META-INF/services/org.spongepowered.asm.service.IMixinService", "a.B\n"),
                "META-INF/services/org.spongepowered.asm.service.IMixinService", "launch-time service");
        assertFinding(withBytes("seamkit_test/T.class", implementing("seamkit_test/T",
                "cpw/mods/modlauncher/api/ITransformationService")),
                "seamkit_test/T.class", "coremod: implements cpw.mods.modlauncher.api.ITransformationService");
        assertFinding(with("META-INF/services/cpw.mods.modlauncher.serviceapi.ILaunchPluginService", "a.B\n"),
                "META-INF/services/cpw.mods.modlauncher.serviceapi.ILaunchPluginService", "launch-time service");
        for (String service : List.of("cpw.mods.modlauncher.serviceapi.ITransformerDiscoveryService",
                "net.minecraftforge.forgespi.locating.IModLocator",
                "net.minecraftforge.forgespi.locating.IDependencyLocator")) {
            assertFinding(with("META-INF/services/" + service, "a.B\n"), "META-INF/services/" + service,
                    "launch-time service");
        }
        assertFinding(withBytes("seamkit_test/L.class", implementing("seamkit_test/L",
                "cpw/mods/modlauncher/serviceapi/ILaunchPluginService")),
                "seamkit_test/L.class", "coremod: implements cpw.mods.modlauncher.serviceapi.ILaunchPluginService");
    }

    @Test
    void upperCaseNamesFail() throws IOException {
        assertFinding(with("SEAMKIT.MIXINS.JSON", "{}"), "SEAMKIT.MIXINS.JSON", "mixin config");
        assertFinding(with("Seamkit.AccessWidener", "x\n"), "Seamkit.AccessWidener", "access widener");
        assertFinding(with("meta-inf/AccessTransformer.cfg", "x\n"), "meta-inf/AccessTransformer.cfg",
                "access transformer");
    }

    @Test
    void plantedMixinAnnotationInNestedJarFails() throws IOException {
        byte[] inner = zipBytes(Map.of("in/M.class", annotatedClass("in/M", MIXIN, false)));
        assertFinding(withBytes("META-INF/jars/inner.jar", inner), "META-INF/jars/inner.jar!/in/M.class",
                "@org.spongepowered.asm.mixin.Mixin");
        // Two levels deep (Forge's jar-in-jar folder this time), and a mixin config rather than a class.
        byte[] deepest = zipBytes(Map.of("deep.mixins.json", utf8("{}")));
        byte[] middle = zipBytes(Map.of("META-INF/jarjar/deepest.jar", deepest));
        assertFinding(withBytes("META-INF/jarjar/middle.jar", middle),
                "META-INF/jarjar/middle.jar!/META-INF/jarjar/deepest.jar!/deep.mixins.json", "mixin config");
    }

    @Test
    void plantedNestedArchiveWithOtherNameFails() throws IOException {
        // Jar-in-jar metadata accepts any file name; the zip signature gives it away.
        byte[] inner = zipBytes(Map.of("in/M.class", annotatedClass("in/M", MIXIN, false)));
        assertFinding(withBytes("META-INF/jars/inner.bin", inner), "META-INF/jars/inner.bin!/in/M.class",
                "@org.spongepowered.asm.mixin.Mixin");
    }

    @Test
    void duplicateEntryNamesFail() throws IOException {
        // ZipOutputStream refuses duplicates, so write two names of one length and then rename the second.
        Map<String, byte[]> entries = base();
        entries.put("dup/AAAA.txt", utf8("one"));
        entries.put("dup/BBBB.txt", utf8("accessWidener v2 named\n"));
        byte[] bytes = zipBytes(entries);
        byte[] from = utf8("dup/BBBB.txt");
        byte[] to = utf8("dup/AAAA.txt");
        int renamed = 0;
        for (int i = 0; i + from.length <= bytes.length; i++) {
            if (Arrays.equals(bytes, i, i + from.length, from, 0, from.length)) {
                System.arraycopy(to, 0, bytes, i, to.length);
                renamed++;
            }
        }
        assertEquals(2, renamed, "the local header and the central directory each name the entry once");
        Path jar = dir.resolve("dup.jar");
        Files.write(jar, bytes);
        List<NoMixinScanner.Finding> findings = NoMixinScanner.scan(jar, dir);
        assertTrue(findings.stream().anyMatch(f -> f.entry().equals("dup/AAAA.txt")
                && f.reason().contains("duplicate entry name")), findings.toString());
        // verify reports it by name (the self-test copies such a jar without tripping over the duplicate).
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> NoMixinScanner.verify(List.of(jar), dir, p -> "dup.jar"));
        assertTrue(e.getMessage().contains("\ndup.jar: dup/AAAA.txt: duplicate entry name"), e.getMessage());
        assertTrue(!e.getMessage().contains("self-test failed"), e.getMessage());
    }

    @Test
    void deepNestingFails() throws IOException {
        byte[] nested = zipBytes(Map.of("a.txt", utf8("x")));
        for (int i = 0; i < NoMixinScanner.MAX_NESTING; i++) {
            nested = zipBytes(Map.of("n.jar", nested));
        }
        List<NoMixinScanner.Finding> findings = NoMixinScanner.scan(jar("deep.jar", withBytes("n.jar", nested)), dir);
        assertEquals(1, findings.size(), findings.toString());
        assertTrue(findings.get(0).reason().contains("nested deeper"), findings.toString());
    }

    @Test
    void unreadableClassFails() throws IOException {
        assertFinding(withBytes("seamkit_test/Broken.class", new byte[] {(byte) 0xCA, (byte) 0xFE, 1, 2}),
                "seamkit_test/Broken.class", "cannot be read");
        assertFinding(withBytes("META-INF/jars/broken.jar", utf8("not a zip")), "META-INF/jars/broken.jar",
                "nested jar cannot be read");
    }

    @Test
    void unreadableTopLevelJarFails() throws IOException {
        Path junk = dir.resolve("junk.jar");
        Files.write(junk, utf8("not a zip at all"));
        assertThrows(IOException.class, () -> NoMixinScanner.scan(junk, dir));
        // verify names the jar, and still scans the others.
        Path bad = jar("bad.jar", with("seamkit.mixins.json", "{}"));
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> NoMixinScanner.verify(List.of(junk, bad), dir, p -> p.getFileName().toString()));
        assertTrue(e.getMessage().contains("\njunk.jar: the jar cannot be read or copied ("), e.getMessage());
        assertTrue(e.getMessage().contains("\nbad.jar: seamkit.mixins.json: mixin config"), e.getMessage());
    }

    @Test
    void displayNamesJarRelativeToModule() {
        Path base = dir.resolve("forge");
        assertEquals("build/libs/a.jar", NoMixinScanAction.display(base, base.resolve("build/libs/a.jar")));
        // On Windows a jar on another drive has no relative path; its name is shown instead of a crash.
        assumeTrue(File.separatorChar == '\\', "drive letters exist only on Windows");
        String other = base.getRoot().toString().toUpperCase(Locale.ROOT).startsWith("Z") ? "Y:\\" : "Z:\\";
        assertEquals("b.jar", NoMixinScanAction.display(base, Path.of(other, "x", "b.jar")));
    }

    @Test
    void emptyJarListFails() {
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> NoMixinScanner.verify(List.of(), dir, p -> p.toString()));
        assertTrue(e.getMessage().contains("no jars to scan"), e.getMessage());
    }

    @Test
    void missingJarFails() throws IOException {
        Path clean = jar("clean.jar", base());
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> NoMixinScanner.verify(
                List.of(clean, dir.resolve("gone.jar")), dir, p -> p.getFileName().toString()));
        assertTrue(e.getMessage().contains("gone.jar: the jar does not exist."), e.getMessage());
    }

    @Test
    void verifyMessageNamesJarAndEntry() throws IOException {
        Path bad = jar("bad.jar", with("seamkit.mixins.json", "{}"));
        Path clean = jar("clean.jar", base());
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> NoMixinScanner.verify(List.of(clean, bad), dir, p -> "build/libs/" + p.getFileName()));
        assertTrue(e.getMessage().contains("\nbuild/libs/bad.jar: seamkit.mixins.json: mixin config"),
                e.getMessage());
        assertTrue(!e.getMessage().contains("clean.jar"), e.getMessage());
    }

    @Test
    void selfTestReportsUncaughtPlant() throws IOException {
        Path jar = jar("clean.jar", base());
        // The real scanner catches every plant.
        assertEquals(List.of(), NoMixinScanner.selfTest(jar, dir, p -> NoMixinScanner.scan(p, dir)));
        // A scanner that has stopped seeing access wideners is reported.
        NoMixinScanner.Scanner blind = p -> NoMixinScanner.scan(p, dir).stream()
                .filter(f -> !f.reason().startsWith("access widener")).collect(Collectors.toList());
        assertEquals(List.of("access widener"), NoMixinScanner.selfTest(jar, dir, blind));
        // One that sees nothing misses all eight.
        assertEquals(NoMixinScanner.Plant.values().length,
                NoMixinScanner.selfTest(jar, dir, p -> List.of()).size());
        // The copies are gone afterwards.
        try (Stream<Path> left = Files.list(dir)) {
            assertEquals(List.of("clean.jar"), left.map(p -> p.getFileName().toString()).toList());
        }
    }

    @Test
    void verifyReportCheckCatchesMissingStaleOrIncompleteReport() throws IOException {
        Path jar = jar("seamkit-forge-1.20.1-0.1.0+1.20.1.jar", base());
        Path report = dir.resolve("verifyNoMixins.txt");
        String line = "clean build/libs/seamkit-forge-1.20.1-0.1.0+1.20.1.jar"
                + " (self-test: 8 of 8 planted faults caught)";
        assertTrue(reportProblem(report, jar) != null, "a missing report must be a problem");
        Files.writeString(report, "clean build/libs/other.jar (self-test: 8 of 8 planted faults caught)\n");
        assertTrue(reportProblem(report, jar) != null, "a report without the shipped jar must be a problem");
        Files.writeString(report, line + "\n");
        Files.setLastModifiedTime(report, FileTime.fromMillis(Files.getLastModifiedTime(jar).toMillis() - 60_000));
        assertTrue(reportProblem(report, jar) != null, "a report older than the jar must be a problem");
        Files.setLastModifiedTime(report, FileTime.fromMillis(Files.getLastModifiedTime(jar).toMillis() + 60_000));
        assertEquals(null, reportProblem(report, jar));
    }

    /**
     * CLAUDE.md's planted fault on the real thing: copies of the jars :forge, :fabric and :common built, each plus one
     * forbidden entry, must fail; the jars themselves must pass. Skipped (never passed) until the jars are built
     * (./gradlew build); with -Pseamkit.requireRealJars, missing jars fail it instead, and each module's
     * verifyNoMixins report must show its shipped jar clean and be newer than it, which it is only if `build` ran
     * verifyNoMixins (the wiring into `check`).
     */
    @Test
    void realJarCopiesWithPlantedFaultsFail() throws IOException {
        List<Path> realJars = new ArrayList<>();
        for (String folder : System.getProperty("seamkit.realJarDirs", "").split(File.pathSeparator)) {
            Path path = Path.of(folder);
            if (!folder.isEmpty() && Files.isDirectory(path)) {
                try (Stream<Path> files = Files.list(path)) {
                    files.filter(p -> p.toString().endsWith(".jar")).sorted().forEach(realJars::add);
                }
            }
        }
        // Each module's shipped jar: in build/libs, with no -sources or -javadoc classifier.
        Map<String, Path> shipped = new LinkedHashMap<>();
        for (String module : List.of("forge", "fabric", "common")) {
            List<Path> candidates = realJars.stream().filter(p -> isShipped(p, module)).toList();
            if (candidates.size() > 1 && Boolean.getBoolean("seamkit.requireRealJars")) {
                fail(module + " has several shipped jars in build/libs, so the one just built is unclear; "
                        + "run ./gradlew clean build: " + candidates);
            }
            candidates.stream().findFirst().ifPresent(p -> shipped.put(module, p));
        }
        String missing = "build the jars first: ./gradlew build (shipped jars found: " + shipped + ")";
        if (Boolean.getBoolean("seamkit.requireRealJars")) {
            // -Pseamkit.requireRealJars (for CI, after its build): this test must run, never be skipped.
            assertEquals(3, shipped.size(), missing);
            for (String report : System.getProperty("seamkit.verifyReports", "").split(File.pathSeparator)) {
                Path path = Path.of(report);
                String module = path.getParent().getParent().getParent().getFileName().toString();
                String problem = reportProblem(path, shipped.get(module));
                assertEquals(null, problem, module);
            }
        }
        assumeTrue(shipped.size() == 3, missing);

        for (Path real : realJars) {
            assertEquals(List.of(), NoMixinScanner.scan(real, dir), real.getFileName().toString());
            Map<String, byte[]> plants = new LinkedHashMap<>();
            plants.put("seamkit.mixins.json", utf8("{\"package\": \"a\", \"mixins\": [\"M\"]}"));
            plants.put("seamkit.accesswidener", utf8("accessWidener v2 named\n"));
            plants.put("META-INF/accesstransformer.cfg", utf8("public a.B\n"));
            plants.put("seamkit_planted/M.class", annotatedClass("seamkit_planted/M", MIXIN, false));
            for (Map.Entry<String, byte[]> plant : plants.entrySet()) {
                Path copy = dir.resolve("planted-" + real.getFileName());
                copyPlus(real, copy, plant.getKey(), plant.getValue());
                List<NoMixinScanner.Finding> findings = NoMixinScanner.scan(copy, dir);
                assertTrue(findings.stream().anyMatch(f -> f.entry().equals(plant.getKey())),
                        real.getFileName() + " plus " + plant.getKey() + " passed: " + findings);
                Files.delete(copy);
            }
        }
    }

    // --- helpers: the test's own jar and class builders ---

    private static boolean isShipped(Path jar, String module) {
        String name = jar.getFileName().toString();
        return jar.getParent().getFileName().toString().equals("libs") && name.startsWith("seamkit-" + module + "-")
                && !name.endsWith("-sources.jar") && !name.endsWith("-javadoc.jar");
    }

    /** Why the verifyNoMixins report does not prove {@code shippedJar} was scanned clean, or null if it does. */
    private static String reportProblem(Path report, Path shippedJar) throws IOException {
        if (shippedJar == null) {
            return "no shipped jar";
        }
        if (!Files.isRegularFile(report)) {
            return report.getFileName() + " is missing: `build` did not run verifyNoMixins";
        }
        if (Files.getLastModifiedTime(report).compareTo(Files.getLastModifiedTime(shippedJar)) < 0) {
            return report.getFileName() + " is older than " + shippedJar.getFileName();
        }
        String line = "clean build/libs/" + shippedJar.getFileName() + " (self-test: ";
        if (Files.readAllLines(report).stream().noneMatch(l -> l.startsWith(line))) {
            return report.getFileName() + " has no line for " + shippedJar.getFileName();
        }
        return null;
    }

    private void assertFinding(Map<String, byte[]> entries, String entry, String reasonFragment) throws IOException {
        Path jar = jar("planted.jar", entries);
        List<NoMixinScanner.Finding> findings = NoMixinScanner.scan(jar, dir);
        assertTrue(findings.stream().anyMatch(f -> f.entry().equals(entry) && f.reason().contains(reasonFragment)),
                "expected a finding for " + entry + " (" + reasonFragment + "), got " + findings);
        IllegalStateException e = assertThrows(IllegalStateException.class,
                () -> NoMixinScanner.verify(List.of(jar), dir, p -> "planted.jar"));
        assertTrue(e.getMessage().contains("planted.jar: " + entry + ": "), e.getMessage());
        Files.delete(jar);
    }

    private static Map<String, byte[]> base() {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put(PLAIN, plainClass("seamkit_test/Plain"));
        return entries;
    }

    private static Map<String, byte[]> with(String name, String text) {
        return withBytes(name, utf8(text));
    }

    private static Map<String, byte[]> withBytes(String name, byte[] bytes) {
        Map<String, byte[]> entries = base();
        entries.put(name, bytes);
        return entries;
    }

    private Path jar(String name, Map<String, byte[]> entries) throws IOException {
        Path jar = dir.resolve(name);
        Files.write(jar, zipBytes(entries));
        return jar;
    }

    private static byte[] zipBytes(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue());
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }

    private static void copyPlus(Path from, Path to, String name, byte[] bytes) throws IOException {
        try (ZipFile zip = new ZipFile(from.toFile());
                ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(to))) {
            for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements(); ) {
                ZipEntry entry = e.nextElement();
                out.putNextEntry(new ZipEntry(entry.getName()));
                try (InputStream in = zip.getInputStream(entry)) {
                    in.transferTo(out);
                }
                out.closeEntry();
            }
            out.putNextEntry(new ZipEntry(name));
            out.write(bytes);
            out.closeEntry();
        }
    }

    private static byte[] plainClass(String name) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] annotatedClass(String name, String descriptor, boolean visible) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, name, null, "java/lang/Object", null);
        writer.visitAnnotation(descriptor, visible).visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] implementing(String name, String iface) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, name, null, "java/lang/Object",
                new String[] {iface});
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] utf8(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
