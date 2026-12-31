package re.neotamia.nightconfig.core.serde;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Portable pattern subset (contract pattern-subset § 1 to § 5): the ECMA-262 verdicts of the
 * committed corpus, the refused constructs with their name and position, the translation of the
 * dialect differences and the cost of a match.
 */
class PortablePatternTest {

    private static final String WHITE_SPACE = "\\t\\n\\x0B\\f\\r \\u00A0\\u1680\\u2000-\\u200A"
        + "\\u2028\\u2029\\u202F\\u205F\\u3000\\uFEFF";
    private static final String WORD = "[A-Za-z0-9_]";

    static Stream<Arguments> corpus() {
        return readTsv("pattern-corpus.tsv", 3).stream()
            .map(f -> Arguments.of(f[0], decode(f[1]), Boolean.parseBoolean(f[2]), f[1]));
    }

    static Stream<Arguments> refused() {
        return readTsv("pattern-refused.tsv", 3).stream()
            .map(f -> Arguments.of(f[0], f[1], Integer.parseInt(f[2])));
    }

    @ParameterizedTest(name = "{0} on \"{3}\" is {2}")
    @MethodSource("corpus")
    void givesTheVerdictOfEcmaScript(String pattern, String text, boolean expected, String raw) {
        assertEquals(expected, PortablePattern.compile(pattern).find(text),
            () -> pattern + " translated to " + PortablePattern.compile(pattern).javaPattern());
    }

    @Test
    void theCorpusIsNotEmpty() {
        assertTrue(corpus().count() >= 60);
        assertTrue(refused().count() >= 25);
    }

    @ParameterizedTest(name = "{0} is refused as {1} at {2}")
    @MethodSource("refused")
    void refusesTheConstructsOutsideTheSubset(String pattern, String construct, int position) {
        PortablePattern.RefusedException error = assertThrows(
            PortablePattern.RefusedException.class, () -> PortablePattern.compile(pattern));

        assertEquals(construct, error.construct(), error::getMessage);
        assertEquals(position, error.position(), error::getMessage);
        assertInstanceOf(IllegalArgumentException.class, error);
    }

    @Test
    void theMessageNamesTheConstructAndItsPosition() {
        PortablePattern.RefusedException refused = assertThrows(
            PortablePattern.RefusedException.class, () -> PortablePattern.compile("ab(?<=c)"));
        assertEquals("lookbehind at position 2 is not in the portable subset",
            refused.getMessage());

        PortablePattern.RefusedException invalid = assertThrows(
            PortablePattern.RefusedException.class, () -> PortablePattern.compile("a{3,2}"));
        assertTrue(invalid.getMessage().startsWith("invalid pattern at position 1: "),
            invalid.getMessage());
    }

    @Test
    void translatesTheDotWithoutTheNextLine() {
        assertEquals("[^\\n\\r\\u2028\\u2029]", PortablePattern.compile(".").javaPattern());
    }

    @Test
    void translatesTheDollarToTheEndOfTheText() {
        assertEquals("abc\\z", PortablePattern.compile("abc$").javaPattern());
    }

    @Test
    void translatesTheWhiteSpacesToTheEcmaScriptClass() {
        assertEquals("[" + WHITE_SPACE + "]", PortablePattern.compile("\\s").javaPattern());
        assertEquals("[^" + WHITE_SPACE + "]", PortablePattern.compile("\\S").javaPattern());
    }

    @Test
    void translatesTheVerticalTabToItsCode() {
        assertEquals("\\x0B", PortablePattern.compile("\\v").javaPattern());
    }

    @Test
    void translatesTheWordBoundariesToAsciiLookarounds() {
        assertEquals("(?:(?<=" + WORD + ")(?!" + WORD + ")|(?<!" + WORD + ")(?=" + WORD + "))",
            PortablePattern.compile("\\b").javaPattern());
        assertEquals("(?:(?<=" + WORD + ")(?=" + WORD + ")|(?<!" + WORD + ")(?!" + WORD + "))",
            PortablePattern.compile("\\B").javaPattern());
    }

    @Test
    void keepsTheSourceAsWritten() {
        assertEquals("^\\d+$", PortablePattern.compile("^\\d+$").source());
    }

    @Test
    void compilingTheSameSourceGivesAnEqualObject() {
        PortablePattern first = PortablePattern.compile("[a-z]+");
        PortablePattern second = PortablePattern.compile("[a-z]+");

        assertEquals(first, second);
        assertEquals(first.hashCode(), second.hashCode());
        assertFalse(first.equals(PortablePattern.compile("[a-y]+")));
    }

