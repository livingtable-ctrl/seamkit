package seamkit.build;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.gradle.api.Action;
import org.gradle.api.GradleException;
import org.gradle.api.Project;
import org.gradle.api.Task;
import org.gradle.api.file.FileCollection;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The task actions of the GameTest checks and runs, run directly on temp files with their exact messages. */
class GameTestActionsTest {
    /** The actions never read the task they are attached to. */
    private static final Task NO_TASK = null;
    private static final String TEST =
            "    @GameTest(template = \"empty\")\n    public static void t(GameTestHelper h) {}\n";
    private static final String SINGLE_CLASS_HINT =
            "\nForge looks up @GameTest(template = \"empty\") as minecraft:<test class lowercase>.empty, "
                    + "and forge/build.gradle copies empty.nbt under the name 'seamgametests.empty.nbt' only. "
                    + "Keep every @GameTest in SeamGameTests.java. "
                    + "If you rename the class or add another GameTest class, "
                    + "change 'gameTestClass' in forge/build.gradle and add one structure copy per class.";

    @TempDir
    Path dir;

    @Test
    void forgeRunPassesWithAllTestsPassing() throws IOException {
        File log = write("logs/latest.log",
                "[x] ===== 4 GAME TESTS COMPLETE =====\n[x] All 4 required tests passed :)\n");
        assertPasses(new GameTestActions.VerifyForgeRun(fourTests(), log));
    }

    @Test
    void forgeRunFailsOnWrongCountMissingLogOrFailure() throws IOException {
        File source = fourTests();
        File three = write("three/latest.log",
                "[x] ===== 3 GAME TESTS COMPLETE =====\n[x] All 3 required tests passed :)\n");
        File missing = dir.resolve("missing/latest.log").toFile();
        File failed = write("failed/latest.log",
                "[x] ===== 4 GAME TESTS COMPLETE =====\n[x] 1 required tests failed :(\n");
        for (File log : new File[] {three, missing, failed}) {
            assertFails(new GameTestActions.VerifyForgeRun(source, log),
                    "GameTest run did not report 'All 4 required tests passed' (4 = @GameTest methods in "
                            + "SeamGameTests). Look for a mod loading error in " + log + ".");
        }
    }

    @Test
    void forgeRunFailsWhenCompleteLineMissingOrWrong() throws IOException {
        File source = fourTests();
        File noComplete = write("nocomplete/latest.log", "[x] All 4 required tests passed :)\n");
        File wrongComplete = write("wrongcomplete/latest.log",
                "[x] ===== 3 GAME TESTS COMPLETE =====\n[x] All 4 required tests passed :)\n");
        for (File log : new File[] {noComplete, wrongComplete}) {
            assertFails(new GameTestActions.VerifyForgeRun(source, log),
                    "GameTest run did not report 'All 4 required tests passed' (4 = @GameTest methods in "
                            + "SeamGameTests). Look for a mod loading error in " + log + ".");
        }
    }

    @Test
    void fabricRunPassesWithAllCases() throws IOException {
        File report = write("report.xml", report("<testcase name=\"a\"/>", "<testcase name=\"b\"/>",
                "<testcase name=\"c\"/>", "<testcase name=\"d\"/>"));
        assertPasses(new GameTestActions.VerifyFabricRun(fourTests(), report));
    }

    @Test
    void fabricRunFailsOnFailureErrorOrWrongCount() throws IOException {
        File source = fourTests();
        File failure = write("failure.xml", report("<testcase name=\"a\"/>", "<testcase name=\"b\"/>",
                "<testcase name=\"c\"/>", "<testcase name=\"d\"><failure message=\"x\"/></testcase>"));
        File error = write("error.xml", report("<testcase name=\"a\"/>", "<testcase name=\"b\"/>",
                "<testcase name=\"c\"/>", "<testcase name=\"d\"><error message=\"x\"/></testcase>"));
        File three = write("three.xml", report("<testcase name=\"a\"/>", "<testcase name=\"b\"/>",
                "<testcase name=\"c\"/>"));
        File missing = dir.resolve("missing.xml").toFile();
        assertFails(new GameTestActions.VerifyFabricRun(source, failure),
                "GameTest report " + failure + " has 4 tests (expected 4) or contains failures.");
        assertFails(new GameTestActions.VerifyFabricRun(source, error),
                "GameTest report " + error + " has 4 tests (expected 4) or contains failures.");
        assertFails(new GameTestActions.VerifyFabricRun(source, three),
                "GameTest report " + three + " has 3 tests (expected 4) or contains failures.");
        assertFails(new GameTestActions.VerifyFabricRun(source, missing),
                "GameTest report " + missing + " has 0 tests (expected 4) or contains failures.");
    }

    @Test
    void checkStyleRejectsOneLineAndBareForms() throws IOException {
        File oneLine = write("one/SeamGameTests.java", "class SeamGameTests {\n" + TEST
                + "    @GameTest(template = \"empty\") public static void u(GameTestHelper h) {}\n}\n");
        assertFails(new GameTestActions.CheckStyle(oneLine), styleMessage(2, 1));
        File bare = write("bare/SeamGameTests.java", "class SeamGameTests {\n" + TEST
                + "    @GameTest\n    public static void u(GameTestHelper h) {}\n}\n");
        assertFails(new GameTestActions.CheckStyle(bare), styleMessage(2, 1));
    }

