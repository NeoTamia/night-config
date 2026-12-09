package re.neotamia.nightconfig.core;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * @author TheElectronWill
 */
class AbstractCommentedConfigTest {

	@Test
	public void testClearComments() {
		CommentedConfig config = CommentedConfig.inMemory();
		config.set("a", "a");
		config.setComment("a", "commentA");

		CommentedConfig sub = CommentedConfig.inMemory();
		sub.set("b", "b");
		sub.setComment("b", "commentB");
		config.set("sub", sub);
		config.setComment("sub", "commentSub");

		assertEquals(config.getComment("a"), "commentA");
		assertEquals(config.getComment("sub.b"), "commentB");
		assertEquals(config.getComment("sub"), "commentSub");
		assertEquals(sub.getComment("b"), "commentB");

		for (CommentedConfig.Entry entry : config.entrySet()) {
			assertNotNull(entry.getComment());
		}

		config.clearComments();

		assertNull(config.getComment("a"));
		assertNull(config.getComment("sub.b"));
		assertNull(config.getComment("sub"));
		assertNull(sub.getComment("b"));

		for (CommentedConfig.Entry entry : config.entrySet()) {
			assertNull(entry.getComment());
			assertNotNull(entry.getValue());
		}
	}

    @Test
    public void testHeaderComment() {
        CommentedConfig config = CommentedConfig.inMemory();
        assertNull(config.getHeaderComment());
        assertNull(config.removeHeaderComment());

        config.setHeaderComment("header");
        assertEquals("header", config.getHeaderComment());

        config.setHeaderComment("newHeader");
        assertEquals("newHeader", config.getHeaderComment());

        assertEquals("newHeader", config.removeHeaderComment());
        assertNull(config.getHeaderComment());
    }

	/**
	 * A commented configuration built from another one copies its entries, and its own maps are
	 * independent of the source.
	 */
	@SuppressWarnings("deprecation")
	@Test
	public void testAConfigBuiltFromAnUncommentedConfigCopiesItsValues() {
		Config source = Config.inMemory();
		source.set("a", 1);
		Config sub = source.createSubConfig();
		sub.set("x", 2);
		source.set("sub", sub);

		CommentedConfig copy = new SimpleCommentedConfig(source,
				InMemoryCommentedFormat.defaultInstance(), false);
		assertEquals(1, copy.<Integer>get("a"));
		assertEquals(2, copy.<Integer>get("sub.x"));

		copy.set("a", 3);
		assertEquals(1, source.<Integer>get("a"));

		CommentedConfig fromCreator = new SimpleCommentedConfig(source,
				Config.getDefaultMapCreator(false), InMemoryCommentedFormat.defaultInstance());
		assertEquals(1, fromCreator.<Integer>get("a"));
		assertEquals(2, fromCreator.<Integer>get("sub.x"));
	}

	/**
	 * A source that refuses {@code commentMap()} but exposes its entries gives its comments before
	 * the keys all the same.
	 */
	@SuppressWarnings("deprecation")
	@Test
	public void testAConfigBuiltFromASourceWithoutCommentMapKeepsItsComments() {
		CommentedConfig source = new AbstractCommentedConfig(new HashMap<>()) {
			@Override
			public Map<String, String> commentMap() {
				throw new UnsupportedOperationException();
			}

			@Override
			public ConfigFormat<?> configFormat() {
				return InMemoryCommentedFormat.defaultInstance();
			}

			@Override
			public CommentedConfig createSubConfig() {
				return CommentedConfig.inMemory();
			}

			@Override
			public AbstractCommentedConfig clone() {
				return this;
			}
		};
		source.set("a", 1);
		source.setComment("a", "before a");

		CommentedConfig copy = new SimpleCommentedConfig(source,
				InMemoryCommentedFormat.defaultInstance(), false);

		assertEquals(1, copy.<Integer>get("a"));
		assertEquals("before a", copy.getComment("a"));
	}
}
