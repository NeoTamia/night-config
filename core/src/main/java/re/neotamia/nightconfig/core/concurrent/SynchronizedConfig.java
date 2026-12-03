package re.neotamia.nightconfig.core.concurrent;

import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.AbstractCommentedConfig;
import re.neotamia.nightconfig.core.AbstractConfig;
import re.neotamia.nightconfig.core.CommentLayout;
import re.neotamia.nightconfig.core.CommentPosition;
import re.neotamia.nightconfig.core.CommentTarget;
import re.neotamia.nightconfig.core.ConfigComments;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.ConfigFormat;
import re.neotamia.nightconfig.core.InMemoryCommentedFormat;
import re.neotamia.nightconfig.core.ListComments;
import re.neotamia.nightconfig.core.UnmodifiableCommentedConfig;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.UnmodifiableListComments;
import re.neotamia.nightconfig.core.serde.SerdeContext;
import re.neotamia.nightconfig.core.utils.TransformingMap;

/**
 * A configuration that is synchronized, and therefore thread-safe (reads and
 * writes can happen in any order from any thread).
 * <p>
 * Only one read or write can happen at the same time. This includes every read
 * and write on sub-configurations, iterator operations, etc.
 */
public final class SynchronizedConfig implements ConcurrentCommentedConfig {

    public static SynchronizedConfig convert(Config c) {
        return convert(c, null);
    }

    private static SynchronizedConfig convert(Config c, SynchronizedConfig parent) {
        if (c instanceof SynchronizedConfig) {
            return (SynchronizedConfig) c;
        } else {
            SynchronizedConfig result = new SynchronizedConfig(c.configFormat(),
                    Config.getDefaultMapCreator(false), parent);

            CommentedConfig cc = CommentedConfig.fake(c);
            convertSubConfigs(cc, result);

            result.putAll(cc);
            result.putAllComments(cc);
            ConfigComments.copyAll(cc, result);
            return result;
        }
    }

    /** Convert all sub-configurations to SynchronizedConfigs. */
    private static void convertSubConfigs(Config c, SynchronizedConfig parent) {
        if (c instanceof AbstractConfig conf) {
            conf.valueMap().replaceAll((k, v) -> convertValue(v, parent));
        } else {
            for (Config.Entry entry : c.entrySet()) {
                Object value = entry.getRawValue();
                Object converted = convertValue(value, parent);
                if (value != converted) {
                    entry.setValue(converted);
                }
            }
        }
    }

    private static Object convertValue(Object v, SynchronizedConfig parent) {
        if (v instanceof Config) {
            SynchronizedConfig subConfig = convert((Config) v, parent);
            convertSubConfigs(subConfig, subConfig);
            return subConfig;
        } else if (v instanceof List<?> l) {
            List<Object> newList = new ArrayList<>(l);
            newList.replaceAll(elem -> convertValue(elem, parent));
            return newList;
        } else {
            return v;
        }
    }

    /** Underlying configuration. */
    private DataHolder dataHolder;

    /**
     * Root monitor: every operation on this config (including on
     * sub-configurations) is synchronized with this object.
     */
    final Object rootMonitor;

    /** Comment layout of this configuration, synchronized on {@link #rootMonitor}. */
    private final SynchronizedCommentLayout commentLayout = new SynchronizedCommentLayout();

    public SynchronizedConfig() {
        this(InMemoryCommentedFormat.defaultInstance(), Config.getDefaultMapCreator(false));
    }

    public SynchronizedConfig(ConfigFormat<?> configFormat,
            Supplier<Map<String, Object>> mapSupplier) {
        this.rootMonitor = new Object();
        this.dataHolder = new DataHolder(this, configFormat, mapSupplier);
    }

    public SynchronizedConfig(ConfigFormat<?> configFormat,
            Supplier<Map<String, Object>> mapSupplier, SynchronizedConfig parent) {
        this.rootMonitor = (parent == null) ? new Object() : parent.rootMonitor;
        this.dataHolder = new DataHolder(parent == null ? this : parent, configFormat, mapSupplier);
    }

    // SynchronizedConfig(DataHolder subConfig, Object rootMonitor) {
    //     this.dataHolder = subConfig;
    //     this.rootMonitor = rootMonitor;
    // }

    // ----- specific -----

