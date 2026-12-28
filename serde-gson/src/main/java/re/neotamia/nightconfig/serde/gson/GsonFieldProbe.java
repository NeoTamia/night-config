package re.neotamia.nightconfig.serde.gson;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.TypeAdapter;
import com.google.gson.TypeAdapterFactory;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import org.jetbrains.annotations.NotNull;
import re.neotamia.nightconfig.core.serde.SerdeException;

import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.Type;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Observes what Gson writes and reads for the candidate fields of a class, instead of recomputing
 * its exclusion rules (research R12).
 * <p>
 * The exclusions of Gson depend on modifiers, on {@code @Expose}, on {@code @Since} and
 * {@code @Until}, and on the strategies of the developer, and the object that would give them back
 * ({@code Gson.excluder()}) belongs to a package the Gson module does not export (research R18).
 * The probe therefore looks at the result:
 * <ul>
 * <li>on write, a fresh instance is written with a copy of the derived instance whose field
 * adapters write {@code null}, so as not to descend into the values; the keys of the object
 * obtained are the written keys, in order;</li>
 * <li>on read, for each candidate key, the text {@code {"key": null}} is read with a reader that
 * notes the path of each {@code skipValue()} call: a key whose path is skipped is a key Gson does
 * not read. A static field is a key when the exclusions of the instance keep the static modifiers,
 * and Gson then writes the null of the probe into it: the static fields of the class are saved
 * before each read and restored after it, so that describing a type never changes the state of the
 * program.</li>
 * </ul>
 * Two limits are documented (README): the write probe needs a fresh instance, so a class that Gson
 * cannot construct, or whose constructor refuses the default values, cannot be described; the probe
 * raises a {@link SerdeException} that names the class and the limit, with the original exception
 * as cause.
 */
final class GsonFieldProbe {

    private final Gson gson;

    GsonFieldProbe(@NotNull Gson gson) {
        this.gson = gson;
    }

    /**
     * The keys Gson writes for a fresh instance of this type, in write order.
     *
     * @param type the type to probe
     * @return the written keys
     * @throws SerdeException if the probe cannot build a fresh instance
     */
    @NotNull
    Set<String> writtenKeys(@NotNull Type type) {
        Class<?> raw = rawType(type);
        Object fresh = freshInstance(raw, type);
        Gson probe = gson.newBuilder()
                .registerTypeAdapterFactory(new NullFieldValues(raw))
                .create();
        JsonElement tree;
        try {
            tree = probe.toJsonTree(fresh, type);
        } catch (RuntimeException exception) {
            throw new SerdeException("Cannot describe " + raw.getName()
                    + " with Gson: writing a fresh instance failed: " + exception.getMessage(),
                    exception);
        }
        Set<String> keys = new LinkedHashSet<>();
        if (tree instanceof JsonObject object) {
            keys.addAll(object.keySet());
        }
        return keys;
    }

    /**
     * The candidate keys that Gson does not read: it skips their value.
     *
     * @param type       the type to probe
     * @param candidates the keys to test
     * @return the keys skipped on read
     */
    @NotNull
    Set<String> skippedOnRead(@NotNull Type type, @NotNull Collection<String> candidates) {
        Set<String> skipped = new HashSet<>();
        Map<Field, Object> statics = staticFields(rawType(type));
        for (String key : candidates) {
            PathNotingReader reader = new PathNotingReader(singleKeyText(key));
            try {
                gson.fromJson(reader, type);
            } catch (RuntimeException ignored) {
                // the adapter of the key may refuse a null value: the skip is already noted
            } finally {
                restore(statics);
            }
            if (reader.skipped.contains("$." + key)) {
                skipped.add(key);
            }
        }
        return skipped;
    }

    /**
     * @param raw the class the probe reads
     * @return the value of each static field of the class and of its superclasses, by field
     */
    private static Map<Field, Object> staticFields(Class<?> raw) {
        Map<Field, Object> values = new LinkedHashMap<>();
        for (Class<?> current = raw; current != null && current != Object.class;
             current = current.getSuperclass()) {
            for (Field field : current.getDeclaredFields()) {
                int modifiers = field.getModifiers();
                if (!Modifier.isStatic(modifiers) || Modifier.isFinal(modifiers)
                        || field.isSynthetic()) {
                    continue;
                }
                try {
                    field.setAccessible(true);
                    values.put(field, field.get(null));
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // a static field the probe cannot reach keeps the value Gson gives it
                }
            }
        }
        return values;
    }

    /**
     * @param values the value of each static field, as {@link #staticFields(Class)} read them
     */
    private static void restore(Map<Field, Object> values) {
        for (Map.Entry<Field, Object> entry : values.entrySet()) {
            try {
                entry.getKey().set(null, entry.getValue());
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // a static field the probe cannot write keeps the value Gson gave it
            }
        }
    }

    private Object freshInstance(Class<?> raw, Type type) {
        try {
            Object fresh = gson.fromJson(new JsonObject(), type);
            if (fresh == null) {
                throw new SerdeException("Cannot describe " + raw.getName()
                        + " with Gson: no instance can be created to observe the keys. Register an"
                        + " InstanceCreator that returns a valid instance");
            }
            return fresh;
        } catch (SerdeException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new SerdeException("Cannot describe " + raw.getName()
                    + " with Gson: the probe needs a fresh instance, and Gson cannot create one"
                    + " (no usable no-argument constructor, or a constructor that refuses the"
                    + " default values). Register an InstanceCreator that returns a valid instance",
                    exception);
        }
    }

    private static String singleKeyText(String key) {
        StringWriter text = new StringWriter();
        try (JsonWriter writer = new JsonWriter(text)) {
            writer.beginObject();
            writer.name(key);
            writer.nullValue();
            writer.endObject();
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot build the probe text of the key " + key,
                    exception);
        }
        return text.toString();
    }

    private static Class<?> rawType(Type type) {
        return type instanceof Class<?> clazz ? clazz : TypeToken.get(type).getRawType();
    }

    /** Replaces the adapter of every field type by one that writes {@code null}. */
    private static final class NullFieldValues implements TypeAdapterFactory {

        private final Class<?> root;

        private NullFieldValues(Class<?> root) {
            this.root = root;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> TypeAdapter<T> create(Gson gson, TypeToken<T> type) {
            if (type.getRawType() == root) {
                return null;
            }
            return (TypeAdapter<T>) new NullValue();
        }
    }

    private static final class NullValue extends TypeAdapter<Object> {

        @Override
        public void write(JsonWriter out, Object value) throws IOException {
            out.nullValue();
        }

        @Override
        public Object read(JsonReader in) {
            throw new UnsupportedOperationException("The probe only writes");
        }
    }

    /** Notes the path of every value it skips. */
    private static final class PathNotingReader extends JsonReader {

        private final Set<String> skipped = new HashSet<>();

        private PathNotingReader(String text) {
            super(new StringReader(text));
        }

        @Override
        public void skipValue() throws IOException {
            skipped.add(getPath());
            super.skipValue();
        }
    }
}
