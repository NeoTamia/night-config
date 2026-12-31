package re.neotamia.nightconfig.core.serde;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.InMemoryFormat;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.annotations.SerdeComment;
import re.neotamia.nightconfig.core.serde.annotations.SerdeConfig;
import re.neotamia.nightconfig.core.serde.annotations.SerdeKey;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkip;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipDeserializingIf;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipSerializingIf;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URI;
import java.net.URL;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The key access of the default engine (contract key-access K1, K2, K4, K6, K7; data-model
 * {@code TypeKeys} and {@code KeyEntry}): the key a field takes, the order of the entries, the
 * skips
 * of the fork, and the shape of each described type.
 * <p>
 * The descriptions are confronted with what {@link ObjectSerializer} writes (K3), so that the
 * answers of the describer and the conversion cannot drift apart.
 */
class DefaultKeyDescriberTest {

    /** A field whose annotated key is the empty string, which a configuration accepts. */
    static class EmptyName {
        @SerdeKey("")
        String text = "v";
    }

    /** A generic holder of an array, of a wildcard and of a type variable. */
    static class Generics<T> {
        T[] plain;

        java.util.List<? extends Number> numbers;
    }

    static class Renamed {
        long maxHP = 1L;

        @SerdeKey("custom")
        String name = "n";

        @SerdeConfig(key = "configured")
        int size = 2;

        @SerdeComment("c")
        String userName = "u";

        transient String cache = "x";

        static int counter = 0;
    }

    /** An enum whose second constant has a body: the body is an anonymous subclass of the enum. */
    enum WithBody {
        LOW,
        HIGH {
            @Override
            int weight() {
                return 2;
            }
        };

        int weight() {
            return 1;
        }
    }

    static class Base {
        String baseName = "b";
    }

    static class Derived extends Base {
        String derivedName = "d";
    }

    static class Skipped {
        @SerdeSkip
        String always = "a";

        @SerdeSkip(SerdeSkip.SkipIf.IS_NULL)
        String ifNull = "n";

        @SerdeSkipSerializingIf(SerdeSkipSerializingIf.SkipSerIf.ALWAYS)
        String writeAlways = "w";

        @SerdeSkipDeserializingIf(SerdeSkipDeserializingIf.SkipDeIf.IS_MISSING)
        String readMissing = "m";
    }

    record Recorder(int a, @SerdeKey("bee") String b) {
    }

    enum Mode {
        LOW,
        HIGH
    }

    static class Opaque {
        int value = 1;
    }

    /** The adapter of the test: an opaque value for the default engine. */
    static class Adapter implements TypeAdapter<Opaque, Integer> {

        @Override
        public boolean canHandle(Type type) {
            return type == Opaque.class;
        }

        @Override
        public Integer serialize(Opaque value, Type type, SerializerContext ctx) {
            return value.value;
        }

        @Override
        public Opaque deserialize(Integer value, Type type, DeserializerContext ctx) {
            Opaque opaque = new Opaque();
            opaque.value = value;
            return opaque;
        }
    }

    /** A holder of an enum constant whose body carries the serializer of the test. */
    static class ConstantHolder {
        WithBody value = WithBody.HIGH;
    }

    /** A serializer of one enum constant, registered for the class of its body. */
    static class ConstantSerializer implements ValueSerializer<WithBody, Integer> {

        @Override
        public Integer serialize(WithBody value, SerializerContext ctx) {
            return value.weight();
        }
    }

    static class Described {
        String text = "t";

        List<String> names = new ArrayList<>();

        Map<String, Integer> scores = new LinkedHashMap<>();

        Mode mode = Mode.LOW;

        Opaque opaque = new Opaque();
    }

    static class Empty {
    }

    /** An engine without key access: it implements the conversion contracts only. */
    static class PlainEngine implements ConfigSerializer, ConfigDeserializer {

        @Override
        public Object serialize(Object value, Supplier<? extends Config> supplier) {
            return value;
        }

