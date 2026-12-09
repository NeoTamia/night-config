package re.neotamia.nightconfig.core.file;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import re.neotamia.nightconfig.core.CommentPosition;
import re.neotamia.nightconfig.core.CommentTarget;
import re.neotamia.nightconfig.core.ConfigComments;
import re.neotamia.nightconfig.core.ConfigFormat;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.io.ConfigParser;
import re.neotamia.nightconfig.core.io.ConfigWriter;
import re.neotamia.nightconfig.core.io.ParsingMode;
import re.neotamia.nightconfig.core.io.WritingException;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * An asynchronous file configuration reloaded in {@link ParsingMode#REPLACE} takes the header
 * comment and the comment layout of the file it reads, and loses the ones the file no longer has.
 *
 * @author NeoTamia
 */
class AsyncFileConfigCommentLayoutTest {
	private static final String INLINE = "inline value";

	@TempDir
	Path tmp;

	@Test
	public void testAReloadInReplaceModeTakesTheHeaderAndTheLayoutOfTheFile() throws IOException {
		Path file = tmp.resolve("replace-comments.txt");
		Files.writeString(file, "");
		CommentFormat format = new CommentFormat();

		CommentedConfig fileContent = CommentedConfig.inMemory();
		fileContent.setHeaderComment("file header");
		fileContent.set("a", 1);
		fileContent.setComment("a", "before a");
		fileContent.getCommentLayout()
				.setComment("a", CommentTarget.VALUE, CommentPosition.INLINE, INLINE);
		fileContent.getCommentLayout().setFooterComment("file footer");
		format.nextContent = fileContent;

		try (CommentedFileConfig config = CommentedFileConfig.builder(file, format)
				.async()
				.parsingMode(ParsingMode.REPLACE)
				.build()) {
			config.set("gone", 2);
			config.setComment("gone", "stale comment");
			config.setHeaderComment("stale header");
			config.getCommentLayout()
					.setComment("gone", CommentTarget.VALUE, CommentPosition.INLINE, "stale inline");
			config.getCommentLayout().setFooterComment("stale footer");

			config.load();

			assertEquals("file header", config.getHeaderComment());
			assertEquals(1, config.<Integer>get("a"));
			assertEquals("before a", config.getComment("a"));
			assertEquals("file footer", config.getCommentLayout().getFooterComment());
			assertEquals(INLINE, config.getCommentLayout()
					.getComment("a", CommentTarget.VALUE, CommentPosition.INLINE));

			// the entry the file does not have is gone, with its layout
			assertFalse(config.contains("gone"));
			assertNull(config.getCommentLayout()
					.getComment("gone", CommentTarget.VALUE, CommentPosition.INLINE));
		}
	}

	@Test
	public void testAReloadInReplaceModeLosesAHeaderAndALayoutTheFileDoesNotHave()
			throws IOException {
		Path file = tmp.resolve("replace-no-comments.txt");
		Files.writeString(file, "");
		CommentFormat format = new CommentFormat();

		CommentedConfig fileContent = CommentedConfig.inMemory();
		fileContent.set("a", 1);
		format.nextContent = fileContent;

		try (CommentedFileConfig config = CommentedFileConfig.builder(file, format)
				.async()
				.parsingMode(ParsingMode.REPLACE)
				.build()) {
			config.setHeaderComment("stale header");
			config.setComment("a", "stale comment");
			config.getCommentLayout()
					.setComment("a", CommentTarget.VALUE, CommentPosition.INLINE, INLINE);
			config.getCommentLayout().setFooterComment("stale footer");

			config.load();

			assertEquals(1, config.<Integer>get("a"));
			assertNull(config.getHeaderComment());
			assertNull(config.getComment("a"));
			assertNull(config.getCommentLayout().getFooterComment());
			assertNull(config.getCommentLayout()
					.getComment("a", CommentTarget.VALUE, CommentPosition.INLINE));
		}
	}

	/**
	 * A format whose parser returns the content the test gives it, comments included. The file
	 * itself only needs to exist.
	 */
	private static final class CommentFormat implements ConfigFormat<CommentedConfig> {
		private volatile CommentedConfig nextContent = CommentedConfig.inMemory();

		@Override
		public CommentedConfig createConfig(Supplier<Map<String, Object>> mapCreator) {
			throw new UnsupportedOperationException();
		}

		@Override
		public ConfigParser<CommentedConfig> createParser() {
			return new CommentParser(this);
		}

		@Override
		public ConfigWriter createWriter() {
			return new CommentWriter();
		}

		@Override
		public boolean supportsComments() {
			return true;
		}
	}

	private static final class CommentParser implements ConfigParser<CommentedConfig> {
		private final CommentFormat format;

		private CommentParser(CommentFormat format) {
			this.format = format;
		}

		@Override
		public ConfigFormat<CommentedConfig> getFormat() {
			return format;
		}

		@Override
		public CommentedConfig parse(Reader reader) {
			CommentedConfig content = CommentedConfig.inMemory();
			CommentedConfig next = format.nextContent;
			content.putAll(next);
			content.setHeaderComment(next.getHeaderComment());
			ConfigComments.copyAll(next, content);
			return content;
		}

		@Override
		public void parse(Reader reader, Config destination, ParsingMode parsingMode) {
			parsingMode.prepareParsing(destination);
			for (UnmodifiableConfig.Entry entry : parse(reader).entrySet()) {
				parsingMode.put(destination, entry.getKey(), entry.getRawValue());
			}
		}
	}

	private static final class CommentWriter implements ConfigWriter {
		@Override
		public void write(UnmodifiableConfig config, Writer writer) {
			try {
				for (UnmodifiableConfig.Entry entry : config.entrySet()) {
					writer.write(entry.getKey() + " = " + entry.getValue() + "\n");
				}
			} catch (IOException e) {
				throw new WritingException(e);
			}
		}
	}
}
