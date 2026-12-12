package re.neotamia.nightconfig.core;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.concurrent.StampedConfig;
import re.neotamia.nightconfig.core.serde.SerdeContext;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Contract of the comment layout: the six positions, their independence, the blank lines, the
 * footer and the list comments.
 *
 * @author NeoTamia
 */
class CommentLayoutTest {

	@Test
	public void testSixPositionsAreIndependent() {
		CommentLayout layout = new SimpleCommentLayout(false);

		assertNull(layout.setComment("key", CommentTarget.KEY, CommentPosition.INLINE,
				"inline key"));
		assertNull(layout.setComment("key", CommentTarget.KEY, CommentPosition.AFTER, "after key"));
		assertNull(layout.setComment("key", CommentTarget.VALUE, CommentPosition.BEFORE,
				"before value"));
		assertNull(layout.setComment("key", CommentTarget.VALUE, CommentPosition.INLINE,
				"inline value"));
		assertNull(layout.setComment("key", CommentTarget.VALUE, CommentPosition.AFTER,
				"after value"));

		assertEquals("inline key",
			layout.getComment("key", CommentTarget.KEY, CommentPosition.INLINE));
		assertEquals("after key",
			layout.getComment("key", CommentTarget.KEY, CommentPosition.AFTER));
		assertEquals("before value",
			layout.getComment("key", CommentTarget.VALUE, CommentPosition.BEFORE));
		assertEquals("inline value",
			layout.getComment("key", CommentTarget.VALUE, CommentPosition.INLINE));
		assertEquals("after value",
			layout.getComment("key", CommentTarget.VALUE, CommentPosition.AFTER));

		// writing one position changes neither the four others of the entry nor another entry
		assertEquals("inline key",
				layout.setComment("key",
					CommentTarget.KEY, CommentPosition.INLINE, "other inline key"));
		assertEquals("other inline key",
				layout.getComment("key", CommentTarget.KEY, CommentPosition.INLINE));
		assertEquals("after key",
			layout.getComment("key", CommentTarget.KEY, CommentPosition.AFTER));
		assertEquals("before value",
			layout.getComment("key", CommentTarget.VALUE, CommentPosition.BEFORE));
		assertEquals("inline value",
			layout.getComment("key", CommentTarget.VALUE, CommentPosition.INLINE));
		assertEquals("after value",
			layout.getComment("key", CommentTarget.VALUE, CommentPosition.AFTER));
	}

	@Test
	public void testInlineRefusesSeveralLines() {
		CommentLayout layout = new SimpleCommentLayout(false);

		assertThrows(IllegalArgumentException.class,
				() -> layout.setComment("key",
					CommentTarget.KEY, CommentPosition.INLINE, "one\ntwo"));
		assertThrows(IllegalArgumentException.class,
				() -> layout.setComment("key",
					CommentTarget.VALUE, CommentPosition.INLINE, "one\ntwo"));

		// before and after accept several lines
		layout.setComment("key", CommentTarget.KEY, CommentPosition.AFTER, "one\ntwo");
		layout.setComment("key", CommentTarget.VALUE, CommentPosition.BEFORE, "one\ntwo");
		layout.setComment("key", CommentTarget.VALUE, CommentPosition.AFTER, "one\ntwo");

		assertEquals("one\ntwo",
			layout.getComment("key", CommentTarget.KEY, CommentPosition.AFTER));
		assertEquals("one\ntwo",
			layout.getComment("key", CommentTarget.VALUE, CommentPosition.BEFORE));
		assertEquals("one\ntwo",
			layout.getComment("key", CommentTarget.VALUE, CommentPosition.AFTER));
	}

	@Test
	public void testAnInlineCommentWithACarriageReturnIsRefused() {
		CommentLayout layout = new SimpleCommentLayout(false);

		assertThrows(IllegalArgumentException.class, () -> layout.setComment("key",
				CommentTarget.VALUE, CommentPosition.INLINE, "one\rtwo"));
		assertThrows(IllegalArgumentException.class, () -> layout.setComment("key",
				CommentTarget.KEY, CommentPosition.INLINE, "one\rtwo"));
		assertThrows(IllegalArgumentException.class,
				() -> layout.getOrCreateListComments("list").setInline(0, "one\rtwo"));
		// a block position accepts several lines
		layout.setComment("key", CommentTarget.KEY, CommentPosition.AFTER, "one\rtwo");
		assertEquals("one\rtwo",
				layout.getComment("key", CommentTarget.KEY, CommentPosition.AFTER));
	}

