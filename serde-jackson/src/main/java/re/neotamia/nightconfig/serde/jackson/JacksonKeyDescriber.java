package re.neotamia.nightconfig.serde.jackson;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.KeyEntry;
import re.neotamia.nightconfig.core.serde.SerdeException;
import re.neotamia.nightconfig.core.serde.TypeKeys;
import tools.jackson.databind.AnnotationIntrospector;
import tools.jackson.databind.BeanDescription;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.PropertyName;
import tools.jackson.databind.SerializationConfig;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.introspect.AnnotatedField;
import tools.jackson.databind.introspect.AnnotatedMember;
import tools.jackson.databind.introspect.BeanPropertyDefinition;
import tools.jackson.databind.ser.BeanPropertyWriter;
import tools.jackson.databind.ser.PropertyWriter;
import tools.jackson.databind.ser.bean.BeanSerializerBase;
import tools.jackson.databind.ser.impl.UnknownSerializer;
import tools.jackson.databind.ser.jdk.EnumSerializer;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The key access of the Jackson engine (research R12; contract key-access K1 to K3, K5 and K7).
 * <p>
 * The answers come from Jackson itself rather than from a recomputation of its rules: the
 * serializer the derived mapper chooses for a type says whether it is a section, a constant, a
 * collection, a dictionary, or a value of a serializer of the developer; the properties of the
 * bean serializer are the keys written, in write order ({@link DeclarationOrder}); the properties
 * of the introspection for deserialization are the keys read, with their aliases. A field that
 * Jackson ignores ({@code @JsonIgnore}) is listed at its place, skipped in both directions.
 * <p>
 * A class whose keys are not fixed is refused with a {@link SerdeException} (FR-024):
 * {@code @JsonUnwrapped}, an any-getter, an any-setter.
 */
final class JacksonKeyDescriber {

    private final ObjectMapper mapper;

    /**
     * @param mapper the derived mapper of the engine, never that of the developer
     */
    JacksonKeyDescriber(@NotNull ObjectMapper mapper) {
        this.mapper = mapper;
    }

    /**
     * @param type the type to describe
     * @return how the engine writes values of this type
     * @throws SerdeException if Jackson cannot describe the type key by key (rule K5)
     */
    @NotNull
    TypeKeys describe(@NotNull Type type) {
        try {
            return describeSafely(type);
        } catch (SerdeException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new SerdeException("Cannot describe " + type.getTypeName() + " with Jackson: "
                    + exception.getMessage(), exception);
        }
    }

    private TypeKeys describeSafely(Type type) {
        JavaType javaType = mapper.constructType(type);
        Class<?> raw = javaType.getRawClass();
        if (raw == Object.class || UnmodifiableConfig.class.isAssignableFrom(raw)
                || JsonNode.class.isAssignableFrom(raw)) {
            // a dynamic type: written by its runtime class, not described key by key
            return new TypeKeys.Value(type, TypeKeys.Value.Reason.SCALAR);
        }
        ValueSerializer<Object> serializer =
                MapperContexts.serialization(mapper).findValueSerializer(javaType);
        boolean own = isOwn(serializer);
        if (raw.isEnum() || (raw.getSuperclass() != null && raw.getSuperclass().isEnum())) {
            Class<?> declaration = raw.isEnum() ? raw : raw.getSuperclass();
            Map<Enum<?>, String> names = own && (Object) serializer instanceof EnumSerializer
                    ? writtenNames(declaration) : null;
            return names == null ? new TypeKeys.Value(type, TypeKeys.Value.Reason.ADAPTER)
                    : new TypeKeys.EnumConstants(type, names);
        }
        if (Map.class.isAssignableFrom(raw)) {
            return new TypeKeys.Value(type, own ? TypeKeys.Value.Reason.MAP
                    : TypeKeys.Value.Reason.ADAPTER);
        }
        if (Collection.class.isAssignableFrom(raw) || Iterable.class.isAssignableFrom(raw)
                || raw.isArray()) {
            return new TypeKeys.Value(type, own ? TypeKeys.Value.Reason.COLLECTION
                    : TypeKeys.Value.Reason.ADAPTER);
        }
        if (!own) {
            return new TypeKeys.Value(type, TypeKeys.Value.Reason.ADAPTER);
        }
        if (serializer instanceof UnknownSerializer) {
            // a class without any property: a section without entry (rule K6)
            return new TypeKeys.Section(type, List.of());
        }
        if (!(serializer instanceof BeanSerializerBase bean)) {
            return new TypeKeys.Value(type, TypeKeys.Value.Reason.SCALAR);
        }
        return new TypeKeys.Section(type, entries(javaType, raw, bean));
    }

