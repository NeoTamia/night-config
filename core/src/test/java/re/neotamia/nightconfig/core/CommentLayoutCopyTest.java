package re.neotamia.nightconfig.core;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.concurrent.StampedConfig;
import re.neotamia.nightconfig.core.concurrent.SynchronizedConfig;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * The comment layout travels with the comments on every copy and conversion path: copying a
 * configuration, cloning it, converting it to a concurrent one, and the accumulator copies.
 *
 * @author NeoTamia
 */
class CommentLayoutCopyTest {
	private static CommentedConfig commentedSource() {
		CommentedConfig config = CommentedConfig.inMemory();
		config.setHeaderComment("header");
		config.set("a", 1);
		config.setComment("a", "before a");
		CommentedConfig sub = config.createSubConfig();
		sub.set("b", 2);
		sub.setComment("b", "before b");
		sub.getCommentLayout()
				.setComment("b", CommentTarget.VALUE, CommentPosition.INLINE, "inline b");
		config.set("sub", sub);

		CommentLayout layout = config.getCommentLayout();
		layout.setComment("a", CommentTarget.VALUE, CommentPosition.INLINE, "inline a");
		layout.setBlankLinesBefore("a", 1);
		layout.setFooterComment("footer");
		layout.getOrCreateListComments("a").setAbove(0, "above 1");
		return config;
	}

	private static void assertSourceComments(UnmodifiableCommentedConfig copy) {
		assertEquals("header", copy.getHeaderComment());
		assertEquals("before a", copy.getComment("a"));
		CommentLayout layout = (CommentLayout) copy.getCommentLayout();
		assertNotNull(layout);
		assertEquals("inline a",
			layout.getComment("a", CommentTarget.VALUE, CommentPosition.INLINE));
		assertEquals(1, layout.getBlankLinesBefore("a"));
		assertEquals("footer", layout.getFooterComment());
		assertEquals("above 1", layout.getListComments("a").getAbove(0));

		CommentedConfig sub = copy.getRaw(List.of("sub"));
		assertEquals("before b", sub.getComment("b"));
	}

	@Test
	public void testCopyKeepsTheLayout() {
		assertSourceComments(CommentedConfig.copy(commentedSource()));
	}

	@Test
	public void testConcurrentCopyKeepsTheLayout() {
		assertSourceComments(CommentedConfig.concurrentCopy(commentedSource()));
	}

	@Test
	public void testCloneKeepsTheCommentsAndTheLayout() {
		CommentedConfig source = commentedSource();

		AbstractCommentedConfig clone = ((AbstractCommentedConfig) source).clone();

		assertSourceComments(clone);
	}

	@Test
	public void testSynchronizedConvertKeepsTheLayout() {
		assertSourceComments(SynchronizedConfig.convert(commentedSource()));
	}

	@Test
	public void testSynchronizedReplaceContentByKeepsTheLayout() {
		SynchronizedConfig config = SynchronizedConfig.convert(CommentedConfig.inMemory());

		config.replaceContentBy(commentedSource());

		assertSourceComments(config);
	}

	@Test
	public void testStampedAccumulatorCopyKeepsTheLayout() {
		StampedConfig config = new StampedConfig();
		CommentedConfig source = commentedSource();
		config.putAll(source);
		config.putAllComments(source);
		config.getCommentLayout()
				.setComment("a", CommentTarget.VALUE, CommentPosition.INLINE, "inline a");
		config.getCommentLayout().setFooterComment("footer");

		StampedConfig.Accumulator copy = config.newAccumulatorCopy();

		CommentLayout layout = copy.getCommentLayout();
		assertEquals("inline a",
			layout.getComment("a", CommentTarget.VALUE, CommentPosition.INLINE));
		assertEquals("footer", layout.getFooterComment());
	}

	@Test
	public void testCopyOfASynchronizedConfigKeepsTheLayout() {
		// the layout of a SynchronizedConfig is a delegate, not a SimpleCommentLayout
		assertSourceComments(CommentedConfig.copy(SynchronizedConfig.convert(commentedSource())));
	}

	@Test
	public void testCopyOfAnUnmodifiableViewKeepsTheLayout() {
		assertSourceComments(CommentedConfig.copy(commentedSource().unmodifiable()));
	}

	@Test
	public void testStampedConversionOfASynchronizedSubConfigKeepsTheFooter() {
		CommentedConfig source = CommentedConfig.inMemory();
		SynchronizedConfig sub = SynchronizedConfig.convert(CommentedConfig.inMemory());
		sub.set("b", 2);
		sub.getCommentLayout().setComment("b", CommentTarget.VALUE, CommentPosition.INLINE,
				"inline b");
		sub.getCommentLayout().setFooterComment("footer of the sub-section");
		source.set("sub", sub);

		StampedConfig config = new StampedConfig();
		config.putAll(source);

		CommentedConfig converted = config.getRaw(List.of("sub"));
		CommentLayout layout = converted.getCommentLayout();
		assertNotNull(layout);
		assertEquals("inline b", layout.getComment("b", CommentTarget.VALUE,
				CommentPosition.INLINE));
		assertEquals("footer of the sub-section", layout.getFooterComment());
	}

	@Test
	public void testStampedConversionOfASubConfigKeepsTheLayout() {
		StampedConfig config = new StampedConfig();

		// putAll converts the sub-configurations to StampedConfigs
		config.putAll(commentedSource());

		CommentedConfig sub = config.getRaw(List.of("sub"));
		assertEquals("before b", sub.getComment("b"));
		assertEquals("inline b", sub.getCommentLayout()
				.getComment("b", CommentTarget.VALUE, CommentPosition.INLINE));
	}
}