	@Test
	public void testBeforeAKeyIsRefused() {
		CommentLayout layout = new SimpleCommentLayout(false);

		assertThrows(IllegalArgumentException.class,
				() -> layout.setComment("key",
					CommentTarget.KEY, CommentPosition.BEFORE, "comment"));
		assertThrows(IllegalArgumentException.class,
				() -> layout.getComment("key", CommentTarget.KEY, CommentPosition.BEFORE));

		// the comment before the key is the comment of the entry, and it is not stored here
		assertTrue(layout.isEmpty());
	}

	@Test
	public void testEmptyCommentRemovesAndReturnsThePreviousOne() {
		CommentLayout layout = new SimpleCommentLayout(false);

		layout.setComment("key", CommentTarget.VALUE, CommentPosition.INLINE, "comment");
		assertEquals("comment",
				layout.setComment("key", CommentTarget.VALUE, CommentPosition.INLINE, ""));
		assertNull(layout.getComment("key", CommentTarget.VALUE, CommentPosition.INLINE));
		assertTrue(layout.isEmpty());

		layout.setComment("key", CommentTarget.VALUE, CommentPosition.INLINE, "comment");
		assertEquals("comment",
				layout.setComment("key", CommentTarget.VALUE, CommentPosition.INLINE, null));
		assertNull(layout.getComment("key", CommentTarget.VALUE, CommentPosition.INLINE));
	}

	/**
	 * {@code isEmpty()} is false as soon as anything is stored, whatever the kind of comment.
	 */
	@Test
	public void testIsEmptyIsFalseForEachKindOfContent() {
		CommentLayout layout = new SimpleCommentLayout(false);
		assertTrue(layout.isEmpty());

		layout.setComment("key", CommentTarget.KEY, CommentPosition.INLINE, "inline key");
		assertFalse(layout.isEmpty());
		layout.clear();

		layout.setComment("key", CommentTarget.KEY, CommentPosition.AFTER, "after key");
		assertFalse(layout.isEmpty());
		layout.clear();

		layout.setComment("key", CommentTarget.VALUE, CommentPosition.BEFORE, "before value");
		assertFalse(layout.isEmpty());
		layout.clear();

		layout.setComment("key", CommentTarget.VALUE, CommentPosition.INLINE, "inline value");
		assertFalse(layout.isEmpty());
		layout.clear();

		layout.setComment("key", CommentTarget.VALUE, CommentPosition.AFTER, "after value");
		assertFalse(layout.isEmpty());
		layout.clear();

		layout.getOrCreateListComments("list").setAbove(0, "above 1");
		assertFalse(layout.isEmpty());
		layout.clear();

		layout.setBlankLinesBefore("key", 1);
		assertFalse(layout.isEmpty());
		layout.clear();

		layout.setFooterComment("footer");
		assertFalse(layout.isEmpty());
		layout.clear();

		layout.setBlankLinesBeforeFooter(1);
		assertFalse(layout.isEmpty());
		layout.clear();

		assertTrue(layout.isEmpty());
	}

	@Test
	public void testBlankLinesBeforeZeroIsNotStored() {
		CommentLayout layout = new SimpleCommentLayout(false);

		assertTrue(layout.isEmpty());
		assertEquals(0, layout.getBlankLinesBefore("key"));

		layout.setBlankLinesBefore("key", 2);
		assertEquals(2, layout.getBlankLinesBefore("key"));
		assertFalse(layout.isEmpty());

		layout.setBlankLinesBefore("key", 0);
		assertEquals(0, layout.getBlankLinesBefore("key"));
		assertTrue(layout.isEmpty());

		assertThrows(IllegalArgumentException.class, () -> layout.setBlankLinesBefore("key", -1));
	}

	@Test
	public void testFooter() {
		CommentLayout layout = new SimpleCommentLayout(false);

		assertNull(layout.getFooterComment());
		assertEquals(0, layout.getBlankLinesBeforeFooter());

		assertNull(layout.setFooterComment("end of section"));
		assertEquals("end of section", layout.getFooterComment());
		assertFalse(layout.isEmpty());

		layout.setBlankLinesBeforeFooter(1);
		assertEquals(1, layout.getBlankLinesBeforeFooter());
		layout.setBlankLinesBeforeFooter(0);
		assertEquals(0, layout.getBlankLinesBeforeFooter());
		assertThrows(IllegalArgumentException.class, () -> layout.setBlankLinesBeforeFooter(-1));

		assertEquals("end of section", layout.setFooterComment(""));
		assertNull(layout.getFooterComment());
		assertTrue(layout.isEmpty());
	}

