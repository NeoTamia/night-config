package re.neotamia.nightconfig.core.io;

import static java.nio.file.StandardOpenOption.CREATE_NEW;
import static java.nio.file.StandardOpenOption.WRITE;

import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystemException;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

/**
 * IO utilities for INTERNAL use only (do not use oustide of night-config).
 */
public final class IoUtils {
	/**
	 * Like {@code Runnable}, but with a throwable {@code IOException}.
	 */
	@FunctionalInterface
	public interface IoRunnable {
		void run() throws IOException;
	}

	/**
	 * Like {@code Consumer}, but with a throwable {@code IOException}.
	 *
	 * @param <T> the type of the input
	 */
	@FunctionalInterface
	public interface IoConsumer<T> {
		/**
		 * Performs this operation on the given argument.
		 *
		 * @param t the input argument
		 * @throws IOException if an I/O error occurs
		 */
		void accept(T t) throws IOException;
	}

	/** Same limit as Linux, so that a cycle of links fails instead of looping forever. */
	private static final int MAX_SYMBOLIC_LINKS = 40;

	/** What a file created without explicit permissions gets, before the umask. */
	private static final Set<PosixFilePermission> NEW_FILE_PERMISSIONS = PosixFilePermissions.fromString("rw-rw-rw-");

	public static final class RetryFailedException extends IOException {
		RetryFailedException(String msg, IOException cause) {
			super(msg, cause);
		}
	}

	static class OptionHolder {
		static final long RETRY_DELAY_MILLIS;
		static final int RETRY_MAX_TIMES;
		/** False to skip forcing {@link WritingMode#REPLACE_ATOMIC} writes to the disk. */
		static final boolean ATOMIC_WRITE_SYNC = atomicWriteSync(System.getProperty("nightconfig.atomicWriteSync"));

		static {
			boolean isWindows = System.getProperty("os.name", "?").trim().toLowerCase().startsWith("windows");
			// Default max delay (delay*times) per OS (chosen arbitrarily, knowing that most
			// issues happen on Windows):
			// - Windows: 1.5s (3 retrys)
			// - Others: 0.5s (1 try + 500ms delay + 1 retry)

			String delayProps = System.getProperty("nightconfig.accessDeniedRetryDelayMillis", "?");
			long delay;
			try {
				delay = Long.parseLong(delayProps);
			} catch (NumberFormatException ex) {
				delay = 500;
			}

			String timesProps = System.getProperty("nightconfig.accessDeniedRetryMaxTimes", "?");
			int times;
			try {
				times = Integer.parseInt(timesProps);
			} catch (NumberFormatException ex) {
				times = isWindows ? 3 : 1;
			}

			RETRY_DELAY_MILLIS = delay;
			RETRY_MAX_TIMES = times;
		}
	}

	/**
	 * Parses the {@code nightconfig.atomicWriteSync} property: only {@code false} (in any case) disables the force,
	 * so that a typo does not silently lose durability.
	 */
	static boolean atomicWriteSync(String property) {
		return property == null || !property.trim().equalsIgnoreCase("false");
	}

	static String[] splitOnce(String s, char c) {
		int i = s.lastIndexOf(c);
		if (i < 0) {
			return new String[] { s };
		} else {
			return new String[] { s.substring(0, i), s.substring(i + 1) };
		}
	}

	/**
	 * Generates a filename (not path) for a temporary config file, for use with {@link WritingMode#REPLACE_ATOMIC}.
	 * Tries to keep the extension of the original file, to make it easier to find config files and to add them to
	 * file scanning whitelist (see the issue related to Windows Defender locking config files).
	 * <p>
	 * {@link WritingMode#REPLACE_ATOMIC} no longer uses this fixed name, which two concurrent writes would share:
	 * {@link #replaceAtomically(Path, IoConsumer)} inserts a random part before {@code .tmp}, for instance
	 * {@code config.new.k3x9qa.tmp.toml} for {@code config.toml}.
	 *
	 * @param originalFile the original config file
	 * @return a filename for the temporary file (the file is not created by this method)
	 */
	public static String tempConfigFileName(Path originalFile) {
		String filename = originalFile.getFileName().toString();
		String[] parts = splitOnce(filename, '.');
		if (parts.length == 1) {
			return filename + ".new.tmp";
		} else {
			return parts[0] + ".new.tmp." + parts[1];
		}
	}

