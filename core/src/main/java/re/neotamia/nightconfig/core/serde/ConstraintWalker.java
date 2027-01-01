package re.neotamia.nightconfig.core.serde;

import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.UnmodifiableConfig;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Walk of a converted value with a {@link ConfigKeyDescriber} (research R11; data-model § 6.1).
 * <p>
 * The walk goes depth first, in the order of {@link TypeKeys.Section#entries()}, into the lists,
 * collections and arrays (path element: the index, in iteration order) and into the values of the
 * maps (path element: {@code String.valueOf(key)}). It descends only into a class that may reach
 * a constraint and never into a class of the JDK; a configuration, a scalar or an enum stops it.
 * A value on the current path is not followed again (cycles); an instance shared by several keys is
 * visited at each of them. {@code describe} is memoized for the walk.
 * <p>
 * On read, the walk follows the raw source of the conversion in parallel with the path, by the name
 * actually present at each level (the key, else the first alternate name present), so that a
 * subclass knows whether the key of an entry was present.
 * <p>
 * A subclass decides what to do with each section it meets: {@link #visitSection}.
 */
abstract class ConstraintWalker {

    /** The direction of the conversion walked. */
    enum Direction { WRITE, READ }

    /** The source child of an entry whose key and alternate names are absent from the source. */
    static final Object ABSENT = new Object();

    /** A field that could not be made accessible: the walk stops there. */
    static final Object INACCESSIBLE = new Object();

    final Direction direction;
    private final ConfigKeyDescriber describer;
    private final Map<Class<?>, TypeKeys> described = new HashMap<>();
    final ArrayList<Object> path = new ArrayList<>();
    private final Set<Object> ancestors = Collections.newSetFromMap(new IdentityHashMap<>());

    ConstraintWalker(Direction direction, ConfigKeyDescriber describer) {
        this.direction = direction;
        this.describer = describer;
    }

    /**
     * Visits a section instance described by the describer.
     *
     * @param instance    the instance
     * @param section     its description
     * @param source      the raw source of the instance, on read; null if unknown
     * @param unconverted true if the walk is in or below an instance that the engine did not
     *                    convert itself
     */
    abstract void visitSection(Object instance, TypeKeys.Section section, @Nullable Object source,
                               boolean unconverted);

    /** @return true if the walk may descend into an instance of the class */
    boolean descendInto(Class<?> type) {
        return ConstraintCheck.mayReachConstraint(type) && !ConstraintCheck.isJdk(type);
    }

    /**
     * Walks a value at the current path.
     *
     * @param value       the value, may be null
     * @param source      its raw source, on read; null if unknown
     * @param unconverted true in or below an instance that the engine did not convert
     */
    final void walkValue(@Nullable Object value, @Nullable Object source, boolean unconverted) {
        if (value == null || value instanceof UnmodifiableConfig || value instanceof CharSequence
            || value instanceof Number || value instanceof Boolean || value instanceof Enum<?>) {
            return;
        }
        Class<?> type = value.getClass();
        boolean container = value instanceof Collection<?> || value instanceof Map<?, ?>
            || type.isArray();
        if (!container && !descendInto(type)) {
            return;
        }
        if (type.isArray() && type.getComponentType().isPrimitive()) {
            return;
        }
        if (!ancestors.add(value)) {
            return; // a cycle
        }
        try {
            if (value instanceof Collection<?> collection) {
                int index = 0;
                for (Object element : collection) {
                    walkChild(index, element, elementSource(source, index), unconverted);
                    index++;
                }
            } else if (type.isArray()) {
                int length = Array.getLength(value);
                for (int index = 0; index < length; index++) {
                    walkChild(index, Array.get(value, index), elementSource(source, index),
                        unconverted);
                }
            } else if (value instanceof Map<?, ?> map) {
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    String key = String.valueOf(entry.getKey());
                    walkChild(key, entry.getValue(), valueSource(source, key), unconverted);
                }
            } else {
                TypeKeys keys = describe(type);
                if (keys instanceof TypeKeys.Section section) {
                    visitSection(value, section, source, unconverted);
                }
            }
        } finally {
            ancestors.remove(value);
        }
    }

    private void walkChild(Object element, @Nullable Object value, @Nullable Object source,
                           boolean unconverted) {
        path.add(element);
        try {
            walkValue(value, source, unconverted);
        } finally {
            path.remove(path.size() - 1);
        }
    }

    private TypeKeys describe(Class<?> type) {
        TypeKeys keys = described.get(type);
        if (keys == null) {
            try {
                keys = describer.describe(type);
            } catch (SerdeException e) {
                // surfaced with the path of the section, like rule M9 of spec 003
                throw new SerdeException(e.getMessage(), e, path);
            }
            described.put(type, keys);
        }
        return keys;
    }

    /** @return true if the entry is skipped always in the direction of the walk */
    final boolean skippedAlways(KeyEntry entry) {
        KeyEntry.Skip skip = direction == Direction.WRITE ? entry.writeSkip() : entry.readSkip();
        return skip == KeyEntry.Skip.ALWAYS;
    }

    /**
     * @return the raw source of an entry: the value of its key, else of its first alternate name
     * present; {@link #ABSENT} if none is present; null if the source of the section is unknown
     */
    static @Nullable Object entrySource(@Nullable Object source, KeyEntry entry) {
        if (!(source instanceof UnmodifiableConfig config)) {
            return null;
        }
        if (config.contains(List.of(entry.key()))) {
            return config.getRaw(List.of(entry.key()));
        }
        for (String alternate : entry.alternateKeys()) {
            if (config.contains(List.of(alternate))) {
                return config.getRaw(List.of(alternate));
            }
        }
        return ABSENT;
    }

    private static @Nullable Object elementSource(@Nullable Object source, int index) {
        if (source instanceof List<?> list && index < list.size()) {
            return list.get(index);
        }
        return null;
    }

    private static @Nullable Object valueSource(@Nullable Object source, String key) {
        if (source instanceof UnmodifiableConfig config) {
            return config.getRaw(List.of(key));
        }
        if (source instanceof Map<?, ?> map) {
            return map.get(key);
        }
        return null;
    }

    /** Reads a field, or returns {@link #INACCESSIBLE} if it cannot be made accessible. */
    static Object read(Field field, Object instance) {
        if (!field.trySetAccessible()) {
            return INACCESSIBLE;
        }
        try {
            return field.get(instance);
        } catch (IllegalAccessException e) {
            return INACCESSIBLE;
        }
    }

    /** @return a copy of the current path */
    final List<Object> currentPath() {
        return List.copyOf(path);
    }
}