	@Test
	public void testReadingListCommentsNeverCreatesThem() {
		CommentLayout layout = new SimpleCommentLayout(false);

		assertNull(layout.getListComments("list"));
		assertTrue(layout.isEmpty());

		// and an unmodifiable view does not create them either
		UnmodifiableCommentLayout view = UnmodifiableCommentLayout.view(layout);
		assertNotNull(view);
		assertNull(view.getListComments("list"));
		assertTrue(layout.isEmpty());

		layout.getOrCreateListComments("list").setAbove(0, "above 1");
		assertNotNull(layout.getListComments("list"));
		assertNotNull(view.getListComments("list"));
		assertEquals("above 1", view.getListComments("list").getAbove(0));
	}

	@Test
	public void testListComments() {
		CommentLayout layout = new SimpleCommentLayout(false);

		ListComments comments = layout.getOrCreateListComments("list");
		assertNotNull(comments);
		assertTrue(comments.isEmpty());
		assertNull(comments.getAbove(0));
		assertNull(comments.getInline(0));
		assertNull(comments.getFingerprint());

		comments.setAbove(0, "above 1");
		comments.setInline(0, "inline 1");
		comments.setAbove(1, "above 2");
		assertEquals("above 1", comments.getAbove(0));
		assertEquals("inline 1", comments.getInline(0));
		assertEquals("above 2", comments.getAbove(1));
		assertNull(comments.getAbove(2));

		assertEquals("above 1", comments.setAbove(0, ""));
		assertNull(comments.getAbove(0));
		assertFalse(comments.isEmpty());

		assertThrows(IllegalArgumentException.class, () -> comments.setAbove(-1, "comment"));
		assertThrows(IllegalArgumentException.class, () -> comments.setInline(0, "one\ntwo"));

		List<Object> list = List.of("a", "b");
		UnmodifiableListComments.ListFingerprint fingerprint =
				UnmodifiableListComments.ListFingerprint.of(list);
		comments.setFingerprint(fingerprint);
		assertEquals(fingerprint, comments.getFingerprint());

		assertEquals(comments, layout.removeListComments("list"));
		assertNull(layout.removeListComments("list"));
		assertNull(layout.getListComments("list"));
	}

	@Test
	public void testRemoveEntryAndClear() {
		CommentLayout layout = new SimpleCommentLayout(false);

		layout.setComment("key", CommentTarget.VALUE, CommentPosition.INLINE, "inline value");
		layout.setComment("key", CommentTarget.KEY, CommentPosition.AFTER, "after key");
		layout.setComment("other", CommentTarget.VALUE, CommentPosition.BEFORE, "before value");
		layout.setBlankLinesBefore("key", 1);
		layout.getOrCreateListComments("key").setAbove(0, "above 1");
		layout.setFooterComment("footer");

		layout.removeEntry("key");
		assertNull(layout.getComment("key", CommentTarget.VALUE, CommentPosition.INLINE));
		assertNull(layout.getComment("key", CommentTarget.KEY, CommentPosition.AFTER));
		assertEquals(0, layout.getBlankLinesBefore("key"));
		assertNull(layout.getListComments("key"));
		// other entries are untouched
		assertEquals("before value",
				layout.getComment("other", CommentTarget.VALUE, CommentPosition.BEFORE));
		assertEquals("footer", layout.getFooterComment());

		layout.clear();
		assertTrue(layout.isEmpty());
		assertNull(layout.getComment("other", CommentTarget.VALUE, CommentPosition.BEFORE));
		assertNull(layout.getFooterComment());
	}

	@Test
	public void testConfigKeepsItsLayoutOnSetAndDropsItOnRemove() {
		CommentedConfig config = CommentedConfig.inMemory();
		config.set("a", 1);
		CommentLayout layout = config.getCommentLayout();
		assertNotNull(layout);
		assertTrue(layout.isEmpty());

		layout.setComment("a", CommentTarget.VALUE, CommentPosition.INLINE, "inline a");
		assertEquals("inline a",
				config.getCommentLayout().getComment("a",
					CommentTarget.VALUE, CommentPosition.INLINE));

		// replacing the value keeps the layout: the comments belong to the entry, not the value
		config.set("a", 2);
		assertEquals(2, config.getInt("a"));
		assertEquals("inline a",
				config.getCommentLayout().getComment("a",
					CommentTarget.VALUE, CommentPosition.INLINE));

		// removing the entry drops its layout
		config.remove("a");
		assertNull(config.getCommentLayout()
				.getComment("a", CommentTarget.VALUE, CommentPosition.INLINE));
		assertTrue(config.getCommentLayout().isEmpty());
	}

