package re.neotamia.nightconfig.yaml;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentedConfig;

import java.io.StringReader;
import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A YAML file whose lines end with CRLF: the comments and the blank lines keep their place, and the
 * writer writes the lines with the newline it is set with, LF by default.
 *
 * @author NeoTamia
 */
public class YamlLineEndingTest {

	private static CommentedConfig read(String text) {
		return new YamlParser().parse(new StringReader(text));
	}

	private static String write(CommentedConfig config) {
		StringWriter out = new StringWriter();
		new YamlWriter().write(config, out);
		return out.toString();
	}

	@Test
	public void testACrlfFileKeepsThePlaceOfItsComments() {
		String text = "# header\r\n\r\n# about a\r\na: 1 # inline a\r\nsec:\r\n  b: 2 # inline b\r\n"
				+ "  # footer sec\r\n# root footer\r\n";

		assertEquals("# header\n\n# about a\na: 1 # inline a\nsec:\n  b: 2 # inline b\n"
				+ "  # footer sec\n# root footer\n", write(read(text)));
	}

	@Test
	public void testACrlfFileHasNoBlankLineAdded() {
		String text = "a: 1\r\nb: 2\r\nsec:\r\n  c: 3\r\n";

		assertEquals("a: 1\nb: 2\nsec:\n  c: 3\n", write(read(text)));
	}

	@Test
	public void testACrlfFileIsStable() {
		String text = "# header\r\n\r\na: 1\r\nsec:\r\n  b: 2\r\n# root footer\r\n";
		String written = write(read(text));

		assertEquals(written, write(read(written)));
	}

	/**
	 * The engine reads no blank line before the "- " of an item in a file whose lines end with a
	 * lone CR: a writer set with that line break writes none there, so that the first write is the
	 * fixed point.
	 */
	@Test
	public void testAWriterThatEndsItsLinesWithACarriageReturnIsStable() {
		org.snakeyaml.engine.v2.api.DumpSettings settings = org.snakeyaml.engine.v2.api.DumpSettings
				.builder()
				.setDefaultFlowStyle(YamlFormat.DUMP_SETTINGS.getDefaultFlowStyle())
				.setIndent(2)
				.setIndicatorIndent(2)
				.setIndentWithIndicator(true)
				.setDumpComments(true)
				.setBestLineBreak("\r")
				.build();
		YamlFormat format = YamlFormat.configuredInstance(YamlFormat.LOAD_SETTINGS, settings);

		String written = format.createWriter().writeToString(
				read("l:\n  - a: 1\n\n\n  - b: 2\n\n\nc: 3\n"));

		assertEquals("l:\r  - a: 1\r  - b: 2\r\r\rc: 3\r", written);
		assertEquals(written, format.createWriter()
				.writeToString(format.createParser().parse(new StringReader(written))));
	}

	/**
	 * The blank lines between the items of a list are written with the line break of the settings,
	 * CRLF too, and read back.
	 */
	@Test
	public void testAWriterThatEndsItsLinesWithCrlfKeepsTheBlankLinesBetweenItems() {
		org.snakeyaml.engine.v2.api.DumpSettings settings = org.snakeyaml.engine.v2.api.DumpSettings
				.builder()
				.setDefaultFlowStyle(YamlFormat.DUMP_SETTINGS.getDefaultFlowStyle())
				.setIndent(2)
				.setIndicatorIndent(2)
				.setIndentWithIndicator(true)
				.setDumpComments(true)
				.setBestLineBreak("\r\n")
				.build();
		YamlFormat format = YamlFormat.configuredInstance(YamlFormat.LOAD_SETTINGS, settings);

		String written = format.createWriter().writeToString(
				read("l:\n  - a: 1\n\n\n  - b: 2\n\n\nc: 3\n"));

		assertEquals("l:\r\n  - a: 1\r\n\r\n\r\n  - b: 2\r\n\r\n\r\nc: 3\r\n", written);
		assertEquals(written, format.createWriter()
				.writeToString(format.createParser().parse(new StringReader(written))));
	}
}
