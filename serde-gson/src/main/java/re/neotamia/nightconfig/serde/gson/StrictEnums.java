package re.neotamia.nightconfig.serde.gson;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.google.gson.JsonSyntaxException;
import com.google.gson.TypeAdapter;
import com.google.gson.TypeAdapterFactory;
import com.google.gson.annotations.SerializedName;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Refuses an unknown enum constant instead of reading it as {@code null} (FR-015, research R9).
 * <p>
 * Gson returns {@code null} when no constant matches the name it reads, whatever the name was
 * written under ({@code @SerializedName} included). For a configuration, a silent {@code null}
 * replaces a value without telling the user, which rule D1 of the contracts forbids: the adapter
 * raises an error that names the constant, the enum and the accepted names, and the engine turns it
 * into a {@link re.neotamia.nightconfig.core.serde.SerdeException} at the path of the field.
 * <p>
 * The accepted names are the ones the delegate adapter writes, plus the
 * {@code @SerializedName#alternate} names, so a constant renamed by {@code @SerializedName} is
 * accepted under its written name only: Gson also matches the {@code toString()} of the constant,
 * which would let the Java name of a renamed constant through.
 */
final class StrictEnums implements TypeAdapterFactory {

    static final StrictEnums INSTANCE = new StrictEnums();

    private static final Class<?> BUILT_IN_ADAPTER = builtInAdapterClass();

    private StrictEnums() {
    }

    /**
     * Recognizes the built-in adapter of Gson by its class. A probe enum of the module and a
     * throwaway instance give it once: no {@link Gson} is kept alive by a static field, so a
     * plugin class loader stays collectable across reloads.
     *
     * @return the class of the built-in enum adapter of Gson
     */
    private static Class<?> builtInAdapterClass() {
        return new Gson().getAdapter(Probe.class).getClass();
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> TypeAdapter<T> create(@NotNull Gson gson, @NotNull TypeToken<T> type) {
        Class<?> raw = type.getRawType();
        if (!Enum.class.isAssignableFrom(raw) || raw == Enum.class) {
            return null;
        }
        TypeAdapter<T> delegate = gson.getDelegateAdapter(this, type);
        // an adapter of the developer for this enum has another class and stays as it is (FR-010)
        if (delegate.getClass() != BUILT_IN_ADAPTER) {
            return null;
        }
        // the body of an enum constant is an anonymous subclass of the enum, whose constants are
        // the ones of the enum: the declaration gives them
        return (TypeAdapter<T>) new StrictEnumAdapter<>(UnnamedClasses.enumDeclaration(raw),
                delegate);
    }

    /**
     * @param adapter an adapter of an engine
     * @return the adapter this factory wraps, or {@code null} if the adapter is not one of this
     *         factory
     */
    static @Nullable TypeAdapter<?> wrapped(@NotNull TypeAdapter<?> adapter) {
        if (adapter instanceof StrictEnumAdapter<?> strict) {
            return strict.delegate;
        }
        return null;
    }

    private static final class StrictEnumAdapter<T> extends TypeAdapter<T> {

        private final Class<?> type;
        private final TypeAdapter<T> delegate;

        /** The accepted names, computed on the first read of the adapter. */
        private List<String> accepted;

        private StrictEnumAdapter(Class<?> type, TypeAdapter<T> delegate) {
            this.type = type;
            this.delegate = delegate;
        }

        @Override
        public void write(JsonWriter out, T value) throws IOException {
            delegate.write(out, value);
        }

        @Override
        @SuppressWarnings("unchecked")
        public T read(JsonReader in) throws IOException {
            JsonElement element = JsonParser.parseReader(in);
            if (!element.isJsonNull()) {
                String name = element.isJsonPrimitive() ? element.getAsString()
                        : element.toString();
                List<String> accepted = acceptedNames();
                if (!accepted.contains(name)) {
                    throw new JsonSyntaxException("Unknown constant " + element + " for the enum "
                            + type.getName() + "; accepted names: "
                            + String.join(", ", accepted));
                }
            }
            return delegate.fromJsonTree(element);
        }

        /**
         * @return the names the delegate writes, plus the alternates of {@code @SerializedName};
         *         computed once, an adapter being used for every read of its enum
         */
        private List<String> acceptedNames() {
            List<String> names = accepted;
            if (names == null) {
                names = List.copyOf(computeAcceptedNames());
                accepted = names;
            }
            return names;
        }

        @SuppressWarnings("unchecked")
        private List<String> computeAcceptedNames() {
            List<String> names = new ArrayList<>();
            for (Object constant : type.getEnumConstants()) {
                JsonElement written = delegate.toJsonTree((T) constant);
                names.add(written.isJsonPrimitive() ? written.getAsString() : written.toString());
                SerializedName serialized = serializedName((Enum<?>) constant);
                if (serialized != null) {
                    names.addAll(List.of(serialized.alternate()));
                }
            }
            return names;
        }

        @Nullable
        private SerializedName serializedName(@NotNull Enum<?> constant) {
            try {
                return type.getField(constant.name()).getAnnotation(SerializedName.class);
            } catch (NoSuchFieldException | RuntimeException exception) {
                return null;
            }
        }
    }

    /** The enum whose adapter class recognizes the built-in adapter of Gson. */
    private enum Probe {
        INSTANCE
    }
}
