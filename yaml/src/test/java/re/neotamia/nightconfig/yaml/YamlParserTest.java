package re.neotamia.nightconfig.yaml;

import re.neotamia.nightconfig.core.CommentedConfig;
import org.junit.jupiter.api.Test;

import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.InMemoryCommentedFormat;
import re.neotamia.nightconfig.core.concurrent.StampedConfig;
import re.neotamia.nightconfig.core.concurrent.SynchronizedConfig;
import re.neotamia.nightconfig.core.file.FileNotFoundAction;
import re.neotamia.nightconfig.core.io.ParsingException;
import re.neotamia.nightconfig.core.io.ParsingMode;

import java.io.File;
import java.util.HashMap;

import static org.junit.jupiter.api.Assertions.*;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.List;

public class YamlParserTest {
    @Test
    public void read() {
        Config config = new YamlParser().parse(new File("test.yml"), FileNotFoundAction.THROW_ERROR);
		Util.checkExample(config);
    }

    @Test
	public void readToSynchronizedConfig() {
		File f = new File("test.yml");
		SynchronizedConfig config = new SynchronizedConfig(InMemoryCommentedFormat.defaultInstance(), HashMap::new);
		new YamlParser().parse(f, config, ParsingMode.REPLACE, FileNotFoundAction.THROW_ERROR);
		Util.checkExample(config);
	}

	@Test
	public void readToStampedConfig() {
		File f = new File("test.yml");
		StampedConfig config = new StampedConfig(InMemoryCommentedFormat.defaultInstance(), HashMap::new);
		new YamlParser().parse(f, config, ParsingMode.REPLACE, FileNotFoundAction.THROW_ERROR);
		Util.checkExample(config);
	}

    @Test
    public void readToCommentedConfig() {
        CommentedConfig config = new YamlParser().parse(
"""
# Server configuration
server:
  # The hostname to bind to
  host: localhost
  # The port number
  port: 8080

# Database settings
database:
  # Database connection URL
  url: jdbc:postgresql://localhost/mydb
  # Database username
  username: user

# Logging configuration
logging:
  # Log level: DEBUG, INFO, WARN, ERROR
  level: INFO
"""
        );
        assertEquals("Server configuration", config.getComment("server"));
        assertEquals("The hostname to bind to", config.getComment("server.host"));
        assertEquals("localhost", config.get("server.host"));
        assertEquals("The port number", config.getComment("server.port"));
        assertEquals(8080, config.getInt("server.port"));
        assertEquals("Database settings", config.getComment("database"));
        assertEquals("Database connection URL", config.getComment("database.url"));
        assertEquals("jdbc:postgresql://localhost/mydb", config.get("database.url"));
        assertEquals("Database username", config.getComment("database.username"));
        assertEquals("user", config.get("database.username"));
        assertEquals("Logging configuration", config.getComment("logging"));
        assertEquals("Log level: DEBUG, INFO, WARN, ERROR", config.getComment("logging.level"));
        assertEquals("INFO", config.get("logging.level"));
    }

    @Test
    public void testTheFooterOfAnEmptiedSectionIsWrittenAfterIt() {
        CommentedConfig config = new YamlParser().parse(new StringReader(
                "section:\n  a: 1\n  # end of section\ntop: 2\n"));
        CommentedConfig section = config.getRaw(List.of("section"));
        section.remove("a");

        // the removal of the last entry keeps the footer of the section in its layout
        assertTrue(section.isEmpty());
        assertEquals("end of section", section.getCommentLayout().getFooterComment());

        // an empty section is written as an empty flow mapping: it has no line of its own for a
        // footer, which is written after it, where the comment after a value goes, and read back
        // as the comment of the next key
        StringWriter stringWriter = new StringWriter();
        new YamlWriter().write(config, stringWriter);
        assertEquals("section: {\n  }\n# end of section\ntop: 2\n", stringWriter.toString());
    }

    @Test
    public void testAKeyThatIsNotAScalarIsRefused() {
        // a YAML key may be a collection: a configuration has one name per entry, so it has none
        ParsingException exception = assertThrows(ParsingException.class,
                () -> new YamlParser().parse(new StringReader("? [a, b]\n: 1\n")));

        assertTrue(exception.getMessage().contains("a YAML key must be a scalar"),
                exception.getMessage());
    }

    @Test
    public void testAnIntegerTooBigForAnIntIsReadAsALong() {
        CommentedConfig config = new YamlParser().parse(new StringReader(
                "small: 7 # c\nbig: 3000000000\nnegative: -3000000000\n"));

        assertEquals(7, config.<Integer>get("small"));
        assertEquals(3000000000L, config.<Long>get("big"));
        assertEquals(-3000000000L, config.<Long>get("negative"));
    }
}