    /**
     * Atomically replaces the content of this config by the content of the specified config.
     * The specified config cannot be used anymore after a call to this method.
     *
     * @param newContent the new content (cannot be used anymore after this)
     */
    public void replaceContentBy(SynchronizedConfig newContent) {
        synchronized (rootMonitor) {
            synchronized (newContent.rootMonitor) {
                this.dataHolder = newContent.dataHolder;
                newContent.dataHolder = null;
            }
        }
    }

    /**
     * Atomically replaces the content of this config by the content of the specified config.
     * The specified config cannot be used anymore after a call to this method.
     *
     * @param newContent the new content (cannot be used anymore after this)
     */
    public void replaceContentBy(Config newContent) {
        if (newContent instanceof SynchronizedConfig) {
            replaceContentBy((SynchronizedConfig) newContent);
        } else if (newContent instanceof StampedConfig) {
            throw new UnsupportedOperationException(
                    "SynchronizedConfig.replaceContentBy(StampedConfig) is illegal (and useless anyway).");
        } else {
            CommentedConfig cc = CommentedConfig.fake(newContent);

            // try to use the same Map supplier as the new content
            Supplier<Map<String, Object>> mapSupplier = null;
            if (newContent instanceof StampedConfig.Accumulator) {
                mapSupplier = ((StampedConfig.Accumulator)newContent).mapSupplier();
            } else if (newContent instanceof AbstractConfig) {
                try {
                    Map<String,Object> map = ((AbstractConfig)newContent).valueMap();
                    if (map instanceof HashMap) {
                        mapSupplier = HashMap::new;
                    } else if (map instanceof LinkedHashMap) {
                        mapSupplier = LinkedHashMap::new;
                    }
                } catch (UnsupportedOperationException ex) {
                    mapSupplier = null;
                }
            }
            if (mapSupplier == null) {
                mapSupplier = Config.getDefaultMapCreator(false);
            }
            synchronized (rootMonitor) {
                DataHolder dataHolder = new DataHolder(this, newContent.configFormat(), mapSupplier);
                dataHolder.putAll(cc);
                dataHolder.putAllComments(cc);
                String headerComment = cc.getHeaderComment();
                if (headerComment != null) {
                    dataHolder.setHeaderComment(headerComment);
                }
                convertSubConfigs(dataHolder, this);
                ConfigComments.copyAll(cc, dataHolder);
                this.dataHolder = dataHolder;
            }
        }
    }

    // ----- ConcurrentConfig ----

    @Override
    public <R> R bulkCommentedRead(Function<? super UnmodifiableCommentedConfig, R> action) {
        synchronized (rootMonitor) {
            return action.apply(this.dataHolder);
        }
    }

    @Override
    public <R> R bulkCommentedUpdate(Function<? super CommentedConfig, R> action) {
        synchronized (rootMonitor) {
            return action.apply(this.dataHolder);
        }
    }

    // ----- Config -----

    @Override
    public boolean add(List<String> path, Object value) {
        synchronized (rootMonitor) {
            return dataHolder.add(path, value);
        }
    }

    @Override
    public void clearComments() {
        synchronized (rootMonitor) {
            dataHolder.clearComments();
        }

    }

    @Override
    public Map<String, String> commentMap() {
        synchronized (rootMonitor) {
            return new SynchronizedMap<>(dataHolder.commentMap(), rootMonitor);
        }
    }

    @Override
    public String removeComment(List<String> path) {
        synchronized (rootMonitor) {
            return dataHolder.removeComment(path);
        }
    }

    @Override
    public @Nullable String removeHeaderComment() {
        synchronized (rootMonitor) {
            return dataHolder.removeHeaderComment();
        }
    }

    @Override
    public @Nullable String setHeaderComment(@NotNull String comment) {
        synchronized (rootMonitor) {
            return dataHolder.setHeaderComment(comment);
        }
    }

    @Override
    public String setComment(List<String> path, String comment) {
        synchronized (rootMonitor) {
            return dataHolder.setComment(path, comment);
        }
    }

    @Override
    public boolean containsComment(List<String> path) {
        synchronized (rootMonitor) {
            return dataHolder.containsComment(path);
        }
    }

    @Override
    public @Nullable String getHeaderComment() {
        synchronized (rootMonitor) {
            return dataHolder.getHeaderComment();
        }
    }

    @Override
    public @NotNull CommentLayout getCommentLayout() {
        return commentLayout;
    }