        @Override
        public void serializeFields(Object source, Config destination) {
            throw new UnsupportedOperationException();
        }

        @Override
        public <T> T deserialize(Object configValue, Type targetType) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void deserializeFields(UnmodifiableConfig source, Object destination) {
            throw new UnsupportedOperationException();
        }
    }

    private static ObjectSerializer kebabSerializer() {
        return ObjectSerializer.builder().withNamingStrategy(NamingStrategy.KEBAB_CASE).build();
    }

    private static ConfigKeyDescriber describer() {
        return ConfigKeyDescriber.of(kebabSerializer())
                .orElseThrow(() -> new AssertionError("no describer"));
    }

    @Test
    void theKeyOfAFieldFollowsTheAnnotationsThenTheNamingStrategy() {
        TypeKeys.Section section = sectionOf(Renamed.class);

        assertEquals(List.of("max-hp", "custom", "configured", "user-name"),
                section.entries().stream().map(KeyEntry::key).toList());
    }

    @Test
    void aStaticOrTransientFieldIsNotAKey() {
        TypeKeys.Section section = sectionOf(Renamed.class);

        assertEquals(List.of("maxHP", "name", "size", "userName"),
                section.entries().stream().map(KeyEntry::javaName).toList());
    }

    @Test
    void theEntriesOfASubclassComeBeforeThoseOfItsSuperclass() {
        TypeKeys.Section section = sectionOf(Derived.class);

        assertEquals(List.of("derived-name", "base-name"),
                section.entries().stream().map(KeyEntry::key).toList());
    }

    @Test
    void theSkipsOfTheForkAreClassified() {
        TypeKeys.Section section = sectionOf(Skipped.class);

        assertEquals(KeyEntry.Skip.ALWAYS, entry(section, "always").writeSkip());
        assertEquals(KeyEntry.Skip.ALWAYS, entry(section, "always").readSkip());
        assertEquals(KeyEntry.Skip.CONDITIONAL, entry(section, "if-null").writeSkip());
        assertEquals(KeyEntry.Skip.CONDITIONAL, entry(section, "if-null").readSkip());
        assertEquals(KeyEntry.Skip.ALWAYS, entry(section, "write-always").writeSkip());
        assertEquals(KeyEntry.Skip.NEVER, entry(section, "write-always").readSkip());
        assertEquals(KeyEntry.Skip.NEVER, entry(section, "read-missing").writeSkip());
        assertEquals(KeyEntry.Skip.CONDITIONAL, entry(section, "read-missing").readSkip());
    }

    @Test
    void everyComponentOfARecordIsAnEntry() {
        TypeKeys.Section section = sectionOf(Recorder.class);

        assertEquals(List.of("a", "bee"),
                section.entries().stream().map(KeyEntry::key).toList());
        assertEquals(KeyEntry.Kind.RECORD_COMPONENT, section.entries().get(0).kind());
        assertEquals(int.class, section.entries().get(0).valueType());
    }

    @Test
    void theShapeOfAValueIsClassified() {
        ConfigKeyDescriber describer = ConfigKeyDescriber.of(ObjectSerializer.builder()
                .withNamingStrategy(NamingStrategy.KEBAB_CASE)
                .withTypeAdapter(new Adapter())
                .build()).orElseThrow(() -> new AssertionError("no describer"));
        TypeKeys.Section section = asInstance(TypeKeys.Section.class,
                describer.describe(Described.class));

        assertEquals(TypeKeys.Value.Reason.SCALAR, reasonOf(describer, entry(section, "text")));
        assertEquals(TypeKeys.Value.Reason.COLLECTION,
                reasonOf(describer, entry(section, "names")));
        assertEquals(TypeKeys.Value.Reason.MAP, reasonOf(describer, entry(section, "scores")));
        assertEquals(TypeKeys.Value.Reason.ADAPTER, reasonOf(describer, entry(section, "opaque")));
    }

