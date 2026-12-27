package re.neotamia.nightconfig.serde.gson;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableConfig;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Turns the sections Gson builds for untyped targets ({@code Object}, the values of a
 * {@code Map<String, Object>}) into configurations (FR-011, rule S1).
 * <p>
 * Gson gives a dictionary of its own package, which the fork must not hand to a user: the value
 * cannot be read through the API of the configurations, and that package is not exported by the
 * named module of Gson (research R18). Its {@code Object} adapter belongs to the built-in
 * factories that no module can override, so the conversion happens on the result of the read,
 * guided by the declared types: an {@code Object} value becomes a configuration (or a list, or the
 * scalar as it is), the values of a declared dictionary, collection or array are converted in
 * place.
 * <p>
 * Two limits, documented in the README: the dictionary of a target declared as a {@code Map} stays
 * the map Gson chose (its declared type is a map, not a configuration, and its <em>values</em> are
 * configurations), and a value held by a final field, a record component for example, cannot be
 * replaced.
 * <p>
 * A configuration read this way is in memory: the format of the file is not reachable from an
 * adapter, which Gson builds once for the whole instance. The keys, their order and the values are
 * those of the file.
 */
final class UntypedValues {

    private UntypedValues() {
    }

    /**
     * Converts the untyped values of a graph read by Gson, guided by the declared types.
     *
     * @param value the value read by Gson
     * @param type  the declared type of the value
     * @return the same graph, with the sections of the untyped values turned into configurations
     */
    static @Nullable Object toConfigValues(@Nullable Object value, @NotNull Type type) {
        return convert(value, type, Collections.newSetFromMap(new IdentityHashMap<>()));
    }

    private static Object convert(Object value, Type type, Set<Object> visited) {
        if (value == null || type == Object.class) {
            return toConfigurationValue(value, visited);
        }
        if (!visited.add(value)) {
            return value;
        }
        if (type instanceof ParameterizedType parameterized) {
            Type[] arguments = parameterized.getActualTypeArguments();
            Type raw = parameterized.getRawType();
            if (raw instanceof Class<?> rawClass && arguments.length > 0) {
                if (Map.class.isAssignableFrom(rawClass)) {
                    convertMapValues(value, arguments[arguments.length - 1], visited);
                } else if (Collection.class.isAssignableFrom(rawClass)) {
                    convertElements(value, arguments[0], visited);
                }
            }
            return value;
        }
        if (type instanceof Class<?> rawClass) {
            if (rawClass.isArray()) {
                convertElements(value, rawClass.getComponentType(), visited);
                return value;
            }
            if (!rawClass.isPrimitive() && rawClass != String.class && rawClass != Object.class
                    && !rawClass.isEnum() && !Number.class.isAssignableFrom(rawClass)
                    && !rawClass.isInterface()) {
                convertFields(value, visited);
            }
        }
        return value;
    }

    /** An {@code Object} value: a section becomes a configuration, a list a list of them. */
    private static Object toConfigurationValue(Object value, Set<Object> visited) {
        if (value == null || value instanceof UnmodifiableConfig) {
            return value;
        }
        if (value instanceof Map<?, ?> map) {
            if (!visited.add(map)) {
                return value;
            }
            Config config = Config.inMemory();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                config.set(List.of(String.valueOf(entry.getKey())),
                        toConfigurationValue(entry.getValue(), visited));
            }
            return config;
        }
        if (value instanceof Collection<?> collection) {
            if (!visited.add(collection)) {
                return value;
            }
            List<Object> list = new ArrayList<>(collection.size());
            for (Object element : collection) {
                list.add(toConfigurationValue(element, visited));
            }
            return list;
        }
        return value;
    }

    private static void convertMapValues(Object value, Type valueType, Set<Object> visited) {
        if (!(value instanceof Map<?, ?> map)) {
            return;
        }
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            Object converted = convert(entry.getValue(), valueType, visited);
            if (converted == entry.getValue()) {
                continue;
            }
            try {
                setEntry(map, entry.getKey(), converted);
            } catch (RuntimeException ignored) {
                // an immutable dictionary keeps the value Gson gave it
            }
        }
    }

    private static void convertElements(Object value, Type elementType, Set<Object> visited) {
        if (value instanceof List<?> list) {
            for (int i = 0; i < list.size(); i++) {
                Object converted = convert(list.get(i), elementType, visited);
                if (converted != list.get(i)) {
                    try {
                        setElement(list, i, converted);
                    } catch (RuntimeException ignored) {
                        // an immutable list keeps the value Gson gave it
                    }
                }
            }
            return;
        }
        if (value.getClass().isArray()) {
            for (int i = 0; i < Array.getLength(value); i++) {
                Object converted = convert(Array.get(value, i), elementType, visited);
                if (converted != Array.get(value, i)) {
                    try {
                        Array.set(value, i, converted);
                    } catch (RuntimeException ignored) {
                        // an array of another element type keeps the value Gson gave it
                    }
                }
            }
        }
    }

    private static void convertFields(Object value, Set<Object> visited) {
        for (Class<?> current = value.getClass(); current != null && current != Object.class;
             current = current.getSuperclass()) {
            for (Field field : current.getDeclaredFields()) {
                if (field.isSynthetic() || Modifier.isStatic(field.getModifiers())
                        || Modifier.isFinal(field.getModifiers())) {
                    continue;
                }
                try {
                    if (!field.canAccess(value)) {
                        field.setAccessible(true);
                    }
                    Object converted = convert(field.get(value), field.getGenericType(), visited);
                    if (converted != field.get(value)) {
                        field.set(value, converted);
                    }
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // a field the fork cannot replace keeps the value Gson gave it
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static void setEntry(Map<?, ?> map, Object key, Object value) {
        ((Map<Object, Object>) map).put(key, value);
    }

    @SuppressWarnings("unchecked")
    private static void setElement(List<?> list, int index, Object value) {
        ((List<Object>) list).set(index, value);
    }
}
