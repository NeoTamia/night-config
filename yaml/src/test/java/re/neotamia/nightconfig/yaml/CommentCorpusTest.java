package re.neotamia.nightconfig.yaml;

import org.junit.jupiter.api.Test;
import re.neotamia.sharedtests.CommentCorpus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The corpus loader removes the explanatory notes of the expected files before comparing.
 *
 * @author NeoTamia
 */
public class CommentCorpusTest {

	@Test
	public void testTheNotesOfAnExpectedFileAreStripped() {
		String expected = CommentCorpus.expected("lists", "toml");
		assertFalse(expected.contains(CommentCorpus.NOTE), expected);
		assertTrue(expected.startsWith("# above 1"), expected);
	}

	@Test
	public void testAnExpectedFileWithoutNoteIsUnchanged() {
		assertEquals(CommentCorpus.input("above-inline", "yaml"),
				CommentCorpus.expected("above-inline", "yaml"));
	}

	@Test
	public void testOnlyTheNotesAtTheTopAreStripped() {
		assertEquals("# above 1\n",
				CommentCorpus.stripNotes("#| note\n#| other note\n# above 1\n"));
	}
}
