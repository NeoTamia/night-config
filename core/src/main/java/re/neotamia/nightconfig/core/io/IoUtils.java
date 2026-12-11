package re.neotamia.nightconfig.core.io;

import static java.nio.file.StandardOpenOption.TRUNCATE_EXISTING;
import static java.nio.file.StandardOpenOption.WRITE;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.channels.FileChannel;
import java.nio.file.AccessDeniedException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.FileAttribute;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.Set;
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
	 * {@code config.new.123456789.tmp.toml} for {@code config.toml}.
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
	 * one, never a partial write. The content of the temporary file is flushed to the disk before the move, and the
	 * directory after it when the platform allows, so that a power loss cannot leave an empty file.
	 * <ul>
	 * <li>Symbolic links are followed (relative ones are resolved against the directory of the link): the file at
	 * the end of the chain is replaced and the links are kept. A dangling link creates its target.</li>
	 * <li>The temporary file has a unique name, so concurrent writes to the same file do not clobber each other:
	 * the last move wins.</li>
	 * <li>On a file system with POSIX permissions, the temporary file is created with the permissions of the
	 * existing file, so the new content is never more readable than the old one, not even during the write. A new
	 * file gets the same permissions as with {@link WritingMode#REPLACE}.</li>
	 * <li>An existing file that is not writable is refused with an {@link AccessDeniedException}, like
	 * {@link WritingMode#REPLACE} does, although the move would only need the directory to be writable.</li>
	 * <li>If anything fails, the temporary file is deleted and the existing file is left untouched.</li>
	 * </ul>
	 *
	 * @param file    the file to replace
	 * @param content writes the new content to the given stream, which it may close
	 * @throws WritingException if the file cannot be replaced; a {@code RuntimeException} thrown by {@code content}
	 *                          is rethrown as is
	 */
	public static void replaceAtomically(Path file, IoConsumer<OutputStream> content) {
		final String writeFailed = String.format("Failed to write (%s) the config to: %s", WritingMode.REPLACE_ATOMIC, file);
		final Path target;
		final FileAttribute<?>[] attributes;
		final Set<PosixFilePermission> permissions;
		final Path tmp;
		try {
			target = followSymbolicLinks(file);
			final boolean exists = Files.exists(target);
			if (exists && !Files.isWritable(target)) {
				throw new WritingException(writeFailed, new AccessDeniedException(target.toString()));
			}
			if (target.getFileSystem().supportedFileAttributeViews().contains("posix")) {
				permissions = exists ? Files.getPosixFilePermissions(target) : null;
				// The umask applies, so the temporary file may get fewer permissions than asked, never more.
				attributes = new FileAttribute<?>[] {
					PosixFilePermissions.asFileAttribute(exists ? permissions : NEW_FILE_PERMISSIONS)
				};
			} else {
				permissions = null;
				attributes = new FileAttribute<?>[0];
			}
			final String[] nameParts = splitOnce(target.getFileName().toString(), '.');
			final String prefix = nameParts[0] + ".new.";
			final String suffix = (nameParts.length == 1) ? ".tmp" : ".tmp." + nameParts[1];
			// toAbsolutePath: a relative path may have no parent, and createTempFile(null, ...) uses /tmp
			tmp = Files.createTempFile(target.toAbsolutePath().getParent(), prefix, suffix, attributes);
		} catch (IOException e) {
			throw new WritingException(writeFailed, e);
		}
		try {
			if (permissions != null) {
				// Give back the permissions that the umask removed (only toward the original ones).
				Files.setPosixFilePermissions(tmp, permissions);
			}
			try (OutputStream output = Files.newOutputStream(tmp, WRITE, TRUNCATE_EXISTING)) {
				content.accept(output);
			}
			// Flush the content to the disk before the rename: otherwise, after a power loss, some file systems
			// can show the renamed file empty. Reopened because `content` may close the stream.
			try (FileChannel channel = FileChannel.open(tmp, WRITE)) {
				channel.force(true);
			}
		} catch (IOException e) {
			deleteAfterFailure(tmp, e);
			throw new WritingException(writeFailed, e);
		} catch (RuntimeException | Error e) {
			deleteAfterFailure(tmp, e);
			throw e;
		}
		try {
			retryIfAccessDenied("move", () -> Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE));
		} catch (AtomicMoveNotSupportedException e) {
			// can fail in some conditions (OS and filesystem-dependent)
			deleteAfterFailure(tmp, e);
			String msg = String.format(
					"Failed to atomically move the config from '%s' to '%s': WritingMode.REPLACE_ATOMIC is not supported for this path, use WritingMode.REPLACE instead.",
					tmp, target);
			throw new WritingException(msg, e);
		} catch (IOException e) {
			deleteAfterFailure(tmp, e);
			String msg = String.format("Failed to atomically write (%s) the config to: %s", WritingMode.REPLACE_ATOMIC, file);
			throw new WritingException(msg, e);
		} catch (RuntimeException | Error e) {
			deleteAfterFailure(tmp, e);
			throw e;
		}
		forceDirectory(tmp.getParent());
	}

	/**
	 * Flushes a directory to the disk, so that a rename in it survives a power loss. Best effort: some platforms,
	 * like Windows, cannot open a directory, and the rename has already happened anyway.
	 *
	 * @param dir the directory
	 */
	private static void forceDirectory(Path dir) {
		try (FileChannel channel = FileChannel.open(dir, StandardOpenOption.READ)) {
			channel.force(true);
		} catch (IOException e) {
			// not supported here; the new content is already in place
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
