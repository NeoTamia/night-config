package re.neotamia.nightconfig.core.serde;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.Config;

import java.lang.reflect.Type;
import java.util.Objects;
import java.util.Optional;

/**
 * Context that holds a {@link ConfigSerializer} and a {@link ConfigDeserializer} for type-aware
 * config operations. Each instance is independent - no static state.
 * <p>
 * This allows TypeAdapters to be used with {@link Config#setTyped} and
 * {@link re.neotamia.nightconfig.core.UnmodifiableConfig#getTyped} methods.
 * <p>
 * The two engines are usually the default ones, built by {@link #builder()}. Another
 * implementation of the contracts can be plugged in, for example a Gson or Jackson based engine: a
 * context can even mix the default engine for writing with an external one for reading. The
 * operations that only make sense for the default engine - {@link #getSerializer()},
 * {@link #getDeserializer()} and {@link #registerTypeAdapter} - then throw an
 * {@link IllegalStateException} naming the accessor or the feature to use instead.
 * <p>
 * The choice of engine is immutable: to change it, create another context.
 * <p>
 * Example usage:
 * 
 * <pre>{@code
 * SerdeContext ctx = SerdeContext.builder()
 *         .withTypeAdapter(new ResourceLocationTypeAdapter())
 *         .build();
 * 
 * config.setSerdeContext(ctx);
 * config.setTyped("location", new ResourceLocation("minecraft:stone"));
 * ResourceLocation loc = config.getTyped("location", ResourceLocation.class);
 * }</pre>
 */
public class SerdeContext {
    private final ConfigSerializer serializer;
    private final ConfigDeserializer deserializer;

    /**
     * Creates a new SerdeContext with the given engines.
     * <p>
     * Use this constructor to plug in an external serialization engine. The default engine is also
     * accepted, through the more specific constructor.
     *
     * @param serializer   the engine that converts objects into config values
     * @param deserializer the engine that converts config values into objects
     * @throws NullPointerException if one of the engines is null
     */
    public SerdeContext(@NotNull ConfigSerializer serializer, @NotNull ConfigDeserializer deserializer) {
        this.serializer = Objects.requireNonNull(serializer, "serializer");
        this.deserializer = Objects.requireNonNull(deserializer, "deserializer");
    }

    /**
     * Creates a new SerdeContext with the given serializer and deserializer.
     *
     * @param serializer   the serializer to use
     * @param deserializer the deserializer to use
     */
    public SerdeContext(@NotNull ObjectSerializer serializer, @NotNull ObjectDeserializer deserializer) {
        this((ConfigSerializer) serializer, (ConfigDeserializer) deserializer);
    }

    /**
     * Creates a new builder for SerdeContext.
     *
     * @return a new builder
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns the ObjectSerializer used by this context.
     *
     * @return the serializer
     * @throws IllegalStateException if the serializer of this context is not the default engine
     */
    public ObjectSerializer getSerializer() {
        if (serializer instanceof ObjectSerializer defaultSerializer) {
            return defaultSerializer;
        }
        throw new IllegalStateException("The serializer of this SerdeContext is "
                + serializer.getClass().getName() + ", not the default engine. Use getConfigSerializer() instead.");
    }

    /**
     * Returns the ObjectDeserializer used by this context.
     *
     * @return the deserializer
     * @throws IllegalStateException if the deserializer of this context is not the default engine
     */
    public ObjectDeserializer getDeserializer() {
        if (deserializer instanceof ObjectDeserializer defaultDeserializer) {
            return defaultDeserializer;
        }
        throw new IllegalStateException("The deserializer of this SerdeContext is "
                + deserializer.getClass().getName() + ", not the default engine. Use getConfigDeserializer() instead.");
    }

    /**
     * Returns the serializer of this context, whatever its implementation.
     *
     * @return the serializer
     */
    public @NotNull ConfigSerializer getConfigSerializer() {
        return serializer;
    }

    /**
     * Returns the deserializer of this context, whatever its implementation.
     *
     * @return the deserializer
     */
    public @NotNull ConfigDeserializer getConfigDeserializer() {
        return deserializer;
    }

