package re.neotamia.nightconfig.core.file;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.ConfigFormat;
import re.neotamia.nightconfig.core.InMemoryCommentedFormat;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.io.ConfigParser;
import re.neotamia.nightconfig.core.io.ConfigWriter;
import re.neotamia.nightconfig.core.io.WritingException;
import re.neotamia.nightconfig.core.io.WritingMode;

/** Tests {@link WritingMode#REPLACE_ATOMIC} through synchronous and asynchronous {@link FileConfig}s. */
public class FileConfigReplaceAtomicTest {
	@TempDir
	Path dir;

	enum Mode {
		SYNC, ASYNC
	}

	/** Writes one {@code key = value} line per entry. */
	static final ConfigWriter LINES = (config, writer) -> {
		for (UnmodifiableConfig.Entry e : config.entrySet()) {
			try {
				writer.write(e.getKey() + " = " + e.getValue() + "\n");
			} catch (IOException ex) {
				throw new WritingException(ex);
			}
		}
	};

	static final class LinesFormat implements ConfigFormat<CommentedConfig> {
		private final ConfigWriter writer;

		LinesFormat(ConfigWriter writer) {
			this.writer = writer;
		}

		@Override
		public ConfigWriter createWriter() {
			return writer;
		}

		@Override
		public ConfigParser<CommentedConfig> createParser() {
			return new Util.TestParser(true);
		}

		@Override
		public CommentedConfig createConfig(Supplier<Map<String, Object>> mapCreator) {
			return InMemoryCommentedFormat.defaultInstance().createConfig(mapCreator);
		}

		@Override
		public boolean supportsComments() {
			return true;
		}
	}

	/** A FileConfig and a semaphore released after each successful save. */
	static final class Opened {
		final FileConfig config;
		final Semaphore saved = new Semaphore(0);
		final Mode mode;

		Opened(Mode mode, Path file, ConfigWriter writer) {
			this.mode = mode;
			GenericBuilder<CommentedConfig, CommentedFileConfig> builder = CommentedFileConfig
					.builder(file, new LinesFormat(writer))
					.writingMode(WritingMode.REPLACE_ATOMIC)
					.onSave(saved::release);
			if (mode == Mode.SYNC) {
				builder.sync();
			} else {
				builder.asyncWithDebouncing(Duration.ofMillis(1));
			}
			this.config = builder.build();
		}

		void saveAndWait() throws InterruptedException {
			config.save();
			assertTrue(saved.tryAcquire(10, TimeUnit.SECONDS), "the config was not saved");
		}
	}

	static List<Path> entries(Path dir) throws IOException {
		try (Stream<Path> s = Files.list(dir)) {
			return s.sorted().collect(Collectors.toList());
		}
	}

	/** Waits until the asynchronous writes settle on the expected entries. */
	static void assertEntriesEventually(List<Path> expected, Path dir) throws IOException, InterruptedException {
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
		while (!expected.equals(entries(dir)) && System.nanoTime() < deadline) {
			Thread.sleep(20);
		}
		assertEquals(expected, entries(dir));
	}

	static void assumePosix(Path dir) {
		assumeTrue(dir.getFileSystem().supportedFileAttributeViews().contains("posix"), "no POSIX permissions here");
	}

	@ParameterizedTest
	@EnumSource(Mode.class)
	public void keepsPermissions(Mode mode) throws Exception {
		assumePosix(dir);
		Path file = dir.resolve("secret.yml");
		Files.writeString(file, "key = old\n");
		Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-r-----"));
		Opened opened = new Opened(mode, file, LINES);

		opened.config.set("key", "new");
		opened.saveAndWait();

		assertEquals("rw-r-----", PosixFilePermissions.toString(Files.getPosixFilePermissions(file)));
		assertEquals("key = new\n", Files.readString(file));
		assertEquals(List.of(file), entries(dir), "no temporary file is left behind");
	}

