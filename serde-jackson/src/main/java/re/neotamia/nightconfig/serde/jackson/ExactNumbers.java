package re.neotamia.nightconfig.serde.jackson;

import org.jetbrains.annotations.NotNull;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.deser.jdk.NumberDeserializers;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.node.POJONode;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;

/**
 * Keeps the type and the range of a {@code byte}, and of the elements of a {@code byte[]}. On
 * write, it keeps the type in the tree
 * (research R15, data-model {@code Instance.numbers}): Jackson writes a {@code Byte} as an int
 * node, so the configuration would receive an {@code Integer} where the default engine writes a
 * {@code Byte}. The serializer of this module
 * inserts the value in a {@link POJONode}, which the converter gives as is to the configuration.
 * <p>
 * The serializer calls {@code writeTree} and never {@code writePOJO}: in the generator that builds
 * a tree, {@code writePOJO} calls the serializer of the value again, which would never end.
 * Nothing is needed for a {@code Short}, which Jackson already keeps ({@code ShortNode}).
 */
final class ExactNumbers {

    /** The name of the module, so that it is registered once. */
    static final String MODULE_NAME = "night-config-exact-numbers";

    private ExactNumbers() {
    }

    /**
     * @return a module that writes a {@code byte} and a {@code Byte} as a {@link POJONode}
     */
    static @NotNull SimpleModule module() {
        ByteSerializer serializer = new ByteSerializer();
        return new SimpleModule(MODULE_NAME)
                .addSerializer(Byte.class, serializer)
                .addSerializer(byte.class, serializer)
                .addDeserializer(Byte.class, new ByteDeserializer(Byte.class))
                .addDeserializer(byte.class, new ByteDeserializer(byte.class))
                .addDeserializer(byte[].class, new ByteArrayDeserializer());
    }

    /**
     * @return the byte of a number token, refused out of its range
     */
    private static byte checkedByte(JsonParser p, DeserializationContext ctxt,
                                    ValueDeserializer<?> source) {
        Number number = p.getNumberValue();
        BigInteger value = number instanceof BigInteger big ? big
                : BigInteger.valueOf(number.longValue());
        if (value.compareTo(MIN) < 0 || value.compareTo(MAX) > 0) {
            return ctxt.reportInputMismatch(source, "The number %s is out of the range of a"
                    + " byte (-128 to 127)", value);
        }
        return value.byteValue();
    }

    private static final BigInteger MIN = BigInteger.valueOf(Byte.MIN_VALUE);
    private static final BigInteger MAX = BigInteger.valueOf(Byte.MAX_VALUE);

    /**
     * Reads an array of bytes from a list of numbers, each in the range of a byte, like the
     * default engine: Jackson would wrap an element out of the range, and read a text as base64,
     * which the default engine refuses. An array the configuration holds as it is passes through.
     */
    private static final class ByteArrayDeserializer extends ValueDeserializer<byte[]> {

        @Override
        public byte[] deserialize(JsonParser p, DeserializationContext ctxt) {
            JsonToken token = p.currentToken();
            if (token == JsonToken.VALUE_EMBEDDED_OBJECT
                    && p.getEmbeddedObject() instanceof byte[] bytes) {
                return bytes;
            }
            if (token != JsonToken.START_ARRAY) {
                return ctxt.reportInputMismatch(this, "An array of bytes is read from a list of"
                        + " numbers, not from %s (a text is not read as base64)", token);
            }
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            while (p.nextToken() != JsonToken.END_ARRAY) {
                if (p.currentToken() != JsonToken.VALUE_NUMBER_INT) {
                    return ctxt.reportInputMismatch(this, "An element of an array of bytes is a"
                            + " number from -128 to 127, not %s", p.currentToken());
                }
                bytes.write(checkedByte(p, ctxt, this));
            }
            return bytes.toByteArray();
        }
    }

    /**
     * Reads a {@code byte} in its range: Jackson accepts an integer from -128 to 255 and wraps it
     * (200 becomes -56), where the default engine refuses a number a byte cannot hold (FR-014,
     * J2). Every other token is read by the deserializer of Jackson.
     */
    private static final class ByteDeserializer extends ValueDeserializer<Byte> {

        private final ValueDeserializer<Byte> delegate;

        @SuppressWarnings("unchecked")
        private ByteDeserializer(Class<?> type) {
            this.delegate = (ValueDeserializer<Byte>) NumberDeserializers.find(type);
        }

        @Override
        public Byte deserialize(JsonParser p, DeserializationContext ctxt) {
            if (p.currentToken() == JsonToken.VALUE_STRING) {
                // Jackson would read "200" as -56: the default engine reads no text into a byte
                return ctxt.reportInputMismatch(this, "A byte is read from a number, not from"
                        + " the text \"%s\"", p.getString());
            }
            if (p.currentToken() != JsonToken.VALUE_NUMBER_INT) {
                return delegate.deserialize(p, ctxt);
            }
            return checkedByte(p, ctxt, this);
        }

        @Override
        public Byte getNullValue(DeserializationContext ctxt) {
            return (Byte) delegate.getNullValue(ctxt);
        }

    }

    private static final class ByteSerializer extends ValueSerializer<Byte> {
        @Override
        public void serialize(Byte value, JsonGenerator gen, SerializationContext ctxt) {
            gen.writeTree(new POJONode(value));
        }
    }
}
