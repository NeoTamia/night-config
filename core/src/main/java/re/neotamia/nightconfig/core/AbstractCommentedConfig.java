package re.neotamia.nightconfig.core;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.utils.TransformingSet;

import java.util.*;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Supplier;

/**
 * An abstract CommentedConfig backed by two maps: one for the values and one for the comments.
 * The comments of the subconfigs are stored in these subconfigs.
 *
 * @author TheElectronWill
 */
public abstract class AbstractCommentedConfig extends AbstractConfig implements CommentedConfig {
	protected final Map<String, String> commentMap;
    protected @Nullable String headerComment = null;
	/**
	 * The class of {@link Collections#synchronizedMap(Map)}, which is not a {@link ConcurrentMap}
	 * and yet is thread-safe: {@link Config#getDefaultMapCreator(boolean)} uses one when the
	 * insertion order is preserved.
	 */
	private static final Class<?> SYNCHRONIZED_MAP_CLASS =
			Collections.synchronizedMap(new HashMap<>()).getClass();

	private volatile @Nullable CommentLayout commentLayout = null;

	/** {@code true} if the backing maps of this configuration, and its layout, are thread-safe. */
	private final boolean concurrent;

	@Deprecated
	public AbstractCommentedConfig(boolean concurrent) {
		super(concurrent);
		this.commentMap = getDefaultCommentMap(concurrent);
		this.concurrent = concurrent;
	}

	public AbstractCommentedConfig(Supplier<Map<String, Object>> mapCreator) {
		super(mapCreator);
		this.commentMap = AbstractConfig.<String>getWildcardMapCreator(mapCreator).get();
		this.concurrent = isConcurrent(mapCreator, commentMap);
	}

	/**
	 * Creates an AbstractCommentedConfig backed by the specified map
	 *
	 * @param valuesMap the map containing the config's values
	 */
	public AbstractCommentedConfig(Map<String, Object> valuesMap) {
		super(valuesMap);
		this.commentMap = getDefaultCommentMap(valuesMap instanceof ConcurrentMap);
		this.concurrent = isConcurrent(null, valuesMap);
	}

	/**
	 * Creates an AbstractCommentedConfig backed by the specified map
	 *
	 * @param valuesMap the map containing the config's values
	 * @param commentMap the map containing the config's comments
	 */
	public AbstractCommentedConfig(Map<String, Object> valuesMap, Map<String, String> commentMap) {
		super(valuesMap);
		this.commentMap = commentMap;
		this.concurrent = isConcurrent(null, commentMap);
	}

	/**
	 * Creates an AbstractCommentedConfig that is a copy of the specified config.
	 *
	 * @param toCopy the config to copy
	 */
	@Deprecated
	public AbstractCommentedConfig(UnmodifiableConfig toCopy, boolean concurrent) {
		super(toCopy, concurrent);
		this.commentMap = getDefaultCommentMap(concurrent);
		this.concurrent = concurrent;
	}

	public AbstractCommentedConfig(UnmodifiableConfig toCopy, Supplier<Map<String, Object>> mapCreator) {
		super(toCopy, mapCreator);
		this.commentMap = AbstractConfig.<String>getWildcardMapCreator(mapCreator).get();
		this.concurrent = isConcurrent(mapCreator, commentMap);
	}

	/**
	 * Creates an AbstractCommentedConfig that is a copy of the specified config.
	 *
	 * @param toCopy the config to copy
	 */
	@Deprecated
	public AbstractCommentedConfig(UnmodifiableCommentedConfig toCopy, boolean concurrent) {
		super(toCopy, concurrent);
		this.commentMap = getDefaultCommentMap(concurrent);
		this.concurrent = concurrent;
		copyCommentsFrom(toCopy);
	}

	/**
	 * Copies the comments of the given configuration into this one: the header, the comments
	 * before the keys and the comment layout (its positions, its blank lines, its list comments
	 * and its footer).
	 *
	 * @param source the configuration to read the comments from
	 */
	protected void copyCommentsFrom(@NotNull UnmodifiableCommentedConfig source) {
		try {
			this.commentMap.putAll(source.commentMap());
		} catch (UnsupportedOperationException ex) {
			// Some types of config don't support commentMap(), but they do support entrySet()
			for (UnmodifiableCommentedConfig.Entry entry : source.entrySet()) {
				this.commentMap.put(entry.getKey(), entry.getComment());
			}
		}
		this.headerComment = source.getHeaderComment();
		replaceCommentLayout(source);
	}

	/**
	 * Replaces the layout of this section by a copy of the layout of the given configuration.
	 *
	 * @param source the configuration to read the layout from, possibly null
	 */
	protected final void replaceCommentLayout(@Nullable UnmodifiableCommentedConfig source) {
		this.commentLayout = SimpleCommentLayout.copyOf(source, concurrent);
	}

