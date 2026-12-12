package re.neotamia.nightconfig.yaml;

import org.junit.jupiter.api.Test;
import org.snakeyaml.engine.v2.api.LoadSettings;
import re.neotamia.nightconfig.core.CommentPosition;
import re.neotamia.nightconfig.core.CommentTarget;
import re.neotamia.nightconfig.core.CommentedConfig;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Load settings may tell the engine to keep no position, {@code setUseMarks(false)}: the parser
 * then knows neither the line nor the column of a node or a comment line. It cannot tell a footer
 * by its column, nor count the blank lines the engine swallows, but it reads every comment where
 * the engine puts it: no text is lost, but the first write is not the fixed point. The comment
 * lines below a nested block scalar are read above its key, one line per write, and a blank line
 * or such a comment may still move at the next writes (data-model § 8).
 *
 * @author NeoTamia
 */
public class YamlParserWithoutMarksTest {

    private static final YamlParser PARSER = new YamlParser(
            LoadSettings.builder().setParseComments(true).setUseMarks(false).build());

    private static CommentedConfig read(String text) {
        return PARSER.parse(new StringReader(text));
    }

    private static String write(CommentedConfig config) {
        StringWriter out = new StringWriter();
        new YamlWriter().write(config, out);
        return out.toString();
    }

    @Test
    public void testEveryCommentIsKeptWithoutThePositionsOfTheEngine() {
        CommentedConfig config = read("# header\n\n# above a\na: word\n\nmax players: 2 # eol\n"
                + "s:\n  k: 1\n  # end of s\nl:\n  - x # item\n  - |\n    block\n"
                + "  # below block\n  - y\n# end of file\n");

        assertEquals("word", config.get("a"));
        assertEquals(2, config.<Integer>get("max players"));
        assertEquals(1, config.<Integer>get("s.k"));
        assertEquals(List.of("x", "block\n", "y"), config.get("l"));
        assertEquals("header", config.getHeaderComment());
        assertEquals("above a", config.getComment("a"));
        assertEquals("eol", config.getCommentLayout()
                .getComment("max players", CommentTarget.VALUE, CommentPosition.INLINE));
        assertEquals("end of file", config.getCommentLayout().getFooterComment());
        String written = write(config);
        for (String comment : List.of("header", "above a", "eol", "end of s", "item",
                "below block", "end of file")) {
            assertTrue(written.contains("# " + comment + "\n"), comment + " is lost:\n" + written);
        }
        assertEquals(written, write(read(written)), "a second write changes the file");
    }

    @Test
    public void testTheFooterOfAnItemIsKeptWithoutThePositionsOfTheEngine() {
        CommentedConfig config = read("l:\n  - a: 1\n    # foot\n  - x\nz: 1\n");

        String written = write(config);
        assertEquals("l:\n  - a: 1\n  - # foot\n    x\nz: 1\n", written);
        assertEquals(written, write(read(written)), "a second write changes the file");
    }

    /**
     * A blank line the engine reports after a quoted scalar is kept by the first write, which
     * writes the scalar plain: the engine then swallows the blank line, which the parser cannot
     * count without positions.
     */
    @Test
    public void testABlankLineKeptByTheFirstWriteMayBeLostByTheSecond() {
        String written = write(read("a: 'word'\n\nmax players: 2\n"));

        assertEquals("a: word\n\nmax players: 2\n", written);
        assertEquals("a: word\nmax players: 2\n", write(read(written)));
    }

    /** The comment lines below a nested block scalar move above its key, one line per write. */
    @Test
    public void testTheCommentLinesBelowANestedBlockScalarMoveAboveItsKey() {
        String written = write(read("s:\n  a: |\n    text\n  # c1\n  # c2\n  b: 1\n"));

        assertEquals("s:\n  # c1\n  a: |\n    text\n  # c2\n  b: 1\n", written);
        assertEquals("s:\n  # c1\n  # c2\n  a: |\n    text\n  b: 1\n", write(read(written)));
    }
}
