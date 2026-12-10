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
}
