package re.neotamia.nightconfig.core;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Default comment layout, backed by maps: {@link ConcurrentHashMap}s when the configuration is
 * concurrent, {@link HashMap}s otherwise.
 * <p>
 * A configuration implementation that is not backed by an {@link AbstractCommentedConfig} stores
 * one of these per section. Getting one is cheap: a section without any comment only holds empty
 * maps.
 *
 * @author NeoTamia
 */
public final class SimpleCommentLayout implements CommentLayout {
	private final Map<String, String> inlineKeys;
	private final Map<String, String> afterKeys;
	private final Map<String, String> beforeValues;
	private final Map<String, String> inlineValues;
	private final Map<String, String> afterValues;
	private final Map<String, ListComments> listComments;
	private final Map<String, Integer> blankLinesBefore;
	private final boolean concurrent;
	private volatile @Nullable String footerComment;
	private volatile int blankLinesBeforeFooter;

	/**
	 * Creates an empty layout.
	 *
	 * @param concurrent {@code true} to back the layout with {@link ConcurrentHashMap}s, for a
	 *                   configuration that is accessed from several threads
	 */
	public SimpleCommentLayout(boolean concurrent) {
		this.concurrent = concurrent;
		this.inlineKeys = newMap(concurrent);
		this.afterKeys = newMap(concurrent);
		this.beforeValues = newMap(concurrent);
		this.inlineValues = newMap(concurrent);
		this.afterValues = newMap(concurrent);
		this.listComments = newMap(concurrent);
		this.blankLinesBefore = newMap(concurrent);
	}

	private static <V> Map<String, V> newMap(boolean concurrent) {
		return concurrent ? new ConcurrentHashMap<>() : new HashMap<>();
	}

	/**
	 * Returns a copy of the layout of the given configuration, possibly null.
	 * <p>
	 * The layout is read through {@link UnmodifiableCommentLayout}, entry by entry from the keys of
	 * the configuration: a synchronized delegate, a read-only view, the layout of an autosaving
	 * configuration and any other implementation are copied like a {@code SimpleCommentLayout}.
	 *
	 * @param source     the configuration to read, possibly null
	 * @param concurrent {@code true} to back the copy with {@link ConcurrentHashMap}s
	 * @return the copy, or {@code null} if the configuration has no layout
	 */
	public static @Nullable CommentLayout copyOf(@Nullable UnmodifiableCommentedConfig source,
												 boolean concurrent) {
		UnmodifiableCommentLayout layout = (source == null) ? null : source.getCommentLayout();
		if (layout == null) {
			return null;
		}
		List<String> keys = new ArrayList<>();
		for (UnmodifiableCommentedConfig.Entry entry : source.entrySet()) {
			keys.add(entry.getKey());
		}
		return copyOf(layout, keys, concurrent);
	}

	/**
	 * Returns a copy of the given layout, for the given keys, possibly null.
	 * <p>
	 * The keys are supplied by the caller for the cases where the configuration cannot be read
	 * entry by entry: a {@code StampedConfig} takes its lock in {@code entrySet()}, and taking it
	 * twice on the same thread waits forever.
	 *
	 * @param layout     the layout to read, possibly null
	 * @param keys       the keys of the direct entries to copy
	 * @param concurrent {@code true} to back the copy with {@link ConcurrentHashMap}s
	 * @return the copy, or {@code null} if the given layout is null
	 */
	public static @Nullable CommentLayout copyOf(@Nullable UnmodifiableCommentLayout layout,
												 @NotNull Collection<String> keys,
												 boolean concurrent) {
		if (layout == null) {
			return null;
		}
		SimpleCommentLayout copy = new SimpleCommentLayout(concurrent);
		for (String key : keys) {
			copy.copyEntry(key, layout);
		}
		copy.footerComment = layout.getFooterComment();
		copy.blankLinesBeforeFooter = layout.getBlankLinesBeforeFooter();
		return copy;
	}

