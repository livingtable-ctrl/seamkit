package seamkit.build;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * The comparison behind silentCheck (CLAUDE.md, "Silent-when-unused check"): the {@code without} run (the helper mod
 * only) and the {@code with} run (the helper plus the kit) of one loader must have registered exactly the same
 * things. It reads what the helper mod {@code seamkit_silentcheck} wrote into each run's {@code silentcheck/}
 * directory, the saved-data file names under every {@code data/} folder of the world, the config file names
 * ({@code config/}, {@code defaultconfigs/}, {@code world/serverconfig/}) and {@code logs/latest.log}, checks the
 * false-pass guards first, and builds the report {@code build/silentcheck/report.txt}.
 *
 * <p>Every item is compared as a sorted list of lines, so order is free and counts matter. The log is compared after
 * {@link #normaliseLog}, which applies the rules in {@link #LOG_RULES} and nothing else.
 */
public final class SilentRunCompare {
    /** The helper's dump files, compared as sorted lines, in report order. */
    public static final List<String> DUMP_FILES = List.of("registries.txt", "channels.txt", "commands.txt",
            "packs.txt");

    /** Every file the helper must write, each non-empty (the false-pass guard). {@code loaded.txt} is not compared. */
    public static final List<String> HELPER_FILES = List.of("registries.txt", "channels.txt", "commands.txt",
            "packs.txt", "loaded.txt");

    /**
     * The pack Forge 47 builds and selects for the kit's jar, as for every mod file (R242): the one line allowed only
     * in {@code with}, on Forge, in packs.txt.
     */
    public static final String FORGE_KIT_PACK = "mod:seamkit";

    /** The vanilla line that says the server finished starting; a run without it never got to the helper's dump. */
    private static final Pattern DONE_LINE = Pattern.compile("^.*: Done \\([0-9.,]+s\\)! For help, type \"help\".*$");

    /** After the prefix rule: the level, then (Forge) the logger and marker, then the message. */
    private static final String LEVEL = "[A-Z]+(?: \\[[^\\]]*\\])?: ";

    /** What a rule does to a line its pattern matches. */
    public enum Action {
        /** Replace the line with the pattern's replacement. */
        REPLACE,
        /** Replace every match inside the line (not anchored); the line then goes on to the next rules. */
        REPLACE_IN_LINE,
        /** Drop the line, unless it names the kit. */
        DROP,
        /** Drop the line: it lists loaded mods (only the mod-list rules). */
        DROP_MOD_LIST
    }

    /**
     * One log rule (R236): an anchored pattern, what happens to a line it matches, and why. {@code after}, when set,
     * names the rule whose line must come directly before (or another line of this same rule): the entries of a
     * mod list count only right after its header.
     */
    public record LogRule(String name, Pattern pattern, Action action, String replacement, String after,
            String reason) {
        /** Checks that every field but {@code replacement} and {@code after} is set. */
        public LogRule {
            Objects.requireNonNull(name);
            Objects.requireNonNull(pattern);
            Objects.requireNonNull(action);
            Objects.requireNonNull(reason);
        }
    }

    /**
     * Every log rule, in the order they apply, and no others. Every pattern is anchored except rule 2b's, which
     * rewrites a part of a URL wherever it is. Rule 2 (paths) has no fixed pattern: it is built per run by
     * {@link PathNormaliser} and applied between the prefix rules and the rest.
     */
    public static final List<LogRule> LOG_RULES = List.of(
            // Rule 1: the line prefix.
            new LogRule("forge-prefix",
                    Pattern.compile("^\\[[^\\]]+\\] "
                            + "\\[[^\\]]*/([A-Z]+)\\] (\\[[^\\]]*\\]): (.*)$", Pattern.DOTALL),
                    Action.REPLACE, "$1 $2: $3", null,
                    "Forge's timestamp (any date text, so a localised month strips too) and thread name change from "
                            + "run to run; the level and logger/marker stay."),
            new LogRule("vanilla-prefix",
                    Pattern.compile("^\\[\\d{2}:\\d{2}:\\d{2}\\] \\[[^\\]]*/([A-Z]+)\\]: (.*)$", Pattern.DOTALL),
                    Action.REPLACE, "$1: $2", null,
                    "The vanilla and Fabric timestamp and thread name change from run to run; the level stays."),
            // Rule 2b (R243), after the path rules: the union filesystem index in Forge's jar URLs.
            new LogRule("union-jar-index", Pattern.compile("(union:[^\\s']*?%23)\\d+(!)"),
                    Action.REPLACE_IN_LINE, "$1<n>$2", null,
                    "Forge numbers each union filesystem it opens; the kit's jar shifts the number of later jars."),
            // Rule 3: mod-list lines, which list the kit's jar or count it.
            new LogRule("fabric-mod-list-header", Pattern.compile("^INFO: Loading \\d+ mods:$"),
                    Action.DROP_MOD_LIST, null, null,
                    "Fabric Loader's mod count: one more with the kit."),
            new LogRule("fabric-mod-list-entry",
                    Pattern.compile("^\\t(?:- |   [|\\\\]-- )[^ ]+ [^ ]+$"),
                    Action.DROP_MOD_LIST, null, "fabric-mod-list-header",
                    "Fabric Loader's mod list (a mod, or a mod nested in one): it names the kit."),
            // Rule 4: timings.
            new LogRule("done-time", Pattern.compile("^(" + LEVEL + "Done \\()[0-9.,]+(s\\)! For help, type "
                    + "\"help\")$"), Action.REPLACE, "$1<n>$2", null, "The startup time varies."),
            new LogRule("time-elapsed", Pattern.compile("^(" + LEVEL + "Time elapsed: )\\d+( ms)$"),
                    Action.REPLACE, "$1<n>$2", null, "The spawn preparation time varies."),
            // R244: Fabric picks the unit (ms, s, ns or microseconds, whose sign a Windows log may hold as ? or
            // U+FFFD), so the number and the unit both become <time>.
            new LogRule("biome-modification-time", Pattern.compile("^(" + LEVEL + "Applied \\d+ biome "
                    + "modifications to \\d+ of \\d+ new biomes in )[0-9.,]+ "
                    + "(?:ms|s|ns|\u00B5s|\u03BCs|\\?s|\uFFFDs)$"),
                    Action.REPLACE, "$1<time>", null,
                    "Fabric's biome modification time and its unit vary; the counts stay."),
            new LogRule("spawn-area-progress", Pattern.compile("^" + LEVEL + "Preparing spawn area: \\d+%$"),
                    Action.DROP, null, null, "How many progress lines appear depends on timing."),
            // Rule 5: load-dependent warnings.
            new LogRule("cant-keep-up", Pattern.compile("^WARN" + "(?: \\[[^\\]]*\\])?: Can't keep up! .*$"),
                    Action.DROP, null, null, "Depends on the machine's load."));

    private SilentRunCompare() {}

    /** One run: its name ({@code without} or {@code with}), its directory, and how it ended. */
    public record Run(String name, Path dir, String exit) {}

    /** Where the user's home and the toolchain JDK are, and whether paths ignore case (Windows), for rule 2. */
    public record Env(Path home, Path jdk, boolean ignoreCase) {}

    /**
     * The outcome: PASS only with no failed guard and every item equal. {@code lines} is the report;
     * {@code failures} names every differing item and every failed guard.
     */
    public record Result(boolean passed, List<String> lines, List<String> failures,
            Map<String, Integer> differingCounts) {
        /** The report text: the lines, LF, ending with a newline. */
        public String text() {
            return String.join("\n", lines) + "\n";
        }

        /**
         * A short summary for the console: the head of the report (everything up to the first section) and, per
         * differing item, at most {@code max} of its lines.
         */
        public String summary(int max) {
            StringBuilder out = new StringBuilder();
            String current = null;
            int shown = 0;
            for (String line : lines) {
                if (line.startsWith("== ")) {
                    current = line.substring(3);
                    shown = 0;
                    out.append(current).append(": ").append(differingCounts.get(current))
                            .append(" differing lines (showing ")
                            .append(Math.min(max, differingCounts.get(current))).append(")\n");
                } else if (current == null) {
                    out.append(line).append('\n');
                } else if (shown < max) {
                    out.append("  ").append(line).append('\n');
                    shown++;
                }
            }
            return out.toString();
        }
    }

    /**
     * Rule 2: replaces the absolute path of the run directory with {@code <run>}, then the toolchain JDK with
     * {@code <jdk>}, then the user's home with {@code <home>} (most specific first, so a JDK under the home stays
     * {@code <jdk>}); each in either slash style, with each space also matched as {@code %20} (Forge logs some paths
     * as URLs), ignoring case when the file system does.
     */
    public static final class PathNormaliser {
        /** Replaces nothing. */
        public static final PathNormaliser NONE = new PathNormaliser(List.of());

        private final List<Map.Entry<Pattern, String>> replacements;

        private PathNormaliser(List<Map.Entry<Pattern, String>> replacements) {
            this.replacements = replacements;
        }

        /** The normaliser for one run. */
        public static PathNormaliser of(Path run, Path home, Path jdk, boolean ignoreCase) {
            List<Map.Entry<Pattern, String>> list = new ArrayList<>();
            add(list, run, "<run>", ignoreCase);
            add(list, jdk, "<jdk>", ignoreCase);
            add(list, home, "<home>", ignoreCase);
            return new PathNormaliser(list);
        }

        private static void add(List<Map.Entry<Pattern, String>> list, Path path, String token, boolean ignoreCase) {
            if (path == null) {
                return;
            }
            String text = path.toAbsolutePath().normalize().toString().replace('\\', '/');
            while (text.length() > 1 && text.endsWith("/")) {
                text = text.substring(0, text.length() - 1);
            }
            if (text.isEmpty() || text.equals("/")) {
                return;
            }
            // Each separator matches either slash (doubled backslashes too, as in escaped strings), and each space
            // also its URL form %20 (Forge logs some paths as union: URLs).
            String regex = Stream.of(text.split("/", -1)).map(PathNormaliser::segment)
                    .collect(Collectors.joining("(?:/|\\\\{1,2})"));
            int flags = ignoreCase ? Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE : 0;
            list.add(Map.entry(Pattern.compile(regex, flags), Matcher.quoteReplacement(token)));
        }

        /** One path segment, quoted, with each space matching a space or {@code %20}. */
        private static String segment(String name) {
            return Stream.of(name.split(" ", -1)).map(p -> p.isEmpty() ? "" : Pattern.quote(p))
                    .collect(Collectors.joining("(?: |%20)"));
        }

        /**
         * The normaliser for the messages the tasks print: the same rule with the project directory (which holds the
         * run directories, the template and the jars) as {@code <project>} in place of the run directory.
         */
        public static PathNormaliser forMessages(Path project, Path home, Path jdk, boolean ignoreCase) {
            List<Map.Entry<Pattern, String>> list = new ArrayList<>();
            add(list, project, "<project>", ignoreCase);
            add(list, jdk, "<jdk>", ignoreCase);
            add(list, home, "<home>", ignoreCase);
            return new PathNormaliser(list);
        }

        /**
         * A failure for a message: the exception's simple class name and its message with every known path
         * replaced. An {@link UncheckedIOException} is described by its {@link IOException} cause.
         */
        public String describe(Throwable e) {
            Throwable shown = e instanceof UncheckedIOException && e.getCause() != null ? e.getCause() : e;
            return shown.getClass().getSimpleName() + ": " + apply(String.valueOf(shown.getMessage()));
        }

        /** The line with every known path replaced. */
        public String apply(String line) {
            String out = line;
            for (Map.Entry<Pattern, String> entry : replacements) {
                out = entry.getKey().matcher(out).replaceAll(entry.getValue());
            }
            return out;
        }
    }

    /** The log lines after every rule: prefixes stripped, paths replaced, the listed lines dropped or rewritten. */
    public static List<String> normaliseLog(List<String> lines, PathNormaliser paths) {
        List<String> out = new ArrayList<>();
        String previousRule = null;
        for (String raw : lines) {
            String line = raw;
            for (LogRule rule : LOG_RULES.subList(0, 2)) {
                Matcher m = rule.pattern().matcher(line);
                if (m.matches()) {
                    line = m.replaceFirst(rule.replacement());
                    break;
                }
            }
            line = paths.apply(line);
            String matched = null;
            boolean drop = false;
            for (LogRule rule : LOG_RULES.subList(2, LOG_RULES.size())) {
                if (rule.after() != null && !rule.after().equals(previousRule) && !rule.name().equals(previousRule)) {
                    continue;
                }
                if (rule.action() == Action.REPLACE_IN_LINE) {
                    line = rule.pattern().matcher(line).replaceAll(rule.replacement());
                    continue;
                }
                Matcher m = rule.pattern().matcher(line);
                if (!m.matches()) {
                    continue;
                }
                if (rule.action() == Action.REPLACE) {
                    line = m.replaceFirst(rule.replacement());
                } else if (rule.action() == Action.DROP_MOD_LIST || !namesKit(line)) {
                    drop = true;
                }
                matched = rule.name();
                break;
            }
            previousRule = matched;
            if (!drop) {
                out.add(line);
            }
        }
        return out;
    }

    private static boolean namesKit(String line) {
        return line.toLowerCase(Locale.ROOT).contains("seamkit");
    }

    /**
     * Compares the two runs of one loader and builds the report (R235-R237, R242, R250). {@code kitJar} is the kit's
     * production jar: on both loaders, a {@code data/} or {@code assets/} entry in it is a guard. On Forge, the pack
     * Forge makes for it ({@link #FORGE_KIT_PACK}) is allowed only in {@code with}, and only while the jar has
     * neither.
     */
    public static Result compare(String loader, Run without, Run with, Env env, Path kitJar) {
        List<String> guards = new ArrayList<>();
        List<String> head = new ArrayList<>();
        head.add(runLine(without, guards, "seamkit=false"));
        head.add(runLine(with, guards, "seamkit=true"));
        // R250: a kit jar with data/ or assets/ fails on both loaders; on Forge it also voids the pack allowance.
        List<String> resourceDirs = resourceDirs(kitJar);
        for (String folder : resourceDirs) {
            guards.add("kit jar has " + folder);
        }
        String packAllowance = loader.equals("forge") && resourceDirs.isEmpty() ? FORGE_KIT_PACK : null;

        List<String> items = new ArrayList<>();
        List<String> allowed = new ArrayList<>();
        List<String> sections = new ArrayList<>();
        List<String> differing = new ArrayList<>();
        Map<String, Integer> counts = new TreeMap<>();
        for (String file : DUMP_FILES) {
            compareItem(file, readLines(without.dir().resolve("silentcheck").resolve(file)),
                    readLines(with.dir().resolve("silentcheck").resolve(file)),
                    file.equals("packs.txt") ? packAllowance : null, items, allowed, sections, differing, counts);
        }
        compareItem("world/data", savedData(without.dir()), savedData(with.dir()), null, items, allowed, sections,
                differing, counts);
        compareItem("config", configFiles(without.dir()), configFiles(with.dir()), null, items, allowed, sections,
                differing, counts);
        compareItem("latest.log", normalisedLog(without, env), normalisedLog(with, env), null, items, allowed,
                sections, differing, counts);

        boolean passed = guards.isEmpty() && differing.isEmpty();
        List<String> lines = new ArrayList<>();
        lines.add("silentCheck " + loader + ": " + (passed ? "PASS" : "FAIL"));
        lines.addAll(head);
        for (String guard : guards) {
            lines.add("guard: " + guard);
        }
        lines.addAll(items);
        lines.addAll(allowed);
        lines.addAll(sections);
        // Belt and braces: the report never carries a local path, whatever the dumps held.
        PathNormaliser withoutPaths = PathNormaliser.of(without.dir(), env.home(), env.jdk(), env.ignoreCase());
        PathNormaliser withPaths = PathNormaliser.of(with.dir(), env.home(), env.jdk(), env.ignoreCase());
        List<String> clean = lines.stream().map(withoutPaths::apply).map(withPaths::apply)
                .collect(Collectors.toList());
        List<String> failures = new ArrayList<>(differing);
        failures.addAll(guards);
        return new Result(passed, List.copyOf(clean), List.copyOf(failures), Map.copyOf(counts));
    }

    /**
     * Which of {@code data/} and {@code assets/} the jar has entries under (R242); a jar that cannot be read counts
     * as having both, so the allowance never rests on a jar nobody looked into.
     */
    static List<String> resourceDirs(Path jar) {
        if (jar == null || !Files.isRegularFile(jar)) {
            return List.of("data/", "assets/");
        }
        boolean data = false;
        boolean assets = false;
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            for (ZipEntry entry : Collections.list(zip.entries())) {
                data |= entry.getName().startsWith("data/");
                assets |= entry.getName().startsWith("assets/");
            }
        } catch (IOException e) {
            return List.of("data/", "assets/");
        }
        List<String> found = new ArrayList<>();
        if (data) {
            found.add("data/");
        }
        if (assets) {
            found.add("assets/");
        }
        return found;
    }

    /** The "run" line, adding a guard for each R235 condition the run fails. */
    private static String runLine(Run run, List<String> guards, String expectedLoaded) {
        String name = run.name();
        Path out = run.dir().resolve("silentcheck");
        if (!"0".equals(run.exit())) {
            guards.add(name + " exit=" + run.exit());
        }
        for (String file : HELPER_FILES) {
            Path path = out.resolve(file);
            if (!Files.isRegularFile(path)) {
                guards.add(name + " " + file + " is missing");
            } else if (readLines(path).isEmpty()) {
                guards.add(name + " " + file + " is empty");
            } else if (readLines(path).stream().allMatch(String::isBlank)) {
                guards.add(name + " " + file + " is blank");
            }
        }
        boolean error = Files.exists(out.resolve("error.txt"));
        if (error) {
            guards.add(name + " error.txt exists");
        }
        Path log = run.dir().resolve("logs").resolve("latest.log");
        boolean done = false;
        if (!Files.isRegularFile(log)) {
            guards.add(name + " logs/latest.log is missing");
        } else {
            done = readLines(log).stream().anyMatch(l -> DONE_LINE.matcher(l).matches());
            if (!done) {
                guards.add(name + " latest.log has no Done line");
            }
        }
        // A missing, empty or blank loaded.txt already has its guard above.
        List<String> loadedLines = readLines(out.resolve("loaded.txt"));
        String loaded = loadedLines == null ? "" : String.join(" ", loadedLines).trim();
        if (loaded.isEmpty()) {
            loaded = "missing";
        } else if (!loaded.equals(expectedLoaded)) {
            guards.add(name + " loaded.txt is " + loaded);
        }
        return "run " + name + ": exit=" + run.exit() + " loaded=" + loaded
                + " error=" + (error ? "yes" : "no") + " done=" + (done ? "yes" : "no");
    }

    private static List<String> normalisedLog(Run run, Env env) {
        Path log = run.dir().resolve("logs").resolve("latest.log");
        if (!Files.isRegularFile(log)) {
            return null;
        }
        return normaliseLog(readLines(log), PathNormaliser.of(run.dir(), env.home(), env.jdk(), env.ignoreCase()));
    }

    /**
     * The saved data of every dimension (R249): the sorted paths, relative to {@code world/}, of every file that has a
     * folder named {@code data} anywhere in its path below {@code world/} ({@code data/raids.dat},
     * {@code DIM-1/data/...}), or null without {@code world/}.
     */
    private static List<String> savedData(Path run) {
        Path world = run.resolve("world");
        if (!Files.isDirectory(world)) {
            return null;
        }
        return files(world, world).stream().filter(path -> {
            List<String> folders = List.of(path.split("/"));
            return folders.subList(0, folders.size() - 1).contains("data");
        }).collect(Collectors.toList());
    }

    /**
     * The config files (R249, R252): the sorted paths, relative to the run directory, of every file under
     * {@code config/}, {@code defaultconfigs/} and {@code world/serverconfig/} (any may be absent), or null without
     * the run directory.
     */
    private static List<String> configFiles(Path run) {
        if (!Files.isDirectory(run)) {
            return null;
        }
        List<String> out = new ArrayList<>(files(run.resolve("config"), run));
        out.addAll(files(run.resolve("defaultconfigs"), run));
        out.addAll(files(run.resolve("world").resolve("serverconfig"), run));
        Collections.sort(out);
        return out;
    }

    /** The sorted {@code /}-separated paths, relative to {@code base}, of every file under {@code dir}, if any. */
    private static List<String> files(Path dir, Path base) {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            return walk.filter(Files::isRegularFile).map(p -> base.relativize(p).toString().replace('\\', '/'))
                    .sorted().collect(Collectors.toList());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Adds the item line, and on a difference its section and its name. A missing side makes the item
     * {@code missing}. Both sides are compared as sorted lists, so order is free and counts matter; the section lists
     * the difference, in sorted order, each surplus line once per extra copy. {@code allowance}, when set, is the one
     * line allowed once, only in {@code with}: if it is the whole difference, the item is equal with
     * {@code allowed=1} and an {@code allowed:} line; any other difference shows in full.
     */
    private static void compareItem(String item, List<String> without, List<String> with, String allowance,
            List<String> items, List<String> allowed, List<String> sections, List<String> differing,
            Map<String, Integer> counts) {
        TreeMap<String, Integer> balance = new TreeMap<>();
        if (without != null && with != null) {
            without.forEach(l -> balance.merge(l, 1, Integer::sum));
            with.forEach(l -> balance.merge(l, -1, Integer::sum));
            balance.values().removeIf(v -> v == 0);
        }
        String state;
        String suffix = "";
        if (without == null || with == null) {
            state = "missing";
        } else if (balance.isEmpty()) {
            state = "equal";
        } else if (allowance != null && balance.size() == 1 && balance.getOrDefault(allowance, 0) == -1) {
            state = "equal";
            suffix = " allowed=1";
            allowed.add("allowed: " + item + " with: " + allowance);
        } else {
            state = "differs";
        }
        items.add("item " + item + ": " + state + " without=" + count(without) + " with=" + count(with) + suffix);
        if (state.equals("equal")) {
            return;
        }
        differing.add(item);
        if (state.equals("missing")) {
            counts.put(item, 0);
            return;
        }
        List<String> section = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : balance.entrySet()) {
            for (int i = 0; i < entry.getValue(); i++) {
                section.add("only in without: " + entry.getKey());
            }
        }
        for (Map.Entry<String, Integer> entry : balance.entrySet()) {
            for (int i = 0; i < -entry.getValue(); i++) {
                section.add("only in with: " + entry.getKey());
            }
        }
        sections.add("== " + item);
        sections.addAll(section);
        counts.put(item, section.size());
    }

    private static String count(List<String> lines) {
        return lines == null ? "-" : Integer.toString(lines.size());
    }

    /** A file's lines (UTF-8, malformed bytes replaced, CR stripped, no trailing empty line), or null if absent. */
    static List<String> readLines(Path file) {
        if (!Files.isRegularFile(file)) {
            return null;
        }
        String text;
        try {
            text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        List<String> lines = new ArrayList<>();
        for (String line : text.split("\n", -1)) {
            lines.add(line.endsWith("\r") ? line.substring(0, line.length() - 1) : line);
        }
        if (!lines.isEmpty() && lines.get(lines.size() - 1).isEmpty()) {
            lines.remove(lines.size() - 1);
        }
        return lines;
    }
}
