package re.neotamia.nightconfig.core.file;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import re.neotamia.nightconfig.core.CommentLayout;
import re.neotamia.nightconfig.core.CommentTarget;
import re.neotamia.nightconfig.core.CommentPosition;
import re.neotamia.nightconfig.core.ConfigComments;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.UnmodifiableCommentLayout;
import re.neotamia.nightconfig.core.UnmodifiableCommentedConfig;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The file configurations delegate the comment layout to the configuration they wrap: a write
 * through one view is visible through the other, and the unmodifiable view stays unmodifiable.
 *
 * @author NeoTamia
 */
public class CommentLayoutDelegationFileTest {
	private static final String INLINE = "inline value";
	private static final String AFTER = "after key";

	@TempDir
	static Path tmp;

	@Test
	public void testSyncFileConfig() {
		testFileConfig(CommentedFileConfig.builder(tmp.resolve("sync.txt"),
				new Util.TestFormat(true)).sync().build());
	}

	@Test
	public void testAsyncFileConfig() {
		testFileConfig(CommentedFileConfig.builder(tmp.resolve("async.txt"),
				new Util.TestFormat(true)).async().build());
	}

	@Test
	public void testAutosaveFileConfig() {
		testFileConfig(CommentedFileConfig.builder(tmp.resolve("autosave.txt"),
						new Util.TestFormat(true))
				.sync().autosave().build());
	}

	@Test
	public void testAutosaveLayoutWrite() {
		AtomicInteger autosaves = new AtomicInteger();
		try (CommentedFileConfig config = CommentedFileConfig.builder(
						tmp.resolve("autosave-layout.txt"), new Util.TestFormat(true))
				.sync().autosave().onAutoSave(autosaves::incrementAndGet).build()) {
			CommentLayout layout = config.getCommentLayout();
			assertNotNull(layout);

			config.set("key", "value");
			int beforeLayout = autosaves.get();
			assertTrue(beforeLayout >= 1);

			layout.setComment("key", CommentTarget.VALUE, CommentPosition.INLINE, INLINE);
			assertEquals(beforeLayout + 1, autosaves.get());

			layout.setBlankLinesBefore("key", 2);
			assertEquals(beforeLayout + 2, autosaves.get());

			layout.setFooterComment(INLINE);
			assertEquals(beforeLayout + 3, autosaves.get());

			ConfigComments.setComment(config, "key", CommentTarget.VALUE,
					CommentPosition.AFTER, AFTER);
			assertEquals(beforeLayout + 4, autosaves.get());

			layout.getOrCreateListComments("key").setAbove(0, INLINE);
			assertEquals(beforeLayout + 5, autosaves.get());
		}
	}

	@Test
	public void testAutosaveCopyAllSavesOnce() {
		AtomicInteger autosaves = new AtomicInteger();
		try (CommentedFileConfig config = CommentedFileConfig.builder(
						tmp.resolve("autosave-copy.txt"), new Util.TestFormat(true))
				.sync().autosave().onAutoSave(autosaves::incrementAndGet).build()) {
			config.set("a", 1);
			config.set("b", 2);
			config.set("c", 3);

			CommentedConfig source = CommentedConfig.inMemory();
			source.set("a", 1);
			source.set("b", 2);
			source.set("c", 3);
			source.setComment("a", "before a");
			source.getCommentLayout().setComment("a", CommentTarget.VALUE, CommentPosition.INLINE,
					"inline a");
			source.getCommentLayout().setComment("b", CommentTarget.KEY, CommentPosition.AFTER,
					"after b");
			source.getCommentLayout().setFooterComment("footer");

			int before = autosaves.get();
			ConfigComments.copyAll(source, config);

			// the comments are written in one go: one save, not one per comment
			assertEquals(before + 1, autosaves.get());
			assertEquals("footer", config.getCommentLayout().getFooterComment());
		}
	}

