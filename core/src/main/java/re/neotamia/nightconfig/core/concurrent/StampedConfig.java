package re.neotamia.nightconfig.core.concurrent;

import static re.neotamia.nightconfig.core.NullObject.NULL_OBJECT;

import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.StampedLock;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.AbstractCommentedConfig;
import re.neotamia.nightconfig.core.AbstractConfig;
import re.neotamia.nightconfig.core.CommentLayout;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.ConfigFormat;
import re.neotamia.nightconfig.core.InMemoryCommentedFormat;
import re.neotamia.nightconfig.core.IncompatibleIntermediaryLevelException;
import re.neotamia.nightconfig.core.SimpleCommentLayout;
import re.neotamia.nightconfig.core.UnmodifiableCommentLayout;
import re.neotamia.nightconfig.core.UnmodifiableCommentedConfig;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.SerdeContext;
import re.neotamia.nightconfig.core.utils.TransformingSet;

/**
 * A thread-safe configuration based on a {@link StampedLock}.
 * <p>
 * Unlike {@link SynchronizedConfig}, {@code StampedConfig} allows multiple concurrent reads.
 * It should also perform better under contention.
 * <p>
 * An operation that takes another StampedConfig as argument ({@code putAll}, {@code removeAll},
 * {@code putAllComments}, {@code equals}) reads it under its own lock, released before this
 * config is locked: two configs given to each other on two threads cannot deadlock. Inside a
 * bulk operation, this config stays locked while the argument is read: do not give each other
 * two configs in bulk operations that run at the same time.
 */
public final class StampedConfig implements ConcurrentCommentedConfig {

    private final ConfigFormat<?> configFormat;
    private final Supplier<Map<String, Object>> mapSupplier;
    private Map<String, Object> values;
    private Map<String, String> comments;
    private String headerComment = null;
    private final AtomicReference<CommentLayout> commentLayout = new AtomicReference<>();
    private SerdeContext serdeContext;

    private final StampedLock lock = new StampedLock();

    /** current state for reasonable deadlock prevention */
    private final ThreadLocal<ThreadConfigState> state = ThreadLocal.withInitial(() -> ThreadConfigState.NORMAL);

    // BEWARE: StampedLock does not support reentrant locking

	@SuppressWarnings("deprecation")
    public StampedConfig() {
        this(InMemoryCommentedFormat.defaultInstance(), Config.getDefaultMapCreator(false));
    }

    @SuppressWarnings({ "unchecked", "rawtypes" })
    public StampedConfig(ConfigFormat<?> configFormat, Supplier<Map<String, Object>> mapSupplier) {
        this.configFormat = configFormat;
        this.mapSupplier = mapSupplier;
        this.values = mapSupplier.get();
        this.comments = (Map) mapSupplier.get();
    }

    StampedConfig(ConfigFormat<?> configFormat, Supplier<Map<String, Object>> mapSupplier, Map<String, Object> values, Map<String, String> comments) {
        this.configFormat = configFormat;
        this.mapSupplier = mapSupplier;
        this.values = values;
        this.comments = comments;
    }

    // ----- specific -----
    /**
     * Atomically replaces the content of this config by the content of the specified config.
     * The specified config cannot be used anymore after this operation.
     *
     * @param newContent the new content (cannot be used anymore after this)
     * @throws IllegalArgumentException if {@code newContent} is this config
     * @throws IllegalStateException if {@code newContent} has already been consumed
     */
    public void replaceContentBy(StampedConfig newContent) {
        if (newContent == this) {
            // the write lock would be taken twice, and StampedLock is not reentrant
            throw new IllegalArgumentException("I cannot replace my content by myself.");
        }
        checkStateForNormalOp();
        newContent.checkStateForNormalOp();
        while (true) {
            long stamp = lock.writeLock();
            // never wait for the other config while holding this one: a thread locking them in the
            // other order, a parent then its child for instance, would wait for this one
            long otherVS = newContent.lock.tryWriteLock();
            if (otherVS == 0L) {
                lock.unlockWrite(stamp);
                newContent.lock.unlockWrite(newContent.lock.writeLock());
                continue;
            }
            try {
                // a consumed config has no maps left to copy: fail before this config is modified
                newContent.checkNotConsumed();
                this.values = newContent.values;
                this.comments = newContent.comments;
                this.headerComment = newContent.headerComment;
                this.commentLayout.set(newContent.commentLayout.get());
                newContent.values = null;
                newContent.comments = null;
                newContent.headerComment = null;
                newContent.commentLayout.set(null);
                return;
            } finally {
                newContent.lock.unlockWrite(otherVS);
                lock.unlockWrite(stamp);
            }
        }
    }

    /**
     * Atomically replaces the content of this config by the content of the specified accumulator.
     * The accumulator cannot be used anymore after this operation.
     *
     * @param newContent the new content (cannot be used anymore after this)
     */
    public void replaceContentBy(Accumulator newContent) {
        checkStateForNormalOp();
        long stamp = lock.writeLock();
        try {
            newContent.prepareReplacement();
            this.values = newContent.values();
            this.comments = newContent.comments();
            this.headerComment = newContent.getHeaderComment();
            // the accumulator is not thread-safe: its layout is copied into concurrent maps
            this.commentLayout.set(SimpleCommentLayout.copyOf(newContent, true));
            newContent.invalidate();
        } finally {
            lock.unlockWrite(stamp);
        }
    }

    /**
     * Creates a new accumulator with the same {@code Supplier<Map>} and {@link ConfigFormat} as this config.
     * See {@link Accumulator} for more information.
     */
    public Accumulator newAccumulator() {
        return new Accumulator(configFormat, mapSupplier);
    }

    /**
     * Creates a deep copy of this config into an {@link Accumulator}.
     *
     * @return a deep copy
     */
    public Accumulator newAccumulatorCopy() {
        return (Accumulator) copyValueInAccumulator(this);
    }

    @SuppressWarnings({ "unchecked", "rawtypes" })
    private Object copyValueInAccumulator(Object v) {
        if (v instanceof StampedConfig stamped) {
            stamped.checkStateForNormalOp();

            // lock the config and copy the values and comments
            long stamp = stamped.lock.readLock();
            try {
                // checked under the lock: a concurrent replaceContentBy could consume it in between
                stamped.checkNotConsumed();
                Map<String, Object> valuesCopy = mapSupplier.get();
                valuesCopy.putAll(stamped.values);
                valuesCopy.replaceAll((k, w) -> copyValueInAccumulator(w));

                Map<String, String> commentsCopy = (Map) mapSupplier.get();
                commentsCopy.putAll(stamped.comments);
                Accumulator accumulator = new Accumulator(valuesCopy, commentsCopy, mapSupplier,
                        configFormat);
                if (stamped.headerComment != null) {
                    accumulator.setHeaderComment(stamped.headerComment);
                }
                accumulator.copyCommentLayoutFrom(stamped);
                return accumulator;
            } finally {
                stamped.lock.unlockRead(stamp);
            }

        } else if (v instanceof List) {
            List<Object> l = (List<Object>) v;
            List<Object> copy = new ArrayList<>(l);
            copy.replaceAll(this::copyValueInAccumulator);
            return copy;
        } else {
            return v;
        }
    }

    /**
     * A CommentedConfig that allows to quickly accumulate values before a {@link #replaceContentBy(Accumulator)}.
     * It is NOT thread-safe.
     * <p>
     * Example:
     *
     * <pre>
     * {@code
     * StampedConfig config = new StampedConfig(configFormat, mapSupplier);
     * Accumulator acc = config.newAccumulator();
     *
     * // parse a file into the accumulator, the StampedConfig is not locked
     * configParser.parse(file, acc);
     *
     * // atomically replace the config's content with the accumulator's
     * config.replaceContentBy(acc);
     * }
     * </pre>
     */
    public static final class Accumulator extends AbstractCommentedConfig {
        // Seamlessly mirrors the values and comments. This StampedConfig is backed by the same maps
        // as the Accumulator, but access to the maps are unsynchronized to make the Accumulator fast.
        // When the Accumulator is done, the mirror is used to get the right structure
        // (all subconfigs of a StampedConfig must be StampedConfig too).
        private final StampedConfig mirror;
        private boolean valid = true;

        Accumulator(Map<String, Object> values, Map<String, String> comments, Supplier<Map<String, Object>> mapSupplier, ConfigFormat<?> configFormat) {
            super(values, comments);
            this.mirror = new StampedConfig(configFormat, mapSupplier, values, comments);
        }

        Accumulator(ConfigFormat<?> configFormat, Supplier<Map<String, Object>> mapSupplier) {
            super(mapSupplier);
            this.mirror = new StampedConfig(configFormat, mapSupplier, map, commentMap);
        }

        // public static Accumulator inMemoryUniversal() {
        // return new Accumulator(InMemoryCommentedFormat.defaultInstance(), Config.getDefaultMapCreator(false));
        // }

        private void checkValid() {
            if (!valid) {
                throw new IllegalStateException("This StampedConfig.Accumulator is no longer valid after a call to replaceContentBy().");
            }
        }

        void invalidate() {
            valid = false;
        }

        Map<String, Object> values() {
            return map;
        }

        Map<String, String> comments() {
            return commentMap;
        }

