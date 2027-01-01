package re.neotamia.nightconfig.serde.jackson;

import org.jetbrains.annotations.NotNull;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableCommentedConfig;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.module.SimpleModule;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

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

    /** Writes a configuration as the section it is. */
    private static final class ConfigSerializer extends ValueSerializer<UnmodifiableConfig> {
        @Override
        public void serialize(UnmodifiableConfig value, JsonGenerator gen,
                              SerializationContext ctxt) {
            gen.writeTree(converter(ctxt).toTree(value, new ArrayList<>()));
        }
    }

    /**
     * Reads an untyped value as a configuration value, token by token: a number is the one the
     * parser gives, which is the number of the configuration when the parser reads the tree of the
     * engine (a {@code Byte} stays a {@code Byte}, review of Phase 6).
     */
    private static final class UntypedDeserializer extends ValueDeserializer<Object> {
        @Override
        public Object deserialize(JsonParser p, DeserializationContext ctxt) {
            return read(p, Config::inMemory);
        }

        /**
         * @param p        the parser, on the first token of the value
         * @param sections creates the configuration of each section
         * @return the configuration value
         */
        static Object read(JsonParser p, Supplier<? extends Config> sections) {
            JsonToken token = p.currentToken();
            if (token == JsonToken.START_OBJECT || token == JsonToken.PROPERTY_NAME) {
                Config section = sections.get();
                String name = token == JsonToken.PROPERTY_NAME ? p.currentName() : p.nextName();
                while (name != null) {
                    p.nextToken();
                    section.set(List.of(name), read(p, sections));
                    name = p.nextName();
                }
                return section;
            }
            if (token == JsonToken.START_ARRAY) {
                List<Object> list = new ArrayList<>();
                while (p.nextToken() != JsonToken.END_ARRAY) {
                    list.add(read(p, sections));
                }
                return list;
            }
            if (token == JsonToken.VALUE_STRING) {
                return p.getString();
            }
            if (token == JsonToken.VALUE_NUMBER_INT || token == JsonToken.VALUE_NUMBER_FLOAT) {
                return p.getNumberValue();
            }
            if (token == JsonToken.VALUE_TRUE || token == JsonToken.VALUE_FALSE) {
                return p.getBooleanValue();
            }
            if (token == JsonToken.VALUE_EMBEDDED_OBJECT) {
                Object embedded = p.getEmbeddedObject();
                if (embedded instanceof byte[] bytes) {
                    List<Object> list = new ArrayList<>(bytes.length);
                    for (byte b : bytes) {
                        list.add(b);
                    }
                    return list;
                }
                return embedded;
            }
            return null;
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
            Object read = UntypedDeserializer.read(p, commented
                    ? CommentedConfig::inMemory : Config::inMemory);
            if (!(read instanceof Config config)) {
                return ctxt.reportInputMismatch(this, "A configuration is a section, but the"
                        + " file gives %s, so it cannot fill a configuration",
                        read == null ? "null" : read.getClass().getSimpleName());
            }
            return (C) config;
        }
    }
}