    @Test
    void aTypeHandledByAnAdapterIsAnOpaqueValue() {
        ObjectSerializer serializer = ObjectSerializer.builder().withTypeAdapter(new Adapter())
                .build();

        TypeKeys keys = ConfigKeyDescriber.of(serializer).orElseThrow().describe(Opaque.class);

        TypeKeys.Value value = asInstance(TypeKeys.Value.class, keys);
        assertEquals(TypeKeys.Value.Reason.ADAPTER, value.reason());
    }

    @Test
    void aSerializerThatHandlesNoClassRefusesToDescribeOneInsteadOfCallingItAnAdapter() {
        ObjectSerializer serializer = ObjectSerializer.blankBuilder().build();
        ConfigKeyDescriber describer =
                ConfigKeyDescriber.of(serializer).orElseThrow(() -> new AssertionError("none"));
        SerdeException written = assertThrows(SerdeException.class,
                () -> serializer.serialize(new Renamed(), Config::inMemory));

        SerdeException described = assertThrows(SerdeException.class,
                () -> describer.describe(Renamed.class));

        assertTrue(described.getMessage().contains("Renamed"), described.getMessage());
        assertTrue(written.getMessage().contains("Renamed"), written.getMessage());
    }

    @Test
    void anEmptyKeyTheSerializerWritesIsDescribed() {
        ConfigKeyDescriber describer = describer();

        TypeKeys.Section section = sectionOf(EmptyName.class);
        KeyEntry entry = entry(section, "");

        Config written = Config.inMemory();
        ObjectSerializer.standard().serializeFields(new EmptyName(), written);

        assertEquals("v", written.get(List.of("")));
        assertEquals("text", entry.javaName());
    }

    @Test
    @SuppressWarnings("unchecked")
    void aSerializerRegisteredForTheBodyOfAnEnumConstantIsTheOneTheDescriptionFinds() {
        Class<WithBody> body = (Class<WithBody>) WithBody.HIGH.getClass();
        ObjectSerializer serializer = ObjectSerializer.blankBuilder()
                .withSerializerForExactClass(body, new ConstantSerializer())
                .build();
        ConfigKeyDescriber describer = ConfigKeyDescriber.of(serializer)
                .orElseThrow(() -> new AssertionError("no describer"));

        Config written = Config.inMemory();
        serializer.serializeFields(new ConstantHolder(), written);

        // serialization writes the constant with that serializer, so the description must tell
        // that the value is the one of an adapter rather than refuse the class
        assertEquals(2, written.getInt("value"));
        TypeKeys keys = describer.describe(body);
        TypeKeys.Value value = asInstance(TypeKeys.Value.class, keys);
        assertEquals(TypeKeys.Value.Reason.ADAPTER, value.reason());
    }

    @Test
    void theConstantsOfAnEnumAreDescribedWithTheirWrittenName() {
        TypeKeys keys = describer().describe(Mode.class);

        TypeKeys.EnumConstants constants = asInstance(TypeKeys.EnumConstants.class, keys);
        assertEquals(Map.of(Mode.LOW, "LOW", Mode.HIGH, "HIGH"), constants.writtenNames());
    }

    @Test
    void aDictionaryAndAnArrayAreOpaqueValuesOfTheirOwnKind() {
        Type map = parameterized(Map.class, String.class, Integer.class);

        TypeKeys.Value dictionary = asInstance(TypeKeys.Value.class, describer().describe(map));
        TypeKeys.Value array = asInstance(TypeKeys.Value.class,
                describer().describe(String[].class));

        assertEquals(TypeKeys.Value.Reason.MAP, dictionary.reason());
        assertEquals(TypeKeys.Value.Reason.COLLECTION, array.reason());
    }

    @Test
    void aDescriberNeedsExactlyOneEngine() {
        IllegalArgumentException neither = assertThrows(IllegalArgumentException.class,
                () -> new DefaultKeyDescriber(null, null));
        IllegalArgumentException both = assertThrows(IllegalArgumentException.class,
                () -> new DefaultKeyDescriber(ObjectSerializer.standard(),
                        ObjectDeserializer.standard()));

        assertTrue(neither.getMessage().contains("Exactly one engine"), neither.getMessage());
        assertTrue(both.getMessage().contains("Exactly one engine"), both.getMessage());
    }

