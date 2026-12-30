package re.neotamia.nightconfig.serde.gson;

import com.google.gson.Gson;
import com.google.gson.TypeAdapter;
import com.google.gson.annotations.JsonAdapter;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.serde.ConfigKeyDescriber;
import re.neotamia.nightconfig.core.serde.KeyEntry;
import re.neotamia.nightconfig.core.serde.TypeKeys;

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
import java.util.Optional;
import java.util.Set;

/**
 * Finds the path of a conversion error (research R11, contract key-access § 6).
 * <p>
 * Gson exposes no structured path, and its text path cannot be parsed reliably. Only on the error
 * path, a diagnostic pass descends the object (write) or the tree (read) member by member, with the
 * same adapters, down to the deepest element that still fails; its path is the path of the error.
 * If the pass does not reproduce the failure, the path stays empty.
 * <p>
 * The descent follows the shape Gson gives a value: the members that the description of the class
 * binds ({@link GsonKeyDescriber}, through the description of the engine, which caches it safely
 * for several threads), which honours every exclusion of Gson, {@code @Expose}, exclusion
 * strategies and versions included, the entries of a dictionary under the text of their key, the
 * elements of a collection or of an array under their index. The element type is the one the
 * declaration gives, so that the descent reads a dictionary or an array with the adapter of its
 * values, not with the adapter of {@code Object}.
 * <p>
 * The keys are those of the description, not a recomputation of the rules of Gson: a field that
 * Gson does not read, or does not write, is opaque, and so is a field of a class the engine writes
 * as a single value. A class the describer refuses falls back on the candidates of
 * {@link GsonFields}, minus its static, transient and {@code @JsonAdapter} fields.
 * <p>
 * The descent stops on an opaque value, on a node already visited, and at a bounded depth, so that
 * a cyclic object graph cannot loop.
 */
final class GsonErrorLocator {

    private static final int MAX_DEPTH = 24;

    private final Gson gson;

    /**
     * The engine, which owns the description (its cache is safe for several threads), the fields a
     * read binds and the adapters that read and write the keys of a dictionary.
     */
    private final GsonSerdeEngine engine;

    GsonErrorLocator(@NotNull Gson gson, @NotNull GsonSerdeEngine engine) {
        this.gson = gson;
        this.engine = engine;
    }

