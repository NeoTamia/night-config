package re.neotamia.nightconfig.core;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.serde.SerdeContext;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * A third-party implementation of {@link CommentedConfig} that predates the comment layout still
 * compiles, returns no layout, and receives the comments before the keys from
 * {@link ConfigComments#copyAll}.
 *
 * @author NeoTamia
 */
class ThirdPartyCommentedConfigTest {
	private static final String HEADER = "header";

	/**
	 * A minimal implementation, written as a third party would: it delegates everything to an
	 * in-memory config and does not know about {@code getCommentLayout}.
	 */
	private static final class ThirdPartyCommentedConfig implements CommentedConfig {
		private final CommentedConfig delegate = CommentedConfig.inMemory();

		@Override
		public <T> T getRaw(List<String> path) {
			return delegate.getRaw(path);
		}

		@Override
		public boolean contains(List<String> path) {
			return delegate.contains(path);
		}

		@Override
		public int size() {
			return delegate.size();
		}

		@Override
		public Map<String, Object> valueMap() {
			return delegate.valueMap();
		}

		@Override
		public Set<? extends Entry> entrySet() {
			return delegate.entrySet();
		}

		@Override
		public ConfigFormat<?> configFormat() {
			return delegate.configFormat();
		}

		@Override
		public <T> T set(List<String> path, Object value) {
			return delegate.set(path, value);
		}

		@Override
		public boolean add(List<String> path, Object value) {
			return delegate.add(path, value);
		}

		@Override
		public <T> T remove(List<String> path) {
			return delegate.remove(path);
		}

		@Override
		public void clear() {
			delegate.clear();
		}

		@Override
		public SerdeContext getSerdeContext() {
			return delegate.getSerdeContext();
		}

		@Override
		public void setSerdeContext(SerdeContext ctx) {
			delegate.setSerdeContext(ctx);
		}

		@Override
		public CommentedConfig createSubConfig() {
			return delegate.createSubConfig();
		}

		@Override
		public String getHeaderComment() {
			return delegate.getHeaderComment();
		}

		@Override
		public String setHeaderComment(String comment) {
			return delegate.setHeaderComment(comment);
		}

		@Override
		public String removeHeaderComment() {
			return delegate.removeHeaderComment();
		}

		@Override
		public String getComment(List<String> path) {
			return delegate.getComment(path);
		}

		@Override
		public boolean containsComment(List<String> path) {
			return delegate.containsComment(path);
		}

		@Override
		public Map<String, String> commentMap() {
			return delegate.commentMap();
		}

		@Override
		public String setComment(List<String> path, String comment) {
			return delegate.setComment(path, comment);
		}

		@Override
		public String removeComment(List<String> path) {
			return delegate.removeComment(path);
		}

		@Override
		public void clearComments() {
			delegate.clearComments();
		}
	}

	@Test
	public void testThirdPartyConfigCompilesAndHasNoLayout() {
		ThirdPartyCommentedConfig config = new ThirdPartyCommentedConfig();
		config.set("a", 1);

		assertNull(config.getCommentLayout());
		assertNull(config.unmodifiable().getCommentLayout());
	}

	@Test
	public void testCopyAllCopiesTheCommentsBeforeTheKeys() {
		CommentedConfig source = CommentedConfig.inMemory();
		source.setHeaderComment(HEADER);
		source.set("a", 1);
		source.setComment("a", "before a");
		CommentedConfig sub = source.createSubConfig();
		sub.set("b", 2);
		sub.setComment("b", "before b");
		source.set("sub", sub);
		source.getCommentLayout()
				.setComment("a", CommentTarget.VALUE, CommentPosition.INLINE, "inline a");

		ThirdPartyCommentedConfig target = new ThirdPartyCommentedConfig();
		target.set("a", 1);
		target.set("sub", target.createSubConfig());
		target.set("sub.b", 2);

		ConfigComments.copyAll(source, target);

		assertEquals(HEADER, target.getHeaderComment());
		assertEquals("before a", target.getComment("a"));
		assertEquals("before b", target.getComment("sub.b"));
		// no layout on the target: the positions of the layout are simply not copied
		assertNull(target.getCommentLayout());
	}

	/**
	 * A read-only third-party implementation that does not know about {@code getCommentLayout}
	 * returns no layout either, without implementing the method.
	 */
	@Test
	public void testAnUnmodifiableThirdPartyConfigHasNoLayout() {
		CommentedConfig delegate = CommentedConfig.inMemory();
		delegate.set("a", 1);
		delegate.setComment("a", "before a");

		UnmodifiableCommentedConfig config = new UnmodifiableCommentedConfig() {
			@Override
			public <T> T getRaw(List<String> path) {
				return delegate.getRaw(path);
			}

			@Override
			public boolean contains(List<String> path) {
				return delegate.contains(path);
			}

			@Override
			public int size() {
				return delegate.size();
			}

			@Override
			public Map<String, Object> valueMap() {
				return delegate.valueMap();
			}

			@Override
			public Set<? extends UnmodifiableCommentedConfig.Entry> entrySet() {
				return delegate.entrySet();
			}

			@Override
			public ConfigFormat<?> configFormat() {
				return delegate.configFormat();
			}

			@Override
			public SerdeContext getSerdeContext() {
				return delegate.getSerdeContext();
			}

			@Override
			public String getHeaderComment() {
				return delegate.getHeaderComment();
			}

			@Override
			public String getComment(List<String> path) {
				return delegate.getComment(path);
			}

			@Override
			public boolean containsComment(List<String> path) {
				return delegate.containsComment(path);
			}

			@Override
			public Map<String, String> commentMap() {
				return delegate.commentMap();
			}
		};

		assertNull(config.getCommentLayout());
		assertEquals("before a", config.getComment("a"));
	}
}
