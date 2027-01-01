package re.neotamia.nightconfig.core.serde;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.ConfigFormat;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.file.FileConfig;
import re.neotamia.nightconfig.core.serde.annotations.SerdeDefault;
import re.neotamia.nightconfig.core.serde.annotations.SerdePhase;

import java.lang.reflect.Field;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.function.Supplier;

/**
 * Serializes Java objects to NightConfig configurations
 * ({@link UnmodifiableConfig}, {@link Config}, etc.).
 *
 * <h2>Example</h2>
 * <p>
 * Given a class like this:
 * 
 * <pre>
 * <code>
 * class Position {
 *     private final int x, y, z;
 *
 *     public Position(int x, int y, int z) {
 *         this.x=x; this.y=y; this.z=z;
 *     }
 * }
 * </code>
 * </pre>
 * <p>
 * And an instance like this:
 * 
 * <pre>
 * <code>
 * Position pos = new Position(12, -20, 42);
 * </code>
 * </pre>
 * <p>
 * You can serialize your instance of Position to a Config with:
 * 
 * <pre>
 * <code>
 * Config conf = new ObjectSerializer.standard().serializeFields(pos, Config::inMemory);
 * // result: SimpleConfig{x=12, y=-20, z=42}
 * </code>
 * </pre>
 * <p>
 * It is also possible to serialize an object to an existing configuration,
 * which is especially handy if you are working with {@link FileConfig}s.
 * 
 * <pre>
 * <code>
 * FileConfig myFileConfig = ...; // your FileConfig here
 * new ObjectSerializer().standard().serializeFields(pos, myFileConfig);
 * // the FileConfig is modified with the serialization result
 * </code>
 * </pre>
 * <p>
 * Use {@link #builder()} or {@link #blankBuilder()} to precisely configure
 * the serialization process.
 */
public final class ObjectSerializer implements ConfigSerializer {
    /**
     * Creates a new {@link ObjectSerializerBuilder} with some standard serializers
     * already registered.
     *
     * @return a new builder
     */
    public static ObjectSerializerBuilder builder() {
        return new ObjectSerializerBuilder(true);
    }

    /**
     * Creates a new {@link ObjectSerializerBuilder} with some standard serializers
     * already registered.
     *
     * @return a new builder
     */
    public static ObjectSerializerBuilder blankBuilder() {
        return new ObjectSerializerBuilder(false);
    }

    /**
     * Creates a new {@link ObjectSerializer} with the standard deserializers.
     * <p>
     * This is equivalent to {@code ObjectSerializer.builder().build()}.
     */
    public static ObjectSerializer standard() {
        return builder().build();
    }

    private final IdentityHashMap<Class<?>, ValueSerializer<?, ?>> classBasedSerializers;
    private final List<ValueSerializerProvider<?, ?>> generalProviders;

    /**
     * the last-resort serializer provider, used when no other provider matches
     */
    private final ValueSerializerProvider<?, ?> defaultProvider;

    /**
     * setting: skip transient fields as requested by the modifier
     */
    final boolean applyTransientModifier;

    /**
     * setting: naming strategy for field names
     */
    public NamingStrategy namingStrategy;

    ObjectSerializer(ObjectSerializerBuilder builder) {
        this.classBasedSerializers = builder.classBasedSerializers;
        this.generalProviders = builder.generalProviders;
        this.defaultProvider = builder.defaultProvider;
        this.applyTransientModifier = builder.applyTransientModifier;
        this.namingStrategy = builder.namingStrategy;
        assert defaultProvider != null;
    }

    /**
     * Serializes a single value.
     * The resulting object can be a Config, a List, or a plain value that would be
     * suitable for insertion in a
     * configuration supplied by {@code configSupplier}.
     * <p>
     * To ensure that you serialize the <em>fields</em> of a Java object into a
     * {@code Config}, use
     * {@link #serializeFields(Object, Supplier)}.
     *
     * @return the object, converted to a config value
     */
    public Object serialize(Object value, Supplier<? extends Config> configSupplier) {
        SerializerContext ctx = new SerializerContext(this, () -> configSupplier.get().configFormat(), configSupplier);
        return ConstraintCheck.write(this, value, null, () -> ctx.serializeValue(value));
    }

