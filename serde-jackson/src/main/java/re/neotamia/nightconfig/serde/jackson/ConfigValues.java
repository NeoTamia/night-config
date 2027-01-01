package re.neotamia.nightconfig.serde.jackson;

import org.jetbrains.annotations.NotNull;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableCommentedConfig;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;

/**
 * The values of a configuration with Jackson (rule S1, as E14 for Gson):
 * <ul>
 * <li>a value read into an untyped target ({@code Object}, the values of a
 * {@code Map<String, Object>}, the elements of a {@code List<Object>}) is a configuration value,
 * and not a dictionary of Jackson: a section becomes an in-memory configuration, and a value the
 * configuration holds that JSON does not represent (a date of TOML) is kept as it is;</li>
 * <li>a configuration held by an object is written as the section it is, never as the fields of
 * its class;</li>
 * <li>a field declared as a {@link Config}, an {@link UnmodifiableConfig} or a commented
 * configuration reads an in-memory configuration of the corresponding kind.</li>
 * </ul>
 * Comments are lost when a held configuration passes through the tree.
 */
final class ConfigValues {

    /** The name of the module, so that it is registered once. */
    static final String MODULE_NAME = "night-config-config-values";

    private ConfigValues() {
    }

    /**
     * @return a module that reads the untyped values and the configurations, and writes the
     *         configurations
     */
    static @NotNull SimpleModule module() {
        return new SimpleModule(MODULE_NAME)
                .addSerializer(UnmodifiableConfig.class, new ConfigSerializer())
                .addDeserializer(Object.class, new UntypedDeserializer())
                .addDeserializer(UnmodifiableConfig.class, new ConfigDeserializer<>(false))
                .addDeserializer(Config.class, new ConfigDeserializer<>(false))
                .addDeserializer(UnmodifiableCommentedConfig.class, new ConfigDeserializer<>(true))
                .addDeserializer(CommentedConfig.class, new ConfigDeserializer<>(true));
    }

    private static JsonNodeConverter converter(SerializationContext ctxt) {
        return new JsonNodeConverter(JsonNodeConverter.Decisions.NONE, ctxt::valueToTree);
    }

    private static JsonNodeConverter converter() {
        return new JsonNodeConverter(JsonNodeConverter.Decisions.NONE,
                constant -> JsonNodeFactory.instance.stringNode(constant.name()));
    }

    /** Writes a configuration as the section it is. */
    private static final class ConfigSerializer extends ValueSerializer<UnmodifiableConfig> {
        @Override
        public void serialize(UnmodifiableConfig value, JsonGenerator gen,
                              SerializationContext ctxt) {
            gen.writeTree(converter(ctxt).toTree(value, new ArrayList<>()));
        }
    }

    /** Reads an untyped value as a configuration value. */
    private static final class UntypedDeserializer extends ValueDeserializer<Object> {
        @Override
        public Object deserialize(JsonParser p, DeserializationContext ctxt) {
            JsonNode node = ctxt.readTree(p);
            return converter().toUntyped(node);
        }
    }

    /** Reads a section into an in-memory configuration. */
    private static final class ConfigDeserializer<C extends UnmodifiableConfig>
            extends ValueDeserializer<C> {

        private final boolean commented;

        private ConfigDeserializer(boolean commented) {
            this.commented = commented;
        }

        @Override
        @SuppressWarnings("unchecked")
        public C deserialize(JsonParser p, DeserializationContext ctxt) {
            JsonNode node = ctxt.readTree(p);
            if (!(node instanceof ObjectNode object)) {
                return ctxt.reportInputMismatch(this, "A configuration is a section, but the"
                        + " file gives %s, so it cannot fill a configuration", node.getNodeType());
            }
            Config config = commented ? CommentedConfig.inMemory() : Config.inMemory();
            converter().writeMembers(object, config, new ArrayList<>());
            return (C) config;
        }
    }
}
