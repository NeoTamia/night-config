package re.neotamia.nightconfig.core;

/**
 * Node of an entry a comment is attached to.
 * <p>
 * The comment before the key, {@code (KEY, BEFORE)}, is not part of a {@link CommentLayout}: it is
 * the comment of {@code getComment} and {@code setComment} of the configuration.
 *
 * @author NeoTamia
 */
public enum CommentTarget {
	/**
	 * The key of the entry.
	 */
	KEY,
	/**
	 * The value of the entry.
	 */
	VALUE
}
