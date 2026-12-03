package re.neotamia.nightconfig.core;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.List;

import static re.neotamia.nightconfig.core.utils.StringUtils.split;

/**
 * Operations on the comments of a configuration, for an integrator that rebuilds a tree.
 * <p>
 * The comments before the keys and the header stay in the configuration, the other kinds live in
 * the comment layout of each section. These operations cover both, and never create an entry nor
 * replace a value.
 *
 * @author NeoTamia
 */
public final class ConfigComments {
	private ConfigComments() {
	}

	/**
	 * Copies every kind of comment of {@code source} into {@code target}, recursively, for the
	 * entries present in both: the header, the comments before the keys, the positions of the
	 * layout, the blank lines, the footers, and the comments of the list items with their
	 * fingerprint.
	 * <p>
	 * No entry is created and no value is replaced. If one of the two sides has no comment layout,
	 * only the comments before the keys and the header are copied.
	 *
	 * @param source the configuration to read the comments from
	 * @param target the configuration to write the comments to
	 */
	public static void copyAll(@NotNull UnmodifiableCommentedConfig source,
							   @NotNull CommentedConfig target) {
		String header = source.getHeaderComment();
		if (header != null) {
			target.setHeaderComment(header);
		}
		copySection(source, target);
	}

	/**
	 * Moves every kind of comment of the entry at {@code from} to the entry at {@code to}: the
	 * comment before the key, the positions of the layout, the blank lines and the comments of the
	 * list items. Both entries must exist in the configuration.
	 *
	 * @param config the configuration that holds both entries
	 * @param from   the path of the entry to read the comments from
	 * @param to     the path of the entry to write the comments to
	 */
	public static void move(@NotNull CommentedConfig config, @NotNull List<String> from,
							@NotNull List<String> to) {
		checkNotEmpty(from);
		checkNotEmpty(to);
		if (from.equals(to)) {
			return;
		}
		String comment = config.getComment(from);
		config.removeComment(from);
		if (comment != null) {
			config.setComment(to, comment);
		}

		String fromKey = from.get(from.size() - 1);
		String toKey = to.get(to.size() - 1);
		Object sourceParent = section(config, from);
		Object targetParent = section(config, to);
		if (!(sourceParent instanceof CommentedConfig) || !(targetParent instanceof CommentedConfig)) {
			return;
		}
		CommentLayout sourceLayout = ((CommentedConfig) sourceParent).getCommentLayout();
		CommentLayout targetLayout = ((CommentedConfig) targetParent).getCommentLayout();
		if (sourceLayout == null || targetLayout == null) {
			return;
		}

		for (CommentTarget node : CommentTarget.values()) {
			for (CommentPosition position : CommentPosition.values()) {
				if (isBeforeKey(node, position)) {
					continue;
				}
				targetLayout.setComment(toKey, node, position,
						sourceLayout.getComment(fromKey, node, position));
			}
		}
		targetLayout.setBlankLinesBefore(toKey, sourceLayout.getBlankLinesBefore(fromKey));
		UnmodifiableListComments listComments = sourceLayout.getListComments(fromKey);
		if (listComments != null) {
			copyListComments(listComments, targetLayout.getOrCreateListComments(toKey));
		}
		sourceLayout.removeEntry(fromKey);
	}

	/**
	 * Gets the comment of the entry at the given path, at the given node and position.
	 * <p>
	 * The comment before a key, {@code (KEY, BEFORE)}, is the comment of the configuration: it is
	 * read with {@code getComment}.
	 *
	 * @param config   the configuration to read from
	 * @param path     the path of the entry, each element of the list is a different part
	 * @param node     the node of the entry the comment is attached to
	 * @param position the place of the comment relative to that node
	 * @return the comment, or {@code null} if there is none
	 */
	public static @Nullable String getComment(@NotNull UnmodifiableCommentedConfig config,
											  @NotNull List<String> path, @NotNull CommentTarget node,
											  @NotNull CommentPosition position) {
		checkNotEmpty(path);
		if (isBeforeKey(node, position)) {
			return config.getComment(path);
		}
		Object parent = section(config, path);
		if (!(parent instanceof UnmodifiableCommentedConfig)) {
			return null;
		}
		UnmodifiableCommentLayout layout =
				((UnmodifiableCommentedConfig) parent).getCommentLayout();
		if (layout == null) {
			return null;
		}
		return layout.getComment(path.get(path.size() - 1), node, position);
	}

	/**
	 * Gets the comment of the entry at the given path, at the given node and position.
	 *
	 * @param config   the configuration to read from
	 * @param path     the path of the entry, each part separated by a dot. Example "a.b.c"
	 * @param node     the node of the entry the comment is attached to
	 * @param position the place of the comment relative to that node
	 * @return the comment, or {@code null} if there is none
	 */
	public static @Nullable String getComment(@NotNull UnmodifiableCommentedConfig config,
											  @NotNull String path, @NotNull CommentTarget node,
											  @NotNull CommentPosition position) {
		return getComment(config, split(path, '.'), node, position);
	}

