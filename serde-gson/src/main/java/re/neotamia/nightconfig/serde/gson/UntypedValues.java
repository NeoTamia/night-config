package re.neotamia.nightconfig.serde.gson;

import com.google.gson.Gson;
import com.google.gson.TypeAdapterFactory;
import com.google.gson.annotations.JsonAdapter;
import com.google.gson.reflect.TypeToken;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableConfig;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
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
 * A target whose type says nothing about its values holds values of type {@code Object}: a
 * wildcard ({@code List<?>}, {@code Map<String, ?>}), a dictionary or a collection declared raw,
 * and a type variable, resolved against the declaration it is read with ({@code Box<T>} read as
 * {@code Box<Object>}). A variable without a declaration falls back on its bound.
 * <p>
 * A field that carries {@code @JsonAdapter}, and a class whose annotation names a
 * {@code TypeAdapter}, a {@code JsonSerializer} or a {@code JsonDeserializer}, are left to their
 * adapter: the value it builds is not the dictionary of Gson. A class whose annotation names a
 * {@code TypeAdapterFactory} is converted like any other class, since such a factory may return
 * null, or the adapter of Gson, and leave the fields to Gson.
 * <p>
 * Four limits, documented in the README. The dictionary of a target declared as a {@code Map} stays
 * the map Gson chose (its declared type is a map, not a configuration, and its <em>values</em> are
 * configurations). At Gson 2.15.0, the dictionary of an untyped target is a
 * {@code java.util.LinkedHashMap}, the class of the dictionaries of the developers: every
 * dictionary of that class already in an untyped place before the conversion is converted, a
 * default of a constructor or a value an {@code InstanceCreator} set included, wherever it sits. A
 * read into an existing instance is the exception: the dictionaries that
 * {@link #untypedMapsReachable(Object)} finds before the read are left as they are, since the read
 * does not touch them. A value held by a final field, a record component for example, cannot be
 * replaced.
 * <p>
 * A configuration read this way is in memory: the format of the file is not reachable from an
 * adapter, which Gson builds once for the whole instance. The keys, their order and the values are
 * those of the file.
 */
final class UntypedValues {

    /**
     * The class of the dictionary Gson builds for an untyped target, probed once: only that class
     * is converted, so that a map of the developer is never replaced.
     */
    private static final Class<?> UNTYPED_MAP = new Gson().fromJson("{}", Object.class).getClass();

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
        return toConfigValues(value, type, Set.of());
    }

    /**
     * Converts the untyped values of a graph, leaving the dictionaries that existed before the read
     * alone: a read into an existing instance fills the fields whose key is in the configuration
     * and keeps the others, and the dictionaries of the others are not the ones of Gson (E14).
     *
     * @param value the value read by Gson, or the destination of a read into an existing instance
     * @param type  the declared type of the value
     * @param kept  the dictionaries that existed before the read, by identity
     * @return the same graph, with the sections of the untyped values turned into configurations
     */
    static @Nullable Object toConfigValues(@Nullable Object value, @NotNull Type type,
                                           @NotNull Set<Object> kept) {
        return convert(value, type, Map.of(),
                Collections.newSetFromMap(new IdentityHashMap<>()), kept);
    }

    /**
     * The untyped dictionaries reachable from a value, by identity.
     *
     * @param value the value to inspect, before a read
     * @return the dictionaries of the class Gson builds for an untyped target
     */
    static @NotNull Set<Object> untypedMapsReachable(@NotNull Object value) {
        Set<Object> found = Collections.newSetFromMap(new IdentityHashMap<>());
        collectUntypedMaps(value, found, Collections.newSetFromMap(new IdentityHashMap<>()));
        return found;
    }

    private static void collectUntypedMaps(Object value, Set<Object> found, Set<Object> visited) {
        if (value == null || !visited.add(value)) {
            return;
        }
        if (value instanceof Map<?, ?> map) {
            if (value.getClass() == UNTYPED_MAP) {
                found.add(value);
            }
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                collectUntypedMaps(entry.getValue(), found, visited);
            }
            return;
        }
        if (value instanceof Collection<?> collection) {
            for (Object element : collection) {
                collectUntypedMaps(element, found, visited);
            }
            return;
        }
        if (value.getClass().isArray()) {
            for (int index = 0; index < Array.getLength(value); index++) {
                collectUntypedMaps(Array.get(value, index), found, visited);
            }
            return;
        }
        if (!hasFields(value.getClass())) {
            return;
        }
        for (Class<?> current = value.getClass(); current != null && current != Object.class;
             current = current.getSuperclass()) {
            for (Field field : current.getDeclaredFields()) {
                if (field.isSynthetic() || Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                try {
                    if (!field.canAccess(value)) {
                        field.setAccessible(true);
                    }
                    collectUntypedMaps(field.get(value), found, visited);
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // a field the fork cannot read holds no dictionary it could replace
                }
            }
        }
    }

    private static Object convert(Object value, Type type, Map<TypeVariable<?>, Type> variables,
                                  Set<Object> visited, Set<Object> kept) {
        Type resolved = resolve(type, variables);
        if (value == null || resolved == Object.class) {
            return toConfigurationValue(value, visited, kept);
        }
        if (adapted(resolved)) {
            // the adapter of the class decides what its fields hold: they are not Gson's values
            return value;
        }
        if (!visited.add(value)) {
            return value;
        }
        if (resolved instanceof ParameterizedType parameterized
                && parameterized.getRawType() instanceof Class<?> rawClass) {
            Type[] arguments = parameterized.getActualTypeArguments();
            Map<TypeVariable<?>, Type> context = variables(parameterized);
            if (Map.class.isAssignableFrom(rawClass)) {
                Type valueType = arguments.length == 0 ? Object.class
                        : arguments[arguments.length - 1];
                convertMapValues(value, valueType, context, visited, kept);
            } else if (Collection.class.isAssignableFrom(rawClass)
                    || Iterable.class.isAssignableFrom(rawClass)) {
                convertElements(value, arguments.length == 0 ? Object.class : arguments[0],
                        context, visited, kept);
            } else if (hasFields(rawClass)) {
                convertFields(value, context, visited, kept);
            }
            return value;
        }
        if (resolved instanceof GenericArrayType array) {
            convertElements(value, array.getGenericComponentType(), variables, visited, kept);
            return value;
        }
        if (resolved instanceof Class<?> rawClass) {
            if (rawClass.isArray()) {
                convertElements(value, rawClass.getComponentType(), Map.of(), visited, kept);
                return value;
            }
            if (Map.class.isAssignableFrom(rawClass)) {
                // a dictionary declared raw: its values are values of arbitrary type
                convertMapValues(value, Object.class, Map.of(), visited, kept);
                return value;
            }
            if (Collection.class.isAssignableFrom(rawClass)
                    || Iterable.class.isAssignableFrom(rawClass)) {
                convertElements(value, Object.class, Map.of(), visited, kept);
                return value;
            }
            if (hasFields(rawClass)) {
                convertFields(value, variables(resolved), visited, kept);
            }
        }
        return value;
    }

    /**
     * @param type a declared type
     * @return true if the class of the type carries an adapter of its own, which decides the value
     */
    private static boolean adapted(Type type) {
        Class<?> raw = rawOf(type);
        return raw != null && adapted(raw.getAnnotation(JsonAdapter.class));
    }

    /**
     * @param annotation the annotation of a class or of a field, null without one
     * @return true if it names an adapter, a serializer or a deserializer, which decides what the
     *         value is: a factory may return null or the adapter of Gson, which reads the fields
     */
    private static boolean adapted(@Nullable JsonAdapter annotation) {
        return annotation != null
                && !TypeAdapterFactory.class.isAssignableFrom(annotation.value());
    }

    private static @Nullable Class<?> rawOf(Type type) {
        if (type instanceof Class<?> clazz) {
            return clazz;
        }
        if (type instanceof ParameterizedType parameterized
                && parameterized.getRawType() instanceof Class<?> raw) {
            return raw;
        }
        return null;
    }

    /**
     * @param rawClass a class
     * @return true if the values it holds are the fields of an object, worth converting
     */
    private static boolean hasFields(Class<?> rawClass) {
        return !rawClass.isPrimitive() && rawClass != String.class && rawClass != Object.class
                && !rawClass.isEnum() && !Number.class.isAssignableFrom(rawClass)
                && !rawClass.isInterface() && !rawClass.isArray();
    }

    /**
     * Replaces the type variables and the wildcards of a declared type by what the declaration
     * says, so that a value of a wildcard, of a raw container or of a variable is a value of
     * {@code Object}.
     *
     * @param type      the declared type
     * @param variables the type arguments of the declaration, by variable
     * @return the type to work with
     */
    private static Type resolve(Type type, Map<TypeVariable<?>, Type> variables) {
        if (type instanceof TypeVariable<?> variable) {
            Type declared = variables.get(variable);
            return declared == null ? boundOf(variable) : resolve(declared, variables);
        }
        if (type instanceof WildcardType wildcard) {
            Type[] upper = wildcard.getUpperBounds();
            return upper.length == 0 ? Object.class : resolve(upper[0], variables);
        }
        if (type instanceof ParameterizedType parameterized
                && parameterized.getRawType() instanceof Class<?> raw) {
            Type[] arguments = parameterized.getActualTypeArguments();
            Type[] resolved = new Type[arguments.length];
            boolean changed = false;
            for (int i = 0; i < arguments.length; i++) {
                resolved[i] = resolve(arguments[i], variables);
                changed |= resolved[i] != arguments[i];
            }
            return changed ? TypeToken.getParameterized(raw, resolved).getType() : type;
        }
        if (type instanceof GenericArrayType array) {
            Type component = resolve(array.getGenericComponentType(), variables);
            return component == array.getGenericComponentType() ? type
                    : TypeToken.getArray(component).getType();
        }
        return type;
    }

    /**
     * @param variable a variable the declaration does not bind
     * @return its bound when it is a class, {@code Object} otherwise
     */
    private static Type boundOf(TypeVariable<?> variable) {
        Type[] bounds = variable.getBounds();
        return bounds.length > 0 && bounds[0] instanceof Class<?> ? bounds[0] : Object.class;
    }

    /**
     * @param type a declared type
     * @return the type arguments of the declaration it names and of its superclasses, by variable
     */
    private static Map<TypeVariable<?>, Type> variables(Type type) {
        Map<TypeVariable<?>, Type> variables = new HashMap<>();
        fill(type, variables);
        return variables;
    }

    /**
     * @param type      a declaration, its type arguments resolved against the one of its subclass
     * @param variables the type arguments collected so far, by variable
     */
    private static void fill(Type type, Map<TypeVariable<?>, Type> variables) {
        Class<?> raw;
        if (type instanceof ParameterizedType parameterized
                && parameterized.getRawType() instanceof Class<?> parameterizedRaw) {
            raw = parameterizedRaw;
            TypeVariable<?>[] parameters = raw.getTypeParameters();
            Type[] arguments = parameterized.getActualTypeArguments();
            for (int i = 0; i < parameters.length && i < arguments.length; i++) {
                variables.putIfAbsent(parameters[i], arguments[i]);
            }
        } else if (type instanceof Class<?> clazz) {
            // a class without type argument still inherits the declaration of its superclass
            raw = clazz;
        } else {
            return;
        }
        Type parent = raw.getGenericSuperclass();
        if (parent != null) {
            // the superclass declares its own variables, which the arguments of this one resolve
            fill(resolve(parent, variables), variables);
        }
    }

    /** An {@code Object} value: a section becomes a configuration, a list a list of them. */
    private static Object toConfigurationValue(Object value, Set<Object> visited,
                                               Set<Object> kept) {
        if (value == null || value instanceof UnmodifiableConfig) {
            return value;
        }
        if (value.getClass() == UNTYPED_MAP) {
            if (kept.contains(value)) {
                // the dictionary was there before the read: it is not one Gson built
                return value;
            }
            Map<?, ?> map = (Map<?, ?>) value;
            if (!visited.add(map)) {
                return value;
            }
            Config config = Config.inMemory();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                config.set(List.of(String.valueOf(entry.getKey())),
                        toConfigurationValue(entry.getValue(), visited, kept));
            }
            return config;
        }
        if (value instanceof Collection<?> collection) {
            if (!visited.add(collection)) {
                return value;
            }
            List<Object> list = new ArrayList<>(collection.size());
            for (Object element : collection) {
                list.add(toConfigurationValue(element, visited, kept));
            }
            return list;
        }
        return value;
    }

    private static void convertMapValues(Object value, Type valueType,
                                         Map<TypeVariable<?>, Type> variables,
                                         Set<Object> visited, Set<Object> kept) {
        if (!(value instanceof Map<?, ?> map)) {
            return;
        }
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            Object converted = convert(entry.getValue(), valueType, variables, visited, kept);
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

    private static void convertElements(Object value, Type elementType,
                                        Map<TypeVariable<?>, Type> variables,
                                        Set<Object> visited, Set<Object> kept) {
        if (value instanceof List<?> list) {
            for (int i = 0; i < list.size(); i++) {
                Object converted = convert(list.get(i), elementType, variables, visited, kept);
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
                Object converted = convert(Array.get(value, i), elementType, variables, visited,
                        kept);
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

    private static void convertFields(Object value, Map<TypeVariable<?>, Type> variables,
                                      Set<Object> visited, Set<Object> kept) {
        for (Class<?> current = value.getClass(); current != null && current != Object.class;
             current = current.getSuperclass()) {
            for (Field field : current.getDeclaredFields()) {
                if (field.isSynthetic() || Modifier.isStatic(field.getModifiers())
                        || Modifier.isFinal(field.getModifiers())) {
                    continue;
                }
                if (adapted(field.getAnnotation(JsonAdapter.class))) {
                    // the adapter of the field decides what the value is: it is not ours to convert
                    continue;
                }
                try {
                    if (!field.canAccess(value)) {
                        field.setAccessible(true);
                    }
                    Object converted = convert(field.get(value), field.getGenericType(), variables,
                            visited, kept);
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
