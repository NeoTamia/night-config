package re.neotamia.nightconfig.core.io;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static re.neotamia.nightconfig.core.io.ReplaceAtomicTest.assumePosix;
import static re.neotamia.nightconfig.core.io.ReplaceAtomicTest.entries;
import static re.neotamia.nightconfig.core.io.ReplaceAtomicTest.permissions;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Tests {@link WritingMode#REPLACE_ATOMIC} on a {@link FaultyFileSystem}, for the cases that no real file system
 * reaches in a test: a file system without {@code FileChannel}, without the {@code unix} view, a move that is not
 * atomic or that fails unexpectedly, a group that cannot be given, collisions of temporary names.
 */
public class ReplaceAtomicFaultsTest {
	private static final String TEMPORARY_NAME = "config\\.new\\.[0-9a-z]{6}\\.tmp\\.yml";

	@TempDir
	Path dir;

	final FaultyFileSystem fs = new FaultyFileSystem();
	/** The file to replace, as a real path: {@link #file} is the same file, on the faulty file system. */
	Path real;
	Path file;

	@BeforeEach
	void createFile() throws IOException {
		real = Files.writeString(dir.resolve("config.yml"), "key = old\n");
		file = fs.wrap(real);
	}

	static IoUtils.IoConsumer<OutputStream> content(String value) {
		return output -> output.write(("key = " + value + "\n").getBytes(StandardCharsets.UTF_8));
	}

	/** Returns permissions that a new file of the directory does not get, so that they must be given back. */
	private String permissionsNotFromTheUmask() throws IOException {
		Path probe = Files.createFile(dir.resolve("probe"));
		String defaults = permissions(probe);
		Files.delete(probe);
		return defaults.equals("rw-------") ? "rw-r-----" : "rw-------";
	}

	/** Without {@code FileChannel}, the permissions are given back before the content is written. */
	@Test
	public void withoutFileChannelPermissionsAreRestoredBeforeWriting() throws IOException {
		assumePosix(dir);
		String mode = permissionsNotFromTheUmask();
		Files.setPosixFilePermissions(real, PosixFilePermissions.fromString(mode));
		fs.fileChannels = false;
		List<String> seen = new ArrayList<>();

		// forced to the disk if possible: without FileChannel, it is not, and the write still works
		IoUtils.replaceAtomically(file, output -> {
			for (Path p : entries(dir)) {
				if (!p.equals(real)) {
					seen.add(p.getFileName() + " " + permissions(p));
				}
			}
			content("new").accept(output);
		}, true);

		assertEquals(1, seen.size(), "the temporary file exists during the write");
		assertTrue(seen.get(0).matches(TEMPORARY_NAME + " " + mode.replace("-", "\\-")), seen.get(0));
		assertEquals(List.of(), fs.groupChanges, "the group already matches");
		assertEquals(mode, permissions(real));
		assertEquals("key = new\n", Files.readString(real));
		assertEquals(List.of(real), entries(dir), "no temporary file is left behind");
	}

	@Test
	public void withoutFileChannelAndWithoutPosixPermissions() throws IOException {
		fs.fileChannels = false;
		fs.views = Set.of("basic");

		IoUtils.replaceAtomically(file, content("new"), true);

		assertEquals("key = new\n", Files.readString(real));
		assertEquals(List.of(real), entries(dir), "no temporary file is left behind");
	}

	/**
	 * Without {@code FileChannel}, the temporary file is created with the default permissions: if they cannot be
	 * changed to those of the file, the content is not written to it, since it could be more readable.
	 */
	@Test
	public void withoutFileChannelUnrestoredPermissionsStopTheWrite() throws IOException {
		assumePosix(dir);
		String mode = permissionsNotFromTheUmask();
		Files.setPosixFilePermissions(real, PosixFilePermissions.fromString(mode));
		fs.fileChannels = false;
		IOException refused = new IOException("permissions refused");
		fs.setPermissionsFault = refused;
		List<String> written = new ArrayList<>();

		WritingException thrown = assertThrows(WritingException.class, () -> IoUtils.replaceAtomically(file, output -> {
			written.add("called");
			content("new").accept(output);
		}));

		assertSame(refused, thrown.getCause());
		assertEquals(List.of(), written, "nothing is written to the temporary file");
		assertEquals("key = old\n", Files.readString(real));
		assertEquals(mode, permissions(real));
		assertEquals(List.of(real), entries(dir), "no temporary file is left behind");
	}

	@Test
	public void atomicMoveNotSupported() throws IOException {
		AtomicMoveNotSupportedException notAtomic = new AtomicMoveNotSupportedException("a", "b", "not atomic");
		fs.moveFault = notAtomic;

		WritingException thrown = assertThrows(WritingException.class,
				() -> IoUtils.replaceAtomically(file, content("new")));

		assertSame(notAtomic, thrown.getCause());
		assertTrue(thrown.getMessage().contains("WritingMode.REPLACE_ATOMIC is not supported for this path, "
				+ "use WritingMode.REPLACE instead"), thrown.getMessage());
		assertTrue(thrown.getMessage().contains("'" + real + "'"), thrown.getMessage());
		assertEquals("key = old\n", Files.readString(real));
		assertEquals(List.of(real), entries(dir), "no temporary file is left behind");
	}

	@Test
	public void runtimeExceptionFromTheMoveIsRethrown() throws IOException {
		IllegalStateException unexpected = new IllegalStateException("unexpected");
		fs.moveFault = unexpected;

		IllegalStateException thrown = assertThrows(IllegalStateException.class,
				() -> IoUtils.replaceAtomically(file, content("new")));

		assertSame(unexpected, thrown);
		assertEquals("key = old\n", Files.readString(real));
		assertEquals(List.of(real), entries(dir), "no temporary file is left behind");
	}

	/**
	 * Returns permissions that the umask reduces, so that a temporary file created with them (or with the
	 * defaults) must be given them back.
	 */
	private String permissionsReducedByTheUmask() throws IOException {
		Path probe = Files.createFile(dir.resolve("probe"));
		String defaults = permissions(probe);
		Files.delete(probe);
		assumeFalse(defaults.equals("rw-rw-rw-"), "the umask removes no permission");
		return "rw-rw-rw-";
	}

	static Stream<Arguments> groupFaults() {
		return Stream.of(true, false).flatMap(fileChannels -> Stream.of(
				new IOException("not a member of the group"), new UnsupportedOperationException(),
				new SecurityException(), new ClassCastException())
				.map(fault -> Arguments.of(fault, fileChannels)));
	}

	/**
	 * A group that the process cannot give does not fail the write: the file gets the default group, and the
	 * permissions are still given back (the failure does not skip them).
	 */
	@ParameterizedTest
	@MethodSource("groupFaults")
	public void groupThatCannotBeGiven(Exception fault, boolean fileChannels) throws IOException {
		assumeTrue(FileSystems.getDefault().supportedFileAttributeViews().contains("unix"), "no unix view here");
		String mode = permissionsReducedByTheUmask();
		Files.setPosixFilePermissions(real, PosixFilePermissions.fromString(mode));
		Object defaultGroup = Files.getAttribute(real, "unix:gid");
		fs.otherGroupOf = real;
		fs.setGroupFault = fault;
		fs.fileChannels = fileChannels;

		IoUtils.replaceAtomically(file, content("new"));

		assertEquals(1, fs.groupChanges.size());
		FaultyFileSystem.GroupChange change = fs.groupChanges.get(0);
		assertEquals("unix:gid", change.attribute());
		assertEquals(FaultyFileSystem.OTHER_GID, change.group());
		assertTrue(change.path().getFileName().toString().matches(TEMPORARY_NAME), change.path().toString());
		assertEquals(defaultGroup, Files.getAttribute(real, "unix:gid"));
		assertEquals(mode, permissions(real));
		assertEquals("key = new\n", Files.readString(real));
		assertEquals(List.of(real), entries(dir), "no temporary file is left behind");
	}

	/** Without the {@code unix} view, the group is given with the {@code posix} view, before the write. */
	@Test
	public void groupWithoutUnixView() throws IOException {
		assumePosix(dir);
		fs.views = Set.of("basic", "owner", "posix");
		fs.otherGroupOf = real;
		List<Integer> changesBeforeWriting = new ArrayList<>();

		IoUtils.replaceAtomically(file, output -> {
			changesBeforeWriting.add(fs.groupChanges.size());
			content("new").accept(output);
		});

		assertEquals(List.of(1), changesBeforeWriting);
		FaultyFileSystem.GroupChange change = fs.groupChanges.get(0);
		assertEquals("posix:group", change.attribute());
		assertSame(FaultyFileSystem.OTHER_GROUP, change.group());
		assertTrue(change.path().getFileName().toString().matches(TEMPORARY_NAME), change.path().toString());
		assertEquals("key = new\n", Files.readString(real));
		assertEquals(List.of(real), entries(dir), "no temporary file is left behind");
	}

	/** A temporary name that exists is never reused: another random name is tried. */
	@Test
	public void collisionsTryAnotherName() throws IOException {
		fs.collisions = 3;

		IoUtils.replaceAtomically(file, content("new"));

		assertEquals(List.of(), fs.groupChanges, "the group already matches");
		assertEquals(4, fs.createdNew.size());
		assertEquals(4, new HashSet<>(fs.createdNew).size(), "each attempt uses a new name: " + fs.createdNew);
		for (Path p : fs.createdNew) {
			assertEquals(dir, p.getParent());
			assertTrue(p.getFileName().toString().matches(TEMPORARY_NAME), p.toString());
		}
		assertEquals("key = new\n", Files.readString(real));
		assertEquals(List.of(real), entries(dir), "no temporary file is left behind");
	}

	/** Without {@code FileChannel}, the temporary file is also created only if it does not exist. */
	@Test
	public void collisionsWithoutFileChannel() throws IOException {
		fs.fileChannels = false;
		fs.collisions = 3;

		IoUtils.replaceAtomically(file, content("new"));

		assertEquals(4, fs.createdNew.size());
		assertEquals(4, new HashSet<>(fs.createdNew).size(), "each attempt uses a new name: " + fs.createdNew);
		assertEquals("key = new\n", Files.readString(real));
		assertEquals(List.of(real), entries(dir), "no temporary file is left behind");
	}

	@Test
	public void tooManyCollisionsFail() throws IOException {
		fs.collisions = Integer.MAX_VALUE;

		WritingException thrown = assertThrows(WritingException.class,
				() -> IoUtils.replaceAtomically(file, content("new")));

		assertInstanceOf(FileAlreadyExistsException.class, thrown.getCause());
		assertEquals(100, fs.createdNew.size(), "gives up after 100 attempts");
		assertEquals("key = old\n", Files.readString(real));
		assertEquals(List.of(real), entries(dir));
	}
}
