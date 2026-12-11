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

    /**
     * The engine reads a comment line written after the "- " of a list whose first item is a
     * section as the comment of the first key of that section: the comment of such an item is
     * written there, so that the first write is the fixed point (FR-013).
     */
    @Test
    public void testTheCommentOfAListThatOpensASectionGoesAboveTheFirstKey() {
        String written = write(read("a:\n  - - {x: 1} # c\n"));

        assertEquals("a:\n  -   - # c\n        x: 1\n", written);
        assertEquals(written, write(read(written)));
    }

    @Test
    public void testTheCommentOfAListThatOpensASectionTwoLevelsDownGoesAboveTheFirstKey() {
        String written = write(read("a:\n  - - - {x: 1} # c\n"));

        assertEquals("a:\n  -   -   - # c\n            x: 1\n", written);
        assertEquals(written, write(read(written)));
    }

    @Test
    public void testTheCommentsOfBothLevelsOfANestedListAreKeptOnTheFirstWrite() {
        String text = "a:\n  - - {x: 1} # c\n    - y\n  - - - {z: 2, w: 3} # d\n  - - k: 1 # e\n"
                + "      # above m\n      m: 2\n";

        String written = write(read(text));

        for (String comment : new String[] {"# c", "# d", "# e", "# above m"}) {
            assertEquals(1, count(written, comment), comment);
        }
        assertEquals(written, write(read(written)));
    }

    @Test
    public void testTheCommentOfANestedListOfScalarsOrEmptyCollectionsIsStable() {
        String text = "a:\n  - - 1 # c\n  - - - 2 # d\n  - - {} # e\n    - k: 1\n"
                + "  - - [] # f\n    - - k: 1 # g\n";

        String written = write(read(text));

        for (String comment : new String[] {"# c", "# d", "# e", "# f", "# g"}) {
            assertEquals(1, count(written, comment), comment);
        }
        assertEquals(written, write(read(written)));
    }

    /** A comment set by code on such an item settles on the first write too. */
    @Test
    public void testACommentSetByCodeOnAListThatOpensASectionIsStable() {
        CommentedConfig config = CommentedConfig.inMemory();
        CommentedConfig section = config.createSubConfig();
        section.set("x", 1);
        java.util.List<Object> list = java.util.List.of(java.util.List.of(section), "y");
        config.set("a", list);
        re.neotamia.nightconfig.core.ListComments comments =
                config.getCommentLayout().getOrCreateListComments("a");
        comments.setAbove(0, "c");
        comments.setFingerprint(
                re.neotamia.nightconfig.core.UnmodifiableListComments.ListFingerprint.of(list));

        String written = write(config);

        assertEquals("a:\n  -   - # c\n        x: 1\n  - y\n", written);
        assertEquals(written, write(read(written)));
    }

    /**
     * A comment line below a list inside a list, at the column of the keys of a section of an item
     * before the last one, is not the footer of that section: it is closed. The first write is the
     * fixed point.
     */
    @Test
    public void testACommentBelowANestedListIsNotTheFooterOfAClosedSection() {
        String written = write(read("a:\n  - - k: 1\n    - v9\n  - - 24\n      # q11\n"));

        assertEquals(1, count(written, "# q11"));
        assertEquals(written, write(read(written)));
    }

    /**
     * The footer of a section in a list inside a list, followed by a scalar item, is written above
     * that item, after its "- ": it is read back as the footer of the section.
     */
    @Test
    public void testTheFooterOfASectionInANestedListIsStable() {
        CommentedConfig config = CommentedConfig.inMemory();
        CommentedConfig section = config.createSubConfig();
        section.set("k", 1);
        section.getCommentLayout().setFooterComment("f");
        config.set("a", java.util.List.of(java.util.List.of(section, "v9"), java.util.List.of(24)));

        String written = write(config);

        assertEquals("a:\n  -   - k: 1\n      - # f\n        v9\n  -   - 24\n", written);
        CommentedConfig read = read(written);
        CommentedConfig readSection = read.<java.util.List<java.util.List<CommentedConfig>>>get("a")
                .get(0).get(0);
        assertEquals("f", readSection.getCommentLayout().getFooterComment());
        assertEquals(written, write(read));
    }

    @Test
    public void testTheFooterOfASectionInANestedListStaysBelowIt() {
        String text = "a:\n  - # c\n    - x: 1\n      # foot\n    - 2\n";

        String written = write(read(text));

        assertEquals("a:\n  -   - # c\n        x: 1\n      - # foot\n        2\n", written);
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