    @Override
    public String getComment(List<String> path) {
        synchronized (rootMonitor) {
            return dataHolder.getComment(path);
        }
    }

    @Override
    public @Nullable SerdeContext getSerdeContext() {
        synchronized (rootMonitor) {
            return dataHolder.getSerdeContext();
        }
    }

    @Override
    public ConfigFormat<?> configFormat() {
        synchronized (rootMonitor) {
            return dataHolder.configFormat();
        }
    }

    @Override
    public void clear() {
        synchronized (rootMonitor) {
            dataHolder.clear();
        }
    }

    @Override
    public SynchronizedConfig createSubConfig() {
        return dataHolder.createSubConfig();
    }

    @Override
    public Set<? extends CommentedConfig.Entry> entrySet() {
        synchronized (rootMonitor) {
            return new SynchronizedSet<>(dataHolder.entrySet(), rootMonitor);
        }
    }

    @Override
    public <T> T remove(List<String> path) {
        synchronized (rootMonitor) {
            return dataHolder.remove(path);
        }
    }

    @Override
    public <T> T set(List<String> path, Object value) {
        synchronized (rootMonitor) {
            return dataHolder.set(path, value);
        }
    }

    @Override
    public String toString() {
        synchronized (rootMonitor) {
            return "SynchronizedConfig{" + dataHolder.toString() + "}";
        }
    }

    @Override
    public boolean contains(@NotNull List<String> path) {
        synchronized (rootMonitor) {
            return dataHolder.contains(path);
        }
    }

    @Override
    public boolean equals(Object obj) {
        synchronized (rootMonitor) {
            return dataHolder.equals(obj);
        }
    }

    @Override
    public <T> T getRaw(@NotNull List<String> path) {
        synchronized (rootMonitor) {
            return dataHolder.getRaw(path);
        }
    }

    @Override
    public int hashCode() {
        synchronized (rootMonitor) {
            return dataHolder.hashCode();
        }
    }

    @Override
    public boolean isEmpty() {
        synchronized (rootMonitor) {
            return dataHolder.isEmpty();
        }
    }

    @Override
    public int size() {
        synchronized (rootMonitor) {
            return dataHolder.size();
        }
    }

	/**
	 * Returns a Map view of the config's values.
	 *
	 * @deprecated This method is deprecated on SynchronizedConfig. Because a conversion is applied to the value that is
	 * added to the map with {@code put}, modifying the value after the {@code put} will, most of the time, not be reflected
	 * to the config, i.e. once something is added to the {@code valueMap()}, you loose control over it.
	 */
    @Override
	@Deprecated
    public Map<String, Object> valueMap() {
        synchronized (rootMonitor) {
            Map<String, Object> transformingMap = new TransformingMap<>(dataHolder.valueMap(),
                    o -> o,
                    toWrite -> convertValue(toWrite, this), o -> o);
            return new SynchronizedMap<>(transformingMap, rootMonitor);
        }
    }

    @Override
    public boolean add(String path, Object value) {
        synchronized (rootMonitor) {
            return dataHolder.add(path, value);
        }
    }

    @Override
    public void addAll(UnmodifiableConfig other) {
        synchronized (rootMonitor) {
            dataHolder.addAll(other);
        }
    }

    @Override
    public void putAll(UnmodifiableConfig other) {
        synchronized (rootMonitor) {
            dataHolder.putAll(other);
        }
    }

    @Override
    public <T> T remove(String path) {
        synchronized (rootMonitor) {
            return dataHolder.remove(path);
        }
    }

    @Override
    public void removeAll(UnmodifiableConfig toRemove) {
        synchronized (rootMonitor) {
            dataHolder.removeAll(toRemove);
        }
    }

    @Override
    public <T> T set(String path, Object value) {
        synchronized (rootMonitor) {
            return dataHolder.set(path, value);
        }
    }

    @Override
    public void setSerdeContext(@Nullable SerdeContext ctx) {
        synchronized (rootMonitor) {
            dataHolder.setSerdeContext(ctx);
        }
    }

    @Override
    public UnmodifiableCommentedConfig unmodifiable() {
        return dataHolder.unmodifiable();
    }

    @Override
    public void update(List<String> path, Object value) {
        synchronized (rootMonitor) {
            dataHolder.update(path, value);
        }
    }

    @Override
    public <T> T apply(@NotNull List<String> path) {
        synchronized (rootMonitor) {
            return dataHolder.apply(path);
        }
    }

