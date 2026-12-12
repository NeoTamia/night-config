package re.neotamia.nightconfig.yaml;

import org.junit.jupiter.api.Test;
import org.snakeyaml.engine.v2.api.Dump;
import org.snakeyaml.engine.v2.api.DumpSettings;
import re.neotamia.nightconfig.core.CommentedConfig;

import java.io.StringReader;
import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A format built from its own {@link DumpSettings} writes with them: the document markers it asks for
 * are written, and a dump that does not write comments still keeps the header of the file.
 *
 * @author NeoTamia
 */
public class YamlDumpSettingsTest {

	private static final String TEXT = "# h\n\na: 1\n";

	private static String write(DumpSettings settings) {
		return write(settings, TEXT);
	}

	private static String write(DumpSettings settings, String text) {
		YamlFormat format = YamlFormat.configuredInstance(YamlFormat.LOAD_SETTINGS, settings);
		CommentedConfig config = format.createParser().parse(new StringReader(text));
		return format.createWriter().writeToString(config);
	}

	@Test
	public void testTheDocumentMarkersAreWrittenWhenTheSettingsAskForThem() {
		String written = write(DumpSettings.builder()
				.setDefaultFlowStyle(YamlFormat.DUMP_SETTINGS.getDefaultFlowStyle())
				.setIndent(2)
				.setIndicatorIndent(2)
				.setIndentWithIndicator(true)
				.setExplicitStart(true)
				.setExplicitEnd(true)
				.build());

		assertTrue(written.contains("---"), written);
		assertTrue(written.endsWith("...\n"), written);
		assertTrue(written.contains("# h"), written);
	}

	/** The directives of the settings are written, as the engine writes them. */
	@Test
	public void testTheDirectivesOfTheSettingsAreWritten() {
		DumpSettings settings = DumpSettings.builder()
				.setDefaultFlowStyle(YamlFormat.DUMP_SETTINGS.getDefaultFlowStyle())
				.setIndent(2)
				.setIndicatorIndent(2)
				.setIndentWithIndicator(true)
				.setDumpComments(true)
				.setYamlDirective(java.util.Optional.of(
						new org.snakeyaml.engine.v2.common.SpecVersion(1, 2)))
				.setTagDirective(java.util.Map.of("!e!", "tag:example.com,2000:"))
				.build();

		String written = write(settings, "a: 1 # c\n");
		String dumped = new YamlWriter(new Dump(settings)).writeToString(
				YamlFormat.defaultInstance().createParser().parse(new StringReader("a: 1\n")));

		assertEquals("%YAML 1.2\n%TAG !e! tag:example.com,2000:\n---\na: 1 # c\n", written);
		assertTrue(dumped.startsWith("%YAML 1.2\n%TAG !e! tag:example.com,2000:\n---\n"), dumped);
	}

	@Test
	public void testTheHeaderIsWrittenAboveTheDocumentMarker() {
		// the writer that produces the events is the one that writes the comments of the layout
		String written = write(DumpSettings.builder()
				.setDefaultFlowStyle(YamlFormat.DUMP_SETTINGS.getDefaultFlowStyle())
				.setIndent(2)
				.setIndicatorIndent(2)
				.setIndentWithIndicator(true)
				.setExplicitStart(true)
				.setDumpComments(true)
				.build());

		// the marker opens the document: the header of the file comes before it
		assertEquals("# h\n\n---\na: 1\n", written);
	}

	@Test
	public void testTheHeaderOfADumpThatWritesNoCommentIsAlsoAboveTheMarker() {
		String written = write(DumpSettings.builder()
				.setDefaultFlowStyle(YamlFormat.DUMP_SETTINGS.getDefaultFlowStyle())
				.setIndent(2)
				.setIndicatorIndent(2)
				.setIndentWithIndicator(true)
				.setExplicitStart(true)
				.setDumpComments(false)
				.build());

		assertEquals("# h\n\n---\na: 1\n", written);
	}

	@Test
	public void testADumpThatWritesNoCommentKeepsTheHeader() {
		String written = write(DumpSettings.builder()
				.setDefaultFlowStyle(YamlFormat.DUMP_SETTINGS.getDefaultFlowStyle())
				.setIndent(2)
				.setIndicatorIndent(2)
				.setIndentWithIndicator(true)
				.setDumpComments(false)
				.build());

		assertEquals("# h\n\na: 1\n", written);
	}

