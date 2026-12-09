package re.neotamia.nightconfig.core;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract of {@link ConfigComments}: copy every kind of comment to a tree of the same shape,
 * move the comments of an entry, and reach a position by path.
 *
 * @author NeoTamia
 */
class ConfigCommentsTest {

	/**
	 * A configuration that keeps its comments but no layout, to check the fallback of C3.
	 */
	private static CommentedConfig configWithoutLayout() {
		return new AbstractCommentedConfig(new HashMap<>()) {
			@Override
			public CommentLayout getCommentLayout() {
				return null;
			}

			@Override
			public AbstractCommentedConfig clone() {
				return this;
			}

			@Override
			public CommentedConfig createSubConfig() {
				return new SimpleCommentedConfig(new HashMap<>(), configFormat());
			}

			@Override
			public ConfigFormat<?> configFormat() {
				return InMemoryCommentedFormat.defaultInstance();
			}
		};
	}

	private static void fillSixPositions(CommentLayout layout, String key, String suffix) {
		layout.setComment(key, CommentTarget.KEY, CommentPosition.INLINE, "inline key " + suffix);
		layout.setComment(key, CommentTarget.KEY, CommentPosition.AFTER, "after key " + suffix);
		layout.setComment(key,
			CommentTarget.VALUE, CommentPosition.BEFORE, "before value " + suffix);
		layout.setComment(key,
			CommentTarget.VALUE, CommentPosition.INLINE, "inline value " + suffix);
		layout.setComment(key, CommentTarget.VALUE, CommentPosition.AFTER, "after value " + suffix);
	}

	@Test
	public void testCopyAllCopiesEveryKindOfComment() {
		CommentedConfig source = CommentedConfig.inMemory();
		source.setHeaderComment("header");
		source.set("a", 1);
		source.setComment("a", "before a");
		source.set("sub", CommentedConfig.inMemory());
		source.set("sub.b", 2);
		source.setComment("sub.b", "before b");

		CommentLayout sourceLayout = source.getCommentLayout();
		fillSixPositions(sourceLayout, "a", "a");
		sourceLayout.setBlankLinesBefore("a", 2);
		sourceLayout.setFooterComment("footer of the root");
		sourceLayout.setBlankLinesBeforeFooter(1);
		CommentedConfig sourceSub = source.getRaw(List.of("sub"));
		CommentLayout subLayout = sourceSub.getCommentLayout();
		fillSixPositions(subLayout, "b", "b");

		CommentedConfig target = CommentedConfig.inMemory();
		target.set("a", 42);
		target.set("sub", CommentedConfig.inMemory());
		target.set("sub.b", 43);

		ConfigComments.copyAll(source, target);

		assertEquals("header", target.getHeaderComment());
		assertEquals("before a", target.getComment("a"));
		assertEquals("before b", target.getComment("sub.b"));

		CommentLayout targetLayout = target.getCommentLayout();
		assertEquals("inline key a",
				targetLayout.getComment("a", CommentTarget.KEY, CommentPosition.INLINE));
		assertEquals("after key a",
				targetLayout.getComment("a", CommentTarget.KEY, CommentPosition.AFTER));
		assertEquals("before value a",
				targetLayout.getComment("a", CommentTarget.VALUE, CommentPosition.BEFORE));
		assertEquals("inline value a",
				targetLayout.getComment("a", CommentTarget.VALUE, CommentPosition.INLINE));
		assertEquals("after value a",
				targetLayout.getComment("a", CommentTarget.VALUE, CommentPosition.AFTER));
		assertEquals(2, targetLayout.getBlankLinesBefore("a"));
		assertEquals("footer of the root", targetLayout.getFooterComment());
		assertEquals(1, targetLayout.getBlankLinesBeforeFooter());

		CommentedConfig targetSub = target.getRaw(List.of("sub"));
		CommentLayout targetSubLayout = targetSub.getCommentLayout();
		assertEquals("inline key b",
				targetSubLayout.getComment("b", CommentTarget.KEY, CommentPosition.INLINE));
		assertEquals("after value b",
				targetSubLayout.getComment("b", CommentTarget.VALUE, CommentPosition.AFTER));

		// C2: no value is replaced and no entry is created
		assertEquals(42, target.getInt("a"));
		assertEquals(43, target.getInt("sub.b"));
		assertEquals(2, target.size());
		assertFalse(target.contains("extra"));

		// moving later keeps the values, and the copy did not touch the source
		assertEquals(1, source.getInt("a"));
	}

