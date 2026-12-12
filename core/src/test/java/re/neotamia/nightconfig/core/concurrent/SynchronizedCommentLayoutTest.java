package re.neotamia.nightconfig.core.concurrent;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentLayout;
import re.neotamia.nightconfig.core.CommentPosition;
import re.neotamia.nightconfig.core.CommentTarget;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.ConfigComments;
import re.neotamia.nightconfig.core.ListComments;
import re.neotamia.nightconfig.core.UnmodifiableCommentLayout;
import re.neotamia.nightconfig.core.UnmodifiableListComments;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The comment layout of a {@link SynchronizedConfig}: every operation of the layout goes through
 * the configuration under its root monitor, the layout of a sub-configuration is the layout of that
 * section, and replacing the content carries the header and the layout of the new content.
 *
 * @author NeoTamia
 */
class SynchronizedCommentLayoutTest {
	private static final String INLINE = "inline value";
	private static final String AFTER = "after key";
	private static final String FOOTER = "end of section";

	private static SynchronizedConfig newConfig() {
		SynchronizedConfig config = SynchronizedConfig.convert(CommentedConfig.inMemory());
		config.set("key", 1);
		return config;
	}

	@Test
	public void testThePositionsOfTheLayoutAreReadAndWritten() {
		CommentLayout layout = newConfig().getCommentLayout();

		assertNull(layout.setComment("key", CommentTarget.VALUE, CommentPosition.INLINE, INLINE));
		assertEquals(INLINE,
				layout.getComment("key", CommentTarget.VALUE, CommentPosition.INLINE));
		assertEquals(INLINE,
				layout.setComment("key", CommentTarget.VALUE, CommentPosition.INLINE, AFTER));
		assertEquals(AFTER,
				layout.getComment("key", CommentTarget.VALUE, CommentPosition.INLINE));

		// the comment before a key is the comment of the configuration, not a position
		assertThrows(IllegalArgumentException.class,
				() -> layout.getComment("key", CommentTarget.KEY, CommentPosition.BEFORE));
		assertThrows(IllegalArgumentException.class,
				() -> layout.setComment("key", CommentTarget.KEY, CommentPosition.BEFORE, "x"));

		// an empty comment removes, and returns the previous one
		assertEquals(AFTER,
				layout.setComment("key", CommentTarget.VALUE, CommentPosition.INLINE, ""));
		assertNull(layout.getComment("key", CommentTarget.VALUE, CommentPosition.INLINE));
	}

	@Test
	public void testTheBlankLinesAndTheFooter() {
		CommentLayout layout = newConfig().getCommentLayout();

		assertEquals(0, layout.getBlankLinesBefore("key"));
		layout.setBlankLinesBefore("key", 2);
		assertEquals(2, layout.getBlankLinesBefore("key"));

		assertEquals(0, layout.getBlankLinesBeforeFooter());
		layout.setBlankLinesBeforeFooter(1);
		assertEquals(1, layout.getBlankLinesBeforeFooter());

		assertNull(layout.setFooterComment(FOOTER));
		assertEquals(FOOTER, layout.getFooterComment());
		assertEquals(FOOTER, layout.setFooterComment(""));
		assertNull(layout.getFooterComment());
	}

	@Test
	public void testIsEmptyFollowsTheWrites() {
		CommentLayout layout = newConfig().getCommentLayout();
		assertTrue(layout.isEmpty());

		layout.setComment("key", CommentTarget.VALUE, CommentPosition.INLINE, INLINE);
		assertFalse(layout.isEmpty());

		layout.removeEntry("key");
		assertTrue(layout.isEmpty());
	}

	@Test
	public void testTheListCommentsAreSynchronizedToo() {
		CommentLayout layout = newConfig().getCommentLayout();

		// a read does not create anything
		assertNull(layout.getListComments("list"));
		assertTrue(layout.isEmpty());

		ListComments comments = layout.getOrCreateListComments("list");
		assertNotNull(layout.getListComments("list"));
		assertTrue(comments.isEmpty());
		assertTrue(comments.indices().isEmpty());
		assertNull(comments.getAbove(0));
		assertNull(comments.getInline(0));

		assertNull(comments.setAbove(0, INLINE));
		assertNull(comments.setInline(0, AFTER));
		assertEquals(INLINE, comments.getAbove(0));
		assertEquals(AFTER, comments.getInline(0));
		assertEquals(List.of(0), List.copyOf(comments.indices()));
		assertFalse(comments.isEmpty());
		assertFalse(layout.isEmpty());

		UnmodifiableListComments.ListFingerprint fingerprint =
				UnmodifiableListComments.ListFingerprint.of(List.of("a", "b"));
		comments.setFingerprint(fingerprint);
		assertNotNull(comments.getFingerprint());
		assertTrue(comments.getFingerprint().matches(List.of("a", "b")));
		assertFalse(comments.getFingerprint().matches(List.of("a")));

		comments.clear();
		assertTrue(comments.isEmpty());
		assertNull(comments.getFingerprint());
		assertNull(comments.getAbove(0));

		// removing the comments of the entry returns them, and a second removal returns null
		comments = layout.getOrCreateListComments("list");
		comments.setAbove(0, INLINE);
		assertEquals(INLINE, layout.removeListComments("list").getAbove(0));
		assertNull(layout.getListComments("list"));
		assertNull(layout.removeListComments("list"));
	}