	/**
	 * Sets the comment of the entry at the given path, at the given node and position.
	 * <p>
	 * The comment before a key, {@code (KEY, BEFORE)}, is the comment of the configuration: it is
	 * written with {@code setComment}.
	 *
	 * @param config   the configuration to write to
	 * @param path     the path of the entry, each element of the list is a different part
	 * @param node     the node of the entry the comment is attached to
	 * @param position the place of the comment relative to that node
	 * @param comment  the new comment, {@code null} or empty to remove it
	 * @return the previous comment, or {@code null} if there was none
	 */
	public static @Nullable String setComment(@NotNull CommentedConfig config,
											  @NotNull List<String> path, @NotNull CommentTarget node,
											  @NotNull CommentPosition position,
											  @Nullable String comment) {
		checkNotEmpty(path);
		if (isBeforeKey(node, position)) {
			return config.setComment(path, comment);
		}
		Object parent = section(config, path);
		if (!(parent instanceof CommentedConfig)) {
			return null;
		}
		CommentLayout layout = ((CommentedConfig) parent).getCommentLayout();
		if (layout == null) {
			return null;
		}
		return layout.setComment(path.get(path.size() - 1), node, position, comment);
	}

	/**
	 * Sets the comment of the entry at the given path, at the given node and position.
	 *
	 * @param config   the configuration to write to
	 * @param path     the path of the entry, each part separated by a dot. Example "a.b.c"
	 * @param node     the node of the entry the comment is attached to
	 * @param position the place of the comment relative to that node
	 * @param comment  the new comment, {@code null} or empty to remove it
	 * @return the previous comment, or {@code null} if there was none
	 */
	public static @Nullable String setComment(@NotNull CommentedConfig config,
											  @NotNull String path, @NotNull CommentTarget node,
											  @NotNull CommentPosition position,
											  @Nullable String comment) {
		return setComment(config, split(path, '.'), node, position, comment);
	}

	private static void copySection(UnmodifiableCommentedConfig source, CommentedConfig target) {
		UnmodifiableCommentLayout sourceLayout = source.getCommentLayout();
		CommentLayout targetLayout = target.getCommentLayout();
		boolean hasLayout = sourceLayout != null && targetLayout != null;

		for (UnmodifiableCommentedConfig.Entry entry : source.entrySet()) {
			String key = entry.getKey();
			List<String> path = Collections.singletonList(key);
			if (!target.contains(path)) {
				continue;
			}
			String comment = entry.getComment();
			if (comment != null) {
				target.setComment(path, comment);
			}
			Object targetValue = target.getRaw(path);
			Object sourceValue = entry.getRawValue();
			if (sourceValue instanceof UnmodifiableCommentedConfig
				&& targetValue instanceof CommentedConfig) {
				copySection((UnmodifiableCommentedConfig) sourceValue,
						(CommentedConfig) targetValue);
			}
			if (hasLayout) {
				copyEntryLayout(sourceLayout, targetLayout, key);
			}
		}

		if (hasLayout) {
			targetLayout.setFooterComment(sourceLayout.getFooterComment());
			targetLayout.setBlankLinesBeforeFooter(sourceLayout.getBlankLinesBeforeFooter());
		}
	}

	private static void copyEntryLayout(UnmodifiableCommentLayout source, CommentLayout target,
										String key) {
		for (CommentTarget node : CommentTarget.values()) {
			for (CommentPosition position : CommentPosition.values()) {
				if (isBeforeKey(node, position)) {
					continue;
				}
				target.setComment(key, node, position, source.getComment(key, node, position));
			}
		}
		target.setBlankLinesBefore(key, source.getBlankLinesBefore(key));

		UnmodifiableListComments listComments = source.getListComments(key);
		if (listComments == null) {
			target.removeListComments(key);
		} else {
			copyListComments(listComments, target.getOrCreateListComments(key));
		}
	}

	private static void copyListComments(UnmodifiableListComments source, ListComments target) {
		target.clear();
		UnmodifiableListComments.ListFingerprint fingerprint = source.getFingerprint();
		target.setFingerprint(fingerprint);
		if (fingerprint == null) {
			return;
		}
		// the per-item comments are indexed by the list that was read: its size is the fingerprint's
		for (int index = 0; index < fingerprint.size(); index++) {
			target.setAbove(index, source.getAbove(index));
			target.setInline(index, source.getInline(index));
		}
	}

	/**
	 * Returns the configuration that holds the last element of the path, the root one included.
	 */
	private static Object section(UnmodifiableCommentedConfig config, List<String> path) {
		if (path.size() == 1) {
			return config;
		}
		return config.getRaw(path.subList(0, path.size() - 1));
	}

	private static boolean isBeforeKey(CommentTarget node, CommentPosition position) {
		return node == CommentTarget.KEY && position == CommentPosition.BEFORE;
	}

	private static void checkNotEmpty(List<String> path) {
		if (path.isEmpty()) {
			throw new IllegalArgumentException("The path of a comment cannot be empty.");
		}
	}
}