    @Test
    void findIsSafeFromSeveralThreads() throws Exception {
        PortablePattern pattern = PortablePattern.compile("^[a-z]+\\d$");
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<Boolean>> results = new ArrayList<>();
            for (int i = 0; i < 64; i++) {
                String text = i % 2 == 0 ? "abc" + (i % 10) : "ABC" + (i % 10);
                boolean expected = i % 2 == 0;
                results.add(pool.submit(() -> {
                    for (int n = 0; n < 1_000; n++) {
                        if (pattern.find(text) != expected) {
                            return false;
                        }
                    }
                    return true;
                }));
            }
            for (Future<Boolean> result : results) {
                assertTrue(result.get(30, TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void aMatchThatExhaustsTheStackRaisesASerdeException() throws InterruptedException {
        PortablePattern pattern = PortablePattern.compile("^(?:a|b)*$");
        String text = "ab".repeat(50_000);
        AtomicReference<Throwable> thrown = new AtomicReference<>();
        Thread thread = new Thread(null, () -> {
            try {
                pattern.find(text);
            } catch (Throwable t) {
                thrown.set(t);
            }
        }, "small-stack", 256 * 1024);
        thread.start();
        thread.join();

        Throwable error = thrown.get();
        assertNotNull(error, "the match was expected to exhaust a stack of 256 KiB");
        assertInstanceOf(SerdeException.class, error);
        assertTrue(error.getMessage().contains("^(?:a|b)*$"), error.getMessage());
        assertTrue(error.getMessage().contains("100000"), error.getMessage());
    }

    @Test
    void aMatchNeverStartsInsideASurrogatePair() {
        // Hand-written verdicts, not in the generated corpus: the V8 of Node.js deviates from
        // ECMA-262 here like java.util.regex does, and reports a match between the two halves of
        // the emoji of "a😀c". In the Unicode mode of ECMA-262 that text has the positions 0, 1, 3
        // and 4 only, each a word boundary, so \B is not found.
        assertFalse(PortablePattern.compile("\\B").find("a\uD83D\uDE00c"));
        assertTrue(PortablePattern.compile("\\B").find("a\uD83D\uDE00\uD83D\uDE00c"));
        assertTrue(PortablePattern.compile("\\b").find("\uD83D\uDE00a"));
    }

    @Test
    void aPatternTooDeeplyNestedIsRefusedAsInvalid() throws InterruptedException {
        String pattern = "(".repeat(20_000) + "a" + ")".repeat(20_000);
        AtomicReference<Throwable> thrown = new AtomicReference<>();
        Thread thread = new Thread(null, () -> {
            try {
                PortablePattern.compile(pattern);
            } catch (Throwable t) {
                thrown.set(t);
            }
        }, "small-stack", 256 * 1024);
        thread.start();
        thread.join();

        PortablePattern.RefusedException error = assertInstanceOf(
            PortablePattern.RefusedException.class, thrown.get());
        assertEquals("invalid pattern", error.construct());
        assertEquals(0, error.position());
    }

    @Test
    void aClassMatchesALongText() {
        assertTrue(PortablePattern.compile("^[ab]*$").find("ab".repeat(500_000)));
    }

    private static List<String[]> readTsv(String name, int fields) {
        List<String[]> rows = new ArrayList<>();
        try (InputStream in = PortablePatternTest.class.getResourceAsStream(name)) {
            assertNotNull(in, name);
            BufferedReader reader = new BufferedReader(
                new InputStreamReader(in, StandardCharsets.UTF_8));
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("#")) {
                    continue;
                }
                String[] row = line.split("\t", -1);
                assertEquals(fields, row.length, line);
                rows.add(row);
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return rows;
    }

    /** Decodes the escapes of the corpus texts: \t, \n, \r, \\ and \\uXXXX. */
    private static String decode(String text) {
        StringBuilder result = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c != '\\') {
                result.append(c);
                continue;
            }
            char next = text.charAt(++i);
            switch (next) {
                case 't' -> result.append('\t');
                case 'n' -> result.append('\n');
                case 'r' -> result.append('\r');
                case '\\' -> result.append('\\');
                case 'u' -> {
                    result.append((char)Integer.parseInt(text.substring(i + 1, i + 5), 16));
                    i += 4;
                }
                default -> throw new IllegalArgumentException("invalid escape in " + text);
            }
        }
        return result.toString();
    }
}