        /** Copies the comment layout of the given configuration into this accumulator. */
        void copyCommentLayoutFrom(StampedConfig source) {
            // the caller holds the read lock of the source: entrySet() would take it again, and
            // a StampedLock is not reentrant
            replaceCommentLayout(source.getCommentLayout(), source.values.keySet());
        }

        Supplier<Map<String, Object>> mapSupplier() {
            return mapCreator;
        }

        /** Replaces all sub-configurations by their StampedConfig mirrors. */
        void prepareReplacement() {
            checkValid();
            map.replaceAll((k, v) -> replaceValue(v));
        }

        private Object replaceValue(Object v) {
            if (v instanceof Accumulator acc) {
                acc.prepareReplacement();
                // the accumulator is not thread-safe: its layout is copied into concurrent maps
                acc.mirror.commentLayout.set(SimpleCommentLayout.copyOf(acc, true));
                return acc.mirror;
            } else if (v instanceof UnmodifiableConfig) {
                throw new IllegalStateException("Invalid sub-configuration of type "
                        + v.getClass().getSimpleName()
                        + " in the Accumulator. Sub-configurations must always be created with createSubConfig().");
            } else if (v instanceof List<?> l) {
                List<Object> newList = new ArrayList<>(l);
                newList.replaceAll(this::replaceValue);
                return newList;
            } else {
                return v;
            }
        }

        @Override
        public AbstractCommentedConfig clone() {
            Accumulator copy = new Accumulator(configFormat(), mapCreator);
            copy.map.putAll(this.map);
            copy.copyCommentsFrom(this);
            return copy;
        }

        @Override
        public CommentedConfig createSubConfig() {
            return new Accumulator(configFormat(), mapCreator);
        }

        @Override
        public ConfigFormat<?> configFormat() {
            checkValid();
            return mirror.configFormat();
        }
    }

    // ----- internal -----
    // The helpers below take the config, not its map: the map is read under the lock, so that a
    // config consumed by replaceContentBy on another thread fails with an IllegalStateException.
    private static final Function<StampedConfig, Map<String, Object>> VALUES = c -> c.values;
    private static final Function<StampedConfig, Map<String, String>> COMMENTS = c -> c.comments;

    private static <V> V mapLockGet(StampedConfig config,
            Function<StampedConfig, Map<String, V>> maps, String key) {
        long stamp = config.lock.tryOptimisticRead();
        Map<String, V> map = maps.apply(config);
        V value = map == null ? null : map.get(key);
        if (map == null || !config.lock.validate(stamp)) {
            // optimistic read failed, use a full lock
            config.checkStateForNormalOp(); // if in bulk, that's a mistake from the library user
            stamp = config.lock.readLock();
            try {
                config.checkNotConsumed();
                value = maps.apply(config).get(key);
            } finally {
                config.lock.unlockRead(stamp);
            }
        } else {
            assert config.state.get() == ThreadConfigState.NORMAL : "invalid state "
                    + config.state.get() + " are you using bulk operations / iterators properly?";
        }
        return value;
    }

    private static <V> boolean mapLockContains(StampedConfig config,
            Function<StampedConfig, Map<String, V>> maps, String key) {
        // try optimistic read first
        long stamp = config.lock.tryOptimisticRead();
        Map<String, V> map = maps.apply(config);
        boolean contains = map != null && map.containsKey(key);
        if (map == null || !config.lock.validate(stamp)) {
            // optimistic read failed, use a full lock
            config.checkStateForNormalOp(); // if in bulk, that's a mistake from the library user
            stamp = config.lock.readLock();
            try {
                config.checkNotConsumed();
                contains = maps.apply(config).containsKey(key);
            } finally {
                config.lock.unlockRead(stamp);
            }
        }
        assert config.state.get() == ThreadConfigState.NORMAL : "invalid state "
                + config.state.get() + " are you using bulk operations / iterators properly?";

        return contains;
    }

    /**
     * Removes an entry of the given configuration and the layout stored for it, in one write lock.
     */
    private static Object mapLockRemoveEntry(StampedConfig config, String key) {
        long stamp = config.lock.tryWriteLock();
        if (stamp == 0) {
            config.checkStateForNormalOp();
            stamp = config.lock.writeLock();
        }
        try {
            config.checkNotConsumed();
            return removeEntryAndLayout(config, key);
        } finally {
            config.lock.unlockWrite(stamp);
        }
    }

    private static long lockForEntryWrite(StampedConfig config) {
        long stamp = config.lock.tryWriteLock();
        if (stamp == 0) {
            config.checkStateForNormalOp();
            stamp = config.lock.writeLock();
        }
        assert config.state.get() == ThreadConfigState.NORMAL : "invalid state "
                + config.state.get() + " are you using bulk operations / iterators properly?";
        return stamp;
    }

    private static <V> V mapLockRemove(StampedConfig config,
            Function<StampedConfig, Map<String, V>> maps, String key) {
        long stamp = lockForEntryWrite(config);
        try {
            config.checkNotConsumed();
            return maps.apply(config).remove(key);
        } finally {
            config.lock.unlockWrite(stamp);
        }
    }

    private static <V> V mapLockPut(StampedConfig config,
            Function<StampedConfig, Map<String, V>> maps, String key, V value) {
        long stamp = lockForEntryWrite(config);
        try {
            config.checkNotConsumed();
            return maps.apply(config).put(key, value);
        } finally {
            config.lock.unlockWrite(stamp);
        }
    }

    private static <V> V mapLockPutIfAbsent(StampedConfig config,
            Function<StampedConfig, Map<String, V>> maps, String key, V value) {
        long stamp = lockForEntryWrite(config);
        try {
            config.checkNotConsumed();
            return maps.apply(config).putIfAbsent(key, value);
        } finally {
            config.lock.unlockWrite(stamp);
        }
    }

    /** Finds an existing subconfig with the given path (for example "a.subconfig"). */
    private StampedConfig getExistingConfig(List<String> configPath, boolean failIfIncompatibleLevel) {
        // optimization: no recursion here
        StampedConfig current = this;
        for (String key : configPath) {
            Object level = mapLockGet(current, VALUES, key);
            if (level == null) {
                // missing intermediary level: stop
                return null;
            } else if (level instanceof StampedConfig) {
                current = (StampedConfig) level;
            } else {
                // impossible to go further: what should have been a subconfig is another type of value
                if (failIfIncompatibleLevel) {
                    throw new IncompatibleIntermediaryLevelException(
                            "Cannot get entry with parent path " + configPath
                                    + " because of an incompatible intermediary value of type: "
                                    + level.getClass());
                } else {
                    return null;
                }
            }
        }
        return current;
    }

    /** Finds a subconfig with the given path (for example "a.subconfig"), creates it if it does not exist yet. */
    private StampedConfig getOrCreateConfig(List<String> configPath) {
        assert state.get() == ThreadConfigState.NORMAL : "invalid state " + state.get()
                + " are you using bulk operations / iterators properly?";

        // optimization: no recursion here
        StampedConfig current = this;
        for (String key : configPath) {
            Object level = getOrCreateLevel(current, key);
            if (level instanceof StampedConfig) {
                current = (StampedConfig) level;
            } else {
                // Impossible to go further: what should have been a subconfig is another
                // type of value.
                throw new IncompatibleIntermediaryLevelException(
                        "Cannot get/create entry with parent path "
                                + configPath
                                + " because of an incompatible intermediary value of type: "
                                + level.getClass());
            }
        }
        return current;
    }

    /**
     * Returns the value stored at {@code key} in {@code config}, or inserts a new subconfig
     * there and returns it if the key is absent.
     */
    private Object getOrCreateLevel(StampedConfig config, String key) {
        StampedLock lock = config.lock;
        // an optimistic read first, the level usually exists already
        Object level = mapLockGet(config, VALUES, key);
        if (level != null) {
            return level;
        }

        // Create the missing level. No read lock is held here: StampedLock is not reentrant, so
        // waiting for the write lock while holding a read lock would wait for ourselves.
        long stamp = lock.tryWriteLock();
        if (stamp == 0) {
            config.checkStateForNormalOp();
            stamp = lock.writeLock();
        }
        try {
            // a config consumed by replaceContentBy since it was read has no map left
            config.checkNotConsumed();
            // Another thread may have created the level since we read it: keep that one,
            // replacing it would lose the values written into it.
            level = config.values.get(key);
            if (level == null) {
                level = createSubConfig();
                config.values.put(key, level);
            }
            return level;
        } finally {
            lock.unlockWrite(stamp);
        }
    }

    // ----- Config -----

    @Override
    public int size() {
        checkNotConsumed();
        long stamp = lock.tryOptimisticRead();
        Map<String, Object> map = values;
        int size = map == null ? 0 : map.size();

        if (map == null || !lock.validate(stamp)) {
            checkStateForNormalOp();
            stamp = lock.readLock();
            try {
                // consumed by replaceContentBy on another thread since the first check
                checkNotConsumed();
                size = values.size();
            } finally {
                lock.unlockRead(stamp);
            }
        }
        return size;
    }

    @Override
    public StampedConfig createSubConfig() {
        return new StampedConfig(configFormat, mapSupplier);
    }

    @Override
    public ConfigFormat<?> configFormat() {
        return configFormat;
    }

    @Override
    public Map<String, Object> valueMap() {
		return new ValueMap(this);
    }