    @Override
    public <T> T get(@NotNull List<String> path) {
        synchronized (rootMonitor) {
            return dataHolder.get(path);
        }
    }

    @Override
    public boolean isNull(@NotNull List<String> path) {
        synchronized (rootMonitor) {
            return dataHolder.isNull(path);
        }
    }

    @Override
    public Map<String, CommentNode> getComments() {
        synchronized (rootMonitor) {
            return dataHolder.getComments(); // this is a deep copy, no need for synchronizedmap
        }
    }

    @Override
    public void getComments(Map<String, CommentNode> destination) {
        synchronized (rootMonitor) {
            dataHolder.getComments(destination);
        }
    }

    @Override
    public void putAllComments(Map<String, CommentNode> comments) {
        synchronized (rootMonitor) {
            dataHolder.putAllComments(comments);
        }
    }

    @Override
    public void putAllComments(UnmodifiableCommentedConfig commentedConfig) {
        synchronized (rootMonitor) {
            dataHolder.putAllComments(commentedConfig);
        }
    }

    private static final class DataHolder extends AbstractCommentedConfig {

        private final SynchronizedConfig syncConfig;
        private final ConfigFormat<?> format;

        DataHolder(SynchronizedConfig parent) {
            super(parent.dataHolder.mapCreator);
            this.format = parent.configFormat();
            this.syncConfig = parent;
        }

        DataHolder(SynchronizedConfig syncConfig, ConfigFormat<?> configFormat,
                Supplier<Map<String, Object>> mapCreator) {
            super(mapCreator);
            this.format = configFormat;
            this.syncConfig = syncConfig;
        }

        @Override
        public AbstractCommentedConfig clone() {
            throw new UnsupportedOperationException();
        }

        @Override
        public SynchronizedConfig createSubConfig() {
            synchronized (syncConfig.rootMonitor) {
                return new SynchronizedConfig(format, mapCreator, syncConfig);
            }
        }

        @Override
        public ConfigFormat<?> configFormat() {
            return format;
        }

    }

    private record SynchronizedMap<K, V>(Map<K, V> map, Object rootMonitor) implements Map<K, V> {

        @Override
            public boolean equals(Object obj) {
                synchronized (rootMonitor) {
                    return map.equals(obj);
                }
            }

        @Override
            public @NotNull String toString() {
                synchronized (rootMonitor) {
                    return map.toString();
                }
            }

            @Override
            public void clear() {
                synchronized (rootMonitor) {
                    map.clear();
                }
            }

            @Override
            public boolean containsKey(Object key) {
                synchronized (rootMonitor) {
                    return map.containsKey(key);
                }
            }

            @Override
            public boolean containsValue(Object value) {
                synchronized (rootMonitor) {
                    return map.containsValue(value);
                }
            }

            @Override
            public @NotNull Set<Entry<K, V>> entrySet() {
                synchronized (rootMonitor) {
                    return new SynchronizedSet<>(map.entrySet(), rootMonitor);
                }
            }

            @Override
            public V get(Object key) {
                synchronized (rootMonitor) {
                    return map.get(key);
                }
            }

            @Override
            public boolean isEmpty() {
                synchronized (rootMonitor) {
                    return map.isEmpty();
                }
            }

            @Override
            public @NotNull Set<K> keySet() {
                synchronized (rootMonitor) {
                    return map.keySet();
                }
            }

            @Override
            public V put(K key, V value) {
                synchronized (rootMonitor) {
                    return map.put(key, value);
                }
            }

            @Override
            public void putAll(@NotNull Map<? extends K, ? extends V> m) {
                synchronized (rootMonitor) {
                    map.putAll(m);
                }
            }

            @Override
            public V remove(Object key) {
                synchronized (rootMonitor) {
                    return map.remove(key);
                }
            }

            @Override
            public int size() {
                synchronized (rootMonitor) {
                    return map.size();
                }
            }

            @Override
            public @NotNull Collection<V> values() {
                synchronized (rootMonitor) {
                    return map.values();
                }
            }
        }

    private static class SynchronizedCollection<E> implements Collection<E> {
        private final Collection<E> coll;
        private final Object rootMonitor;

        SynchronizedCollection(Collection<E> coll, Object rootMonitor) {
            this.coll = coll;
            this.rootMonitor = rootMonitor;
        }