	/**
	 * Replaces the layout of this section by a copy of the given layout, for the given keys.
	 * <p>
	 * For the callers that already hold a lock the configuration would take again when it is read
	 * entry by entry.
	 *
	 * @param layout the layout to copy, possibly null
	 * @param keys   the keys of the direct entries to copy
	 */
	protected final void replaceCommentLayout(@Nullable UnmodifiableCommentLayout layout,
											  @NotNull Collection<String> keys) {
		this.commentLayout = SimpleCommentLayout.copyOf(layout, keys, concurrent);
	}

	/**
	 * Checks if the given map creator makes thread-safe maps, or if the given map is itself
	 * thread-safe.
	 * <p>
	 * {@link Config#getDefaultMapCreator(boolean)} returns a creator that knows its answer; a map
	 * that did not come from it is thread-safe when it is a {@link ConcurrentMap}.
	 *
	 * @param mapCreator the creator of the maps, possibly null
	 * @param map        a map to examine when the creator does not know, possibly null
	 * @return {@code true} if the maps can be used from several threads, {@code false} otherwise
	 */
	private static boolean isConcurrent(@Nullable Supplier<?> mapCreator,
										@Nullable Map<?, ?> map) {
		if (mapCreator instanceof BackingMapCreator<?> creator) {
			return creator.concurrent();
		}
		return map instanceof ConcurrentMap || isSynchronizedMap(map);
	}

	/**
	 * Checks if the given map is the wrapper {@link Collections#synchronizedMap(Map)} makes.
	 *
	 * @param map the map to check, possibly null
	 * @return {@code true} if it is a synchronized map, {@code false} otherwise
	 */
	private static boolean isSynchronizedMap(@Nullable Map<?, ?> map) {
		return map != null && map.getClass() == SYNCHRONIZED_MAP_CLASS;
	}

	public AbstractCommentedConfig(UnmodifiableCommentedConfig toCopy, Supplier<Map<String, Object>> mapCreator) {
		super(toCopy, mapCreator);
		this.commentMap = AbstractConfig.<String>getWildcardMapCreator(mapCreator).get();
		this.concurrent = isConcurrent(mapCreator, commentMap);
	}

	@Deprecated
	protected static Map<String, String> getDefaultCommentMap(boolean concurrent) {
		return AbstractConfig.<String>getDefaultMapCreator(concurrent).get();
	}

	@Override
	public @NotNull CommentLayout getCommentLayout() {
		CommentLayout layout = commentLayout;
		if (layout == null) {
			// the layout has to be published safely: two threads reading it for the first time must
			// get the same instance, and see its content
			synchronized (this) {
				layout = commentLayout;
				if (layout == null) {
					layout = new SimpleCommentLayout(concurrent);
					commentLayout = layout;
				}
			}
		}
		return layout;
	}

	@Override
	public <T> T remove(List<String> path) {
		// The layout of an entry belongs to the section that holds it: it must be dropped before
		// the entry disappears, and reading it must not create a layout that does not exist.
		final int lastIndex = path.size() - 1;
		final Object parent = (lastIndex == 0) ? this : getRaw(path.subList(0, lastIndex));
		CommentLayout layout = peekCommentLayout(parent);
		if (layout != null) {
			layout.removeEntry(path.get(lastIndex));
		}
		return super.remove(path);
	}

	@Override
	public void removeAll(UnmodifiableConfig toRemove) {
		if (toRemove == this) {
			// it removes every entry, like the default implementation of Config
			clear();
			return;
		}
		// removing the entries one by one drops their layout with them, which keySet().removeAll
		// does not
		for (String key : new ArrayList<>(toRemove.valueMap().keySet())) {
			remove(Collections.singletonList(key));
		}
	}

	/**
	 * Returns the layout of the given section when it exists already, without creating one.
	 *
	 * @param section the section to read from, possibly not a commented config
	 * @return the layout, or {@code null} if there is none
	 */
	private static @Nullable CommentLayout peekCommentLayout(@Nullable Object section) {
		if (section instanceof AbstractCommentedConfig) {
			return ((AbstractCommentedConfig) section).commentLayout;
		}
		if (section instanceof CommentedConfig) {
			return ((CommentedConfig) section).getCommentLayout();
		}
		return null;
	}

    @Override
    public @Nullable String getHeaderComment() {
        return headerComment;
    }

    @Override
    public @Nullable String setHeaderComment(@NotNull String comment) {
        var old = headerComment;
        headerComment = comment;
        return old;
    }

    @Override
    public @Nullable String removeHeaderComment() {
        var old = headerComment;
        headerComment = null;
        return old;
    }

    @Override
	public String getComment(List<String> path) {
		final int lastIndex = path.size() - 1;
		final String lastKey = path.get(lastIndex);
		if (lastIndex == 0) {
			return commentMap.get(lastKey);
		}
		Object parent = getRaw(path.subList(0, lastIndex));
		if (parent instanceof UnmodifiableCommentedConfig) {
			List<String> lastPath = Collections.singletonList(lastKey);
			return ((UnmodifiableCommentedConfig)parent).getComment(lastPath);
		}
		return null;
	}

