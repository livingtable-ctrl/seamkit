package seamkit.build;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.jar.Attributes;
import java.util.jar.Manifest;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;

/**
 * The scan behind verifyNoMixins (CLAUDE.md, Hard rules and "No-mixin check"): Seam Kit ships no mixins, no access
 * transformers or wideners, and no coremods. A jar fails on any of:
 * <ul>
 * <li>a mixin config: an entry named {@code *.mixins.json} or {@code mixins.*.json}, or any JSON entry shaped like
 * one (a {@code "package"} key next to a {@code "mixins"}, {@code "client"} or {@code "server"} array), or a mixin
 * refmap ({@code *refmap.json});</li>
 * <li>a manifest section with {@code MixinConfigs}, {@code MixinConnector}, {@code FMLAT} or
 * {@code FMLCorePlugin};</li>
 * <li>a {@code fabric.mod.json} with a {@code "mixins"}, {@code "accessWidener"} or {@code "mm:early_risers"} key, a
 * {@code quilt.mod.json} with {@code "mixin"} or {@code "access_widener"}, or a {@code mods.toml} with a
 * {@code [[mixins]]} or {@code [[accessTransformers]]} table;</li>
 * <li>a class annotated from {@code org.spongepowered.asm.mixin} ({@code @Mixin}, {@code @Pseudo}), one that
 * directly extends or implements a mixin type, {@code ITransformationService} or {@code ILaunchPluginService}, or any
 * other class whose constant pool names the Mixin API ({@code org/spongepowered/asm/}: a method-level
 * {@code @Inject}, a call to {@code Mixins.addConfiguration}, and so on);</li>
 * <li>an access transformer ({@code accesstransformer*.cfg}, {@code META-INF/*_at.cfg}), an access widener
 * ({@code *.accesswidener}, {@code *.classtweaker}, or any entry whose text starts with the {@code accessWidener} or
 * {@code classTweaker} header), {@code META-INF/coremods.json}, or a {@code META-INF/services} file for a
 * ModLauncher transformation, launch plugin or transformer discovery service, a Forge mod or dependency locator, or a
 * Mixin service;</li>
 * <li>a class file, manifest or nested jar that cannot be read, or two entries with the same name (only one of them
 * could be read);</li>
 * <li>any of the above in a nested jar (jar-in-jar), to any depth up to {@value #MAX_NESTING}. A nested jar is
 * known by its {@code .jar} name or by its zip signature, whatever it is called.</li>
 * </ul>
 * Names are matched without regard to case, so a differently cased spelling cannot slip through. The check fails
 * closed: what it cannot read is a finding, never a pass.
 *
 * <p>Uses ASM, which buildSrc has only at compile time; at build time this class runs in verifyNoMixins' isolated
 * worker class loader (see {@link VerifyNoMixinsTask}). Tested by VerifyNoMixinsTaskTest.
 */
public final class NoMixinScanner {
    /** How deep nested jars are followed. Deeper nesting is itself a finding. */
    public static final int MAX_NESTING = 8;

    private static final String MIXIN_PACKAGE = "org/spongepowered/asm/mixin/";
    private static final byte[] MIXIN_API_BYTES = "org/spongepowered/asm/".getBytes(StandardCharsets.UTF_8);
    private static final Set<String> MANIFEST_KEYS = Set.of("MixinConfigs", "MixinConnector", "FMLAT", "FMLCorePlugin");
    private static final Set<String> LAUNCH_INTERFACES = Set.of(
            "cpw/mods/modlauncher/api/ITransformationService",
            "cpw/mods/modlauncher/serviceapi/ILaunchPluginService");
    private static final Set<String> LAUNCH_SERVICE_FILES = Set.of(
            "cpw.mods.modlauncher.api.itransformationservice",
            "cpw.mods.modlauncher.serviceapi.ilaunchpluginservice",
            "cpw.mods.modlauncher.serviceapi.itransformerdiscoveryservice",
            "net.minecraftforge.forgespi.locating.imodlocator",
            "net.minecraftforge.forgespi.locating.idependencylocator");
    private static final Pattern MIXIN_CONFIG_PACKAGE = Pattern.compile("\"package\"\\s*:");
    private static final Pattern MIXIN_CONFIG_LIST = Pattern.compile("\"(mixins|client|server)\"\\s*:\\s*\\[");
    private static final Pattern WIDENER_HEADER = Pattern.compile("^\\s*(accessWidener|classTweaker)\\s");
    private static final Pattern TOML_TABLE = Pattern.compile("(?m)^\\s*\\[\\[\\s*(mixins|accessTransformers)\\s*]]");