        @Override
        public boolean add(E e) {
            synchronized (rootMonitor) {
                return coll.add(e);
            }
        }

        @Override
        public boolean addAll(@NotNull Collection<? extends E> c) {
            synchronized (rootMonitor) {
                return coll.addAll(c);
            }
        }

        @Override
        public void clear() {
            synchronized (rootMonitor) {
                coll.clear();
            }
        }

        @Override
        public boolean contains(Object o) {
            synchronized (rootMonitor) {
                return coll.contains(o);
            }
        }

        @Override
        public boolean containsAll(@NotNull Collection<?> c) {
            synchronized (rootMonitor) {
                return coll.containsAll(c);
            }
        }

        @Override
        public boolean isEmpty() {
            synchronized (rootMonitor) {
                return coll.isEmpty();
            }
        }

        @Override
        public @NotNull Iterator<E> iterator() {
            synchronized (rootMonitor) {
                return new SynchronizedIterator<>(coll.iterator(), rootMonitor);
            }
        }

        @Override
        public boolean remove(Object o) {
            synchronized (rootMonitor) {
                return coll.remove(o);
            }
        }

        @Override
        public boolean removeAll(@NotNull Collection<?> c) {
            synchronized (rootMonitor) {
                return coll.removeAll(c);
            }
        }

        @Override
        public boolean retainAll(@NotNull Collection<?> c) {
            synchronized (rootMonitor) {
                return coll.retainAll(c);
            }
        }

        @Override
        public int size() {
            synchronized (rootMonitor) {
                return coll.size();
            }
        }

        @Override
        public Object @NotNull [] toArray() {
            synchronized (rootMonitor) {
                return coll.toArray();
            }
        }

        @Override
        public <T> T @NotNull [] toArray(T @NotNull [] a) {
            synchronized (rootMonitor) {
                return coll.toArray(a);
            }
        }

        @Override
        public boolean removeIf(@NotNull Predicate<? super E> filter) {
            synchronized (rootMonitor) {
                return coll.removeIf(filter);
            }
        }

        @Override
        public void forEach(Consumer<? super E> action) {
            synchronized (rootMonitor) {
                coll.forEach(action);
            }
        }

    }

    private record SynchronizedIterator<E>(Iterator<E> iter, Object rootMonitor) implements Iterator<E> {

        @Override
            public void forEachRemaining(Consumer<? super E> action) {
                synchronized (rootMonitor) {
                    iter.forEachRemaining(action);
                }
            }

            @Override
            public boolean hasNext() {
                synchronized (rootMonitor) {
                    return iter.hasNext();
                }
            }

            @Override
            public E next() {
                synchronized (rootMonitor) {
                    return iter.next();
                }
            }

            @Override
            public void remove() {
                synchronized (rootMonitor) {
                    iter.remove();
                }
            }
        }

    /**
     * The comment layout of this configuration: every read and every write holds the root monitor,
     * and the layouts and list comments it returns do the same.
     */
    private final class SynchronizedCommentLayout implements CommentLayout {
        private @Nullable CommentLayout delegate() {
            return dataHolder.getCommentLayout();
        }

        @Override
        public @Nullable String getComment(@NotNull String key, @NotNull CommentTarget node,
                @NotNull CommentPosition position) {
            synchronized (rootMonitor) {
                CommentLayout layout = delegate();
                return layout == null ? null : layout.getComment(key, node, position);
            }
        }

        @Override
        public @Nullable ListComments getListComments(@NotNull String key) {
            synchronized (rootMonitor) {
                CommentLayout layout = delegate();
                ListComments comments = layout == null ? null : layout.getListComments(key);
                return comments == null ? null : new SynchronizedListComments(comments);
            }
        }

        @Override
        public int getBlankLinesBefore(@NotNull String key) {
            synchronized (rootMonitor) {
                CommentLayout layout = delegate();
                return layout == null ? 0 : layout.getBlankLinesBefore(key);
            }
        }

        @Override
        public @Nullable String getFooterComment() {
            synchronized (rootMonitor) {
                CommentLayout layout = delegate();
                return layout == null ? null : layout.getFooterComment();
            }
        }

        @Override
        public int getBlankLinesBeforeFooter() {
            synchronized (rootMonitor) {
                CommentLayout layout = delegate();
                return layout == null ? 0 : layout.getBlankLinesBeforeFooter();
            }
        }

