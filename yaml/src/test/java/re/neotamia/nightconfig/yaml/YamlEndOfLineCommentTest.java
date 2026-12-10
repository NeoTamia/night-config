package re.neotamia.nightconfig.yaml;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentLayout;
import re.neotamia.nightconfig.core.CommentPosition;
import re.neotamia.nightconfig.core.CommentTarget;
import re.neotamia.nightconfig.core.CommentedConfig;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * An end of line comment has one line. SnakeYAML Engine reads a comment line aligned with the end
 * of line comment above it as the continuation of that comment: its first line stays at the end of
 * the line, and the lines that continue it are folded into a block position, without losing their
 * text. The writer never writes two end of line comments one below the other, which the engine
 * would read back as one comment on two lines.
 *
 * @author NeoTamia
 */
public class YamlEndOfLineCommentTest {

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
    public void testTheContinuationOfTheCommentOfAScalarIsFoldedAfterTheValue() {
        CommentedConfig config = read("a: 1 # first\n     # aligned continuation\nb: 2\n");
        CommentLayout layout = config.getCommentLayout();

        assertEquals("first", layout.getComment("a", CommentTarget.VALUE, CommentPosition.INLINE));
        assertEquals("aligned continuation",
                layout.getComment("a", CommentTarget.VALUE, CommentPosition.AFTER));
        String written = write(config);
        assertEquals("a: 1 # first\n# aligned continuation\nb: 2\n", written);
        assertStable(written);
    }

    /**
     * The lines folded after a value come below the blank lines of what follows: written above
     * them, the reader would take them for the comment of the next key with a blank line below it,
     * and the second write would move the blank line.
     */
    @Test
    public void testTheContinuationOfACommentIsWrittenBelowTheBlankLinesOfTheNextKey() {
        String written = write(read("a: 1 # x\n     # y\n\nb: 2\n"));

        assertEquals("a: 1 # x\n\n# y\nb: 2\n", written);
        assertStable(written);
    }

    @Test
    public void testTheContinuationOfACommentIsWrittenBelowTheBlankLinesOfTheFooter() {
        String written = write(read("a: 1 # x\n     # y\n\n# eof\n"));

        assertEquals("a: 1 # x\n\n# y\n# eof\n", written);
        assertStable(written);
    }

    @Test
    public void testTheContinuationOfACommentInAnItemIsAboveTheNextItem() {
        String written = write(read("l:\n- k: 1 # x\n       # y\n- two\n"));

        assertEquals("l:\n  - k: 1 # x\n  - # y\n    two\n", written);
        assertStable(written);
    }

    @Test
    public void testTheContinuationOfTheCommentOfASectionIsAboveItsFirstKey() {
        CommentedConfig config = read("a: # x\n   # y\n  b: 1\n");

        assertEquals("y", config.getComment("a.b"));
        String written = write(config);
        assertEquals("a: # x\n  # y\n  b: 1\n", written);
        assertStable(written);
    }

    @Test
    public void testTheContinuationOfTheCommentOfAListItemIsAboveTheItem() {
        CommentedConfig config = read("l:\n  - a # x\n      # y\n  - b\n");

        String written = write(config);
        assertTrue(written.contains("# x"), written);
        assertTrue(written.contains("# y"), written);
        assertStable(written);
    }

    @Test
    public void testTheTwoEndOfLineCommentsOfAListAreNotWrittenOneBelowTheOther() {
        CommentedConfig config = CommentedConfig.inMemory();
        config.set("l", List.of(1, 2));
        CommentLayout layout = config.getCommentLayout();
        layout.setComment("l", CommentTarget.KEY, CommentPosition.INLINE, "key");
        layout.setComment("l", CommentTarget.VALUE, CommentPosition.INLINE, "value");

        String written = write(config);

        assertEquals("# value\nl: # key\n  - 1\n  - 2\n", written);
        assertStable(written);
    }

    @Test
    public void testTheTwoEndOfLineCommentsOfASectionAreNotWrittenOneBelowTheOther() {
        CommentedConfig config = CommentedConfig.inMemory();
        config.set("s.k", 1);
        CommentLayout layout = config.getCommentLayout();
        layout.setComment("s", CommentTarget.KEY, CommentPosition.INLINE, "key");
        layout.setComment("s", CommentTarget.VALUE, CommentPosition.INLINE, "value");

        String written = write(config);

        assertEquals("# value\ns: # key\n  k: 1\n", written);
        assertStable(written);
    }

    @Test
    public void testTheCommentOfTheLineOfAnEmptyCollectionIsWrittenAboveItsKey() {
        CommentedConfig config = read("c: {} # none yet\nd: [] # add names\n");

        String written = write(config);

        // an empty collection has no line of its own for a comment: it goes above the key
        assertEquals("# none yet\nc: {\n  }\n# add names\nd: [\n  ]\n", written);
        assertStable(written);
    }

    @Test
    public void testAnEndOfLineCommentSetOnAnEmptyCollectionIsWrittenAboveItsKey() {
        CommentedConfig config = CommentedConfig.inMemory();
        config.set("c", config.createSubConfig());
        config.set("d", new java.util.ArrayList<>());
        CommentLayout layout = config.getCommentLayout();
        layout.setComment("c", CommentTarget.KEY, CommentPosition.INLINE, "key c");
        layout.setComment("c", CommentTarget.VALUE, CommentPosition.INLINE, "value c");
        layout.setComment("d", CommentTarget.VALUE, CommentPosition.INLINE, "value d");

        String written = write(config);

        assertEquals("# key c\n# value c\nc: {\n  }\n# value d\nd: [\n  ]\n", written);
        assertStable(written);
    }

    @Test
    public void testTheCommentOfTheLineOfAnEmptyKeyIsKept() {
        CommentedConfig config = read("\"\": v # c\n");

        String written = write(config);

        assertTrue(written.contains("# c"), written);
        assertEquals("v", read(written).<String>get(List.of("")));
        assertStable(written);
    }

    /**
     * A key that is empty, too long or on several lines is written "? key" then ": value": the
     * engine has no place for a comment between the two, nor at the end of their lines. Every
     * comment of such an entry is folded above the key.
     */
    @Test
    public void testTheCommentsOfAKeyThatIsNotASimpleKeyAreKept() {
        for (String key : List.of("", "x".repeat(130), "two\nlines")) {
            for (String kind : List.of("scalar", "list", "section")) {
                for (CommentTarget target : CommentTarget.values()) {
                    for (CommentPosition position : CommentPosition.values()) {
                        if (target == CommentTarget.KEY
                                && position == CommentPosition.BEFORE) continue;
                        // a section has no value position but the end of its line (FR-005)
                        if (kind.equals("section") && target == CommentTarget.VALUE
                                && position != CommentPosition.INLINE) continue;
                        CommentedConfig config = CommentedConfig.inMemory();
                        Object value = switch (kind) {
                            case "scalar" -> "v";
                            case "list" -> List.of(1, 2);
                            default -> {
                                CommentedConfig section = config.createSubConfig();
                                section.set("k", 1);
                                yield section;
                            }
                        };
                        config.set(List.of(key), value);
                        config.set("next", 1);
                        config.getCommentLayout().setComment(key, target, position, "c");
                        String what = kind + " " + target + " " + position + " of " + key;

                        String written = write(config);

                        assertTrue(written.contains("# c"), what + ":\n" + written);
                        assertEquals(Integer.valueOf(1),
                                read(written).<Integer>get(List.of("next")), what);
                        assertStable(written);
                    }
                }
            }
        }
    }
}
