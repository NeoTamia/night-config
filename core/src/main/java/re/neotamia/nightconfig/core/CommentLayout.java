package re.neotamia.nightconfig.core;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Modifiable comment layout of a configuration section.
 * <p>
 * A {@code null} or empty comment removes the stored one and returns the previous value.
 *
 * @author NeoTamia
 */
public interface CommentLayout extends UnmodifiableCommentLayout {
	/**
	 * Sets the comment of the entry at the given node and position.
	 *
	 * @param key      the key of the direct entry
	 * @param node     the node of the entry the comment is attached to
	 * @param position the place of the comment relative to that node
	 * @param comment  the new comment, {@code null} or empty to remove it
	 * @return the previous comment, or {@code null} if there was none
	 * @throws IllegalArgumentException if the node is {@link CommentTarget#KEY KEY} and the
	 *                                  position is {@link CommentPosition#BEFORE BEFORE}, which
	 *                                  stays the comment of {@code setComment}; or if the position
	 *                                  is {@link CommentPosition#INLINE INLINE} and the comment
	 *                                  contains a line break
	 */
	@Nullable String setComment(@NotNull String key, @NotNull CommentTarget node,
								@NotNull CommentPosition position, @Nullable String comment);

	/**
	 * Gets the comments of the items of the list at the given direct entry key, created on the
	 * first access. Use {@link #getListComments(String)} to read without creating anything.
	 *
	 * @param key the key of the direct entry
	 * @return the comments, never {@code null}
	 */
	@NotNull ListComments getOrCreateListComments(@NotNull String key);

	/**
	 * Gets the comments of the items of the list at the given direct entry key, created on the
	 * first access.
	 *
	 * @param key the key of the direct entry
	 * @return the comments, never {@code null}
	 */
	@Override
	@Nullable ListComments getListComments(@NotNull String key);

	/**
	 * Removes the comments of the items of the list stored at the given direct entry key.
	 *
	 * @param key the key of the direct entry
	 * @return the removed comments, or {@code null} if there was none
	 */
	@Nullable ListComments removeListComments(@NotNull String key);

	/**
	 * Sets the number of blank lines before the given direct entry, its comment included.
	 *
	 * @param key   the key of the direct entry
	 * @param count the number of blank lines, 0 to remove them
	 * @throws IllegalArgumentException if the count is negative
	 */
	void setBlankLinesBefore(@NotNull String key, int count);

	/**
	 * Sets the comments after the last entry of this section. For the root, they are the end of
	 * the file.
	 *
	 * @param comment the new comment, possibly on several lines, {@code null} or empty to remove
	 *                it
	 * @return the previous comment, or {@code null} if there was none
	 */
	@Nullable String setFooterComment(@Nullable String comment);

	/**
	 * Sets the number of blank lines before the footer of this section.
	 *
	 * @param count the number of blank lines, 0 to remove them
	 * @throws IllegalArgumentException if the count is negative
	 */
	void setBlankLinesBeforeFooter(int count);

	/**
	 * Removes everything stored for the given direct entry: its comments, its list items' comments
	 * and its blank lines.
	 *
	 * @param key the key of the direct entry
	 */
	void removeEntry(@NotNull String key);

	/**
	 * Removes everything stored for the entries: their positions, their list comments and their
	 * blank lines. The footer of the section and the blank lines before it are kept.
	 */
	void clearEntries();

	/**
	 * Removes everything stored: all the entries, the footer and the blank lines.
	 */
	void clear();
}
