package re.neotamia.nightconfig.serde.gson;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.TypeAdapter;
import com.google.gson.TypeAdapterFactory;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.stream.JsonWriter;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.serde.SerdeException;

import java.io.IOException;
import java.io.StringReader;
import java.io.Writer;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.Type;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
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
 * refuses every value of a member and notes the path of each {@code skipValue()} call: a key whose
 * path is skipped is a key Gson does not read, and a key Gson reads fails in the reader before the
 * field is set, so nothing is written, not even into a static field, and the description is safe
 * for several threads (rule K7).</li>
 * </ul>
 * Four limits are documented (README). The write probe needs a fresh instance, and so does each of
 * the reads of the read probe: a description builds an instance of the class once for the write and
 * once per candidate key, which runs the constructor, or the {@code InstanceCreator} of the
 * developer, that many times. A class that Gson cannot construct, or whose constructor refuses the
 * default values, cannot be described; the probe raises a {@link SerdeException} that names the
 * class and the limit, with the original exception as cause. An adapter of the developer that
 * builds its value without asking the reader for one, and an adapter that catches
 * {@link Throwable} around its read, cannot be refused: Gson
 * assigns the value of the adapter to the field, and the key is described as read, whatever the
 * exclusions of the instance say. Such an adapter does not read the input of Gson either, since it
 * leaves the value in the reader. An adapter that skips the value is refused like any other read,
 * and the skip it asks for is the one the probe observes, so its key is described as skipped.
 */
final class GsonFieldProbe {

    private final Gson gson;

    GsonFieldProbe(@NotNull Gson gson) {
        this.gson = gson;
    }

    /**
     * What the write probe observes for a fresh instance of a type: the keys Gson writes, in write
     * order, and the fields that hold the instance itself.
     *
     * @param keys           the keys Gson writes
     * @param selfReferences the java names of the fields that hold the instance itself
     */
    record Written(@NotNull Set<String> keys, @NotNull Set<String> selfReferences) {
    }

    /**
     * Writes a fresh instance of this type, once: the keys Gson writes and the fields that hold the
     * instance are read from that one value, so that the constructor of the class, or the
     * {@code InstanceCreator} of the developer, runs once for the write probe.
     *
     * @param type the type to probe
     * @return the keys written and the fields that hold the instance itself
     * @throws SerdeException if the probe cannot build a fresh instance
     */
    @NotNull
    Written writtenOf(@NotNull Type type) {
        Class<?> raw = rawType(type);
        Object fresh = freshInstance(raw, type);
        Gson probe = gson.newBuilder()
                .registerTypeAdapterFactory(new NullFieldValues(raw))
                .create();
        JsonElement tree;
        try {
            tree = probe.toJsonTree(fresh, type);
        } catch (RuntimeException exception) {
            // the member being written when Gson failed is the one to blame (second review of the
            // PR): a write through a writer that notes the names finds its key
            throw new SerdeException("Cannot describe " + raw.getName()
                    + " with Gson: writing a fresh instance failed: " + exception.getMessage(),
                    exception, failingMember(probe, fresh, type));
        }
        Set<String> keys = new LinkedHashSet<>();
        if (tree instanceof JsonObject object) {
            keys.addAll(object.keySet());
        }
        return new Written(keys, selfReferencesOf(fresh));
    }