	@Test
	public void testRemoveDropsTheLayoutOfTheSectionThatHoldsTheEntry() {
		CommentedConfig config = CommentedConfig.inMemory();
		CommentedConfig sub = config.createSubConfig();
		sub.set("b", 1);
		config.set("sub", sub);
		sub.getCommentLayout().setComment("b",
			CommentTarget.VALUE, CommentPosition.BEFORE, "before b");

		config.remove("sub.b");

		assertNull(sub.getCommentLayout()
				.getComment("b", CommentTarget.VALUE, CommentPosition.BEFORE));
		assertTrue(sub.getCommentLayout().isEmpty());
	}

	/**
	 * A section that is not a commented configuration has no layout to update: removing one of its
	 * entries succeeds and leaves the layouts alone.
	 */
	@Test
	public void testRemoveInsideASectionThatIsNotCommented() {
		CommentedConfig config = CommentedConfig.inMemory();
		Config plain = Config.inMemory();
		plain.set("x", 1);
		config.set("plain", plain);
		config.getCommentLayout().setComment("other",
				CommentTarget.VALUE, CommentPosition.INLINE, "inline other");

		assertEquals(1, (int) config.<Integer>remove("plain.x"));

		assertFalse(plain.contains("x"));
		assertEquals("inline other", config.getCommentLayout()
				.getComment("other", CommentTarget.VALUE, CommentPosition.INLINE));
	}

	@Test
	public void testStampedConfigRemoveAllWithAConfigThatHidesItsValueMap() {
		StampedConfig config = new StampedConfig();
		config.set("a", 1);
		config.set("b", 2);
		CommentLayout layout = config.getCommentLayout();
		layout.setComment("a", CommentTarget.VALUE, CommentPosition.INLINE, "inline a");
		layout.setComment("b", CommentTarget.VALUE, CommentPosition.INLINE, "inline b");

		// a configuration that only exposes its entries
		UnmodifiableConfig other = new UnmodifiableConfig() {
			@Override
			public <T> T getRaw(List<String> path) {
				return "b".equals(path.get(0)) ? (T) Integer.valueOf(2) : null;
			}

			@Override
			public boolean contains(List<String> path) {
				return "b".equals(path.get(0));
			}

			@Override
			public int size() {
				return 1;
			}

			@Override
			public Map<String, Object> valueMap() {
				throw new UnsupportedOperationException();
			}

			@Override
			public Set<? extends UnmodifiableConfig.Entry> entrySet() {
				return Set.of(new UnmodifiableConfig.Entry() {
					@Override
					public String getKey() {
						return "b";
					}

					@Override
					public <T> T getRawValue() {
						return (T) Integer.valueOf(2);
					}
				});
			}

			@Override
			public ConfigFormat<?> configFormat() {
				return InMemoryCommentedFormat.defaultInstance();
			}

			@Override
			public SerdeContext getSerdeContext() {
				return null;
			}
		};

		config.removeAll(other);

		// the entry that the other configuration holds is removed, with its layout
		assertFalse(config.contains("b"));
		assertNull(layout.getComment("b", CommentTarget.VALUE, CommentPosition.INLINE));
		assertEquals("inline a",
				layout.getComment("a", CommentTarget.VALUE, CommentPosition.INLINE));
	}

	@Test
	public void testClearCommentsClearsTheLayoutsRecursively() {
		CommentedConfig config = CommentedConfig.inMemory();
		CommentedConfig sub = config.createSubConfig();
		sub.set("b", 1);
		config.set("sub", sub);
		config.set("a", 1);

		config.getCommentLayout().setComment("a",
			CommentTarget.VALUE, CommentPosition.INLINE, "inline a");
		config.getCommentLayout().setFooterComment("footer of the root");
		sub.getCommentLayout().setComment("b", CommentTarget.KEY, CommentPosition.AFTER, "after b");

		config.clearComments();

		assertTrue(config.getCommentLayout().isEmpty());
		assertTrue(sub.getCommentLayout().isEmpty());
		assertEquals(1, sub.getInt("b"));
	}

