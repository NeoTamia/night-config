package re.neotamia.nightconfig.yaml;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentedConfig;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * SnakeYAML Engine marks a value left empty, "key:", at the token that follows it, below the
 * comment lines after the key: a comment line below the last key of a section, indented like its
 * keys, is still the footer of that section when the value of that key is empty.
 *
 * @author NeoTamia
 */
public class YamlFooterAfterAnEmptyValueTest {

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

    private static String footer(CommentedConfig config, String path) {
        return config.<CommentedConfig>get(path).getCommentLayout().getFooterComment();
    }

    @Test
    public void testACommentAfterAnEmptyValueIsTheFooterOfItsSection() {
        CommentedConfig config = read(
                "database:\n  options:\n    user: admin\n    password:\n    # timeout: 30\n"
                        + "  pool: 2\n");

        assertEquals("timeout: 30", footer(config, "database.options"));
        String written = write(config);
        assertEquals("database:\n  options:\n    user: admin\n    password: null\n"
                + "    # timeout: 30\n  pool: 2\n", written);
        assertStable(written);
    }

    @Test
    public void testACommentAfterAnEmptyValueOfASectionLastInItsParentIsItsFooter() {
        CommentedConfig config = read("a:\n  b:\n    d:\n    # foot\nz: 2\n");

        assertEquals("foot", footer(config, "a.b"));
        String written = write(config);
        assertEquals("a:\n  b:\n    d: null\n    # foot\nz: 2\n", written);
        assertStable(written);
    }

    @Test
    public void testACommentAfterAnEmptyValueAtTheEndOfTheFileIsTheFooterOfItsSection() {
        CommentedConfig config = read("a:\n  b:\n    d:\n    # foot\n");

        assertEquals("foot", footer(config, "a.b"));
        assertStable(write(config));
    }

    @Test
    public void testACommentAfterAnEmptyValueIsTheFooterOfItsSectionWithCrlf() {
        CommentedConfig config = read(
                "database:\r\n  options:\r\n    user: admin\r\n    password:\r\n"
                        + "    # timeout: 30\r\n  pool: 2\r\n");

        assertEquals("timeout: 30", footer(config, "database.options"));
    }

    @Test
    public void testACommentAfterAnEmptyValueInAnItemIsTheFooterOfTheItem() {
        CommentedConfig config = read("l:\n  - k:\n    # c\nz: 1\n");

        CommentedConfig item = config.<List<CommentedConfig>>get("l").get(0);
        assertEquals("c", item.getCommentLayout().getFooterComment());
        String written = write(config);
        assertEquals("l:\n  - k: null\n    # c\nz: 1\n", written);
        assertStable(written);
    }

    /** An empty item, "-" alone, is marked at the token that follows it too. */
    @Test
    public void testAnEmptyItemDoesNotCloseTheSectionOfTheNextItem() {
        CommentedConfig config = read("l:\n  -\n  # d\n  - a:\n    # e\nz: 1\n");

        CommentedConfig item = config.<List<CommentedConfig>>get("l").get(1);
        assertEquals("e", item.getCommentLayout().getFooterComment());
        String written = write(config);
        assertEquals("l:\n  - # d\n    null\n  - a: null\n    # e\nz: 1\n", written);
        assertStable(written);
    }

    /**
     * A value with a tag, an anchor or quotes is no empty value, even without text: the engine
     * marks it on the line of its key, and the comment below it is the footer of its section too.
     */
    @Test
    public void testACommentAfterAnEmptyValueWithATagAnAnchorOrQuotesIsTheFooterOfItsSection() {
        for (String value : List.of("&anchor", "!!str", "''", "\"\"")) {
            CommentedConfig config = read("s:\n  a: " + value + "\n  # foot\nz: 1\n");

            assertEquals("foot", footer(config, "s"), value);
            assertStable(write(config));
        }
    }
}
