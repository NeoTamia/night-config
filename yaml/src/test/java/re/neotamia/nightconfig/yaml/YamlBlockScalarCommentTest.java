package re.neotamia.nightconfig.yaml;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentPosition;
import re.neotamia.nightconfig.core.CommentTarget;
import re.neotamia.nightconfig.core.CommentedConfig;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * A block scalar, "|" or "&gt;", ends where a less indented line starts. SnakeYAML Engine gives the
 * comment lines below it to the scalar as end of line comments, but they are on lines of their
 * own: they belong to what follows, the next key, the next item or the end of the section. The
 * writer has no line of its own for the end of line comment of a value it writes as a block
 * scalar: it goes above the key. The first write is the fixed point (FR-013).
 *
 * @author NeoTamia
 */
public class YamlBlockScalarCommentTest {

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
    public void testACommentBelowALiteralBlockIsTheCommentOfTheNextKey() {
        String text = "messages:\n  welcome: |\n    Hello\n  # shown on quit\n  quit: bye\n";
        CommentedConfig config = read(text);

        assertEquals("shown on quit", config.getComment("messages.quit"));
        CommentedConfig messages = config.get("messages");
        assertNull(messages.getCommentLayout()
                .getComment("welcome", CommentTarget.VALUE, CommentPosition.INLINE));
        String written = write(config);
        assertEquals(text, written);
        assertStable(written);
    }

    @Test
    public void testACommentBelowAFoldedBlockIsTheCommentOfTheNextKey() {
        CommentedConfig config = read(
                "messages:\n  welcome: >\n    Hello\n  # shown on quit\n  quit: bye\n");

        assertEquals("shown on quit", config.getComment("messages.quit"));
        String written = write(config);
        assertEquals("messages:\n  welcome: |\n    Hello\n  # shown on quit\n  quit: bye\n",
                written);
        assertStable(written);
    }

    @Test
    public void testACommentBelowTheLastBlockOfASectionIsItsFooter() {
        String text = "s:\n  a: |\n    x\n  # end of s\nb: 1\n";
        CommentedConfig config = read(text);

        CommentedConfig section = config.get("s");
        assertEquals("end of s", section.getCommentLayout().getFooterComment());
        String written = write(config);
        assertEquals(text, written);
        assertStable(written);
    }

    @Test
    public void testTheEndOfLineCommentOfAValueWrittenAsABlockGoesAboveItsKey() {
        CommentedConfig config = read("s:\n  a: \"l1\\nl2\" # c\n  # d\n  b: 1\n");

        String written = write(config);

        assertEquals("s:\n  # c\n  a: |-\n    l1\n    l2\n  # d\n  b: 1\n", written);
        assertStable(written);
    }

    @Test
    public void testACommentBelowABlockItemIsTheCommentOfTheNextItem() {
        CommentedConfig config = read("l:\n  - |\n    x\n  # c\n  - y\n");

        String written = write(config);

        assertEquals("l:\n  - |\n    x\n  - # c\n    y\n", written);
        assertStable(written);
    }

    @Test
    public void testTheEndOfLineCommentOfAnItemWrittenAsABlockGoesAboveIt() {
        CommentedConfig config = read("l:\n  - \"l1\\nl2\" # c\n  - y\n");

        String written = write(config);

        assertEquals(List.of("l1\nl2", "y"), read(written).get("l"));
        assertEquals(1, written.split("# c", -1).length - 1, written);
        assertStable(written);
    }

    /**
     * The engine reads a blank line below a block scalar as the end of the block, not as a blank
     * line of the document: the writer does not write it, so that the first write is already the
     * fixed point.
     */
    @Test
    public void testNoBlankLineIsWrittenBelowABlockScalar() {
        String written = write(read("a: \"l1\\nl2\"\n\nb: 1\n"));

        assertEquals("a: |-\n  l1\n  l2\nb: 1\n", written);
        assertStable(written);
    }

