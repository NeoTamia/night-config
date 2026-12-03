package re.neotamia.nightconfig.toml;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentTarget;
import re.neotamia.nightconfig.core.CommentPosition;
import re.neotamia.nightconfig.core.CommentLayout;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.ConfigComments;
import re.neotamia.sharedtests.CommentCorpus;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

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
			"blank-lines", "lists", "toml-merge");

	private static CommentedConfig read(String text) {
		return new TomlParser().parse(new StringReader(text));
	}

	private static String write(CommentedConfig config) {
		StringWriter out = new StringWriter();
		new TomlWriter().write(config, out);
		return out.toString();
	}

	/** Reads the case of the list that was changed since it was read. */
	private static CommentedConfig readChangedList() {
		CommentedConfig config = read(CommentCorpus.input("lists-changed", EXTENSION));
		List<Object> list = config.get("list");
		list.remove(0);
		list.add(3);
		return config;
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
			assertEquals(expected,
				write(read(expected)), "writing the expected file of " + caseName);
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

		assertEquals("above the host", config.getComment("server.host"));
		assertEquals("inline host", ConfigComments.getComment(config, "server.host",
				CommentTarget.VALUE, CommentPosition.INLINE));
		// the text is kept after the "#" and the single optional space
		assertEquals("two # hashes and  inner spaces", config.getComment("server.port"));
	}

	@Test
	public void testWritingAChangedListFoldsTheItemComments() {
		assertEquals(CommentCorpus.expected("lists-changed", EXTENSION), write(readChangedList()));
	}

	@Test
	public void testTheTwinPositionsAreReadBackMerged() {
		CommentedConfig config = read(CommentCorpus.input("key-value-positions", EXTENSION));

		assertEquals("before the key", config.getComment("scalar"));
		assertEquals("inline value", ConfigComments.getComment(config, "scalar",
				CommentTarget.VALUE, CommentPosition.INLINE));
		// TOML has no distinct key node: the key's own position stays empty
		assertNull(ConfigComments.getComment(config, "scalar", CommentTarget.KEY,
				CommentPosition.INLINE));
	}

	@Test
	public void testTheTwoTwinPositionsAreWrittenOneAfterTheOther() {
		CommentedConfig config = CommentedConfig.inMemory();
		config.set("scalar", 1);
		CommentLayout layout = config.getCommentLayout();
		assertNotNull(layout);
		layout.setComment("scalar", CommentTarget.KEY, CommentPosition.BEFORE, "before the key");
		layout.setComment("scalar", CommentTarget.VALUE, CommentPosition.BEFORE,
				"before the value");

		String written = write(config);

		assertEquals("before the key\nbefore the value\nscalar = 1\n", written);
		// read back, the two lines are one comment before the key
		assertEquals("before the key\nbefore the value",
				read(written).getComment("scalar"));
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