	@Test
	public void testCopyAllCopiesTheListCommentsWithTheirFingerprint() {
		CommentedConfig source = CommentedConfig.inMemory();
		source.set("list", List.of(1, 2));
		CommentLayout sourceLayout = source.getCommentLayout();
		ListComments sourceComments = sourceLayout.getOrCreateListComments("list");
		sourceComments.setAbove(0, "above 1");
		sourceComments.setAbove(1, "above 2");
		sourceComments.setInline(1, "inline 2");
		UnmodifiableListComments.ListFingerprint fingerprint =
				UnmodifiableListComments.ListFingerprint.of(List.of(1, 2));
		sourceComments.setFingerprint(fingerprint);

		CommentedConfig target = CommentedConfig.inMemory();
		target.set("list", List.of(1, 2));

		ConfigComments.copyAll(source, target);

		UnmodifiableListComments copied = target.getCommentLayout().getListComments("list");
		assertNotNull(copied);
		assertEquals(fingerprint, copied.getFingerprint());
		assertEquals("above 1", copied.getAbove(0));
		assertEquals("above 2", copied.getAbove(1));
		assertEquals("inline 2", copied.getInline(1));
		assertTrue(copied.getFingerprint().matches(List.of(1, 2)));
	}

	@Test
	public void testCopyAllIgnoresEntriesMissingFromTheTarget() {
		CommentedConfig source = CommentedConfig.inMemory();
		source.set("a", 1);
		source.set("extra", 2);
		source.setComment("extra", "before extra");
		source.getCommentLayout()
				.setComment("extra", CommentTarget.VALUE, CommentPosition.INLINE, "inline extra");

		CommentedConfig target = CommentedConfig.inMemory();
		target.set("a", 1);

		ConfigComments.copyAll(source, target);

		assertFalse(target.contains("extra"));
		assertEquals(1, target.size());
	}

	@Test
	public void testCopyAllWithoutLayoutOnlyCopiesTheCommentsBeforeTheKeys() {
		CommentedConfig source = configWithoutLayout();
		source.setHeaderComment("header");
		source.set("a", 1);
		source.setComment("a", "before a");

		CommentedConfig target = CommentedConfig.inMemory();
		target.set("a", 1);

		ConfigComments.copyAll(source, target);

		assertEquals("header", target.getHeaderComment());
		assertEquals("before a", target.getComment("a"));
		assertTrue(target.getCommentLayout().isEmpty());

		// and the other way around: a target without layout does not fail either
		CommentedConfig sourceWithLayout = CommentedConfig.inMemory();
		sourceWithLayout.set("a", 1);
		sourceWithLayout.setComment("a", "before a");
		sourceWithLayout.getCommentLayout()
				.setComment("a", CommentTarget.VALUE, CommentPosition.INLINE, "inline a");

		CommentedConfig targetWithoutLayout = configWithoutLayout();
		targetWithoutLayout.set("a", 1);

		ConfigComments.copyAll(sourceWithLayout, targetWithoutLayout);

		assertEquals("before a", targetWithoutLayout.getComment("a"));
	}