	@Override
	public String setComment(List<String> path, String comment) {
		final int lastIndex = path.size() - 1;
		final String lastKey = path.get(lastIndex);
		if (lastIndex == 0) {
			if (comment != null) {
				return commentMap.put(lastKey, comment);
			}
			return commentMap.remove(lastKey);
		}
		final List<String> parentPath = path.subList(0, lastIndex);
		Object parent = getRaw(parentPath);
		List<String> lastPath = Collections.singletonList(lastKey);
		if (parent instanceof CommentedConfig) {
			return ((CommentedConfig)parent).setComment(lastPath, comment);
		} else if (parent == null) {
			CommentedConfig commentedParent = createSubConfig();
			set(parentPath, commentedParent);
			return commentedParent.setComment(lastPath, comment);
		}
		throw new IncompatibleIntermediaryLevelException("Cannot set a comment to path "
										   + path
										   + " because the parent entry is of incompatible type "
										   + parent.getClass());
	}

	@Override
	public String removeComment(List<String> path) {
		final int lastIndex = path.size() - 1;
		final String lastKey = path.get(lastIndex);
		if (lastIndex == 0) {
			return commentMap.remove(lastKey);
		}
		Object parent = getRaw(path.subList(0, lastIndex));
		if (parent instanceof CommentedConfig) {
			List<String> lastPath = Collections.singletonList(lastKey);
			return ((CommentedConfig)parent).removeComment(lastPath);
		}
		return null;
	}

	@Override
	public boolean containsComment(List<String> path) {
		final int lastIndex = path.size() - 1;
		final String lastKey = path.get(lastIndex);
		if (lastIndex == 0) {
			return commentMap.containsKey(lastKey);
		}
		Object parent = getRaw(path.subList(0, lastIndex));
		if (parent instanceof CommentedConfig) {
			List<String> lastPath = Collections.singletonList(lastKey);
			return ((CommentedConfig)parent).containsComment(lastPath);
		}
		return false;
	}

	@Override
	public Map<String, String> commentMap() {
		return commentMap;
	}

	@Override
	public Set<? extends CommentedConfig.Entry> entrySet() {
		return new TransformingSet<>(map.entrySet(), CommentedEntryWrapper::new, o -> null, o -> o);
	}

	/**
	 * @return a new config that contains the same entries (including comments) as this config.
	 */
	@Override
	public abstract AbstractCommentedConfig clone();

	protected class CommentedEntryWrapper extends EntryWrapper implements CommentedConfig.Entry {
		private List<String> path = null;

		public CommentedEntryWrapper(Map.Entry<String, Object> mapEntry) {
			super(mapEntry);
		}

		protected List<String> getPath() {
			if (path == null) {
				path = Collections.singletonList(getKey());
			}
			return path;
		}

		@Override
		public String getComment() {
			return AbstractCommentedConfig.this.getComment(getPath());
		}

		@Override
		public String setComment(String comment) {
			return AbstractCommentedConfig.this.setComment(getPath(), comment);
		}

		@Override
		public String removeComment() {
			return AbstractCommentedConfig.this.removeComment(getPath());
		}

		@Override
		public boolean equals(Object obj) {
			if (obj == this) {
				return true;
			}
			if (obj instanceof CommentedEntryWrapper other) {
                return Objects.equals(getKey(), other.getKey())
					   && Objects.equals(getValue(), other.getValue())
					   && Objects.equals(getComment(), other.getComment());
			}
			return false;
		}

		@Override
		public int hashCode() {
			int result = 1;
			result = 31 * result + Objects.hashCode(getKey());
			result = 31 * result + Objects.hashCode(getValue());
			result = 31 * result + Objects.hashCode(getComment());
			return result;
		}

		@Override
		public String toString() {
			return "CommentedEntryWrapper(" + getKey() + "=" + getValue() + ")";
		}
	}

	/**
	 * {@inheritDoc}
	 * <p>
	 * The footer of the section and the blank lines before it survive: they are saved, the comments
	 * are cleared, and the footer is put back. This is not atomic on a map-backed configuration: a
	 * concurrent {@code setFooterComment} can be lost. {@code StampedConfig} and
	 * {@code SynchronizedConfig} clear their layout under their own lock.
	 */
	@Override
	public void clear() {
		super.clear();
		// clearComments() is overridden by some implementations: calling it keeps their behaviour
		String footer = (commentLayout == null) ? null : commentLayout.getFooterComment();
		int blankLinesBeforeFooter = (commentLayout == null)
				? 0
				: commentLayout.getBlankLinesBeforeFooter();
		clearComments();
		// The footer belongs to the section, not to its entries: it survives the removal (L2)
		if (commentLayout != null) {
			commentLayout.setFooterComment(footer);
			commentLayout.setBlankLinesBeforeFooter(blankLinesBeforeFooter);
		}
	}

	@Override
	public void clearComments() {
		commentMap.clear();
		if (commentLayout != null) {
			commentLayout.clear();
		}
		// Recursively clears the comments of the subconfigs:
		for (Object o : map.values()) {
			if (o instanceof CommentedConfig) {
				((CommentedConfig)o).clearComments();
			}
		}
		//NB: The UnmodifiableCommentedConfigs cannot be cleared from their comments.
	}
}