	/**
	 * Writes a file with {@link WritingMode#REPLACE_ATOMIC}: the content is written to a new temporary file in the
	 * same directory, which is then atomically moved over the file. Readers see either the old content or the new
	 * one, never a partial write. See {@link WritingMode#REPLACE_ATOMIC} for how links, permissions, concurrent
	 * writes and failures are handled.
	 *
	 * @param file    the file to replace
	 * @param content writes the new content to the given stream (closing it only flushes it)
	 * @throws WritingException if the file cannot be replaced; a {@code RuntimeException} thrown by {@code content}
	 *                          is rethrown as is
	 */
	public static void replaceAtomically(Path file, IoConsumer<OutputStream> content) {
		replaceAtomically(file, content, OptionHolder.ATOMIC_WRITE_SYNC);
	}

	/**
	 * Like {@link #replaceAtomically(Path, IoConsumer)}, with an explicit choice to force the content to the disk.
	 *
	 * @param file        the file to replace
	 * @param content     writes the new content to the given stream (closing it only flushes it)
	 * @param forceToDisk true to force the content of the temporary file to the disk before the move
	 */
	static void replaceAtomically(Path file, IoConsumer<OutputStream> content, boolean forceToDisk) {
		final String writeFailed = String.format("Failed to write (%s) the config to: %s", WritingMode.REPLACE_ATOMIC, file);
		final Path target;
		final PosixMetadata original;
		final TemporaryFile tmp;
		try {
			target = followSymbolicLinks(file);
			final boolean exists = Files.exists(target);
			if (exists && !Files.isWritable(target)) {
				throw new WritingException(writeFailed, new AccessDeniedException(target.toString()));
			}
			final FileAttribute<?>[] attributes;
			if (target.getFileSystem().supportedFileAttributeViews().contains("posix")) {
				original = exists ? PosixMetadata.of(target) : null;
				// The umask applies, so the temporary file may get fewer permissions than asked, never more.
				attributes = new FileAttribute<?>[] {
					PosixFilePermissions.asFileAttribute(exists ? original.permissions : NEW_FILE_PERMISSIONS)
				};
			} else {
				original = null;
				attributes = new FileAttribute<?>[0];
			}
			tmp = TemporaryFile.create(target, attributes);
		} catch (IOException e) {
			throw new WritingException(writeFailed, e);
		}
		try {
			try (OutputStream output = tmp.output) {
				if (original != null) {
					copyGroupAndPermissions(original, tmp);
				}
				content.accept(new FlushOnCloseOutputStream(output));
				output.flush();
				// Flush the content to the disk before the rename: otherwise, after a power loss, some file systems
				// can show the renamed file empty. The directory is not forced: it would double the cost, for the
				// rename only (after a power loss, the file would hold either the old or the new content).
				if (forceToDisk && tmp.channel != null) {
					tmp.channel.force(true);
				}
			}
		} catch (IOException e) {
			deleteAfterFailure(tmp.path, e);
			throw new WritingException(writeFailed, e);
		} catch (RuntimeException | Error e) {
			deleteAfterFailure(tmp.path, e);
			throw e;
		}
		try {
			retryIfAccessDenied("move", () -> Files.move(tmp.path, target, StandardCopyOption.ATOMIC_MOVE));
		} catch (AtomicMoveNotSupportedException e) {
			// can fail in some conditions (OS and filesystem-dependent)
			deleteAfterFailure(tmp.path, e);
			String msg = String.format(
					"Failed to atomically move the config from '%s' to '%s': WritingMode.REPLACE_ATOMIC is not supported for this path, use WritingMode.REPLACE instead.",
					tmp.path, target);
			throw new WritingException(msg, e);
		} catch (IOException e) {
			deleteAfterFailure(tmp.path, e);
			String msg = String.format("Failed to atomically write (%s) the config to: %s", WritingMode.REPLACE_ATOMIC, file);
			throw new WritingException(msg, e);
		} catch (RuntimeException | Error e) {
			deleteAfterFailure(tmp.path, e);
			throw e;
		}
	}