	@Test
	public void testMoveMovesEveryPosition() {
		CommentedConfig config = CommentedConfig.inMemory();
		config.set("a", 1);
		config.set("b", 2);
		config.setComment("a", "before a");
		CommentLayout layout = config.getCommentLayout();
		fillSixPositions(layout, "a", "a");
		layout.setBlankLinesBefore("a", 1);
		ListComments listComments = layout.getOrCreateListComments("a");
		listComments.setAbove(0, "above 1");
		listComments.setFingerprint(UnmodifiableListComments.ListFingerprint.of(List.of(1)));

		ConfigComments.move(config, List.of("a"), List.of("b"));

		assertNull(config.getComment("a"));
		assertEquals("before a", config.getComment("b"));
		assertEquals("inline key a",
			layout.getComment("b", CommentTarget.KEY, CommentPosition.INLINE));
		assertEquals("after key a",
			layout.getComment("b", CommentTarget.KEY, CommentPosition.AFTER));
		assertEquals("before value a",
			layout.getComment("b", CommentTarget.VALUE, CommentPosition.BEFORE));
		assertEquals("inline value a",
			layout.getComment("b", CommentTarget.VALUE, CommentPosition.INLINE));
		assertEquals("after value a",
			layout.getComment("b", CommentTarget.VALUE, CommentPosition.AFTER));
		assertEquals(1, layout.getBlankLinesBefore("b"));
		assertEquals("above 1", layout.getListComments("b").getAbove(0));

		// nothing is left on the source entry
		assertNull(layout.getComment("a", CommentTarget.KEY, CommentPosition.INLINE));
		assertNull(layout.getComment("a", CommentTarget.VALUE, CommentPosition.BEFORE));
		assertEquals(0, layout.getBlankLinesBefore("a"));
		assertNull(layout.getListComments("a"));
	}

	@Test
	public void testPathShortcutsDescendIntoSubSections() {
		CommentedConfig config = CommentedConfig.inMemory();
		CommentedConfig sub = config.createSubConfig();
		sub.set("c", 1);
		config.set("a", CommentedConfig.inMemory());
		config.set("a.b", sub);

		assertNull(ConfigComments.setComment(config, List.of("a", "b", "c"),
				CommentTarget.VALUE, CommentPosition.INLINE, "inline c"));
		assertEquals("inline c", ConfigComments.getComment(config, List.of("a", "b", "c"),
				CommentTarget.VALUE, CommentPosition.INLINE));

		// the string-path overload does the same
		assertEquals("inline c", ConfigComments.getComment(config, "a.b.c",
				CommentTarget.VALUE, CommentPosition.INLINE));
		ConfigComments.setComment(config, "a.b.c",
				CommentTarget.VALUE, CommentPosition.INLINE, "inline c2");
		assertEquals("inline c2", ConfigComments.getComment(config, List.of("a", "b", "c"),
				CommentTarget.VALUE, CommentPosition.INLINE));

		// an unknown section gives no comment, without failing
		assertNull(ConfigComments.getComment(config, "x.y.z",
				CommentTarget.VALUE, CommentPosition.INLINE));
	}

	@Test
	public void testBeforeAKeyIsTheCommentOfTheConfiguration() {
		CommentedConfig config = CommentedConfig.inMemory();
		config.set("a", 1);

		assertNull(ConfigComments.setComment(config, List.of("a"),
				CommentTarget.KEY, CommentPosition.BEFORE, "before a"));

		assertEquals("before a", config.getComment("a"));
		assertEquals("before a", ConfigComments.getComment(config, List.of("a"),
				CommentTarget.KEY, CommentPosition.BEFORE));
		assertTrue(config.getCommentLayout().isEmpty());
	}

	@Test
	public void testCopyAllMergesIntoTheCommentsAlreadyThere() {
		CommentedConfig source = CommentedConfig.inMemory();
		source.set("a", 1);
		source.set("sub", CommentedConfig.inMemory());
		source.set("sub.b", 2);
		CommentLayout sourceLayout = source.getCommentLayout();
		sourceLayout.setComment("a", CommentTarget.VALUE, CommentPosition.INLINE, "inline a");

		// the target already carries the comments of a schema
		CommentedConfig target = CommentedConfig.inMemory();
		target.set("a", 1);
		target.set("sub", CommentedConfig.inMemory());
		target.set("sub.b", 2);
		target.setHeaderComment("schema header");
		target.setComment("a", "schema before a");
		CommentLayout targetLayout = target.getCommentLayout();
		targetLayout.setComment("a",
			CommentTarget.KEY, CommentPosition.AFTER, "schema after key a");
		targetLayout.setComment("a",
			CommentTarget.VALUE, CommentPosition.BEFORE, "schema before value a");
		targetSub(target).getCommentLayout()
				.setComment("b", CommentTarget.VALUE, CommentPosition.INLINE, "schema inline b");

		ConfigComments.copyAll(source, target);

		// what the source says wins
		assertEquals("inline a",
				targetLayout.getComment("a", CommentTarget.VALUE, CommentPosition.INLINE));
		// what the source does not say stays
		assertEquals("schema header", target.getHeaderComment());
		assertEquals("schema before a", target.getComment("a"));
		assertEquals("schema after key a",
				targetLayout.getComment("a", CommentTarget.KEY, CommentPosition.AFTER));
		assertEquals("schema before value a",
				targetLayout.getComment("a", CommentTarget.VALUE, CommentPosition.BEFORE));
		assertEquals("schema inline b", targetSub(target).getCommentLayout()
				.getComment("b", CommentTarget.VALUE, CommentPosition.INLINE));
	}

