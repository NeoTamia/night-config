package re.neotamia.nightconfig.yaml;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.io.ParsingException;
import re.neotamia.nightconfig.core.io.ParsingMode;

import java.io.StringReader;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The comments of an entry follow its value: ADD keeps the comments, the blank lines and the
 * comments of the list items of a value it keeps, and drops those of the parsed value with it;
 * MERGE puts the comments of the parsed entry over the ones of the destination, and keeps the ones
 * of the destination where the parsed entry has none.
 *
 * @author NeoTamia
 */
public class YamlParsingModeCommentTest {

	private static String parse(Config destination, String before, String text, ParsingMode mode) {
		new YamlParser().parse(new StringReader(before), destination, ParsingMode.REPLACE);
		new YamlParser().parse(new StringReader(text), destination, mode);
		return new YamlWriter().writeToString(destination);
	}

	private static String parse(String before, String text, ParsingMode mode) {
		return parse(CommentedConfig.inMemory(), before, text, mode);
	}

	@Test
	public void testAddKeepsTheCommentsOfTheValuesItKeeps() {
		String before = "# ca\na: 1 # ia\n\n\nb: 0\n";

		assertEquals(before, parse(before, "# new\na: 2 # in\nb: 3 # ib\n", ParsingMode.ADD));
		assertEquals(before, parse(before, "a: 2\n", ParsingMode.ADD));
	}

	@Test
	public void testAddPutsTheCommentsOfTheEntriesItAdds() {
		assertEquals("# ca\na: 1 # ia\n# cc\nc: 4 # ic\n",
				parse("# ca\na: 1 # ia\n", "# new\na: 2\n# cc\nc: 4 # ic\n", ParsingMode.ADD));
	}

	@Test
	public void testAddKeepsTheCommentsOfTheItemsOfAListItKeeps() {
		String before = "a:\n  - 1 # i1\n  - 2\n";

		assertEquals(before, parse(before, "a:\n  - 3 # i3\n", ParsingMode.ADD));
	}

	@Test
	public void testAddKeepsTheCommentsOfASectionItKeeps() {
		String before = "# cs\ns:\n  x: 1 # ix\n";

		assertEquals(before + "  y: 2 # iy\n",
				parse(before, "# new\ns: # is\n  x: 3 # new x\n  y: 2 # iy\n", ParsingMode.ADD));
	}

	@Test
	public void testMergePutsTheCommentsOfTheParsedEntries() {
		assertEquals("# new\na: 2 # in\n",
				parse("# ca\na: 1 # ia\n", "# new\na: 2 # in\n", ParsingMode.MERGE));
		assertEquals("a:\n  - 3 # i3\n",
				parse("a:\n  - 1 # i1\n  - 2\n", "a:\n  - 3 # i3\n", ParsingMode.MERGE));
	}

	@Test
	public void testMergeKeepsTheCommentsTheParsedEntryHasNot() {
		assertEquals("# ca\na: 2 # ia\n", parse("# ca\na: 1 # ia\n", "a: 2\n", ParsingMode.MERGE));
	}

	@Test
	public void testMergeDropsTheCommentsOfTheItemsOfTheListItReplaces() {
		assertEquals("a:\n  - 3\n", parse("a:\n  - 1 # i1\n  - 2\n", "a:\n  - 3\n",
				ParsingMode.MERGE));
		assertEquals("a: 3\n", parse("a:\n  - 1 # i1\n", "a: 3\n", ParsingMode.MERGE));
	}

	@Test
	public void testAConcurrentConfigFollowsTheModeToo() {
		String before = "# ca\na: 1 # ia\n";

		assertEquals(before, parse(CommentedConfig.inMemoryConcurrent(), before,
				"# new\na: 2 # in\n", ParsingMode.ADD));
	}