	@Test
	public void testClearDropsTheLayouts() {
		CommentedConfig config = CommentedConfig.inMemory();
		config.set("a", 1);
		config.getCommentLayout().setComment("a",
			CommentTarget.VALUE, CommentPosition.INLINE, "inline a");

		config.clear();

		assertTrue(config.getCommentLayout().isEmpty());
		assertEquals(0, config.size());
	}

	@Test
	public void testClearKeepsTheFooterAndItsBlankLines() {
		CommentedConfig config = CommentedConfig.inMemory();
		config.set("a", 1);
		config.setComment("a", "before a");
		CommentLayout layout = config.getCommentLayout();
		layout.setComment("a", CommentTarget.VALUE, CommentPosition.INLINE, "inline a");
		layout.setFooterComment("end of section");
		layout.setBlankLinesBeforeFooter(2);

		config.clear();

		// the entries are gone, with their layout
		assertEquals(0, config.size());
		assertNull(config.getComment("a"));
		assertNull(layout.getComment("a", CommentTarget.VALUE, CommentPosition.INLINE));
		// the footer belongs to the section, not to its entries
		assertEquals("end of section", layout.getFooterComment());
		assertEquals(2, layout.getBlankLinesBeforeFooter());
	}

	@Test
	public void testClearCommentsDropsTheFooter() {
		CommentedConfig config = CommentedConfig.inMemory();
		config.set("a", 1);
		config.getCommentLayout().setFooterComment("end of section");

		config.clearComments();

		assertNull(config.getCommentLayout().getFooterComment());
		assertTrue(config.getCommentLayout().isEmpty());
	}

	@Test
	public void testStampedConfigClearKeepsTheFooter() {
		StampedConfig config = new StampedConfig();
		config.set("a", 1);
		CommentLayout layout = config.getCommentLayout();
		layout.setComment("a", CommentTarget.VALUE, CommentPosition.INLINE, "inline a");
		layout.setFooterComment("end of section");

		config.clear();

		assertEquals(0, config.size());
		assertNull(layout.getComment("a", CommentTarget.VALUE, CommentPosition.INLINE));
		assertEquals("end of section", layout.getFooterComment());
	}

	@Test
	public void testStampedConfigClearCommentsDropsTheLayout() {
		StampedConfig config = new StampedConfig();
		config.set("a", 1);
		CommentLayout layout = config.getCommentLayout();
		layout.setComment("a", CommentTarget.VALUE, CommentPosition.INLINE, "inline a");
		layout.setFooterComment("end of section");

		config.clearComments();

		assertNull(config.getComment("a"));
		assertNull(layout.getComment("a", CommentTarget.VALUE, CommentPosition.INLINE));
		assertNull(layout.getFooterComment());
	}

	@Test
	public void testStampedConfigBulkClearDropsTheLayoutOfTheVanishedEntries() {
		StampedConfig config = new StampedConfig();
		config.set("a", 1);
		CommentLayout layout = config.getCommentLayout();
		layout.setComment("a", CommentTarget.VALUE, CommentPosition.INLINE, "old inline a");
		layout.setFooterComment("end of section");

		// a reparsing in REPLACE mode goes through the bulk view
		config.bulkCommentedUpdate(view -> {
			view.clear();
		});

		assertNull(layout.getComment("a", CommentTarget.VALUE, CommentPosition.INLINE));
		assertEquals("end of section", layout.getFooterComment());
	}

	@Test
	public void testStampedConfigRemoveAllDropsTheLayout() {
		StampedConfig config = new StampedConfig();
		config.set("a", 1);
		config.set("b", 2);
		CommentLayout layout = config.getCommentLayout();
		layout.setComment("a", CommentTarget.VALUE, CommentPosition.INLINE, "inline a");
		layout.setComment("b", CommentTarget.VALUE, CommentPosition.INLINE, "inline b");

		CommentedConfig other = CommentedConfig.inMemory();
		other.set("a", 1);
		config.removeAll(other);

		assertNull(layout.getComment("a", CommentTarget.VALUE, CommentPosition.INLINE));
		assertEquals("inline b",
			layout.getComment("b", CommentTarget.VALUE, CommentPosition.INLINE));
	}

	/** A config of core that records the calls to clearComments. */
	private static final class RecordingConfig extends AbstractCommentedConfig {
		private boolean clearCommentsCalled;

		private RecordingConfig() {
			super(false);
		}

		@Override
		public void clearComments() {
			clearCommentsCalled = true;
			super.clearComments();
		}

		@Override
		public ConfigFormat<?> configFormat() {
			return InMemoryCommentedFormat.defaultInstance();
		}

