package re.neotamia.nightconfig.core.io;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.attribute.GroupPrincipal;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableConfig;

/** Tests {@link WritingMode#REPLACE_ATOMIC} through {@link ConfigWriter#write(UnmodifiableConfig, Path, WritingMode)}. */
public class ReplaceAtomicTest {
	@TempDir
	Path dir;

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

	static Config config(String value) {
		Config config = Config.inMemory();
		config.set("key", value);
		return config;
	}

	static void assumePosix(Path dir) {
		assumeTrue(dir.getFileSystem().supportedFileAttributeViews().contains("posix"), "no POSIX permissions here");
	}

	static void link(Path link, Path target) throws IOException {
		try {
			Files.createSymbolicLink(link, target);
		} catch (UnsupportedOperationException | IOException e) {
			assumeTrue(false, "cannot create symbolic links here: " + e);
		}
	}

	static String permissions(Path path) throws IOException {
		return PosixFilePermissions.toString(Files.getPosixFilePermissions(path));
	}

	static List<Path> entries(Path dir) throws IOException {
		try (Stream<Path> s = Files.list(dir)) {
			return s.sorted().collect(Collectors.toList());
		}
	}

	/** A writer that records the permissions of the files that appeared in {@code dir} since {@code before}. */
	static ConfigWriter recordingNewFiles(Path dir, List<Path> before, List<Set<PosixFilePermission>> seen) {
		return (config, writer) -> {
			try {
				for (Path p : entries(dir)) {
					if (!before.contains(p)) {
						seen.add(Files.getPosixFilePermissions(p));
					}
				}
			} catch (IOException e) {
				throw new WritingException(e);
			}
			LINES.write(config, writer);
		};
	}

	@ParameterizedTest
	@ValueSource(strings = { "rw-------", "rw-r-----", "rw-rw-r--" })
	public void keepsPermissions(String mode) throws IOException {
		assumePosix(dir);
		Path file = dir.resolve("secret.yml");
		Files.writeString(file, "key = old\n");
		Files.setPosixFilePermissions(file, PosixFilePermissions.fromString(mode));
		List<Set<PosixFilePermission>> seen = new ArrayList<>();

		recordingNewFiles(dir, entries(dir), seen).write(config("new"), file, WritingMode.REPLACE_ATOMIC);

		assertEquals(mode, permissions(file));
		assertEquals("key = new\n", Files.readString(file));
		assertEquals(List.of(file), entries(dir), "no temporary file is left behind");
		assertEquals(1, seen.size(), "the temporary file exists during the write");
		Set<PosixFilePermission> original = PosixFilePermissions.fromString(mode);
		assertTrue(original.containsAll(seen.get(0)),
				"temporary file more permissive than the original: " + PosixFilePermissions.toString(seen.get(0)));
	}

	@Test
	public void permissiveFilesInTheDirectoryDoNotLeak() throws IOException {
		assumePosix(dir);
		Path file = dir.resolve("secret.yml");
		Files.writeString(file, "key = old\n");
		Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
		// what an interrupted save of an older version left behind, readable by everyone
		Path leftover = dir.resolve(IoUtils.tempConfigFileName(file));
		Files.writeString(leftover, "half a fi");
		Files.setPosixFilePermissions(leftover, PosixFilePermissions.fromString("rw-rw-rw-"));
		List<Path> before = entries(dir);
		List<Set<PosixFilePermission>> seen = new ArrayList<>();

		recordingNewFiles(dir, before, seen).write(config("new"), file, WritingMode.REPLACE_ATOMIC);

		assertEquals("rw-------", permissions(file));
		assertEquals("key = new\n", Files.readString(file));
		assertEquals(before, entries(dir));
		assertEquals(1, seen.size());
		assertEquals("rw-------", PosixFilePermissions.toString(seen.get(0)));
	}

	@Test
	public void newFileGetsTheSamePermissionsAsReplace() throws IOException {
		assumePosix(dir);
		Path replaced = dir.resolve("replace.yml");
		Path atomic = dir.resolve("atomic.yml");

		LINES.write(config("a"), replaced, WritingMode.REPLACE);
		LINES.write(config("a"), atomic, WritingMode.REPLACE_ATOMIC);

		assertEquals(permissions(replaced), permissions(atomic));
		assertEquals("key = a\n", Files.readString(atomic));
		assertEquals(List.of(atomic, replaced), entries(dir));
	}

