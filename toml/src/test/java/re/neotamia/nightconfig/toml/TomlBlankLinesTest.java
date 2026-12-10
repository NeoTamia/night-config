package re.neotamia.nightconfig.toml;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentedConfig;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The number of blank lines around a comment is kept (FR-015). A comment that a blank line
 * separates from the entry below closes the entry above; the blank lines above it have no place of
 * their own in the model, so they are written below it, before the next entry: the count is kept,
 * the place changes once, then the file is stable (data-model § 6 bis).
 *
 * @author NeoTamia
 */
public class TomlBlankLinesTest {

	private static CommentedConfig read(String text) {
		return new TomlParser().parse(new StringReader(text));
	}

	private static String write(CommentedConfig config) {
		StringWriter out = new StringWriter();
		TomlWriter writer = new TomlWriter();
		writer.setNewline("\n");
		writer.write(config, out);
		return out.toString();
	}

	private static int blankLines(String text) {
		int count = 0;
		for (String line : text.split("\n", -1)) {
			if (line.isBlank()) {
				count++;
			}
		}
		return count;
	}

	@Test
	public void testTheBlankLinesAroundACommentBetweenTwoEntriesAreKept() {
		String written = write(read("a = 1\n\n# about b\n\nb = 2\n"));

		assertEquals("a = 1\n# about b\n\n\nb = 2\n", written);
		assertEquals(written, write(read(written)));
	}

	@Test
	public void testTheBlankLinesAroundACommentAreCountedEverywhere() {
		List<String> texts = List.of(
				"a = 1\n\n# about t\n\n[t]\nk = 2\n",
				"[t]\na = 1\n\n# c\n\nb = 2\n",
				"a = 1\n\n\n# about b\n\nb = 2\n",
				"a = 1\n\n# one\n\n# two\n\n[t]\nk = 2\n");
		for (String text : texts) {
			String written = write(read(text));

			// the blank line at the end of the text is the line break of the last line
			assertEquals(blankLines(text), blankLines(written), text + "\nwritten as\n" + written);
			for (String line : text.split("\n")) {
				assertTrue(written.contains(line.strip()), line + " lost from\n" + written);
			}
			assertEquals(written, write(read(written)), text);
		}
	}

	/**
	 * The writer writes no blank line of its own before an array of tables that follows entries
	 * without comment ({@code TomlWriterTest.noBlankLineBeforeAnArrayOfTablesWithoutComment}): the
	 * blank lines the reader found there are all written.
	 */
	@Test
	public void testTheBlankLinesBeforeAnArrayOfTablesAreKept() {
		for (String text : List.of("k = 1\n\n[[a]]\n\tx = 1\n", "k = 1\n\n\n[[a]]\n\tx = 1\n",
				"[t]\n\tk = 1\n\n\t[[t.a]]\n\t\tx = 1\n",
				"[t]\n\tk = 1\n\n\t[t.s]\n\t\ty = 1\n\n\n\t[[t.a]]\n\t\tx = 1\n")) {
			assertEquals(text, write(read(text)));
		}
		assertEquals("k = 1\n[[a]]\n\tx = 1\n", write(read("k = 1\n[[a]]\nx = 1\n")));
	}

	/**
	 * The blank lines before an array of tables are those before its first element: the model has one
	 * count per key, and the blank lines between two elements are not kept.
	 */
	@Test
	public void testTheBlankLinesOfALaterElementDoNotReplaceThoseOfTheArray() {
		String written = write(read("a = 1\n[[t]]\nx = 1\n# foot\n\n\n[[t]]\nx = 2\n"));

		assertEquals("a = 1\n[[t]]\n\tx = 1\n\t# foot\n\n[[t]]\n\tx = 2\n", written);
		assertEquals(written, write(read(written)), "a second write changes the file");
		assertEquals("a = 1\n\n[[t]]\n\tx = 1\n[[t]]\n\tx = 2\n",
				write(read("a = 1\n\n[[t]]\nx = 1\n\n\n\n[[t]]\nx = 2\n")));
	}

	/**
	 * A blank line inside a block of comments above an entry splits it: the part above closes the
	 * entry above, the rest is the comment of the entry, as above a table.
	 */
	@Test
	public void testABlankLineInsideTheCommentsAboveAnEntrySplitsThem() {
		String text = "a = 1\n# x\n\n# y\nb = 2\n";

		assertEquals(text, write(read(text)));
		String written = write(read("a = 1\n# x\n\nt = { k = 1 }\n# y\nb = 2\n"));
		assertEquals(written, write(read(written)), "a second write changes the file");
	}

	/**
	 * The writer counts the blank line of the header among the ones before a table: the parser counts
	 * it too when a table follows the header.
	 */
	@Test
	public void testTheBlankLinesBetweenTheHeaderAndATableAreKept() {
		String text = "# h\n\n\n[t]\n\tx = 1\n";

		assertEquals(text, write(read(text)));
		String written = write(read("# h\n\n\n\nk1 = { x = 0 }\n"));
		assertEquals(written, write(read(written)), "a second write changes the file");
	}

	/**
	 * A footer made only of bare markers is dropped with its blank lines, like such a header: an
	 * empty table that keeps nothing else is written as it is read back.
	 */
	@Test
	public void testAFooterMadeOnlyOfBareMarkersIsDropped() {
		String written = write(read("[t11]\n\n#\n\n[t12]\nk = 1\n"));

		assertEquals(written, write(read(written)), "a second write changes the file");
	}
}