    /**
     * @return true if the serializer is one of Jackson or of the engine, false if it comes from a
     *         module, an annotation or a modifier of the developer
     */
    private static boolean isOwn(ValueSerializer<?> serializer) {
        String name = serializer.getClass().getName();
        // the serializers of the modules of the engine write a number or a configuration, which
        // are single values of the fork and not adapters of the developer
        return name.startsWith("tools.jackson.")
                || name.startsWith(ExactNumbers.class.getName() + "$")
                || name.startsWith(ConfigValues.class.getName() + "$");
    }

    private @Nullable Map<Enum<?>, String> writtenNames(Class<?> declaration) {
        Map<Enum<?>, String> names = new LinkedHashMap<>();
        for (Object constant : declaration.getEnumConstants()) {
            JsonNode written = mapper.valueToTree(constant);
            if (!written.isString()) {
                return null;
            }
            names.put((Enum<?>) constant, written.stringValue());
        }
        return names;
    }

    private List<KeyEntry> entries(JavaType javaType, Class<?> raw, BeanSerializerBase bean) {
        SerializationConfig config = mapper.serializationConfig();
        AnnotationIntrospector introspector = config.getAnnotationIntrospector();
        BeanDescription written = MapperContexts.serialization(mapper)
                .introspectBeanDescription(javaType);
        BeanDescription read = MapperContexts.deserialization(mapper)
                .introspectBeanDescription(javaType);
        refuseDynamicKeys(raw, written, read, bean);

        Map<String, BeanPropertyDefinition> writtenProperties = byName(written);
        Map<String, BeanPropertyDefinition> readProperties = byName(read);
        KeyEntry.Kind kind = raw.isRecord() ? KeyEntry.Kind.RECORD_COMPONENT
                : KeyEntry.Kind.PROPERTY;
        List<Field> fields = DeclarationOrder.fieldsOf(raw);
        JsonIgnoreProperties.Value ignorals = ignorals(introspector, config, written);
        Set<String> ignoredOnRead = ignorals.findIgnoredForDeserialization();

        List<Candidate> candidates = new ArrayList<>();
        // the written keys, in write order
        for (Iterator<PropertyWriter> it = bean.properties(); it.hasNext(); ) {
            PropertyWriter writer = it.next();
            String name = writer.getName();
            BeanPropertyDefinition definition = writtenProperties.get(name);
            BeanPropertyDefinition readDefinition = readProperties.get(name);
            boolean readable = readDefinition != null && readDefinition.couldDeserialize()
                    && !ignoredOnRead.contains(name)
                    && access(introspector, readDefinition) != JsonProperty.Access.READ_ONLY
                    && (definition == null
                    || access(introspector, definition) != JsonProperty.Access.READ_ONLY);
            KeyEntry.Skip writeSkip = isConditional(written, definition, writer)
                    ? KeyEntry.Skip.CONDITIONAL : KeyEntry.Skip.NEVER;
            candidates.add(new Candidate(name, writer.getMember(), readDefinition, writeSkip,
                    readable ? KeyEntry.Skip.NEVER : KeyEntry.Skip.ALWAYS));
        }
        // the keys only read, a WRITE_ONLY property for example
        for (Map.Entry<String, BeanPropertyDefinition> property : readProperties.entrySet()) {
            if (contains(candidates, property.getKey())
                    || ignoredOnRead.contains(property.getKey())
                    || access(introspector, property.getValue())
                    == JsonProperty.Access.READ_ONLY) {
                continue;
            }
            candidates.add(new Candidate(property.getKey(), property.getValue().getPrimaryMember(),
                    property.getValue(), KeyEntry.Skip.ALWAYS, KeyEntry.Skip.NEVER));
        }
        // the fields Jackson ignores, with @JsonIgnore or @JsonIgnoreProperties of the class,
        // skipped in both directions (rule K2); a key already described keeps its entry
        Set<String> ignoredByClass = new HashSet<>(ignorals.findIgnoredForSerialization());
        ignoredByClass.retainAll(ignoredOnRead);
        List<Candidate> ignored = new ArrayList<>();
        for (AnnotatedField field : written.getClassInfo().fields()) {
            if (Modifier.isStatic(field.getModifiers()) || introspector == null
                    || containsField(candidates, raw, field.getAnnotated())) {
                continue;
            }
            String name = config.getPropertyNamingStrategy() == null ? field.getName()
                    : config.getPropertyNamingStrategy().nameForField(config, field,
                    field.getName());
            boolean marked = introspector.hasIgnoreMarker(config, field);
            if ((!marked && !ignoredByClass.contains(name)) || contains(candidates, name)
                    || contains(ignored, name)) {
                continue;
            }
            ignored.add(new Candidate(name, field, null, KeyEntry.Skip.ALWAYS,
                    KeyEntry.Skip.ALWAYS));
        }

        // the written keys keep the order of the serializer, a modifier of the developer included;
        // a key it does not write takes the place of its field among them
        List<Candidate> ordered = new ArrayList<>(candidates.size() + ignored.size());
        List<Candidate> writtenKeys = new ArrayList<>();
        List<Candidate> others = new ArrayList<>(ignored);
        for (Candidate candidate : candidates) {
            (candidate.writeSkip != KeyEntry.Skip.ALWAYS ? writtenKeys : others).add(candidate);
        }
        ordered.addAll(writtenKeys);
        boolean explicit = DeclarationOrder.hasExplicitOrder(config, written.getClassInfo())
                || hasIndex(bean);
        for (Candidate other : others) {
            int rank = DeclarationOrder.rankOf(raw, fields, other.member);
            int at = ordered.size();
            if (!explicit && rank != Integer.MAX_VALUE) {
                for (int i = 0; i < ordered.size(); i++) {
                    if (DeclarationOrder.rankOf(raw, fields, ordered.get(i).member) > rank) {
                        at = i;
                        break;
                    }
                }
            }
            ordered.add(at, other);
        }
        candidates = ordered;
        List<KeyEntry> entries = new ArrayList<>(candidates.size());
        for (Candidate candidate : candidates) {
            KeyEntry entry = candidate.toEntry(raw, kind);
            if (entry.field() != null) {
                // an annotation of the default engine that changes a key or the presence of a
                // field is refused (FR-019, rule K5)
                DefaultEngineAnnotations.refuse(raw, entry.field(), entry.key());
            }
            entries.add(entry);
        }
        return entries;
    }