    @Test
    public void testNoBlankLineIsWrittenBetweenAnItemThatEndsWithABlockScalarAndTheNextItem() {
        CommentedConfig config = read("l:\n  - a: \"l1\\nl2\"\n\n  - b: 1\n");

        CommentedConfig second = config.<List<CommentedConfig>>get("l").get(1);
        assertEquals(1, second.getCommentLayout().getBlankLinesBefore("b"));
        String written = write(config);
        assertEquals("l:\n  - a: |-\n      l1\n      l2\n  - b: 1\n", written);
        assertStable(written);
    }

    @Test
    public void testNoBlankLineIsWrittenBetweenABlockScalarAndAFooter() {
        String written = write(read("s:\n  a: \"l1\\nl2\"\n\n  # end of s\nb: 1\n\n# eof\n"));

        assertEquals("s:\n  a: |-\n    l1\n    l2\n  # end of s\nb: 1\n\n# eof\n", written);
        assertStable(written);
    }

    /**
     * The emitter writes a string on several lines between double quotes when a line of it ends
     * with a space or it holds a tab: it is written as such, and its comments stay where they are,
     * as those of a plain value: the end of the line of the key above the value, the end of the
     * line of the value on its line. The blank line below it is kept.
     */
    @Test
    public void testAStringWithATrailingSpaceKeepsItsEndOfLineComment() {
        String written = write(read("a: | # c\n  x \n  y\n"));

        assertEquals("a: # c\n  \"x \\ny\\n\"\n", written);
        assertStable(written);
    }

    @Test
    public void testAStringWithATabKeepsItsEndOfLineComment() {
        String written = write(read("a: \"x\\t\\ny\" # c\nb: \"x\\ny\\t\" # d\n"));

        assertEquals("a: \"x\\t\\ny\" # c\nb: \"x\\ny\\t\" # d\n", written);
        assertStable(written);
    }

    @Test
    public void testAnItemWithATrailingSpaceKeepsItsEndOfLineComment() {
        String text = "l:\n  - \"x \\ny\" # c\n  - \"x\\t\\ny\" # d\n";

        String written = write(read(text));

        assertEquals(text, written);
        assertStable(written);
    }

    @Test
    public void testTheBlankLineBelowAQuotedStringOnSeveralLinesIsKept() {
        String text = "a: \"x \\ny\"\n\nb: 1\n";

        String written = write(read(text));

        assertEquals(text, written);
        assertStable(written);
    }

    /**
     * Both end of line comments of a string the emitter writes between double quotes: the value
     * goes below the key, as a plain value with both comments does.
     */
    @Test
    public void testAQuotedStringWithBothEndOfLineCommentsIsStable() {
        String written = write(read("k: # c1\n  \"a\n\n  b \" # c2\nz: 1\n"));

        assertEquals("k: # c1\n  \"a\\nb \" # c2\nz: 1\n", written);
        assertStable(written);
    }

    @Test
    public void testAStringOnSeveralLinesWithOtherCharactersIsStable() {
        String text = "a: |- # c\n  \u00e9t\u00e9\n  \u00fc\nb: \"x\\ay\\nz\" # d\n";

        String written = write(read(text));

        assertEquals(text, written);
        assertStable(written);
    }

