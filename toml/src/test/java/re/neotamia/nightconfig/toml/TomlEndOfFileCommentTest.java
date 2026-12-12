package re.neotamia.nightconfig.toml;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentedConfig;

import java.io.StringReader;
import java.util.List;
import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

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
	public void testABlankLineInsideTheRootFooterIsKept() {
		String text = "a = 1\n\n# eof 1\n\n# eof 2\n";

		CommentedConfig config = read(text);

		assertEquals("eof 1\n\neof 2", config.getCommentLayout().getFooterComment());
		String written = write(config);
		assertEquals("a = 1\n\n# eof 1\n#\n# eof 2\n", written);
		assertEquals(written, write(read(written)));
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
	public void testACommentAboveTheFirstTableIsNotMovedToTheEndOfTheFile() {
		String text = "x = 1\n# about x\n\n# about t\n[t]\ny = 1\n";

		assertEquals("x = 1\n# about x\n\n# about t\n[t]\n\ty = 1\n", write(read(text)));
	}

	@Test
	public void testSeveralBlocksAboveTheFirstTableAreStable() {
		String text = "x = 1\n# about x\n\n# about y\n\n# about t\n[t]\ny = 1\n";
		String written = write(read(text));

		assertEquals("x = 1\n# about x\n# about y\n\n# about t\n[t]\n\ty = 1\n", written);
		assertEquals(written, write(read(written)));
	}

	@Test
	public void testTheBlocksBetweenTheHeaderAndTheFirstTableAllSurvive() {
		// the root has no entry yet: a block that would close it is the comment before the key of
		// the table that follows, in the order of the file (data-model § 4, rule 4)
		String text = "# header\n\n# orphan\n\n# orphan2\n\n[a]\nx = 1\n";

		CommentedConfig config = read(text);
		String written = write(config);

		assertEquals("header", config.getHeaderComment());
		assertEquals("orphan\norphan2", config.getComment("a"));
		assertEquals("# header\n\n# orphan\n# orphan2\n[a]\n\tx = 1\n", written);
		assertEquals(written, write(read(written)));
	}

	@Test
	public void testThreeBlocksBetweenTheHeaderAndTheFirstTableAllSurvive() {
		String text = "# header\n\n# one\n\n# two\n\n# three\n\n[a]\nx = 1\n";

		CommentedConfig config = read(text);
		String written = write(config);

		assertEquals("header", config.getHeaderComment());
		assertEquals("one\ntwo\nthree", config.getComment("a"));
		assertEquals("# header\n\n# one\n# two\n# three\n[a]\n\tx = 1\n", written);
		assertEquals(written, write(read(written)));
	}

	@Test
	public void testTheBlocksBeforeTheFirstTableAfterLeadingBlankLinesAllSurvive() {
		// blank lines at the start of the file are not a separator: the first block is still the
		// header, as in YAML, and the root has no entry
		String text = "\n# one\n\n# two\n\n[a]\nx = 1\n";

		CommentedConfig config = read(text);
		String written = write(config);

		assertEquals("one", config.getHeaderComment().strip());
		assertEquals("two", config.getComment("a").strip());
		assertEquals(written, write(read(written)));
	}

	@Test
	public void testTheRootFooterOfAFileThatOnlyHasTablesIsWrittenOnce() {
		String text = "# header\n\n# about a\n[a]\nx = 1\n\n# root footer\n";

		String written = write(read(text));

		assertEquals("# header\n\n# about a\n[a]\n\tx = 1\n\n# root footer\n", written);
	}

	@Test
	public void testTheFooterOfATableWithSubTablesFollowsItsLastEntry() {
		String text = "top = 1\n\n[section]\nfirst = 1\n# end of section\n\n"
				+ "[section.nested]\ninner = 1\n";

		assertEquals("top = 1\n\n[section]\n\tfirst = 1\n\t# end of section\n\n"
				+ "\t[section.nested]\n\t\tinner = 1\n", write(read(text)));
	}

	@Test
	public void testTheFooterOfATableWithoutEntryGoesAboveItsFirstSubTable() {
		// "{ }" is an inline table: it has no line of its own for a footer
		String text = "top = 1\n\n[section]\nfirst = 1\n\n[section.nested]\ninner = 1\n";

		assertEquals("top = 1\n\n[section]\n\tfirst = 1\n\n\t[section.nested]\n\t\tinner = 1\n",
				write(read(text)));
	}

	@Test
	public void testAnEmptiedTableKeepsItsFooter() {
		CommentedConfig config = read("[sec]\na = 1\n# sec footer\n\n[other]\nb = 2\n");
		config.remove(List.of("sec", "a"));

		String written = write(config);

		assertEquals("[sec]\n\t# sec footer\n\n[other]\n\tb = 2\n", written);
		assertEquals(written, write(read(written)));
	}

	@Test
	public void testABlankLineBetweenACommentAndItsKeyIsKeptAboveTheComment() {
		String text = "[server]\n# about\n\nport = 1\n";

		String written = write(read(text));

		assertEquals("[server]\n\n\t# about\n\tport = 1\n", written);
		assertEquals(written, write(read(written)));
	}

	@Test
	public void testTheBlockAboveASiblingTableIsTheFooterOfTheTableItCloses() {
		String text = "[a]\nx = 1\n\n# footer a\n\n[b]\ny = 1\n";

		assertEquals("[a]\n\tx = 1\n\n\t# footer a\n\n[b]\n\ty = 1\n", write(read(text)));
	}

	@Test
	public void testAFooterSetOnAFileWithoutTableHasNoBlankLineAdded() {
		CommentedConfig config = CommentedConfig.inMemory();
		config.set("x", 1);
		config.getCommentLayout().setFooterComment("root footer");

		assertEquals("x = 1\n# root footer\n", write(config));
	}

	@Test
	public void testTheFooterOfATableWithoutEntryKeepsABlankLineFromItsHeader() {
		// the table has no entry of its own: a blank line above its footer keeps the comment from
		// being read back as the comment of the sub-table that follows
		String text = "# about a\n[a]\n# footer a\n\n[a.b]\nx = 1\n";

		String written = write(read(text));

		assertEquals("# about a\n[a]\n\n\t# footer a\n\n\t[a.b]\n\t\tx = 1\n", written);
		CommentedConfig section = read(written).get("a");
		assertEquals("footer a", section.getCommentLayout().getFooterComment());
		assertEquals(written, write(read(written)));
	}

	@Test
	public void testTheFooterOfATableThatOnlyHoldsSubTablesGoesRightAboveThem() {
		// a table without comment and without entry is not written: its footer goes above the first
		// table it holds, which is what tells it apart from the footer of that table
		String text = "[a]\n# footer a\n\n[a.b]\nx = 1\n";

		String written = write(read(text));

		assertEquals("\t# footer a\n\t[a.b]\n\t\tx = 1\n", written);
		assertEquals(written, write(read(written)));
	}

	@Test
	public void testTheRootFooterOfAFileThatEndsWithAnArrayOfTablesKeepsABlankLine() {
		CommentedConfig config = CommentedConfig.inMemory();
		config.set("x", 1);
		CommentedConfig element = config.createSubConfig();
		element.set("y", 1);
		config.set("a", List.of(element));
		config.getCommentLayout().setFooterComment("root footer");

		String written = write(config);

		assertEquals("x = 1\n[[a]]\n\ty = 1\n\n# root footer\n", written);
		// the blank line keeps the footer from being read back as the footer of the last element
		assertEquals("root footer", read(written).getCommentLayout().getFooterComment());
	}

	@Test
	public void testTheRootFooterAfterAnEmptyArrayKeepsItsBlankLines() {
		String text = "a = []\n\n# eof\n";
		CommentedConfig config = read(text);

		assertEquals("eof", config.getCommentLayout().getFooterComment());
		assertEquals(text, write(config));
	}

	@Test
	public void testTheFooterOfAConfigWithoutEntryIsWrittenWithItsBlankLines() {
		CommentedConfig config = CommentedConfig.inMemory();
		config.getCommentLayout().setFooterComment("only a footer");
		config.getCommentLayout().setBlankLinesBeforeFooter(2);

		String written = write(config);

		// as in YAML: the parser counts the blank lines at the top of a file of comments only
		assertEquals("\n\n# only a footer\n", written);
		CommentedConfig read = read(written);
		assertEquals(2, read.getCommentLayout().getBlankLinesBeforeFooter());
		assertEquals(written, write(read));
	}

	/**
	 * A footer made only of bare markers is dropped, like such a header (data-model § 4, 6 bis).
	 */
	@Test
	public void testAFooterOfATableMadeOnlyOfBareMarkersIsDropped() {
		CommentedConfig config = read("[t]\nx = 1\n  #\n  #\n");

		assertNull(config.<CommentedConfig>get("t").getCommentLayout().getFooterComment());
		assertEquals("[t]\n\tx = 1\n", write(config));
	}

	/**
	 * In a file of comments only, the blank line after the header is the one the writer writes with
	 * it (data-model § 4, rule 1): the footer counts the blank lines below it, as in YAML.
	 */
	@Test
	public void testTheFooterBelowAHeaderCountsTheBlankLinesBelowTheOneOfTheHeader() {
		for (int blankLines = 0; blankLines <= 3; blankLines++) {
			CommentedConfig config = CommentedConfig.inMemory();
			config.setHeaderComment("h");
			config.getCommentLayout().setFooterComment("f");
			config.getCommentLayout().setBlankLinesBeforeFooter(blankLines);

			String written = write(config);

			assertEquals("# h\n" + "\n".repeat(blankLines + 1) + "# f\n", written);
			CommentedConfig read = read(written);
			assertEquals("h", read.getHeaderComment());
			assertEquals("f", read.getCommentLayout().getFooterComment());
			assertEquals(blankLines, read.getCommentLayout().getBlankLinesBeforeFooter());
		}
	}

	/** Without a blank line between them, the two blocks are one: the footer, as in YAML. */
	@Test
	public void testAHeaderGluedToTheFooterIsPartOfTheFooter() {
		CommentedConfig config = read("# h\n# f\n");

		assertNull(config.getHeaderComment());
		assertEquals("h\nf", config.getCommentLayout().getFooterComment());
		assertEquals(0, config.getCommentLayout().getBlankLinesBeforeFooter());
		assertEquals("# h\n# f\n", write(config));
	}
}