    @Override
    public void clear() {
        checkNotConsumed();
        long stamp = lock.tryWriteLock();
        if (stamp == 0) {
            checkStateForNormalOp();
            stamp = lock.writeLock();
        }
        try {
            values.clear();
            CommentLayout layout = peekCommentLayout();
            if (layout != null) {
                layout.clearEntries();
            }
        } finally {
            lock.unlockWrite(stamp);
        }
    }

    @SuppressWarnings("unchecked")
    @Override
    public <T> T getRaw(@NotNull List<String> path) {
        checkNotConsumed();
        switch (path.size()) {
            case 0:
                throw new IllegalArgumentException("empty entry path");
            case 1:
                return (T) mapLockGet(this, VALUES, path.getFirst());
            default:
                int lastIndex = path.size() - 1;
                List<String> parentPath = path.subList(0, lastIndex);
                StampedConfig parent = getExistingConfig(parentPath, false);
                if (parent == null) {
                    return null;
                }
                return (T) mapLockGet(parent, VALUES, path.get(lastIndex));
        }
    }

    @Override
    public boolean contains(@NotNull List<String> path) {
        checkNotConsumed();
        switch (path.size()) {
            case 0:
                throw new IllegalArgumentException("empty entry path");
            case 1:
                return mapLockContains(this, VALUES, path.getFirst());
            default: {
                int lastIndex = path.size() - 1;
                List<String> parentPath = path.subList(0, lastIndex);
                StampedConfig parent = getExistingConfig(parentPath, false);
                return parent != null && mapLockContains(parent, VALUES, path.get(lastIndex));
            }
        }
    }

    @Override
    public boolean add(List<String> path, Object value) {
        checkNotConsumed();
        Object nnValue = (value == null) ? NULL_OBJECT : value;
        switch (path.size()) {
            case 0:
                throw new IllegalArgumentException("empty entry path");
            case 1:
                return mapLockPutIfAbsent(this, VALUES, path.getFirst(), nnValue) == null;
            default: {
                int lastIndex = path.size() - 1;
                List<String> parentPath = path.subList(0, lastIndex);
                StampedConfig parent = getOrCreateConfig(parentPath);
                Object prev = mapLockPutIfAbsent(parent, VALUES, path.get(lastIndex), nnValue);
                return prev == null;
            }
        }
    }

    @SuppressWarnings("unchecked")
    @Override
    public <T> T remove(List<String> path) {
        checkNotConsumed();
        switch (path.size()) {
            case 0:
                throw new IllegalArgumentException("empty entry path");
            case 1:
                return (T) mapLockRemoveEntry(this, path.getFirst());
            default: {
                int lastIndex = path.size() - 1;
                List<String> parentPath = path.subList(0, lastIndex);
                StampedConfig parent = getExistingConfig(parentPath, false);
                if (parent == null) {
                    return null;
                }
                return (T) mapLockRemoveEntry(parent, path.get(lastIndex));
            }
        }
    }

    @SuppressWarnings("unchecked")
    @Override
    public <T> T set(List<String> path, Object value) {
        checkNotConsumed();
        Object nnValue = (value == null) ? NULL_OBJECT : value;
        switch (path.size()) {
            case 0:
                throw new IllegalArgumentException("empty entry path");
            case 1:
                return (T) mapLockPut(this, VALUES, path.getFirst(), nnValue);
            default: {
                int lastIndex = path.size() - 1;
                List<String> parentPath = path.subList(0, lastIndex);
                StampedConfig parent = getOrCreateConfig(parentPath);
                return (T) mapLockPut(parent, VALUES, path.get(lastIndex),
                        nnValue);
            }
        }
    }