	@Test
	public void testTheDocumentMarkersAreReadBack() {
		String written = write(DumpSettings.builder()
				.setDefaultFlowStyle(YamlFormat.DUMP_SETTINGS.getDefaultFlowStyle())
				.setIndent(2)
				.setIndicatorIndent(2)
				.setIndentWithIndicator(true)
				.setExplicitStart(true)
				.setExplicitEnd(true)
				.build());

		CommentedConfig config = YamlFormat.defaultInstance().createParser()
				.parse(new StringReader(written));

		// the marker and the space that follows it are not part of the text
		assertEquals("h", config.getHeaderComment());
		assertEquals(1, config.getInt("a"));
	}

	@Test
	public void testAWriterBuiltFromADumpDoesNotWriteTheCommentsOfTheLayout() {
		// a Dump does not expose its settings, so such a writer dumps the node graph and leaves the
		// positions of the layout alone
		CommentedConfig config = YamlFormat.defaultInstance().createParser()
				.parse(new StringReader("a: 1\n\n# eof\n"));
		StringWriter out = new StringWriter();
		new YamlWriter(new Dump(YamlFormat.DUMP_SETTINGS)).write(config, out);

		assertEquals("a: 1\n", out.toString());
		assertEquals("eof", config.getCommentLayout().getFooterComment());
	}

	/**
	 * A canonical dump writes no comment event but the ones of the node graph: the configuration is
	 * dumped as origin/dev dumped it, the comments of the layout are not written.
	 */
	@Test
	public void testACanonicalDumpWritesTheDocumentAsOriginDevDid() {
		String written = write(DumpSettings.builder().setCanonical(true).setDumpComments(true)
				.build(), "# h\n\n# k\na: 1 # c\n\nb: 2\n# eof\n");

		assertEquals("# h\n\n---\n!!map {\n  # k\n  ? !!str \"a\"\n  : !!int \"1\",\n"
				+ "  ? !!str \"b\"\n  : !!int \"2\",\n}\n", written);
	}

	/**
	 * The engine reads a comment line aligned with the end of line comment above it as its
	 * continuation, and fails when a blank line separates them. With an indentation of more than
	 * two columns, the comment above the first key of a section can be aligned with the one at the
	 * end of the line of the key of the section: the blank lines between them are not written.
	 */
	@Test
	public void testACommentAlignedWithTheCommentOfTheLineAboveIsReadBack() {
		DumpSettings settings = DumpSettings.builder()
				.setDefaultFlowStyle(YamlFormat.DUMP_SETTINGS.getDefaultFlowStyle())
				.setIndent(4)
				.setIndicatorIndent(2)
				.setIndentWithIndicator(true)
				.setDumpComments(true)
				.build();
		YamlFormat format = YamlFormat.configuredInstance(YamlFormat.LOAD_SETTINGS, settings);
		CommentedConfig config = YamlFormat.defaultInstance().createParser()
				.parse(new StringReader("k0: # x\n\n  # c\n  k3: 1\n"));

		String written = format.createWriter().writeToString(config);

		assertEquals("k0: # x\n    # c\n    k3: 1\n", written);
		CommentedConfig reread = format.createParser().parse(new StringReader(written));
		assertEquals(written, format.createWriter().writeToString(reread));
	}

	/**
	 * A key longer than the indentation less two columns puts the comment of its line to the right
	 * of the first key of its section: the two cannot be aligned, and the blank lines between them
	 * are written.
	 */
	@Test
	public void testTheBlankLinesBelowTheCommentOfTheLineOfALongKeyAreKept() {
		DumpSettings settings = DumpSettings.builder()
				.setDefaultFlowStyle(YamlFormat.DUMP_SETTINGS.getDefaultFlowStyle())
				.setIndent(4)
				.setIndicatorIndent(2)
				.setIndentWithIndicator(true)
				.setDumpComments(true)
				.build();
		YamlFormat format = YamlFormat.configuredInstance(YamlFormat.LOAD_SETTINGS, settings);
		CommentedConfig config = YamlFormat.defaultInstance().createParser()
				.parse(new StringReader("simple: # ki\n\n  # c\n  a: 1\n"));

		String written = format.createWriter().writeToString(config);

		assertEquals("simple: # ki\n\n    # c\n    a: 1\n", written);
		CommentedConfig reread = format.createParser().parse(new StringReader(written));
		assertEquals(1, reread.<CommentedConfig>get("simple").getCommentLayout()
				.getBlankLinesBefore("a"));
		assertEquals(written, format.createWriter().writeToString(reread));
	}