    private NoMixinScanner() {}

    /** One problem: the entry (nested jars as {@code outer.jar!/inner}) and what is wrong with it. */
    public record Finding(String entry, String reason) {
        @Override
        public String toString() {
            return entry + ": " + reason;
        }
    }

    /** Scans one jar on disk. Nested jars are copied to {@code tempDir} while they are read, then deleted. */
    public static List<Finding> scan(Path jar, Path tempDir) throws IOException {
        List<Finding> findings = new ArrayList<>();
        scanZip(jar, "", 0, tempDir, findings);
        return findings;
    }

    /**
     * Every jar is scanned, and every jar must also pass the self-test, so a scanner that stopped catching something
     * fails the build instead of passing it. Returns one summary line per jar; throws {@link IllegalStateException}
     * listing every problem in every jar, a jar that cannot be read or copied included (named, and the other jars
     * still scanned). {@code display} names a jar in messages.
     */
    public static List<String> verify(List<Path> jars, Path tempDir, Function<Path, String> display) {
        if (jars.isEmpty()) {
            throw new IllegalStateException("verifyNoMixins has no jars to scan. It must be given every jar the "
                    + "module builds; an empty list would pass without checking anything.");
        }
        List<Path> sorted = new ArrayList<>(jars);
        sorted.sort((a, b) -> display.apply(a).compareTo(display.apply(b)));
        List<String> summary = new ArrayList<>();
        StringBuilder problems = new StringBuilder();
        for (Path jar : sorted) {
            String name = display.apply(jar);
            if (!Files.isRegularFile(jar)) {
                problems.append("\n").append(name).append(": the jar does not exist.");
                continue;
            }
            List<Finding> findings;
            List<String> uncaught;
            try {
                findings = scan(jar, tempDir);
                uncaught = selfTest(jar, tempDir, path -> scan(path, tempDir));
            } catch (IOException e) {
                problems.append("\n").append(name).append(": the jar cannot be read or copied (").append(e)
                        .append(").");
                continue;
            }
            for (Finding finding : findings) {
                problems.append("\n").append(name).append(": ").append(finding);
            }
            for (String plant : uncaught) {
                problems.append("\n").append(name).append(": self-test failed, the scanner missed a planted ")
                        .append(plant).append(" in a copy of this jar.");
            }
            if (findings.isEmpty() && uncaught.isEmpty()) {
                summary.add("clean " + name + " (self-test: " + Plant.values().length + " of "
                        + Plant.values().length + " planted faults caught)");
            }
        }
        if (problems.length() > 0) {
            throw new IllegalStateException("verifyNoMixins failed. Seam Kit ships no mixins, access transformers, "
                    + "access wideners or coremods (CLAUDE.md, Hard rules):" + problems);
        }
        return summary;
    }

    /** A scanner the self-test can run; the real one, or a broken one in tests. */
    @FunctionalInterface
    public interface Scanner {
        List<Finding> scan(Path jar) throws IOException;
    }

    /**
     * Plants each {@link Plant} into its own copy of {@code jar} and scans the copy. Returns the plants the scanner
     * did not report (empty when every one was caught). The copies are deleted afterwards.
     */
    public static List<String> selfTest(Path jar, Path tempDir, Scanner scanner) throws IOException {
        List<String> uncaught = new ArrayList<>();
        for (Plant plant : Plant.values()) {
            Path copy = Files.createTempFile(tempDir, "selftest-", ".jar");
            try {
                copyWith(jar, copy, plant.entries(jar));
                boolean caught = false;
                for (Finding finding : scanner.scan(copy)) {
                    caught |= finding.entry().equals(plant.expectedEntry)
                            && finding.reason().contains(plant.expectedReason);
                }
                if (!caught) {
                    uncaught.add(plant.description);
                }
            } finally {
                Files.deleteIfExists(copy);
            }
        }
        return uncaught;
    }