	@ParameterizedTest
	@EnumSource(Mode.class)
	public void symbolicLinkIsKept(Mode mode) throws Exception {
		Path real = Files.createDirectory(dir.resolve("real"));
		Path links = Files.createDirectory(dir.resolve("links"));
		Path target = real.resolve("config.yml");
		Files.writeString(target, "key = old\n");
		Path link = links.resolve("config.yml");
		try {
			Files.createSymbolicLink(link, Paths.get("../real/config.yml"));
		} catch (UnsupportedOperationException | IOException e) {
			assumeTrue(false, "cannot create symbolic links here: " + e);
		}
		Opened opened = new Opened(mode, link, LINES);

		opened.config.set("key", "new");
		opened.saveAndWait();

		assertTrue(Files.isSymbolicLink(link), "the link must stay a link");
		assertEquals("key = new\n", Files.readString(target));
		assertEquals(List.of(link), entries(links));
		assertEquals(List.of(target), entries(real));
	}

	@ParameterizedTest
	@EnumSource(Mode.class)
	public void readOnlyFileIsRefused(Mode mode) throws Exception {
		Path file = dir.resolve("read-only.yml");
		Files.writeString(file, "key = old\n");
		assumeTrue(file.toFile().setWritable(false), "cannot make the file read-only");
		try {
			assumeFalse(Files.isWritable(file), "the file stays writable (running as root?)");
			Opened opened = new Opened(mode, file, LINES);
			opened.config.set("key", "new");

			if (mode == Mode.SYNC) {
				assertThrows(WritingException.class, opened.config::save);
			} else {
				opened.config.save();
				assertFalse(opened.saved.tryAcquire(500, TimeUnit.MILLISECONDS), "the read-only file was replaced");
			}

			assertEquals("key = old\n", Files.readString(file));
			assertEquals(List.of(file), entries(dir));
		} finally {
			file.toFile().setWritable(true);
		}
	}

	@ParameterizedTest
	@EnumSource(Mode.class)
	public void failingWriterLeavesTheFileUntouched(Mode mode) throws Exception {
		Path file = dir.resolve("config.yml");
		Files.writeString(file, "key = old\n");
		CountDownLatch attempted = new CountDownLatch(1);
		ConfigWriter failing = (config, writer) -> {
			try {
				writer.write("key = partial");
				writer.flush();
			} catch (IOException e) {
				throw new WritingException(e);
			}
			attempted.countDown();
			throw new WritingException("boom");
		};
		Opened opened = new Opened(mode, file, failing);
		opened.config.set("key", "new");

		if (mode == Mode.SYNC) {
			assertThrows(WritingException.class, opened.config::save);
		} else {
			opened.config.save();
			assertTrue(attempted.await(10, TimeUnit.SECONDS));
		}

		assertEntriesEventually(List.of(file), dir);
		assertEquals("key = old\n", Files.readString(file));
	}

	@ParameterizedTest
	@EnumSource(Mode.class)
	public void concurrentSavesDoNotCorruptTheFile(Mode mode) throws Exception {
		Path file = dir.resolve("config.yml");
		int threads = 4, savesPerThread = 20;
		Set<String> expected = new HashSet<>();
		List<Throwable> errors = new CopyOnWriteArrayList<>();
		CountDownLatch start = new CountDownLatch(1);
		List<Thread> workers = new ArrayList<>();
		for (int t = 0; t < threads; t++) {
			String value = "config" + t + "-" + String.valueOf((char)('a' + t)).repeat(50_000);
			expected.add("key = " + value + "\n");
			// several FileConfigs on the same file, as two processes would do
			Opened opened = new Opened(mode, file, LINES);
			opened.config.set("key", value);
			Thread worker = new Thread(() -> {
				try {
					start.await();
					for (int i = 0; i < savesPerThread; i++) {
						opened.saveAndWait();
					}
				} catch (Throwable e) {
					errors.add(e);
				}
			});
			worker.start();
			workers.add(worker);
		}
		start.countDown();
		for (Thread worker : workers) {
			worker.join();
		}

		assertEquals(List.of(), errors);
		assertTrue(expected.contains(Files.readString(file)), "the file holds one complete write");
		assertEquals(List.of(file), entries(dir));
	}
}