    /**
     * @return the keys {@code @JsonIgnoreProperties} of the class ignores
     */
    private static JsonIgnoreProperties.Value ignorals(
            @Nullable AnnotationIntrospector introspector, SerializationConfig config,
            BeanDescription description) {
        JsonIgnoreProperties.Value value = introspector == null ? null
                : introspector.findPropertyIgnoralByName(config, description.getClassInfo());
        return value == null ? JsonIgnoreProperties.Value.empty() : value;
    }

    private static boolean hasIndex(BeanSerializerBase bean) {
        for (Iterator<PropertyWriter> it = bean.properties(); it.hasNext(); ) {
            if (it.next().getMetadata().getIndex() != null) {
                return true;
            }
        }
        return false;
    }

    /**
     * Refuses the constructs whose keys are not fixed by the class (FR-024, rule K5).
     */
    private static void refuseDynamicKeys(Class<?> raw, BeanDescription written,
                                          BeanDescription read, BeanSerializerBase bean) {
        for (Iterator<PropertyWriter> it = bean.properties(); it.hasNext(); ) {
            PropertyWriter writer = it.next();
            if (writer instanceof BeanPropertyWriter property && property.isUnwrapping()) {
                throw new SerdeException("The property `" + writer.getName() + "` of "
                        + raw.getName() + " is @JsonUnwrapped: its keys are those of another"
                        + " class, so the engine cannot describe " + raw.getName()
                        + " key by key. There is no equivalent: declare the section as a field",
                        null, List.of(writer.getName()));
            }
        }
        AnnotatedMember anyGetter = written.findAnyGetter();
        if (anyGetter != null) {
            throw new SerdeException(raw.getName() + " has an any-getter (`"
                    + anyGetter.getName() + "`): its keys depend on its value, so the engine"
                    + " cannot describe it key by key. There is no equivalent: declare a"
                    + " Map field instead", null, List.of());
        }
        AnnotatedMember anySetter = read.findAnySetterAccessor();
        if (anySetter != null) {
            throw new SerdeException(raw.getName() + " has an any-setter (`"
                    + anySetter.getName() + "`): the keys it reads depend on the file, so the"
                    + " engine cannot describe it key by key. There is no equivalent: declare a"
                    + " Map field instead", null, List.of());
        }
    }