    /**
     * The writer tells a block from double quotes by the rule of the analysis of the emitter: it
     * agrees with the emitter of the engine on any text, with and without unicode.
     */
    @Test
    public void testTheWriterAndTheEmitterAgreeOnTheBlocks() {
        String[] texts = {"a\nb", "a\nb\n", "a \nb", "a\nb ", "a\tb\nc", "a\r\nb", " a\nb",
                "a\n b", "\u00e9\nb", "\u0085\nb", "\uD83D\uDE00\nb", "\u0007\nb", "\uFEFF\nb",
                "\u2028\nb", "a\n\n", "---\nb", "# a\nb", "a\n\tb", "\uD800\nb"};
        for (boolean unicode : new boolean[] {true, false}) {
            org.snakeyaml.engine.v2.api.DumpSettings settings =
                    org.snakeyaml.engine.v2.api.DumpSettings.builder()
                            .setDefaultFlowStyle(YamlFormat.DUMP_SETTINGS.getDefaultFlowStyle())
                            .setIndent(2)
                            .setIndicatorIndent(2)
                            .setIndentWithIndicator(true)
                            .setDumpComments(true)
                            .setUseUnicodeEncoding(unicode)
                            .build();
            for (String text : texts) {
                CommentedConfig config = CommentedConfig.inMemory();
                config.set("a", text);
                config.setComment("a", "c");
                StringWriter out = new StringWriter();
                new YamlWriter(settings).write(config, out);
                StringBuilder dumped = new StringBuilder();
                new org.snakeyaml.engine.v2.api.Dump(settings).dumpNode(
                        new org.snakeyaml.engine.v2.nodes.ScalarNode(
                                org.snakeyaml.engine.v2.nodes.Tag.STR, text,
                                org.snakeyaml.engine.v2.common.ScalarStyle.LITERAL),
                        new org.snakeyaml.engine.v2.api.StreamDataWriter() {
                            @Override
                            public void write(String str) {
                                dumped.append(str);
                            }

                            @Override
                            public void write(String str, int off, int len) {
                                dumped.append(str, off, off + len);
                            }
                        });
                String written = out.toString();
                String value = written.substring(written.indexOf("a: ") + 3);
                assertEquals(dumped.toString().replaceFirst("^--- ", "").startsWith("|"),
                        value.startsWith("|"), text + " / unicode " + unicode + ": " + written
                                + " / " + dumped);
            }
        }
    }

    @Test
    public void testABlockWhoseFirstLineIsIndentedStaysABlock() {
        String text = "a: |2-\n    x\n  y\n# c\nb: 1\n";

        String written = write(read(text));

        assertEquals(text, written);
        assertStable(written);
    }

    @Test
    public void testABlockThatKeepsItsLastLinesIsNotLengthened() {
        CommentedConfig config = read("a: \"x\\n\\n\"\n\n\nb: 1\n\n# eof\n");

        String written = write(config);

        assertEquals("x\n\n", read(written).get("a"));
        assertStable(written);
    }

    @Test
    public void testACommentBelowTheLastBlockOfTheDocumentClosesTheSectionOfItsColumn() {
        String text = "s:\n  a: |\n    text\n  # end of s\n";
        CommentedConfig config = read(text);

        CommentedConfig section = config.get("s");
        assertEquals("end of s", section.getCommentLayout().getFooterComment());
        assertNull(config.getCommentLayout().getFooterComment());
        String written = write(config);
        assertEquals(text, written);
        assertStable(written);
    }

    @Test
    public void testACommentBelowTheLastBlockOfTheDocumentIsTheFooterOfTheRoot() {
        String text = "a: |\n  text\n# end of file\n";
        CommentedConfig config = read(text);

        assertEquals("end of file", config.getCommentLayout().getFooterComment());
        String written = write(config);
        assertEquals(text, written);
        assertStable(written);
    }

    @Test
    public void testTheCommentOnTheLineOfABlockIndicatorStaysOnThatLine() {
        CommentedConfig config = read("a: > # on its line\n  folded\n  text\n# below\nb: 1\n");

        // the engine gives the comment of the line of the indicator to the key
        assertEquals("on its line", config.getCommentLayout()
                .getComment("a", CommentTarget.KEY, CommentPosition.INLINE));
        assertEquals("below", config.getComment("b"));
        String written = write(config);
        assertEquals("a: | # on its line\n  folded text\n# below\nb: 1\n", written);
        assertStable(written);
    }

    /**
     * The lines below the last block of a section go to the section and to the sections around it
     * by their column, the footer of the section first.
     */
    @Test
    public void testTheLinesBelowTheLastBlockOfASectionCloseTheSectionsByTheirColumn() {
        CommentedConfig config = read("s:\n  a: >\n    text\n  # end of s\n# end of file\n");

        CommentedConfig section = config.get("s");
        assertEquals("end of s", section.getCommentLayout().getFooterComment());
        assertEquals("end of file", config.getCommentLayout().getFooterComment());
        String written = write(config);
        assertEquals("s:\n  a: |\n    text\n  # end of s\n# end of file\n", written);
        assertStable(written);
    }
}
