package re.neotamia.nightconfig.serde.gson;

import com.google.gson.Gson;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSyntaxException;
import com.google.gson.TypeAdapter;
import com.google.gson.TypeAdapterFactory;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import com.google.gson.stream.JsonWriter;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;

/**
 * Keeps the Java type of the integral numbers, primitive and boxed, in both directions (FR-014,
 * contract engine-modules G3).
 * <p>
 * Gson writes an {@code int}, a {@code short} or a {@code byte} as a {@code long} of its tree,
 * which would reach the configuration as a {@code Long}, whereas the default engine writes the very
 * type of the field. On read, Gson truncates a decimal towards an integer, whereas the default
 * engine refuses a lossy conversion.
 * <p>
 * The factory applies only if the delegate adapter is the built-in one: an adapter registered by
 * the developer for these types is left untouched (FR-010). The built-in adapters are singletons
 * shared by every Gson instance, so they are recognized by identity, against the eight adapters
 * read once from a throwaway instance and kept by {@link BuiltIn#INSTANCE}: no {@link Gson} is kept
 * alive by a static field, so a plugin class loader stays collectable across reloads.
 */
final class IntegralNumbers implements TypeAdapterFactory {

    static final IntegralNumbers INSTANCE = new IntegralNumbers();

    private IntegralNumbers() {
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> TypeAdapter<T> create(@NotNull Gson gson, @NotNull TypeToken<T> type) {
        Class<?> raw = type.getRawType();
        if (raw != byte.class && raw != Byte.class
                && raw != short.class && raw != Short.class
                && raw != int.class && raw != Integer.class
                && raw != long.class && raw != Long.class) {
            return null;
        }
        TypeAdapter<T> delegate = gson.getDelegateAdapter(this, type);
        if (delegate != BuiltIn.INSTANCE.adapter(raw)) {
            return null;
        }
        return (TypeAdapter<T>) new IntegralAdapter<>(raw, delegate);
    }

    /**
     * @param adapter an adapter of an engine
     * @return the adapter this factory wraps, or {@code null} if the adapter is not one of this
     *         factory
     */
    static @Nullable TypeAdapter<?> wrapped(@NotNull TypeAdapter<?> adapter) {
        if (adapter instanceof IntegralAdapter<?> integral) {
            return integral.delegate;
        }
        return null;
    }

    private static final class IntegralAdapter<T> extends TypeAdapter<T> {

        private final Class<?> type;
        private final TypeAdapter<T> delegate;

        private IntegralAdapter(Class<?> type, TypeAdapter<T> delegate) {
            this.type = type;
            this.delegate = delegate;
        }

        @Override
        public void write(JsonWriter out, T value) throws IOException {
            if (value == null) {
                out.nullValue();
                return;
            }
            // value(Number) keeps the type in the tree, value(long) would make it a Long
            out.value((Number) value);
        }

        @Override
        @SuppressWarnings("unchecked")
        public T read(JsonReader in) throws IOException {
            JsonToken token = in.peek();
            if (token == JsonToken.NULL) {
                in.nextNull();
                return null;
            }
            if (token == JsonToken.STRING) {
                // a quoted integer takes the same range check as a numeric one: the built-in
                // adapter of the lower bound of Gson reads an unsigned byte and short as a
                // negative one, where a numeric literal is refused (code review of the PR,
                // comment 5091409323)
                String text = in.nextString();
                BigInteger quoted = integralOrNull(text);
                if (quoted == null) {
                    // any other text keeps the behaviour and the message of the built-in adapter
                    return delegate.read(replay(text));
                }
                return (T) narrow(quoted);
            }
            if (token != JsonToken.NUMBER) {
                // another value (a boolean, a tree) stays with the built-in adapter
                return delegate.read(in);
            }
            String text = in.nextString();
            BigInteger integer;
            try {
                integer = new BigDecimal(text).toBigIntegerExact();
            } catch (NumberFormatException | ArithmeticException exception) {
                throw new JsonSyntaxException("Cannot convert " + text + " to "
                        + type.getName() + " without losing precision", exception);
            }
            return (T) narrow(integer);
        }

        /**
         * @param text a value written as text
         * @return the integer it holds exactly, or {@code null} if it is not an integer
         */
        private static @Nullable BigInteger integralOrNull(String text) {
            try {
                return new BigDecimal(text).toBigIntegerExact();
            } catch (NumberFormatException | ArithmeticException exception) {
                return null;
            }
        }

        /**
         * @param text a value written as text
         * @return a reader that gives that text back, so that the built-in adapter reports its own
         *         failure for it
         */
        private static JsonReader replay(String text) {
            // Gson writes the text, control characters included: escaping by hand would make the
            // replayed value invalid JSON and hide the error of the adapter
            // (code review of the PR, comment 5091574202)
            return new JsonReader(new StringReader(new JsonPrimitive(text).toString()));
        }

        private Object narrow(BigInteger integer) {
            if (type == byte.class || type == Byte.class) {
                return (byte) inRange(integer, Byte.MIN_VALUE, Byte.MAX_VALUE);
            }
            if (type == short.class || type == Short.class) {
                return (short) inRange(integer, Short.MIN_VALUE, Short.MAX_VALUE);
            }
            if (type == int.class || type == Integer.class) {
                return (int) inRange(integer, Integer.MIN_VALUE, Integer.MAX_VALUE);
            }
            return inRange(integer, Long.MIN_VALUE, Long.MAX_VALUE);
        }

        private long inRange(BigInteger value, long min, long max) {
            if (value.compareTo(BigInteger.valueOf(min)) < 0
                    || value.compareTo(BigInteger.valueOf(max)) > 0) {
                throw new JsonSyntaxException("Cannot convert " + value + " to " + type.getName()
                        + ": the value is out of range");
            }
            return value.longValue();
        }
    }

    /** The built-in adapters of the integral types, read once from a throwaway instance. */
    private enum BuiltIn {

        /**
         * The single holder of the adapters.
         */
        INSTANCE;

        private final Map<Class<?>, TypeAdapter<?>> adapters = new HashMap<>();

        private BuiltIn() {
            Gson gson = new Gson();
            for (Class<?> type : new Class<?>[] {byte.class, Byte.class, short.class, Short.class,
                    int.class, Integer.class, long.class, Long.class}) {
                adapters.put(type, gson.getAdapter(type));
            }
        }

        /**
         * @param type an integral type
         * @return the built-in adapter of that type
         */
        private TypeAdapter<?> adapter(Class<?> type) {
            return adapters.get(type);
        }
    }
}