    @Test
    void checkStyleAcceptsANestedCall() throws IOException {
        File nested = write("SeamGameTests.java", "class SeamGameTests {\n" + TEST
                + "    @GameTest(timeoutTicks = f(1), template = \"empty\")\n    public static void u() {}\n}\n");
        assertPasses(new GameTestActions.CheckStyle(nested));
    }

    @Test
    void checkSingleClassPassesWithOneClass() throws IOException {
        File expected = write("common/SeamGameTests.java", "class SeamGameTests {\n" + TEST + "}\n");
        write("forge/Holder.java", "@GameTestHolder(\"x\") class Holder {}\n");
        write("forge/Commented.java", "class Commented {\n    // @GameTest(template = \"empty\")\n}\n");
        assertPasses(singleClass(expected));
    }

    @Test
    void checkSingleClassFindsAPlantedSecondClass() throws IOException {
        File expected = write("common/SeamGameTests.java", "class SeamGameTests {\n" + TEST + "}\n");
        write("forge/Planted.java", "class Planted {\n    @net.minecraft.gametest.framework.GameTest\n}\n");
        assertFails(singleClass(expected),
                "GameTest single-class rule broken:\n  forge/Planted.java uses @GameTest." + SINGLE_CLASS_HINT);
    }

    @Test
    void checkSingleClassListsEveryProblemInPathOrder() throws IOException {
        File expected = dir.resolve("common/SeamGameTests.java").toFile();
        write("fabric/Zeta.java", "class Zeta {\n" + TEST + "}\n");
        write("common/Alpha.java", "class Alpha {\n" + TEST + "}\n");
        write("forge/Mid.java", "class Mid {\n" + TEST + "}\n");
        assertFails(singleClass(expected), "GameTest single-class rule broken:\n"
                + "  SeamGameTests.java is missing.\n"
                + "  common/Alpha.java uses @GameTest.\n"
                + "  fabric/Zeta.java uses @GameTest.\n"
                + "  forge/Mid.java uses @GameTest." + SINGLE_CLASS_HINT);
    }

    @Test
    void checkSingleClassReadsTheTaskInputsDefaultExcludesIncluded() throws IOException {
        File expected = write("common/SeamGameTests.java", "class SeamGameTests {\n" + TEST + "}\n");
        // An editor lock file: Gradle's default excludes leave it out of the task inputs, so the check skips it too.
        write("forge/.#Draft.java", "class Draft {\n" + TEST + "}\n");
        assertPasses(singleClass(expected));
    }

    @Test
    void acceptEulaWritesTheFile() {
        File gameDir = dir.resolve("run/gametest").toFile();
        assertPasses(new GameTestActions.AcceptEula(gameDir));
        assertEquals("eula=true\n", read(new File(gameDir, "eula.txt")));
    }

    @Test
    void deleteFileDeletesTheFile() throws IOException {
        File log = write("logs/latest.log", "old run\n");
        assertPasses(new GameTestActions.DeleteFile(log));
        assertFalse(log.exists());
        // A file that is already gone is not an error.
        assertPasses(new GameTestActions.DeleteFile(log));
    }

    /** The check as forge/build.gradle builds it: one file tree per source root, *.java only. */
    private Action<Task> singleClass(File expected) {
        Project project = ProjectBuilder.builder().withProjectDir(dir.toFile()).build();
        FileCollection sources = project.files();
        for (String root : new String[] {"common", "forge", "fabric"}) {
            sources = sources.plus(project.fileTree(dir.resolve(root), tree -> tree.include("**/*.java")));
        }
        return new GameTestActions.CheckSingleClass(sources, expected, dir.toFile(), "SeamGameTests");
    }

    private File fourTests() throws IOException {
        return write("src/SeamGameTests.java", "class SeamGameTests {\n" + TEST + TEST + TEST + TEST + "}\n");
    }

    private static String report(String... cases) {
        return "<testsuite>\n" + String.join("\n", cases) + "\n</testsuite>\n";
    }

    private static String styleMessage(int annotated, int wellStyled) {
        return "SeamGameTests.java must write each @GameTest( at the start of its own line (found " + annotated
                + " @GameTest annotations, " + wellStyled + " written that way). "
                + "Put the annotation alone on its line, short form, directly above the method.";
    }

    private static void assertPasses(Action<Task> action) {
        assertDoesNotThrow(() -> action.execute(NO_TASK));
    }

    private static void assertFails(Action<Task> action, String message) {
        GradleException thrown = assertThrows(GradleException.class, () -> action.execute(NO_TASK));
        assertEquals(message, thrown.getMessage());
    }

    private File write(String path, String text) throws IOException {
        Path file = dir.resolve(path);
        Files.createDirectories(file.getParent());
        Files.writeString(file, text, StandardCharsets.UTF_8);
        assertTrue(Files.isRegularFile(file));
        return file.toFile();
    }

    private static String read(File file) {
        try {
            return Files.readString(file.toPath(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }
}