    /**
     * Serializes an object as a {@code Config} or type {@code C} by transforming
     * its fields into configuration
     * entries. A new configuration is created with the {@code configSupplier}.
     * <p>
     * The serialization depends on the registered {@link ValueSerializer value
     * serializers}.
     *
     * @return the new configuration
     * @see ObjectSerializerBuilder#withSerializerForClass(Class, ValueSerializer)
     * @see ObjectSerializerBuilder#withSerializerForExactClass(Class,
     *      ValueSerializer)
     * @see ObjectSerializerBuilder#withSerializerProvider(ValueSerializerProvider)
     */
    public <C extends Config> C serializeFields(Object source, Supplier<C> configSupplier) {
        C dest = configSupplier.get();
        serializeFields(source, dest);
        return dest;
    }

    /**
     * Serializes an object as a {@code Config} by transforming its fields into
     * configuration entries.
     * The entries are inserted in {@code destination}.
     * <p>
     * The serialization depends on the registered {@link ValueSerializer value
     * serializers}.
     *
     * @param source      object to serialize
     * @param destination configuration to store the result in
     * @see ObjectSerializerBuilder#withSerializerForClass(Class, ValueSerializer)
     * @see ObjectSerializerBuilder#withSerializerForExactClass(Class,
     *      ValueSerializer)
     * @see ObjectSerializerBuilder#withSerializerProvider(ValueSerializerProvider)
     */
    public void serializeFields(Object source, Config destination) {
        // the destination exists, convert the fields recursively
        SerializerContext ctx = new SerializerContext(this, destination::configFormat, destination::createSubConfig);
        ConstraintCheck.write(this, source, destination, () -> ctx.serializeFields(source, destination));
    }

    /**
     * Finds a suitable converter for this value.
     *
     * @throws SerdeException if no converter is found
     */
    @SuppressWarnings("unchecked")
    <T, R> ValueSerializer<T, R> findValueSerializer(Object value, SerializerContext ctx) {
        Class<?> valueClass = value == null ? null : value.getClass();
        ValueSerializer<?, ?> maybeSe;
        for (ValueSerializerProvider<?, ?> provider : generalProviders) {
            maybeSe = provider.provide(valueClass, ctx);
            if (maybeSe != null) {
                return (ValueSerializer<T, R>) maybeSe;
            }
        }
        maybeSe = classBasedSerializers.get(valueClass);
        if (maybeSe != null) {
            return (ValueSerializer<T, R>) maybeSe;
        }
        maybeSe = defaultProvider.provide(valueClass, ctx);
        if (maybeSe != null) {
            return (ValueSerializer<T, R>) maybeSe;
        }
        throw ObjectSerializer.noSerializerFound(value, valueClass, ctx);
    }

    /**
     * Finds the serializer the engine would use for a class, without an instance of it.
     * <p>
     * The search order is the one of {@link #findValueSerializer(Object, SerializerContext)}: the
     * general providers, then the class serializers, then the default provider. Added for the key
     * access, which describes a type rather than a value (contract key-access K4).
     *
     * @param valueClass the class to look up, may be null
     * @param ctx        the context of the lookup
     * @param <T>        the type of the values the serializer handles
     * @param <R>        the type of the values it produces
     * @return the serializer, or {@code null} if no provider, no class serializer and the default
     *         provider handle this class
     */
    @SuppressWarnings("unchecked")
    @Nullable
    <T, R> ValueSerializer<T, R> findValueSerializerForClass(@Nullable Class<?> valueClass,
                                                            @NotNull SerializerContext ctx) {
        for (ValueSerializerProvider<?, ?> provider : generalProviders) {
            ValueSerializer<?, ?> serializer = provider.provide(valueClass, ctx);
            if (serializer != null) {
                return (ValueSerializer<T, R>) serializer;
            }
        }
        ValueSerializer<?, ?> classSerializer = classBasedSerializers.get(valueClass);
        if (classSerializer != null) {
            return (ValueSerializer<T, R>) classSerializer;
        }
        return (ValueSerializer<T, R>) defaultProvider.provide(valueClass, ctx);
    }