	private static CommentedConfig targetSub(CommentedConfig config) {
		return config.getRaw(List.of("sub"));
	}

	@Test
	public void testCopyAllOfAConfigIntoItselfIsSafe() {
		CommentedConfig config = CommentedConfig.inMemory();
		config.setHeaderComment("header");
		config.set("a", 1);
		config.setComment("a", "before a");
		CommentLayout layout = config.getCommentLayout();
		layout.setComment("a", CommentTarget.VALUE, CommentPosition.INLINE, "inline a");
		layout.setFooterComment("footer");
		ListComments listComments = layout.getOrCreateListComments("a");
		listComments.setAbove(0, "above 1");
		listComments.setInline(1, "inline 2");

		ConfigComments.copyAll(config, config);

		assertEquals("header", config.getHeaderComment());
		assertEquals("before a", config.getComment("a"));
		assertEquals("inline a",
			layout.getComment("a", CommentTarget.VALUE, CommentPosition.INLINE));
		assertEquals("footer", layout.getFooterComment());
		assertEquals("above 1", layout.getListComments("a").getAbove(0));
		assertEquals("inline 2", layout.getListComments("a").getInline(1));
	}

	@Test
	public void testCopyAllFromAnUnmodifiableViewIsSafe() {
		CommentedConfig config = CommentedConfig.inMemory();
		config.setHeaderComment("header");
		config.set("a", 1);
		config.setComment("a", "before a");
		CommentLayout layout = config.getCommentLayout();
		layout.setComment("a", CommentTarget.VALUE, CommentPosition.INLINE, "inline a");
		layout.getOrCreateListComments("a").setAbove(0, "above 1");

		UnmodifiableCommentedConfig view = config.unmodifiable();
		ConfigComments.copyAll(view, config);

		assertEquals("header", config.getHeaderComment());
		assertEquals("before a", config.getComment("a"));
		assertEquals("inline a",
			layout.getComment("a", CommentTarget.VALUE, CommentPosition.INLINE));
		assertEquals("above 1", layout.getListComments("a").getAbove(0));
	}

	@Test
	public void testCopyAllRecursesIntoListsOfSections() {
		CommentedConfig source = CommentedConfig.inMemory();
		CommentedConfig first = source.createSubConfig();
		first.set("name", "one");
		first.setComment("name", "before name");
		first.getCommentLayout()
				.setComment("name", CommentTarget.VALUE, CommentPosition.INLINE, "inline name");
		CommentedConfig second = source.createSubConfig();
		second.set("name", "two");
		second.setComment("name", "before name second");
		source.set("array", List.of(first, second));

		CommentedConfig target = CommentedConfig.inMemory();
		CommentedConfig targetFirst = target.createSubConfig();
		targetFirst.set("name", "one");
		CommentedConfig targetSecond = target.createSubConfig();
		targetSecond.set("name", "two");
		target.set("array", List.of(targetFirst, targetSecond));

		ConfigComments.copyAll(source, target);

		assertEquals("before name", targetFirst.getComment("name"));
		assertEquals("inline name", targetFirst.getCommentLayout()
				.getComment("name", CommentTarget.VALUE, CommentPosition.INLINE));
		assertEquals("before name second", targetSecond.getComment("name"));
	}

