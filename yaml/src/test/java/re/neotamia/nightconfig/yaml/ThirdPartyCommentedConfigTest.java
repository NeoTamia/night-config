package re.neotamia.nightconfig.yaml;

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
        new YamlWriter().write(config, out);
        return out.toString();
    }

    @Test
    public void testAConfigWithoutLayoutIsWrittenWithItsHeader() {
        assertEquals("# header\n\n", write(new NoLayoutConfig().header("header")));
    }

    @Test
    public void testAConfigWithoutLayoutAndWithoutHeaderIsWrittenLikeAnyEmptyConfig() {
        // no comment at all: the empty mapping an empty document has always been
        assertEquals("{\n  }\n", write(new NoLayoutConfig()));
    }
}
