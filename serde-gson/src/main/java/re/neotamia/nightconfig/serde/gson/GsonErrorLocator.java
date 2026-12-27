package re.neotamia.nightconfig.serde.gson;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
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
 * Finds the path of a conversion error (research R11, contract key-access § 6).
 * <p>
 * Gson exposes no structured path, and its text path cannot be parsed reliably. Only on the error
 * path, a diagnostic pass descends the object (write) or the tree (read) member by member, with the
 * same adapters, down to the deepest element that still fails; its path is the path of the error.
 * If the pass does not reproduce the failure, the path stays empty.
 * <p>
 * The descent follows the shape Gson gives a value: the members of a class that Gson binds (a
 * static, transient or {@code @JsonAdapter} field is an opaque value and is not entered), the
 * entries of a dictionary under the text of their key, the elements of a collection or of an array
 * under their index. The element type is the one the declaration gives, so that the descent reads a
 * dictionary or an array with the adapter of its values, not with the adapter of {@code Object}.
 * <p>
 * The descent stops on an opaque value, on a node already visited, and at a bounded depth, so that
 * a cyclic object graph cannot loop.
 */
final class GsonErrorLocator {

    private static final int MAX_DEPTH = 24;

    private final Gson gson;

    GsonErrorLocator(@NotNull Gson gson) {
        this.gson = gson;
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
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    path.add(String.valueOf(entry.getKey()));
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
                if (!GsonFields.isKey(candidate.field())) {
                    continue;
                }
                Object fieldValue = fieldValue(candidate.field(), value);
                path.add(candidate.key());
                List<Object> deeper = deepestWrite(fieldValue, candidate.valueType(), path, visited,
                        depth + 1);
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
                return deepestReadMembers(object, raw, path, depth);
            }
            return new ArrayList<>(path);
        }
    }

    private List<Object> deepestReadMap(JsonObject object, Type type, List<Object> path,
                                        int depth) {
        Type entryType = typeArgument(type, 1);
        for (Map.Entry<String, JsonElement> member : object.entrySet()) {
            path.add(member.getKey());
            List<Object> deeper = deepestRead(member.getValue(), entryType, path, depth + 1);
            if (!deeper.isEmpty()) {
                return deeper;
            }
            path.remove(path.size() - 1);
        }
        return new ArrayList<>(path);
    }

    private List<Object> deepestReadMembers(JsonObject object, Class<?> raw, List<Object> path,
                                            int depth) {
        for (Map.Entry<String, JsonElement> member : object.entrySet()) {
            // a key the class does not bind, or that an adapter of the developer writes as a
            // single value, is opaque: the descent does not enter it, and it cannot be blamed
            GsonFields.Candidate candidate = GsonFields.find(gson, raw, member.getKey());
            if (candidate == null || !GsonFields.isKey(candidate.field())) {
                continue;
            }
            path.add(member.getKey());
            List<Object> deeper = deepestRead(member.getValue(), candidate.valueType(), path,
                    depth + 1);
            if (!deeper.isEmpty()) {
                return deeper;
            }
            path.remove(path.size() - 1);
        }
        return new ArrayList<>(path);
    }

    @Nullable
    private static Object fieldValue(Field field, Object instance) {
        try {
            if (!field.canAccess(instance)) {
                field.setAccessible(true);
            }
            return field.get(instance);
        } catch (ReflectiveOperationException | RuntimeException exception) {
            return null;
        }
    }

    /**
     * @param declared the type the declaration gives to a value
     * @param value    the value read, used when the declaration is erased
     * @return the type to descend with
     */
    private static Type valueType(Type declared, @Nullable Object value) {
        if (declared == Object.class && value != null) {
            return value.getClass();
        }
        return declared;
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