	/**
	 * The engine counts the columns of a line in code points: a key outside the basic plane is one
	 * column long, and the comment of the first key of its section can be aligned with the one of
	 * its line, so the blank lines between them are not written.
	 */
	@Test
	public void testAKeyOutsideTheBasicPlaneIsMeasuredInCodePoints() {
		String[][] cases = {{"\uD83D\uDE00", "3"}, {"\uD83D\uDE00a", "4"},
				{"\uD83D\uDE00\uD83D\uDE00", "4"}, {"a\uD83D\uDE00b", "5"}};
		for (String[] c : cases) {
			int indent = Integer.parseInt(c[1]);
			DumpSettings settings = DumpSettings.builder()
					.setDefaultFlowStyle(YamlFormat.DUMP_SETTINGS.getDefaultFlowStyle())
					.setIndent(indent)
					.setIndicatorIndent(2)
					.setIndentWithIndicator(true)
					.setDumpComments(true)
					.build();
			YamlFormat format = YamlFormat.configuredInstance(YamlFormat.LOAD_SETTINGS, settings);
			CommentedConfig config = YamlFormat.defaultInstance().createParser()
					.parse(new StringReader(c[0] + ": # ki\n\n  # c\n  a: 1\n"));

			String written = format.createWriter().writeToString(config);

			String pad = " ".repeat(indent);
			assertEquals(c[0] + ": # ki\n" + pad + "# c\n" + pad + "a: 1\n", written);
			CommentedConfig reread = format.createParser().parse(new StringReader(written));
			assertEquals(written, format.createWriter().writeToString(reread));
		}
	}

	/**
	 * A key that holds a byte order mark is written between double quotes: the engine drops that
	 * character at the start of the text only, and the key is read back whole wherever it is. The
	 * quotes count in the columns of its line: the blank lines below its end of line comment are
	 * written when the comment of the first key of its section cannot be aligned with it.
	 */
	@Test
	public void testAKeyWithAByteOrderMarkIsReadBackWhole() {
		for (String key : new String[] {"\uFEFFa", "a\uFEFF", "\uFEFF"}) {
			for (boolean first : new boolean[] {true, false}) {
				for (int indent = 2; indent <= 6; indent++) {
					DumpSettings settings = DumpSettings.builder()
							.setDefaultFlowStyle(YamlFormat.DUMP_SETTINGS.getDefaultFlowStyle())
							.setIndent(indent)
							.setIndicatorIndent(2)
							.setIndentWithIndicator(true)
							.setDumpComments(true)
							.build();
					YamlFormat format =
							YamlFormat.configuredInstance(YamlFormat.LOAD_SETTINGS, settings);
					CommentedConfig config = CommentedConfig.inMemory();
					if (!first) {
						config.set("first", 0);
					}
					CommentedConfig section = config.createSubConfig();
					section.set("a", 1);
					section.setComment("a", "c");
					section.getCommentLayout().setBlankLinesBefore("a", 1);
					config.set(java.util.List.of(key), section);
					config.setComment(java.util.List.of(key), "above");
					config.getCommentLayout().setComment(key,
							re.neotamia.nightconfig.core.CommentTarget.KEY,
							re.neotamia.nightconfig.core.CommentPosition.INLINE, "ki");
					String what = key.length() + " " + first + " " + indent;

					String written = format.createWriter().writeToString(config);

					assertTrue(written.contains("\"" + key + "\": # ki\n"), what + ": " + written);
					CommentedConfig reread = format.createParser().parse(new StringReader(written));
					CommentedConfig readSection = reread.get(java.util.List.of(key));
					assertEquals(1, readSection.<Integer>get("a"), what);
					assertEquals("c", readSection.getComment("a"), what);
					assertEquals("above", reread.getComment(java.util.List.of(key)), what);
					// the quoted key is two code points longer: aligned at indent length + 2
					int expectedBlankLines = key.length() + 4 <= indent ? 0 : 1;
					assertEquals(expectedBlankLines,
							readSection.getCommentLayout().getBlankLinesBefore("a"), what);
					assertEquals(written, format.createWriter().writeToString(reread), what);
				}
			}
		}
	}