	@Test
	public void relativeSymbolicLinkIsKept() throws IOException {
		Path real = Files.createDirectory(dir.resolve("real"));
		Path links = Files.createDirectory(dir.resolve("links"));
		Path target = real.resolve("config.yml");
		Files.writeString(target, "key = old\n");
		Path link = links.resolve("config.yml");
		link(link, Paths.get("../real/config.yml"));
		// a chain: chain.yml -> config.yml -> ../real/config.yml
		Path chain = links.resolve("chain.yml");
		link(chain, Paths.get("config.yml"));

		LINES.write(config("new"), link, WritingMode.REPLACE_ATOMIC);

		assertTrue(Files.isSymbolicLink(link), "the link must stay a link");
		assertEquals(Paths.get("../real/config.yml"), Files.readSymbolicLink(link));
		assertEquals("key = new\n", Files.readString(target));
		assertEquals(List.of(target), entries(real));

		LINES.write(config("chained"), chain, WritingMode.REPLACE_ATOMIC);

		assertTrue(Files.isSymbolicLink(chain));
		assertTrue(Files.isSymbolicLink(link));
		assertEquals("key = chained\n", Files.readString(target));
		assertEquals(List.of(chain, link), entries(links));
		assertEquals(List.of(target), entries(real));
	}

	@Test
	public void absoluteSymbolicLinkIsKept() throws IOException {
		Path real = Files.createDirectory(dir.resolve("real"));
		Path target = real.resolve("config.yml");
		Files.writeString(target, "key = old\n");
		Path link = dir.resolve("config.yml");
		link(link, target.toAbsolutePath());

		LINES.write(config("new"), link, WritingMode.REPLACE_ATOMIC);

		assertTrue(Files.isSymbolicLink(link), "the link must stay a link");
		assertEquals(target.toAbsolutePath(), Files.readSymbolicLink(link));
		assertEquals("key = new\n", Files.readString(target));
		assertEquals(List.of(target), entries(real));
		assertEquals(List.of(link, real), entries(dir));
	}

	@Test
	public void danglingSymbolicLinkCreatesItsTarget() throws IOException {
		Path link = dir.resolve("config.yml");
		link(link, Paths.get("missing.yml"));

		LINES.write(config("new"), link, WritingMode.REPLACE_ATOMIC);

		assertTrue(Files.isSymbolicLink(link), "the link must stay a link");
		assertEquals("key = new\n", Files.readString(dir.resolve("missing.yml")));
		assertEquals(List.of(link, dir.resolve("missing.yml")), entries(dir));
	}

	@Test
	public void symbolicLinkLoopIsRefused() throws IOException {
		Path a = dir.resolve("a.yml");
		Path b = dir.resolve("b.yml");
		link(a, Paths.get("b.yml"));
		link(b, Paths.get("a.yml"));

		assertThrows(WritingException.class, () -> LINES.write(config("new"), a, WritingMode.REPLACE_ATOMIC));

		assertTrue(Files.isSymbolicLink(a));
		assertTrue(Files.isSymbolicLink(b));
		assertEquals(List.of(a, b), entries(dir));
	}

	@Test
	public void readOnlyFileIsRefusedLikeReplace() throws IOException {
		Path file = dir.resolve("read-only.yml");
		Files.writeString(file, "key = old\n");
		assumeTrue(file.toFile().setWritable(false), "cannot make the file read-only");
		try {
			assumeFalse(Files.isWritable(file), "the file stays writable (running as root?)");

			WritingException replace = assertThrows(WritingException.class,
					() -> LINES.write(config("new"), file, WritingMode.REPLACE));
			WritingException atomic = assertThrows(WritingException.class,
					() -> LINES.write(config("new"), file, WritingMode.REPLACE_ATOMIC));

			assertInstanceOf(AccessDeniedException.class, replace.getCause());
			assertInstanceOf(AccessDeniedException.class, atomic.getCause());
			assertEquals("key = old\n", Files.readString(file));
			assertEquals(List.of(file), entries(dir));
		} finally {
			file.toFile().setWritable(true);
		}
	}