	@Test
	public void testCopyAllCopiesEveryStoredIndex() {
		CommentedConfig source = CommentedConfig.inMemory();
		source.set("list", List.of(1, 2));
		ListComments comments = source.getCommentLayout().getOrCreateListComments("list");
		comments.setFingerprint(UnmodifiableListComments.ListFingerprint.of(List.of(1, 2)));
		comments.setAbove(0, "above 1");
		comments.setAbove(1, "above 2");
		// stored beyond the size of the list that was read: the text is still copied
		comments.setAbove(5, "above 6");

		CommentedConfig target = CommentedConfig.inMemory();
		target.set("list", List.of(1, 2));

		ConfigComments.copyAll(source, target);

		UnmodifiableListComments copied = target.getCommentLayout().getListComments("list");
		assertNotNull(copied);
		assertEquals("above 1", copied.getAbove(0));
		assertEquals("above 2", copied.getAbove(1));
		assertEquals("above 6", copied.getAbove(5));
	}

	@Test
	public void testBeforeAKeyWithAnEmptyCommentRemovesIt() {
		CommentedConfig config = CommentedConfig.inMemory();
		config.set("a", 1);
		config.setComment("a", "before a");

		assertEquals("before a", ConfigComments.setComment(config, List.of("a"),
				CommentTarget.KEY, CommentPosition.BEFORE, ""));
		assertNull(config.getComment("a"));

		config.setComment("a", "before a");
		assertEquals("before a", ConfigComments.setComment(config, "a",
				CommentTarget.KEY, CommentPosition.BEFORE, null));
		assertNull(config.getComment("a"));
	}

	@Test
	public void testSetCommentDoesNotCreateASection() {
		CommentedConfig config = CommentedConfig.inMemory();

		assertNull(ConfigComments.setComment(config, List.of("a", "b", "c"),
				CommentTarget.KEY, CommentPosition.BEFORE, "before c"));
		assertNull(ConfigComments.setComment(config, List.of("a", "b", "c"),
				CommentTarget.VALUE, CommentPosition.INLINE, "inline c"));

		assertFalse(config.contains("a"));
		assertEquals(0, config.size());
	}

	@Test
	public void testMoveRequiresBothEntries() {
		CommentedConfig config = CommentedConfig.inMemory();
		config.set("a", 1);
		config.setComment("a", "before a");

		assertThrows(IllegalArgumentException.class,
				() -> ConfigComments.move(config, List.of("a"), List.of("missing")));
		assertThrows(IllegalArgumentException.class,
				() -> ConfigComments.move(config, List.of("missing"), List.of("a")));
		// the comments did not move
		assertEquals("before a", config.getComment("a"));
	}

	@Test
	public void testMovingAnEntryOntoItselfChangesNothing() {
		CommentedConfig config = CommentedConfig.inMemory();
		config.set("a", 1);
		config.setComment("a", "before a");
		config.getCommentLayout()
				.setComment("a", CommentTarget.VALUE, CommentPosition.INLINE, "inline a");

		ConfigComments.move(config, List.of("a"), List.of("a"));

		assertEquals("before a", config.getComment("a"));
		assertEquals("inline a", config.getCommentLayout()
				.getComment("a", CommentTarget.VALUE, CommentPosition.INLINE));
	}

	@Test
	public void testMovingAnEntryWithoutCommentKeepsTheCommentOfTheTarget() {
		CommentedConfig config = CommentedConfig.inMemory();
		config.set("a", 1);
		config.set("b", 2);
		config.setComment("b", "before b");
		config.getCommentLayout()
				.setComment("a", CommentTarget.VALUE, CommentPosition.AFTER, "after a");

		ConfigComments.move(config, List.of("a"), List.of("b"));

		// the source has no comment before its key: the one of the target is left alone
		assertEquals("before b", config.getComment("b"));
		assertEquals("after a", config.getCommentLayout()
				.getComment("b", CommentTarget.VALUE, CommentPosition.AFTER));
	}

	/**
	 * A section that is not a commented configuration has no comments to give: the move stops
	 * after the comment before the key, which the configuration holds itself.
	 */
	@Test
	public void testMovingOutOfASectionThatIsNotCommentedStopsAfterTheCommentBeforeTheKey() {
		CommentedConfig config = CommentedConfig.inMemory();
		Config plain = Config.inMemory();
		plain.set("x", 1);
		config.set("plain", plain);
		config.set("b", 2);
		config.setComment("b", "before b");

		ConfigComments.move(config, List.of("plain", "x"), List.of("b"));

		assertEquals("before b", config.getComment("b"));
		assertEquals(1, plain.<Integer>get("x"));
	}