    @Test
    void aCollectionIsAnOpaqueValueOfItsOwnKind() {
        Type type = parameterized(List.class, String.class);

        TypeKeys keys = describer().describe(type);

        TypeKeys.Value value = asInstance(TypeKeys.Value.class, keys);
        assertEquals(TypeKeys.Value.Reason.COLLECTION, value.reason());
        assertEquals(type, value.type());
    }

    @Test
    void aClassOfTheJdkWrittenByAProviderIsAScalar() {
        for (Class<?> type : List.of(UUID.class, BigInteger.class, BigDecimal.class,
                LocalDate.class, File.class, Path.class, URL.class, URI.class, String.class)) {
            TypeKeys.Value value = asInstance(TypeKeys.Value.class, describer().describe(type));

            assertEquals(TypeKeys.Value.Reason.SCALAR, value.reason(), type.getName());
        }
    }

    @Test
    void aConfigurationValueIsAScalarToo() {
        TypeKeys.Value value = asInstance(TypeKeys.Value.class,
                describer().describe(UnmodifiableConfig.class));

        assertEquals(TypeKeys.Value.Reason.SCALAR, value.reason());
    }

    @Test
    void theDescriberOfTheDeserializerAloneGivesTheSameShapes() {
        ConfigKeyDescriber readSide = ConfigKeyDescriber.of(ObjectDeserializer.standard())
                .orElseThrow(() -> new AssertionError("no describer"));

        for (Class<?> type : List.of(UUID.class, BigInteger.class, BigDecimal.class,
                LocalDate.class, File.class, Path.class, URL.class, URI.class, String.class,
                UnmodifiableConfig.class)) {
            TypeKeys.Value value = asInstance(TypeKeys.Value.class, readSide.describe(type));

            assertEquals(TypeKeys.Value.Reason.SCALAR, value.reason(), type.getName());
        }
    }

    @Test
    void theBodyOfAnEnumConstantIsDescribedAsItsEnum() {
        TypeKeys keys = describer().describe(WithBody.HIGH.getClass());

        TypeKeys.EnumConstants constants =
                assertInstanceOf(TypeKeys.EnumConstants.class, keys);
        assertEquals("HIGH", constants.writtenNames().get(WithBody.HIGH));
        assertEquals("LOW", constants.writtenNames().get(WithBody.LOW));
    }

    @Test
    void aClassWithoutFieldIsAnEmptySection() {
        TypeKeys.Section section = sectionOf(Empty.class);

        assertTrue(section.entries().isEmpty());
    }

    @Test
    void anUntypedTargetIsAnEmptySection() {
        // rule K6: a class without field gives a section, and Object is the class without field
        TypeKeys.Section section = sectionOf(Object.class);

        assertTrue(section.entries().isEmpty());
    }

    @Test
    void theDescriptionIsWhatTheSerializerWrites() {
        ObjectSerializer serializer = kebabSerializer();
        ConfigKeyDescriber describer = ConfigKeyDescriber.of(serializer)
                .orElseThrow(() -> new AssertionError("no describer"));

        for (Class<?> type : List.of(Renamed.class, Derived.class, Skipped.class)) {
            // a dictionary that keeps the write order, whatever nightconfig.preserveInsertionOrder
            // says: the suite must not depend on a system property
            Config written = serializer.serializeFields(blank(type),
                    () -> Config.of(LinkedHashMap::new, InMemoryFormat.defaultInstance()));

            assertEquals(keysOf(written), writtenKeysOf(describer, type), type.getName());
        }
    }

    @Test
    void anEngineWithoutKeyAccessHasNoDescriber() {
        PlainEngine engine = new PlainEngine();

        assertTrue(ConfigKeyDescriber.of(engine).isEmpty());
    }

