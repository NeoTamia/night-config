package re.neotamia.nightconfig.core;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import re.neotamia.nightconfig.core.file.CommentedFileConfig;
import re.neotamia.nightconfig.core.file.FileConfig;

import java.util.Collections;
import java.util.List;

import static re.neotamia.nightconfig.core.utils.StringUtils.split;

/**
 * Operations on the comments of a configuration, for an integrator that rebuilds a tree.
 * <p>
 * The comments before the keys and the header stay in the configuration, the other kinds live in
 * the comment layout of each section. These operations cover both, and never create an entry nor
 * replace a value.
 * <p>
 * A copy or a move <b>merges</b>: a comment that the source does not have leaves the one of the
 * target untouched. An integrator can therefore rebuild a configuration that already carries the
 * comments of a schema and lay the comments of the user's file on top.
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
	 * The copy merges: a comment that the source does not have leaves the one of the target
	 * untouched, for every kind. Copying a configuration into itself, or from its unmodifiable
	 * view, is safe.
	 * <p>
	 * No entry is created and no value is replaced. If one of the two sides has no comment layout,
	 * only the comments before the keys and the header are copied. A list of sections is walked
	 * element by element when both lists have the same size.
	 *
	 * @param source the configuration to read the comments from
	 * @param target the configuration to write the comments to
	 */
	public static void copyAll(@NotNull UnmodifiableCommentedConfig source,
							   @NotNull CommentedConfig target) {
		if (source == target) {
			return;
		}
		if (canBatch(source, target)) {
			// the copy writes many comments: an autosaving file configuration must save once
			((CommentedFileConfig) target).bulkCommentedUpdate(view -> {
				copyInto(source, view);
				return null;
			});
			return;
		}
		copyInto(source, target);
	}

	/**
	 * Checks if the copy can run inside one bulk update of the target.
	 * <p>
	 * The bulk update batches the writes, so that an autosaving file configuration saves once. It
	 * also forbids reading the storage it holds: a read-only view, a wrapper or another file
	 * configuration may be backed by the target's own storage, so the copy is not batched for them.
	 *
	 * @param source the configuration to read the comments from
	 * @param target the configuration to write the comments to
	 * @return {@code true} if the copy can run in one bulk update, {@code false} otherwise
	 */
	private static boolean canBatch(@NotNull UnmodifiableCommentedConfig source,
									@NotNull CommentedConfig target) {
		return target instanceof CommentedFileConfig
				&& source instanceof CommentedConfig
				&& !(source instanceof FileConfig);
	}

	private static void copyInto(UnmodifiableCommentedConfig source, CommentedConfig target) {
		String header = source.getHeaderComment();
		if (header != null && !header.isEmpty()) {
			target.setHeaderComment(header);
		}
		copySection(source, target);
	}

	/**
	 * Moves every kind of comment of the entry at {@code from} to the entry at {@code to}: the
	 * comment before the key, the positions of the layout, the blank lines and the comments of the
	 * list items. The move merges into what the target entry already has.
	 *
	 * @param config the configuration that holds both entries
	 * @param from   the path of the entry to read the comments from
	 * @param to     the path of the entry to write the comments to
	 * @throws IllegalArgumentException if either entry is missing
	 */
	public static void move(@NotNull CommentedConfig config, @NotNull List<String> from,
							@NotNull List<String> to) {
		checkNotEmpty(from);
		checkNotEmpty(to);
		if (!config.contains(from)) {
			throw new IllegalArgumentException("No entry at " + from + " to move the comments of.");
		}
		if (!config.contains(to)) {
			throw new IllegalArgumentException("No entry at " + to + " to move the comments to.");
		}
		if (from.equals(to)) {
			return;
		}
		if (config instanceof CommentedFileConfig fileConfig) {
			// the move writes many comments: an autosaving file configuration must save once
			fileConfig.bulkCommentedUpdate(view -> {
				moveComments(view, from, to);
				return null;
			});
			return;
		}
		moveComments(config, from, to);
	}

	/** Moves the comments of an entry to another, the entries are known to exist. */
	private static void moveComments(@NotNull CommentedConfig config, @NotNull List<String> from,
									 @NotNull List<String> to) {
		String comment = config.getComment(from);
		if (comment != null) {
			config.setComment(to, comment);
			config.removeComment(from);
		}

		String fromKey = from.get(from.size() - 1);
		String toKey = to.get(to.size() - 1);
		Object sourceParent = section(config, from);
		Object targetParent = section(config, to);
		if (!(sourceParent instanceof CommentedConfig)
				|| !(targetParent instanceof CommentedConfig)) {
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
				String value = sourceLayout.getComment(fromKey, node, position);
				if (value != null) {
					targetLayout.setComment(toKey, node, position, value);
				}
			}
		}
		int blankLines = sourceLayout.getBlankLinesBefore(fromKey);
		if (blankLines > 0) {
			targetLayout.setBlankLinesBefore(toKey, blankLines);
		}
		UnmodifiableListComments listComments = sourceLayout.getListComments(fromKey);
		if (listComments != null) {
			copyListComments(listComments, targetLayout.getOrCreateListComments(toKey));
		}
		sourceLayout.removeEntry(fromKey);
	}

	/**
	 * Gets the comment of the entry at the given path, at the given target and position.
	 * <p>
	 * The comment before a key, {@code (KEY, BEFORE)}, is the comment of the configuration: it is
	 * read with {@code getComment}.
	 *
	 * @param config   the configuration to read from
	 * @param path     the path of the entry, each element of the list is a different part
	 * @param node     the target of the entry the comment is attached to
	 * @param position the place of the comment relative to that target
	 * @return the comment, or {@code null} if there is none
	 */
	public static @Nullable String getComment(@NotNull UnmodifiableCommentedConfig config,
											  @NotNull List<String> path,
											  @NotNull CommentTarget node,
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
	 * Gets the comment of the entry at the given path, at the given target and position.
	 *
	 * @param config   the configuration to read from
	 * @param path     the path of the entry, each part separated by a dot. Example "a.b.c"
	 * @param node     the target of the entry the comment is attached to
	 * @param position the place of the comment relative to that target
	 * @return the comment, or {@code null} if there is none
	 */
	public static @Nullable String getComment(@NotNull UnmodifiableCommentedConfig config,
											  @NotNull String path, @NotNull CommentTarget node,
											  @NotNull CommentPosition position) {
		return getComment(config, split(path, '.'), node, position);
	}

	/**
	 * Sets the comment of the entry at the given path, at the given target and position.
	 * <p>
	 * The comment before a key, {@code (KEY, BEFORE)}, is the comment of the configuration: it is
	 * written with {@code setComment}, and an empty comment removes it. The parent sections of the
	 * path are never created.
	 *
	 * @param config   the configuration to write to
	 * @param path     the path of the entry, each element of the list is a different part
	 * @param node     the target of the entry the comment is attached to
	 * @param position the place of the comment relative to that target
	 * @param comment  the new comment, {@code null} or empty to remove it
	 * @return the previous comment, or {@code null} if there was none
	 */
	public static @Nullable String setComment(@NotNull CommentedConfig config,
											  @NotNull List<String> path,
											  @NotNull CommentTarget node,
											  @NotNull CommentPosition position,
											  @Nullable String comment) {
		checkNotEmpty(path);
		if (!hasParent(config, path)) {
			return null;
		}
		if (isBeforeKey(node, position)) {
			if (comment == null || comment.isEmpty()) {
				return config.removeComment(path);
			}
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
	 * Sets the comment of the entry at the given path, at the given target and position.
	 *
	 * @param config   the configuration to write to
	 * @param path     the path of the entry, each part separated by a dot. Example "a.b.c"
	 * @param node     the target of the entry the comment is attached to
	 * @param position the place of the comment relative to that target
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
			if (comment != null && !comment.isEmpty()) {
				target.setComment(path, comment);
			}
			copyValueComments(entry.getRawValue(), target.getRaw(path));
			if (hasLayout) {
				copyEntryLayout(sourceLayout, targetLayout, key);
			}
		}

		if (hasLayout) {
			String footer = sourceLayout.getFooterComment();
			if (footer != null && !footer.isEmpty()) {
				targetLayout.setFooterComment(footer);
			}
			int footerBlankLines = sourceLayout.getBlankLinesBeforeFooter();
			if (footerBlankLines > 0) {
				targetLayout.setBlankLinesBeforeFooter(footerBlankLines);
			}
		}
	}

	/**
	 * Recurses into a value: a section is walked as is, a list of sections element by element when
	 * both lists have the same size.
	 */
	private static void copyValueComments(Object source, Object target) {
		if (source instanceof UnmodifiableCommentedConfig && target instanceof CommentedConfig) {
			copySection((UnmodifiableCommentedConfig) source, (CommentedConfig) target);
		} else if (source instanceof List && target instanceof List) {
			List<?> sourceList = (List<?>) source;
			List<?> targetList = (List<?>) target;
			if (sourceList.size() != targetList.size()) {
				return;
			}
			for (int index = 0; index < sourceList.size(); index++) {
				copyValueComments(sourceList.get(index), targetList.get(index));
			}
		}
	}

	private static void copyEntryLayout(UnmodifiableCommentLayout source, CommentLayout target,
										String key) {
		for (CommentTarget node : CommentTarget.values()) {
			for (CommentPosition position : CommentPosition.values()) {
				if (isBeforeKey(node, position)) {
					continue;
				}
				String value = source.getComment(key, node, position);
				if (value != null) {
					target.setComment(key, node, position, value);
				}
			}
		}
		int blankLines = source.getBlankLinesBefore(key);
		if (blankLines > 0) {
			target.setBlankLinesBefore(key, blankLines);
		}

		UnmodifiableListComments listComments = source.getListComments(key);
		if (listComments != null) {
			copyListComments(listComments, target.getOrCreateListComments(key));
		}
	}

	private static void copyListComments(UnmodifiableListComments source, ListComments target) {
		UnmodifiableListComments.ListFingerprint fingerprint = source.getFingerprint();
		if (fingerprint != null) {
			target.setFingerprint(fingerprint);
		}
		for (int index : source.indices()) {
			String above = source.getAbove(index);
			if (above != null) {
				target.setAbove(index, above);
			}
			String inline = source.getInline(index);
			if (inline != null) {
				target.setInline(index, inline);
			}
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

	/**
	 * Checks that the section that holds the last element of the path exists, without creating it.
	 */
	private static boolean hasParent(UnmodifiableCommentedConfig config, List<String> path) {
		return path.size() == 1 || config.contains(path.subList(0, path.size() - 1));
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
