package re.neotamia.nightconfig.core.io;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentLayout;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * {@link ParsingMode#putFooterComment} puts the footer of the root of a parsed config, and the
 * blank lines before it, into the destination the way {@link ParsingMode#putHeaderComment} does
 * for the header.
 *
 * @author NeoTamia
 */
class ParsingModeFooterCommentTest {
	private static final String OLD_FOOTER = "old footer";
	private static final String NEW_FOOTER = "new footer";

	/** A config whose root already has a footer, with two blank lines before it. */
	private static CommentedConfig withFooter() {
		CommentedConfig config = CommentedConfig.inMemory();
		CommentLayout layout = config.getCommentLayout();
		layout.setFooterComment(OLD_FOOTER);
		layout.setBlankLinesBeforeFooter(2);
		return config;
	}

	private static void assertFooter(CommentedConfig config, String footer, int blankLines) {
		assertEquals(footer, config.getCommentLayout().getFooterComment());
		assertEquals(blankLines, config.getCommentLayout().getBlankLinesBeforeFooter());
	}

	@Test
	void replaceSetsTheParsedFooter() {
		CommentedConfig config = withFooter();
		ParsingMode.REPLACE.putFooterComment(config, NEW_FOOTER, 1);
		assertFooter(config, NEW_FOOTER, 1);
	}

	@Test
	void replaceRemovesTheFooterAndItsBlankLinesWhenThereIsNone() {
		CommentedConfig config = withFooter();
		ParsingMode.REPLACE.putFooterComment(config, null, 3);
		assertFooter(config, null, 0);
	}

	@Test
	void mergeSetsTheParsedFooter() {
		CommentedConfig config = withFooter();
		ParsingMode.MERGE.putFooterComment(config, NEW_FOOTER, 1);
		assertFooter(config, NEW_FOOTER, 1);
	}

	@Test
	void mergeKeepsTheFooterWhenThereIsNone() {
		CommentedConfig config = withFooter();
		ParsingMode.MERGE.putFooterComment(config, null, 3);
		assertFooter(config, OLD_FOOTER, 2);
	}

	@Test
	void addSetsTheParsedFooterWhenTheDestinationHasNone() {
		CommentedConfig config = CommentedConfig.inMemory();
		ParsingMode.ADD.putFooterComment(config, NEW_FOOTER, 1);
		assertFooter(config, NEW_FOOTER, 1);
	}

	@Test
	void addKeepsTheExistingFooter() {
		CommentedConfig config = withFooter();
		ParsingMode.ADD.putFooterComment(config, NEW_FOOTER, 1);
		assertFooter(config, OLD_FOOTER, 2);
	}

	@Test
	void addKeepsTheFooterWhenThereIsNone() {
		CommentedConfig config = withFooter();
		ParsingMode.ADD.putFooterComment(config, null, 3);
		assertFooter(config, OLD_FOOTER, 2);
	}

	@Test
	void aConfigWithoutCommentLayoutIsLeftAlone() {
		CommentedConfig config = CommentedConfig.fake(Config.inMemory());
		assertNull(config.getCommentLayout());
		for (ParsingMode mode : ParsingMode.values()) {
			assertDoesNotThrow(() -> mode.putFooterComment(config, NEW_FOOTER, 1));
			assertDoesNotThrow(() -> mode.putFooterComment(config, null, 0));
		}
	}
}
