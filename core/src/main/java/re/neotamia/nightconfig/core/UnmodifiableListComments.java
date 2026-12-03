package re.neotamia.nightconfig.core;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.SortedSet;

/**
 * Comments of the items of one list, by index.
 * <p>
 * Only YAML keeps them per item. In TOML, and in YAML once the list has changed since it was read,
 * the comments of the items are folded into the comments before the value of the entry.
 *
 * @author NeoTamia
 */
public interface UnmodifiableListComments {
	/**
	 * Gets the block comment above the item at the given index.
	 *
	 * @param index the index of the item, from 0
	 * @return the comment, possibly on several lines, or {@code null} if there is none
	 */
	@Nullable String getAbove(int index);

	/**
	 * Gets the comment on the same line as the item at the given index, after it.
	 *
	 * @param index the index of the item, from 0
	 * @return the comment, a single line, or {@code null} if there is none
	 */
	@Nullable String getInline(int index);

	/**
	 * Gets the indices that have a comment, in ascending order.
	 * <p>
	 * An index can be beyond the size of the fingerprint: the text is never dropped, only the
	 * writing is bounded by the fingerprint.
	 *
	 * @return the indices with at least one comment, possibly empty
	 */
	@NotNull SortedSet<Integer> indices();

	/**
	 * Gets the fingerprint of the list these comments were read from.
	 *
	 * @return the fingerprint, or {@code null} if none was recorded
	 */
	@Nullable ListFingerprint getFingerprint();

	/**
	 * Checks if no comment is stored.
	 *
	 * @return {@code true} if no comment is stored, {@code false} otherwise
	 */
	boolean isEmpty();

	/**
	 * The size of a list and the hash of each of its items, taken when its comments were read.
	 * <p>
	 * The fingerprint is recorded by the reader, copied as it is, and never recomputed by the
	 * library. The comments of the items are only written back per item while the list still
	 * matches it. Two items with the same hash count as unchanged: a collision of hash codes reads
	 * as an identical item.
	 *
	 * @param size       the size of the list, at least 0
	 * @param itemHashes the hash of each item of the list, in order, one per item
	 */
	record ListFingerprint(int size, @NotNull List<Integer> itemHashes) {
		public ListFingerprint {
			itemHashes = List.copyOf(itemHashes);
			if (size < 0) {
				throw new IllegalArgumentException("The size of a list cannot be negative: "
						+ size);
			}
			if (size != itemHashes.size()) {
				throw new IllegalArgumentException("The fingerprint of a list of " + size
						+ " items needs " + size + " hashes, got " + itemHashes.size());
			}
		}

		/**
		 * Records the current state of the given list.
		 *
		 * @param list the list to fingerprint
		 * @return the fingerprint of the list
		 */
		public static @NotNull ListFingerprint of(@NotNull List<?> list) {
			List<Integer> itemHashes = new ArrayList<>(list.size());
			for (Object item : list) {
				itemHashes.add(Objects.hashCode(item));
			}
			return new ListFingerprint(list.size(), itemHashes);
		}

		/**
		 * Checks if the given list has the same size and the same item hashes.
		 *
		 * @param list the list to compare with
		 * @return {@code true} if the list matches this fingerprint, {@code false} otherwise
		 */
		public boolean matches(@NotNull List<?> list) {
			if (list.size() != size) {
				return false;
			}
			for (int i = 0; i < size; i++) {
				if (!itemHashes.get(i).equals(Objects.hashCode(list.get(i)))) {
					return false;
				}
			}
			return true;
		}
	}
}