    /**
     * @param source the object whose conversion failed
     * @return the deepest path where the failure is reproduced, or an empty path
     */
    @NotNull
    List<Object> forWrite(@NotNull Object source) {
        try {
            Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());
            return deepestWrite(source, source.getClass(), new ArrayList<>(), visited, 0);
        } catch (RuntimeException ignored) {
            return List.of();
        }
    }

    /**
     * @param tree       the tree whose conversion failed
     * @param targetType the type the tree was read into
     * @return the deepest path where the failure is reproduced, or an empty path
     */
    @NotNull
    List<Object> forRead(@NotNull JsonElement tree, @NotNull Type targetType) {
        try {
            return deepestRead(tree, targetType, new ArrayList<>(), 0);
        } catch (RuntimeException ignored) {
            return List.of();
        }
    }

    private List<Object> deepestWrite(Object value, Type type, List<Object> path,
                                      Set<Object> visited, int depth) {
        try {
            gson.getAdapter(TypeToken.get(type));
            gson.toJsonTree(value, type);
            return List.of();
        } catch (RuntimeException failure) {
            if (depth >= MAX_DEPTH || value == null || !visited.add(value)) {
                return new ArrayList<>(path);
            }
            if (value instanceof Map<?, ?> map) {
                Type entryType = typeArgument(type, 1);
                Type keyType = typeArgument(type, 0);
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    // the name of the entry is the one Gson writes for the key: an enum under its
                    // @SerializedName, a number under the text of the configuration
                    // (code review of the PR, comment 5091409261)
                    path.add(engine.writtenKey(entry.getKey(), keyType));
                    List<Object> deeper = deepestWrite(entry.getValue(),
                            valueType(entryType, entry.getValue()), path, visited, depth + 1);
                    if (!deeper.isEmpty()) {
                        return deeper;
                    }
                    path.remove(path.size() - 1);
                }
                return new ArrayList<>(path);
            }
            if (value.getClass().isArray()) {
                return deepestWriteArray(value, type, path, visited, depth);
            }
            if (value instanceof Collection<?> collection) {
                Type component = elementType(type);
                int index = 0;
                for (Object element : collection) {
                    path.add(index);
                    List<Object> deeper = deepestWrite(element, valueType(component, element), path,
                            visited, depth + 1);
                    if (!deeper.isEmpty()) {
                        return deeper;
                    }
                    path.remove(path.size() - 1);
                    index++;
                }
                return new ArrayList<>(path);
            }
            for (GsonFields.Candidate candidate : GsonFields.candidates(gson, value.getClass())) {
                if (!writes(value.getClass(), candidate.field())) {
                    continue;
                }
                Object fieldValue = fieldValue(candidate.field(), value);
                path.add(candidate.key());
                List<Object> deeper = deepestWrite(fieldValue,
                        valueType(candidate.valueType(), fieldValue), path, visited, depth + 1);
                if (!deeper.isEmpty()) {
                    return deeper;
                }
                path.remove(path.size() - 1);
            }
            return new ArrayList<>(path);
        }
    }

    private List<Object> deepestWriteArray(Object array, Type type, List<Object> path,
                                           Set<Object> visited, int depth) {
        Type component = elementType(type);
        int length = Array.getLength(array);
        for (int index = 0; index < length; index++) {
            Object element = Array.get(array, index);
            path.add(index);
            List<Object> deeper = deepestWrite(element, valueType(component, element), path,
                    visited, depth + 1);
            if (!deeper.isEmpty()) {
                return deeper;
            }
            path.remove(path.size() - 1);
        }
        return new ArrayList<>(path);
    }

    private List<Object> deepestRead(JsonElement tree, Type type, List<Object> path, int depth) {
        try {
            gson.fromJson(tree, type);
            return List.of();
        } catch (RuntimeException failure) {
            if (depth >= MAX_DEPTH) {
                return new ArrayList<>(path);
            }
            if (tree instanceof JsonArray array) {
                Type component = elementType(type);
                for (int i = 0; i < array.size(); i++) {
                    path.add(i);
                    List<Object> deeper = deepestRead(array.get(i), component, path, depth + 1);
                    if (!deeper.isEmpty()) {
                        return deeper;
                    }
                    path.remove(path.size() - 1);
                }
                return new ArrayList<>(path);
            }
            Class<?> raw = rawType(type);
            if (tree instanceof JsonObject object && raw != null) {
                if (Map.class.isAssignableFrom(raw)) {
                    return deepestReadMap(object, type, path, depth);
                }
                return deepestReadMembers(object, type, path, depth);
            }
            return new ArrayList<>(path);
        }
    }

    private List<Object> deepestReadMap(JsonObject object, Type type, List<Object> path,
                                        int depth) {
        Type entryType = typeArgument(type, 1);
        Type keyType = typeArgument(type, 0);
        for (Map.Entry<String, JsonElement> member : object.entrySet()) {
            path.add(member.getKey());
            if (engine.readKey(member.getKey(), keyType) == null) {
                // the key itself cannot be read: it is the member at fault
                // (code review of the PR, comment 5091409274)
                return new ArrayList<>(path);
            }
            List<Object> deeper = deepestRead(member.getValue(), entryType, path, depth + 1);
            if (!deeper.isEmpty()) {
                return deeper;
            }
            path.remove(path.size() - 1);
        }
        return new ArrayList<>(path);
    }

    private List<Object> deepestReadMembers(JsonObject object, Type type, List<Object> path,
                                            int depth) {
        for (Map.Entry<String, JsonElement> member : object.entrySet()) {
            // a key the class does not read, or that an adapter of the developer writes as a
            // single value, is opaque: the descent does not enter it, and it cannot be blamed
            Type valueType = readType(type, member.getKey());
            if (valueType == null) {
                continue;
            }
            path.add(member.getKey());
            List<Object> deeper = deepestRead(member.getValue(), valueType, path, depth + 1);
            if (!deeper.isEmpty()) {
                return deeper;
            }
            path.remove(path.size() - 1);
        }
        return new ArrayList<>(path);
    }

    /**
     * @param raw   the class of an object the descent writes
     * @param field one of its fields
     * @return true if the engine writes the field as a key
     */
    private boolean writes(Class<?> raw, Field field) {
        Optional<TypeKeys> keys = describe(raw);
        if (keys.isEmpty()) {
            return GsonFields.isKey(field);
        }
        if (!(keys.get() instanceof TypeKeys.Section section)) {
            return false;
        }
        for (KeyEntry entry : section.entries()) {
            if (field.equals(entry.field())) {
                return bindable(entry.field()) && entry.writeSkip() == KeyEntry.Skip.NEVER;
            }
        }
        return false;
    }

    /**
     * @param raw the class an object of the tree is read into
     * @param key a key of the tree
     * @return the declared type of the member that reads the key, or null when the member is opaque
     */
    private @Nullable Type readType(Type type, String key) {
        // the field Gson binds comes first, and the type of the member is resolved against the
        // declared type of the object (code review of the PR, comments 5091409266 and 5091409280)
        for (KeyEntry entry : engine.readEntriesFor(type, key)) {
            if (bindable(entry.field())) {
                return entry.valueType();
            }
        }
        Class<?> raw = rawType(type);
        if (raw == null || !describe(raw).isEmpty()) {
            return null;
        }
        // a class the describer refuses: the candidates of GsonFields are the fallback
        GsonFields.Candidate candidate = GsonFields.find(gson, type, key);
        if (candidate == null || !GsonFields.isKey(candidate.field())) {
            return null;
        }
        return candidate.valueType();
    }

    /**
     * @param field the field of a member described as a key
     * @return true if the descent can read or write the field with its declared type: the adapter
     *         of
     *         {@code @JsonAdapter} applies to the field alone, so another type is opaque
     */
    private static boolean bindable(@Nullable Field field) {
        return field == null || field.getAnnotation(JsonAdapter.class) == null;
    }

    /**
     * A failure is not kept: an error of the description comes from the class itself (a class Gson
     * cannot instantiate, rule K5), which the engine does not cache either.
     *
     * @param raw a class
     * @return the description of the class, or an empty optional when the describer refuses it
     */
    private Optional<TypeKeys> describe(Class<?> raw) {
        try {
            return Optional.of(engine.describeForLocator(raw));
        } catch (RuntimeException exception) {
            return Optional.empty();
        }
    }

    @Nullable
    private static Object fieldValue(Field field, Object instance) {
        // a static field belongs to its class and takes no receiver: a non-null one makes
        // canAccess and get throw, which hides the value the locator needs
        // (code review of the PR, comment 5091409293)
        Object receiver = Modifier.isStatic(field.getModifiers()) ? null : instance;
        try {
            if (!field.canAccess(receiver)) {
                field.setAccessible(true);
            }
            return field.get(receiver);
        } catch (ReflectiveOperationException | RuntimeException exception) {
            return null;
        }
    }

    /**
     * Mirrors Gson's runtime adapter selection. A subtype's reflective adapter takes over
     * for a reflective or untyped declaration. An explicitly adapted declaration keeps its
     * writer when the subtype has only the reflective adapter.
     *
     * @param declared the type the declaration gives to a value
     * @param value    the value read, used when the declaration does not decide alone
     * @return the type to descend with
     */
    private Type valueType(Type declared, @Nullable Object value) {
        if (value == null || !(declared instanceof Class<?> raw)) {
            // a parameterized declaration is the one of the element: its arguments are what the
            // locator needs, and a value of no declared type is any class
            return declared;
        }
        if (Modifier.isFinal(raw.getModifiers())) {
            return declared;
        }
        Class<?> runtime = value.getClass();
        if (!raw.isAssignableFrom(runtime) || raw == runtime) {
            return declared;
        }
        TypeAdapter<?> declaredAdapter = gson.getAdapter(TypeToken.get(declared));
        TypeAdapter<?> runtimeAdapter = gson.getAdapter(runtime);
        return raw == Object.class || GsonKeyDescriber.isReflective(declaredAdapter)
                || !GsonKeyDescriber.isReflective(runtimeAdapter) ? runtime : declared;
    }

    private static Type elementType(Type type) {
        if (type instanceof Class<?> clazz && clazz.isArray()) {
            return clazz.getComponentType();
        }
        return typeArgument(type, 0);
    }

    @Nullable
    private static Class<?> rawType(Type type) {
        if (type instanceof Class<?> clazz) {
            return clazz;
        }
        try {
            return TypeToken.get(type).getRawType();
        } catch (RuntimeException exception) {
            return null;
        }
    }

    private static Type typeArgument(Type type, int index) {
        if (type instanceof ParameterizedType parameterized
                && parameterized.getActualTypeArguments().length > index) {
            return parameterized.getActualTypeArguments()[index];
        }
        return Object.class;
    }
}
