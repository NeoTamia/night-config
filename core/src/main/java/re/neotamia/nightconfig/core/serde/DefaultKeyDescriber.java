package re.neotamia.nightconfig.core.serde;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.InMemoryFormat;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.annotations.SerdeConfig;
import re.neotamia.nightconfig.core.serde.annotations.SerdePhase;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkip;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipDeserializingIf;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipSerializingIf;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.io.File;
import java.lang.reflect.WildcardType;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URI;
import java.net.URL;
import java.nio.file.Path;
import java.time.temporal.Temporal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * The key access of the default engine (contract key-access K1, K2, K4 and K7).
 * <p>
 * The rules are those of the conversion, taken over rather than recomputed: the key of a field is
 * resolved by {@link AbstractDeSerializerContext#configKey(Field)}, the members are the fields the
 * serializer visits (without the static, synthetic and, if the serializer applies it, the
 * {@code transient} modifier), and a type is a section when the serializer would use the
 * {@link StandardSerializers.FieldsToConfigSerializer} of the format
 * {@link InMemoryFormat#defaultInstance()}.
 * <p>
 * Nothing is cached: an {@link ObjectSerializer} stays modifiable ({@code setNamingStrategy},
 * {@code registerTypeAdapter}), so every call reads its current state (rule K7). The describer is
 * therefore immutable and safe under concurrent access, since it only holds the engine.
 * <p>
 * A type without field is a section without entry (rule K6), {@code Object} included: the default
 * engine chooses a serializer from the class it is given, and {@code Object} has no field. An
 * engine that writes {@code Object} as a single value describes it as such, and each engine says
 * what it does.
 */
final class DefaultKeyDescriber implements ConfigKeyDescriber {

    @Nullable
    private final ObjectSerializer serializer;

    @Nullable
    private final ObjectDeserializer deserializer;

    /**
     * @param serializer   the serializer to describe, or {@code null} to describe a deserializer
     * @param deserializer the deserializer to describe, or {@code null} when a serializer is given
     * @throws IllegalArgumentException if neither engine nor both are given
     */
    DefaultKeyDescriber(@Nullable ObjectSerializer serializer,
                        @Nullable ObjectDeserializer deserializer) {
        if ((serializer == null) == (deserializer == null)) {
            throw new IllegalArgumentException("Exactly one engine has to be described");
        }
        this.serializer = serializer;
        this.deserializer = deserializer;
    }

    @Override
    public @NotNull TypeKeys describe(@NotNull Type type) {
        Objects.requireNonNull(type, "type");
        Class<?> requested = rawType(type);
        Class<?> raw = declaredEnum(requested);
        if (serializer != null) {
            return describeWithSerializer(type, raw, requested);
        }
        return describeWithoutSerializer(type, raw);
    }

    /**
     * @param type      the described type
     * @param raw       its class, the one of the enum that declares a constant whose body is a
     *                  subclass
     * @param requested the class of the type itself, the body of an enum constant included, which
     *                  is what the serializer of a value is looked up with: a serializer registered
     *                  for that exact class is the one the serialization of the constant uses
     *                  (code review of the PR, comment 5092373539)
     * @return the description of the type
     */
    private TypeKeys describeWithSerializer(Type type, Class<?> raw, Class<?> requested) {
        SerializerContext context = new SerializerContext(serializer,
                InMemoryFormat::defaultInstance, Config::inMemory);
        ValueSerializer<?, ?> valueSerializer =
                Objects.requireNonNull(serializer, "serializer")
                        .findValueSerializerForClass(requested, context);
        if (valueSerializer instanceof StandardSerializers.FieldsToConfigSerializer) {
            return new TypeKeys.Section(type, entriesOf(type, raw));
        }
        if (valueSerializer instanceof StandardSerializers.EnumSerializer) {
            return new TypeKeys.EnumConstants(type, writtenNamesOf(raw));
        }
        if (valueSerializer instanceof StandardSerializers.CollectionSerializer
                || valueSerializer instanceof StandardSerializers.IterableSerializer
                || valueSerializer instanceof StandardSerializers.ArraySerializer) {
            return new TypeKeys.Value(type, TypeKeys.Value.Reason.COLLECTION);
        }
        if (valueSerializer instanceof StandardSerializers.MapSerializer) {
            return new TypeKeys.Value(type, TypeKeys.Value.Reason.MAP);
        }
        if (valueSerializer instanceof StandardSerializers.TrivialSerializer
                || valueSerializer instanceof StandardSerializers.UuidSerializer
                || valueSerializer instanceof StandardSerializers.ToStringSerializer) {
            // a value the format stores as is, or that a provider of the engine writes as text:
            // rule K4 keeps ADAPTER for the adapters the developer registers
            return new TypeKeys.Value(type, TypeKeys.Value.Reason.SCALAR);
        }
        if (valueSerializer == null) {
            // no provider of the serializer writes this class: an ADAPTER would claim one does
            throw new SerdeException("The serializer of the engine has no value serializer for "
                    + raw.getName() + ", so it cannot describe it as a single value, a section or "
                    + "a collection");
        }
        return new TypeKeys.Value(type, TypeKeys.Value.Reason.ADAPTER);
    }

    /**
     * The description of a deserializer alone: the shape of the type is read from the class, since
     * a deserializer is looked up with a value rather than with a class.
     *
     * @param type the described type
     * @param raw  its class
     * @return the description of the type
     */
    private TypeKeys describeWithoutSerializer(Type type, Class<?> raw) {
        if (raw.isEnum()) {
            return new TypeKeys.EnumConstants(type, writtenNamesOf(raw));
        }
        if (isScalarClass(raw) || isStandardProviderClass(raw)) {
            return new TypeKeys.Value(type, TypeKeys.Value.Reason.SCALAR);
        }
        if (Map.class.isAssignableFrom(raw)) {
            return new TypeKeys.Value(type, TypeKeys.Value.Reason.MAP);
        }
        if (Collection.class.isAssignableFrom(raw) || Iterable.class.isAssignableFrom(raw)
                || raw.isArray()) {
            return new TypeKeys.Value(type, TypeKeys.Value.Reason.COLLECTION);
        }
        return new TypeKeys.Section(type, entriesOf(type, raw));
    }

    /**
     * @param raw a class, possibly the body of an enum constant, which is an anonymous subclass
     * @return the enum type that declares the constants, or the class itself
     */
    private static Class<?> declaredEnum(Class<?> raw) {
        return Enum.class.isAssignableFrom(raw) && !raw.isEnum() ? raw.getSuperclass() : raw;
    }

    private List<KeyEntry> entriesOf(Type type, Class<?> raw) {
        KeyResolver resolver = new KeyResolver(namingStrategy());
        List<KeyEntry> entries = new ArrayList<>();
        if (raw.isRecord()) {
            for (RecordComponent component : raw.getRecordComponents()) {
                Field field = backingField(raw, component);
                entries.add(entryOf(field, KeyEntry.Kind.RECORD_COMPONENT, resolver));
            }
            return entries;
        }
        for (Class<?> current = raw; current != null && current != Object.class;
             current = current.getSuperclass()) {
            for (Field field : current.getDeclaredFields()) {
                if (isKey(field, applyTransientModifier())) {
                    entries.add(entryOf(field, KeyEntry.Kind.FIELD, resolver));
                }
            }
        }
        return entries;
    }

    private KeyEntry entryOf(Field field, KeyEntry.Kind kind, KeyResolver resolver) {
        return new KeyEntry(field.getName(), kind, resolver.keyOf(field), List.of(),
                field.getGenericType(), skipOf(field, SerdePhase.SERIALIZING),
                skipOf(field, SerdePhase.DESERIALIZING), field);
    }

    private static Field backingField(Class<?> record, RecordComponent component) {
        try {
            return record.getDeclaredField(component.getName());
        } catch (NoSuchFieldException exception) {
            throw new SerdeException("Cannot describe the record " + record.getName()
                    + ": no field for the component " + component.getName(), exception);
        }
    }

    private static Map<Enum<?>, String> writtenNamesOf(Class<?> raw) {
        Map<Enum<?>, String> names = new LinkedHashMap<>();
        for (Object constant : raw.getEnumConstants()) {
            names.put((Enum<?>) constant, ((Enum<?>) constant).name());
        }
        return names;
    }

    /**
     * @param field   a reflection field
     * @param applyTransient whether the engine applies the {@code transient} modifier
     * @return true if the engine writes and reads this field as a key
     */
    private static boolean isKey(Field field, boolean applyTransient) {
        int modifiers = field.getModifiers();
        return !field.isSynthetic()
                && !Modifier.isStatic(modifiers)
                && !(applyTransient && Modifier.isTransient(modifiers));
    }

    /**
     * The classes a standard deserializer of the default engine reads as a single value: a
     * deserializer is looked up with a value rather than with a class, so the list of its provider
     * is mirrored here, and it comes before the {@link Iterable} test, because a {@link Path} is
     * one.
     *
     * @param raw a class
     * @return true if the default engine reads the type as a single value
     */
    private static boolean isStandardProviderClass(Class<?> raw) {
        return raw == UUID.class
                || raw == BigInteger.class
                || raw == BigDecimal.class
                || Temporal.class.isAssignableFrom(raw)
                || raw == File.class
                || Path.class.isAssignableFrom(raw)
                || raw == URL.class
                || raw == URI.class
                || UnmodifiableConfig.class.isAssignableFrom(raw);
    }

    private static boolean isScalarClass(Class<?> raw) {
        return raw.isPrimitive()
                || raw == String.class
                || raw == Character.class
                || raw == Boolean.class
                || raw == Byte.class
                || raw == Short.class
                || raw == Integer.class
                || raw == Long.class
                || raw == Float.class
                || raw == Double.class
                || raw == Void.class;
    }

    private static KeyEntry.Skip skipOf(Field field, SerdePhase phase) {
        KeyEntry.Skip skip = KeyEntry.Skip.NEVER;
        SerdeConfig config = field.getAnnotation(SerdeConfig.class);
        for (SerdeSkip annotation : annotationsOf(field, config)) {
            skip = worst(skip, skipOf(annotation.value()));
        }
        if (phase == SerdePhase.SERIALIZING) {
            for (SerdeSkipSerializingIf annotation : serializingOf(field, config)) {
                skip = worst(skip, skipOf(annotation.value()));
            }
        } else {
            for (SerdeSkipDeserializingIf annotation : deserializingOf(field, config)) {
                skip = worst(skip, skipOf(annotation.value()));
            }
        }
        return skip;
    }

    private static List<SerdeSkip> annotationsOf(Field field, @Nullable SerdeConfig config) {
        List<SerdeSkip> annotations = new ArrayList<>(1);
        SerdeSkip direct = field.getAnnotation(SerdeSkip.class);
        if (direct != null) {
            annotations.add(direct);
        }
        if (config != null) {
            annotations.addAll(List.of(config.skip()));
        }
        return annotations;
    }

    private static List<SerdeSkipSerializingIf> serializingOf(Field field,
                                                              @Nullable SerdeConfig config) {
        List<SerdeSkipSerializingIf> annotations = new ArrayList<>(1);
        SerdeSkipSerializingIf direct = field.getAnnotation(SerdeSkipSerializingIf.class);
        if (direct != null) {
            annotations.add(direct);
        }
        if (config != null) {
            annotations.addAll(List.of(config.skipSerializingIf()));
        }
        return annotations;
    }

    private static List<SerdeSkipDeserializingIf> deserializingOf(Field field,
                                                                  @Nullable SerdeConfig config) {
        List<SerdeSkipDeserializingIf> annotations = new ArrayList<>(1);
        SerdeSkipDeserializingIf direct = field.getAnnotation(SerdeSkipDeserializingIf.class);
        if (direct != null) {
            annotations.add(direct);
        }
        if (config != null) {
            annotations.addAll(List.of(config.skipDeserializingIf()));
        }
        return annotations;
    }

    private static KeyEntry.Skip skipOf(SerdeSkip.SkipIf[] conditions) {
        return skipOf(conditions, SerdeSkip.SkipIf.ALWAYS);
    }

    private static KeyEntry.Skip skipOf(SerdeSkipSerializingIf.SkipSerIf[] conditions) {
        return skipOf(conditions, SerdeSkipSerializingIf.SkipSerIf.ALWAYS);
    }

    private static KeyEntry.Skip skipOf(SerdeSkipDeserializingIf.SkipDeIf[] conditions) {
        return skipOf(conditions, SerdeSkipDeserializingIf.SkipDeIf.ALWAYS);
    }

    private static <E extends Enum<E>> KeyEntry.Skip skipOf(E[] conditions, E always) {
        KeyEntry.Skip skip = KeyEntry.Skip.NEVER;
        for (E condition : conditions) {
            skip = worst(skip, condition == always ? KeyEntry.Skip.ALWAYS
                    : KeyEntry.Skip.CONDITIONAL);
        }
        return skip;
    }

    private static KeyEntry.Skip worst(KeyEntry.Skip left, KeyEntry.Skip right) {
        return left.ordinal() >= right.ordinal() ? left : right;
    }

    private NamingStrategy namingStrategy() {
        return serializer != null ? serializer.namingStrategy : deserializer.namingStrategy;
    }

    private boolean applyTransientModifier() {
        return serializer != null ? serializer.applyTransientModifier
                : deserializer.applyTransientModifier;
    }

    private static Class<?> rawType(Type type) {
        if (type instanceof Class<?> clazz) {
            return clazz;
        }
        if (type instanceof ParameterizedType parameterized
                && parameterized.getRawType() instanceof Class<?> clazz) {
            return clazz;
        }
        if (type instanceof GenericArrayType array) {
            return Array.newInstance(rawType(array.getGenericComponentType()), 0).getClass();
        }
        if (type instanceof WildcardType wildcard && wildcard.getUpperBounds().length > 0) {
            return rawType(wildcard.getUpperBounds()[0]);
        }
        if (type instanceof TypeVariable<?> variable && variable.getBounds().length > 0) {
            return rawType(variable.getBounds()[0]);
        }
        throw new SerdeException("Cannot describe the type " + type.getTypeName()
                + ": its class is unknown");
    }

    /**
     * The key rules of the default engine, reached through the context they live in.
     */
    private static final class KeyResolver extends AbstractDeSerializerContext {

        private final NamingStrategy namingStrategy;

        private KeyResolver(NamingStrategy namingStrategy) {
            this.namingStrategy = namingStrategy;
        }

        @Override
        protected NamingStrategy getNamingStrategy() {
            return namingStrategy;
        }

        private String keyOf(Field field) {
            return configKey(field);
        }
    }
}
