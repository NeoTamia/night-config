package re.neotamia.nightconfig.core.io;

/**
 * How to write a config to a file.
 * 
 * @author TheElectronWill
 */
public enum WritingMode {
	/**
	 * Replaces the existing file.
	 * If the file does not exist, create it.
	 */
	REPLACE,

	/**
	 * Writes to a temporary file and, when finished, atomically replaces the existing file by the temporary one.
	 * This mode ensures that the existing file is not partially erased, which would corrupt it.
	 * <p>
	 * If the file does not exist, create it.
	 * <p>
	 * Details:
	 * <ul>
	 * <li>Symbolic links are followed (relative links are resolved against the directory of the link): the file
	 * at the end of the chain is replaced, next to which the temporary file is created, and the links are kept.
	 * A dangling link creates its target. A cycle of links fails.</li>
	 * <li>Each write uses its own temporary file, named after the file with a random part (for instance
	 * {@code config.new.k3x9qa.tmp.toml}), so concurrent writes to the same file do not clobber each other:
	 * the file holds the content of one of them, the last one to finish.</li>
	 * <li>On a file system with POSIX permissions, the temporary file is created with the permissions of the
	 * existing file: the new file keeps them, and the new content is never more readable than the old one, not
	 * even during the write. A new file gets the same permissions as with {@link #REPLACE}. On other file systems,
	 * the temporary file gets the default permissions of the directory. Giving back the permission bits that the
	 * umask removed, and the group of the existing file, is best effort: some file systems (vfat, CIFS, NFS...)
	 * refuse it, and only a group the user belongs to can be given; the file then stays less readable than the
	 * old one, or gets the default group.</li>
	 * <li>An existing file that is not writable is refused, like {@link #REPLACE} does: the write fails with a
	 * {@link WritingException} caused by an {@link java.nio.file.AccessDeniedException}. Unlike {@link #REPLACE},
	 * a writable file in a read-only directory cannot be replaced either, since the temporary file cannot be
	 * created.</li>
	 * <li>The content of the temporary file is forced to the disk before the move, so that a power loss cannot leave
	 * an empty file. This costs a few milliseconds per write on an SSD (about 6 ms on ext4 and NVMe, against
	 * 0.1 ms without it), which adds up with a synchronous {@code autosave()} that saves on every change. Set the
	 * system property {@code nightconfig.atomicWriteSync=false} to skip it: the write stays atomic for the other
	 * processes, but a power loss may then leave an empty or old file.</li>
	 * <li>If the write or the move fails, the temporary file is deleted and the existing file is left untouched.
	 * If the file system cannot move the file atomically, the write fails: use {@link #REPLACE} instead.</li>
	 * <li>The new file is a new inode, so only the permission bits (and the group, see above) of the old file are
	 * kept. It belongs to the user who writes it (not necessarily the owner of the old file). ACLs and extended
	 * attributes are not kept: an ACL mask becomes the group permission bits. The setuid, setgid and sticky bits
	 * are dropped. Other hard links to the old file keep the old content.</li>
	 * </ul>
	 */
	REPLACE_ATOMIC,

	/**
	 * Appends the config to the end of the file, if it exists.
	 * If the file does not exist, create it.
	 */
	APPEND
}
