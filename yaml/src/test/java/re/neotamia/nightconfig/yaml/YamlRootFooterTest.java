package re.neotamia.nightconfig.yaml;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentedConfig;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The footer of the root is the end of the document, from the last entry to the end of the file. A
 * blank line inside it separates two blocks of comments: the text of the footer keeps an empty line
 * for it, which is written as a bare marker (data-model § 4 and § 5).
 *
 * @author NeoTamia
 */
public class YamlRootFooterTest {

    private static CommentedConfig read(String text) {
        return new YamlParser().parse(new StringReader(text));
    }

    private static String write(CommentedConfig config) {
        StringWriter out = new StringWriter();
        new YamlWriter().write(config, out);
        return out.toString();
    }

    @Test
    public void testABlankLineInsideTheFooterOfTheRootIsKept() {
        CommentedConfig config = read("a: 1\n\n# eof 1\n\n# eof 2\n");

        assertEquals("eof 1\n\neof 2", config.getCommentLayout().getFooterComment());
        assertEquals(1, config.getCommentLayout().getBlankLinesBeforeFooter());

        String written = write(config);
        assertEquals("a: 1\n\n# eof 1\n#\n# eof 2\n", written);
        assertEquals(written, write(read(written)));
    }

    @Test
    public void testABlankLineInsideTheFooterOfACommentOnlyDocumentIsKept() {
        CommentedConfig config = read("# header\n\n# eof 1\n\n# eof 2\n");

        assertEquals("header", config.getHeaderComment());
        assertEquals("eof 1\n\neof 2", config.getCommentLayout().getFooterComment());

        String written = write(config);
        assertEquals("# header\n\n# eof 1\n#\n# eof 2\n", written);
        assertEquals(written, write(read(written)));
    }

    @Test
    public void testTheLeadingBlankLinesOfTheFooterAreCounted() {
        CommentedConfig config = read("a: 1\n\n\n# eof\n");

        assertEquals("eof", config.getCommentLayout().getFooterComment());
        assertEquals(2, config.getCommentLayout().getBlankLinesBeforeFooter());
        assertEquals("a: 1\n\n\n# eof\n", write(config));
    }

    @Test
    public void testADocumentWithoutFooterHasNone() {
        assertNull(read("a: 1\n").getCommentLayout().getFooterComment());
    }

    @Test
    public void testAFooterDeeperThanEveryKeyClosesTheSectionItIsIn() {
        // the indentation of the line is that of no key: no open section claims it, so it closes the
        // one the line is in, here the root
        CommentedConfig config = read("a:\n  b: 1\n    # deeper\n");
        CommentedConfig section = config.get("a");

        assertEquals("deeper", config.getCommentLayout().getFooterComment());
        assertNull(section.getCommentLayout().getFooterComment());

        String written = write(config);
        assertEquals("a:\n  b: 1\n# deeper\n", written);
        assertEquals(written, write(read(written)));
    }

    /**
     * A footer made only of bare markers is dropped, like such a header: its blank lines go with
     * it, and the first write is the fixed point.
     */
    @Test
    public void testAFooterMadeOnlyOfBareMarkersIsDroppedWithItsBlankLines() {
        assertEquals("k: 5\n", write(read("k: 5\n\n#\n")));
        assertEquals("s:\n  a: 1\nb: 1\n", write(read("s:\n  a: 1\n\n  #\nb: 1\n")));
    }

    /** A footer set by code that holds only spaces is dropped too, with its blank lines. */
    @Test
    public void testAFooterOfSpacesSetByCodeIsDroppedWithItsBlankLines() {
        CommentedConfig config = CommentedConfig.inMemory();
        config.set("s.a", 1);
        config.set("b", 1);
        config.getCommentLayout().setFooterComment("  ");
        config.getCommentLayout().setBlankLinesBeforeFooter(2);
        CommentedConfig section = config.get("s");
        section.getCommentLayout().setFooterComment(" \t ");
        section.getCommentLayout().setBlankLinesBeforeFooter(1);

        assertEquals("s:\n  a: 1\nb: 1\n", write(config));
    }

