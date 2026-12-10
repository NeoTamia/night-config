package re.neotamia.nightconfig.yaml;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentedConfig;

import java.io.StringReader;
import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The comments of a list whose items are collections. A mapping item keeps its comments in its own
 * layout, which writes them back where they were: they are not collected once more above the item,
 * which would write them twice and give a longer file at every write. A comment that has no place
 * per item, as the one of a scalar inside a nested sequence, is folded above the item that holds it.
 *
 * @author NeoTamia
 */
public class YamlNestedListCommentTest {

    private static CommentedConfig read(String text) {
        return new YamlParser().parse(new StringReader(text));
    }

    private static String write(CommentedConfig config) {
        StringWriter out = new StringWriter();
        new YamlWriter().write(config, out);
        return out.toString();
    }

    /**
     * A comment line below the last key of a section inside an item, indented like the keys of that
     * section, is its footer, as anywhere else: the item that follows is less indented. The engine
     * gives the line to that item when it is a scalar.
     */
    @Test
    public void testTheFooterOfASectionInsideAnItemStaysItsFooter() {
        String text = "l:\n  - k:\n      a: 1\n      # end of k\n  - two\n";
        CommentedConfig config = read(text);

        CommentedConfig section = config.<java.util.List<CommentedConfig>>get("l").get(0).get("k");
        assertEquals("end of k", section.getCommentLayout().getFooterComment());
        String written = write(config);
        assertEquals(text, written);
        assertEquals(written, write(read(written)));
    }

    /**
     * The engine gives the comment lines below the last key of an item to the item that follows, at
     * any indentation: the footer of a section that is an item, and not the last one, is written
     * above the next item, where it is read back.
     */
    @Test
    public void testTheFooterOfAnItemFollowedByAnotherIsWrittenAboveTheNextItem() {
        CommentedConfig config = CommentedConfig.inMemory();
        CommentedConfig first = config.createSubConfig();
        first.set("k", 1);
        first.getCommentLayout().setFooterComment("end of first");
        CommentedConfig second = config.createSubConfig();
        second.set("k", 2);
        config.set("l", java.util.List.of(first, second));

        String written = write(config);

        assertEquals("l:\n  - k: 1\n  - # end of first\n    k: 2\n", written);
        assertEquals(written, write(read(written)));
    }

    /**
     * An empty collection is written "{}" or "[]": a comment line emitted before it breaks the
     * indentation, so the lines that wait for the next item go above the item after it.
     */
    @Test
    public void testTheLinesAboveAnEmptyItemWaitForTheNextItem() {
        CommentedConfig config = CommentedConfig.inMemory();
        CommentedConfig first = config.createSubConfig();
        first.set("k", 1);
        first.getCommentLayout().setFooterComment("end of first");
        CommentedConfig last = config.createSubConfig();
        last.set("k", 3);
        config.set("l", java.util.List.of(first, config.createSubConfig(), last));

        String written = write(config);

        assertEquals("l:\n  - k: 1\n  - {\n    }\n  - # end of first\n    k: 3\n", written);
        assertEquals(written, write(read(written)));
    }

    @Test
    public void testACommentInsideAMapOfANestedSequenceIsWrittenOnce() {
        String text = "a:\n  - - b: 1 # inline\n      c: 2\n";

        String written = write(read(text));

        assertEquals(1, count(written, "# inline"));
        assertEquals(written, write(read(written)));
    }

    @Test
    public void testTheCommentsInsideANestedMapStayBesideTheirKeys() {
        String text = "a:\n  - - b: 1\n      # above c\n      c: 2\n";

        CommentedConfig config = read(text);
        String written = write(config);

        assertEquals("a:\n  -   - b: 1\n        # above c\n        c: 2\n", written);
        assertEquals(1, count(written, "# above c"));
        assertEquals(written, write(read(written)));
    }

    @Test
    public void testTheCommentOfAScalarInANestedSequenceGoesAboveItsItem() {
        // the scalar has no line of its own for the comment: it goes above the item that holds it
        String text = "a:\n  - - 1 # one\n";

        String written = write(read(text));

        assertEquals("a:\n  - # one\n      - 1\n", written);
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