	@Test
	public void concurrentWritesDoNotCorruptTheFile() throws Exception {
		Path file = dir.resolve("config.yml");
		int threads = 8, writesPerThread = 25;
		Set<String> expected = Collections.synchronizedSet(new HashSet<>());
		List<Throwable> errors = new CopyOnWriteArrayList<>();
		CountDownLatch start = new CountDownLatch(1);
		List<Thread> workers = new ArrayList<>();
		for (int t = 0; t < threads; t++) {
			String value = "thread" + t + "-" + String.valueOf((char)('a' + t)).repeat(50_000);
			expected.add("key = " + value + "\n");
			Thread worker = new Thread(() -> {
				try {
					start.await();
					for (int i = 0; i < writesPerThread; i++) {
						LINES.write(config(value), file, WritingMode.REPLACE_ATOMIC);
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

	@Test
	public void failingWriterLeavesTheFileUntouched() throws IOException {
		Path file = dir.resolve("config.yml");
		Files.writeString(file, "key = old\n");
		WritingException boom = new WritingException("boom");
		ConfigWriter failing = (config, writer) -> {
			try {
				writer.write("key = partial");
				writer.flush();
			} catch (IOException e) {
				throw new WritingException(e);
			}
			throw boom;
		};

		WritingException thrown = assertThrows(WritingException.class,
				() -> failing.write(config("new"), file, WritingMode.REPLACE_ATOMIC));

		assertSame(boom, thrown);
		assertEquals("key = old\n", Files.readString(file));
		assertEquals(List.of(file), entries(dir), "no temporary file is left behind");
	}

	@Test
	public void failingMoveLeavesNoTemporaryFile() throws IOException {
		// a non-empty directory cannot be replaced by a file
		Path file = Files.createDirectory(dir.resolve("config.yml"));
		Path child = Files.writeString(file.resolve("child"), "child");

		assertThrows(WritingException.class, () -> LINES.write(config("new"), file, WritingMode.REPLACE_ATOMIC));

		assertEquals(List.of(file), entries(dir), "no temporary file is left behind");
		assertEquals(List.of(child), entries(file));
	}

	/** The temporary name must not make a long file name fail, when REPLACE can write it. */
	@ParameterizedTest
	@ValueSource(ints = { 244, 255 })
	public void longFileName(int length) throws IOException {
		Path file = dir.resolve("a".repeat(length - ".yml".length()) + ".yml");
		LINES.write(config("old"), file, WritingMode.REPLACE);

		LINES.write(config("new"), file, WritingMode.REPLACE_ATOMIC);

		assertEquals("key = new\n", Files.readString(file));
		assertEquals(List.of(file), entries(dir), "no temporary file is left behind");
	}

	@Test
	public void keepsTheGroup() throws IOException, InterruptedException {
		assumePosix(dir);
		Path file = dir.resolve("config.yml");
		Files.writeString(file, "key = old\n");
		GroupPrincipal defaultGroup = Files.readAttributes(file, PosixFileAttributes.class).group();
		GroupPrincipal otherGroup = null;
		for (String name : userGroups()) {
			try {
				GroupPrincipal group = dir.getFileSystem().getUserPrincipalLookupService().lookupPrincipalByGroupName(name);
				if (!group.equals(defaultGroup)) {
					Files.setAttribute(file, "posix:group", group);
					otherGroup = group;
					break;
				}
			} catch (IOException e) {
				// not a group we can give the file to, try the next one
			}
		}
		assumeTrue(otherGroup != null, "the user belongs to a single group");

		LINES.write(config("new"), file, WritingMode.REPLACE_ATOMIC);

		assertEquals(otherGroup, Files.readAttributes(file, PosixFileAttributes.class).group());
		assertEquals("key = new\n", Files.readString(file));
		assertEquals(List.of(file), entries(dir));
	}

	private static List<String> userGroups() throws InterruptedException {
		try {
			Process id = new ProcessBuilder("id", "-Gn").redirectErrorStream(true).start();
			String out = new String(id.getInputStream().readAllBytes()).trim();
			return id.waitFor() == 0 ? List.of(out.split("\\s+")) : List.of();
		} catch (IOException e) {
			return List.of();
		}
	}

	@Test
	public void relativePathWithoutParent() throws IOException {
		// relative to the working directory, so that the path has no parent
		Path file = Paths.get("replace-atomic-" + System.nanoTime() + ".yml");
		assertNull(file.getParent());
		Path cwd = file.toAbsolutePath().getParent();
		try {
			LINES.write(config("new"), file, WritingMode.REPLACE_ATOMIC);

			assertEquals("key = new\n", Files.readString(file));
		} finally {
			Files.deleteIfExists(file);
		}
		String base = file.getFileName().toString().replace(".yml", "");
		try (Stream<Path> s = Files.list(cwd)) {
			assertEquals(List.of(), s.filter(p -> p.getFileName().toString().startsWith(base)).collect(Collectors.toList()),
					"no temporary file is left behind");
		}
	}

	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	public void writesWithAndWithoutForce(boolean forceToDisk) throws IOException {
		Path file = dir.resolve("config.yml");
		Files.writeString(file, "key = old\n");

		IoUtils.replaceAtomically(file, output -> output.write("key = new\n".getBytes(StandardCharsets.UTF_8)), forceToDisk);

		assertEquals("key = new\n", Files.readString(file));
		assertEquals(List.of(file), entries(dir));
	}

	@Test
	public void atomicWriteSyncProperty() {
		assertTrue(IoUtils.atomicWriteSync(null));
		assertTrue(IoUtils.atomicWriteSync("true"));
		assertTrue(IoUtils.atomicWriteSync("flase"), "a typo keeps the force");
		assertFalse(IoUtils.atomicWriteSync("false"));
		assertFalse(IoUtils.atomicWriteSync(" FALSE "));
	}

	/** A writer that fails with an {@code IOException} (not wrapped in a {@code WritingException}). */
	@Test
	public void failingContentLeavesTheFileUntouched() throws IOException {
		Path file = dir.resolve("config.yml");
		Files.writeString(file, "key = old\n");
		IOException boom = new IOException("boom");

		IoUtils.IoConsumer<OutputStream> failing = output -> {
			output.write("key = partial".getBytes(StandardCharsets.UTF_8));
			output.flush();
			throw boom;
		};

		WritingException thrown = assertThrows(WritingException.class, () -> IoUtils.replaceAtomically(file, failing));

		assertSame(boom, thrown.getCause());
		assertEquals("key = old\n", Files.readString(file));
		assertEquals(List.of(file), entries(dir), "no temporary file is left behind");
	}

	@Test
	public void failedCleanupIsAddedToTheFailure() throws IOException {
		Path file = dir.resolve("config.yml");
		Files.writeString(file, "key = old\n");
		List<Path> before = entries(dir);
		IOException boom = new IOException("boom");
		List<Path> swapped = new ArrayList<>();

		IoUtils.IoConsumer<OutputStream> failing = output -> {
			// replace the temporary file with a non-empty directory, which cannot be deleted
			for (Path p : entries(dir)) {
				if (!before.contains(p)) {
					try {
						Files.delete(p);
						Files.createDirectory(p);
						Files.writeString(p.resolve("child"), "child");
						swapped.add(p);
					} catch (IOException e) {
						// an open file cannot be deleted on some systems (Windows)
					}
				}
			}
			throw boom;
		};

		// the write fails whether or not the swap worked: only the assertions below depend on it
		WritingException thrown = assertThrows(WritingException.class, () -> IoUtils.replaceAtomically(file, failing));
		assumeTrue(swapped.size() == 1, "cannot replace the temporary file while it is open");

		assertSame(boom, thrown.getCause());
		assertEquals(1, boom.getSuppressed().length);
		assertInstanceOf(DirectoryNotEmptyException.class, boom.getSuppressed()[0]);
		assertEquals("key = old\n", Files.readString(file));
		assertTrue(Files.isDirectory(swapped.get(0)));
		assertEquals(2, entries(dir).size());
	}

	/** Returns the name of the temporary file that a write to {@code file} uses. */
	private String temporaryName(Path file) throws IOException {
		List<Path> before = entries(dir);
		List<String> seen = new ArrayList<>();

		IoUtils.replaceAtomically(file, output -> {
			for (Path p : entries(dir)) {
				if (!before.contains(p)) {
					seen.add(p.getFileName().toString());
				}
			}
			output.write("key = new\n".getBytes(StandardCharsets.UTF_8));
		});

		assertEquals("key = new\n", Files.readString(file));
		assertEquals(List.of(file), entries(dir), "no temporary file is left behind");
		assertEquals(1, seen.size(), "the temporary file exists during the write");
		return seen.get(0);
	}

	@Test
	public void temporaryNameKeepsTheExtension() throws IOException {
		String name = temporaryName(dir.resolve("config.yml"));

		assertTrue(name.matches("config\\.new\\.[0-9a-z]{6}\\.tmp\\.yml"), name);
	}

	@Test
	public void temporaryNameWithoutExtension() throws IOException {
		String name = temporaryName(dir.resolve("config"));

		assertTrue(name.matches("config\\.new\\.[0-9a-z]{6}\\.tmp"), name);
	}

	/** An extension too long to be kept is dropped, rather than making the name too long. */
	@Test
	public void temporaryNameDropsAnExtensionTooLong() throws IOException {
		String name = temporaryName(dir.resolve("a." + "x".repeat(253)));

		assertTrue(name.matches("a\\.new\\.[0-9a-z]{6}\\.tmp"), name);
	}

	/**
	 * The middle part ({@code .new.<6 random characters>.tmp}) takes 15 bytes, out of 255: an extension of 240
	 * bytes (with its dot) leaves no room for the base name, so it is dropped.
	 */
	@Test
	public void temporaryNameDropsAnExtensionAtTheLimit() throws IOException {
		String name = temporaryName(dir.resolve("a." + "x".repeat(239)));

		assertTrue(name.matches("a\\.new\\.[0-9a-z]{6}\\.tmp"), name);
	}

	/** One byte under the limit, the extension is kept, and the base name is shortened to the 1 byte left. */
	@Test
	public void temporaryNameKeepsAnExtensionJustUnderTheLimit() throws IOException {
		String extension = "." + "x".repeat(238);
		String name = temporaryName(dir.resolve("abc" + extension));

		assertTrue(name.matches("a\\.new\\.[0-9a-z]{6}\\.tmp" + extension.replace(".", "\\.")), name);
		assertEquals(255, name.length());
	}

	/** Returns the path of {@code name} in the test directory, if the file system can store that name. */
	private Path nonAsciiPath(String name) {
		try {
			Path path = dir.resolve(name);
			assumeTrue(path.getFileName().toString().equals(name), "the file name is not kept");
			return path;
		} catch (InvalidPathException e) {
			assumeTrue(false, "cannot store non-ASCII file names here (sun.jnu.encoding): " + e);
			return null;
		}
	}

	/** The base name is shortened by whole code points of 2 bytes: 236 bytes are left, 118 of them fit. */
	@Test
	public void temporaryNameTruncatesTwoByteCodePoints() throws IOException {
		Path file = nonAsciiPath("\u00e9".repeat(125) + ".yml"); // 254 bytes

		String name = temporaryName(file);

		assertTrue(name.matches("\u00e9{118}\\.new\\.[0-9a-z]{6}\\.tmp\\.yml"), name);
		assertEquals(255, name.getBytes(StandardCharsets.UTF_8).length);
	}

	/** A code point of 4 bytes (2 chars) that does not fit entirely is dropped, never split. */
	@Test
	public void temporaryNameDoesNotSplitACodePoint() throws IOException {
		String emoji = "\ud83d\ude00";
		Path file = nonAsciiPath("a" + emoji.repeat(62) + ".yml"); // 253 bytes

		String name = temporaryName(file);

		// 236 bytes are left for the base name: "a" and 58 emojis take 233, a 59th would take 237
		assertTrue(name.startsWith("a" + emoji.repeat(58) + ".new."), name);
		assertTrue(name.matches("a(" + emoji + "){58}\\.new\\.[0-9a-z]{6}\\.tmp\\.yml"), name);
		assertEquals(252, name.getBytes(StandardCharsets.UTF_8).length);
	}

	/** The zip file system has no POSIX permissions by default. */
	@Test
	public void newFileWithoutPosixPermissions() throws IOException {
		Map<String, String> env = Map.of("create", "true");
		try (FileSystem zip = FileSystems.newFileSystem(dir.resolve("configs.zip"), env)) {
			assertFalse(zip.supportedFileAttributeViews().contains("posix"));
			Path file = zip.getPath("/config.yml");

			LINES.write(config("new"), file, WritingMode.REPLACE_ATOMIC);

			assertEquals("key = new\n", Files.readString(file));
			assertEquals(List.of(file), entries(zip.getPath("/")), "no temporary file is left behind");
		}
	}

	/**
	 * The zip file system cannot move a file over another one ({@code FileAlreadyExistsException}), with or
	 * without POSIX permissions. Before the move, the metadata of the file is read without the {@code unix} view
	 * (with POSIX permissions), or not at all (without them): the write must get to the move in both cases, then
	 * fail without touching the file or leaving the temporary file behind.
	 */
	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	public void existingFileInZipIsRefused(boolean posix) throws IOException {
		Map<String, String> env = Map.of("create", "true", "enablePosixFileAttributes", String.valueOf(posix));
		try (FileSystem zip = FileSystems.newFileSystem(dir.resolve("configs.zip"), env)) {
			assertEquals(posix, zip.supportedFileAttributeViews().contains("posix"));
			assertFalse(zip.supportedFileAttributeViews().contains("unix"));
			Path file = zip.getPath("/config.yml");
			Files.writeString(file, "key = old\n");
			if (posix) {
				Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-r-----"));
			}

			WritingException thrown = assertThrows(WritingException.class,
					() -> LINES.write(config("new"), file, WritingMode.REPLACE_ATOMIC));

			assertInstanceOf(FileAlreadyExistsException.class, thrown.getCause());
			assertEquals("key = old\n", Files.readString(file));
			if (posix) {
				assertEquals("rw-r-----", permissions(file));
			}
			assertEquals(List.of(file), entries(zip.getPath("/")), "no temporary file is left behind");
		}
	}
}
