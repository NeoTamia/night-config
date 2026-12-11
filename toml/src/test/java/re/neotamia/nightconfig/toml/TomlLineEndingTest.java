package re.neotamia.nightconfig.toml;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentLayout;
import re.neotamia.nightconfig.core.CommentPosition;
import re.neotamia.nightconfig.core.CommentTarget;
import re.neotamia.nightconfig.core.CommentedConfig;

import java.io.StringReader;
import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A TOML file whose lines end with CRLF: the parser reads a line ending as one line, not as a blank
 * line followed by another one, so the comments and the blank lines keep their place. The writer
 * then writes the lines with the newline it is set with, LF by default.
 *
 * @author NeoTamia
 */
public class TomlLineEndingTest {

	private static CommentedConfig read(String text) {
		return new TomlParser().parse(new StringReader(text));
	}

	private static String write(CommentedConfig config) {
		StringWriter out = new StringWriter();
		new TomlWriter().write(config, out);
		return out.toString();
	}

	@Test
	public void testTheEntriesOfACrlfFileHaveNoBlankLineBetweenThem() {
		String text = "x = 1\r\ny = 2\r\nz = 3\r\n\r\n[t]\r\na = 1\r\n";

		assertEquals("x = 1\ny = 2\nz = 3\n\n[t]\n\ta = 1\n", write(read(text)));
	}

	@Test
	public void testACrlfFileKeepsThePlaceOfItsComments() {
		String text = "# header\r\n\r\n# about a\r\na = 1 # inline a\r\nb = 2\r\n\r\n"
				+ "[sec] # sec inline\r\n# about c\r\nc = 3 # inline c\r\n# footer sec\r\n";

		assertEquals("# header\n\n# about a\na = 1 # inline a\nb = 2\n\n[sec] # sec inline\n"
				+ "\t# about c\n\tc = 3 # inline c\n\t# footer sec\n", write(read(text)));
	}

	@Test
	public void testACrlfFileIsStable() {
		String text = "# header\r\n\r\n# about a\r\na = 1 # inline a\r\n\r\n[sec]\r\nb = 2\r\n";
		String written = write(read(text));

		assertEquals(written, write(read(written)));
	}

	@Test
	public void testALoneCarriageReturnEndsALine() {
		String text = "x = 1\ry = 2\r[t]\ra = 1\r";

		assertEquals("x = 1\ny = 2\n\n[t]\n\ta = 1\n", write(read(text)));
	}

	@Test
	public void testTheElementsOfAnArrayOfTablesOfACrlfFileHaveNoBlankLineAdded() {
		String text = "# first\r\n[[a]]\r\nx = 1\r\n[[a]]\r\nx = 2\r\n";

		assertEquals("# first\n[[a]]\n\tx = 1\n[[a]]\n\tx = 2\n", write(read(text)));
	}

	@Test
	public void testALoneCarriageReturnOnALineOfItsOwnIsABlankLine() {
		CommentedConfig config = read("x = 1\r\ry = 2\r");

		assertEquals(1, config.getCommentLayout().getBlankLinesBefore("y"));
		assertEquals("x = 1\n\ny = 2\n", write(config));
	}

	@Test
	public void testTheCommentOfATableHeaderOnTheLastLineIsKept() {
		CommentedConfig config = read("[t] # c\r\nb = 1\r\n[u] # d");

		CommentLayout layout = config.getCommentLayout();
		assertEquals("c", layout.getComment("t", CommentTarget.KEY, CommentPosition.INLINE));
		assertEquals("d", layout.getComment("u", CommentTarget.KEY, CommentPosition.INLINE));
		assertEquals(1, config.<Integer>get("t.b"));
	}
}