	/**
	 * Gives the temporary file the group and the permissions of the file it replaces, before anything is written
	 * to it. Best effort when the temporary file was created with the original permissions: it then has them minus
	 * the umask, never more, and some file systems (vfat, CIFS, NFS...) refuse to change them.
	 */
	private static void copyGroupAndPermissions(PosixMetadata original, TemporaryFile tmp) throws IOException {
		try {
			PosixMetadata current = PosixMetadata.of(tmp.path);
			if (!original.group.equals(current.group)) {
				try {
					// the group of the directory or of the user by default; only a group the user belongs to works
					original.setGroup(tmp.path);
				} catch (IOException | UnsupportedOperationException | SecurityException | ClassCastException e) {
					// best effort: the file keeps the default group
				}
			}
			if (!original.permissions.equals(current.permissions)) {
				// Give back the permissions that the umask removed (only toward the original ones).
				Files.setPosixFilePermissions(tmp.path, original.permissions);
			}
		} catch (IOException | UnsupportedOperationException e) {
			if (!tmp.createdWithAttributes) {
				// the file may be more readable than the original: do not write the content to it
				throw e;
			}
		}
	}

	/** The permissions and the group of a file. */
	private static final class PosixMetadata {
		final Set<PosixFilePermission> permissions;
		/**
		 * The gid ({@code unix:gid}) when the file system has the {@code unix} view, else the {@code GroupPrincipal}:
		 * {@code PosixFileAttributes.group()} looks up the group name, which can take milliseconds (NSS).
		 */
		final Object group;

		private PosixMetadata(Set<PosixFilePermission> permissions, Object group) {
			this.permissions = permissions;
			this.group = group;
		}

		static PosixMetadata of(Path path) throws IOException {
			if (path.getFileSystem().supportedFileAttributeViews().contains("unix")) {
				Map<String, Object> unix = Files.readAttributes(path, "unix:permissions,gid");
				@SuppressWarnings("unchecked")
				Set<PosixFilePermission> permissions = (Set<PosixFilePermission>)unix.get("permissions");
				return new PosixMetadata(permissions, unix.get("gid"));
			}
			PosixFileAttributes posix = Files.readAttributes(path, PosixFileAttributes.class);
			return new PosixMetadata(posix.permissions(), posix.group());
		}

		void setGroup(Path path) throws IOException {
			Files.setAttribute(path, (group instanceof Integer) ? "unix:gid" : "posix:group", group);
		}
	}

	/** A new temporary file next to the file to replace, open for writing. */
	private static final class TemporaryFile {
		/** How many random names to try before giving up. */
		private static final int MAX_ATTEMPTS = 100;
		/** Usual limit of a file name: 255 bytes (ext4, NTFS in UTF-16 units, APFS, tmpfs...). */
		private static final int MAX_NAME_BYTES = 255;
		private static final Set<StandardOpenOption> OPTIONS = EnumSet.of(CREATE_NEW, WRITE);

		final Path path;
		/** True if the file was created with the requested attributes (false without FileChannel support). */
		final boolean createdWithAttributes;
		/** The channel behind {@link #output}, or {@code null} if the file system has no {@code FileChannel}. */
		final FileChannel channel;
		final OutputStream output;

		private TemporaryFile(Path path, boolean createdWithAttributes, FileChannel channel, OutputStream output) {
			this.path = path;
			this.createdWithAttributes = createdWithAttributes;
			this.channel = channel;
			this.output = output;
		}

		/**
		 * Creates the temporary file with a random name, failing if it exists (so it never follows a link or
		 * truncates another write's file).
		 */
		static TemporaryFile create(Path target, FileAttribute<?>[] attributes) throws IOException {
			// toAbsolutePath: a relative path may have no parent
			final Path dir = target.toAbsolutePath().getParent();
			final String name = target.getFileName().toString();
			for (int attempt = 1; ; attempt++) {
				Path path = dir.resolve(name(name, randomPart()));
				try {
					try {
						FileChannel channel = FileChannel.open(path, OPTIONS, attributes);
						return new TemporaryFile(path, true, channel, Channels.newOutputStream(channel));
					} catch (UnsupportedOperationException e) {
						// no FileChannel on this file system: write without forcing the content to the disk
						// (and nothing is written before its permissions are set, see copyGroupAndPermissions)
						return new TemporaryFile(path, attributes.length == 0, null,
								Files.newOutputStream(path, CREATE_NEW, WRITE));
					}
				} catch (FileAlreadyExistsException e) {
					if (attempt == MAX_ATTEMPTS) {
						throw e;
					}
				}
			}
		}

		/** 6 random characters: short, to keep long file names writable, and enough to avoid most collisions. */
		private static String randomPart() {
			return Long.toString(ThreadLocalRandom.current().nextLong(36L * 36 * 36 * 36 * 36, 36L * 36 * 36 * 36 * 36 * 36), 36);
		}

