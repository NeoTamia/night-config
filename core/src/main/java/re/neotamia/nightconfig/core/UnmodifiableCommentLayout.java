package re.neotamia.nightconfig.core;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Read-only comment layout of a configuration section.
 * <p>
 * A layout stores the comments that the {@code commentMap} of the configuration does not: the six
 * positions of an entry, its blank lines, the comments of its list items, and the footer of the
 * section. The comment before the key stays in {@code getComment}, and the header stays in
 * {@code getHeaderComment}.
 * <p>
 * Keys are the keys of the direct entries of the section. Use {@link ConfigComments} to reach an
 * entry by path.
 *
 * @author NeoTamia
 */
public interface UnmodifiableCommentLayout {
	/**
	 * Gets the comment of the entry at the given node and position.
	 *
	 * @param key      the key of the direct entry
	 * @param node     the node of the entry the comment is attached to
	 * @param position the place of the comment relative to that node
	 * @return the comment, or {@code null} if there is none
	 * @throws IllegalArgumentException if the node is {@link CommentTarget#KEY KEY} and the
	 *                                  position is {@link CommentPosition#BEFORE BEFORE}, which
	 *                                  stays the comment of {@code getComment}
	 */
	@Nullable String getComment(@NotNull String key, @NotNull CommentTarget node,
								@NotNull CommentPosition position);

	/**
	 * Gets the comments of the items of the list stored at the given direct entry key, without
	 * creating anything.
	 *
	 * @param key the key of the direct entry
	 * @return the comments, or {@code null} if none is stored
	 * @see CommentLayout#getOrCreateListComments(String)
	 */
	@Nullable UnmodifiableListComments getListComments(@NotNull String key);

	/**
	 * Gets the number of blank lines before the given direct entry, its comment included.
	 *
	 * @param key the key of the direct entry
	 * @return the number of blank lines, 0 if none
	 */
	int getBlankLinesBefore(@NotNull String key);

	/**
	 * Gets the comments after the last entry of this section. For the root, they are the end of
	 * the file.
	 *
	 * @return the comment, possibly on several lines, or {@code null} if there is none
	 */
	@Nullable String getFooterComment();

	/**
	 * Gets the number of blank lines before the footer of this section.
	 *
	 * @return the number of blank lines, 0 if none
	 */
	int getBlankLinesBeforeFooter();

	/**
	 * Checks if nothing is stored.
	 *
	 * @return {@code true} if the layout stores no comment and no blank line, {@code false}
	 * otherwise
	 */
	boolean isEmpty();

	/**
	 * Wraps a layout in a read-only view that reflects the writes made on it.
	 *
	 * @param layout the layout to wrap, possibly null
	 * @return the read-only view, or {@code null} if the layout is null
	 */
	static @Nullable UnmodifiableCommentLayout view(@Nullable CommentLayout layout) {
		return UnmodifiableCommentLayoutView.of(layout);
	}
}