    @Test
    void theContextOfTheDefaultEngineDescribesItsKeys() {
        SerdeContext context = SerdeContext.builder().build();

        Optional<ConfigKeyDescriber> describer = context.keyDescriber();

        assertTrue(describer.isPresent());
        assertTrue(describer.get().describe(Renamed.class) instanceof TypeKeys.Section);
    }

    @Test
    void aContextUsesTheDescriberOfTheEngineThatWrites() {
        PlainEngine plain = new PlainEngine();

        Optional<ConfigKeyDescriber> writeSide =
                new SerdeContext(ObjectSerializer.standard(), plain).keyDescriber();
        Optional<ConfigKeyDescriber> readSide =
                new SerdeContext(plain, ObjectDeserializer.standard()).keyDescriber();

        assertEquals(TypeKeys.Section.class,
                writeSide.orElseThrow(() -> new AssertionError("no describer")).describe(
                        Renamed.class).getClass());
        assertEquals("maxHP", ((TypeKeys.Section) readSide.orElseThrow(
                () -> new AssertionError("no describer")).describe(Renamed.class)).entries().get(0)
                .key());
    }

    @Test
    void theDescriberFollowsTheCurrentStateOfTheSerializer() {
        ObjectSerializer serializer = kebabSerializer();
        ConfigKeyDescriber describer = ConfigKeyDescriber.of(serializer)
                .orElseThrow(() -> new AssertionError("no describer"));
        assertEquals("max-hp", entry(sectionOf(describer, Renamed.class), "max-hp").key());

        serializer.setNamingStrategy(NamingStrategy.SNAKE_CASE);

        assertEquals("max_hp", sectionOf(describer, Renamed.class).entries().get(0).key());
        assertEquals("max_hp", sectionOf(ConfigKeyDescriber.of(serializer)
                .orElseThrow(() -> new AssertionError("no describer")), Renamed.class)
                .entries().get(0).key());
    }

    @Test
    void theDescriberSeesAnAdapterRegisteredAfterItsCreation() {
        SerdeContext context = SerdeContext.builder().build();
        ConfigKeyDescriber describer = context.keyDescriber()
                .orElseThrow(() -> new AssertionError("no describer"));
        assertEquals(TypeKeys.Section.class, describer.describe(Opaque.class).getClass());

        context.registerTypeAdapter(new Adapter());

        TypeKeys.Value value = asInstance(TypeKeys.Value.class, describer.describe(Opaque.class));
        assertEquals(TypeKeys.Value.Reason.ADAPTER, value.reason());
    }

    @Test
    void aDeserializerAloneDescribesTheShapeOfAValue() {
        ConfigKeyDescriber describer = ConfigKeyDescriber.of(ObjectDeserializer.standard())
                .orElseThrow(() -> new AssertionError("no describer"));

        assertInstanceOf(TypeKeys.EnumConstants.class, describer.describe(Mode.class));
        assertEquals(TypeKeys.Value.Reason.MAP,
                asInstance(TypeKeys.Value.class, describer.describe(Map.class)).reason());
        assertEquals(TypeKeys.Value.Reason.COLLECTION,
                asInstance(TypeKeys.Value.class, describer.describe(List.class)).reason());
        assertInstanceOf(TypeKeys.Section.class, describer.describe(Generated.class));
    }

    @Test
    void theClassOfAGenericArrayAWildcardAndATypeVariableIsKnown() {
        ConfigKeyDescriber describer = describer();

        // a raw generic holder: its array field is still a T[]
        TypeKeys.Section section = asInstance(TypeKeys.Section.class,
                describer.describe(Generics.class));
        assertTrue(entry(section, "plain").valueType().getTypeName().endsWith("[]"),
                "the array of the holder is still an array");

        // a wildcard and a type variable are described as their bound
        Type wildcard = ((ParameterizedType) fieldOf(Generics.class, "numbers").getGenericType())
                .getActualTypeArguments()[0];
        assertEquals(describer.describe(Number.class).getClass(),
                describer.describe(wildcard).getClass(),
                "the wildcard is described as its bound");
        assertEquals(describer.describe(Object.class).getClass(),
                describer.describe(Generics.class.getTypeParameters()[0]).getClass(),
                "the variable is described as its bound");
    }

