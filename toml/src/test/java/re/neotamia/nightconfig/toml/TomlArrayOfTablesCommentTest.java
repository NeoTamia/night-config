package re.neotamia.nightconfig.toml;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.ListComments;
import re.neotamia.nightconfig.core.UnmodifiableListComments;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.List;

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

	@Test
	public void testTheEndOfLineCommentOfASecondElementJoinsTheOneAboveTheKey() {
		// one end of line slot per key: the comment of the second header has no line of its own, it
		// is folded in the block the key carries
		String text = "# about fruit\n[[fruit]] # apple inline\nname = \"apple\"\n"
				+ "\n[[fruit]] # banana inline\nname = \"banana\"\n";

		CommentedConfig config = read(text);
		String written = write(config);

		assertEquals("about fruit\nbanana inline", config.getComment("fruit"));
		assertEquals("# about fruit\n# banana inline\n[[fruit]] # apple inline\n\tname = \"apple\"\n"
				+ "[[fruit]]\n\tname = \"banana\"\n", written);
		assertEquals(1, count(written, "apple inline"));
		assertEquals(1, count(written, "banana inline"));
		assertEquals(written, write(read(written)));
	}

	@Test
	public void testTheCommentOfATableThatOnlyHoldsAnArrayOfTablesGoesAboveIt() {
		// the table is not written, its comment goes above the array of tables it holds
		String text = "# about a\n[[a.b]]\nx = 1\n";

		String written = write(read(text));

		assertEquals("\t# about a\n\t[[a.b]]\n\t\tx = 1\n", written);
		assertEquals(written, write(read(written)));
	}

	@Test
	public void testTheCommentOfASectionThatOnlyHoldsAnArrayOfTablesGoesAboveIt() {
		CommentedConfig config = CommentedConfig.inMemory();
		CommentedConfig section = config.createSubConfig();
		CommentedConfig element = config.createSubConfig();
		element.set("x", 1);
		section.set("b", List.of(element));
		config.set("a", section);
		config.setComment(List.of("a"), "about a");

		String written = write(config);

		assertEquals("\t# about a\n\t[[a.b]]\n\t\tx = 1\n", written);
		assertEquals(written, write(read(written)));
	}

	@Test
	public void testAnElementThatOnlyHoldsATableKeepsItsHeader() {
		// the element has no entry of its own: its header is written, then the table it holds
		String text = "[[a]]\n[a.b]\nx = 1\n";

		String written = write(read(text));

		assertEquals("\t[[a]]\n\t\t[a.b]\n\t\t\tx = 1\n", written);
		assertEquals(written, write(read(written)));
	}

	/**
	 * The comments of the items of a list, as a configuration read in YAML keeps them, have no
	 * place per element in TOML: they are folded above the first header, in the order of the
	 * items.
	 */
	@Test
	public void testTheCommentsOfTheItemsAreFoldedAboveTheFirstHeader() {
		CommentedConfig config = CommentedConfig.inMemory();
		CommentedConfig first = config.createSubConfig();
		first.set("id", 1);
		CommentedConfig second = config.createSubConfig();
		second.set("id", 2);
		List<CommentedConfig> items = List.of(first, second);
		config.set("item", items);
		config.setComment("item", "the items");
		ListComments comments = config.getCommentLayout().getOrCreateListComments("item");
		comments.setAbove(0, "above 0");
		comments.setInline(0, "inline 0");
		comments.setAbove(1, "above 1");
		comments.setFingerprint(UnmodifiableListComments.ListFingerprint.of(items));

		String written = write(config);

		assertEquals("# the items\n# above 0\n# inline 0\n# above 1\n[[item]]\n\tid = 1\n"
				+ "[[item]]\n\tid = 2\n", written);
		assertEquals(written, write(read(written)));
	}

	@Test
	public void testAnArrayOfTablesWithEmptyItemCommentsHasNoComment() {
		CommentedConfig config = CommentedConfig.inMemory();
		CommentedConfig first = config.createSubConfig();
		first.set("id", 1);
		config.set("item", List.of(first));
		config.getCommentLayout().getOrCreateListComments("item");

		assertEquals("[[item]]\n\tid = 1\n", write(config));
	}

	/** A bare marker alone above the first header is no comment: it adds no line to the fold. */
	@Test
	public void testABareMarkerAboveTheFirstHeaderAddsNoLineToTheFoldedComment() {
		CommentedConfig config = read("#\n[[a]]\nx = 1\n# second\n[[a]]\nx = 2\n");

		assertEquals("second", config.getComment("a"));
		String written = write(config);
		assertEquals("# second\n[[a]]\n\tx = 1\n[[a]]\n\tx = 2\n", written);
		assertEquals(written, write(read(written)));
	}
}