	@Test
	public void testReadingAFileAgainChangesNothing() {
		String text = "# header\n\n# ca\na: 1 # ia\n\nl:\n  - 1 # i1\n  - 2\ns:\n  x: 1 # ix\n";
		for (ParsingMode mode : ParsingMode.values()) {
			CommentedConfig config = new YamlParser().parse(text);
			for (int i = 0; i < 3; i++) {
				new YamlParser().parse(new StringReader(text), config, mode);
			}

			assertEquals(text, new YamlWriter().writeToString(config), mode.name());
		}
	}

	@Test
	public void testTheSectionsAreMergedKeyByKey() {
		String before = "s:\n  x: 0 # x0\n  y: 2\nl:\n  - 0\n";
		String text = "s:\n  x: 1\n  z: 3 # z3\nl:\n  - 1\n  - 2\n";

		assertEquals("s:\n  x: 1 # x0\n  y: 2\n  z: 3 # z3\nl:\n  - 1\n  - 2\n",
				parse(before, text, ParsingMode.MERGE));
		assertEquals("s:\n  x: 0 # x0\n  y: 2\n  z: 3 # z3\nl:\n  - 0\n",
				parse(before, text, ParsingMode.ADD));
		for (Config config : new Config[] {Config.inMemory(), CommentedConfig.inMemoryConcurrent()}) {
			parse(config, before, text, ParsingMode.ADD);
			assertEquals(0, config.<Integer>get("s.x"));
			assertEquals(2, config.<Integer>get("s.y"));
			assertEquals(3, config.<Integer>get("s.z"));
		}
	}

	@Test
	public void testARefusedDocumentLeavesTheDestinationAsItWas() {
		String before = "# header\n\na: 1\n";
		for (ParsingMode mode : new ParsingMode[] {ParsingMode.MERGE, ParsingMode.ADD}) {
			CommentedConfig config = CommentedConfig.inMemory();
			assertThrows(ParsingException.class,
					() -> parse(config, before, "# new\n\nb: 2\nc: [\n", mode));

			assertEquals(before, new YamlWriter().writeToString(config), mode.name());
		}
	}

	/**
	 * A document that holds a bare marker and nothing else has no footer, not an empty one: MERGE
	 * and ADD keep the footer of the destination, as they keep its header.
	 */
	@Test
	public void testADocumentOfABareMarkerOnlyKeepsTheFooterOfTheDestination() {
		String before = "a: 1\n\n# footer\n";

		assertEquals(before, parse(before, "#\n", ParsingMode.MERGE));
		assertEquals(before, parse(before, "#   \n", ParsingMode.MERGE));
		assertEquals(before, parse(before, "#\n", ParsingMode.ADD));
		// the document has no footer at all, not a footer of no text
		assertNull(new YamlParser().parse("#\n").getCommentLayout().getFooterComment());
	}

	/**
	 * A document whose footer holds bare markers and nothing else has no footer for MERGE and ADD,
	 * which keep the one of the destination, and none survives a REPLACE: the YAML writer drops
	 * such a footer.
	 */
	@Test
	public void testADocumentOfBareMarkersKeepsTheFooterOfTheDestination() {
		String before = "a: 1\n\n# footer\n";

		assertEquals(before, parse(before, "#\n#\n", ParsingMode.MERGE));
		assertEquals(before, parse(before, "#\n#\n#\n", ParsingMode.MERGE));
		assertEquals(before, parse(before, "#\n#\n", ParsingMode.ADD));
		// REPLACE keeps the footer of the document, which the YAML writer drops: it replaces the
		// values of the destination and writes no footer at all
		CommentedConfig replaced = CommentedConfig.inMemory();
		new YamlParser().parse(new StringReader("a: 1\n"), replaced, ParsingMode.REPLACE);
		new YamlParser().parse(new StringReader("#\n#\n"), replaced, ParsingMode.REPLACE);

		assertEquals("\n", replaced.getCommentLayout().getFooterComment());
		assertEquals("{}\n", new YamlWriter().writeToString(replaced));
	}
}