    /** The faults the self-test plants into a copy of every scanned jar, one copy each. */
    public enum Plant {
        MIXIN_CONFIG("mixin config", "seamkit_selftest.mixins.json", "mixin config"),
        MANIFEST_MIXIN_CONFIGS("MixinConfigs manifest attribute", "META-INF/MANIFEST.MF", "MixinConfigs"),
        FABRIC_MIXINS_KEY("fabric.mod.json \"mixins\" key", "fabric.mod.json", "\"mixins\""),
        FABRIC_ACCESS_WIDENER_KEY("fabric.mod.json \"accessWidener\" key", "fabric.mod.json", "\"accessWidener\""),
        ACCESS_WIDENER("access widener", "seamkit_selftest.accesswidener", "access widener"),
        ACCESS_TRANSFORMER("access transformer", "META-INF/accesstransformer.cfg", "access transformer"),
        MIXIN_CLASS("@Mixin class", "seamkit_selftest/PlantedMixin.class", "@org.spongepowered.asm.mixin.Mixin"),
        NESTED_MIXIN_CLASS("@Mixin class in a nested jar",
                "META-INF/jars/seamkit_selftest.jar!/seamkit_selftest/PlantedMixin.class",
                "@org.spongepowered.asm.mixin.Mixin");

        final String description;
        final String expectedEntry;
        final String expectedReason;

        Plant(String description, String expectedEntry, String expectedReason) {
            this.description = description;
            this.expectedEntry = expectedEntry;
            this.expectedReason = expectedReason;
        }

        /** The entries to add to (or replace in) the copy of {@code jar}. */
        Map<String, byte[]> entries(Path jar) throws IOException {
            Map<String, byte[]> entries = new LinkedHashMap<>();
            switch (this) {
                case MIXIN_CONFIG -> entries.put(expectedEntry, utf8(
                        "{\"package\": \"seamkit_selftest\", \"mixins\": [\"PlantedMixin\"]}"));
                case MANIFEST_MIXIN_CONFIGS -> entries.put(expectedEntry, manifestWithMixinConfigs(jar));
                case FABRIC_MIXINS_KEY -> entries.put(expectedEntry, utf8(
                        "{\"schemaVersion\": 1, \"id\": \"seamkit_selftest\", \"version\": \"1\", "
                                + "\"mixins\": [\"seamkit_selftest.mixins.json\"]}"));
                case FABRIC_ACCESS_WIDENER_KEY -> entries.put(expectedEntry, utf8(
                        "{\"schemaVersion\": 1, \"id\": \"seamkit_selftest\", \"version\": \"1\", "
                                + "\"accessWidener\": \"seamkit_selftest.accesswidener\"}"));
                case ACCESS_WIDENER -> entries.put(expectedEntry, utf8("accessWidener v2 named\n"));
                case ACCESS_TRANSFORMER -> entries.put(expectedEntry,
                        utf8("public net.minecraft.world.item.ItemStack\n"));
                case MIXIN_CLASS -> entries.put(expectedEntry, plantedMixinClass());
                case NESTED_MIXIN_CLASS -> entries.put("META-INF/jars/seamkit_selftest.jar",
                        zip(Map.of("seamkit_selftest/PlantedMixin.class", plantedMixinClass())));
            }
            return entries;
        }
    }

    // --- scanning ---

