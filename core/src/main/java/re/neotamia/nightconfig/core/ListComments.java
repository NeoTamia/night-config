package re.neotamia.nightconfig.core;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Modifiable comments of the items of one list, by index.
 * <p>
 * A {@code null} or empty comment removes the stored one and returns the previous value.
 *
 * @author NeoTamia
 */
public interface ListComments extends UnmodifiableListComments {
	/**
	 * Sets the block comment above the item at the given index.
	 *
	 * @param index   the index of the item, from 0
	 * @param comment the new comment, possibly on several lines, {@code null} or empty to remove
	 *                it
	 * @return the previous comment, or {@code null} if there was none
	 */
	@Nullable String setAbove(int index, @Nullable String comment);

	/**
	 * Sets the comment on the same line as the item at the given index, after it.
	 *
	 * @param index   the index of the item, from 0
	 * @param comment the new comment, a single line, {@code null} or empty to remove it
	 * @return the previous comment, or {@code null} if there was none
	 * @throws IllegalArgumentException if the comment contains a line break
	 */
	@Nullable String setInline(int index, @Nullable String comment);

	/**
	 * Sets the fingerprint of the list these comments belong to.
	 *
	 * @param fingerprint the fingerprint, or {@code null} to forget it
	 */
	void setFingerprint(@Nullable ListFingerprint fingerprint);

	/**
	 * Removes every comment and the fingerprint.
	 */
	void clear();
}
