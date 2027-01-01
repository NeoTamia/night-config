package re.neotamia.nightconfig.serde.jackson;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.NullObject;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.ConfigKeyDescriber;
import re.neotamia.nightconfig.core.serde.KeyEntry;
import re.neotamia.nightconfig.core.serde.SerdeException;
import re.neotamia.nightconfig.core.serde.TypeKeys;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Explains a recursion Jackson failed on (reviews of Phase 6): a cycle, which Jackson does not
 * detect when two objects hold each other, and a graph deeper than {@link #MAX_DEPTH}, become a
 * {@link SerdeException} with a bounded path, where Jackson gives a path of hundreds of keys. The
 * guard runs only after Jackson failed, never before: Jackson breaks many cycles itself (an object
 * identity, an ignoral or an inclusion of the back reference, a serializer of the back field),
 * which the walk of the engine does not see. The classes of errors of Jackson are initialized when
 * the engine is, so that an overflow in the deepest frame of Jackson leaves the JVM healthy.
 * <p>
 * The guard follows what the engine writes: the properties of a section (its description), the
 * elements of a collection and of an array of objects, the values of a dictionary. A single value
 * (a scalar, a constant, a configuration, a type of a serializer of the developer) stops it.
 */
final class WriteGuard {

    /** The deepest value the engine writes. */
    static final int MAX_DEPTH = 512;

    private final ConfigKeyDescriber describer;

    WriteGuard(@NotNull ConfigKeyDescriber describer) {
        this.describer = describer;
    }

    /**
     * @param value the value about to be written
     * @throws SerdeException if the value holds a cycle, or is nested deeper than
     *                        {@link #MAX_DEPTH}
     */
    void check(@Nullable Object value) {
        check(value, new ArrayList<>(), new IdentityHashMap<>(), null, null);
    }

    /**
     * Names the cycle or the depth Jackson failed on. Jackson keeps only the deepest references of
     * its path, which repeat the steps of the loop it went round, so the cycle named is the first
     * one of the value whose loop appears in that path: not a cycle Jackson breaks itself elsewhere
     * in the value (an object identity, for example). Without such a cycle, the first one found is
     * named.
     *
     * @param value       a value Jackson failed to write on a recursion
     * @param failure     the failure of Jackson, the cause of the error
     * @param jacksonPath the path Jackson reports, possibly empty
     * @return the error that names the cycle or the depth, with a bounded path, or null when the
     *         walk of the engine finds neither
     */
    @Nullable SerdeException find(@Nullable Object value, @NotNull Throwable failure,
                                  @NotNull List<Object> jacksonPath) {
        Search search = new Search(jacksonPath);
        try {
            check(value, new ArrayList<>(), new IdentityHashMap<>(), failure, search);
        } catch (SerdeException found) {
            return found;
        }
        return search.first == null ? null : cycle(search.first, failure);
    }

    /** The cycles met by a walk that looks for the one Jackson failed on. */
    private static final class Search {
        private final List<Object> jacksonPath;
        private @Nullable List<Object> first;

        private Search(List<Object> jacksonPath) {
            this.jacksonPath = jacksonPath;
        }

        /**
         * @param path the path of the object met again
         * @param loop the steps from its first place to the path
         * @return true if the loop is the one Jackson went round
         */
        private boolean matches(List<Object> path, List<Object> loop) {
            if (first == null) {
                first = List.copyOf(path);
            }
            return !loop.isEmpty() && Collections.indexOfSubList(jacksonPath, loop) >= 0;
        }
    }

    private static SerdeException cycle(List<Object> path, @Nullable Throwable failure) {
        return new SerdeException("The value holds a cycle: the object at "
                + JsonNodeConverter.render(bounded(path)) + " is one of the objects that hold"
                + " it, so it cannot be written as a configuration", failure, bounded(path));
    }

    private void check(@Nullable Object value, List<Object> path, Map<Object, Integer> onPath,
                       @Nullable Throwable failure, @Nullable Search search) {
        if (isLeaf(value)) {
            return;
        }
        if (path.size() > MAX_DEPTH) {
            throw new SerdeException("The value is nested more than " + MAX_DEPTH
                    + " levels deep, which the engine does not write", failure, bounded(path));
        }
        Integer firstPlace = onPath.get(value);
        if (firstPlace != null) {
            if (search == null
                    || search.matches(path, path.subList(firstPlace, path.size()))) {
                throw cycle(path, failure);
            }
            // a cycle Jackson did not fail on: the walk looks for another one
            return;
        }
        onPath.put(value, path.size());
        try {
            TypeKeys keys;
            try {
                keys = describer.describe(value.getClass());
            } catch (RuntimeException exception) {
                // the conversion reports what the describer refuses
                return;
            }
            if (keys instanceof TypeKeys.Section section) {
                for (KeyEntry entry : section.entries()) {
                    Field field = entry.field();
                    if (field == null || entry.writeSkip() == KeyEntry.Skip.ALWAYS) {
                        continue;
                    }
                    Object child;
                    try {
                        field.setAccessible(true);
                        child = field.get(value);
                    } catch (ReflectiveOperationException | RuntimeException exception) {
                        continue;
                    }
                    descend(child, entry.key(), path, onPath, failure, search);
                }
            } else if (keys instanceof TypeKeys.Value single) {
                if (single.reason() == TypeKeys.Value.Reason.COLLECTION) {
                    if (value instanceof Iterable<?> iterable) {
                        int index = 0;
                        for (Object element : iterable) {
                            descend(element, index++, path, onPath, failure, search);
                        }
                    } else if (value.getClass().isArray()
                            && !value.getClass().getComponentType().isPrimitive()) {
                        for (int i = 0; i < Array.getLength(value); i++) {
                            descend(Array.get(value, i), i, path, onPath, failure,
                                    search);
                        }
                    }
                } else if (single.reason() == TypeKeys.Value.Reason.MAP
                        && value instanceof Map<?, ?> map) {
                    for (Map.Entry<?, ?> entry : map.entrySet()) {
                        descend(entry.getValue(), String.valueOf(entry.getKey()), path, onPath,
                                failure, search);
                    }
                }
            }
        } finally {
            onPath.remove(value);
        }
    }

    private void descend(@Nullable Object child, Object step, List<Object> path,
                         Map<Object, Integer> onPath, @Nullable Throwable failure,
                         @Nullable Search search) {
        if (isLeaf(child)) {
            return;
        }
        path.add(step);
        try {
            check(child, path, onPath, failure, search);
        } finally {
            path.remove(path.size() - 1);
        }
    }

    private static List<Object> bounded(List<Object> path) {
        return List.copyOf(path.subList(0, Math.min(path.size(), JacksonSerdeEngine.MAX_PATH)));
    }

    private static boolean isLeaf(@Nullable Object value) {
        return value == null || value == NullObject.NULL_OBJECT || value instanceof CharSequence
                || value instanceof Number || value instanceof Boolean
                || value instanceof Character || value instanceof Enum<?>
                || value instanceof UnmodifiableConfig
                || value.getClass().isArray() && value.getClass().getComponentType().isPrimitive();
    }
}