	@Test
	public void testRemoveEntryClearEntriesAndClear() {
		CommentLayout layout = newConfig().getCommentLayout();
		layout.setComment("key", CommentTarget.VALUE, CommentPosition.INLINE, INLINE);
		layout.setBlankLinesBefore("key", 2);
		layout.setFooterComment(FOOTER);
		layout.setBlankLinesBeforeFooter(1);

		layout.removeEntry("key");
		assertNull(layout.getComment("key", CommentTarget.VALUE, CommentPosition.INLINE));
		assertEquals(0, layout.getBlankLinesBefore("key"));

		// clearing the entries keeps the footer of the section
		layout.setComment("key", CommentTarget.VALUE, CommentPosition.INLINE, INLINE);
		layout.clearEntries();
		assertNull(layout.getComment("key", CommentTarget.VALUE, CommentPosition.INLINE));
		assertEquals(FOOTER, layout.getFooterComment());
		assertEquals(1, layout.getBlankLinesBeforeFooter());

		// clearing everything drops the footer too
		layout.clear();
		assertNull(layout.getFooterComment());
		assertEquals(0, layout.getBlankLinesBeforeFooter());
		assertTrue(layout.isEmpty());
	}

	@Test
	public void testTheLayoutOfASubConfigIsTheLayoutOfThatSection() {
		SynchronizedConfig config = newConfig();
		SynchronizedConfig sub = config.createSubConfig();
		sub.set("inner", 2);
		config.set("sub", sub);

		// the layout of the sub-configuration holds the positions of its own entries
		sub.getCommentLayout().setComment("inner", CommentTarget.VALUE, CommentPosition.INLINE, INLINE);
		assertEquals(INLINE, ConfigComments.getComment(config, "sub.inner",
				CommentTarget.VALUE, CommentPosition.INLINE));
		assertNull(config.getCommentLayout()
				.getComment("inner", CommentTarget.VALUE, CommentPosition.INLINE));

		ConfigComments.setComment(config, "sub.inner", CommentTarget.KEY, CommentPosition.AFTER, AFTER);
		assertEquals(AFTER, sub.getCommentLayout()
				.getComment("inner", CommentTarget.KEY, CommentPosition.AFTER));
	}

	@Test
	public void testTheUnmodifiableViewOfTheLayoutIsReadOnly() {
		SynchronizedConfig config = newConfig();
		config.getCommentLayout()
				.setComment("key", CommentTarget.VALUE, CommentPosition.INLINE, INLINE);

		UnmodifiableCommentLayout view = config.unmodifiable().getCommentLayout();
		assertNotNull(view);
		assertFalse(view instanceof CommentLayout);
		assertFalse(view.isEmpty());
		assertEquals(INLINE,
				view.getComment("key", CommentTarget.VALUE, CommentPosition.INLINE));

		assertNull(UnmodifiableCommentLayout.view(null));
	}

	@Test
	public void testReplaceContentByACopyCarriesTheHeaderAndTheLayout() {
		SynchronizedConfig config = newConfig();
		config.setHeaderComment("old header");
		config.getCommentLayout().setFooterComment(FOOTER);
		CommentLayout layout = config.getCommentLayout();
		layout.setComment("key", CommentTarget.VALUE, CommentPosition.INLINE, AFTER);

		CommentedConfig newContent = CommentedConfig.inMemory();
		newContent.setHeaderComment("new header");
		newContent.set("other", 2);
		newContent.getCommentLayout()
				.setComment("other", CommentTarget.VALUE, CommentPosition.INLINE, INLINE);
		newContent.getCommentLayout().setFooterComment("new footer");

		config.replaceContentBy(newContent);

		assertEquals("new header", config.getHeaderComment());
		assertEquals(2, config.<Integer>get("other"));
		// the layout follows the new content: the footer and the positions of the new file are there
		assertEquals("new footer", layout.getFooterComment());
		assertEquals(INLINE,
				layout.getComment("other", CommentTarget.VALUE, CommentPosition.INLINE));
		// and the positions of the entries the new content does not have are gone
		assertNull(layout.getComment("key", CommentTarget.VALUE, CommentPosition.INLINE));

		// a new content without header nor layout leaves none of them
		CommentedConfig bare = CommentedConfig.inMemory();
		bare.set("last", 3);
		config.replaceContentBy(bare);

		assertNull(config.getHeaderComment());
		assertNull(config.getCommentLayout().getFooterComment());
		assertEquals(0, config.getCommentLayout().getBlankLinesBefore("other"));
	}

	@Test
	public void testReplaceContentByASynchronizedConfigCarriesItsLayout() {
		SynchronizedConfig config = newConfig();
		CommentLayout layout = config.getCommentLayout();
		layout.setComment("other", CommentTarget.VALUE, CommentPosition.INLINE, AFTER);

		SynchronizedConfig newContent = new SynchronizedConfig();
		newContent.set("other", 2);
		newContent.setHeaderComment("new header");
		newContent.getCommentLayout()
				.setComment("other", CommentTarget.VALUE, CommentPosition.INLINE, INLINE);

		config.replaceContentBy(newContent);

		assertSame(layout, config.getCommentLayout());
		assertEquals("new header", config.getHeaderComment());
		assertEquals(INLINE,
				layout.getComment("other", CommentTarget.VALUE, CommentPosition.INLINE));
		assertEquals(2, config.<Integer>get("other"));
	}
}
