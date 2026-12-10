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
}