	/**
	 * A section that keeps its comments but no layout gives the comment before its key, and nothing
	 * else.
	 */
	@Test
	public void testMovingOutOfASectionWithoutLayoutMovesTheCommentBeforeTheKeyOnly() {
		CommentedConfig config = CommentedConfig.inMemory();
		CommentedConfig section = configWithoutLayout();
		section.set("x", 1);
		section.setComment("x", "before x");
		config.set("section", section);
		config.set("b", 2);

		ConfigComments.move(config, List.of("section", "x"), List.of("b"));

		assertEquals("before x", config.getComment("b"));
		assertNull(config.getComment("section.x"));
	}

	@Test
	public void testReadingAPositionInASectionWithoutLayoutIsNull() {
		CommentedConfig config = CommentedConfig.inMemory();
		CommentedConfig section = configWithoutLayout();
		section.set("x", 1);
		config.set("section", section);

		assertNull(ConfigComments.getComment(config, List.of("section", "x"),
				CommentTarget.VALUE, CommentPosition.INLINE));
	}

	@Test
	public void testWritingAPositionInASectionWithoutLayoutDoesNothing() {
		CommentedConfig config = CommentedConfig.inMemory();
		CommentedConfig section = configWithoutLayout();
		section.set("x", 1);
		config.set("section", section);

		assertNull(ConfigComments.setComment(config, List.of("section", "x"),
				CommentTarget.VALUE, CommentPosition.INLINE, "inline x"));
		assertFalse(section.containsComment("x"));
	}

	@Test
	public void testWritingAPositionInASectionThatIsNotCommentedDoesNothing() {
		CommentedConfig config = CommentedConfig.inMemory();
		Config plain = Config.inMemory();
		plain.set("x", 1);
		config.set("plain", plain);

		assertNull(ConfigComments.setComment(config, List.of("plain", "x"),
				CommentTarget.VALUE, CommentPosition.INLINE, "inline x"));
		assertEquals(1, plain.<Integer>get("x"));
	}

	@Test
	public void testAnEmptyPathIsRefused() {
		CommentedConfig config = CommentedConfig.inMemory();
		config.set("a", 1);

		assertThrows(IllegalArgumentException.class,
				() -> ConfigComments.getComment(config, List.of(),
						CommentTarget.VALUE, CommentPosition.INLINE));
		assertThrows(IllegalArgumentException.class,
				() -> ConfigComments.setComment(config, List.of(),
						CommentTarget.VALUE, CommentPosition.INLINE, "comment"));
		assertThrows(IllegalArgumentException.class,
				() -> ConfigComments.move(config, List.of(), List.of("a")));
		assertThrows(IllegalArgumentException.class,
				() -> ConfigComments.move(config, List.of("a"), List.of()));
	}

	@Test
	public void testCopyAllIgnoresAnEmptyHeader() {
		CommentedConfig source = CommentedConfig.inMemory();
		source.setHeaderComment("");
		source.set("a", 1);

		CommentedConfig target = CommentedConfig.inMemory();
		target.setHeaderComment("kept");
		target.set("a", 1);

		ConfigComments.copyAll(source, target);

		assertEquals("kept", target.getHeaderComment());
	}

	/**
	 * The copy walks a value only when the target has the same shape: a list of another size, a
	 * section where the target has a scalar, or the other way around, are left alone.
	 */
	@Test
	public void testCopyAllDoesNotDescendIntoValuesOfAnotherShape() {
		CommentedConfig source = CommentedConfig.inMemory();
		source.set("list", List.of("a", "b"));
		source.getCommentLayout().getOrCreateListComments("list").setAbove(0, "above a");
		source.getCommentLayout().getOrCreateListComments("list").setAbove(1, "above b");
		CommentedConfig sourceSub = source.createSubConfig();
		sourceSub.set("inner", 1);
		sourceSub.setComment("inner", "before inner");
		source.set("sub", sourceSub);
		source.set("scalar", 1);

		CommentedConfig target = CommentedConfig.inMemory();
		target.set("list", List.of("a"));
		target.set("sub", 1);
		target.set("scalar", target.createSubConfig());
		target.set("scalar.other", 2);

		ConfigComments.copyAll(source, target);

		// nothing was created, no value was replaced
		assertEquals(List.of("a"), target.<List<Object>>get("list"));
		assertEquals(1, target.<Integer>get("sub"));
		assertEquals(2, target.<Integer>get("scalar.other"));
		assertFalse(target.contains("scalar.inner"));
	}

