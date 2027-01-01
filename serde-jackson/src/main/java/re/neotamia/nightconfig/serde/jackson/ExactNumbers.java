package re.neotamia.nightconfig.serde.jackson;

import org.jetbrains.annotations.NotNull;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.node.POJONode;

/**
 * Keeps the type of a {@code byte} in the tree (research R15, data-model {@code Instance.numbers}):
 * Jackson writes a {@code Byte} as an int node, so the configuration would receive an
 * {@code Integer} where the default engine writes a {@code Byte}. The serializer of this module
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
                .addSerializer(byte.class, serializer);
    }

    private static final class ByteSerializer extends ValueSerializer<Byte> {
        @Override
        public void serialize(Byte value, JsonGenerator gen, SerializationContext ctxt) {
            gen.writeTree(new POJONode(value));
        }
    }
}