    @Test
    void aTypeWithoutAClassCannotBeDescribed() {
        SerdeException error = assertThrows(SerdeException.class,
                () -> describer().describe(new Type() {
                }));

        assertTrue(error.getMessage().contains("Cannot describe the type"), error.getMessage());
    }

    private static Field fieldOf(Class<?> type, String name) {
        try {
            return type.getDeclaredField(name);
        } catch (NoSuchFieldException exception) {
            throw new AssertionError("no field " + name, exception);
        }
    }

    /** A class without a declared field, taken as a section. */
    static class Generated {
    }

    @Test
    void anEntryKeepsTheFieldItComesFrom() {
        TypeKeys.Section section = sectionOf(Renamed.class);
        KeyEntry entry = entry(section, "max-hp");

        assertNotNull(entry.field());
        assertEquals("maxHP", entry.field().getName());
        assertEquals(KeyEntry.Kind.FIELD, entry.kind());
        assertNull(entry.field().getAnnotation(SerdeKey.class));
        assertTrue(entry.alternateKeys().isEmpty());
    }

    private static TypeKeys.Section sectionOf(Class<?> type) {
        return sectionOf(describer(), type);
    }

    private static TypeKeys.Section sectionOf(ConfigKeyDescriber describer, Class<?> type) {
        return asInstance(TypeKeys.Section.class, describer.describe(type));
    }

    private static <T> T asInstance(Class<T> expected, Object value) {
        assertNotNull(value, "expected a " + expected.getSimpleName() + ", not null");
        assertTrue(expected.isInstance(value),
                "expected a " + expected.getSimpleName() + ", found " + value.getClass().getName());
        return expected.cast(value);
    }

    private static KeyEntry entry(TypeKeys.Section section, String key) {
        for (KeyEntry entry : section.entries()) {
            if (entry.key().equals(key)) {
                return entry;
            }
        }
        throw new AssertionError("no entry for the key " + key);
    }

    private static TypeKeys.Value.Reason reasonOf(ConfigKeyDescriber describer, KeyEntry entry) {
        TypeKeys.Value value = asInstance(TypeKeys.Value.class,
                describer.describe(entry.valueType()));
        return value.reason();
    }

    private static List<String> keysOf(Config config) {
        List<String> keys = new ArrayList<>();
        for (UnmodifiableConfig.Entry entry : config.entrySet()) {
            keys.add(entry.getKey());
        }
        return keys;
    }

    private static List<String> writtenKeysOf(ConfigKeyDescriber describer, Class<?> type) {
        TypeKeys.Section section = asInstance(TypeKeys.Section.class, describer.describe(type));
        List<String> keys = new ArrayList<>();
        for (KeyEntry entry : section.entries()) {
            if (entry.writeSkip() != KeyEntry.Skip.ALWAYS) {
                keys.add(entry.key());
            }
        }
        return keys;
    }

    private static ParameterizedType parameterized(Type raw, Type... arguments) {
        return new ParameterizedType() {
            @Override
            public Type[] getActualTypeArguments() {
                return arguments.clone();
            }

            @Override
            public Type getRawType() {
                return raw;
            }

            @Override
            public Type getOwnerType() {
                return null;
            }
        };
    }

    /** An instance whose text fields are not null, so that no key is lost while writing. */
    private static Object blank(Class<?> type) {
        try {
            java.lang.reflect.Constructor<?> constructor = type.getDeclaredConstructor();
            constructor.setAccessible(true);
            Object instance = constructor.newInstance();
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                field.setAccessible(true);
                if (field.getType() == String.class) {
                    field.set(instance, "v");
                }
            }
            return instance;
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError(exception);
        }
    }
}
