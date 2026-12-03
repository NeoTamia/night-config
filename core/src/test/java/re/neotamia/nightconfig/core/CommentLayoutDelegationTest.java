package re.neotamia.nightconfig.core;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.concurrent.StampedConfig;
import re.neotamia.nightconfig.core.concurrent.SynchronizedConfig;
import re.neotamia.nightconfig.core.conversion.ConvertedCommentedConfig;

import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Every implementation and wrapper of {@code core} returns a layout that reflects the writes made
 * through another view of the same configuration, and an unmodifiable view returns an unmodifiable
 * layout.
 *
 * @author NeoTamia
 */
class CommentLayoutDelegationTest {
	private static final String INLINE = "inline value";
	private static final String AFTER = "after key";

	/**
	 * Writes through the writable view, reads through the other one.
	 */
	private static void assertShared(CommentLayout writer, UnmodifiableCommentLayout reader) {
		writer.setComment("key", CommentTarget.VALUE, CommentPosition.INLINE, INLINE);
		assertEquals(INLINE, reader.getComment("key", CommentTarget.VALUE, CommentPosition.INLINE));

		writer.setComment("key", CommentTarget.VALUE, CommentPosition.INLINE, null);
		assertNull(reader.getComment("key", CommentTarget.VALUE, CommentPosition.INLINE));
	}

	@Test
	public void testInMemoryViews() {
		CommentedConfig config = CommentedConfig.inMemory();
		CommentLayout layout = config.getCommentLayout();
		assertNotNull(layout);

		// the checked view delegates to the same layout
		CommentedConfig checked = config.checked();
		assertNotNull(checked.getCommentLayout());
		assertShared(layout, checked.getCommentLayout());
		checked.getCommentLayout()
				.setComment("other", CommentTarget.KEY, CommentPosition.AFTER, AFTER);
		assertEquals(AFTER, layout.getComment("other", CommentTarget.KEY, CommentPosition.AFTER));
	}

	@Test
	public void testUnmodifiableView() {
		CommentedConfig config = CommentedConfig.inMemory();
		CommentLayout layout = config.getCommentLayout();
		UnmodifiableCommentedConfig view = config.unmodifiable();

		UnmodifiableCommentLayout viewLayout = view.getCommentLayout();
		assertNotNull(viewLayout);
		assertFalse(viewLayout instanceof CommentLayout);

		assertShared(layout, viewLayout);

		layout.setComment("key", CommentTarget.KEY, CommentPosition.AFTER, AFTER);
		assertEquals(AFTER, viewLayout.getComment("key", CommentTarget.KEY, CommentPosition.AFTER));
	}

	@Test
	public void testFakesHaveNoLayout() {
		Config config = Config.inMemory();
		assertNull(CommentedConfig.fake(config).getCommentLayout());
		assertNull(UnmodifiableCommentedConfig.fake(config).getCommentLayout());
	}

	@Test
	public void testStampedConfig() {
		StampedConfig config = new StampedConfig();
		CommentLayout layout = config.getCommentLayout();
		assertNotNull(layout);

		// the locked read view reflects the writes of the config
		assertShared(layout,
			config.bulkCommentedRead(UnmodifiableCommentedConfig::getCommentLayout));

		// the unmodifiable view is not writable
		UnmodifiableCommentLayout readOnlyView =
				config.bulkCommentedRead(UnmodifiableCommentedConfig::getCommentLayout);
		assertFalse(readOnlyView instanceof CommentLayout);

		// the writable view writes to the same layout
		config.bulkCommentedUpdate(view -> {
			view.getCommentLayout()
					.setComment("other", CommentTarget.KEY, CommentPosition.AFTER, AFTER);
		});
		assertEquals(AFTER, layout.getComment("other", CommentTarget.KEY, CommentPosition.AFTER));

		// removing an entry drops its layout
		config.set("key", 1);
		layout.setComment("key", CommentTarget.VALUE, CommentPosition.INLINE, INLINE);
		config.remove("key");
		assertNull(layout.getComment("key", CommentTarget.VALUE, CommentPosition.INLINE));

		// clearing the config clears the layout
		layout.setComment("other", CommentTarget.KEY, CommentPosition.AFTER, AFTER);
		config.clear();
		assertNull(layout.getComment("other", CommentTarget.KEY, CommentPosition.AFTER));
	}

	@Test
	public void testSynchronizedConfig() {
		SynchronizedConfig config = SynchronizedConfig.convert(CommentedConfig.inMemory());
		CommentLayout layout = config.getCommentLayout();
		assertNotNull(layout);

		assertShared(layout,
			config.bulkCommentedRead(UnmodifiableCommentedConfig::getCommentLayout));

		config.bulkCommentedUpdate(view -> {
			view.getCommentLayout()
					.setComment("other", CommentTarget.KEY, CommentPosition.AFTER, AFTER);
		});
		assertEquals(AFTER, layout.getComment("other", CommentTarget.KEY, CommentPosition.AFTER));
	}

	@Test
	public void testConvertedConfig() {
		CommentedConfig config = CommentedConfig.inMemory();
		ConvertedCommentedConfig converted =
				new ConvertedCommentedConfig(config, Function.identity(), Function.identity(),
						o -> true);

		CommentLayout convertedLayout = converted.getCommentLayout();
		assertNotNull(convertedLayout);
		assertShared(convertedLayout,
				(UnmodifiableCommentLayout) config.getCommentLayout());

		config.getCommentLayout().setComment("other",
			CommentTarget.KEY, CommentPosition.AFTER, AFTER);
		assertEquals(AFTER,
				convertedLayout.getComment("other", CommentTarget.KEY, CommentPosition.AFTER));
	}
}
