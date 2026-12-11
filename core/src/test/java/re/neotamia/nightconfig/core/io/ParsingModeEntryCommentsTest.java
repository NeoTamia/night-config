package re.neotamia.nightconfig.core.io;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentLayout;
import re.neotamia.nightconfig.core.CommentPosition;
import re.neotamia.nightconfig.core.CommentTarget;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.ListComments;
import re.neotamia.nightconfig.core.UnmodifiableListComments.ListFingerprint;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link ParsingMode#putsEntryComments} and {@link ParsingMode#putEntryComments}: the comments of
 * an entry follow its value. ADD keeps the comments of a value it keeps; MERGE and REPLACE put the
 * comments of the parsed entry over the ones of the destination, position by position, and the
 * comments of the items of a list with the list they were read with.
 *
 * @author NeoTamia
 */
class ParsingModeEntryCommentsTest {

	/** A section with the entry "a", commented at every position. */
	private static CommentedConfig commented(String prefix, Object value) {
		CommentedConfig config = CommentedConfig.inMemory();
		config.set("a", value);
		config.setComment("a", prefix + " before");
		CommentLayout layout = config.getCommentLayout();
		layout.setComment("a", CommentTarget.KEY, CommentPosition.INLINE, prefix + " key inline");
		layout.setComment("a", CommentTarget.VALUE, CommentPosition.INLINE, prefix + " inline");
		layout.setComment("a", CommentTarget.VALUE, CommentPosition.AFTER, prefix + " after");
		layout.setBlankLinesBefore("a", prefix.length());
		ListComments items = layout.getOrCreateListComments("a");
		items.setAbove(0, prefix + " item");
		items.setFingerprint(ListFingerprint.of((List<?>)value));
		return config;
	}

	private static void assertComments(CommentedConfig config, String prefix) {
		CommentLayout layout = config.getCommentLayout();
		assertEquals(prefix + " before", config.getComment("a"));
		assertEquals(prefix + " key inline",
				layout.getComment("a", CommentTarget.KEY, CommentPosition.INLINE));
		assertEquals(prefix + " inline",
				layout.getComment("a", CommentTarget.VALUE, CommentPosition.INLINE));
		assertEquals(prefix + " after",
				layout.getComment("a", CommentTarget.VALUE, CommentPosition.AFTER));
		assertEquals(prefix.length(), layout.getBlankLinesBefore("a"));
		assertEquals(prefix + " item", layout.getListComments("a").getAbove(0));
	}

	@Test
	void addPutsTheCommentsOfAnEntryOnlyWhenTheDestinationHasNoValue() {
		CommentedConfig destination = CommentedConfig.inMemory();
		destination.set("a", 1);

		assertFalse(ParsingMode.ADD.putsEntryComments(destination, "a"));
		assertTrue(ParsingMode.ADD.putsEntryComments(destination, "b"));
		for (ParsingMode mode : new ParsingMode[] {ParsingMode.REPLACE, ParsingMode.MERGE}) {
			assertTrue(mode.putsEntryComments(destination, "a"), mode.name());
			assertTrue(mode.putsEntryComments(destination, "b"), mode.name());
		}
	}

	@Test
	void addKeepsTheCommentsOfTheValueItKeeps() {
		CommentedConfig destination = commented("old", List.of(1));
		CommentedConfig parsed = commented("new parsed", List.of(2));

		ParsingMode.ADD.putEntryComments(destination, "a", parsed, true);

		assertComments(destination, "old");
	}

	@Test
	void addPutsTheCommentsOfAnAddedEntry() {
		CommentedConfig destination = CommentedConfig.inMemory();
		CommentedConfig parsed = commented("new parsed", List.of(2));

		ParsingMode.ADD.putEntryComments(destination, "a", parsed, false);

		assertComments(destination, "new parsed");
	}

	@Test
	void mergePutsTheCommentsOfTheParsedEntry() {
		CommentedConfig destination = commented("old", List.of(1));
		CommentedConfig parsed = commented("new parsed", List.of(2));

		ParsingMode.MERGE.putEntryComments(destination, "a", parsed, true);

		assertComments(destination, "new parsed");
		assertEquals(ListFingerprint.of(List.of(2)),
				destination.getCommentLayout().getListComments("a").getFingerprint());
	}

	@Test
	void mergeKeepsAPositionTheParsedEntryHasNoCommentAt() {
		CommentedConfig destination = commented("old", List.of(1));
		CommentedConfig parsed = CommentedConfig.inMemory();
		parsed.set("a", List.of(2));
		parsed.getCommentLayout().setComment("a", CommentTarget.VALUE, CommentPosition.INLINE,
				"new inline");

		ParsingMode.MERGE.putEntryComments(destination, "a", parsed, true);

		CommentLayout layout = destination.getCommentLayout();
		assertEquals("new inline",
				layout.getComment("a", CommentTarget.VALUE, CommentPosition.INLINE));
		assertEquals("old before", destination.getComment("a"));
		assertEquals("old after",
				layout.getComment("a", CommentTarget.VALUE, CommentPosition.AFTER));
		assertEquals(3, layout.getBlankLinesBefore("a"));
		// the comments of the items belong to the list the parsed value replaces
		assertNull(layout.getListComments("a"));
	}

	@Test
	void theCommentsOfTheItemsOfAListAreNotMixed() {
		CommentedConfig destination = commented("old", List.of(1, 2));
		destination.getCommentLayout().getListComments("a").setInline(1, "old second");
		CommentedConfig parsed = commented("new", List.of(3));

		ParsingMode.MERGE.putEntryComments(destination, "a", parsed, true);

		ListComments items = destination.getCommentLayout().getListComments("a");
		assertEquals("new item", items.getAbove(0));
		assertNull(items.getInline(1));
	}

	@Test
	void aConfigWithoutCommentLayoutIsLeftAlone() {
		CommentedConfig destination = CommentedConfig.fake(Config.inMemory());
		CommentedConfig parsed = commented("new", List.of(2));
		for (ParsingMode mode : ParsingMode.values()) {
			assertDoesNotThrow(() -> mode.putEntryComments(destination, "a", parsed, false));
			assertDoesNotThrow(() -> mode.putEntryComments(parsed, "a", destination, false));
		}
	}
}