    /** Convert all sub-configurations to StampedConfigs. */
    private void convertSubConfigs(Config c) {
        if (c instanceof AbstractConfig conf) {
            try {
            	conf.valueMap().replaceAll((k, v) -> convertValue(v));
			} catch (UnsupportedOperationException ex) {
				// valueMap() is not supported, use entrySet() instead
				conf.entrySet().forEach(entry -> entry.setValue(convertValue(entry.getRawValue())));
			}
        } else {
            for (Config.Entry entry : c.entrySet()) {
                Object value = entry.getRawValue();
                Object converted = convertValue(value);
                if (value != converted) {
                    entry.setValue(converted);
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    private Object convertValue(Object v) {
        if (v instanceof StampedConfig) {
            return v;
        } else if (v instanceof Config c) {
            // a copy, whose sub-configs are converted as they are copied: the config converted is
            // left as it is, it may be the sub-config of a source that cannot be changed
            StampedConfig converted = createSubConfig();
            for (UnmodifiableConfig.Entry entry : c.entrySet()) {
                converted.values.put(entry.getKey(), convertValue(entry.getRawValue()));
            }
			if (c instanceof CommentedConfig) {
				converted.putAllComments((CommentedConfig)c);
				converted.commentLayout.set(SimpleCommentLayout.copyOf((CommentedConfig) c,
						true));
			}
            return converted;
        } else if (v instanceof List) {
            // a new list, only if an element is converted: the list of the source may be
            // immutable, or read under a read lock only
            List<Object> l = (List<Object>) v;
            List<Object> converted = null;
            for (int i = 0; i < l.size(); i++) {
                Object element = l.get(i);
                Object convertedElement = convertValue(element);
                if (converted == null && convertedElement != element) {
                    converted = new ArrayList<>(l.subList(0, i));
                }
                if (converted != null) {
                    converted.add(convertedElement);
                }
            }
            return converted == null ? l : converted;
        } else {
            return v;
        }
    }

    @Override
    public void putAll(UnmodifiableConfig other) {
        checkNotConsumed();
        if (other == this) {
            throw new IllegalArgumentException("I cannot putAll() into myself.");
        }
        // read the source before locking this config: the two locks are never held together
        Map<String, Object> entries = entriesOf(other);
        long stamp = lock.tryWriteLock();
        if (stamp == 0) {
            checkStateForNormalOp();
            stamp = lock.writeLock();
        }
        try {
            checkNotConsumed();
            this.values.putAll(entries);
        } finally {
            lock.unlockWrite(stamp);
        }
    }

    /** Performs {@code this.putAll(other)}, assuming that the proper lock is held. */
    private void unsafePutAll(UnmodifiableConfig other) {
        if (other == this) {
            throw new IllegalArgumentException("I cannot putAll() into myself.");
        }
        this.values.putAll(entriesOf(other));
    }

    /**
     * Reads the entries of a config, a StampedConfig under its read lock, in its order. The
     * sub-configs of a config of another kind are converted to StampedConfigs.
     */
    private Map<String, Object> entriesOf(UnmodifiableConfig other) {
        Map<String, Object> entries = new LinkedHashMap<>();
        if (other instanceof StampedConfig stamped) {
            // readLock() waits behind a queued writer of the source, where tryReadLock() would pass it
            stamped.checkStateForNormalOp(); // catch misuse, especially for other == this
            long stamp = stamped.lock.readLock();
            try {
                stamped.checkNotConsumed();
                entries.putAll(stamped.values);
            } finally {
                stamped.lock.unlockRead(stamp);
            }
        } else if (other instanceof Config config) {
            // Danger: we may insert subconfigs that are not StampedConfig! convert them
            convertSubConfigs(config);
            other.entrySet().forEach(entry -> entries.put(entry.getKey(), entry.getRawValue()));
        } else {
            // an unmodifiable config, the view of a bulk read for instance, cannot be converted in
            // place: its values are converted as they are copied
            other.entrySet().forEach(
                    entry -> entries.put(entry.getKey(), convertValue(entry.getRawValue())));
        }
        return entries;
    }

    /** Performs {@code this.removeAll(other)}, assuming that the proper lock is held. */
    private void unsafeRemoveAll(UnmodifiableConfig other) {
        if (other == this) {
            throw new IllegalArgumentException("I cannot removeAll() from myself.");
        }
        removeEntriesAndLayout(keysOf(other));
    }

    /** Reads the keys of a config, a StampedConfig under its read lock. */
    private static List<String> keysOf(UnmodifiableConfig other) {
        if (other instanceof StampedConfig stamped) {
            // readLock() waits behind a queued writer of the source, where tryReadLock() would pass it
            stamped.checkStateForNormalOp(); // catch misuse, especially for other == this
            long stamp = stamped.lock.readLock();
            try {
                stamped.checkNotConsumed();
                return new ArrayList<>(stamped.values.keySet());
            } finally {
                stamped.lock.unlockRead(stamp);
            }
        }
        try {
            return new ArrayList<>(other.valueMap().keySet());
        } catch (UnsupportedOperationException ex) {
            List<String> keys = new ArrayList<>();
            for (UnmodifiableConfig.Entry entry : other.entrySet()) {
                keys.add(entry.getKey());
            }
            return keys;
        }
    }

    /**
     * Removes the given keys from this configuration, with the layout stored for them.
     */
    private void removeEntriesAndLayout(Collection<String> keys) {
        for (String key : keys) {
            if (this.values.containsKey(key)) {
                removeEntryAndLayout(this, key);
            }
        }
    }

    /**
     * Removes an entry and the layout stored for it, assuming that the proper lock is held.
     */
    private static Object removeEntryAndLayout(StampedConfig config, String key) {
        CommentLayout layout = config.peekCommentLayout();
        if (layout != null) {
            layout.removeEntry(key);
        }
        return config.values.remove(key);
    }

    @Override
    public void removeAll(UnmodifiableConfig other) {
        checkNotConsumed();
        if (other == this) {
            throw new IllegalArgumentException("I cannot removeAll() from myself.");
        }
        // read the keys before locking this config: the two locks are never held together
        List<String> keys = keysOf(other);
        long stamp = lock.tryWriteLock();
        if (stamp == 0) {
            checkStateForNormalOp();
            stamp = lock.writeLock();
        }
        try {
            checkNotConsumed();
            removeEntriesAndLayout(keys);
        } finally {
            lock.unlockWrite(stamp);
        }
    }

    @Override
    public void setSerdeContext(@Nullable SerdeContext ctx) {
        this.serdeContext = ctx;
    }

    @Override
    public @Nullable SerdeContext getSerdeContext() {
        return this.serdeContext;
    }

    // ----- CommentedConfig -----

    @Override
    public void clearComments() {
        checkStateForNormalOp();
        bulkCommentedUpdate(CommentedConfig::clearComments);
    }

    @Override
    public @Nullable String removeHeaderComment() {
        long stamp = lock.tryWriteLock();
        if (stamp == 0) {
            checkStateForNormalOp();
            stamp = lock.writeLock();
        }
        try {
            String prev = headerComment;
            headerComment = null;
            return prev;
        } finally {
            lock.unlockWrite(stamp);
        }
    }

    @Override
    public String removeComment(List<String> path) {
        checkNotConsumed();
        switch (path.size()) {
            case 0:
                throw new IllegalArgumentException("empty entry path");
            case 1:
                return mapLockRemove(this, COMMENTS, path.getFirst());
            default: {
                int lastIndex = path.size() - 1;
                List<String> parentPath = path.subList(0, lastIndex);
                StampedConfig parent = getExistingConfig(parentPath, false);
                if (parent == null) {
                    return null;
                }
                return mapLockRemove(parent, COMMENTS, path.get(lastIndex));
            }
        }
    }

    @Override
    public @Nullable String setHeaderComment(@NotNull String comment) {
        long stamp = lock.tryWriteLock();
        if (stamp == 0) {
            checkStateForNormalOp();
            stamp = lock.writeLock();
        }
        try {
            String old = headerComment;
            headerComment = comment;
            return old;
        } finally {
            lock.unlockWrite(stamp);
        }
    }

    @Override
    public String setComment(List<String> path, String value) {
        checkNotConsumed();
        switch (path.size()) {
            case 0:
                throw new IllegalArgumentException("empty entry path");
            case 1:
                return mapLockPut(this, COMMENTS, path.getFirst(), value);
            default: {
                int lastIndex = path.size() - 1;
                List<String> parentPath = path.subList(0, lastIndex);
                StampedConfig parent = getOrCreateConfig(parentPath);
                return mapLockPut(parent, COMMENTS, path.get(lastIndex), value);
            }
        }
    }

    @Override
    public boolean containsComment(List<String> path) {
        checkNotConsumed();
        switch (path.size()) {
            case 0:
                throw new IllegalArgumentException("empty entry path");
            case 1:
                return mapLockContains(this, COMMENTS, path.getFirst());
            default: {
                int lastIndex = path.size() - 1;
                List<String> parentPath = path.subList(0, lastIndex);
                StampedConfig parent = getExistingConfig(parentPath, false);
                return parent != null
                        && mapLockContains(parent, COMMENTS,
                                path.get(lastIndex));
            }
        }
    }

    @Override
    public @Nullable String getHeaderComment() {
        long stamp = lock.tryOptimisticRead();
        String comment = headerComment;
        if (!lock.validate(stamp)) {
            checkStateForNormalOp();
            stamp = lock.readLock();
            try {
                comment = headerComment;
            } finally {
                lock.unlockRead(stamp);
            }
        }
        return comment;
    }

    @Override
    public @NotNull CommentLayout getCommentLayout() {
        CommentLayout layout = commentLayout.get();
        if (layout == null) {
            CommentLayout created = new SimpleCommentLayout(true);
            layout = commentLayout.compareAndSet(null, created) ? created : commentLayout.get();
        }
        return layout;
    }

    /**
     * Returns the layout of this section when it exists already, without creating one.
     */
    private @Nullable CommentLayout peekCommentLayout() {
        return commentLayout.get();
    }

    @Override
    public String getComment(List<String> path) {
        checkNotConsumed();
        switch (path.size()) {
            case 0:
                throw new IllegalArgumentException("empty entry path");
            case 1:
                return mapLockGet(this, COMMENTS, path.getFirst());
            default:
                int lastIndex = path.size() - 1;
                List<String> parentPath = path.subList(0, lastIndex);
                StampedConfig parent = getExistingConfig(parentPath, false);
                if (parent == null) {
                    return null;
                }
                return mapLockGet(parent, COMMENTS, path.get(lastIndex));
        }
    }

    @Override
    public Map<String, String> commentMap() {
        // TODO?
        throw new UnsupportedOperationException("StampedConfig does not support commentMap() yet, please use entrySet() instead.");
    }

    /**
     * {@inheritDoc}
     * <p>
     * The comments of the source are read first, each config of the source locked on its own, then
     * written: the copy is not a snapshot of the whole source taken at once, and a comment set in
     * a config that the source and this config share, between the read and the write, can be
     * overwritten.
     */
    @Override
    public void putAllComments(UnmodifiableCommentedConfig other) {
        if (other == this) {
            throw new IllegalArgumentException("I cannot putAllComments() into myself.");
        }
        checkNotConsumed();
        // read the comments first, so that no lock of the source is held while this config is
        // written, and a source that cannot be read fails before any comment is copied
        Map<String, CommentNode> comments = commentTree(other, Collections.newSetFromMap(new IdentityHashMap<>()));
        applyComments(comments, false);
    }

    @Override
    public void putAllComments(Map<String, CommentNode> comments) {
        checkNotConsumed();
        applyComments(comments, false);
    }

    /**
     * Reads the comments of a config and of its sub-configs, each StampedConfig locked on its
     * own, never two at once.
     *
     * @param visiting the configs on the path to this one: a config that contains itself is read
     *                 once
     */
    private static Map<String, CommentNode> commentTree(UnmodifiableCommentedConfig source,
            Set<Object> visiting) {
        Map<String, String> comments = new HashMap<>();
        Map<String, UnmodifiableCommentedConfig> subConfigs = new HashMap<>();
        if (source instanceof StampedConfig stamped) {
            long stamp = stamped.lock.tryReadLock();
            if (stamp == 0) {
                stamped.checkStateForNormalOp();
                stamp = stamped.lock.readLock();
            }
            try {
                stamped.checkNotConsumed();
                comments.putAll(stamped.comments);
                // all the sub-configs of a StampedConfig are StampedConfigs
                stamped.values.forEach((key, value) -> {
                    if (value instanceof StampedConfig sub) {
                        subConfigs.put(key, sub);
                    }
                });
            } finally {
                stamped.lock.unlockRead(stamp);
            }
        } else {
            boolean commentMapRead;
            try {
                // the comment map also holds the comments of keys without a value
                comments.putAll(source.commentMap());
                commentMapRead = true;
            } catch (UnsupportedOperationException ex) {
                commentMapRead = false;
            }
            for (UnmodifiableCommentedConfig.Entry entry : source.entrySet()) {
                String comment = commentMapRead ? null : entry.getComment();
                if (comment != null) {
                    comments.put(entry.getKey(), comment);
                }
                if (entry.getRawValue() instanceof UnmodifiableCommentedConfig sub) {
                    subConfigs.put(entry.getKey(), sub);
                }
            }
        }

        visiting.add(source);
        Map<String, CommentNode> tree = new HashMap<>();
        try {
            comments.forEach((key, comment) -> {
                if (comment != null) {
                    tree.put(key, new CommentNode(comment, null));
                }
            });
            subConfigs.forEach((key, sub) -> {
                if (visiting.contains(sub)) {
                    return;
                }
                Map<String, CommentNode> children = commentTree(sub, visiting);
                CommentNode node = tree.get(key);
                tree.put(key, new CommentNode(node == null ? null : node.comment(), children));
            });
        } finally {
            visiting.remove(source);
        }
        return tree;
    }

    /**
     * Puts the comments of a tree into this config and into its sub-configs. Every config written
     * is locked first, from this one down, and checked: one that is consumed, or that this thread
     * cannot lock, fails before any comment is written.
     *
     * @param thisLocked whether this config is already write-locked, by a bulk operation
     */
    private void applyComments(Map<String, CommentNode> tree, boolean thisLocked) {
        Map<StampedConfig, Long> locked = new IdentityHashMap<>();
        List<Map.Entry<StampedConfig, Map<String, CommentNode>>> writes = new ArrayList<>();
        try {
            if (!thisLocked) {
                locked.put(this, lockForCommentWrite(this));
                checkNotConsumed();
            } else {
                locked.put(this, 0L);
            }
            StampedConfig contended;
            while ((contended = collectCommentWrites(this, tree, locked, writes)) != null) {
                // never wait for a config while holding its siblings: release them, wait, retry
                long thisStamp = locked.get(this);
                locked.forEach((config, stamp) -> {
                    if (config != this) {
                        config.lock.unlockWrite(stamp);
                    }
                });
                locked.clear();
                locked.put(this, thisStamp);
                writes.clear();
                contended.checkStateForBulkOp();
                contended.lock.unlockWrite(contended.lock.writeLock());
            }
            for (Map.Entry<StampedConfig, Map<String, CommentNode>> write : writes) {
                StampedConfig config = write.getKey();
                write.getValue().forEach((key, node) -> {
                    if (node.comment() != null) {
                        config.comments.put(key, node.comment());
                    }
                });
            }
        } finally {
            locked.forEach((config, stamp) -> {
                if (stamp != 0L) {
                    config.lock.unlockWrite(stamp);
                }
            });
        }
    }

    /**
     * Locks the target configs the tree reaches and notes the comments to write in each.
     *
     * @return a config that another thread holds, locked by nothing here, or null once every
     * config is locked
     */
    private static StampedConfig collectCommentWrites(StampedConfig target,
            Map<String, CommentNode> tree, Map<StampedConfig, Long> locked,
            List<Map.Entry<StampedConfig, Map<String, CommentNode>>> writes) {
        writes.add(Map.entry(target, tree));
        for (Map.Entry<String, CommentNode> entry : tree.entrySet()) {
            CommentNode node = entry.getValue();
            if (node.children() != null
                    && target.values.get(entry.getKey()) instanceof StampedConfig sub) {
                // a config met twice, or one that contains itself, is already locked
                if (!locked.containsKey(sub)) {
                    long stamp = sub.lock.tryWriteLock();
                    if (stamp == 0) {
                        return sub;
                    }
                    locked.put(sub, stamp);
                    sub.checkNotConsumed();
                }
                StampedConfig contended = collectCommentWrites(sub, node.children(), locked, writes);
                if (contended != null) {
                    return contended;
                }
            }
        }
        return null;
    }

    private static long lockForCommentWrite(StampedConfig config) {
        long stamp = config.lock.tryWriteLock();
        if (stamp == 0) {
            config.checkStateForBulkOp();
            stamp = config.lock.writeLock();
        }
        return stamp;
    }

    @Override
    public boolean equals(Object obj) {
        if (obj == this) {
            return true;
        }
        if (obj instanceof StampedConfig other) {
            // the entries of each config are read under its own lock, never both at once: two
            // threads comparing the same configs in opposite orders cannot wait for each other.
            // The sub-configs are compared afterwards, with no lock held.
            Map<String, Object> mine = shallowValues(this);
            Map<String, Object> theirs = shallowValues(other);
            if (mine.size() != theirs.size()) {
                return false;
            }
            for (Map.Entry<String, Object> entry : mine.entrySet()) {
                if (!theirs.containsKey(entry.getKey())) {
                    return false;
                }
                Object value = entry.getValue();
                Object otherValue = theirs.get(entry.getKey());
                if (value != otherValue && (value == null || !value.equals(otherValue))) {
                    return false;
                }
            }
            return true;
        } else if (obj instanceof UnmodifiableConfig) {
            return bulkRead(view -> {
                return view.equals(obj);
            });
        } else {
            return false;
        }
    }

    /** Copies the values of a config under its read lock, null values as null. */
    private static Map<String, Object> shallowValues(StampedConfig config) {
        config.checkNotConsumed();
        config.checkStateForNormalOp();
        long stamp = config.lock.readLock();
        try {
            config.checkNotConsumed();
            // in the config's order, as the comparison used to walk it
            Map<String, Object> copy = new LinkedHashMap<>(config.values);
            copy.replaceAll((key, value) -> value == NULL_OBJECT ? null : value);
            return copy;
        } finally {
            config.lock.unlockRead(stamp);
        }
    }

    @Override
    public String toString() {
        return bulkRead(view -> {
            StringBuilder builder = new StringBuilder();
            builder.append("StampedConfig{");
            for (UnmodifiableConfig.Entry entry : view.entrySet()) {
                builder.append(entry.getKey());
                builder.append('=');
                builder.append((Object) entry.getRawValue());
                builder.append(", ");
            }
            builder.append('}');
            return builder.toString();
        });
    }

    // ----- entrySet -----
    /**
     * Returns a view of the entries contained in the configuration.
     * <p>
     * The returned Set provides iterators that do not reflect entries that are removed or added during iteration.
     * Each iterator obtained from the Set provides a list of entries that existed at the time of its creation,
     * and allow to read their latest value.
     */
    @Override
    public Set<? extends CommentedConfig.Entry> entrySet() {
        return new EntrySet();
    }

    private class EntrySet extends AbstractCollection<LazyEntry> implements Set<LazyEntry> {
        @Override
        public @NotNull Iterator<LazyEntry> iterator() {
            checkNotConsumed();
            // Check the state because there can be bad interactions between iterators and bulk operations (when misused),
            // which sometimes leads to a deadlock.
            StampedConfig.this.checkStateForNormalOp();

            long stamp = StampedConfig.this.lock.readLock();

            try {
                StampedConfig.this.state.set(ThreadConfigState.IN_ITER_OP);

                // Take a snapshot of the list of entries in the config, to guarantee thread-safety.
                // Unfortunately we cannot lock here and automatically unlock once the iterator
                // goes out of scope...
                // (that would also require, ideally, to limit the lifetime of the iterator, but Java isn't Rust).
                LazyEntry[] snapshot = new LazyEntry[StampedConfig.this.values.size()];
                int i = 0;
                for (Map.Entry<String, Object> entry : StampedConfig.this.values.entrySet()) {
                    snapshot[i++] = new LockingLazyEntry(entry.getKey(), this);
                }
                return new EntryIterator(snapshot);
            } finally {
                StampedConfig.this.state.set(ThreadConfigState.NORMAL);
                StampedConfig.this.lock.unlockRead(stamp);
            }
        }

        @Override
        public int size() {
            return StampedConfig.this.size();
        }

        @Override
        public void forEach(Consumer<? super LazyEntry> action) {
            checkNotConsumed();
            // "easy": lock, act, unlock - BUT be sure not to lock again in the LazyEntry (StampedLock is not reentrant).
            // To achieve this, LazyEntry has two subclasses. Here we use "InLockLazyEntry".

            // Write lock is used because the entry provides methods that modify the StampedConfig.
            long stamp = StampedConfig.this.lock.tryWriteLock();
            if (stamp == 0) {
                StampedConfig.this.checkStateForNormalOp();
                stamp = StampedConfig.this.lock.writeLock();
            }

            try {
                StampedConfig.this.state.set(ThreadConfigState.IN_ITER_OP);
                StampedConfig.this.values.forEach((key, value) -> {
                    InLockLazyEntry entry = new InLockLazyEntry(key);
                    try {
                        action.accept(entry);
                    } finally {
                        // Prevent further use of the entry, which would be dangerous.
                        // (technically we could wait until after the entire forEach, but it's easier this way)
                        entry.invalidate();
                    }
                });
            } finally {
                StampedConfig.this.state.set(ThreadConfigState.NORMAL);
                StampedConfig.this.lock.unlockWrite(stamp);
            }
        }

        @Override
        public boolean add(LazyEntry e) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void clear() {
            StampedConfig.this.bulkCommentedUpdate(view -> {
                view.clear();
                view.clearComments();
            });
        }

        @Override
        public boolean contains(Object o) {
            if (o instanceof UnmodifiableConfig.Entry entry) {
                Object entryValue = entry.getRawValue();
                Object value = StampedConfig.this
                        .getRaw(Collections.singletonList(entry.getKey()));
                return Objects.equals(entryValue, value);
            }
            return false;
        }

        @Override
        public boolean isEmpty() {
            return StampedConfig.this.isEmpty();
        }

        @Override
        public boolean remove(Object o) {
            throw new UnsupportedOperationException();
        }
    }

    private class EntryIterator implements Iterator<LazyEntry> {
        private final LazyEntry[] entries;
        private int nextPosition;
        private boolean removed;

        EntryIterator(LazyEntry[] entries) {
            this.entries = entries;
        }

        @Override
        public boolean hasNext() {
            return nextPosition < entries.length;
        }

        @Override
        public LazyEntry next() {
            removed = false;
            return entries[nextPosition++];
        }

        @Override
        public void remove() {
            if (removed) {
                throw new IllegalStateException(
                        "remove() can be called only once per call to next()");
            }
            if (nextPosition == 0) {
                throw new IllegalStateException("next() must be called before remove()");
            }
            if (nextPosition - 1 >= entries.length) {
                throw new IllegalStateException("No more elements in this iterator");
            }
            removed = true;
            LazyEntry entry = entries[nextPosition - 1];
            StampedConfig.this.remove(Collections.singletonList(entry.key));
        }

        public void forEachRemaining(java.util.function.Consumer<? super LazyEntry> action) {
            checkNotConsumed();
            // Write lock is used because the entry provides methods that modify the StampedConfig.
            long stamp = StampedConfig.this.lock.tryWriteLock();
            if (stamp == 0) {
                StampedConfig.this.checkStateForNormalOp();
                stamp = StampedConfig.this.lock.writeLock();
            }

            try {
                StampedConfig.this.state.set(ThreadConfigState.IN_ITER_OP);

                for (int i = nextPosition; i < entries.length; i++) {
                    LazyEntry entry = entries[i];
                    InLockLazyEntry inLockEntry;
                    if (entry instanceof InLockLazyEntry) {
                        inLockEntry = (InLockLazyEntry) entry;
                    } else {
                        inLockEntry = new InLockLazyEntry(entry.key);
                    }
                    try {
                        action.accept(inLockEntry);
                    } finally {
                        inLockEntry.invalidate();
                    }
                }
            } finally {
                StampedConfig.this.state.set(ThreadConfigState.NORMAL);
                StampedConfig.this.lock.unlockWrite(stamp);
            }
        }
    }

    /** A "lazy" entry: its value is always determined on demand by querying the StampedConfig. */
    private abstract static class LazyEntry implements CommentedConfig.Entry {
        protected final String key;

        protected LazyEntry(String key) {
            this.key = key;
        }
    }

    /** A lazy entry that locks the values/comments lock(s) on demand. */
    private final class LockingLazyEntry extends LazyEntry {
        // private final EntrySet set;

        protected LockingLazyEntry(String key, EntrySet set) {
            super(key);
            // this.set = set;
        }

        @Override
        public String removeComment() {
            return mapLockRemove(StampedConfig.this, COMMENTS, key);
        }

        @Override
        public String setComment(String comment) {
            return mapLockPut(StampedConfig.this, COMMENTS, key,
                    comment);
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> T setValue(Object value) {
            return (T) mapLockPut(StampedConfig.this, VALUES, key,
                    value);
        }

        @Override
        public String getKey() {
            checkStateForNormalOp();
            return key;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> T getRawValue() {
            return (T) mapLockGet(StampedConfig.this, VALUES, key);
        }

        @Override
        public String getComment() {
            return mapLockGet(StampedConfig.this, COMMENTS, key);
        }

        @Override
        public String toString() {
            return "StampedConfig.LockingLazyEntry{key=\"" + key + "\"}";
        }
    }

    /** A lazy entry that does NOT lock. To use it, the necessary locks must have been acquired. */
    private final class InLockLazyEntry extends LazyEntry {
        private volatile boolean valid = true;

        private void checkValid() {
            if (!valid) {
                throw new IllegalStateException(
                        "Entries provided by StampedConfig.entrySet().forEach() are only valid in the scope of the forEach call, for thread-safety reasons (and to avoid deadlocks).");
            }
        }

        void invalidate() {
            valid = false;
        }

        protected InLockLazyEntry(String key) {
            super(key);
        }

        @Override
        public String removeComment() {
            checkValid();
            return StampedConfig.this.comments.remove(key);
        }

        @Override
        public String setComment(String comment) {
            checkValid();
            return StampedConfig.this.comments.put(key, comment);
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> T setValue(Object value) {
            checkValid();
            return (T) StampedConfig.this.values.put(key, value);
        }

        @Override
        public String getKey() {
            checkValid();
            return key;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> T getRawValue() {
            checkValid();
            return (T) StampedConfig.this.values.get(key);
        }

        @Override
        public String getComment() {
            checkValid();
            return StampedConfig.this.comments.get(key);
        }

        @Override
        public String toString() {
            checkValid();
            return "StampedConfig.InLockLazyEntry{key=\"" + key + "\"}";
        }
    }

    // ----- bulk operations -----
    /**
     * Fails if this config has been consumed by {@link #replaceContentBy(StampedConfig)}, which
     * nulls its maps. The {@link #state} cannot be used for this: it is a per-thread ThreadLocal,
     * so it only knows about the thread that did the replacement.
     */
    private void checkNotConsumed() {
        if (values == null) {
            throw new IllegalStateException("this config has been consumed by replaceContentBy");
        }
    }

    private void checkStateForBulkOp() {
        switch (state.get()) {
            case IN_BULK_OP:
                throw new IllegalStateException(
                        "StampedConfig.{bulkRead, bulkUpdate, bulkCommentedRead, bulkCommentedUpdate} cannot be nested.");
            case IN_ITER_OP:
                throw new IllegalStateException(
                        "Entries provided by StampedConfig.entrySet() cannot be used during another operation on the config nor on its entrySet, for thread-safety reasons (and to avoid deadlocks).");
            case CONSUMED:
                throw new IllegalStateException(
                        "This StampedConfig has been given to otherConfig.replaceContentBy() and cannot be used anymore.");
            case NORMAL: {
                // ok
            }
        }
    }

    private void checkStateForNormalOp() {
        switch (state.get()) {
            case IN_BULK_OP:
                throw new IllegalStateException(
                        "StampedConfig cannot be used inside of bulk operations, you must use the argument provided to your function by bulk, for example: bulkUpdate(bulkedConf -> {/* use bulkedConf here*/}).");
            case IN_ITER_OP:
                throw new IllegalStateException(
                        "Entries provided by StampedConfig.entrySet() cannot be used during another operation on the config nor on its entrySet, for thread-safety reasons (and to avoid deadlocks).");
            case CONSUMED:
                throw new IllegalStateException(
                        "This StampedConfig has been given to otherConfig.replaceContentBy() and cannot be used anymore.");
            case NORMAL: {
                // ok
            }
        }
    }

    /**
     * {@inheritDoc}
     * <p>
     * The read waits for the writers already queued on this config. Do not nest the bulk reads of
     * two configs in one order on a thread and in the other order on another thread while they
     * are written: each reader would wait for a writer queued behind the other reader.
     */
    @Override
    public <R> R bulkRead(Function<? super UnmodifiableConfig, R> action) {
        checkNotConsumed();
        // readLock() waits behind a queued writer, where tryReadLock() would pass it: readers in a
        // loop would keep the writers waiting forever
        checkStateForBulkOp();
        long stamp = lock.readLock();

        // Even if we acquired the read lock, we want to prevent some bad uses like
        // nested bulks, entrySet iteration inside of bulks (which can cause deadlocks on forEachRemaining), etc.
        try {
            checkStateForBulkOp();
        } catch (IllegalStateException ex) {
            lock.unlockRead(stamp);
            throw ex;
        }

        state.set(ThreadConfigState.IN_BULK_OP);
        ReadOnlyLockedView view = new ReadOnlyLockedView();
        try {
            return action.apply(view);
        } finally {
            view.invalidate();
            state.set(ThreadConfigState.NORMAL);
            lock.unlockRead(stamp);
        }
    }

    @Override
    public <R> R bulkUpdate(Function<? super Config, R> action) {
        checkNotConsumed();
        long stamp = lock.tryWriteLock();
        if (stamp == 0) {
            checkStateForBulkOp();
            stamp = lock.writeLock();
        }

        try {
            checkStateForBulkOp();
        } catch (IllegalStateException ex) {
            lock.unlockWrite(stamp);
            throw ex;
        }

        state.set(ThreadConfigState.IN_BULK_OP);
        WritableLockedView view = new WritableLockedView();
        try {
            return action.apply(view);
        } finally {
            view.invalidate();
            state.set(ThreadConfigState.NORMAL);
            lock.unlockWrite(stamp);
        }
    }

    @SuppressWarnings("unchecked")
    @Override
    public <R> R bulkCommentedRead(Function<? super UnmodifiableCommentedConfig, R> action) {
        return bulkRead((Function<? super UnmodifiableConfig, R>) action);
    }

    @SuppressWarnings("unchecked")
    @Override
    public <R> R bulkCommentedUpdate(Function<? super CommentedConfig, R> action) {
        return bulkUpdate((Function<? super Config, R>) action);
    }

    /**
     * A read-only locked view of the configuration, used in the bulk methods.
     * <p>
     * It is assumed that the appropriate lock is held during the use of the view.
     * <p>
     * Since StampedLock is NOT reentrant, the view cannot use the config locks,
     * nor can it call config methods that use the locks.
     */
    private class ReadOnlyLockedView implements UnmodifiableCommentedConfig {
        protected class Entry implements UnmodifiableCommentedConfig.Entry {
            protected final Map.Entry<String, Object> mapEntry;

            Entry(Map.Entry<String, Object> entry) {
                this.mapEntry = entry;
                checkValid();
            }

            @Override
            public String getComment() {
                checkValid();
                return StampedConfig.this.comments.get(mapEntry.getKey());
            }

            @Override
            public String getKey() {
                checkValid();
                return mapEntry.getKey();
            }

            @SuppressWarnings("unchecked")
            @Override
            public <T> T getRawValue() {
                checkValid();
                return (T) mapEntry.getValue();
            }
        }

        // True if this view is still valid. When the bulk operation ends, the view
        // is marked as invalid in order to prevent its use outside of the locking region
        // (which would be unsafe).
        private final AtomicBoolean valid;

        ReadOnlyLockedView() {
            this(new AtomicBoolean(true));
        }

        ReadOnlyLockedView(AtomicBoolean valid) {
            this.valid = valid;
        }

        /** Prevents further use of the view (and of all the views that use the same boolean flag). */
        void invalidate() {
            valid.set(false);
        }

        protected void checkValid() {
            if (!valid.get()) {
                throw new IllegalStateException(
                        "View provided by bulk operations are only valid in the scope of the bulkRead or bulkWrite method."
                                + "To use the config elsewhere, use the actual config variable (not the one provided to your bulk action).");
            }
        }

        @Override
        public Map<String, String> commentMap() {
            throw new UnsupportedOperationException(
                    "The view provided by bulk operations on StampedConfig does not support commentMap(), please use entrySet() instead.");
        }

        @Override
        public Set<? extends UnmodifiableCommentedConfig.Entry> entrySet() {
            checkValid();
            @SuppressWarnings({ "unchecked", "rawtypes" })
            Set<Entry> set = new TransformingSet<>(
                    StampedConfig.this.values.entrySet(),
                    r -> {
                        checkValid();
                        return new Entry(r);
                    },
                    w -> {
                        checkValid();
                        return null;
                    }, s -> {
                checkValid();
                return s instanceof Map.Entry ? new Entry((Map.Entry) s) : s;
            });
			return Collections.unmodifiableSet(set);
        }

        @Override
        public boolean containsComment(List<String> path) {
            checkValid();
            switch (path.size()) {
                case 0:
                    throw new IllegalArgumentException("empty entry path");
                case 1: {
                    String key = path.getFirst();
                    return comments.containsKey(key);
                }
                default: {
                    Object maybeParent = values.get(path.getFirst());
                    if (maybeParent instanceof StampedConfig parent) {
                        return parent.containsComment(path.subList(1, path.size()));
                        // it is OK to acquire a read lock on sub-configurations
                    } else {
                        return false;
                    }
                }
            }
        }

        @Override
        public @Nullable String getHeaderComment() {
            checkValid();
            return StampedConfig.this.headerComment;
        }

        @Override
        public @Nullable UnmodifiableCommentLayout getCommentLayout() {
            checkValid();
            return UnmodifiableCommentLayout.view(StampedConfig.this.getCommentLayout());
        }

        @Override
        public String getComment(List<String> path) {
            checkValid();
            switch (path.size()) {
                case 0:
                    throw new IllegalArgumentException("empty entry path");
                case 1: {
                    String key = path.getFirst();
                    return comments.get(key);
                }
                default: {
                    Object maybeParent = values.get(path.getFirst());
                    if (maybeParent instanceof StampedConfig parent) {
                        return parent.getComment(path.subList(1, path.size()));
                    } else {
                        return null;
                    }
                }
            }
        }

        @Override
        public ConfigFormat<?> configFormat() {
            checkValid();
            return StampedConfig.this.configFormat;
        }

        @Override
        public boolean contains(@NotNull List<String> path) {
            checkValid();
            switch (path.size()) {
                case 0:
                    throw new IllegalArgumentException("empty entry path");
                case 1: {
                    String key = path.getFirst();
                    return values.containsKey(key);
                }
                default: {
                    Object maybeParent = values.get(path.getFirst());
                    if (maybeParent instanceof StampedConfig parent) {
                        return parent.contains(path.subList(1, path.size()));
                    } else {
                        return false;
                    }
                }
            }
        }

        @SuppressWarnings("unchecked")
        @Override
        public <T> T getRaw(@NotNull List<String> path) {
            checkValid();
            switch (path.size()) {
                case 0:
                    throw new IllegalArgumentException("empty entry path");
                case 1: {
                    String key = path.getFirst();
                    return (T) values.get(key);
                }
                default: {
                    Object maybeParent = values.get(path.getFirst());
                    if (maybeParent instanceof StampedConfig parent) {
                        return parent.getRaw(path.subList(1, path.size()));
                    } else {
                        return null;
                    }
                }
            }
        }

        @Override
        public @Nullable SerdeContext getSerdeContext() {
            checkValid();
            return StampedConfig.this.serdeContext;
        }

        @Override
        public int size() {
            checkValid();
            return StampedConfig.this.values.size();
        }

        @Override
        public Map<String, Object> valueMap() {
            // share the flag, so that the new view is invalidated when "this" is invalidated
			WritableLockedView writable = new WritableLockedView(this.valid);
			return Collections.unmodifiableMap(writable.valueMap());
        }

        @Override
        public String toString() {
            StringBuilder builder = new StringBuilder();
            builder.append("StampedConfig#LockedView{");
            for (UnmodifiableCommentedConfig.Entry entry : entrySet()) {
                builder.append(entry.getKey());
                builder.append('=');
                builder.append((Object) entry.getRawValue());
                builder.append(", ");
            }
            builder.append("}");
            return builder.toString();
        }

        @Override
        public boolean equals(Object obj) {
            if (obj == this) {
                return true;
            } else if (!(obj instanceof UnmodifiableConfig conf)) {
                return false;
            } else {
                if (conf.size() != size()) {
                    return false;
                }
                for (UnmodifiableConfig.Entry entry : entrySet()) {
                    Object value = entry.getValue();
                    Object otherEntry = conf.get(Collections.singletonList(entry.getKey()));
                    if (value == null) {
                        if (otherEntry != null) {
                            return false;
                        }
                    } else {
                        if (!value.equals(otherEntry)) {
                            return false;
                        }
                    }
                }
                return true;
            }
        }


    }

    /**
     * A read+write view of the configuration, used in bulk method.
     */
    private final class WritableLockedView extends ReadOnlyLockedView implements CommentedConfig {
        protected class Entry extends ReadOnlyLockedView.Entry implements CommentedConfig.Entry {

            Entry(java.util.Map.Entry<String, Object> entry) {
                super(entry);
                checkValid();
            }

            @Override
            public String removeComment() {
                checkValid();
                return StampedConfig.this.comments.remove(mapEntry.getKey());
            }

            @Override
            public String setComment(String comment) {
                checkValid();
                return StampedConfig.this.comments.put(mapEntry.getKey(), comment);
            }

            @SuppressWarnings("unchecked")
            @Override
            public <T> T setValue(Object value) {
                checkValid();
                return (T) mapEntry.setValue(convertValue(value));
            }
        }

        WritableLockedView() {
            super();
        }

        WritableLockedView(AtomicBoolean valid) {
            super(valid);
        }

        @Override
        public void clear() {
            checkValid();
            StampedConfig.this.values.clear();
            CommentLayout layout = peekCommentLayout();
            if (layout != null) {
                layout.clearEntries();
            }
        }

        @Override
        public void removeAll(UnmodifiableConfig config) {
            checkValid();
            StampedConfig.this.unsafeRemoveAll(config);
        }

        @Override
        public void putAll(UnmodifiableConfig other) {
            checkValid();
            StampedConfig.this.unsafePutAll(other);
        }

        @Override
        public @Nullable CommentLayout getCommentLayout() {
            checkValid();
            return StampedConfig.this.getCommentLayout();
        }

        @Override
        public void putAllComments(UnmodifiableCommentedConfig other) {
            checkValid();
            if (other == this) {
                throw new IllegalArgumentException("I cannot putAllComments() into myself.");
            }
            // reading this config, locked by the bulk operation, fails with an IllegalStateException
            Map<String, CommentNode> comments = commentTree(other,
                    Collections.newSetFromMap(new IdentityHashMap<>()));
            applyComments(comments, true);
        }

        @Override
        public void putAllComments(Map<String, CommentNode> comments) {
            checkValid();
            applyComments(comments, true);
        }

        @Override
        public void clearComments() {
            checkValid();
            StampedConfig.this.comments.clear();
            CommentLayout layout = peekCommentLayout();
            if (layout != null) {
                layout.clear();
            }
            for (Object o : values.values()) {
                if (o instanceof StampedConfig) {
                    ((StampedConfig) o).clearComments();
                }
            }
        }

        @Override
        public StampedConfig createSubConfig() {
            checkValid();
            return new StampedConfig(configFormat, mapSupplier);
        }

		@Override
		public Map<String, Object> valueMap() {
			return new ValueMap(this);
		}

        @SuppressWarnings({ "unchecked", "rawtypes" })
		@Override
        public Set<? extends CommentedConfig.Entry> entrySet() {
			checkValid();
			return new TransformingSet<>(
                    StampedConfig.this.values.entrySet(),
                    r -> {
                        checkValid();
                        return new Entry(r);
                    },
                    w -> {
                        checkValid();
                        return new Map.Entry<>() {
                            @Override
                            public String getKey() {
                                checkValid();
                                return w.getKey();
                            }

                            @Override
                            public Object getValue() {
                                checkValid();
                                return w.getRawValue();
                            }

                            @Override
                            public Object setValue(Object value) {
                                checkValid();
                                return w.setValue(value);
                            }
                        };
                    },
                    s -> {
                        checkValid();
                        return s instanceof Map.Entry ? new Entry((Map.Entry) s) : s;
                    });
        }

        @SuppressWarnings("unchecked")
        @Override
        public <T> T remove(List<String> path) {
            checkValid();
            switch (path.size()) {
                case 0:
                    throw new IllegalArgumentException("empty entry path");
                case 1: {
                    String key = path.getFirst();
                    return (T) removeEntryAndLayout(StampedConfig.this, key);
                }
                default: {
                    int lastIndex = path.size() - 1;
                    Object maybeParent = getRaw(path.subList(0, lastIndex));
                    if (maybeParent instanceof StampedConfig parent) {
                        // the parent is another config, with its own lock: only the root's lock is
                        // held here, so its maps cannot be written directly
                        return (T) mapLockRemoveEntry(parent, path.get(lastIndex));
                    } else {
                        return null;
                    }
                }
            }
        }

        @Override
        public @Nullable String removeHeaderComment() {
            checkValid();
            var old = StampedConfig.this.headerComment;
            StampedConfig.this.headerComment = null;
            return old;
        }

        @Override
        public String removeComment(List<String> path) {
            checkValid();
            switch (path.size()) {
                case 0:
                    throw new IllegalArgumentException("empty entry path");
                case 1: {
                    String key = path.getFirst();
                    return comments.remove(key);
                }
                default: {
                    int lastIndex = path.size() - 1;
                    Object maybeParent = getRaw(path.subList(0, lastIndex));
                    if (maybeParent instanceof StampedConfig parent) {
                        // the parent is another config, with its own lock: only the root's lock is
                        // held here, so its comments cannot be written directly
                        return parent.removeComment(Collections.singletonList(path.get(lastIndex)));
                    } else {
                        return null;
                    }
                }
            }
        }

        @SuppressWarnings("unchecked")
        @Override
        public <T> T set(List<String> path, Object value) {
            checkValid();
            switch (path.size()) {
                case 0:
                    throw new IllegalArgumentException("empty entry path");
                case 1: {
                    String key = path.getFirst();
                    Object nnValue = (value == null) ? NULL_OBJECT : value;
                    return (T) values.put(key, nnValue);
                }
                default: {
                    String key = path.getFirst();
                    List<String> subPath = path.subList(1, path.size());
                    Object currentParent = values.get(key);
                    if (currentParent == null) {
                        // create intermediary config
                        StampedConfig subConfig = createSubConfig();
                        values.put(key, subConfig);
                        // set value in intermediary level
                        return subConfig.set(subPath, value);
                    } else if (currentParent instanceof StampedConfig) {
                        // intermediary config exists, use it
                        return ((StampedConfig) currentParent).set(subPath, value);
                    } else {
                        throw new IncompatibleIntermediaryLevelException(
                                "Cannot add an element to an intermediary value of type: "
                                        + currentParent.getClass());
                    }
                }
            }
        }

        @Override
        public @Nullable String setHeaderComment(@NotNull String comment) {
            checkValid();
            var old = StampedConfig.this.headerComment;
            StampedConfig.this.headerComment = comment;
            return old;
        }

        @Override
        public String setComment(List<String> path, String value) {
            checkValid();
            switch (path.size()) {
                case 0:
                    throw new IllegalArgumentException("empty entry path");
                case 1: {
                    String key = path.getFirst();
                    return comments.put(key, value);
                }
                default: {
                    String key = path.getFirst();
                    List<String> subPath = path.subList(1, path.size());
                    Object currentParent = values.get(key);
                    if (currentParent == null) {
                        // create intermediary config
                        StampedConfig subConfig = createSubConfig();
                        values.put(key, subConfig);
                        // set value in intermediary level
                        return subConfig.setComment(subPath, value);
                    } else if (currentParent instanceof StampedConfig) {
                        // intermediary config exists, use it
                        return ((StampedConfig) currentParent).setComment(subPath, value);
                    } else {
                        throw new IncompatibleIntermediaryLevelException(
                                "Cannot add a comment to an intermediary value of type: "
                                        + currentParent.getClass());
                    }
                }
            }
        }

        @Override
        public boolean add(List<String> path, Object value) {
            checkValid();
            switch (path.size()) {
                case 0:
                    throw new IllegalArgumentException("empty entry path");
                case 1: {
                    String key = path.getFirst();
                    Object nnValue = (value == null) ? NULL_OBJECT : value;
                    return values.putIfAbsent(key, nnValue) == null;
                }
                default: {
                    String key = path.getFirst();
                    List<String> subPath = path.subList(1, path.size());
                    Object currentParent = values.get(key);
                    if (currentParent == null) {
                        // create intermediary config
                        StampedConfig subConfig = createSubConfig();
                        values.put(key, subConfig);
                        // set value in intermediary level
                        return subConfig.add(subPath, value);
                    } else if (currentParent instanceof StampedConfig) {
                        // intermediary config exists, use it
                        return ((StampedConfig) currentParent).add(subPath, value);
                    } else {
                        throw new IncompatibleIntermediaryLevelException(
                                "Cannot add an element to an intermediary value of type: "
                                        + currentParent.getClass());
                    }
                }
            }
        }

        @Override
        public void setSerdeContext(@Nullable SerdeContext ctx) {
            checkValid();
            StampedConfig.this.serdeContext = ctx;
        }
    }

    private enum ThreadConfigState {
        /** normal state */
        NORMAL,
        /** currently in bulkRead/bulkWrite, the StampedConfig must not be used, only the view */
        IN_BULK_OP,
        /** currently in iterator, the StampedConfig must not be used, only the iterator */
        IN_ITER_OP,
        /** passed to otherConfig.replaceContentBy(this), cannot be used anymore */
        CONSUMED
    }

    /**
     * A "Map<K, V>" view of the StampedConfig. This implementation is limited because it's hard,
     * or maybe impossible, to provide it in a way that is correct, multi-readers and that behaves as a normal map.
     */
    private record ValueMap(CommentedConfig config) implements Map<String, Object> {

        @Override
        public void clear() {
            config.clear();
        }

        @Override
        public boolean containsKey(Object key) {
            if (!(key instanceof String)) {
                return false;
            }
            return config.contains(Collections.singletonList((String) key));
        }

        @Override
        public boolean containsValue(Object value) {
            return config.entrySet().stream().anyMatch(e -> Objects.equals(value, e.getRawValue()));
        }

        @Override
        public @NotNull Set<Entry<String, Object>> entrySet() {
            return new Set<>() {
                    @Override
                    public int size() {
                        return config.size();
                    }

                    @Override
                    public boolean isEmpty() {
                        return config.isEmpty();
                    }

                    @Override
                    @SuppressWarnings("unlikely-arg-type")
                    public boolean contains(Object o) {
                        if (!(o instanceof Entry<?, ?> search)) {
                            return false;
                        }
                        if (!(search.getKey() instanceof String)) {
                            return false;
                        }
                        return config.entrySet().contains(new UnmodifiableConfig.Entry() {
                            @Override
                            public String getKey() {
                                return (String) search.getKey();
                            }

                            @Override
                            @SuppressWarnings("unchecked")
                            public <T> T getRawValue() {
                                return (T) search.getValue();
                            }

                        });
                    }

                    @Override
                    public @NotNull Iterator<Entry<String, Object>> iterator() {
                        Iterator<? extends Config.Entry> it = config.entrySet().iterator();
                        return new Iterator<>() {

                            @Override
                            public boolean hasNext() {
                                return it.hasNext();
                            }

                            @Override
                            public Entry<String, Object> next() {
                                Config.Entry entry = it.next();
                                return new Entry<>() {

                                    @Override
                                    public String getKey() {
                                        return entry.getKey();
                                    }

                                    @Override
                                    public Object getValue() {
                                        return entry.getRawValue();
                                    }

                                    @Override
                                    public Object setValue(Object value) {
                                        return entry.setValue(value);
                                    }

                                };
                            }

                            @Override
                            public void remove() {
                                it.remove();
                            }

                        };
                    }

                    @Override
                    public Object @NotNull [] toArray() {
                        throw new UnsupportedOperationException("Unimplemented method 'toArray'");
                    }

                    @Override
                    public <T> T @NotNull [] toArray(T @NotNull [] a) {
                        throw new UnsupportedOperationException("Unimplemented method 'toArray'");
                    }

                    @Override
                    public boolean add(Entry<String, Object> e) {
                        return config.add(Collections.singletonList(e.getKey()), e.getValue());
                    }

                    @Override
                    public boolean remove(Object o) {
                        if (!(o instanceof Entry<?, ?> entry)) {
                            return false;
                        }
                        Object key = entry.getKey();
                        if (!(key instanceof String)) {
                            return false;
                        }
                        return config.remove(Collections.singletonList((String) key)) != null;
                    }

                    @Override
                    public boolean containsAll(@NotNull Collection<?> c) {
                        for (Object o : c) {
                            if (!contains(o)) {
                                return false;
                            }
                        }
                        return true;
                    }

                    @Override
                    public boolean addAll(@NotNull Collection<? extends Entry<String, Object>> c) {
                        boolean changed = false;
                        for (Entry<String, Object> o : c) {
                            changed |= add(o);
                        }
                        return changed;
                    }

                    @Override
                    public boolean retainAll(@NotNull Collection<?> c) {
                        boolean changed = false;
                        Iterator<Entry<String, Object>> it = iterator();
                        while (it.hasNext()) {
                            if (!c.contains(it.next())) {
                                it.remove();
                                changed = true;
                            }
                        }
                        return changed;
                    }

                    @Override
                    public boolean removeAll(@NotNull Collection<?> c) {
                        boolean changed = false;
                        for (Object o : c) {
                            changed |= remove(o);
                        }
                        return changed;
                    }

                    @Override
                    public void clear() {
                        config.clear();
                    }

                };
        }

        @Override
        public Object get(Object key) {
            if (!(key instanceof String)) {
                return null;
            }
            return config.get(Collections.singletonList((String) key));
        }

        @Override
        public boolean isEmpty() {
            return config.isEmpty();
        }

        @Override
        public @NotNull Set<String> keySet() {
            return config.entrySet().stream().map(UnmodifiableConfig.Entry::getKey).collect(Collectors.toSet());
        }

        @Override
        public @NotNull Collection<Object> values() {
            return config.entrySet().stream().map(UnmodifiableConfig.Entry::getRawValue).collect(Collectors.toList());
        }

        @Override
        public Object put(String key, Object value) {
            return config.set(Collections.singletonList(key), value);
        }

        @Override
        public void putAll(Map<? extends String, ?> m) {
            for (Entry<? extends String, ?> entry : m.entrySet()) {
                config.set(Collections.singletonList(entry.getKey()), entry.getValue());
            }
        }

        @Override
        public Object remove(Object key) {
            if (!(key instanceof String)) {
                return null;
            }
            return config.remove(Collections.singletonList((String) key));
        }

        @Override
        public int size() {
            return config.size();
        }
    }

}