    /**
     * An empty line at the top of the footer of a section is a line of its text, as in TOML and as
     * at the top of any other comment: it is written as a bare marker and read back.
     */
    @Test
    public void testABareMarkerAtTheTopOfTheFooterOfASectionIsKept() {
        String text = "s:\n  a: 1\n  #\n  # x\nb: 1\n";

        assertEquals(text, write(read(text)));
    }

    /**
     * The keys of a section start at its column, the "?" of a key that is not a simple key
     * included: a comment line at that column below the section is its footer, whatever its first
     * key.
     */
    @Test
    public void testTheFooterOfASectionWhoseFirstKeyIsNotSimpleStaysItsFooter() {
        for (String text : new String[] {"k:\n  ? ''\n  : str\n  # c0\n",
                "k:\n  ? ''\n  : str\n  a: 1\n  # c0\nz: 1\n"}) {
            CommentedConfig config = read(text);

            CommentedConfig section = config.get("k");
            assertEquals("c0", section.getCommentLayout().getFooterComment(), text);
            assertNull(config.getCommentLayout().getFooterComment(), text);
            assertEquals(text, write(config));
        }
    }

    /**
     * A section with a tag or an anchor starts at it, not at its keys: the comment line below the
     * section, at the column of its keys, is still its footer.
     */
    @Test
    public void testTheFooterOfASectionWithATagOrAnAnchorStaysItsFooter() {
        for (String value : new String[] {"!!map", "&x", "&x !!map"}) {
            for (String firstKey : new String[] {"k: 1", "? k\n  : 1", "?\n    k\n  : 1"}) {
                String text = "a: " + value + "\n  " + firstKey + "\n  # foot\nb: 2\n";
                CommentedConfig config = read(text);

                CommentedConfig section = config.get("a");
                assertEquals("foot", section.getCommentLayout().getFooterComment(), text);
                assertNull(config.getComment("b"), text);
                String written = write(config);
                assertEquals("a:\n  k: 1\n  # foot\nb: 2\n", written, text);
                assertEquals(written, write(read(written)), text);
            }
        }
    }

    /** An item with an anchor reads its comments as the same item without it. */
    @Test
    public void testAnItemWithAnAnchorReadsItsCommentsAsWithoutIt() {
        for (String firstKey : new String[] {"k: 1", "? k\n    : 1"}) {
            String plain = "l:\n  - " + firstKey + "\n    # foot\n  - 2\n";
            String anchored = "l:\n  - &x\n    " + firstKey + "\n    # foot\n  - 2\n";

            assertEquals(write(read(plain)), write(read(anchored)), anchored);
        }
    }

    /**
     * The column of the "?" of the first key of a section is found in the text, wherever the
     * engine refills the window of its marks: one comment line of every length around the size of
     * that window comes before the section.
     */
    @Test
    public void testTheColumnOfTheQuestionMarkDoesNotDependOnTheWindowOfTheEngine() {
        for (int length = 1000; length <= 1040; length++) {
            String text = "# " + "x".repeat(length)
                    + "\nz: 0\na: &x\n  ? k\n  : 1\n  # foot\nb: 2\n";
            CommentedConfig config = read(text);

            CommentedConfig section = config.get("a");
            assertEquals("foot", section.getCommentLayout().getFooterComment(), "length " + length);
        }
    }

    /**
     * A section on the line of the ": " of a key that is not simple, below a "?" alone on its line:
     * that "?" is the one of the key above, not of the first key of the section.
     */
    @Test
    public void testAQuestionMarkAboveTheValueOfAKeyIsNotTheOneOfItsFirstKey() {
        for (String text : new String[] {"?\n: k: 1\n  # f\nb: 2\n",
                "a:\n  ?\n  : k: 1\n    # f\n  b: 2\n"}) {
            CommentedConfig config = read(text);

            CommentedConfig parent = text.startsWith("a") ? config.get("a") : config;
            CommentedConfig section = parent.get(List.of(""));
            assertEquals("f", section.getCommentLayout().getFooterComment(), text);
            String written = write(config);
            assertEquals(written, write(read(written)), text);
        }
    }
}