        @Override
        public boolean isEmpty() {
            synchronized (rootMonitor) {
                CommentLayout layout = delegate();
                return layout == null || layout.isEmpty();
            }
        }

        @Override
        public @Nullable String setComment(@NotNull String key, @NotNull CommentTarget node,
                @NotNull CommentPosition position, @Nullable String comment) {
            synchronized (rootMonitor) {
                CommentLayout layout = delegate();
                return layout == null ? null : layout.setComment(key, node, position, comment);
            }
        }

        @Override
        public @NotNull ListComments getOrCreateListComments(@NotNull String key) {
            synchronized (rootMonitor) {
                CommentLayout layout = delegate();
                if (layout == null) {
                    throw new UnsupportedOperationException(
                            "This configuration has no modifiable comment layout");
                }
                return new SynchronizedListComments(layout.getOrCreateListComments(key));
            }
        }

        @Override
        public @Nullable ListComments removeListComments(@NotNull String key) {
            synchronized (rootMonitor) {
                CommentLayout layout = delegate();
                return layout == null ? null : layout.removeListComments(key);
            }
        }

        @Override
        public void setBlankLinesBefore(@NotNull String key, int count) {
            synchronized (rootMonitor) {
                CommentLayout layout = delegate();
                if (layout != null) {
                    layout.setBlankLinesBefore(key, count);
                }
            }
        }

        @Override
        public @Nullable String setFooterComment(@Nullable String comment) {
            synchronized (rootMonitor) {
                CommentLayout layout = delegate();
                return layout == null ? null : layout.setFooterComment(comment);
            }
        }

        @Override
        public void setBlankLinesBeforeFooter(int count) {
            synchronized (rootMonitor) {
                CommentLayout layout = delegate();
                if (layout != null) {
                    layout.setBlankLinesBeforeFooter(count);
                }
            }
        }

        @Override
        public void removeEntry(@NotNull String key) {
            synchronized (rootMonitor) {
                CommentLayout layout = delegate();
                if (layout != null) {
                    layout.removeEntry(key);
                }
            }
        }

        @Override
        public void clearEntries() {
            synchronized (rootMonitor) {
                CommentLayout layout = delegate();
                if (layout != null) {
                    layout.clearEntries();
                }
            }
        }

        @Override
        public void clear() {
            synchronized (rootMonitor) {
                CommentLayout layout = delegate();
                if (layout != null) {
                    layout.clear();
                }
            }
        }
    }

    /** The comments of the items of one list, read and written under the root monitor. */
    private final class SynchronizedListComments implements ListComments {
        private final ListComments delegate;

        private SynchronizedListComments(ListComments delegate) {
            this.delegate = delegate;
        }

        @Override
        public @Nullable String getAbove(int index) {
            synchronized (rootMonitor) {
                return delegate.getAbove(index);
            }
        }

        @Override
        public @Nullable String getInline(int index) {
            synchronized (rootMonitor) {
                return delegate.getInline(index);
            }
        }

        @Override
        public @NotNull SortedSet<Integer> indices() {
            synchronized (rootMonitor) {
                return delegate.indices();
            }
        }

        @Override
        public @Nullable UnmodifiableListComments.ListFingerprint getFingerprint() {
            synchronized (rootMonitor) {
                return delegate.getFingerprint();
            }
        }

        @Override
        public boolean isEmpty() {
            synchronized (rootMonitor) {
                return delegate.isEmpty();
            }
        }

        @Override
        public @Nullable String setAbove(int index, @Nullable String comment) {
            synchronized (rootMonitor) {
                return delegate.setAbove(index, comment);
            }
        }

        @Override
        public @Nullable String setInline(int index, @Nullable String comment) {
            synchronized (rootMonitor) {
                return delegate.setInline(index, comment);
            }
        }

        @Override
        public void setFingerprint(@Nullable UnmodifiableListComments.ListFingerprint fingerprint) {
            synchronized (rootMonitor) {
                delegate.setFingerprint(fingerprint);
            }
        }

        @Override
        public void clear() {
            synchronized (rootMonitor) {
                delegate.clear();
            }
        }
    }

    private static final class SynchronizedSet<E> extends SynchronizedCollection<E> implements Set<E> {
        SynchronizedSet(Set<E> coll, Object rootMonitor) {
            super(coll, rootMonitor);
        }
    }

}
