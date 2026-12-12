package re.neotamia.nightconfig.toml;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.ConfigFormat;
import re.neotamia.nightconfig.core.UnmodifiableCommentedConfig;
import re.neotamia.nightconfig.core.serde.SerdeContext;

import java.io.StringWriter;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A commented configuration written by a third party keeps the default
 * {@link UnmodifiableCommentedConfig#getCommentLayout()}, which is {@code null}. The writer treats
 * the missing layout as no position at all: no blank line, no end of line comment, no footer, and no
 * failure (FR-023).
 *
 * @author NeoTamia
 */
@SuppressWarnings("deprecation") // commentMap() is what a third party implements
public class ThirdPartyCommentedConfigTest {

    /**
     * A delegating implementation, written as a third party would: it knows the header and the
     * comments of its keys, and nothing of the layout.
     */
    private static final class NoLayoutConfig implements UnmodifiableCommentedConfig {
        private final CommentedConfig delegate = CommentedConfig.inMemory();

        private NoLayoutConfig header(String header) {
            delegate.setHeaderComment(header);
            return this;
        }

        private NoLayoutConfig entry(String key, Object value, String comment) {
            delegate.set(key, value);
            delegate.setComment(key, comment);
            return this;
        }

        @Override
        public <T> T getRaw(List<String> path) {
            return delegate.getRaw(path);
        }

        @Override
        public boolean contains(List<String> path) {
            return delegate.contains(path);
        }

        @Override
        public int size() {
            return delegate.size();
        }

        @Override
        public Map<String, Object> valueMap() {
            return delegate.valueMap();
        }

        @Override
        public Set<? extends Entry> entrySet() {
            return delegate.entrySet();
        }

        @Override
        public ConfigFormat<?> configFormat() {
            return delegate.configFormat();
        }

        @Override
        public SerdeContext getSerdeContext() {
            return delegate.getSerdeContext();
        }

        @Override
        public String getHeaderComment() {
            return delegate.getHeaderComment();
        }

        @Override
        public String getComment(List<String> path) {
            return delegate.getComment(path);
        }

        @Override
        public boolean containsComment(List<String> path) {
            return delegate.containsComment(path);
        }

        @Override
        @Deprecated
        public Map<String, String> commentMap() {
            return delegate.commentMap();
        }
    }

    private static String write(UnmodifiableCommentedConfig config) {
        StringWriter out = new StringWriter();
        new TomlWriter().write(config, out);
        return out.toString();
    }

    @Test
    public void testAConfigWithoutLayoutIsWrittenWithItsHeader() {
        assertEquals("# header\n\n", write(new NoLayoutConfig().header("header")));
    }

    @Test
    public void testTheCommentsOfTheKeysComeBeforeThem() {
        UnmodifiableCommentedConfig config = new NoLayoutConfig().header("header")
                .entry("a", 1, "above a");

        assertEquals("# header\n\n# above a\na = 1\n", write(config));
    }

    @Test
    public void testAConfigWithoutLayoutAndWithoutHeaderIsEmpty() {
        assertEquals("", write(new NoLayoutConfig()));
    }

    @Test
    public void testASectionWithoutLayoutIsWrittenAsATableWithNoBlankLineAndNoFooter() {
        // the table the section belongs to keeps no layout either: the writer finds no blank line to
        // put before the header and no end of line comment to put after it
        UnmodifiableCommentedConfig section = new NoLayoutConfig().entry("b", 1, "above b");
        UnmodifiableCommentedConfig config = new NoLayoutConfig().entry("a", section, "above a");

        assertEquals("# above a\n[a]\n\t# above b\n\tb = 1\n", write(config));
    }

    @Test
    public void testTablesAndArraysOfTablesWithoutLayoutKeepTheCommentsOfTheirKeys() {
        UnmodifiableCommentedConfig onlySubTables = new NoLayoutConfig()
                .entry("inner", new NoLayoutConfig().entry("x", 1, "above x"), "above inner");
        UnmodifiableCommentedConfig config = new NoLayoutConfig()
                .entry("s", onlySubTables, null)
                .entry("arr", List.of(new NoLayoutConfig().entry("y", 2, null)), "above arr")
                .entry("mixed", List.of(1, new NoLayoutConfig().entry("k", 3, null)), null)
                .entry("empty", new NoLayoutConfig(), null);

        String written = write(config);

        // the table that only holds a sub-table is not written: its header is redundant
        assertEquals("mixed = [1, {k = 3}]\nempty = {}\n\n\t# above inner\n\t[s.inner]\n"
                + "\t\t# above x\n\t\tx = 1\n\n# above arr\n[[arr]]\n\ty = 2\n", written);
    }

    /**
     * A configuration that is not a {@code Config}, as a third party writes one, is written inline
     * wherever a table is: inside an array, inside an array of arrays, or as an empty table.
     */
    @Test
    public void testAnUnmodifiableConfigIsWrittenInline() {
        UnmodifiableCommentedConfig item = new NoLayoutConfig().entry("k", 3, null);
        UnmodifiableCommentedConfig config = new NoLayoutConfig()
                .entry("mixed", List.of(1, item), null)
                .entry("nested", List.of(List.of(item), List.of(2)), null)
                .entry("empty", new NoLayoutConfig(), null)
                .entry("inside", List.of(new NoLayoutConfig().entry("e", new NoLayoutConfig(), null)
                        .entry("l", List.of(item), null), 4), null);

        String written = write(config);

        assertEquals("mixed = [1, {k = 3}]\nnested = [[{k = 3}], [2]]\nempty = {}\n"
                + "inside = [{e = {}, l = [{k = 3}]}, 4]\n", written);
        assertEquals(written, write(new TomlParser().parse(new java.io.StringReader(written))));
    }
}