		@Override
		public CommentedConfig createSubConfig() {
			return new RecordingConfig();
		}

		@Override
		public RecordingConfig clone() {
			return new RecordingConfig();
		}
	}

	@Test
	public void testStampedConfigRemoveAllWithItselfThrows() {
		StampedConfig config = new StampedConfig();
		config.set("a", 1);

		// the origin behaviour: a StampedConfig refuses to remove itself
		assertThrows(IllegalArgumentException.class, () -> config.removeAll(config));
		assertEquals(1, config.getInt("a"));
	}

	@Test
	public void testClearKeepsTheFooterAndCallsClearComments() {
		RecordingConfig config = new RecordingConfig();
		config.set("a", 1);
		config.setComment("a", "before a");
		config.getCommentLayout().setComment("a", CommentTarget.VALUE, CommentPosition.INLINE,
				"inline a");
		config.getCommentLayout().setFooterComment("footer");

		config.clear();

		assertTrue(config.clearCommentsCalled);
		assertNull(config.getCommentLayout().getComment("a", CommentTarget.VALUE,
				CommentPosition.INLINE));
		assertEquals("footer", config.getCommentLayout().getFooterComment());
	}

	@Test
	public void testRemoveAllWithItselfClearsTheConfig() {
		CommentedConfig config = CommentedConfig.inMemory();
		config.set("a", 1);
		config.getCommentLayout().setComment("a", CommentTarget.VALUE, CommentPosition.INLINE,
				"inline a");

		config.removeAll(config);

		assertTrue(config.isEmpty());
		assertNull(config.getCommentLayout().getComment("a", CommentTarget.VALUE,
				CommentPosition.INLINE));
	}

	@Test
	public void testStampedConfigRemoveInsideABulkUpdateDropsTheLayout() {
		StampedConfig config = new StampedConfig();
		config.set("a", 1);
		config.setComment("a", "before a");
		config.getCommentLayout().setComment("a", CommentTarget.VALUE, CommentPosition.INLINE,
				"inline a");

		config.bulkCommentedUpdate(view -> {
			view.remove("a");
		});

		assertFalse(config.contains("a"));
		assertNull(config.getCommentLayout().getComment("a", CommentTarget.VALUE,
				CommentPosition.INLINE));
	}

	@Test
	public void testStampedConfigBulkClearKeepsTheCommentsBeforeTheKeys() {
		StampedConfig config = new StampedConfig();
		config.set("a", 1);
		config.setComment("a", "before a");

		config.bulkCommentedUpdate(view -> {
			view.clear();
		});

		assertTrue(config.isEmpty());
		// the comments before the keys belong to the commentMap, like clear(): they stay
		assertEquals("before a", config.getComment("a"));
	}

	@Test
	public void testInMemoryRemoveAllDropsTheLayout() {
		CommentedConfig config = CommentedConfig.inMemory();
		config.set("a", 1);
		config.set("b", 2);
		CommentLayout layout = config.getCommentLayout();
		layout.setComment("a", CommentTarget.VALUE, CommentPosition.INLINE, "inline a");
		layout.setComment("b", CommentTarget.VALUE, CommentPosition.INLINE, "inline b");
		layout.setBlankLinesBefore("a", 1);

		CommentedConfig other = CommentedConfig.inMemory();
		other.set("a", 1);
		config.removeAll(other);

		assertFalse(config.contains("a"));
		assertNull(layout.getComment("a", CommentTarget.VALUE, CommentPosition.INLINE));
		assertEquals(0, layout.getBlankLinesBefore("a"));
		assertEquals("inline b",
			layout.getComment("b", CommentTarget.VALUE, CommentPosition.INLINE));
	}

	@Test
	public void testStampedConfigReplaceContentByAccumulatorKeepsTheComments() {
		StampedConfig config = new StampedConfig();
		StampedConfig.Accumulator accumulator = config.newAccumulator();
		accumulator.set("a", 1);
		CommentLayout accumulatorLayout = accumulator.getCommentLayout();
		accumulatorLayout.setComment("a", CommentTarget.VALUE, CommentPosition.INLINE, "inline a");
		accumulatorLayout.setFooterComment("end of section");

		config.replaceContentBy(accumulator);

		CommentLayout layout = config.getCommentLayout();
		assertEquals("inline a",
			layout.getComment("a", CommentTarget.VALUE, CommentPosition.INLINE));
		assertEquals("end of section", layout.getFooterComment());
	}
}
