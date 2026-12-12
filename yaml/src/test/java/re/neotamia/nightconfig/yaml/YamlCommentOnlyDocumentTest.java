package re.neotamia.nightconfig.yaml;

import org.junit.jupiter.api.Test;
import org.snakeyaml.engine.v2.api.DumpSettings;
import re.neotamia.nightconfig.core.CommentedConfig;

import java.io.StringReader;
import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A YAML document that holds nothing but comments, or nothing at all. The engine composes it as a
 * node of the comment tag, which the parser used to refuse as an unknown tag: it has to read as an
 * empty configuration that keeps the comments, and write the same text back.
 *
 * @author NeoTamia
 */
public class YamlCommentOnlyDocumentTest {

	private static CommentedConfig read(String text) {
		return new YamlParser().parse(new StringReader(text));
	}

	private static String write(CommentedConfig config) {
		StringWriter out = new StringWriter();
		new YamlWriter().write(config, out);
		return out.toString();
	}

	@Test
	public void testADocumentOfCommentsOnlyIsAnEmptyConfig() {
		CommentedConfig config = read("# only\n# comments\n");

		assertTrue(config.isEmpty());
		assertEquals("# only\n# comments\n", write(config));
	}

	@Test
	public void testADocumentOfAHeaderAndAFooterKeepsBoth() {
		CommentedConfig config = read("# header\n\n# footer\n");

		assertTrue(config.isEmpty());
		assertEquals("# header\n\n# footer\n", write(config));
	}

	@Test
	public void testADocumentOfCommentsOnlyIsStable() {
		String written = write(read("# header\n\n# footer\n"));

		assertEquals(written, write(read(written)));
	}

	@Test
	public void testAnEmptyDocumentIsAnEmptyConfig() {
		CommentedConfig config = read("");

		assertTrue(config.isEmpty());
		assertNull(config.getHeaderComment());
		assertNull(config.getCommentLayout().getFooterComment());
	}

	@Test
	public void testADocumentOfBlankLinesIsAnEmptyConfig() {
		CommentedConfig config = read("\n\n\n");

		assertTrue(config.isEmpty());
		assertNull(config.getCommentLayout().getFooterComment());
	}

	@Test
	public void testADocumentOfCommentsOnlyWritesTheMarkersTheSettingsAskFor() {
		// the document has no node to write: the markers are written around the comments' lines
		DumpSettings settings = DumpSettings.builder()
				.setDefaultFlowStyle(YamlFormat.DUMP_SETTINGS.getDefaultFlowStyle())
				.setIndent(2)
				.setIndicatorIndent(2)
				.setIndentWithIndicator(true)
				.setDumpComments(true)
				.setExplicitStart(true)
				.setExplicitEnd(true)
				.build();
		CommentedConfig config = CommentedConfig.inMemory();
		config.setHeaderComment("only header");
		StringWriter out = new StringWriter();
		new YamlWriter(settings).write(config, out);

		assertEquals("# only header\n\n---\n...\n", out.toString());
	}

	@Test
	public void testTheBlankLinesBetweenACommentOnlyDocumentAndItsFooterAreKept() {
		CommentedConfig config = CommentedConfig.inMemory();
		config.getCommentLayout().setFooterComment("only footer");
		config.getCommentLayout().setBlankLinesBeforeFooter(2);

		StringWriter out = new StringWriter();
		new YamlWriter().write(config, out);

		assertEquals("\n\n# only footer\n", out.toString());
	}

	@Test
	public void testADocumentOfAHeaderFollowedByBlankLinesOnlyHasNoFooter() {
		CommentedConfig config = read("# header\n\n\n");

		assertEquals("header", config.getHeaderComment());
		assertNull(config.getCommentLayout().getFooterComment());
		String written = write(config);
		assertEquals("# header\n\n", written);
		assertEquals(written, write(read(written)));
	}

	/**
	 * In a document of comments only, the blank line after the header is the one the writer writes
	 * with it, as in TOML (data-model § 4, rule 1): the footer counts the blank lines below it.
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

	/** Without a blank line between them, the two blocks are one: the footer, as in TOML. */
	@Test
	public void testAHeaderGluedToTheFooterIsPartOfTheFooter() {
		CommentedConfig config = read("# h\n# f\n");

		assertNull(config.getHeaderComment());
		assertEquals("h\nf", config.getCommentLayout().getFooterComment());
		assertEquals(0, config.getCommentLayout().getBlankLinesBeforeFooter());
		assertEquals("# h\n# f\n", write(config));
	}
}