	@Test
	public void testCopyAllFromAViewOfTheSameFileConfig() {
		try (CommentedFileConfig config = CommentedFileConfig.builder(
						tmp.resolve("async-copy.txt"), new Util.TestFormat(true))
				.async().build()) {
			config.set("a", 1);
			config.setComment("a", "before a");
			config.getCommentLayout().setComment("a", CommentTarget.VALUE, CommentPosition.INLINE,
					"inline a");
			config.getCommentLayout().setFooterComment("footer");

			// copying a view of the configuration onto itself changes nothing, and must not throw:
			// the view reads the storage the copy writes to
			ConfigComments.copyAll(config.unmodifiable(), config);

			assertEquals("before a", config.getComment("a"));
			assertEquals("inline a", config.getCommentLayout()
					.getComment("a", CommentTarget.VALUE, CommentPosition.INLINE));
			assertEquals("footer", config.getCommentLayout().getFooterComment());
		}
	}

	@Test
	public void testCopyAllFromACheckedViewOfTheSameFileConfig() {
		try (CommentedFileConfig config = CommentedFileConfig.builder(
						tmp.resolve("async-checked-copy.txt"), new Util.TestFormat(true))
				.async().build().checked()) {
			config.set("a", 1);
			config.setComment("a", "before a");
			config.getCommentLayout().setFooterComment("footer");

			ConfigComments.copyAll(config.unmodifiable(), config);

			assertEquals("before a", config.getComment("a"));
			assertEquals("footer", config.getCommentLayout().getFooterComment());
		}
	}

	@Test
	public void testMoveInsideAnAsyncFileConfig() {
		try (CommentedFileConfig config = CommentedFileConfig.builder(
						tmp.resolve("async-move.txt"), new Util.TestFormat(true))
				.async().build()) {
			config.set("a", 1);
			config.set("b", 2);
			config.setComment("a", "before a");
			config.getCommentLayout().setComment("a", CommentTarget.VALUE, CommentPosition.INLINE,
					"inline a");

			ConfigComments.move(config, List.of("a"), List.of("b"));

			assertEquals("before a", config.getComment("b"));
			assertEquals("inline a", config.getCommentLayout()
					.getComment("b", CommentTarget.VALUE, CommentPosition.INLINE));
		}
	}

	@Test
	public void testAutoreloadFileConfig() {
		testFileConfig(CommentedFileConfig.builder(tmp.resolve("autoreload.txt"),
						new Util.TestFormat(true))
				.sync().autoreload().build());
	}

	private static void testFileConfig(CommentedFileConfig config) {
		try (CommentedFileConfig fileConfig = config) {
			CommentLayout layout = fileConfig.getCommentLayout();
			assertNotNull(layout);

			Function<UnmodifiableCommentedConfig, UnmodifiableCommentLayout> layoutOf =
					UnmodifiableCommentedConfig::getCommentLayout;

			layout.setComment("key", CommentTarget.VALUE, CommentPosition.INLINE, INLINE);
			assertEquals(INLINE, fileConfig.bulkCommentedRead(layoutOf)
					.getComment("key", CommentTarget.VALUE, CommentPosition.INLINE));

			fileConfig.bulkCommentedUpdate(view -> {
				view.getCommentLayout()
						.setComment("other", CommentTarget.KEY, CommentPosition.AFTER, AFTER);
			});
			assertEquals(AFTER,
				layout.getComment("other", CommentTarget.KEY, CommentPosition.AFTER));

			UnmodifiableCommentLayout readOnlyView = fileConfig.bulkCommentedRead(layoutOf);
			assertEquals(INLINE, readOnlyView.getComment("key", CommentTarget.VALUE,
					CommentPosition.INLINE));

			layout.setComment("key", CommentTarget.VALUE, CommentPosition.INLINE, null);
			assertNull(readOnlyView.getComment("key", CommentTarget.VALUE, CommentPosition.INLINE));
		}
	}
}