	/** A key with a byte order mark as the first line of the document is read back whole. */
	@Test
	public void testAFirstKeyWithAByteOrderMarkIsReadBackWhole() {
		for (String key : new String[] {"\uFEFFa", "\uFEFF"}) {
			CommentedConfig config = CommentedConfig.inMemory();
			config.set(java.util.List.of(key), 1);

			String written = new YamlWriter().writeToString(config);

			assertEquals("\"" + key + "\": 1\n", written);
			CommentedConfig reread = new YamlParser().parse(new StringReader(written));
			assertEquals(1, reread.size());
			assertEquals(1, reread.<Integer>get(java.util.List.of(key)));
			assertEquals(written, new YamlWriter().writeToString(reread));
		}
	}

	/** Without a comment between them, the blank lines below the line of a section are kept. */
	@Test
	public void testTheBlankLinesBelowTheCommentOfTheLineOfASectionAreKeptWithoutAComment() {
		DumpSettings settings = DumpSettings.builder()
				.setDefaultFlowStyle(YamlFormat.DUMP_SETTINGS.getDefaultFlowStyle())
				.setIndent(4)
				.setIndicatorIndent(2)
				.setIndentWithIndicator(true)
				.setDumpComments(true)
				.build();
		YamlFormat format = YamlFormat.configuredInstance(YamlFormat.LOAD_SETTINGS, settings);
		CommentedConfig config = YamlFormat.defaultInstance().createParser()
				.parse(new StringReader("k0: # x\n\n  k3: 1\n"));

		String written = format.createWriter().writeToString(config);

		assertEquals("k0: # x\n\n    k3: 1\n", written);
		CommentedConfig reread = format.createParser().parse(new StringReader(written));
		assertEquals(written, format.createWriter().writeToString(reread));
	}

	/** A header that holds only spaces is no header, in a dump that writes no comment too. */
	@Test
	public void testADumpThatWritesNoCommentDropsAHeaderOfSpaces() {
		CommentedConfig config = CommentedConfig.inMemory();
		config.set("a", 1);
		config.setHeaderComment("   ");
		YamlFormat format = YamlFormat.configuredInstance(YamlFormat.LOAD_SETTINGS,
				DumpSettings.builder()
						.setDefaultFlowStyle(YamlFormat.DUMP_SETTINGS.getDefaultFlowStyle())
						.setDumpComments(false)
						.build());

		assertEquals("a: 1\n", format.createWriter().writeToString(config));
	}

	/**
	 * The failsafe schema builds no number: a floating point number or a big integer, which the
	 * writer checks by reading it back, is written as its text, and an integer with its tag, as the
	 * engine does.
	 */
	@Test
	public void testTheFailsafeSchemaWritesTheNumbersItCannotReadBackAsTheirText() {
		CommentedConfig config = CommentedConfig.inMemory();
		config.set("d", 1.5);
		config.set("f", 2.5f);
		config.set("big", new java.math.BigInteger("123456789012345678901"));
		config.set("nan", Double.NaN);
		config.set("i", 3);
		config.setComment("d", "c");
		YamlFormat format = YamlFormat.configuredInstance(YamlFormat.LOAD_SETTINGS,
				DumpSettings.builder()
						.setDefaultFlowStyle(YamlFormat.DUMP_SETTINGS.getDefaultFlowStyle())
						.setDumpComments(true)
						.setSchema(new org.snakeyaml.engine.v2.schema.FailsafeSchema())
						.build());

		assertEquals("# c\nd: 1.5\nf: 2.5\nbig: 123456789012345678901\nnan: NaN\ni: !!int '3'\n",
				format.createWriter().writeToString(config));
	}
}