	/** Copies the five positions of one entry, its blank lines and its list comments. */
	private void copyEntry(@NotNull String key, @NotNull UnmodifiableCommentLayout layout) {
		put(inlineKeys, key, layout.getComment(key, CommentTarget.KEY, CommentPosition.INLINE));
		put(afterKeys, key, layout.getComment(key, CommentTarget.KEY, CommentPosition.AFTER));
		put(beforeValues, key, layout.getComment(key, CommentTarget.VALUE, CommentPosition.BEFORE));
		put(inlineValues, key, layout.getComment(key, CommentTarget.VALUE, CommentPosition.INLINE));
		put(afterValues, key, layout.getComment(key, CommentTarget.VALUE, CommentPosition.AFTER));
		int blankLines = layout.getBlankLinesBefore(key);
		if (blankLines > 0) {
			blankLinesBefore.put(key, blankLines);
		}
		UnmodifiableListComments comments = layout.getListComments(key);
		if (comments != null && !comments.isEmpty()) {
			SimpleListComments copy = new SimpleListComments(concurrent);
			copy.copyFrom(comments);
			listComments.put(key, copy);
		}
	}

	private static void put(@NotNull Map<String, String> map, @NotNull String key,
							@Nullable String comment) {
		if (comment != null && !comment.isEmpty()) {
			map.put(key, comment);
		}
	}

	@Override
	public @Nullable String getComment(@NotNull String key, @NotNull CommentTarget node,
									   @NotNull CommentPosition position) {
		return mapFor(node, position).get(key);
	}

	@Override
	public @Nullable String setComment(@NotNull String key, @NotNull CommentTarget node,
									   @NotNull CommentPosition position,
									   @Nullable String comment) {
		Map<String, String> map = mapFor(node, position);
		String newComment = singleLine(position, comment);
		if (newComment == null) {
			return map.remove(key);
		}
		return map.put(key, newComment);
	}

	@Override
	public @Nullable ListComments getListComments(@NotNull String key) {
		return listComments.get(key);
	}

	@Override
	public @NotNull ListComments getOrCreateListComments(@NotNull String key) {
		return listComments.computeIfAbsent(key, k -> new SimpleListComments(concurrent));
	}

	@Override
	public @Nullable ListComments removeListComments(@NotNull String key) {
		return listComments.remove(key);
	}

	@Override
	public int getBlankLinesBefore(@NotNull String key) {
		return blankLinesBefore.getOrDefault(key, 0);
	}

	@Override
	public void setBlankLinesBefore(@NotNull String key, int count) {
		checkCount(count);
		if (count == 0) {
			blankLinesBefore.remove(key);
		} else {
			blankLinesBefore.put(key, count);
		}
	}

	@Override
	public @Nullable String getFooterComment() {
		return footerComment;
	}

	@Override
	public @Nullable String setFooterComment(@Nullable String comment) {
		String old = footerComment;
		footerComment = (comment == null || comment.isEmpty()) ? null : comment;
		return old;
	}

	@Override
	public int getBlankLinesBeforeFooter() {
		return blankLinesBeforeFooter;
	}

	@Override
	public void setBlankLinesBeforeFooter(int count) {
		checkCount(count);
		blankLinesBeforeFooter = count;
	}

	@Override
	public void removeEntry(@NotNull String key) {
		inlineKeys.remove(key);
		afterKeys.remove(key);
		beforeValues.remove(key);
		inlineValues.remove(key);
		afterValues.remove(key);
		listComments.remove(key);
		blankLinesBefore.remove(key);
	}

	@Override
	public void clearEntries() {
		inlineKeys.clear();
		afterKeys.clear();
		beforeValues.clear();
		inlineValues.clear();
		afterValues.clear();
		listComments.clear();
		blankLinesBefore.clear();
	}

	@Override
	public void clear() {
		clearEntries();
		footerComment = null;
		blankLinesBeforeFooter = 0;
	}

	@Override
	public boolean isEmpty() {
		return inlineKeys.isEmpty()
				&& afterKeys.isEmpty()
				&& beforeValues.isEmpty()
				&& inlineValues.isEmpty()
				&& afterValues.isEmpty()
				&& listComments.isEmpty()
				&& blankLinesBefore.isEmpty()
				&& footerComment == null
				&& blankLinesBeforeFooter == 0;
	}

