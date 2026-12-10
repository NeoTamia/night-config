package re.neotamia.nightconfig.toml;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentedConfig;

import java.io.StringReader;
import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The comments of an array of tables, {@code [[item]]}. An element is a table, and the model holds one
 * comment per key of the parent: the comments written above the header of each element are therefore
 * folded in the comment of the parent key, in the order of the file, and written above the first
 * element. No text is lost, none is written twice, and the second write is the first one.
 *
 * @author NeoTamia
 */
public class TomlArrayOfTablesCommentTest {

	private static CommentedConfig read(String text) {
		return new TomlParser().parse(new StringReader(text));
	}

	private static String write(CommentedConfig config) {
		StringWriter out = new StringWriter();
		new TomlWriter().write(config, out);
		return out.toString();
	}

	private static int count(String text, String line) {
		int count = 0;
		int index = text.indexOf(line);
		while (index >= 0) {
			count++;
			index = text.indexOf(line, index + line.length());
		}
		return count;
	}

	@Test
	public void testTheFooterOfAnElementStaysWithIt() {
		String text = "[[item]]\nid = 1\n# footer of item 1\n\n[[item]]\nid = 2\n";

		String written = write(read(text));

		assertEquals("[[item]]\n\tid = 1\n\t# footer of item 1\n\n[[item]]\n\tid = 2\n", written);
		assertEquals(written, write(read(written)));
	}

	@Test
	public void testTheHeaderCommentsAreFoldedAboveTheFirstElement() {
		String text = "# first\n[[fruit]]\nname = \"apple\"\n\n# second\n[[fruit]]\nname = \"banana\"\n";

		String written = write(read(text));

		assertEquals(1, count(written, "# first"));
		assertEquals(1, count(written, "# second"));
		assertEquals(written, write(read(written)));
	}

	@Test
	public void testTheEndOfLineCommentOfASecondHeaderIsNotLost() {
		String text = "[[fruit]] # apple inline\nname = \"apple\"\n\n[[fruit]] # banana inline\n"
				+ "name = \"banana\"\n";

		String written = write(read(text));

		assertEquals(1, count(written, "apple inline"));
		assertEquals(1, count(written, "banana inline"));
		assertEquals(written, write(read(written)));
	}

	@Test
	public void testTheCommentsOfTheProbeFileAreNeitherLostNorDuplicated() {
		String text = "[[item]]\nid = 1\n# footer of item 1\n\n[[item]]\nid = 2\n# footer of item 2\n";
		String written = write(read(text));

		assertEquals(1, count(written, "# footer of item 1"));
		assertEquals(1, count(written, "# footer of item 2"));
		assertEquals(written, write(read(written)));
	}
}
