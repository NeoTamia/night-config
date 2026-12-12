package re.neotamia.nightconfig.yaml;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentedConfig;

import java.io.StringReader;
import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * After a plain scalar, SnakeYAML Engine reads the next line to tell whether the scalar goes on:
 * above a key whose first word is followed by a space, "max players: 2", it takes the blank lines
 * as line breaks of the scalar and reports none of them. The parser counts them from the lines
 * between the scalar and the key, so that the blank lines the writer writes are read back and the
 * first write is the fixed point (FR-013).
 *
 * @author NeoTamia
 */
public class YamlBlankLineAfterAPlainScalarTest {

    private static CommentedConfig read(String text) {
        return new YamlParser().parse(new StringReader(text));
    }

    private static String write(CommentedConfig config) {
        StringWriter out = new StringWriter();
        new YamlWriter().write(config, out);
        return out.toString();
    }

    private static void assertStable(String written) {
        assertEquals(written, write(read(written)), "a second write changes the file");
    }

    @Test
    public void testTheBlankLineBeforeAKeyWithASpaceIsRead() {
        CommentedConfig config = read("x: word\n\nmax players: 2\n");

        assertEquals(1, config.getCommentLayout().getBlankLinesBefore("max players"));
    }

    @Test
    public void testTheBlankLineBeforeAKeyWithASpaceIsKept() {
        String written = write(read("x: \"word\"\n\nmax players: 2\n"));

        assertEquals("x: word\n\nmax players: 2\n", written);
        assertStable(written);
    }

    @Test
    public void testTheBlankLinesBeforeAKeyWithASpaceInASectionAreKept() {
        String text = "s:\n  x: 1\n\n\n  max players: 2\n  y: true\n\n  two words: word\n";

        String written = write(read(text));

        assertEquals(text, written);
        assertStable(written);
    }

    @Test
    public void testTheBlankLineBeforeAKeyWithASpaceInAnItemIsKept() {
        String text = "l:\n  - k: word\n\n    max players: 2\n";

        String written = write(read(text));

        assertEquals(text, written);
        assertStable(written);
    }

    @Test
    public void testTheBlankLineBeforeAKeyWithASpaceAfterAListIsKept() {
        String text = "l:\n  - word\n\nmax players: 2\n";

        String written = write(read(text));

        assertEquals(text, written);
        assertStable(written);
    }

    @Test
    public void testTheBlankLineBeforeAKeyWithASpaceIsKeptWithCrlf() {
        CommentedConfig config = read("x: word\r\n\r\nmax players: 2\r\n");

        assertEquals(1, config.getCommentLayout().getBlankLinesBefore("max players"));
    }

    /**
     * The engine reports the blank lines around a comment: they are read as above any other key,
     * and not counted twice.
     */
    @Test
    public void testTheBlankLinesAroundACommentAreCountedOnce() {
        String text = "x: word\n\n# c\n\nmax players: 2\n";

        String written = write(read(text));

        assertEquals(write(read(text.replace("max players", "maxplayers")))
                .replace("maxplayers", "max players"), written);
        assertStable(written);
    }

    /** An alias stands for a node written elsewhere: the lines are counted from the alias. */
    @Test
    public void testTheBlankLineAfterAnAliasIsCountedOnce() {
        CommentedConfig config = read("x: &a word\ny: *a\n\nmax players: 2\n");

        assertEquals(1, config.getCommentLayout().getBlankLinesBefore("max players"));
    }

    /**
     * A line between the scalar and the key that holds an indicator, "-" or "?", a tag or an
     * anchor, is not a blank line: no blank line is read, as origin/dev wrote none.
     */
    @Test
    public void testADashAloneOnItsLineIsNotABlankLine() {
        String written = write(read("servers:\n  -\n    name: a\n    port: 1\n  -\n    name: b\n"));

        assertEquals("servers:\n  - name: a\n    port: 1\n  - name: b\n", written);
        assertStable(written);
    }

    @Test
    public void testAQuestionMarkAloneOnItsLineIsNotABlankLine() {
        String written = write(read("a: word\n?\n  c d\n: 1\n"));

        assertEquals("a: word\nc d: 1\n", written);
        assertStable(written);
    }

    @Test
    public void testATagOrAnAnchorAloneOnItsLineIsNotABlankLine() {
        assertEquals("l:\n  - name: a\n    port: 1\n  - name: b\n",
                write(read("l:\n  - name: a\n    port: 1\n  - !!map\n    name: b\n")));
        assertEquals("l:\n  - name: a\n    port: 1\n  - name: b\n",
                write(read("l:\n  - name: a\n    port: 1\n  - &b\n    name: b\n")));
    }

    @Test
    public void testADashAloneOnItsLineIsNotABlankLineWithCrlfOrCr() {
        String text = "servers:\n  -\n    name: a\n    port: 1\n  -\n    name: b\n";

        for (String lineBreak : new String[] {"\r\n", "\r"}) {
            assertEquals("servers:\n  - name: a\n    port: 1\n  - name: b\n",
                    write(read(text.replace("\n", lineBreak))), lineBreak);
        }
    }

    @Test
    public void testASwallowedBlankLineIsReadWithCr() {
        CommentedConfig config = read("x: word\r\rmax players: 2\r");

        assertEquals(1, config.getCommentLayout().getBlankLinesBefore("max players"));
    }

    @Test
    public void testALineOfSpacesIsABlankLine() {
        CommentedConfig config = read("x: word\n   \nmax players: 2\n");

        assertEquals(1, config.getCommentLayout().getBlankLinesBefore("max players"));
    }
}
