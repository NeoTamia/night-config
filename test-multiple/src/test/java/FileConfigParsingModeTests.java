import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import re.neotamia.nightconfig.core.ConfigFormat;
import re.neotamia.nightconfig.core.file.ConfigLoadFilter;
import re.neotamia.nightconfig.core.file.FileConfig;
import re.neotamia.nightconfig.core.file.FileNotFoundAction;
import re.neotamia.nightconfig.core.file.GenericBuilder;
import re.neotamia.nightconfig.core.io.ParsingMode;
import re.neotamia.nightconfig.json.JsonFormat;
import re.neotamia.nightconfig.toml.TomlFormat;
import re.neotamia.nightconfig.yaml.YamlFormat;

/**
 * A FileConfig loaded with MERGE or ADD gives what the parser gives when it reads the file into the
 * configuration: the tables are merged key by key, a TOML inline table is put whole, and the
 * comments follow the values. Synchronous or not, with a load filter or not.
 */
public class FileConfigParsingModeTests {

	private static final String[][] CASES = {
			// the format, what the configuration holds, the file it loads
			{"toml", "# ca\na = 1 # ia\nu = 0\n[t]\nx = 0 # x0\ny = 2\n[v]\nk = 0\nl = 1\n",
					"# new\na = 2\nv = { k = 5 }\nw = 1 # iw\n[t]\nx = 1 # ix\nz = 3\n"},
			{"yaml", "# ca\na: 1 # ia\nt:\n  x: 0 # x0\n  y: 2\n",
					"# new\na: 2\nt:\n  x: 1 # ix\n  z: 3\nw: 1 # iw\n"},
			{"json", "{\"a\": 1, \"t\": {\"x\": 0, \"y\": 2}}",
					"{\"a\": 2, \"t\": {\"x\": 1, \"z\": 3}, \"w\": 1}"},
	};

	@TempDir
	Path directory;

	private static ConfigFormat<?> format(String name) {
		return switch (name) {
			case "toml" -> TomlFormat.instance();
			case "yaml" -> YamlFormat.defaultInstance();
			default -> JsonFormat.minimalInstance();
		};
	}

	private FileConfig build(ConfigFormat<?> format, String text, ParsingMode mode,
			boolean sync, boolean filter) throws IOException {
		return build(format, text, mode, sync, filter ? config -> true : null);
	}

	private FileConfig build(ConfigFormat<?> format, String text, ParsingMode mode,
			boolean sync, ConfigLoadFilter loadFilter) throws IOException {
		Path file = Files.createTempFile(directory, "config", ".txt");
		Files.writeString(file, text);
		GenericBuilder<?, FileConfig> builder = FileConfig.builder(file, format)
				.parsingMode(mode).preserveInsertionOrder();
		if (sync) {
			builder.sync();
		}
		if (loadFilter != null) {
			builder.onLoadFilter(loadFilter);
		}
		return builder.build();
	}

	@Test
	public void testAFileConfigLoadsLikeTheParserReadsTheFile() throws IOException {
		for (String[] c : CASES) {
			ConfigFormat<?> format = format(c[0]);
			for (ParsingMode mode : new ParsingMode[] {ParsingMode.MERGE, ParsingMode.ADD}) {
				for (boolean sync : new boolean[] {false, true}) {
					for (boolean filter : new boolean[] {false, true}) {
						String context = c[0] + " " + mode + (sync ? " sync" : " async")
								+ (filter ? " with a load filter" : "");
						try (FileConfig loaded = build(format, c[2], mode, sync, filter);
								FileConfig parsed = build(format, "", mode, sync, filter)) {
							format.createParser().parse(new StringReader(c[1]), loaded,
									ParsingMode.REPLACE);
							format.createParser().parse(new StringReader(c[1]), parsed,
									ParsingMode.REPLACE);

							loaded.load();
							format.createParser().parse(new StringReader(c[2]), parsed, mode);

							String written = format.createWriter().writeToString(loaded);
							assertEquals(format.createWriter().writeToString(parsed), written,
									context);
							// the tables are merged key by key
							assertEquals(2, loaded.<Integer>get(List.of("t", "y")), context);
							assertEquals(3, loaded.<Integer>get(List.of("t", "z")), context);
							assertEquals(mode == ParsingMode.MERGE ? 1 : 0,
									loaded.<Integer>get(List.of("t", "x")), context);
							if (c[0].equals("toml")) {
								// an inline table is put whole
								assertEquals(mode == ParsingMode.MERGE ? null : 1,
										loaded.<Integer>get(List.of("v", "l")), context);
							}
						}
					}
				}
			}
		}
	}

	/**
	 * The filter is given a copy of the new version of the file when the load is not a REPLACE
	 * one: MERGE and ADD read the file into the configuration themselves, so a change the filter
	 * makes to the configuration it receives is dropped, and it can only accept or reject the
	 * load. A REPLACE load applies that configuration, changes included.
	 */
	@Test
	public void testALoadFilterCannotChangeAConfigLoadedInMergeOrAdd() throws IOException {
		ConfigLoadFilter badIsZero = config -> {
			config.set("bad", 0);
			return true;
		};
		for (ParsingMode mode : ParsingMode.values()) {
			for (boolean sync : new boolean[] {false, true}) {
				String context = mode + (sync ? " sync" : " async");
				try (FileConfig loaded = build(TomlFormat.instance(), "bad = -5\n", mode, sync,
						badIsZero)) {
					loaded.load();

					assertEquals(mode == ParsingMode.REPLACE ? 0 : -5, loaded.getInt("bad"),
							context);
				}
			}
		}
	}

