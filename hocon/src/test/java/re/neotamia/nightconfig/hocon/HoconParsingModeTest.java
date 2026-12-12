package re.neotamia.nightconfig.hocon;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.concurrent.StampedConfig;
import re.neotamia.nightconfig.core.concurrent.SynchronizedConfig;
import re.neotamia.nightconfig.core.file.FileConfig;
import re.neotamia.nightconfig.core.file.GenericBuilder;
import re.neotamia.nightconfig.core.io.ParsingMode;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * MERGE and ADD merge the objects of the document into the ones of the destination key by key,
 * as every format does: MERGE puts the values of the document, ADD keeps the ones of the
 * destination, both keep the keys only the destination has. A list is put whole.
 *
 * @author NeoTamia
 */
class HoconParsingModeTest {

	private static final List<Supplier<Config>> DESTINATIONS = List.of(Config::inMemory,
			CommentedConfig::inMemory, CommentedConfig::inMemoryConcurrent);

	/** The destinations that keep comments: a concurrent and a synchronized one too. */
	private static final List<Supplier<CommentedConfig>> COMMENTED_DESTINATIONS =
			List.of(CommentedConfig::inMemory,
					() -> new StampedConfig(HoconFormat.instance(),
							Config.getDefaultMapCreator(false)),
					() -> new SynchronizedConfig(HoconFormat.instance(),
							Config.getDefaultMapCreator(false)));

	private static Config parse(Supplier<Config> destination, String text, ParsingMode mode) {		Config config = destination.get();
		new HoconParser().parse(new StringReader("t { x = 0, y = 2 }\nl = [0]\n"), config,
				ParsingMode.REPLACE);
		new HoconParser().parse(new StringReader(text), config, mode);
		return config;
	}


	@Test
	void theObjectsAreMergedKeyByKey() {
		String text = "t { x = 1, z = 3 }\nl = [1, 2]\n";
		for (Supplier<Config> destination : DESTINATIONS) {
			Config merged = parse(destination, text, ParsingMode.MERGE);
			assertEquals(1, merged.<Integer>get("t.x"));
			assertEquals(2, merged.<Integer>get("t.y"));
			assertEquals(3, merged.<Integer>get("t.z"));
			assertEquals(List.of(1, 2), merged.get("l"));

			Config added = parse(destination, text, ParsingMode.ADD);
			assertEquals(0, added.<Integer>get("t.x"));
			assertEquals(2, added.<Integer>get("t.y"));
			assertEquals(3, added.<Integer>get("t.z"));
			assertEquals(List.of(0), added.get("l"));
		}
	}

	/**
	 * The header of the document is put by the mode, as the other parsers put it: MERGE puts the
	 * one of the document, ADD keeps the one of the destination, and REPLACE takes the one of the
	 * document, or removes it when the document has none.
	 */
	@Test
	void theHeaderFollowsTheMode() {
		for (ParsingMode mode : ParsingMode.values()) {
			CommentedConfig config = CommentedConfig.inMemory();
			config.setHeaderComment("old");

			new HoconParser().parse(new StringReader("# new\n\nkey = 1\n"), config, mode);

			assertEquals(mode == ParsingMode.ADD ? "old" : "new", config.getHeaderComment(),
					mode.name());
		}
	}

	/** A document without a header removes the one of the destination only in REPLACE. */
	@Test
	void aDocumentWithoutAHeaderFollowsTheMode() {
		for (ParsingMode mode : ParsingMode.values()) {
			CommentedConfig config = CommentedConfig.inMemory();
			config.setHeaderComment("old");

			new HoconParser().parse(new StringReader("key = 1\n"), config, mode);

			assertEquals(mode == ParsingMode.REPLACE ? null : "old", config.getHeaderComment(),
					mode.name());
		}
	}

	/** A document whose header is put into a destination that already has one. */
	private static void assertHeaderOfTheDocumentIsPut(Supplier<Reader> document,
			ParsingMode mode) {
		for (Supplier<CommentedConfig> destination : COMMENTED_DESTINATIONS) {
			CommentedConfig config = destination.get();
			config.set("a", 0);
			config.setHeaderComment("old");

			new HoconParser().parse(document.get(), config, mode);

			String expected = mode == ParsingMode.ADD ? "old" : "H";
			assertEquals(expected, config.getHeaderComment(),
					mode + " into a " + config.getClass().getSimpleName());
		}
	}

	/**
	 * The header is read from the document, whatever the reader it comes from: a file is read
	 * through a BufferedReader, which cannot be read again, so the parser keeps the text.
	 */
	@Test
	void theHeaderOfAStreamFollowsTheMode() {
		List<Supplier<Reader>> documents = List.of(() -> new StringReader("# H\n\nb = 1\n"),
				() -> new BufferedReader(new StringReader("# H\n\nb = 1\n")));
		for (ParsingMode mode : ParsingMode.values()) {
			for (Supplier<Reader> document : documents) {
				assertHeaderOfTheDocumentIsPut(document, mode);
			}
		}
	}

	/**
	 * A HOCON file, synchronous or not, gives its header the way a parse does: the config of a
	 * load is a concurrent one, and the parser reads the header of the document for it too.
	 */
	@Test
	void aFileGivesItsHeaderByTheMode(@TempDir Path directory) throws IOException {
		for (ParsingMode mode : ParsingMode.values()) {
			for (boolean sync : new boolean[] {false, true}) {
				Path file = Files.createTempFile(directory, "config", ".conf");
				Files.writeString(file, "# H\n\nb = 1\n");
				GenericBuilder<?, FileConfig> builder = FileConfig.builder(file,
						HoconFormat.instance()).parsingMode(mode);
				if (sync) {
					builder.sync();
				}
				try (FileConfig config = builder.build()) {
					CommentedConfig destination = CommentedConfig.fake(config);
					destination.setHeaderComment("old");

					config.load();

					assertEquals(mode == ParsingMode.ADD ? "old" : "H",
							destination.getHeaderComment(),
							mode + (sync ? " sync" : " async"));
					assertEquals(1, config.getInt("b"), mode + (sync ? " sync" : " async"));
				}
			}
		}
	}
}
