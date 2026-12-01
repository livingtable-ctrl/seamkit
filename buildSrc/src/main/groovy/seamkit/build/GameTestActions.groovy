package seamkit.build

import groovy.transform.CompileStatic
import org.gradle.api.Action
import org.gradle.api.GradleException
import org.gradle.api.Task
import org.gradle.api.file.FileCollection

import java.nio.file.Path
import java.util.regex.Matcher
import java.util.regex.Pattern

/**
 * The task actions of the GameTest checks and runs. Each is a class, never a closure in a build script. Its fields
 * are Files and Strings, plus, for checkSingleGameTestClass, the FileCollection the task declares as its inputs; all
 * are taken at configuration time. Under the configuration cache, a script closure that reaches its script (for
 * example by calling {@code file(...)}) fails at execution time with "Cannot reference a Gradle script object from
 * a Groovy closure". Tested by GameTestActionsTest ({@code ./gradlew -p buildSrc test}).
 */
@CompileStatic
final class GameTestActions {
    private GameTestActions() {}

    /** checkGameTestStyle: every @GameTest in the file is written as @GameTest( alone at the start of its line. */
    static final class CheckStyle implements Action<Task> {
        private final File gameTestSource

        CheckStyle(File gameTestSource) {
            this.gameTestSource = gameTestSource
        }

        @Override
        void execute(Task task) {
            // An annotation in any spelling is well styled only if it starts the line, has its opening paren, and
            // nothing follows its balanced closing paren.
            int annotated = GameTestSource.annotatedCount(gameTestSource)
            int wellStyled = GameTestSource.wellStyledCount(gameTestSource)
            if (annotated != wellStyled) {
                throw new GradleException("SeamGameTests.java must write each @GameTest( at the start of its own " +
                        "line (found ${annotated} @GameTest annotations, ${wellStyled} written that way). " +
                        "Put the annotation alone on its line, short form, directly above the method.")
            }
        }
    }

    /**
     * checkSingleGameTestClass: no file in {@code sources} but the expected one uses @GameTest. {@code sources} is the
     * same file collection the task declares as its inputs (a file tree, so Gradle's default excludes apply), and it
     * is read when the action runs, so a file added after the configuration cache entry was stored is still seen.
     */
    static final class CheckSingleClass implements Action<Task> {
        private final FileCollection sources
        private final File expectedFile
        private final File rootDir
        private final String className

        CheckSingleClass(FileCollection sources, File expectedFile, File rootDir, String className) {
            this.sources = sources
            this.expectedFile = expectedFile
            this.rootDir = rootDir
            this.className = className
        }

        @Override
        void execute(Task task) {
            Path rootPath = rootDir.toPath()
            List<String> problems = []
            if (!expectedFile.exists()) {
                problems.add("${expectedFile.name} is missing.".toString())
            }
            List<File> files = new ArrayList<>(sources.files)
            files.sort { File file -> file.path }
            for (File source : files) {
                // Comments and string contents are ignored; @GameTestHolder does not count.
                if (source != expectedFile && GameTestSource.usesGameTest(source)) {
                    problems.add("${rootPath.relativize(source.toPath()).join('/')} uses @GameTest.".toString())
                }
            }
            if (problems) {
                String structure = "${className.toLowerCase(Locale.ROOT)}.empty.nbt"
                throw new GradleException(
                        "GameTest single-class rule broken:\n  " + problems.join("\n  ") +
                        "\nForge looks up @GameTest(template = \"empty\") as minecraft:<test class lowercase>.empty, " +
                        "and forge/build.gradle copies empty.nbt under the name '${structure}' only. " +
                        "Keep every @GameTest in ${className}.java. " +
                        "If you rename the class or add another GameTest class, " +
                        "change 'gameTestClass' in forge/build.gradle and add one structure copy per class.")
            }
        }
    }

    /** Forge run: the server log must say "N GAME TESTS COMPLETE" and "All N required tests passed". */
    static final class VerifyForgeRun implements Action<Task> {
        private final File gameTestSource
        private final File log

        VerifyForgeRun(File gameTestSource, File log) {
            this.gameTestSource = gameTestSource
            this.log = log
        }

        @Override
        void execute(Task task) {
            int expected = GameTestSource.expectedCount(gameTestSource)
            String text = log.exists() ? log.text : ''
            if (!Pattern.compile("=+ ${expected} GAME TESTS COMPLETE").matcher(text).find()
                    || !Pattern.compile("All ${expected} required tests passed").matcher(text).find()) {
                throw new GradleException("GameTest run did not report 'All ${expected} required tests passed' " +
                        "(${expected} = @GameTest methods in SeamGameTests). Look for a mod loading error in ${log}.")
            }
        }
    }

    /** Fabric run: the report XML must hold exactly N test cases and no failure or error. */
    static final class VerifyFabricRun implements Action<Task> {
        private final File gameTestSource
        private final File report

        VerifyFabricRun(File gameTestSource, File report) {
            this.gameTestSource = gameTestSource
            this.report = report
        }

        @Override
        void execute(Task task) {
            int expected = GameTestSource.expectedCount(gameTestSource)
            String text = report.exists() ? report.text : ''
            int ran = 0
            Matcher testCase = Pattern.compile('<testcase ').matcher(text)
            while (testCase.find()) {
                ran++
            }
            if (ran != expected || text.contains('<failure') || text.contains('<error')) {
                throw new GradleException("GameTest report ${report} has ${ran} tests (expected ${expected}) " +
                        "or contains failures.")
            }
        }
    }

    /** Deletes a file left by an earlier run, so a run that writes nothing cannot pass on old results. */
    static final class DeleteFile implements Action<Task> {
        private final File file

        DeleteFile(File file) {
            this.file = file
        }

        @Override
        void execute(Task task) {
            file.delete()
        }
    }

    /** Dedicated-server runs refuse to start without an accepted EULA in their game directory. */
    static final class AcceptEula implements Action<Task> {
        private final File gameDir

        AcceptEula(File gameDir) {
            this.gameDir = gameDir
        }

        @Override
        void execute(Task task) {
            gameDir.mkdirs()
            new File(gameDir, 'eula.txt').text = 'eula=true\n'
        }
    }
}
