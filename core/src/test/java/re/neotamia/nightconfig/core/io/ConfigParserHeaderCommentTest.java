package re.neotamia.nightconfig.core.io;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.Reader;
import java.io.StringReader;

import org.junit.jupiter.api.Test;

import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.ConfigFormat;
import re.neotamia.nightconfig.core.InMemoryCommentedFormat;

class ConfigParserHeaderCommentTest {
    private static final String DOCUMENT = "# the header\n\n# the key\nkey = 1\n";

    /** A parser of nothing: only the header methods of {@link ConfigParser} are tested. */
    private static final ConfigParser<CommentedConfig> PARSER = new ConfigParser<>() {
        @Override
        public ConfigFormat<CommentedConfig> getFormat() {
            return InMemoryCommentedFormat.defaultInstance();
        }

        @Override
        public CommentedConfig parse(Reader reader) {
            return CommentedConfig.inMemory();
        }

        @Override
        public void parse(Reader reader, Config destination, ParsingMode parsingMode) {}
    };

    private static CommentedConfig configWithTheHeaderOnItsFirstEntry() {
        CommentedConfig config = CommentedConfig.inMemory();
        config.set("key", 1);
        config.setComment("key", "the header");
        return config;
    }

    @Test
    public void theHeaderReplacesTheOneOfTheConfigAndLeavesTheFirstEntry() {
        CommentedConfig config = configWithTheHeaderOnItsFirstEntry();
        config.setHeaderComment("old header");
        PARSER.parseHeaderComment(new StringReader(DOCUMENT), config);
        assertEquals("the header", config.getHeaderComment());
        assertNull(config.getComment("key"));
    }

    @Test
    public void aHeaderOfSeveralLinesIsRemovedFromTheFirstEntry() {
        CommentedConfig config = CommentedConfig.inMemory();
        config.set("key", 1);
        // a parser keeps the space that follows the comment marker of each line
        config.setComment("key", " line one\n line two");
        PARSER.parseHeaderComment(new StringReader("# line one\n# line two\n\nkey = 1\n"),
                config, ParsingMode.MERGE);
        assertEquals("line one\nline two", config.getHeaderComment());
        assertNull(config.getComment("key"));
    }

    @Test
    public void anotherCommentOfTheFirstEntryIsKept() {
        CommentedConfig config = CommentedConfig.inMemory();
        config.set("key", 1);
        config.setComment("key", "the key");
        PARSER.parseHeaderComment(new StringReader(DOCUMENT), config, ParsingMode.MERGE);
        assertEquals("the header", config.getHeaderComment());
        assertEquals("the key", config.getComment("key"));
    }

    @Test
    public void aModeThatKeepsTheHeaderOfTheConfigKeepsTheCommentOfTheFirstEntry() {
        CommentedConfig config = configWithTheHeaderOnItsFirstEntry();
        config.setHeaderComment("old header");
        PARSER.parseHeaderComment(new StringReader(DOCUMENT), config, ParsingMode.ADD);
        assertEquals("old header", config.getHeaderComment());
        assertEquals("the header", config.getComment("key"));
    }
}
