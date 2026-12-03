package re.neotamia.nightconfig.core.file;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.CommentLayout;
import re.neotamia.nightconfig.core.CommentPosition;
import re.neotamia.nightconfig.core.CommentTarget;
import re.neotamia.nightconfig.core.ListComments;
import re.neotamia.nightconfig.core.UnmodifiableListComments;

import java.util.SortedSet;

/**
 * Comment layout of an autosaving configuration: every write saves the configuration, like the
 * writes made through the configuration itself.
 *
 * @author NeoTamia
 */
final class AutosaveCommentLayout implements CommentLayout {
	private final CommentLayout layout;
	private final Runnable autoSaveListener;

	AutosaveCommentLayout(CommentLayout layout, Runnable autoSaveListener) {
		this.layout = layout;
		this.autoSaveListener = autoSaveListener;
	}

	@Override
	public @Nullable String getComment(@NotNull String key, @NotNull CommentTarget node,
									   @NotNull CommentPosition position) {
		return layout.getComment(key, node, position);
	}

	@Override
	public @Nullable ListComments getListComments(@NotNull String key) {
		ListComments comments = layout.getListComments(key);
		return comments == null ? null : new AutosaveListComments(comments);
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

	@Override
	public @Nullable String setComment(@NotNull String key, @NotNull CommentTarget node,
									   @NotNull CommentPosition position,
									   @Nullable String comment) {
		String previous = layout.setComment(key, node, position, comment);
		autoSaveListener.run();
		return previous;
	}

	@Override
	public @NotNull ListComments getOrCreateListComments(@NotNull String key) {
		return new AutosaveListComments(layout.getOrCreateListComments(key));
	}

	@Override
	public @Nullable ListComments removeListComments(@NotNull String key) {
		ListComments removed = layout.removeListComments(key);
		if (removed != null) {
			autoSaveListener.run();
		}
		return removed;
	}

	@Override
	public void setBlankLinesBefore(@NotNull String key, int count) {
		layout.setBlankLinesBefore(key, count);
		autoSaveListener.run();
	}

	@Override
	public @Nullable String setFooterComment(@Nullable String comment) {
		String previous = layout.setFooterComment(comment);
		autoSaveListener.run();
		return previous;
	}

	@Override
	public void setBlankLinesBeforeFooter(int count) {
		layout.setBlankLinesBeforeFooter(count);
		autoSaveListener.run();
	}

	@Override
	public void removeEntry(@NotNull String key) {
		layout.removeEntry(key);
		autoSaveListener.run();
	}

	@Override
	public void clearEntries() {
		layout.clearEntries();
		autoSaveListener.run();
	}

	@Override
	public void clear() {
		layout.clear();
		autoSaveListener.run();
	}

	/**
	 * Comments of the items of one list that save the configuration on every write.
	 */
	private final class AutosaveListComments implements ListComments {
		private final ListComments comments;

		private AutosaveListComments(ListComments comments) {
			this.comments = comments;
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
		public @Nullable UnmodifiableListComments.ListFingerprint getFingerprint() {
			return comments.getFingerprint();
		}

		@Override
		public boolean isEmpty() {
			return comments.isEmpty();
		}

		@Override
		public @Nullable String setAbove(int index, @Nullable String comment) {
			String previous = comments.setAbove(index, comment);
			autoSaveListener.run();
			return previous;
		}

		@Override
		public @Nullable String setInline(int index, @Nullable String comment) {
			String previous = comments.setInline(index, comment);
			autoSaveListener.run();
			return previous;
		}

		@Override
		public void setFingerprint(@Nullable UnmodifiableListComments.ListFingerprint fingerprint) {
			comments.setFingerprint(fingerprint);
			autoSaveListener.run();
		}

		@Override
		public void clear() {
			comments.clear();
			autoSaveListener.run();
		}
	}
}
