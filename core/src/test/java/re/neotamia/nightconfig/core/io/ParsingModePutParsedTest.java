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
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * {@link ParsingMode#putParsed}: the tables are merged key by key, recursively, and any other value
 * is put whole; the comments of an entry follow its value. ADD keeps the comments of a value it
 * keeps; MERGE puts the comments of the parsed entry over the ones of the destination, position by
 * position, and the comments of the items of a list with the list they were read with.
 *
 * @author NeoTamia
 */
class ParsingModePutParsedTest {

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

	/** The values of a configuration, with the keys of its tables sorted. */
	private static String tree(Config config) {
		Map<String, Object> map = new TreeMap<>();
		config.valueMap().forEach((key, value) ->
				map.put(key, value instanceof Config table ? tree(table) : value));
		return map.toString();
	}

	/** {t = {x = 0, y = 2, l = [0]}, o = 0} */
	private static CommentedConfig destination() {
		CommentedConfig config = CommentedConfig.inMemory();
		config.set("t.x", 0);
		config.set("t.y", 2);
		config.set("t.l", List.of(0));
		config.set("o", 0);
		return config;
	}

	/** {t = {x = 1, z = 3, l = [1, 2]}, n = 1} */
	private static CommentedConfig parsed() {
		CommentedConfig config = CommentedConfig.inMemory();
		config.set("t.x", 1);
		config.set("t.z", 3);
		config.set("t.l", List.of(1, 2));
		config.set("n", 1);
		return config;
	}

	@Test
	void mergeMergesTheTablesKeyByKeyAndPutsTheOtherValuesWhole() {
		CommentedConfig config = destination();

		ParsingMode.MERGE.putParsed(config, parsed());

		assertEquals("{n=1, o=0, t={l=[1, 2], x=1, y=2, z=3}}", tree(config));
	}

	@Test
	void addAddsTheMissingKeysOfTheTables() {
		CommentedConfig config = destination();

		ParsingMode.ADD.putParsed(config, parsed());

		assertEquals("{n=1, o=0, t={l=[0], x=0, y=2, z=3}}", tree(config));
	}

	@Test
	void replaceTakesTheParsedConfig() {
		CommentedConfig config = destination();
		config.setComment("o", "old");
		config.getCommentLayout().setFooterComment("old footer");

		ParsingMode.REPLACE.putParsed(config, parsed());

		assertEquals("{n=1, t={l=[1, 2], x=1, z=3}}", tree(config));
		assertNull(config.getComment("o"));
		assertNull(config.getCommentLayout().getFooterComment());
	}

	@Test
	void aTableTheFormatWritesAsOneValueIsPutWhole() {
		CommentedConfig parsed = parsed();
		Config inline = parsed.get("t");
		for (ParsingMode mode : new ParsingMode[] {ParsingMode.MERGE, ParsingMode.ADD}) {
			CommentedConfig config = destination();

			mode.putParsed(config, parsed, table -> table == inline);

			assertEquals(mode == ParsingMode.MERGE ? "{l=[1, 2], x=1, z=3}" : "{l=[0], x=0, y=2}",
					tree(config.get("t")), mode.name());
		}
	}

	@Test
	void aDestinationWithoutCommentsIsMergedToo() {
		Config config = Config.inMemory();
		config.set("t.y", 2);

		ParsingMode.MERGE.putParsed(config, parsed());

		assertEquals(2, config.<Integer>get("t.y"));
		assertEquals(3, config.<Integer>get("t.z"));
	}

	@Test
	void addKeepsTheCommentsOfTheValueItKeeps() {
		CommentedConfig destination = commented("old", List.of(1));

		ParsingMode.ADD.putParsed(destination, commented("new parsed", List.of(2)));

		assertComments(destination, "old");
	}

	@Test
	void addPutsTheCommentsOfAnAddedEntry() {
		CommentedConfig destination = CommentedConfig.inMemory();
		destination.set("o", 0);

		ParsingMode.ADD.putParsed(destination, commented("new parsed", List.of(2)));

		assertComments(destination, "new parsed");
	}

	@Test
	void mergePutsTheCommentsOfTheParsedEntry() {
		CommentedConfig destination = commented("old", List.of(1));

		ParsingMode.MERGE.putParsed(destination, commented("new parsed", List.of(2)));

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

		ParsingMode.MERGE.putParsed(destination, parsed);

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
	void mergeDropsTheCommentsOfAValueThatBecomesATable() {
		CommentedConfig destination = commented("old", List.of(1));
		CommentedConfig parsed = CommentedConfig.inMemory();
		parsed.set("a.x", 1);

		ParsingMode.MERGE.putParsed(destination, parsed);

		CommentLayout layout = destination.getCommentLayout();
		assertEquals("old before", destination.getComment("a"));
		assertNull(layout.getComment("a", CommentTarget.VALUE, CommentPosition.INLINE));
		assertNull(layout.getComment("a", CommentTarget.KEY, CommentPosition.INLINE));
		assertEquals(0, layout.getBlankLinesBefore("a"));
	}

	@Test
	void theCommentsOfTheItemsOfAListAreNotMixed() {
		CommentedConfig destination = commented("old", List.of(1, 2));
		destination.getCommentLayout().getListComments("a").setInline(1, "old second");

		ParsingMode.MERGE.putParsed(destination, commented("new", List.of(3)));

		ListComments items = destination.getCommentLayout().getListComments("a");
		assertEquals("new item", items.getAbove(0));
		assertNull(items.getInline(1));
	}

	@Test
	void theHeaderAndTheFootersFollowTheMode() {
		for (ParsingMode mode : new ParsingMode[] {ParsingMode.MERGE, ParsingMode.ADD}) {
			CommentedConfig destination = destination();
			destination.setHeaderComment("old header");
			destination.getCommentLayout().setFooterComment("old footer");
			destination.<CommentedConfig>get("t").getCommentLayout().setFooterComment("old t");
			CommentedConfig parsed = parsed();
			parsed.setHeaderComment("new header");
			parsed.getCommentLayout().setFooterComment("new footer");
			parsed.<CommentedConfig>get("t").getCommentLayout().setFooterComment("new t");

			mode.putParsed(destination, parsed);

			String expected = mode == ParsingMode.MERGE ? "new" : "old";
			assertEquals(expected + " header", destination.getHeaderComment(), mode.name());
			assertEquals(expected + " footer",
					destination.getCommentLayout().getFooterComment(), mode.name());
			assertEquals(expected + " t", destination.<CommentedConfig>get("t")
					.getCommentLayout().getFooterComment(), mode.name());
		}
	}

	/** A config put into itself has nothing to put: a REPLACE would empty it. */
	@Test
	void aConfigPutIntoItselfIsLeftAsItIs() {
		for (ParsingMode mode : ParsingMode.values()) {
			CommentedConfig config = destination();
			config.setHeaderComment("header");
			config.setComment("o", "old");
			config.getCommentLayout().setFooterComment("footer");
			String before = tree(config);

			mode.putParsed(config, config);

			assertEquals(before, tree(config), mode.name());
			assertEquals("header", config.getHeaderComment(), mode.name());
			assertEquals("old", config.getComment("o"), mode.name());
			assertEquals("footer", config.getCommentLayout().getFooterComment(), mode.name());
		}
	}
}
