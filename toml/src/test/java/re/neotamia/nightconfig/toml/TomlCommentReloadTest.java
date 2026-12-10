package re.neotamia.nightconfig.toml;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.concurrent.StampedConfig;
import re.neotamia.nightconfig.core.file.CommentedFileConfig;
import re.neotamia.nightconfig.core.io.ParsingMode;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Reading a document again into the same configuration must not add its footer again: the footer of a
 * section survives {@code clear()}, so a parser that appends to it wrote it twice, once more per
 * reload. {@code REPLACE} also drops what the previous content left in the layout.
 *
 * @author NeoTamia
 */
public class TomlCommentReloadTest {

	private static final String TEXT = "# header\n\na = 1 # inline a\n\n[sec]\n\tb = 2\n"
			+ "\t# footer sec\n\n# root footer\n";

	private static String write(re.neotamia.nightconfig.core.UnmodifiableConfig config) {
		StringWriter out = new StringWriter();
		new TomlWriter().write(config, out);
		return out.toString();
	}

	@Test
	public void testReplaceKeepsTheFooterOfTheFileOnce() {
		CommentedConfig config = new TomlParser().parse(TEXT);
		for (int i = 0; i < 3; i++) {
			new TomlParser().parse(new StringReader(TEXT), config, ParsingMode.REPLACE);
		}

		assertEquals(TEXT, write(config));
	}

	@Test
	public void testReplaceDropsTheFooterOfThePreviousContent() {
		CommentedConfig config = new TomlParser().parse(TEXT);

		new TomlParser().parse(new StringReader("b = 1\n"), config, ParsingMode.REPLACE);

		assertEquals("b = 1\n", write(config));
		assertNull(config.getCommentLayout().getFooterComment());
	}

	@Test
	public void testAFileConfigReloadedThreeTimesKeepsTheFooterOnce(@TempDir Path directory)
			throws IOException {
		Path file = directory.resolve("config.toml");
		Files.writeString(file, TEXT);

		try (CommentedFileConfig config = CommentedFileConfig
				.builder(file, TomlFormat.instance()).sync().build()) {
			config.load();
			for (int i = 0; i < 3; i++) {
				config.load();
				config.save();
			}
		}

		assertEquals(TEXT, Files.readString(file));
	}

	/**
	 * {@code StampedConfig.clear()} keeps the comments of the entries: a table read again must not
	 * add its comment, or the one at the end of its header, to the one it kept.
	 */
	@Test
	public void testReplaceIntoAStampedConfigKeepsTheTableCommentsOnce() {
		String text = "a = 1\n\n# General settings\n[general] # note\n\tb = 2\n\n"
				+ "# element\n[[items]]\n\tc = 3\n";
		StampedConfig config = new StampedConfig();
		for (int i = 0; i < 3; i++) {
			new TomlParser().parse(new StringReader(text), config, ParsingMode.REPLACE);
		}

		assertEquals("General settings", config.getComment("general"));
		assertEquals("element", config.getComment("items"));
		assertEquals(text, write(config));
	}
}