	private Map<String, String> mapFor(CommentTarget node, CommentPosition position) {
		switch (position) {
			case INLINE:
				return (node == CommentTarget.KEY) ? inlineKeys : inlineValues;
			case AFTER:
				return (node == CommentTarget.KEY) ? afterKeys : afterValues;
			case BEFORE:
				if (node == CommentTarget.KEY) {
					throw new IllegalArgumentException("The comment before a key is the comment of "
							+ "the entry: use getComment/setComment of the configuration, not the "
							+ "comment layout.");
				}
				return beforeValues;
			default:
				throw new IllegalArgumentException("Unknown comment position: " + position);
		}
	}

	/**
	 * Validates a comment and turns an empty one into a removal.
	 */
	private static @Nullable String singleLine(CommentPosition position, @Nullable String comment) {
		if (comment == null || comment.isEmpty()) {
			return null;
		}
		if (position == CommentPosition.INLINE && containsLineBreak(comment)) {
			throw new IllegalArgumentException("A comment on the same line cannot contain a line "
					+ "break: " + comment);
		}
		return comment;
	}

	private static boolean containsLineBreak(String comment) {
		return comment.indexOf('\n') >= 0 || comment.indexOf('\r') >= 0;
	}

	private static void checkCount(int count) {
		if (count < 0) {
			throw new IllegalArgumentException("The number of blank lines cannot be negative: "
					+ count);
		}
	}

	/**
	 * Default per-item comments, backed by two maps from index to text.
	 */
	private static final class SimpleListComments implements ListComments {
		private final Map<Integer, String> above;
		private final Map<Integer, String> inline;
		private volatile @Nullable ListFingerprint fingerprint;

		SimpleListComments(boolean concurrent) {
			this.above = concurrent ? new ConcurrentHashMap<>() : new HashMap<>();
			this.inline = concurrent ? new ConcurrentHashMap<>() : new HashMap<>();
		}

		@Override
		public @NotNull SortedSet<Integer> indices() {
			SortedSet<Integer> indices = new TreeSet<>(above.keySet());
			indices.addAll(inline.keySet());
			return indices;
		}

		@Override
		public @Nullable String getAbove(int index) {
			return above.get(index);
		}

		@Override
		public @Nullable String getInline(int index) {
			return inline.get(index);
		}

		@Override
		public @Nullable String setAbove(int index, @Nullable String comment) {
			checkIndex(index);
			if (comment == null || comment.isEmpty()) {
				return above.remove(index);
			}
			return above.put(index, comment);
		}

		@Override
		public @Nullable String setInline(int index, @Nullable String comment) {
			checkIndex(index);
			if (comment == null || comment.isEmpty()) {
				return inline.remove(index);
			}
			if (containsLineBreak(comment)) {
				throw new IllegalArgumentException("A comment on the same line cannot contain a "
						+ "line break: " + comment);
			}
			return inline.put(index, comment);
		}

		@Override
		public @Nullable ListFingerprint getFingerprint() {
			return fingerprint;
		}

		@Override
		public void setFingerprint(@Nullable ListFingerprint fingerprint) {
			this.fingerprint = fingerprint;
		}

		@Override
		public boolean isEmpty() {
			return above.isEmpty() && inline.isEmpty();
		}

		void copyFrom(@NotNull SimpleListComments other) {
			above.clear();
			above.putAll(other.above);
			inline.clear();
			inline.putAll(other.inline);
			fingerprint = other.fingerprint;
		}

		void copyFrom(@NotNull UnmodifiableListComments other) {
			above.clear();
			inline.clear();
			for (int index : other.indices()) {
				String aboveComment = other.getAbove(index);
				if (aboveComment != null && !aboveComment.isEmpty()) {
					above.put(index, aboveComment);
				}
				String inlineComment = other.getInline(index);
				if (inlineComment != null && !inlineComment.isEmpty()) {
					inline.put(index, inlineComment);
				}
			}
			fingerprint = other.getFingerprint();
		}

		@Override
		public void clear() {
			above.clear();
			inline.clear();
			fingerprint = null;
		}

		private static void checkIndex(int index) {
			if (index < 0) {
				throw new IllegalArgumentException("The index of a list item cannot be negative: "
						+ index);
			}
		}
	}
}