    private static Map<String, BeanPropertyDefinition> byName(BeanDescription description) {
        Map<String, BeanPropertyDefinition> properties = new LinkedHashMap<>();
        for (BeanPropertyDefinition property : description.findProperties()) {
            properties.put(property.getName(), property);
        }
        return properties;
    }

    private JsonProperty.@Nullable Access access(@Nullable AnnotationIntrospector introspector,
                                                 BeanPropertyDefinition property) {
        AnnotatedMember member = property.getPrimaryMember();
        if (introspector == null || member == null) {
            return null;
        }
        return introspector.findPropertyAccess(mapper.serializationConfig(), member);
    }

    private static boolean isConditional(BeanDescription description,
                                         @Nullable BeanPropertyDefinition property,
                                         PropertyWriter writer) {
        if (writer instanceof BeanPropertyWriter bean && bean.willSuppressNulls()) {
            return true;
        }
        JsonInclude.Value inclusion = description.findPropertyInclusion(JsonInclude.Value.empty());
        if (property != null) {
            inclusion = inclusion.withOverrides(property.findInclusion());
        }
        JsonInclude.Include value = inclusion.getValueInclusion();
        return value != JsonInclude.Include.ALWAYS && value != JsonInclude.Include.USE_DEFAULTS;
    }

    private static boolean contains(List<Candidate> candidates, String name) {
        for (Candidate candidate : candidates) {
            if (candidate.name.equals(name)) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsField(List<Candidate> candidates, Class<?> raw, Field field) {
        for (Candidate candidate : candidates) {
            if (field.equals(DeclarationOrder.fieldOf(raw, candidate.member))) {
                return true;
            }
        }
        return false;
    }

    /** A key before it is an entry: its name, its member, its definition on read, its skips. */
    private record Candidate(String name, @Nullable AnnotatedMember member,
                             @Nullable BeanPropertyDefinition readDefinition,
                             KeyEntry.Skip writeSkip, KeyEntry.Skip readSkip) {

        KeyEntry toEntry(Class<?> raw, KeyEntry.Kind kind) {
            Field field = DeclarationOrder.fieldOf(raw, member);
            if (field == null && raw.isRecord()) {
                field = recordField(raw, member);
            }
            String javaName = field != null ? field.getName()
                    : readDefinition != null ? readDefinition.getInternalName()
                    : member != null ? member.getName() : name;
            Type valueType = field != null ? field.getGenericType()
                    : member != null ? member.getType() : Object.class;
            return new KeyEntry(javaName, kind, name, aliases(), valueType, writeSkip, readSkip,
                    field);
        }

        private List<String> aliases() {
            List<String> aliases = new ArrayList<>();
            if (readDefinition != null && readDefinition.findAliases() != null) {
                for (PropertyName alias : readDefinition.findAliases()) {
                    String simple = alias.getSimpleName();
                    if (!simple.equals(name) && !aliases.contains(simple)) {
                        aliases.add(simple);
                    }
                }
            }
            return aliases;
        }

        private static @Nullable Field recordField(Class<?> raw, @Nullable AnnotatedMember member) {
            if (member == null) {
                return null;
            }
            try {
                return raw.getDeclaredField(member.getName());
            } catch (NoSuchFieldException exception) {
                return null;
            }
        }
    }
}
