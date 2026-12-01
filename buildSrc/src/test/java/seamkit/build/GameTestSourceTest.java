package seamkit.build;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The source reading behind checkGameTestStyle, checkSingleGameTestClass and the GameTest run count. Each sample is
 * Java source written as one Java string per line, so the escapes below are those of the test, not of the sample.
 */
class GameTestSourceTest {
    private static final String HEADER = "class T {";
    private static final String REAL = "    @GameTest(template = \"empty\")";
    private static final String METHOD = "    public static void x(GameTestHelper h) {}";
    private static final String FOOTER = "}";
    private static final Pattern LINE_START = Pattern.compile("^\\s*@GameTest\\(");
    private static final Pattern LINE_BREAK = Pattern.compile("\r\n|\r|\n");

    @TempDir
    Path dir;

    @Test
    void textBlockWithOddQuotesDoesNotHideAnnotation() throws IOException {
        // One lone quote inside the block.
        assertOneRealTest("odd quote", block(
                "    static final String B = \"\"\"",
                "        a \" b",
                "        \"\"\";"));
        // An escaped triple quote, then one more lone quote.
        assertOneRealTest("escaped triple quote", block(
                "    static final String B = \"\"\"",
                "        x \\\"\"\" y \"",
                "        \"\"\";"));
        // An escaped backslash right before the closing delimiter, on the same line as a lone quote.
        assertOneRealTest("escaped backslash before close", block(
                "    static final String B = \"\"\"",
                "        \" \\\\\"\"\";"));
        // A block that holds a fake annotation and comment markers.
        assertOneRealTest("fake annotation inside", block(
                "    static final String B = \"\"\"",
                "        /* \" // ",
                "    @GameTest(template = \"x\")",
                "        \"\"\";"));
        // Two blocks, a line continuation and a char-like sequence inside.
        assertOneRealTest("two blocks", block(
                "    static final String B = \"\"\"",
                "        one \" \\",
                "        two",
                "        \"\"\" + \"\"\"",
                "        '\"'",
                "        \"\"\";"));
        assertEquals("    String b = \"\"\"\n\"\"\"; f();",
                GameTestSource.code("    String b = \"\"\"\n  a \" b\"\"\"; f();"));
    }

    @Test
    void commentMarkersInsideStringsAreIgnored() throws IOException {
        for (String literal : List.of("\"/*\"", "\"*/\"", "\"//\"", "\"http://x\"")) {
            assertOneRealTest(literal, blockWithTail(new String[] {
                    "    static final String S = " + literal + ";",
                    "    static final String GLOB = \"src/*\";"},
                    "    static final String E = \"*/\";"));
            assertEquals("a = \"\"; b();", GameTestSource.code("a = " + literal + "; b();"), literal);
        }
    }

    @Test
    void escapedQuotesAndBackslashes() throws IOException {
        // "a\"b": the escaped quote does not end the string.
        assertOneRealTest("escaped quote", block("    static final String S = \"a\\\"b\"; // \""));
        assertEquals("s = \"\"; f();", GameTestSource.code("s = \"a\\\"b\"; f();"));
        // "a\\" followed by code: the escaped backslash does not escape the closing quote.
        assertOneRealTest("escaped backslash", block("    static final String S = \"a\\\\\"; static final int N = 1;"));
        assertEquals("s = \"\"; int n = 1;  ", GameTestSource.code("s = \"a\\\\\"; int n = 1; // \""));
        // "\\\"": a backslash, then an escaped quote.
        assertOneRealTest("backslash then quote", block("    static final String S = \"\\\\\\\"\";"));
        assertEquals("s = \"\"; f();", GameTestSource.code("s = \"\\\\\\\"\"; f();"));
    }

    @Test
    void loneEscapedQuoteAndLoneEscapedBackslash() throws IOException {
        // "\"": one backslash escapes the quote after it, so the string ends at the next quote. The "/*" after it
        // would hide the real test if the string ended too early.
        assertOneRealTest("only an escaped quote",
                block("    static final String S = \"\\\"\"; static final String T = \"/*\";"));
        assertEquals("s = \"\"; f();", GameTestSource.code("s = \"\\\"\"; f();"));
        // "\\"; f();: two backslashes are one escaped backslash, which does not escape the quote after it.
        assertOneRealTest("only an escaped backslash",
                block("    static final String S = \"\\\\\"; static final String T = \"/*\";"));
        assertEquals("s = \"\"; f();", GameTestSource.code("s = \"\\\\\"; f();"));
    }

