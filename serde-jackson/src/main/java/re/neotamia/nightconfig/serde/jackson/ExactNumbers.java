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

import java.math.BigInteger;

/**
 * Keeps the type and the range of a {@code byte}. On write, it keeps the type in the tree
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
                .addDeserializer(byte.class, new ByteDeserializer(byte.class));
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
            if (p.currentToken() != JsonToken.VALUE_NUMBER_INT) {
                return delegate.deserialize(p, ctxt);
            }
            Number number = p.getNumberValue();
            BigInteger value = number instanceof BigInteger big ? big
                    : BigInteger.valueOf(number.longValue());
            if (value.compareTo(MIN) < 0 || value.compareTo(MAX) > 0) {
                return ctxt.reportInputMismatch(this, "The number %s is out of the range of a"
                        + " byte (-128 to 127)", value);
            }
            return value.byteValue();
        }

        @Override
        public Byte getNullValue(DeserializationContext ctxt) {
            return (Byte) delegate.getNullValue(ctxt);
        }

        private static final BigInteger MIN = BigInteger.valueOf(Byte.MIN_VALUE);
        private static final BigInteger MAX = BigInteger.valueOf(Byte.MAX_VALUE);
    }

    private static final class ByteSerializer extends ValueSerializer<Byte> {
        @Override
        public void serialize(Byte value, JsonGenerator gen, SerializationContext ctxt) {
            gen.writeTree(new POJONode(value));
        }
    }
}
