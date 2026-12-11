package re.neotamia.nightconfig.toml;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentLayout;
import re.neotamia.nightconfig.core.CommentPosition;
import re.neotamia.nightconfig.core.CommentTarget;
import re.neotamia.nightconfig.core.CommentedConfig;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The comments of an entry whose value is written as a table, {@code [t]} or {@code [[t]]}. The
 * header of a table has one line: the comment of the key and those that have no place of their
 * own, after the key, before and after the value, are written above it; both end of line comments
 * are written on it. No text is lost, and the second write is identical to the first (FR-013).
 *
 * @author NeoTamia
 */
public class TomlTableCommentTest {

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

	private static void assertKept(String text, List<String> comments) {
		String written = write(read(text));
		for (String comment : comments) {
			assertTrue(written.contains("# " + comment), comment + " lost from\n" + written);
		}
		assertEquals(written, write(read(written)), "a second write changes\n" + written);
	}

	@Test
	public void testACommentClosingAnInlineTableIsKept() {
		assertKept("pt = { x = 1 }\n\n# floating\n\nk = 2\n", List.of("floating"));
		assertKept("pt = { x = 1 }\n\n# floating\n\n[t]\nk = 2\n", List.of("floating"));
	}

	@Test
	public void testTheCommentsInsideAnArrayOfInlineTablesAreKept() {
		assertKept("arr = [ # c\n  { a = 1 }, # d\n]\n", List.of("c", "d"));
	}

	@Test
	public void testEveryPositionOfATableIsWritten() {
		CommentedConfig config = CommentedConfig.inMemory();
		config.set("t.k", 1);
		config.set("next", 2);
		config.setComment("t", "before key");
		CommentLayout layout = config.getCommentLayout();
		layout.setComment("t", CommentTarget.KEY, CommentPosition.INLINE, "key inline");
		layout.setComment("t", CommentTarget.KEY, CommentPosition.AFTER, "after key");
		layout.setComment("t", CommentTarget.VALUE, CommentPosition.BEFORE, "before value");
		layout.setComment("t", CommentTarget.VALUE, CommentPosition.INLINE, "value inline");
		layout.setComment("t", CommentTarget.VALUE, CommentPosition.AFTER, "after value");

		String written = write(config);

		assertEquals("next = 2\n\n# before key\n# after key\n# before value\n# after value\n"
				+ "[t] # key inline # value inline\n\tk = 1\n", written);
		assertEquals(written, write(read(written)));
	}

	/**
	 * A table that holds only sub-tables is not written, its header being redundant, unless it has
	 * a comment: the end of the line of its header is one.
	 */
	@Test
	public void testTheEndOfLineCommentOfATableOfSubTablesIsKept() {
		assertEquals("[a] # note\n\n\t[a.b]\n\t\tk = 1\n",
				write(read("[a] # note\n[a.b]\nk = 1\n")));
		assertKept("[a] # note\n[a.b]\nk = 1\n", List.of("note"));
		assertKept("[a] # note\n[[a.b]]\nk = 1\n", List.of("note"));
		assertKept("nested = { in = { deep = [1,2] } } # c\n", List.of("c"));
	}

	/**
	 * A list that mixes values and sections is written on one line, where TOML has no place for a
	 * comment: the comments of its sections, as a configuration read in YAML keeps them, are folded
	 * above the entry, in the order of the file.
	 */
	@Test
	public void testTheCommentsOfTheSectionsOfAnArrayWrittenOnOneLineAreFoldedAboveIt() {
		CommentedConfig config = CommentedConfig.inMemory();
		CommentedConfig section = config.createSubConfig();
		section.set("k", 1);
		section.setComment("k", "above k");
		CommentLayout layout = section.getCommentLayout();
		layout.setComment("k", CommentTarget.KEY, CommentPosition.INLINE, "key inline");
		layout.setComment("k", CommentTarget.VALUE, CommentPosition.AFTER, "after k");
		layout.setFooterComment("end of section");
		config.set("mixed", List.of(0, section));

		String written = write(config);

		assertEquals("# above k\n# key inline\n# after k\n# end of section\n"
				+ "mixed = [0, {k = 1}]\n", written);
		assertEquals(written, write(read(written)));
	}

	/** The comment after the key of a simple entry, read in YAML, is written below the entry. */
	@Test
	public void testTheCommentAfterTheKeyOfASimpleEntryIsWrittenBelowIt() {
		CommentedConfig config = CommentedConfig.inMemory();
		config.set("a", 1);
		config.set("b", 2);
		config.getCommentLayout().setComment("a", CommentTarget.KEY, CommentPosition.AFTER,
				"after a");

		String written = write(config);

		assertEquals("a = 1\n# after a\n\nb = 2\n", written);
		assertEquals(written, write(read(written)));
	}

	/**
	 * A writer that does not hide the redundant levels writes the header of a table that only holds
	 * sub-tables, with the comment above the sub-table.
	 */
	@Test
	public void testATableOfSubTablesKeepsItsHeaderWhenTheLevelsAreNotHidden() {
		TomlWriter writer = new TomlWriter();
		writer.setHideRedundantLevels(false);
		CommentedConfig config = read("[a]\n# above b\n[a.b]\nk = 1\n");

		String written = writer.writeToString(config);

		assertEquals("[a]\n\n\t# above b\n\t[a.b]\n\t\tk = 1\n", written);
		assertEquals(written, writer.writeToString(read(written)));
	}
}