    /**
     * Registers a TypeAdapter to both the serializer and deserializer.
     * <p>
     * Type adapters belong to the default engine. With an external engine, they are registered in
     * that engine itself, with its own means. Nothing is registered when this method throws.
     *
     * @param adapter the type adapter to register
     * @param <J>     the Java type the adapter handles
     * @param <C>     the config value type
     * @throws IllegalStateException if one of the engines of this context is not the default engine
     */
    public <J, C> void registerTypeAdapter(@NotNull TypeAdapter<J, C> adapter) {
        if (!(serializer instanceof ObjectSerializer)) {
            throw new IllegalStateException("The serializer of this SerdeContext is "
                    + serializer.getClass().getName()
                    + ", not the default engine. Register the type adapter in the external engine itself.");
        }
        if (!(deserializer instanceof ObjectDeserializer)) {
            throw new IllegalStateException("The deserializer of this SerdeContext is "
                    + deserializer.getClass().getName()
                    + ", not the default engine. Register the type adapter in the external engine itself.");
        }
        ((ObjectSerializer) serializer).registerTypeAdapter(adapter);
        ((ObjectDeserializer) deserializer).registerTypeAdapter(adapter);
    }

    /**
     * The describer of the engine that writes with this context.
     * <p>
     * It is {@link ConfigKeyDescriber#of(Object)} applied to the serializer of the context, or,
     * when the serializer gives no description, to its deserializer; the two engines of a context
     * then have to agree on the keys. An external engine that implements neither
     * {@link ConfigKeyDescriber} nor the default engine gives no description: the optional is
     * empty (rule K6 of the contract).
     *
     * @return the describer of the engine, or an empty optional if no engine of the context
     *         describes its keys
     */
    public @NotNull Optional<ConfigKeyDescriber> keyDescriber() {
        Optional<ConfigKeyDescriber> fromSerializer = ConfigKeyDescriber.of(serializer);
        if (fromSerializer.isPresent()) {
            return fromSerializer;
        }
        return ConfigKeyDescriber.of(deserializer);
    }

    /**
     * Serializes a value to a config-compatible form.
     *
     * @param value the value to serialize
     * @return the serialized value, or null if the input was null
     */
    public @Nullable Object serialize(@Nullable Object value) {
        if (value == null) {
            return null;
        }
        return serializer.serialize(value, Config::inMemory);
    }

    /**
     * Deserializes a raw config value to the target type.
     *
     * @param rawValue the raw value from config
     * @param type     the target type class
     * @param <T>      the target type
     * @return the deserialized value, or null if the raw value was null
     */
    public <T> @Nullable T deserialize(@Nullable Object rawValue, @NotNull Class<T> type) {
        if (rawValue == null) {
            return null;
        }
        return deserializer.deserialize(rawValue, type);
    }

    /**
     * Deserializes a raw config value to the target type, generic parameters included.
     *
     * @param rawValue the raw value from config
     * @param type     the target type, for example {@code List<ResourceLocation>}
     * @param <T>      the target type
     * @return the deserialized value, or null if the raw value was null
     */
    public <T> @Nullable T deserialize(@Nullable Object rawValue, @NotNull Type type) {
        if (rawValue == null) {
            return null;
        }
        return deserializer.deserialize(rawValue, type);
    }

    /**
     * Builder for SerdeContext.
     */
    public static class Builder {
        private final ObjectSerializerBuilder serializerBuilder = ObjectSerializer.builder();
        private final ObjectDeserializerBuilder deserializerBuilder = ObjectDeserializer.builder();

        /**
         * Registers a TypeAdapter for both serialization and deserialization.
         *
         * @param adapter the type adapter to register
         * @param <J>     the Java type the adapter handles
         * @param <C>     the config value type
         * @return this builder
         */
        public <J, C> Builder withTypeAdapter(TypeAdapter<J, C> adapter) {
            serializerBuilder.withTypeAdapter(adapter);
            deserializerBuilder.withTypeAdapter(adapter);
            return this;
        }

        /**
         * Sets the naming strategy for both serializer and deserializer.
         *
         * @param strategy the naming strategy to use
         * @return this builder
         */
        public Builder withNamingStrategy(NamingStrategy strategy) {
            serializerBuilder.withNamingStrategy(strategy);
            deserializerBuilder.withNamingStrategy(strategy);
            return this;
        }

        /**
         * Builds the SerdeContext.
         *
         * @return a new SerdeContext
         */
        public SerdeContext build() {
            return new SerdeContext(serializerBuilder.build(), deserializerBuilder.build());
        }
    }
}