    /**
     * The fields a fresh instance points at itself: Gson writes a field that holds the object it
     * writes as nothing, and writes the same field as soon as it holds another value, so its
     * omission is one of the value, not one of the exclusions of the instance (code review of the
     * PR, comment 5091409299).
     *
     * @param fresh the instance the write probe wrote
     * @return the java names of the fields that hold it, empty when none does
     */
    private static Set<String> selfReferencesOf(@NotNull Object fresh) {
        Set<String> fields = new LinkedHashSet<>();
        for (Class<?> current = fresh.getClass();
             current != null && current != Object.class; current = current.getSuperclass()) {
            for (Field field : current.getDeclaredFields()) {
                if (field.isSynthetic() || Modifier.isStatic(field.getModifiers())
                        || !field.trySetAccessible()) {
                    continue;
                }
                try {
                    if (field.get(fresh) == fresh) {
                        fields.add(field.getName());
                    }
                } catch (IllegalAccessException ignored) {
                    // the field was made accessible just above: this cannot be reached
                }
            }
        }
        return fields;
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
        for (String key : candidates) {
            PathNotingReader reader = new PathNotingReader(singleKeyText(key));
            try {
                gson.fromJson(reader, type);
            } catch (ProbeRefusal expected) {
                // the reader refused the value of the member, or noted its skip
            } catch (RuntimeException ignored) {
                // Gson failed before it reached the value, which says nothing about the key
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

    /**
     * Writes the fresh instance again, through a writer that notes the key of each member of the
     * root object, to find the member whose write fails.
     *
     * @param probe the instance of Gson of the write probe
     * @param fresh the fresh instance whose write failed
     * @param type  the type it is written as
     * @return the key of the member being written when the write failed, or an empty path when the
     *         write failed outside the members of the root object
     */
    private static List<Object> failingMember(Gson probe, Object fresh, Type type) {
        MemberNotingWriter writer = new MemberNotingWriter();
        try {
            probe.toJson(fresh, type, writer);
        } catch (RuntimeException exception) {
            return writer.member == null ? List.of() : List.of(writer.member);
        }
        // the second write succeeded: nothing says which member failed the first one
        return List.of();
    }

    /** A writer that writes nothing and notes the key of the current member of the root. */
    private static final class MemberNotingWriter extends JsonWriter {

        private int depth;
        private @Nullable String member;

        private MemberNotingWriter() {
            super(Writer.nullWriter());
        }

        @Override
        public JsonWriter beginObject() throws IOException {
            depth++;
            return super.beginObject();
        }

        @Override
        public JsonWriter endObject() throws IOException {
            depth--;
            return super.endObject();
        }

        @Override
        public JsonWriter name(String name) throws IOException {
            if (depth == 1) {
                member = name;
            }
            return super.name(name);
        }
    }

    private static String singleKeyText(String key) {
        JsonObject text = new JsonObject();
        text.add(key, JsonNull.INSTANCE);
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
     * Refuses to read the value of a member, and notes the path of every value it skips.
     * <p>
     * Every adapter reads a value through the reader before it returns one: it peeks the token, or
     * asks for a string, a number, a boolean or a nested container. Refusing there, and not in an
     * adapter, covers the types whose adapter Gson places before any factory of the developer
     * ({@code Object}, {@code JsonElement}) and the adapters of {@code @JsonAdapter}, which no
     * other module can wrap: a key Gson reads fails in the reader, before the field is set, so
     * nothing is written, not even into a static field.
     * <p>
     * The refusal is a {@link ProbeRefusal}, an {@link Error}: Gson throws an
     * {@link IllegalStateException} for a value of the wrong type, and a lenient adapter of the
     * developer catches that class to fall back on a value of its own. Such an adapter would then
     * write the field, and a skip of its own would make the key look skipped. The paths of the
     * refused values are kept, so that a skip of a refused value is not counted as one of Gson.
     */
    private static final class PathNotingReader extends JsonReader {

        private final Set<String> skipped = new HashSet<>();

        /** The paths where a value was refused, whose skip would come from an adapter. */
        private final Set<String> refused = new HashSet<>();

        private PathNotingReader(String text) {
            super(new StringReader(text));
        }

        @Override
        public void skipValue() throws IOException {
            String path = getPath();
            if (refused.contains(path)) {
                // an adapter that caught the refusal tries to skip the value it was denied: the
                // key is read, and the value is not consumed, so the adapter cannot fall back
                throw new ProbeRefusal(path);
            }
            skipped.add(path);
            if (path.length() > 1) {
                // the skip is what the probe observes: a value the adapter of an excluded field
                // skips is a skipped key, and the read of the other keys is not needed
                throw new ProbeRefusal(path);
            }
            super.skipValue();
        }

        @Override
        public JsonToken peek() throws IOException {
            JsonToken token = super.peek();
            if (token != JsonToken.NAME && token != JsonToken.END_OBJECT
                    && token != JsonToken.END_ARRAY) {
                refuseTheValue();
            }
            return token;
        }

        @Override
        public void nextNull() throws IOException {
            refuseTheValue();
            super.nextNull();
        }

        @Override
        public String nextString() throws IOException {
            refuseTheValue();
            return super.nextString();
        }

        @Override
        public boolean nextBoolean() throws IOException {
            refuseTheValue();
            return super.nextBoolean();
        }

        @Override
        public double nextDouble() throws IOException {
            refuseTheValue();
            return super.nextDouble();
        }

        @Override
        public long nextLong() throws IOException {
            refuseTheValue();
            return super.nextLong();
        }

        @Override
        public int nextInt() throws IOException {
            refuseTheValue();
            return super.nextInt();
        }

        @Override
        public void beginArray() throws IOException {
            refuseTheValue();
            super.beginArray();
        }

        @Override
        public void beginObject() throws IOException {
            refuseTheValue();
            super.beginObject();
        }

        /** The root of the probe is read; the value of a member and the values below it are not. */
        private void refuseTheValue() {
            String path = getPath();
            if (path.length() > 1) {
                refused.add(path);
                throw new ProbeRefusal(path);
            }
        }
    }

    /** The refusal of the read probe: an error, which no adapter of the developer catches. */
    private static final class ProbeRefusal extends Error {

        private ProbeRefusal(String path) {
            super("The probe reads whether a key is skipped, not the value of a field, at " + path);
        }

        @Override
        public synchronized Throwable fillInStackTrace() {
            // the refusal is part of the description of every key: it needs no stack
            return this;
        }
    }
}