    Supplier<?> findDefaultValueSupplier(Object fieldValue, Field field, Object instance) {
        // Start with standalone SerdeDefault annotations
        EnumMap<SerdePhase, EnumMap<SerdeDefault.WhenValue, SerdeDefault>> defaultAnnotations = AnnotationProcessor
                .createSerdePhaseEnumMapEnumMap(field);
        EnumMap<SerdeDefault.WhenValue, SerdeDefault> defaultForSerializing = defaultAnnotations
                .get(SerdePhase.SERIALIZING);

        if (defaultForSerializing == null) {
            return null; // no default
        }

        SerdeDefault applicableDefault = null;
        // the field always exist, so there is no case for a "missing value"
        if (fieldValue == null) {
            // null value
            applicableDefault = defaultForSerializing.get(SerdeDefault.WhenValue.IS_NULL);
        } else {
            // avoid to call Util.isEmpty() if there's no default for empty values
            SerdeDefault forEmpty = defaultForSerializing.get(SerdeDefault.WhenValue.IS_EMPTY);
            if (forEmpty != null && Util.isEmpty(fieldValue))
                applicableDefault = forEmpty;
        }
        // later: more cases?

        if (applicableDefault == null)
            return null; // no applicable default for our config value

        return AnnotationProcessor.resolveConfigDefaultProvider(applicableDefault, instance);
    }

    static SerdeException noSerializerFound(Object value, Class<?> valueClass, SerializerContext ctx) {
        ConfigFormat<?> format = ctx.configFormat();
        String supportedStr;
        if (format == null) {
            supportedStr = "The current SerializerContext has no ConfigFormat. Is there a bug in the implementation of the chosen Config type?";
        } else if (format.supportsType(valueClass)) {
            supportedStr = "The value's type is supported by the ConfigFormat of the current SerializerContext.";
        } else {
            supportedStr = "The value's type is NOT supported by the ConfigFormat of the current SerializerContext.";
        }
        String ofTypeStr = valueClass == null ? "" : " of type " + valueClass;
        return new SerdeException(
                "No suitable serializer found for value" + ofTypeStr + ": " + value + ". " + supportedStr);
    }

    /**
     * Adds a {@link ValueSerializer} that will be used to serialize config values
     * of type {@code valueClass} to objects of type {@code resultClass}.
     *
     * @param <V>        type of the config values to serialize
     * @param <R>        resulting type of the serialization
     * @param cls        class of the config values to serialize
     * @param serializer serializer to register
     */
    @SuppressWarnings({ "rawtypes", "unchecked" })
    public <V, R> void registerSerializerForClass(Class<V> cls, ValueSerializer<? super V, ? extends R> serializer) {
        generalProviders.add((valueClass, ctx) -> valueClass != null && Util.canAssign(cls, valueClass)
                ? (ValueSerializer) serializer
                : null);
    }

    /**
     * Registers a {@link ValueSerializerProvider} to provide serializers for
     * various value types.
     * The added provider can be used to dynamically supply an appropriate
     * {@link ValueSerializer}
     * by analyzing the value's class type and serialization context.
     *
     * @param <V>      type of the configuration values to serialize
     * @param <R>      resulting type of the serialization
     * @param provider the provider that supplies serializers for specific value
     *                 classes
     */
    public <V, R> void registerSerializerProvider(ValueSerializerProvider<V, R> provider) {
        generalProviders.add(provider);
    }

    /**
     * Sets the naming strategy to be used by the {@code ObjectSerializer}.
     *
     * @param namingStrategy the naming strategy to use, must not be null
     */
    public void setNamingStrategy(@NotNull NamingStrategy namingStrategy) {
        this.namingStrategy = namingStrategy;
    }

    /**
     * Registers a {@link TypeAdapter} that handles both serialization and
     * deserialization
     * for types that match {@link TypeAdapter#canHandle(java.lang.reflect.Type)}.
     * <p>
     * This is a convenience method that wraps the TypeAdapter as a
     * {@link ValueSerializerProvider}.
     * For serialization, the adapter's
     * {@link TypeAdapter#canHandle(java.lang.reflect.Type)} method
     * is called with the value's runtime class.
     *
     * @param adapter the type adapter to register
     * @param <J>     the Java type the adapter handles
     * @param <C>     the config value type
     */
    @SuppressWarnings({ "rawtypes", "unchecked" })
    public <J, C> void registerTypeAdapter(@NotNull TypeAdapter<J, C> adapter) {
        if (adapter == null) throw new IllegalArgumentException("adapter must not be null");

        generalProviders.add((valueClass, ctx) -> {
            if (valueClass != null && adapter.canHandle(valueClass)) {
                return (ValueSerializer) adapter;
            }
            return null;
        });
    }
}
