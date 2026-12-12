package re.neotamia.nightconfig.yaml;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentTarget;
import re.neotamia.nightconfig.core.CommentPosition;
import re.neotamia.nightconfig.core.CommentLayout;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.ConfigComments;
import re.neotamia.sharedtests.CommentCorpus;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Round-trip of the comment corpus, in YAML: writing what was read gives the expected file, and
 * writing that expected file gives it back unchanged.
 *
 * @author NeoTamia
 */
public class CommentRoundTripTest {
	private static final String EXTENSION = "yaml";
	private static final List<String> CASES = List.of("header", "above-inline",
			"key-value-positions", "multiline-values", "inline-collections", "footers",
			"blank-lines", "lists", "list-of-sections", "mixed-list",
			"mixed-list-empty");

	/**
	 * The cases whose list is changed by the test before writing: the input is the one of
	 * {@code lists}, so they are only stable once written.
	 */
	private static final List<String> CHANGED_CASES = List.of("lists-changed");

	/**
	 * The cases whose layout is set by the test before writing, because no file of the format states
	 * it: the input is read, the comments are set by program, then written.
	 */
	private static final List<String> PROGRAM_CASES = List.of("list-positions", "section-positions");

	private static CommentedConfig read(String text) {
		return new YamlParser().parse(new StringReader(text));
	}

	private static String write(CommentedConfig config) {
		StringWriter out = new StringWriter();
		new YamlWriter().write(config, out);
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
		List<String> stableCases = new ArrayList<>(CASES);
		stableCases.addAll(CHANGED_CASES);
		stableCases.addAll(PROGRAM_CASES);
		for (String caseName : stableCases) {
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
	public void testEveryPositionIsReadBack() {
		CommentedConfig config = read(CommentCorpus.input("above-inline", EXTENSION));
		CommentLayout layout = config.getCommentLayout();
		assertNotNull(layout);

		assertEquals("before the first key\non two lines", config.getComment("first"));
		assertEquals("inline first",
				layout.getComment("first", CommentTarget.VALUE, CommentPosition.INLINE));
		assertEquals("above the section", config.getComment("server"));
		assertEquals("inline section",
				layout.getComment("server", CommentTarget.KEY, CommentPosition.INLINE));
		assertEquals("above the host", config.getComment("server.host"));
		assertEquals("inline host", ConfigComments.getComment(config, "server.host",
				CommentTarget.VALUE, CommentPosition.INLINE));
	}

	@Test
	public void testWritingAChangedListFoldsTheItemComments() {
		assertEquals(CommentCorpus.expected("lists-changed", EXTENSION), write(readChangedList()));
	}

	@Test
	public void testTheFoldedListIsStable() {
		String written = write(readChangedList());

		assertEquals(written, write(read(written)));
	}

	/**
	 * A comment placed between the key and the first item of a block sequence is read back on item 0,
	 * so "after the key" and "before the value" of that entry are written above the key, after its
	 * before-key comment: the position moves once, then the file is stable.
	 */
	@Test
	public void testThePositionsOfABlockSequenceAreWrittenAboveTheKey() {
		CommentedConfig config = read(CommentCorpus.input("list-positions", EXTENSION));
		CommentLayout layout = config.getCommentLayout();
		assertNotNull(layout);
		layout.setComment("items", CommentTarget.KEY, CommentPosition.AFTER, "after the key");
		layout.setComment("items", CommentTarget.VALUE, CommentPosition.BEFORE, "before the value");

		String written = write(config);

		assertEquals(CommentCorpus.expected("list-positions", EXTENSION), written);
		assertEquals("above items\nafter the key\nbefore the value", read(written).getComment("items"));
	}

	/**
	 * A comment line placed between "section:" and its first key is read back on that first key, so
	 * "after the key" of an entry whose value is a section is written above the key, after its
	 * before-key comment: the position moves once, then the file is stable. The comment written by
	 * hand above the first key of the section stays there.
	 */
	@Test
	public void testTheAfterKeyOfASectionIsWrittenAboveTheKey() {
		CommentedConfig config = read(CommentCorpus.input("section-positions", EXTENSION));
		CommentLayout layout = config.getCommentLayout();
		assertNotNull(layout);
		layout.setComment("section", CommentTarget.KEY, CommentPosition.AFTER, "after the key");

		String written = write(config);

		assertEquals(CommentCorpus.expected("section-positions", EXTENSION), written);
		CommentedConfig reread = read(written);
		assertEquals("above section\nafter the key", reread.getComment("section"));
		assertEquals("above the host", reread.getComment("section.host"));
		assertEquals(written, write(reread));
	}

	@Test
	public void testTheFooterIsReadBack() {
		CommentedConfig config = read(CommentCorpus.input("footers", EXTENSION));
		CommentLayout layout = config.getCommentLayout();
		assertNotNull(layout);

		assertEquals("end of file", layout.getFooterComment());
		CommentedConfig section = config.getRaw(List.of("section"));
		assertEquals("end of section", section.getCommentLayout().getFooterComment());
		CommentedConfig nested = section.getRaw(List.of("nested"));
		assertEquals("end of nested", nested.getCommentLayout().getFooterComment());
	}

	@Test
	public void testTheCommentsOfANestedListAreFoldedAboveTheirItem() {
		String text = "matrix:\n  - [1, 2] # row\n  - - 3 # nested\n    - 4\n";

		String written = write(read(text));

		// a collection has no line of its own to carry a comment: the text is kept above its item
		assertTrue(written.contains("# row"), written);
		assertTrue(written.contains("# nested"), written);
		assertEquals(written, write(read(written)));
	}

	@Test
	public void testAnIndentedCommentAboveAKeyIsNotTheFooterOfAClosedSection() {
		String text = "a:\n  b: 1\nc: 2\n  # above x\nx: 1\n";

		String written = write(read(text));

		assertEquals("a:\n  b: 1\nc: 2\n# above x\nx: 1\n", written);
		assertEquals(written, write(read(written)));
	}

	@Test
	public void testTheBlankLinesAreCounted() {
		CommentedConfig config = read(CommentCorpus.input("blank-lines", EXTENSION));
		CommentLayout layout = config.getCommentLayout();
		assertNotNull(layout);

		assertEquals(0, layout.getBlankLinesBefore("first"));
		assertEquals(0, layout.getBlankLinesBefore("second"));
		assertEquals(1, layout.getBlankLinesBefore("third"));
		assertEquals(2, layout.getBlankLinesBefore("section"));
	}
}