	/** The file the concurrent loads read. */
	private static final String TEXT = "a = 1\n[t]\nx = 1\ny = 2\n";

	/**
	 * The loads of a FileConfig share one parser, which is not thread-safe: they read it one at a
	 * time, in every parsing mode, with or without a load filter, in a synchronous and in an
	 * asynchronous configuration. Four threads loading at once give the values of the file, and no
	 * exception.
	 */
	@Test
	@Timeout(60)
	public void testConcurrentLoadsDoNotShareTheParserAtTheSameTime() throws Exception {
		for (ParsingMode mode : ParsingMode.values()) {
			for (boolean sync : new boolean[] {false, true}) {
				for (boolean filter : new boolean[] {false, true}) {
					String context = mode + (sync ? " sync" : " async")
							+ (filter ? " with a load filter" : "");
					try (FileConfig loaded = build(TomlFormat.instance(), TEXT, mode, sync,
							filter)) {
						loadInParallel(List.of(loaded), context);

						assertFileValues(loaded, context);
					}
				}
			}
		}
	}

	/**
	 * Two configurations built from one builder share the parser of that builder: their loads do
	 * not clash either, whatever the parsing mode and whether they are synchronous or not.
	 */
	@Test
	@Timeout(60)
	public void testTwoConfigsOfOneBuilderDoNotShareTheParserAtTheSameTime() throws Exception {
		for (ParsingMode mode : ParsingMode.values()) {
			for (boolean sync : new boolean[] {false, true}) {
				String context = mode + (sync ? " sync" : " async");
				Path file = Files.createTempFile(directory, "config", ".txt");
				Files.writeString(file, TEXT);
				GenericBuilder<?, FileConfig> builder = FileConfig.builder(file,
						TomlFormat.instance()).parsingMode(mode).preserveInsertionOrder();
				if (sync) {
					builder.sync();
				}
				try (FileConfig first = builder.build(); FileConfig second = builder.build()) {
					loadInParallel(List.of(first, second), context);

					assertFileValues(first, context + " first");
					assertFileValues(second, context + " second");
				}
			}
		}
	}

	/**
	 * The file-not-found action of a REPLACE load runs outside the parser monitor: two loads that
	 * share a parser run their actions at the same time, so the action of one can wait for the
	 * action of the other, which then writes the file.
	 */
	@Test
	@Timeout(60)
	public void testTheFileNotFoundActionOfAReplaceLoadRunsOutsideTheParserMonitor()
			throws Exception {
		Path file = directory.resolve("missing.toml");
		AtomicInteger actions = new AtomicInteger();
		CountDownLatch otherAction = new CountDownLatch(1);
		FileNotFoundAction writeTheFile = (path, format) -> {
			if (actions.incrementAndGet() == 1) {
				try {
					assertTrue(otherAction.await(30, TimeUnit.SECONDS),
							"the action of the other load did not run at the same time");
				} catch (InterruptedException e) {
					throw new IllegalStateException(e);
				}
			} else {
				otherAction.countDown();
			}
			Files.writeString(path, TEXT);
			return true;
		};
		GenericBuilder<?, FileConfig> builder = FileConfig.builder(file, TomlFormat.instance())
				.parsingMode(ParsingMode.REPLACE).onFileNotFound(writeTheFile);
		try (FileConfig first = builder.build(); FileConfig second = builder.build()) {
			ExecutorService pool = Executors.newFixedThreadPool(2);
			try {
				Future<?> one = pool.submit(first::load);
				Future<?> other = pool.submit(second::load);

				assertDoesNotThrow(() -> one.get(30, TimeUnit.SECONDS), "first load");
				assertDoesNotThrow(() -> other.get(30, TimeUnit.SECONDS), "second load");
			} finally {
				pool.shutdownNow();
			}
			assertFileValues(first, "first");
			assertFileValues(second, "second");
		}
	}

	/** Loads the configurations from four threads at once, a hundred times each, taking turns. */
	private static void loadInParallel(List<FileConfig> configs, String context) throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(4);
		try {
			List<Future<?>> loads = new ArrayList<>();
			for (int thread = 0; thread < 4; thread++) {
				FileConfig loaded = configs.get(thread % configs.size());
				loads.add(pool.submit(() -> {
					for (int i = 0; i < 50; i++) {
						loaded.load();
					}
				}));
			}
			for (Future<?> load : loads) {
				assertDoesNotThrow(() -> load.get(30, TimeUnit.SECONDS), context);
			}
		} finally {
			pool.shutdownNow();
		}
	}

	private static void assertFileValues(FileConfig loaded, String context) {
		assertEquals(1, loaded.getInt("a"), context);
		assertEquals(1, loaded.getInt(List.of("t", "x")), context);
		assertEquals(2, loaded.getInt(List.of("t", "y")), context);
	}
}
