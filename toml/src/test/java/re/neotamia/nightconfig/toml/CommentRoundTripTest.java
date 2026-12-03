package re.neotamia.nightconfig.toml;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentTarget;
import re.neotamia.nightconfig.core.CommentPosition;
import re.neotamia.nightconfig.core.CommentLayout;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.sharedtests.CommentCorpus;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Round-trip of the comment corpus, in TOML: writing what was read gives the expected file, and
 * writing that expected file gives it back unchanged. TOML carries three of the six positions, the
 * twin ones are written one after the other and read back merged.
 *
 * @author NeoTamia
 */
@Disabled("spec 002: needs the YAML/TOML work, after spec 001")
public class CommentRoundTripTest {
	private static final String EXTENSION = "toml";
	private static final List<String> CASES = List.of("header", "above-inline",
			"key-value-positions", "multiline-values", "inline-collections", "footers",
			"blank-lines", "lists", "lists-changed", "toml-merge");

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
	public void testWritingWhatWasReadGivesTheExpectedFile() {
		for (String caseName : CASES) {
			String input = CommentCorpus.input(caseName, EXTENSION);
			String expected = CommentCorpus.expected(caseName, EXTENSION);
			assertEquals(expected, write(read(input)), "writing the read input of " + caseName);
		}
	}

	@Test
	public void testWritingTheExpectedFileGivesItBack() {
		for (String caseName : CASES) {
			String expected = CommentCorpus.expected(caseName, EXTENSION);
			assertEquals(expected, write(read(expected)), "writing the expected file of " + caseName);
		}
	}

	@Test
	public void testTheHeaderIsWrittenOnce() {
		String written = write(read(CommentCorpus.input("header", EXTENSION)));
		assertEquals(1, count(written, "# file header"));
		assertEquals(1, count(written, "# second header line"));
	}

	@Test
	public void testTheEndOfLineCommentIsNotMergedWithTheOneAbove() {
		CommentedConfig config = read(CommentCorpus.input("above-inline", EXTENSION));
		CommentLayout layout = config.getCommentLayout();
		assertNotNull(layout);

		assertEquals("above the host", config.getComment("server.host"));
		assertEquals("inline host",
				layout.getComment("host", CommentTarget.VALUE, CommentPosition.INLINE));
		// the text is kept after the "#" and the single optional space
		assertEquals("two # hashes and  inner spaces", config.getComment("server.port"));
	}

	@Test
	public void testTheTwinPositionsAreReadBackMerged() {
		CommentedConfig config = read(CommentCorpus.input("key-value-positions", EXTENSION));

		assertEquals("before the key", config.getComment("scalar"));
		assertEquals("inline value", config.getCommentLayout()
				.getComment("scalar", CommentTarget.VALUE, CommentPosition.INLINE));
		// TOML has no distinct key node: the key's own position stays empty
		assertEquals(null, config.getCommentLayout()
				.getComment("scalar", CommentTarget.KEY, CommentPosition.INLINE));
	}

	@Test
	public void testTheTableFooterIsReadBack() {
		CommentedConfig config = read(CommentCorpus.input("footers", EXTENSION));
		CommentLayout layout = config.getCommentLayout();
		assertNotNull(layout);

		assertEquals("end of file", layout.getFooterComment());
		CommentedConfig section = config.getRaw(List.of("section"));
		assertEquals("end of section", section.getCommentLayout().getFooterComment());
	}
}
