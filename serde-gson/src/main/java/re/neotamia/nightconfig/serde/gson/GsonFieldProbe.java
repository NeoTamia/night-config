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
import java.lang.reflect.Type;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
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
 * not read. The read runs with a copy of the derived instance whose field adapters refuse every
 * value, so that a key Gson reads fails before the field is set: nothing is written, not even into
 * a static field, and the description is safe for several threads (rule K7).</li>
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
        Class<?> raw = rawType(type);
        Gson probe = gson.newBuilder()
                .registerTypeAdapterFactory(new ThrowingFieldReads(raw))
                .create();
        Set<String> skipped = new HashSet<>();
        for (String key : candidates) {
            PathNotingReader reader = new PathNotingReader(singleKeyText(key));
            try {
                probe.fromJson(reader, type);
            } catch (RuntimeException ignored) {
                // a key Gson reads reaches the adapter that refuses the null of the probe, before
                // the field is set; a key it skips never reaches one
            }
            if (reader.skipped.contains("$." + key)) {
                skipped.add(key);
            }
        }
        return skipped;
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

    /**
     * Refuses to read any value, so that the read probe cannot write into the object it reads: a
     * key Gson reads asks for the value of the field and fails before the field is set, and a key
     * it skips is skipped before any adapter runs.
     */
    private static final class ThrowingFieldReads implements TypeAdapterFactory {

        private final Class<?> root;

        private ThrowingFieldReads(Class<?> root) {
            this.root = root;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> TypeAdapter<T> create(Gson gson, TypeToken<T> type) {
            if (type.getRawType() == root) {
                // the class as the type of one of its own fields, a singleton for example: it
                // reads at the root, and refuses to read anywhere else
                return (TypeAdapter<T>) new RootRead<>(gson.getDelegateAdapter(this, type));
            }
            return (TypeAdapter<T>) new ReadRefusal();
        }
    }

    /** Reads the root of the probe, and refuses to read a value of a field. */
    private static final class RootRead<T> extends TypeAdapter<T> {

        private final TypeAdapter<T> delegate;

        private RootRead(TypeAdapter<T> delegate) {
            this.delegate = delegate;
        }

        @Override
        public void write(JsonWriter out, T value) throws IOException {
            delegate.write(out, value);
        }

        @Override
        public T read(JsonReader in) throws IOException {
            if (!"$".equals(in.getPath())) {
                throw new IllegalStateException("The probe only reads the root of "
                        + "a value, not the value of a field, at " + in.getPath());
            }
            return delegate.read(in);
        }
    }

    /** Refuses to read, whatever the value is. */
    private static final class ReadRefusal extends TypeAdapter<Object> {

        @Override
        public void write(JsonWriter out, Object value) throws IOException {
            out.nullValue();
        }

        @Override
        public Object read(JsonReader in) {
            throw new IllegalStateException("The probe reads whether a key is skipped, "
                    + "not the value of a field, at " + in.getPath());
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