    @Test
    void blockCommentClosesAtTheFirstEnd() throws IOException {
        // Block comments do not nest: the first */ closes the comment, so the annotation after it is code.
        String line = "    /* /* */ @GameTest(template = \"empty\") /* x */";
        assertOneRealTest("second opener inside a comment", String.join("\n", HEADER, line, METHOD, FOOTER, ""));
        assertEquals("  @GameTest(template = \"\")  ",
                GameTestSource.code("/* /* */ @GameTest(template = \"empty\") /* x */"));
    }

    @Test
    void charLiterals() throws IOException {
        for (String literal : List.of("'\"'", "'\\''", "'\\\\'", "'/'")) {
            assertOneRealTest(literal, block(
                    "    static final char C = " + literal + ";",
                    "    static final int D = " + literal + " + " + literal + ";"));
            assertEquals("c = ''; f();", GameTestSource.code("c = " + literal + "; f();"), literal);
        }
        assertEquals("b = c == '' || c == '';  ", GameTestSource.code("b = c == '/' || c == '*'; // x"));
    }

    @Test
    void commentedAnnotationsAreNotCounted() throws IOException {
        List<String[]> comments = List.of(
                new String[] {"    // @GameTest(template = \"empty\")"},
                new String[] {"    /* @GameTest(template = \"empty\") */"},
                new String[] {
                    "    /**",
                    "     * Not a test: {@code @GameTest(template = \"empty\")}",
                    "     * @GameTest(template = \"empty\")",
                    "     */"},
                new String[] {"    /* \"a @GameTest( \" ' */"},
                new String[] {
                    "    /* it's \"",
                    "    @GameTest(template = \"x\")",
                    "     */"});
        for (String[] comment : comments) {
            String label = String.join(" | ", comment);
            List<String> only = new ArrayList<>(List.of(HEADER));
            only.addAll(List.of(comment));
            only.add(FOOTER);
            File file = write(String.join("\n", only) + "\n");
            assertEquals(0, GameTestSource.expectedCount(file), label + ": expectedCount");
            assertEquals(0, GameTestSource.annotatedCount(file), label + ": annotatedCount");
            assertFalse(GameTestSource.usesGameTest(file), label + ": usesGameTest");
            assertOneRealTest(label, block(comment));
        }
    }

    @Test
    void lineNumbersArePreserved() throws IOException {
        String text = String.join("\n",
                "class T {",                                    // 0
                "    static final String B = \"\"\"",           // 1
                "        a \" b",                               // 2
                "        /* c",                                 // 3
                "        \"\"\";",                              // 4
                "    @GameTest(template = \"empty\")",          // 5
                METHOD,                                         // 6
                "    /* one \"",                                // 7
                "     * two '",                                 // 8
                "     */",                                      // 9
                "    @GameTest(template = \"empty\")",          // 10
                METHOD,                                         // 11
                "    static final String S = \"x\\\\\"; // \"", // 12
                "    @GameTest(template = \"empty\")",          // 13
                METHOD,                                         // 14
                "}",                                            // 15
                "");
        List<Integer> expected = List.of(5, 10, 13);
        for (String newline : List.of("\n", "\r\n")) {
            String input = text.replace("\n", newline);
            String code = GameTestSource.code(input);
            String[] inLines = LINE_BREAK.split(input, -1);
            String[] outLines = LINE_BREAK.split(code, -1);
            assertEquals(inLines.length, outLines.length, "line count, newline " + newline.length());
            List<Integer> found = new ArrayList<>();
            for (int i = 0; i < outLines.length; i++) {
                if (LINE_START.matcher(outLines[i]).find()) {
                    found.add(i);
                }
            }
            assertEquals(expected, found, "annotation lines, newline " + newline.length());
            assertEquals(3, GameTestSource.expectedCount(write(input)));
        }
    }

    @Test
    void unicodeEscapesAreReadAsJavaReadsThem() throws IOException {
        // \u0022 is a quote to javac, so "/*" written with escapes is still just a string.
        assertOneRealTest("escaped quotes", block("    static final String S = \\u0022/*\\u0022;"));
        // An escaped at sign is a real annotation.
        assertOneRealTest("escaped at sign", String.join("\n", HEADER, "    \\u0040GameTest(template = \"empty\")",
                METHOD, FOOTER, ""));
        // An escaped line break ends a line comment, but the source line stays one line.
        String code = GameTestSource.code("a(); // x\\u000ab();\nc();");
        assertEquals("a();   b();\nc();", code);
        // A backslash that is itself escaped does not start an escape.
        assertEquals("s = \"\"; f();", GameTestSource.code("s = \"\\\\u0022\"; f();"));
    }