    private static void scanZip(Path zipPath, String prefix, int depth, Path tempDir, List<Finding> findings)
            throws IOException {
        try (ZipFile zip = new ZipFile(zipPath.toFile())) {
            List<ZipEntry> entries = new ArrayList<>();
            for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements(); ) {
                entries.add(e.nextElement());
            }
            entries.sort((a, b) -> a.getName().compareTo(b.getName()));
            Set<String> seen = new HashSet<>();
            for (ZipEntry entry : entries) {
                // ZipFile reads entries by name, so of two entries with one name only one could be read.
                if (!seen.add(entry.getName())) {
                    findings.add(new Finding(prefix + entry.getName(),
                            "duplicate entry name; only one of the copies can be read"));
                    continue;
                }
                if (entry.isDirectory()) {
                    continue;
                }
                byte[] bytes;
                try (InputStream in = zip.getInputStream(entry)) {
                    bytes = in.readAllBytes();
                }
                scanEntry(prefix + entry.getName(), entry.getName(), bytes, depth, tempDir, findings);
            }
        } catch (IOException e) {
            if (prefix.isEmpty()) {
                throw e;
            }
            findings.add(new Finding(prefix.substring(0, prefix.length() - 2),
                    "nested jar cannot be read (" + e.getMessage() + ")"));
        }
    }

    private static void scanEntry(String shown, String name, byte[] bytes, int depth, Path tempDir,
            List<Finding> findings) throws IOException {
        String lower = name.toLowerCase(Locale.ROOT);
        String base = lower.substring(lower.lastIndexOf('/') + 1);

        if (lower.endsWith(".class")) {
            scanClass(shown, bytes, findings);
            return;
        }
        // Jar-in-jar metadata (Fabric's "jars", Forge's jarjar metadata.json) accepts any file name, so a nested
        // archive is known by its zip signature as well as by its name.
        if (lower.endsWith(".jar") || isZip(bytes)) {
            if (depth >= MAX_NESTING) {
                findings.add(new Finding(shown, "jar nested deeper than " + MAX_NESTING + " levels; not scanned"));
                return;
            }
            Path nested = Files.createTempFile(tempDir, "nested-", ".jar");
            try {
                Files.write(nested, bytes);
                scanZip(nested, shown + "!/", depth + 1, tempDir, findings);
            } finally {
                Files.deleteIfExists(nested);
            }
            return;
        }

        String text = new String(bytes, StandardCharsets.UTF_8);
        if (base.endsWith(".mixins.json") || (base.startsWith("mixins.") && base.endsWith(".json"))) {
            findings.add(new Finding(shown, "mixin config (named *.mixins.json or mixins.*.json)"));
        } else if (base.endsWith(".json") && MIXIN_CONFIG_PACKAGE.matcher(text).find()
                && MIXIN_CONFIG_LIST.matcher(text).find()) {
            findings.add(new Finding(shown, "mixin config (a \"package\" key and a mixin class list)"));
        }
        if (base.endsWith("refmap.json")) {
            findings.add(new Finding(shown, "mixin refmap"));
        }
        if (lower.equals("meta-inf/manifest.mf")) {
            scanManifest(shown, bytes, findings);
        }
        if (base.equals("fabric.mod.json")) {
            for (String key : List.of("mixins", "accessWidener", "mm:early_risers")) {
                if (Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:").matcher(text).find()) {
                    findings.add(new Finding(shown, "fabric.mod.json declares \"" + key + "\""));
                }
            }
        }
        if (base.equals("quilt.mod.json")) {
            for (String key : List.of("mixin", "access_widener")) {
                if (Pattern.compile("\"" + Pattern.quote(key) + "\"\\s*:").matcher(text).find()) {
                    findings.add(new Finding(shown, "quilt.mod.json declares \"" + key + "\""));
                }
            }
        }
        if (base.equals("mods.toml") || base.equals("neoforge.mods.toml")) {
            var table = TOML_TABLE.matcher(text);
            while (table.find()) {
                findings.add(new Finding(shown, base + " declares [[" + table.group(1) + "]]"));
            }
        }
        if ((base.startsWith("accesstransformer") && base.endsWith(".cfg"))
                || (lower.startsWith("meta-inf/") && base.endsWith("_at.cfg"))) {
            findings.add(new Finding(shown, "access transformer"));
        }
        if (base.endsWith(".accesswidener") || base.endsWith(".classtweaker")) {
            findings.add(new Finding(shown, "access widener"));
        } else if (WIDENER_HEADER.matcher(text.substring(0, Math.min(text.length(), 64))).find()) {
            findings.add(new Finding(shown, "access widener (accessWidener or classTweaker header)"));
        }
        if (lower.equals("meta-inf/coremods.json")) {
            findings.add(new Finding(shown, "Forge coremod list"));
        }
        if (lower.startsWith("meta-inf/services/")
                && (LAUNCH_SERVICE_FILES.contains(base) || base.startsWith("org.spongepowered."))) {
            findings.add(new Finding(shown, "launch-time service (coremod, locator or mixin service)"));
        }
    }

    private static void scanManifest(String shown, byte[] bytes, List<Finding> findings) {
        Manifest manifest;
        try {
            manifest = new Manifest(new ByteArrayInputStream(bytes));
        } catch (IOException | RuntimeException e) {
            findings.add(new Finding(shown, "manifest cannot be read (" + e.getMessage() + ")"));
            return;
        }
        List<Attributes> sections = new ArrayList<>();
        sections.add(manifest.getMainAttributes());
        sections.addAll(manifest.getEntries().values());
        for (Attributes section : sections) {
            for (String key : MANIFEST_KEYS) {
                if (section.containsKey(new Attributes.Name(key))) {
                    findings.add(new Finding(shown, "manifest attribute " + key));
                }
            }
        }
    }

    private static void scanClass(String shown, byte[] bytes, List<Finding> findings) {
        int before = findings.size();
        scanClassShape(shown, bytes, findings);
        // Anything else that names the Mixin API in its constant pool: a method annotation such as @Inject, a call
        // such as Mixins.addConfiguration, a field of a Mixin type. Reported once, and only if nothing above was.
        if (findings.size() == before && contains(bytes, MIXIN_API_BYTES)) {
            findings.add(new Finding(shown, "references the Mixin API (org/spongepowered/asm/)"));
        }
    }

    private static void scanClassShape(String shown, byte[] bytes, List<Finding> findings) {
        try {
            ClassReader reader = new ClassReader(bytes);
            String superName = reader.getSuperName();
            List<String> parents = new ArrayList<>(List.of(reader.getInterfaces()));
            if (superName != null) {
                parents.add(superName);
            }
            for (String parent : parents) {
                if (parent.startsWith(MIXIN_PACKAGE)) {
                    findings.add(new Finding(shown, "extends or implements mixin type " + dotted(parent)));
                } else if (LAUNCH_INTERFACES.contains(parent)) {
                    findings.add(new Finding(shown, "coremod: implements " + dotted(parent)));
                }
            }
            reader.accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
                    if (descriptor.startsWith("L" + MIXIN_PACKAGE)) {
                        String type = descriptor.substring(1, descriptor.length() - 1);
                        findings.add(new Finding(shown, "class annotated @" + dotted(type)));
                    }
                    return null;
                }
            }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        } catch (RuntimeException e) {
            findings.add(new Finding(shown, "class file cannot be read (" + e + ")"));
        }
    }

    private static String dotted(String internalName) {
        return internalName.replace('/', '.');
    }

    private static boolean isZip(byte[] bytes) {
        return bytes.length >= 4 && bytes[0] == 'P' && bytes[1] == 'K' && bytes[2] == 3 && bytes[3] == 4;
    }

    private static boolean contains(byte[] haystack, byte[] needle) {
        outer:
        for (int i = 0; i + needle.length <= haystack.length; i++) {
            for (int j = 0; j < needle.length; j++) {
                if (haystack[i + j] != needle[j]) {
                    continue outer;
                }
            }
            return true;
        }
        return false;
    }

    // --- planting (self-test) ---

    /** Copies {@code jar} to {@code out}, replacing entries named in {@code entries} (any case) and adding the rest. */
    static void copyWith(Path jar, Path out, Map<String, byte[]> entries) throws IOException {
        try (ZipFile zip = new ZipFile(jar.toFile());
                OutputStream file = Files.newOutputStream(out);
                ZipOutputStream zos = new ZipOutputStream(file)) {
            Set<String> written = new HashSet<>();
            for (Enumeration<? extends ZipEntry> e = zip.entries(); e.hasMoreElements(); ) {
                ZipEntry entry = e.nextElement();
                boolean replaced = entries.keySet().stream().anyMatch(k -> k.equalsIgnoreCase(entry.getName()));
                // A second entry of the same name is already a finding of the scan; the copy keeps the first.
                if (replaced || !written.add(entry.getName())) {
                    continue;
                }
                zos.putNextEntry(new ZipEntry(entry.getName()));
                if (!entry.isDirectory()) {
                    try (InputStream in = zip.getInputStream(entry)) {
                        in.transferTo(zos);
                    }
                }
                zos.closeEntry();
            }
            for (Map.Entry<String, byte[]> added : entries.entrySet()) {
                zos.putNextEntry(new ZipEntry(added.getKey()));
                zos.write(added.getValue());
                zos.closeEntry();
            }
        }
    }

    private static byte[] manifestWithMixinConfigs(Path jar) throws IOException {
        Manifest manifest = new Manifest();
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            ZipEntry existing = zip.stream().filter(e -> e.getName().equalsIgnoreCase("META-INF/MANIFEST.MF"))
                    .findFirst().orElse(null);
            if (existing != null) {
                try (InputStream in = zip.getInputStream(existing)) {
                    manifest.read(in);
                } catch (IOException | RuntimeException e) {
                    // The scan reports the unreadable manifest itself; the plant starts from an empty one.
                    manifest = new Manifest();
                }
            }
        }
        manifest.getMainAttributes().putIfAbsent(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().put(new Attributes.Name("MixinConfigs"), "seamkit_selftest.mixins.json");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        manifest.write(out);
        return out.toByteArray();
    }

    private static byte[] plantedMixinClass() {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "seamkit_selftest/PlantedMixin", null,
                "java/lang/Object", null);
        writer.visitAnnotation("L" + MIXIN_PACKAGE + "Mixin;", false).visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] zip(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(out)) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                zos.putNextEntry(new ZipEntry(entry.getKey()));
                zos.write(entry.getValue());
                zos.closeEntry();
            }
        }
        return out.toByteArray();
    }

    private static byte[] utf8(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
