package re.neotamia.nightconfig.core;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract of the comments of the items of a list: the fingerprint that ties them to the list they
 * were read from, and the per-index comments.
 *
 * @author NeoTamia
 */
class ListCommentsTest {

	@Test
	public void testFingerprintOfTheSameListMatches() {
		List<Object> list = List.of("a", "b", "c");
		UnmodifiableListComments.ListFingerprint fingerprint =
				UnmodifiableListComments.ListFingerprint.of(list);

		assertEquals(3, fingerprint.size());
		assertEquals(3, fingerprint.itemHashes().size());
		assertTrue(fingerprint.matches(list));
		assertTrue(fingerprint.matches(List.of("a", "b", "c")));
	}

	@Test
	public void testFingerprintOfAReplacedItemDoesNotMatch() {
		UnmodifiableListComments.ListFingerprint fingerprint =
				UnmodifiableListComments.ListFingerprint.of(List.of("a", "b", "c"));

		assertFalse(fingerprint.matches(List.of("a", "x", "c")));
		assertFalse(fingerprint.matches(List.of("a", "b", "d")));
		// same size, same content, another order is another list
		assertFalse(fingerprint.matches(List.of("c", "b", "a")));
	}

	@Test
	public void testFingerprintOfAnotherSizeDoesNotMatch() {
		UnmodifiableListComments.ListFingerprint fingerprint =
				UnmodifiableListComments.ListFingerprint.of(List.of("a", "b"));

		assertFalse(fingerprint.matches(List.of("a")));
		assertFalse(fingerprint.matches(List.of("a", "b", "c")));
		assertFalse(fingerprint.matches(List.of()));

		assertTrue(UnmodifiableListComments.ListFingerprint.of(List.of()).matches(List.of()));
	}

	@Test
	public void testFingerprintValidatesItsSize() {
		assertThrows(IllegalArgumentException.class,
				() -> new UnmodifiableListComments.ListFingerprint(2, List.of(1)));
		assertThrows(IllegalArgumentException.class,
				() -> new UnmodifiableListComments.ListFingerprint(-1, List.of()));
		assertThrows(IllegalArgumentException.class,
				() -> new UnmodifiableListComments.ListFingerprint(0, List.of(1)));

		// hashCode collisions read as identical items
		UnmodifiableListComments.ListFingerprint collision =
				UnmodifiableListComments.ListFingerprint.of(List.of("Aa", "BB"));
		assertTrue(collision.matches(List.of("BB", "Aa")));
	}

	@Test
	public void testIndicesAreEnumerated() {
		CommentLayout layout = new SimpleCommentLayout(false);
		ListComments comments = layout.getOrCreateListComments("list");
		comments.setAbove(3, "above 4");
		comments.setInline(1, "inline 2");
		comments.setAbove(1, "above 2");

		assertEquals(java.util.Set.of(1, 3), comments.indices());
		assertEquals(List.of(1, 3), List.copyOf(comments.indices()));

		comments.clear();
		assertTrue(comments.indices().isEmpty());
	}

	@Test
	public void testPerIndexComments() {
		CommentLayout layout = new SimpleCommentLayout(false);
		ListComments comments = layout.getOrCreateListComments("list");

		assertTrue(comments.isEmpty());
		assertNull(comments.setAbove(0, "above 1"));
		assertNull(comments.setInline(0, "inline 1"));
		assertNull(comments.setAbove(1, "above 2"));

		assertEquals("above 1", comments.getAbove(0));
		assertEquals("inline 1", comments.getInline(0));
		assertEquals("above 2", comments.getAbove(1));
		assertNull(comments.getAbove(2));
		assertNull(comments.getInline(2));

		// an empty comment removes the stored one
		assertEquals("above 1", comments.setAbove(0, ""));
		assertNull(comments.getAbove(0));
		assertFalse(comments.isEmpty());

		assertThrows(IllegalArgumentException.class, () -> comments.setAbove(-1, "comment"));
		assertThrows(IllegalArgumentException.class, () -> comments.setInline(-1, "comment"));
		assertThrows(IllegalArgumentException.class, () -> comments.setInline(0, "one\ntwo"));

		comments.clear();
		assertTrue(comments.isEmpty());
		assertNull(comments.getFingerprint());
	}

	@Test
	public void testAnIndexBeyondTheFingerprintKeepsItsText() {
		CommentedConfig source = CommentedConfig.inMemory();
		source.set("list", List.of(1, 2));
		ListComments comments = source.getCommentLayout().getOrCreateListComments("list");
		comments.setFingerprint(UnmodifiableListComments.ListFingerprint.of(List.of(1, 2)));
		comments.setAbove(0, "above 1");
		comments.setAbove(1, "above 2");
		// beyond the size of the list that was read: the writing ignores it, the text stays
		comments.setAbove(5, "above 6");

		CommentedConfig target = CommentedConfig.inMemory();
		target.set("list", List.of(1, 2));

		ConfigComments.copyAll(source, target);

		UnmodifiableListComments copied = target.getCommentLayout().getListComments("list");
		assertNotNull(copied);
		assertEquals("above 1", copied.getAbove(0));
		assertEquals("above 2", copied.getAbove(1));
		// the copy carries every stored index, so no text is lost
		assertEquals("above 6", copied.getAbove(5));
		assertEquals("above 6", comments.getAbove(5));
	}

	@Test
	public void testAnEmptyInlineCommentRemovesTheStoredOne() {
		CommentLayout layout = new SimpleCommentLayout(false);
		ListComments comments = layout.getOrCreateListComments("list");

		comments.setInline(0, "inline 1");
		assertEquals("inline 1", comments.setInline(0, null));
		assertNull(comments.getInline(0));
		assertTrue(comments.isEmpty());

		comments.setInline(1, "inline 2");
		assertEquals("inline 2", comments.setInline(1, ""));
		assertNull(comments.getInline(1));
		assertTrue(comments.isEmpty());

		// the same for the block comment above the item
		comments.setAbove(0, "above 1");
		assertFalse(comments.isEmpty());
		assertEquals("above 1", comments.setAbove(0, null));
		assertNull(comments.getAbove(0));
		assertTrue(comments.isEmpty());

		comments.setAbove(0, "above 1");
		assertEquals("above 1", comments.setAbove(0, ""));
		assertTrue(comments.isEmpty());

		// an inline comment alone, without a block comment, is enough to not be empty
		comments.setInline(2, "inline 3");
		assertTrue(comments.getAbove(2) == null);
		assertFalse(comments.isEmpty());
	}
}
