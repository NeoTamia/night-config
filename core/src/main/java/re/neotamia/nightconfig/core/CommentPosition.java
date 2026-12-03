package re.neotamia.nightconfig.core;

/**
 * Place of a comment relative to the node it is attached to.
 * <p>
 * Crossed with {@link CommentTarget}, it gives the six comment positions stored in a
 * {@link CommentLayout}.
 *
 * @author NeoTamia
 */
public enum CommentPosition {
	/**
	 * Lines of comment above the node.
	 */
	BEFORE,
	/**
	 * Comment on the same line as the node, after it. A single line.
	 */
	INLINE,
	/**
	 * Lines of comment after the node.
	 */
	AFTER
}