	@Test
	public void testCopyAllDoesNotDescendIntoAListWhereTheTargetHasAScalar() {
		CommentedConfig source = CommentedConfig.inMemory();
		CommentedConfig inList = source.createSubConfig();
		inList.set("inner", 1);
		inList.setComment("inner", "before inner");
		source.set("other", List.of(inList));

		CommentedConfig target = CommentedConfig.inMemory();
		target.set("other", 5);

		ConfigComments.copyAll(source, target);

		assertEquals(5, target.<Integer>get("other"));
	}

	@Test
	public void testMovingIntoASectionThatIsNotCommentedStopsAfterTheCommentBeforeTheKey() {
		CommentedConfig config = CommentedConfig.inMemory();
		CommentedConfig section = config.createSubConfig();
		section.set("x", 1);
		section.getCommentLayout()
				.setComment("x", CommentTarget.VALUE, CommentPosition.INLINE, "inline x");
		config.set("section", section);
		Config plain = Config.inMemory();
		plain.set("y", 2);
		config.set("plain", plain);

		ConfigComments.move(config, List.of("section", "x"), List.of("plain", "y"));

		// the target section keeps no layout: the positions of the source stay where they are
		assertEquals(2, plain.<Integer>get("y"));
		assertEquals("inline x", section.getCommentLayout()
				.getComment("x", CommentTarget.VALUE, CommentPosition.INLINE));
	}

	@Test
	public void testMovingIntoASectionWithoutLayoutStopsAfterTheCommentBeforeTheKey() {
		CommentedConfig config = CommentedConfig.inMemory();
		CommentedConfig section = config.createSubConfig();
		section.set("x", 1);
		section.setComment("x", "before x");
		section.getCommentLayout()
				.setComment("x", CommentTarget.VALUE, CommentPosition.INLINE, "inline x");
		config.set("section", section);
		CommentedConfig withoutLayout = configWithoutLayout();
		withoutLayout.set("y", 2);
		config.set("noLayout", withoutLayout);

		ConfigComments.move(config, List.of("section", "x"), List.of("noLayout", "y"));

		// the comment before the key is the comment of the configuration: it moves, the position
		// stays on the source
		assertEquals("before x", config.getComment("noLayout.y"));
		assertEquals("inline x", section.getCommentLayout()
				.getComment("x", CommentTarget.VALUE, CommentPosition.INLINE));
	}

	@Test
	public void testCopyAllIgnoresAnEmptyComment() {
		CommentedConfig source = CommentedConfig.inMemory();
		source.set("a", 1);
		source.set("b", 2);
		source.setComment("a", "");
		source.setComment("b", "before b");

		CommentedConfig target = CommentedConfig.inMemory();
		target.set("a", 1);
		target.set("b", 2);
		target.setComment("a", "kept");

		ConfigComments.copyAll(source, target);

		// an empty comment is a removal: it does not erase the comment of the target
		assertEquals("kept", target.getComment("a"));
		assertEquals("before b", target.getComment("b"));
	}

	@Test
	public void testCopyAllCopiesTheIndexThatHasOnlyAnInlineComment() {
		CommentedConfig source = CommentedConfig.inMemory();
		source.set("list", List.of("a", "b"));
		ListComments sourceComments = source.getCommentLayout().getOrCreateListComments("list");
		sourceComments.setAbove(0, "above a");
		sourceComments.setInline(0, "inline a");
		sourceComments.setInline(1, "inline b");

		CommentedConfig target = CommentedConfig.inMemory();
		target.set("list", List.of("a", "b"));

		ConfigComments.copyAll(source, target);

		ListComments targetComments = target.getCommentLayout().getListComments("list");
		assertNotNull(targetComments);
		assertEquals("above a", targetComments.getAbove(0));
		assertEquals("inline a", targetComments.getInline(0));
		assertNull(targetComments.getAbove(1));
		assertEquals("inline b", targetComments.getInline(1));
	}
}