		/**
		 * {@code config.toml} gives {@code config.new.<random>.tmp.toml}. If that is too long, the base name, then
		 * the extension, is shortened: a file name that {@link WritingMode#REPLACE} can write must work too.
		 */
		static String name(String fileName, String random) {
			final String[] parts = splitOnce(fileName, '.');
			String base = parts[0];
			String extension = (parts.length == 1) ? "" : "." + parts[1];
			final String middle = ".new." + random + ".tmp";
			if (utf8Length(middle + extension) >= MAX_NAME_BYTES) {
				extension = "";
			}
			base = truncateUtf8(base, MAX_NAME_BYTES - utf8Length(middle + extension));
			return base + middle + extension;
		}

		private static int utf8Length(String s) {
			return s.getBytes(StandardCharsets.UTF_8).length;
		}

		/** Keeps the longest prefix of {@code s} that fits in {@code maxBytes} bytes, without splitting a code point. */
		private static String truncateUtf8(String s, int maxBytes) {
			if (utf8Length(s) <= maxBytes) {
				return s;
			}
			// s is longer than maxBytes, so a code point that does not fit is always found before its end
			int end = 0, bytes = 0;
			while (true) {
				int cp = s.codePointAt(end);
				int cpBytes = utf8Length(new String(Character.toChars(cp)));
				if (bytes + cpBytes > maxBytes) {
					return s.substring(0, end);
				}
				bytes += cpBytes;
				end += Character.charCount(cp);
			}
		}
	}

	/** Lets the writer close its stream without closing the channel, which still has to be forced. */
	private static final class FlushOnCloseOutputStream extends FilterOutputStream {
		FlushOnCloseOutputStream(OutputStream out) {
			super(out);
		}

		@Override
		public void write(byte[] b, int off, int len) throws IOException {
			out.write(b, off, len);
		}

		@Override
		public void close() throws IOException {
			flush();
		}
	}

	/**
	 * Follows a chain of symbolic links. A relative link is resolved against the directory that contains it.
	 *
	 * @param file the path to follow
	 * @return the first path of the chain that is not a symbolic link (it may not exist)
	 * @throws IOException if a link cannot be read, or if the chain is too long (probably a cycle)
	 */
	static Path followSymbolicLinks(Path file) throws IOException {
		Path target = file;
		for (int links = 0; Files.isSymbolicLink(target); links++) {
			if (links == MAX_SYMBOLIC_LINKS) {
				throw new FileSystemException(file.toString(), null, "Too many levels of symbolic links");
			}
			target = target.resolveSibling(Files.readSymbolicLink(target));
		}
		return target;
	}

	private static void deleteAfterFailure(Path tmp, Throwable failure) {
		try {
			Files.deleteIfExists(tmp);
		} catch (IOException e) {
			failure.addSuppressed(e);
		}
	}

	/**
     * Run an IO operation and retry it (at most {@code maxRetries} retries) if it
     * fails with {@code AccessDeniedException}.
     * See <a href="https://github.com/TheElectronWill/night-config/issues/183">github</a>.
     *
     * @param name a name to print in error messages
     * @param r the operation to run
     * @throws IOException if it fails after retrying too many times, or for an error other than {@code AccessDeniedException}
     */
	public static void retryIfAccessDenied(String name, IoRunnable r) throws IOException {
		// load the default values from java properties, keep them in memory once loaded
		retryIfAccessDenied(
			name,
			r,
			OptionHolder.RETRY_MAX_TIMES,
			OptionHolder.RETRY_DELAY_MILLIS,
			TimeUnit.MILLISECONDS
		);
	}

	public static void retryIfAccessDenied(String name, IoRunnable r, int maxRetries, long retryDelay, TimeUnit delayUnit) throws IOException {
		AccessDeniedException lastException = null;
		for (int i = 0; i <= maxRetries; i++) {
			try {
				r.run();
				return;
			} catch (AccessDeniedException ex) {
				// The file may be locked by another application (like an antivirus),
				// try again after some time
				lastException = ex;
				try {
					Thread.sleep(delayUnit.toMillis(retryDelay));
				} catch (InterruptedException e) {
					// ignore
				}
			}
		}
		String msg = String.format("IO operation '%s' failed after %s attempts", name, maxRetries);
		throw new RetryFailedException(msg, lastException);
	}
}
