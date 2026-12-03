package re.neotamia.nightconfig.core;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.SortedSet;

/**
 * Read-only view of a comment layout, returned by the unmodifiable views of the configurations.
 * <p>
 * The view reflects the writes made on the layout it wraps, through any other view of the same
 * configuration.
 *
 * @author NeoTamia
 */
public final class UnmodifiableCommentLayoutView implements UnmodifiableCommentLayout {
	private final CommentLayout layout;

	private UnmodifiableCommentLayoutView(CommentLayout layout) {
		this.layout = layout;
	}

	/**
	 * Wraps the given layout in a read-only view.
	 *
	 * @param layout the layout to wrap, possibly null
	 * @return the read-only view, or {@code null} if the layout is null
	 * @see UnmodifiableCommentLayout#view(CommentLayout)
	 */
	public static @Nullable UnmodifiableCommentLayout of(@Nullable CommentLayout layout) {
		return (layout == null) ? null : new UnmodifiableCommentLayoutView(layout);
	}

	@Override
	public @Nullable String getComment(@NotNull String key, @NotNull CommentTarget node,
									   @NotNull CommentPosition position) {
		return layout.getComment(key, node, position);
	}

	@Override
	public @Nullable UnmodifiableListComments getListComments(@NotNull String key) {
		return ReadOnlyListComments.of(layout.getListComments(key));
	}

	@Override
	public int getBlankLinesBefore(@NotNull String key) {
		return layout.getBlankLinesBefore(key);
	}

	@Override
	public @Nullable String getFooterComment() {
		return layout.getFooterComment();
	}

	@Override
	public int getBlankLinesBeforeFooter() {
		return layout.getBlankLinesBeforeFooter();
	}

	@Override
	public boolean isEmpty() {
		return layout.isEmpty();
	}

	/**
	 * Read-only view of the comments of the items of one list.
	 */
	private record ReadOnlyListComments(ListComments comments) implements UnmodifiableListComments {
		static @Nullable ReadOnlyListComments of(@Nullable ListComments comments) {
			return (comments == null) ? null : new ReadOnlyListComments(comments);
		}

		@Override
		public @Nullable String getAbove(int index) {
			return comments.getAbove(index);
		}

		@Override
		public @Nullable String getInline(int index) {
			return comments.getInline(index);
		}

		@Override
		public @NotNull SortedSet<Integer> indices() {
			return comments.indices();
		}

		@Override
		public @Nullable ListFingerprint getFingerprint() {
			return comments.getFingerprint();
		}

		@Override
		public boolean isEmpty() {
			return comments.isEmpty();
		}
	}
}
