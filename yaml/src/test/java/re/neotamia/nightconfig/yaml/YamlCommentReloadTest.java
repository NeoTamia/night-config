package re.neotamia.nightconfig.yaml;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.file.CommentedFileConfig;
import re.neotamia.nightconfig.core.io.ParsingMode;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Reading a document again into the same configuration must not add its footer again: the footer of a
 * section survives {@code clear()}, so a parser that appends to it wrote it twice, once more per
 * reload. {@code REPLACE} also drops what the previous content left in the layout.
 *
 * @author NeoTamia
 */
public class YamlCommentReloadTest {

	private static final String TEXT = "# header\n\na: 1 # inline a\nsec:\n  b: 2\n  # footer sec\n\n"
			+ "# root footer\n";

	private static String write(CommentedConfig config) {
		StringWriter out = new StringWriter();
		YamlFormat.defaultInstance().createWriter().write(config, out);
		return out.toString();
	}

	private static CommentedConfig reload(ParsingMode parsingMode, int times) {
		CommentedConfig config = new YamlParser().parse(TEXT);
		for (int i = 0; i < times; i++) {
			new YamlParser().parse(new StringReader(TEXT), config, parsingMode);
		}
		return config;
	}

	@Test
	public void testReplaceKeepsTheFooterOfTheFileOnce() {
		assertEquals(TEXT, write(reload(ParsingMode.REPLACE, 3)));
	}

	@Test
	public void testMergeKeepsTheFooterOfTheFileOnce() {
		assertEquals(TEXT, write(reload(ParsingMode.MERGE, 3)));
	}

	@Test
	public void testAddKeepsTheFooterOfTheFileOnce() {
		assertEquals(TEXT, write(reload(ParsingMode.ADD, 3)));
	}

	@Test
	public void testReplaceDropsTheFooterOfThePreviousContent() {
		CommentedConfig config = new YamlParser().parse(TEXT);

		new YamlParser().parse(new StringReader("b: 1\n"), config, ParsingMode.REPLACE);

		assertEquals("b: 1\n", write(config));
		assertEquals(null, config.getCommentLayout().getFooterComment());
	}

	@Test
	public void testAFileConfigReloadedThreeTimesKeepsTheFooterOnce(@TempDir Path directory)
			throws IOException {
		Path file = directory.resolve("config.yml");
		Files.writeString(file, TEXT);

		try (CommentedFileConfig config = CommentedFileConfig
				.builder(file, YamlFormat.defaultInstance()).sync().build()) {
			config.load();
			for (int i = 0; i < 3; i++) {
				config.load();
				config.save();
			}
		}

		assertEquals(TEXT, Files.readString(file));
	}
}
