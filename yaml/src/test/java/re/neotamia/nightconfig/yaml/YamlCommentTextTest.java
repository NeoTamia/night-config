package re.neotamia.nightconfig.yaml;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentPosition;
import re.neotamia.nightconfig.core.CommentTarget;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The text of a comment line: the space that may follow the marker and the spaces at the end of the
 * line are dropped, and a blank line inside a block is not a line of the comment, while the blank
 * lines between a comment and its key stay before them (data-model § 5).
 *
 * @author NeoTamia
 */
public class YamlCommentTextTest {

    private static CommentedConfig read(String text) {
        return new YamlParser().parse(new StringReader(text));
    }

    private static String write(CommentedConfig config) {
        StringWriter out = new StringWriter();
        new YamlWriter().write(config, out);
        return out.toString();
    }

    @Test
    public void testTheSpacesAtTheEndOfACommentAreDropped() {
        CommentedConfig config = read("a: 1\n# x   \nb: 2\n");

        assertEquals("x", config.getComment("b"));
        assertEquals("a: 1\n# x\nb: 2\n", write(config));
    }

    @Test
    public void testTheTabsAtTheEndOfACommentAreDroppedAndTheOthersKept() {
        CommentedConfig config = read("a: 1 # x\t \t\n# one\ttwo\t\nb: 2\n");

        assertEquals("x", config.getCommentLayout()
                .getComment("a", CommentTarget.VALUE, CommentPosition.INLINE));
        assertEquals("one\ttwo", config.getComment("b"));
        String written = write(config);
        assertEquals("a: 1 # x\n# one\ttwo\nb: 2\n", written);
        assertEquals(written, write(read(written)));
    }

    @Test
    public void testAnEndOfLineCommentWithoutTextIsDropped() {
        CommentedConfig config = read("a: 1 #\nb: 2 #   \n");

        assertEquals("a: 1\nb: 2\n", write(config));
    }

    @Test
    public void testAnEmptyCommentSetByCodeWritesNoLine() {
        CommentedConfig config = CommentedConfig.inMemory();
        config.set("a", 1);
        config.set("l", List.of(1));
        config.setComment("a", "");
        config.setComment("l", "");

        assertEquals("a: 1\nl:\n  - 1\n", write(config));
    }

    @Test
    public void testAByteOrderMarkIsNoTextOfTheFirstLine() {
        CommentedConfig config = read("\uFEFF# header\n\na: 1\n");

        assertEquals("header", config.getHeaderComment());
        assertEquals("# header\n\na: 1\n", write(config));
    }

    @Test
    public void testABlankLineInsideABlockIsNotALineOfTheComment() {
        CommentedConfig config = read("a: 1\n\n# one\n\n# two\nb: 2\n");

        // the two lines are one comment, the blank line between them is not part of its text
        assertEquals("one\ntwo", config.getComment("b"));
        String written = write(config);
        assertEquals(1, count(written, "# one"));
        assertEquals(1, count(written, "# two"));
        assertEquals(written, write(read(written)));
    }

    @Test
    public void testTheLinesOfASectionFooterAreFoldedInOneBlock() {
        String text = "a:\n  b: 1\n  # one\n  # two\n";
        CommentedConfig config = read(text);
        CommentedConfig section = config.get("a");

        assertEquals("one\ntwo", section.getCommentLayout().getFooterComment());
        assertEquals(text, write(config));
    }

    @Test
    public void testABlankLineBetweenTheItemsOfASequenceIsNoCommentLine() {
        String text = "a:\n- 1\n\n# one\n- 2\n";

        CommentedConfig config = read(text);
        String written = write(config);

        // the comment belongs to the item below it, not to the blank line that precedes it
        assertEquals(1, count(written, "# one"));
        assertEquals(written, write(read(written)));
    }

    @Test
    public void testABlankLineBetweenTwoItemsCarriesNoComment() {
        String text = "a:\n- 1\n\n- 2\n";

        CommentedConfig config = read(text);

        assertEquals(List.of(1, 2), config.get("a"));
        assertEquals("a:\n  - 1\n  - 2\n", write(config));
    }

    @Test
    public void testABlankLineBetweenAKeyAndItsFirstItemCarriesNoComment() {
        CommentedConfig config = read("a:\n\n  - 1\n");

        assertEquals(List.of(1), config.get("a"));
        assertNull(config.getCommentLayout().getListComments("a"));
        assertEquals("a:\n  - 1\n", write(config));
    }

    @Test
    public void testABlockOfBlankLinesIsNoCommentAtAll() {
        CommentedConfig config = read("a: 1\n\n\nb: 2\n");

        assertNull(config.getComment("b"));
        assertEquals(2, config.getCommentLayout().getBlankLinesBefore("b"));
        assertEquals("a: 1\n\n\nb: 2\n", write(config));
    }

    @Test
    public void testAScalarDocumentIsAnEmptyConfiguration() {        // the root of a YAML document may be a scalar: it has no entry, so it is no configuration
        CommentedConfig config = read("hello\n");

        assertEquals(0, config.size());
        // and it is written like any empty configuration
        assertEquals(write(CommentedConfig.inMemory()), write(config));
    }

    @Test
    public void testAnEmptyFlowMappingIsAnEmptySection() {
        CommentedConfig config = read("a: {}\nb: 1\n");

        assertNull(config.get("a.b"));
        assertEquals(0, ((Config) config.get("a")).size());
        // an empty section is written as an empty flow mapping
        assertEquals("a: {}\nb: 1\n", write(config));
        assertEquals(write(config), write(read(write(config))));
    }

    /**
     * An empty collection is written "{}" or "[]" on the line of its key, in a section, in a list,
     * or under a key that is not a simple key, and the comments of its line go above it.
     */
    @Test
    public void testAnEmptyCollectionIsWrittenOnTheLineOfItsKey() {
        String[][] cases = {
                {"s:\n  a: {} # x\n  b: [] # y\n  # foot\nz: 1\n",
                        "s:\n  # x\n  a: {}\n  # y\n  b: []\n  # foot\nz: 1\n"},
                {"l:\n  - {} # c\n  - [] # d\n  - x\n", "# c\n# d\nl:\n  - {}\n  - []\n  - x\n"},
                {"m:\n  \"\": [] # c\n  k: 1\n", "m:\n  # c\n  ? ''\n  : []\n  k: 1\n"},
                {"l:\n  - - {}\n    - []\n", "l:\n  -   - {}\n      - []\n"},
        };
        for (String[] c : cases) {
            String written = write(read(c[0]));

            assertEquals(c[1], written, c[0]);
            assertEquals(written, write(read(written)), c[0]);
        }
    }

    @Test
    public void testACarriageReturnInACommentSetByCodeSeparatesTwoLines() {
        CommentedConfig config = CommentedConfig.inMemory();
        config.set("a", 1);
        config.set("b", 2);
        config.setComment("a", "one\rtwo\r\nthree");
        config.getCommentLayout().setFooterComment("end\rof file");

        String written = write(config);

        // no raw carriage return in the file: each one ends a line of the comment
        assertEquals("# one\n# two\n# three\na: 1\nb: 2\n# end\n# of file\n", written);
        assertEquals(written, write(read(written)));
    }

    private static int count(String text, String line) {
        int count = 0;
        int index = text.indexOf(line);
        while (index >= 0) {
            count++;
            index = text.indexOf(line, index + line.length());
        }
        return count;
    }
}
