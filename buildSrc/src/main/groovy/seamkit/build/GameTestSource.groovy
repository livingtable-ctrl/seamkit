package seamkit.build

import groovy.transform.CompileStatic

import java.nio.charset.StandardCharsets
import java.util.regex.Pattern

/**
 * Reads GameTest source files for the build checks. One helper shared by checkGameTestStyle, checkSingleGameTestClass
 * and the GameTest run verification, so they all see the same "code only" text. Static methods taking plain values,
 * so the task actions that call them stay configuration-cache safe. Tested by GameTestSourceTest
 * ({@code ./gradlew -p buildSrc test}).
 */
@CompileStatic
final class GameTestSource {
    /** An @GameTest in any spelling: bare, fully qualified, or with a space after the at sign. */
    static final Pattern ANNOTATION = Pattern.compile(/@\s*(?:[\w.]+\.)?GameTest\b/)
    private static final Pattern START = Pattern.compile(/^\s*@GameTest\(/)

    private static final char QUOTE = '"' as char
    private static final char APOSTROPHE = '\'' as char
    private static final char BACKSLASH = '\\' as char
    private static final char SLASH = '/' as char
    private static final char STAR = '*' as char
    private static final char LF = '\n' as char
    private static final char CR = '\r' as char
    private static final char SPACE = ' ' as char
    private static final char OPEN = '(' as char
    private static final char CLOSE = ')' as char
    private static final char U = 'u' as char
    private static final char NONE = 0 as char

    private GameTestSource() {}

    /**
     * The source as code only, read the way javac reads it:
     * <ul>
     * <li>Unicode escapes (a backslash, one or more u, then four hex digits) are translated first, as in
     * JLS 3.3;</li>
     * <li>a line comment becomes one space, a block comment (Javadoc too) one space plus its line breaks;</li>
     * <li>a string, char or text-block literal keeps its delimiters, and its contents are blanked except for line
     * breaks. Escapes inside a literal ({@code \"}, {@code \\}, {@code \"""}) never end it.</li>
     * </ul>
     * Every line break of the input is kept, so line N of the result is line N of the source. A line break written
     * as a Unicode escape ends a comment like a real one but comes out as a space, for the same reason.
     */
    static String code(String text) {
        BitSet escaped = new BitSet()
        String source = translateUnicodeEscapes(text, escaped)
        StringBuilder out = new StringBuilder(source.length())
        int i = 0
        while (i < source.length()) {
            char c = source.charAt(i)
            char next = charAt(source, i + 1)
            if (c == SLASH && next == SLASH) {
                out.append(SPACE)
                i += 2
                while (i < source.length() && !isLineBreak(source.charAt(i))) {
                    i++
                }
            } else if (c == SLASH && next == STAR) {
                out.append(SPACE)
                int end = source.indexOf('*/', i + 2)
                int stop = end < 0 ? source.length() : end + 2
                keepLineBreaks(source, escaped, i + 2, stop, out)
                i = stop
            } else if (c == QUOTE && next == QUOTE && charAt(source, i + 2) == QUOTE) {
                i = textBlock(source, escaped, i, out)
            } else if (c == QUOTE || c == APOSTROPHE) {
                i = literal(source, i, out)
            } else {
                out.append(isLineBreak(c) && escaped.get(i) ? SPACE : c)
                i++
            }
        }
        return out.toString()
    }

    /** The code lines of the file (see {@link #code}), without import lines. */
    static List<String> codeLines(File source) {
        List<String> lines = []
        for (String line : code(source.getText(StandardCharsets.UTF_8.name())).readLines()) {
            if (!line.trim().startsWith('import ')) {
                lines.add(line)
            }
        }
        return lines
    }

    /** Whether the file uses the annotation in any spelling, outside comments and literals. */
    static boolean usesGameTest(File source) {
        return ANNOTATION.matcher(code(source.getText(StandardCharsets.UTF_8.name()))).find()
    }

    /** The number of lines that start with @GameTest(, which is what the run checks compare against. */
    static int expectedCount(File source) {
        int count = 0
        for (String line : codeLines(source)) {
            if (START.matcher(line).find()) {
                count++
            }
        }
        return count
    }

    /** The number of lines that use the annotation in any spelling. */
    static int annotatedCount(File source) {
        int count = 0
        for (String line : codeLines(source)) {
            if (ANNOTATION.matcher(line).find()) {
                count++
            }
        }
        return count
    }

    /** The number of lines that start with @GameTest( and have nothing after its balanced closing paren. */
    static int wellStyledCount(File source) {
        int count = 0
        for (String line : codeLines(source)) {
            if (START.matcher(line).find() && !hasTrailingText(line)) {
                count++
            }
        }
        return count
    }

    private static boolean hasTrailingText(String line) {
        int depth = 0
        for (int i = line.indexOf('@GameTest('); i < line.length(); i++) {
            char c = line.charAt(i)
            if (c == OPEN) {
                depth++
            } else if (c == CLOSE && --depth == 0) {
                return !line.substring(i + 1).trim().isEmpty()
            }
        }
        return false // The annotation continues on the next line.
    }

    /**
     * JLS 3.3: a backslash preceded by an even number of backslashes, then one or more u and four hex digits, is
     * one character. The positions of translated characters are set in {@code escaped}.
     */
    private static String translateUnicodeEscapes(String text, BitSet escaped) {
        if (text.indexOf('\\u') < 0) {
            return text
        }
        StringBuilder out = new StringBuilder(text.length())
        int backslashes = 0 // raw backslashes directly before i
        int i = 0
        while (i < text.length()) {
            char c = text.charAt(i)
            if (c == BACKSLASH && backslashes % 2 == 0) {
                int hex = i + 1
                while (charAt(text, hex) == U) {
                    hex++
                }
                if (hex > i + 1 && isHex(text, hex, 4)) {
                    escaped.set(out.length())
                    out.append((char) Integer.parseInt(text.substring(hex, hex + 4), 16))
                    i = hex + 4
                    backslashes = 0
                    continue
                }
            }
            backslashes = c == BACKSLASH ? backslashes + 1 : 0
            out.append(c)
            i++
        }
        return out.toString()
    }

    /** A string or char literal starting at {@code start}; returns the index after it. */
    private static int literal(String source, int start, StringBuilder out) {
        char quote = source.charAt(start)
        int i = start + 1
        while (i < source.length()) {
            char c = source.charAt(i)
            if (isLineBreak(c)) {
                break // Unterminated (javac rejects it): stop at the line end so the damage stays on one line.
            } else if (c == BACKSLASH) {
                i += isLineBreak(charAt(source, i + 1)) ? 1 : 2
            } else {
                i++
                if (c == quote) {
                    break
                }
            }
        }
        out.append(quote).append(quote)
        return i
    }

    /** A text block starting at {@code start} (its opening """); returns the index after its closing """. */
    private static int textBlock(String source, BitSet escaped, int start, StringBuilder out) {
        out.append('"""')
        int i = start + 3
        while (i < source.length()) {
            if (source.charAt(i) == BACKSLASH) {
                // An escape, including \""" and a backslash before a line break, is two characters.
                int stop = Math.min(i + 2, source.length())
                keepLineBreaks(source, escaped, i, stop, out)
                i = stop
            } else if (source.startsWith('"""', i)) {
                out.append('"""')
                return i + 3
            } else {
                keepLineBreaks(source, escaped, i, i + 1, out)
                i++
            }
        }
        return i // Unterminated (javac rejects it).
    }

    /** Appends the real line breaks in {@code source[from, to)}, and nothing else. */
    private static void keepLineBreaks(String source, BitSet escaped, int from, int to, StringBuilder out) {
        for (int i = from; i < to; i++) {
            char c = source.charAt(i)
            if (isLineBreak(c) && !escaped.get(i)) {
                out.append(c)
            }
        }
    }

    private static boolean isLineBreak(char c) {
        return c == LF || c == CR
    }

    private static char charAt(String text, int i) {
        return i < text.length() ? text.charAt(i) : NONE
    }

    private static boolean isHex(String text, int from, int count) {
        if (from + count > text.length()) {
            return false
        }
        for (int i = from; i < from + count; i++) {
            if (Character.digit(text.charAt(i), 16) < 0) {
                return false
            }
        }
        return true
    }
}