    @Test
    void unterminatedLiteralStopsAtLineEnd() throws IOException {
        assertOneRealTest("unterminated string", block("    static final String S = \"abc"));
        assertOneRealTest("unterminated char", block("    static final char C = 'a"));
    }

    @Test
    void expectedCountCountsLineStartAnnotationsOnly() throws IOException {
        File file = write(String.join("\n",
                "import net.minecraft.gametest.framework.GameTest;",
                HEADER, REAL, METHOD, REAL, METHOD,
                "    @GameTest(",
                "            template = \"empty\")",
                METHOD,
                "    @net.minecraft.gametest.framework.GameTest(template = \"empty\")",
                METHOD,
                "    @ GameTest(template = \"empty\")",
                METHOD,
                "    @GameTestHolder(\"x\")",
                FOOTER, ""));
        assertEquals(3, GameTestSource.expectedCount(file));
        assertEquals(5, GameTestSource.annotatedCount(file));
        assertEquals(3, GameTestSource.wellStyledCount(file));
        assertFalse(GameTestSource.usesGameTest(write("@GameTestHolder(\"x\") class T {}\n")));
        assertTrue(GameTestSource.usesGameTest(write("@net.minecraft.gametest.framework.GameTest class T {}\n")));
    }

    @Test
    void trailingTextAfterTheBalancedParenFails() throws IOException {
        assertStyle("comment after (comments are whitespace)", 1, 1, "    @GameTest(template = \"empty\") // note");
        assertStyle("block comment after", 1, 0, "    @GameTest(template = \"empty\") /* note */ int x;");
        assertStyle("paren inside a string", 1, 1, "    @GameTest(template = \"a)b\")");
    }

    @Test
    void nestedCallInsideTheAnnotationPasses() throws IOException {
        assertStyle("nested call", 1, 1, "    @GameTest(timeoutTicks = f(1), template = \"empty\")");
        assertStyle("nested call last", 1, 1, "    @GameTest(timeoutTicks = Math.max(1, f(2)))");
    }

    @Test
    void oneLineFormFails() throws IOException {
        assertStyle("one line", 1, 0, "    @GameTest(template = \"empty\") public static void x(GameTestHelper h) {}");
        assertStyle("one line, nested", 1, 0, "    @GameTest(timeoutTicks = f(1)) public static void x() {}");
    }

    @Test
    void bareAnnotationFails() throws IOException {
        File file = write(String.join("\n", HEADER, "    @GameTest", METHOD, FOOTER, ""));
        assertEquals(0, GameTestSource.expectedCount(file));
        assertEquals(1, GameTestSource.annotatedCount(file));
        assertEquals(0, GameTestSource.wellStyledCount(file));
    }

    /** The class header, the given lines, one real test, then the trailing lines and the footer. */
    private static String blockWithTail(String[] before, String... after) {
        List<String> lines = new ArrayList<>(List.of(HEADER));
        lines.addAll(List.of(before));
        lines.add(REAL);
        lines.add(METHOD);
        lines.addAll(List.of(after));
        lines.add(FOOTER);
        return String.join("\n", lines) + "\n";
    }

    private static String block(String... before) {
        return blockWithTail(before);
    }

    private void assertOneRealTest(String label, String text) throws IOException {
        File file = write(text);
        assertEquals(1, GameTestSource.expectedCount(file), label + ": expectedCount");
        assertEquals(1, GameTestSource.annotatedCount(file), label + ": annotatedCount");
        assertEquals(1, GameTestSource.wellStyledCount(file), label + ": wellStyledCount");
        assertTrue(GameTestSource.usesGameTest(file), label + ": usesGameTest");
        assertEquals(LINE_BREAK.split(text, -1).length, LINE_BREAK.split(GameTestSource.code(text), -1).length,
                label + ": line count");
    }

    private void assertStyle(String label, int annotated, int wellStyled, String annotationLine) throws IOException {
        File file = write(String.join("\n", HEADER, annotationLine, METHOD, FOOTER, ""));
        assertEquals(annotated, GameTestSource.annotatedCount(file), label + ": annotatedCount");
        assertEquals(wellStyled, GameTestSource.wellStyledCount(file), label + ": wellStyledCount");
    }

    private File write(String text) throws IOException {
        Path file = Files.createTempFile(dir, "Sample", ".java");
        Files.writeString(file, text, StandardCharsets.UTF_8);
        return file.toFile();
    }
}
