package re.neotamia.nightconfig.toml;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentedConfig;

import java.io.StringReader;
import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The comments at the end of a TOML file: the footer of the last table, which is indented or glued
 * to the last entry, and the footer of the root, which is a block at column 0 after a blank line and
 * is written back after every table, at column 0.
 *
 * @author NeoTamia
 */
public class TomlEndOfFileCommentTest {

	private static CommentedConfig read(String text) {
		return new TomlParser().parse(new StringReader(text));
	}

	private static String write(CommentedConfig config) {
		StringWriter out = new StringWriter();
		new TomlWriter().write(config, out);
		return out.toString();
	}

	@Test
	public void testTheIndentedBlockAtTheEndOfTheFileIsTheFooterOfTheLastTable() {
		String text = "x = 1\n\n[sec]\n\ta = 1\n\t# end of sec\n";

		assertEquals(text, write(read(text)));
	}

	@Test
	public void testAColumnZeroBlockGluedToTheLastEntryIsTheFooterOfTheLastTable() {
		String text = "x = 1\n\n[sec]\na = 1\n# end of sec\n";

		assertEquals("x = 1\n\n[sec]\n\ta = 1\n\t# end of sec\n", write(read(text)));
	}

	@Test
	public void testAColumnZeroBlockAfterABlankLineIsTheFooterOfTheRoot() {
		String text = "x = 1\n\n[sec]\na = 1\n\n# root footer\n";

		assertEquals("x = 1\n\n[sec]\n\ta = 1\n\n# root footer\n", write(read(text)));
	}

	@Test
	public void testTheRootFooterKeepsTheBlankLinesItWasReadWith() {
		String text = "x = 1\n\n[sec]\na = 1\n\n\n# root footer\n";

		assertEquals("x = 1\n\n[sec]\n\ta = 1\n\n\n# root footer\n", write(read(text)));
	}

	@Test
	public void testTheRootFooterOfAFileWithoutTableKeepsItsBlankLines() {
		String text = "a = 1\n\n\n# root footer\n";

		assertEquals(text, write(read(text)));
	}

	@Test
	public void testAFooterSetOnTheRootGoesAfterTheLastTableWithABlankLine() {
		CommentedConfig config = CommentedConfig.inMemory();
		config.set("x", 1);
		CommentedConfig section = config.createSubConfig();
		section.set("a", 1);
		config.set("sec", section);
		config.getCommentLayout().setFooterComment("root footer");

		String written = write(config);

		assertEquals("x = 1\n\n[sec]\n\ta = 1\n\n# root footer\n", written);
		// the blank line keeps the footer from being read back as the footer of the table
		assertEquals("root footer", read(written).getCommentLayout().getFooterComment());
	}

	@Test
	public void testAFooterSetOnAFileWithoutTableHasNoBlankLineAdded() {
		CommentedConfig config = CommentedConfig.inMemory();
		config.set("x", 1);
		config.getCommentLayout().setFooterComment("root footer");

		assertEquals("x = 1\n# root footer\n", write(config));
	}
}
