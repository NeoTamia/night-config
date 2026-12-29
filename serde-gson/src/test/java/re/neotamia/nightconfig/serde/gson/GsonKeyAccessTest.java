package re.neotamia.nightconfig.serde.gson;

import com.google.gson.ExclusionStrategy;
import com.google.gson.FieldAttributes;
import com.google.gson.FieldNamingPolicy;
import com.google.gson.FieldNamingStrategy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.InstanceCreator;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonPrimitive;
import com.google.gson.TypeAdapter;
import com.google.gson.annotations.Expose;
import com.google.gson.annotations.JsonAdapter;
import com.google.gson.annotations.Since;
import com.google.gson.annotations.SerializedName;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.InMemoryFormat;
import re.neotamia.nightconfig.core.serde.ConfigKeyDescriber;
import re.neotamia.nightconfig.core.serde.KeyEntry;
import re.neotamia.nightconfig.core.serde.ObjectDeserializer;
import re.neotamia.nightconfig.core.serde.ObjectSerializer;
import re.neotamia.nightconfig.core.serde.SerdeContext;
import re.neotamia.nightconfig.core.serde.SerdeException;
import re.neotamia.nightconfig.core.serde.TypeKeys;
import re.neotamia.nightconfig.serde.gson.other.AliasingStrategies;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The key access of the Gson engine, case by case (contract key-access K1, K2, K5 and K7; research
 * R12): the annotations of Gson, the exclusions the probe observes, the limits of the probe, and
 * the
 * contexts that mix the default engine and Gson.
 */
class GsonKeyAccessTest {

    interface Contract {
    }

    static class Named {
        String userName = "u";

        transient String cache = "c";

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

    static class Renamed {
        @SerializedName(value = "a", alternate = {"b", "c"})
        String name = "n";
    }

    static class Exposed {
        @Expose(serialize = false)
        String hidden = "h";

        @Expose
        String shown = "s";
    }

    record Recorder(int a, String b) {
    }

    record Strict(String value) {
        Strict {
            Objects.requireNonNull(value, "value");
        }
    }

    static class WithDate {
        LocalDate date = LocalDate.of(2026, 1, 1);
    }

    static class Hidden {
        String secret = "s";

        String open = "o";
    }

    static class Versioned {
        @Since(2.0)
        String late = "l";

        String early = "e";
    }

    static class OnlyArguments {
        String value;

        OnlyArguments(String value) {
            this.value = value;
        }
    }

    static class Untyped {
        Object anything = null;

        JsonElement extra = null;

        @JsonAdapter(ColourAdapter.class)
        Colour colour = new Colour();
    }

    record Primitives(int a, String b, int c) {
    }

    /** A class whose field adapter refuses to write: the probe cannot observe its keys. */
    static class Broken {
    }

    static class BrokenHolder {
        @JsonAdapter(BrokenFieldAdapter.class)
        Broken broken = new Broken();
    }

    static final class BrokenFieldAdapter extends TypeAdapter<Broken> {

        @Override
        public void write(JsonWriter out, Broken value) {
            throw new IllegalStateException("this field cannot be written");
        }

        @Override
        public Broken read(JsonReader in) {
            return new Broken();
        }
    }

    static class Colour {
        int value = 1;
    }

    static final class ColourAdapter extends TypeAdapter<Colour> {

        @Override
        public void write(JsonWriter out, Colour value) throws IOException {
            out.value(value.value);
        }

        @Override
        public Colour read(JsonReader in) throws IOException {
            Colour colour = new Colour();
            colour.value = in.nextInt();
            return colour;
        }
    }

    /** A number of the developer, without an adapter: Gson writes its fields. */
    static class Amount extends Number {
        String text = "0";

        @Override
        public int intValue() {
            return Integer.parseInt(text);
        }

        @Override
        public long longValue() {
            return Long.parseLong(text);
        }

        @Override
        public float floatValue() {
            return Float.parseFloat(text);
        }

        @Override
        public double doubleValue() {
            return Double.parseDouble(text);
        }
    }

    /** A number of the developer with an adapter of its own. */
    static class AmountAdapter extends TypeAdapter<Amount> {
        @Override
        public void write(JsonWriter out, Amount value) throws IOException {
            out.value(value.text);
        }

        @Override
        public Amount read(JsonReader in) throws IOException {
            Amount amount = new Amount();
            amount.text = in.nextString();
            return amount;
        }
    }

    /** An adapter that writes an empty object for anything. */
    static final class EmptyObjectAdapter extends TypeAdapter<Object> {

        @Override
        public void write(JsonWriter out, Object value) throws IOException {
            out.beginObject();
            out.endObject();
        }

        @Override
        public Object read(JsonReader in) throws IOException {
            in.skipValue();
            return null;
        }
    }

    /** A class whose static field Gson reads but never writes. */
    static class ReadOnlyStatic {
        static Object data = null;

        String name = "n";
    }

    /** A class whose fresh instance points at itself: Gson omits that field for its value. */
    static class SelfReferencing {
        SelfReferencing next = this;

        String name = "n";
    }

    @Test
    void aFieldThatHoldsItsOwnInstanceIsSkippedForItsValueOnly() {
        TypeKeys.Section section = section(engine(), SelfReferencing.class);

        assertEquals(KeyEntry.Skip.CONDITIONAL, entry(section, "next").writeSkip());
        assertEquals(KeyEntry.Skip.NEVER, entry(section, "name").writeSkip());
    }

    /** A generic holder, and its concrete subclass: the type of `value` comes from the type. */
    static class Box<T> {
        T value;
    }

    static class StringBox extends Box<String> {
    }

    @Test
    void theTypeOfAFieldIsResolvedAgainstTheDescribedType() {
        Type parameterized = new TypeToken<Box<String>>() {
        }.getType();

        TypeKeys.Section box = assertInstanceOf(TypeKeys.Section.class,
                engine().describe(parameterized));
        TypeKeys.Section subclass = section(engine(), StringBox.class);

        assertEquals(String.class, entry(box, "value").valueType());
        assertEquals(String.class, entry(subclass, "value").valueType());
    }

    private static GsonSerdeEngine engine() {
        return GsonSerdeEngine.of(new Gson());
    }

    private static GsonSerdeEngine readingStaticsEngine() {
        ExclusionStrategy skipOnWrite = new ExclusionStrategy() {
            @Override
            public boolean shouldSkipField(FieldAttributes attributes) {
                return attributes.getName().equals("data");
            }

            @Override
            public boolean shouldSkipClass(Class<?> type) {
                return false;
            }
        };
        return GsonSerdeEngine.of(new GsonBuilder()
                .excludeFieldsWithModifiers(Modifier.TRANSIENT)
                .addSerializationExclusionStrategy(skipOnWrite)
                .create());
    }

    private static TypeKeys.Section section(GsonSerdeEngine engine, Class<?> type) {
        return assertInstanceOf(TypeKeys.Section.class, engine.describe(type));
    }

    private static KeyEntry entry(TypeKeys.Section section, String key) {
        for (KeyEntry entry : section.entries()) {
            if (entry.key().equals(key)) {
                return entry;
            }
        }
        throw new AssertionError("no entry for the key " + key + " in "
                + section.entries().stream().map(KeyEntry::key).toList());
    }

    @Test
    void aStaticFieldGsonReadsButNeverWritesIsDescribed() {
        TypeKeys.Section section = section(readingStaticsEngine(), ReadOnlyStatic.class);

        KeyEntry entry = entry(section, "data");

        assertEquals(KeyEntry.Skip.ALWAYS, entry.writeSkip());
        assertEquals(KeyEntry.Skip.NEVER, entry.readSkip());
    }

    @Test
    void theNamingStrategyOfTheSuppliedGsonGivesTheKeys() {
        GsonSerdeEngine engine = GsonSerdeEngine.of(new GsonBuilder()
                .setFieldNamingPolicy(FieldNamingPolicy.UPPER_CAMEL_CASE)
                .create());

        TypeKeys.Section section = section(engine, Named.class);

        assertEquals(List.of("UserName", "Cache"), section.entries().stream()
                .map(KeyEntry::key).toList());
    }

    @Test
    void aTransientFieldIsSkippedInBothDirections() {
        TypeKeys.Section section = section(engine(), Named.class);

        assertEquals(KeyEntry.Skip.ALWAYS, entry(section, "cache").writeSkip());
        assertEquals(KeyEntry.Skip.ALWAYS, entry(section, "cache").readSkip());
    }

    @Test
    void onlyAnExposedFieldIsAKeyWhenTheGsonAsksForIt() {
        GsonSerdeEngine engine = GsonSerdeEngine.of(new GsonBuilder()
                .excludeFieldsWithoutExposeAnnotation()
                .create());

        TypeKeys.Section section = section(engine, Exposed.class);

        assertEquals(List.of("hidden", "shown"), section.entries().stream().map(KeyEntry::key)
                .toList());
        assertEquals(KeyEntry.Skip.ALWAYS, entry(section, "hidden").writeSkip());
        assertEquals(KeyEntry.Skip.NEVER, entry(section, "hidden").readSkip());
    }

    @Test
    void aNumberOfTheDeveloperIsASectionBecauseGsonWritesItsFields() {
        TypeKeys.Section section = section(engine(), Amount.class);

        assertEquals(List.of("text"), section.entries().stream().map(KeyEntry::key).toList());
    }

    @Test
    void theNumbersGsonWritesAsOneValueStayScalars() {
        // the number Gson creates when it reads a text, without naming its internal class
        Class<?> parsed = new Gson().fromJson("1", Object.class).getClass();
        for (Class<?> type : List.of(BigInteger.class, BigDecimal.class, AtomicInteger.class,
                AtomicLong.class, parsed, Number.class, int.class,
                Integer.class, double.class, Double.class)) {
            TypeKeys.Value value = assertInstanceOf(TypeKeys.Value.class,
                    engine().describe(type));

            assertEquals(TypeKeys.Value.Reason.SCALAR, value.reason(), type.getName());
        }
    }

    @Test
    void aNumberOfTheDeveloperWithAnAdapterIsOpaque() {
        GsonSerdeEngine engine = GsonSerdeEngine.of(new GsonBuilder()
                .registerTypeAdapter(Amount.class, new AmountAdapter())
                .create());

        TypeKeys.Value value =
                assertInstanceOf(TypeKeys.Value.class, engine.describe(Amount.class));

        assertEquals(TypeKeys.Value.Reason.ADAPTER, value.reason());
    }

    @Test
    void anEnumWithAnAdapterOfTheDeveloperIsOpaque() {
        GsonSerdeEngine engine = GsonSerdeEngine.of(new GsonBuilder()
                .registerTypeAdapter(WithBody.class, new EmptyObjectAdapter())
                .create());

        TypeKeys.Value value =
                assertInstanceOf(TypeKeys.Value.class, engine.describe(WithBody.class));

        assertEquals(TypeKeys.Value.Reason.ADAPTER, value.reason());
    }

    @Test
    void aContainerWithAnAdapterOfTheDeveloperIsOpaque() {
        TypeKeys.Value dictionary = assertInstanceOf(TypeKeys.Value.class,
                GsonSerdeEngine.of(new GsonBuilder()
                        .registerTypeAdapter(Map.class, new EmptyObjectAdapter())
                        .create())
                        .describe(Map.class));
        TypeKeys.Value sequence = assertInstanceOf(TypeKeys.Value.class,
                GsonSerdeEngine.of(new GsonBuilder()
                        .registerTypeAdapter(List.class, new EmptyObjectAdapter())
                        .create())
                        .describe(List.class));

        assertEquals(TypeKeys.Value.Reason.ADAPTER, dictionary.reason());
        assertEquals(TypeKeys.Value.Reason.ADAPTER, sequence.reason());
    }

    @Test
    void anIntegralNumberIsAScalarAndNotAnAdapter() {
        for (Class<?> type : List.of(int.class, Integer.class, long.class, Long.class,
                short.class, Short.class, byte.class, Byte.class)) {
            TypeKeys.Value value = assertInstanceOf(TypeKeys.Value.class,
                    engine().describe(type));

            assertEquals(TypeKeys.Value.Reason.SCALAR, value.reason(), type.getName());
        }
    }

    @Test
    void theAlternateNamesOfSerializedNameAreAcceptedKeys() {
        TypeKeys.Section section = section(engine(), Renamed.class);

        assertEquals("a", section.entries().get(0).key());
        assertEquals(List.of("b", "c"), section.entries().get(0).alternateKeys());
    }

    @Test
    void aTypeHandledByAnAdapterRegisteredOnTheGsonIsOpaque() {
        GsonSerdeEngine engine = GsonSerdeEngine.of(new GsonBuilder()
                .registerTypeAdapter(Colour.class, new ColourAdapter())
                .create());

        TypeKeys.Value value =
                assertInstanceOf(TypeKeys.Value.class, engine.describe(Colour.class));

        assertEquals(TypeKeys.Value.Reason.ADAPTER, value.reason());
    }

    @Test
    void theConstantsOfAnEnumAreWrittenUnderTheirName() {
        TypeKeys.EnumConstants constants = assertInstanceOf(TypeKeys.EnumConstants.class,
                engine().describe(GsonKeyConformanceTest.Level.class));

        assertEquals("low", constants.writtenNames().get(GsonKeyConformanceTest.Level.LOW));
    }

    @Test
    void everyComponentOfARecordIsAnEntry() {
        TypeKeys.Section section = section(engine(), Recorder.class);

        assertEquals(List.of("a", "b"), section.entries().stream().map(KeyEntry::key).toList());
        assertEquals(KeyEntry.Kind.RECORD_COMPONENT, section.entries().get(0).kind());
        assertEquals(KeyEntry.Skip.NEVER, section.entries().get(0).readSkip());
    }

    @Test
    void aTypeGsonCannotInstantiateIsAnError() {
        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().describe(Contract.class));

        assertTrue(error.getMessage().contains(Contract.class.getName()), error.getMessage());
    }

    @Test
    void aWriteTheProbeCannotObserveIsAnError() {
        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().describe(BrokenHolder.class));

        assertTrue(error.getMessage().contains(BrokenHolder.class.getName()), error.getMessage());
        assertEquals(IllegalStateException.class, deepestCause(error).getClass());
    }

    private static Throwable deepestCause(Throwable error) {
        Throwable deepest = error;
        while (deepest.getCause() != null) {
            deepest = deepest.getCause();
        }
        return deepest;
    }

    @Test
    void aNativeDateIsAnErrorOrAnOpaqueValue() {
        // the two bounds of Gson react differently to a class of the JDK: 2.10.1 fails while
        // building the adapter, 2.15.0 blocks the reflection and writes it as a single value
        try {
            TypeKeys keys = engine().describe(LocalDate.class);

            assertInstanceOf(TypeKeys.Value.class, keys);
        } catch (SerdeException error) {
            assertTrue(error.getMessage().contains(LocalDate.class.getName()),
                    error.getMessage());
        }
    }

    @Test
    void aFieldDiscardedByTheStrategyOfTheDeveloperIsSkipped() {
        GsonSerdeEngine engine = GsonSerdeEngine.of(new GsonBuilder()
                .addSerializationExclusionStrategy(byName("secret"))
                .addDeserializationExclusionStrategy(byName("secret"))
                .create());

        TypeKeys.Section section = section(engine, Hidden.class);

        assertEquals(KeyEntry.Skip.ALWAYS, entry(section, "secret").writeSkip());
        assertEquals(KeyEntry.Skip.ALWAYS, entry(section, "secret").readSkip());
        assertEquals(KeyEntry.Skip.NEVER, entry(section, "open").writeSkip());
    }

    @Test
    void aFieldTooRecentForTheVersionOfTheGsonIsSkipped() {
        GsonSerdeEngine engine = GsonSerdeEngine.of(new GsonBuilder().setVersion(1.0).create());

        TypeKeys.Section section = section(engine, Versioned.class);

        assertEquals(KeyEntry.Skip.ALWAYS, entry(section, "late").writeSkip());
        assertEquals(KeyEntry.Skip.ALWAYS, entry(section, "late").readSkip());
        assertEquals(KeyEntry.Skip.NEVER, entry(section, "early").writeSkip());
    }

    @Test
    void aTransientFieldIsAKeyWhenTheGsonDoesNotExcludeIt() {
        GsonSerdeEngine engine = GsonSerdeEngine.of(new GsonBuilder()
                .excludeFieldsWithModifiers(Modifier.STATIC)
                .create());

        TypeKeys.Section section = section(engine, Named.class);

        assertEquals(KeyEntry.Skip.NEVER, entry(section, "cache").writeSkip());
        assertEquals(KeyEntry.Skip.NEVER, entry(section, "cache").readSkip());
    }

    @Test
    void aClassWithoutUsableConstructorIsAnErrorUnlessTheDeveloperProvidesOne() {
        GsonSerdeEngine engine = engine();
        SerdeException error = assertThrows(SerdeException.class,
                () -> engine.describe(OnlyArguments.class));
        assertTrue(error.getMessage().contains(OnlyArguments.class.getName()), error.getMessage());

        GsonSerdeEngine described = GsonSerdeEngine.of(new GsonBuilder()
                .registerTypeAdapter(OnlyArguments.class,
                        (InstanceCreator<OnlyArguments>) type -> new OnlyArguments("v"))
                .create());

        assertEquals(List.of("value"), section(described, OnlyArguments.class).entries().stream()
                .map(KeyEntry::key).toList());
    }

    @Test
    void aConstructorThatRefusesTheDefaultValuesIsAnError() {
        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().describe(Strict.class));

        assertTrue(error.getMessage().contains(Strict.class.getName()), error.getMessage());
    }

    @Test
    void aStaticFieldGsonWritesIsAKey() {
        // the default exclusions are static and transient: with transient alone, Gson writes a
        // static field, and the description follows what Gson writes
        GsonSerdeEngine engine = GsonSerdeEngine.of(new GsonBuilder()
                .excludeFieldsWithModifiers(Modifier.TRANSIENT)
                .create());

        TypeKeys.Section section = section(engine, Named.class);
        List<String> keys = section.entries().stream().map(KeyEntry::key).toList();

        assertTrue(keys.contains("counter"), keys.toString());
    }

    /** A static field, which Gson writes and reads when only the transient modifier is excluded. */
    static class StaticHolder {
        static String shared = "s";

        static int bumps = 0;

        int value = 1;
    }

    /** A singleton: its static field is of the class itself. */
    static class Singleton {
        static Singleton instance = new Singleton();

        int value = 1;
    }

    /** A static field with an adapter of its own. */
    static class AdaptedStatic {
        @JsonAdapter(ColourAdapter.class)
        static Colour colour = new Colour();

        int value = 1;
    }

    @Test
    void aStaticFieldKeepsItsValueAfterTheDescription() {
        StaticHolder.shared = "kept";
        GsonSerdeEngine engine = GsonSerdeEngine.of(new GsonBuilder()
                .excludeFieldsWithModifiers(Modifier.TRANSIENT)
                .create());

        TypeKeys.Section section = section(engine, StaticHolder.class);

        assertEquals("kept", StaticHolder.shared);
        assertTrue(section.entries().stream().map(KeyEntry::key).toList().contains("shared"),
                section.entries().stream().map(KeyEntry::key).toList().toString());
    }

    @Test
    void aStaticFieldKeepsItsValueAfterAReadError() {
        StaticHolder.shared = "kept";
        GsonSerdeEngine engine = GsonSerdeEngine.of(new GsonBuilder()
                .excludeFieldsWithModifiers(Modifier.TRANSIENT)
                .create());
        Config source = newConfig();
        source.set("value", "abc");

        assertThrows(SerdeException.class, () -> engine.deserialize(source, StaticHolder.class));

        assertEquals("kept", StaticHolder.shared);
    }

    @Test
    void aStaticFieldIsNotNullWhileTheDescriptionRuns() throws Exception {
        StaticHolder.shared = "kept";
        GsonSerdeEngine engine = GsonSerdeEngine.of(new GsonBuilder()
                .excludeFieldsWithModifiers(Modifier.TRANSIENT)
                .create());
        AtomicInteger nulls = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> describing = pool.submit(() -> {
                for (int i = 0; i < 400; i++) {
                    engine.describe(StaticHolder.class);
                }
                return null;
            });
            while (!describing.isDone()) {
                if (StaticHolder.shared == null) {
                    nulls.incrementAndGet();
                }
            }
            describing.get();
        } finally {
            pool.shutdown();
        }

        assertEquals(0, nulls.get(), "a static field was null while the class was described");
        assertEquals("kept", StaticHolder.shared);
    }

    @Test
    void aStaticCounterIncrementedDuringTheDescriptionKeepsItsValue() throws Exception {
        StaticHolder.bumps = 0;
        int increments = 200_000;
        ExecutorService pool = Executors.newFixedThreadPool(5);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int thread = 0; thread < 4; thread++) {
                futures.add(pool.submit(() -> {
                    for (int i = 0; i < 400; i++) {
                        GsonSerdeEngine engine = GsonSerdeEngine.of(new GsonBuilder()
                                .excludeFieldsWithModifiers(Modifier.TRANSIENT)
                                .create());
                        engine.describe(StaticHolder.class);
                    }
                    return null;
                }));
            }
            Future<?> bumping = pool.submit(() -> {
                for (int i = 0; i < increments; i++) {
                    StaticHolder.bumps++;
                }
                return null;
            });
            for (Future<?> future : futures) {
                future.get();
            }
            bumping.get();
        } finally {
            pool.shutdown();
        }

        assertEquals(increments, StaticHolder.bumps,
                "the description rolled a concurrent write back");
    }

    @Test
    void aStaticFieldOfItsOwnClassKeepsItsValue() {
        Singleton.instance = new Singleton();
        Singleton kept = Singleton.instance;
        GsonSerdeEngine engine = GsonSerdeEngine.of(new GsonBuilder()
                .excludeFieldsWithModifiers(Modifier.TRANSIENT)
                .create());

        TypeKeys.Section section = section(engine, Singleton.class);

        assertSame(kept, Singleton.instance);
        assertEquals(List.of("instance", "value"), section.entries().stream()
                .map(KeyEntry::key).toList());
    }

    @Test
    void aStaticFieldWithAFieldAdapterKeepsItsValue() {
        Colour kept = AdaptedStatic.colour;
        GsonSerdeEngine engine = GsonSerdeEngine.of(new GsonBuilder()
                .excludeFieldsWithModifiers(Modifier.TRANSIENT)
                .create());

        TypeKeys.Section section = section(engine, AdaptedStatic.class);

        assertSame(kept, AdaptedStatic.colour);
        assertEquals(List.of("colour", "value"), section.entries().stream()
                .map(KeyEntry::key).toList());
    }

    /**
     * Static fields of every kind, all of them keys when the exclusions of the Gson keep them: a
     * probe that read the value of a key into the class would assign them (rule K7).
     */
    static class StaticFields {
        @Expose
        static Object any = "original";

        @Expose
        static JsonElement tree = new JsonPrimitive("original");

        @Expose
        static JsonNull nothing = JsonNull.INSTANCE;

        @Expose
        static String text = "original";

        @Expose
        static int number = 7;

        @Expose
        static List<String> values = new ArrayList<>(List.of("original"));

        @Expose
        @JsonAdapter(ColourAdapter.class)
        static Colour colour = new Colour();

        @Expose(deserialize = false)
        @JsonAdapter(ColourAdapter.class)
        static Colour writeOnly = new Colour();

        int editable = 1;

        /** Puts every static field back to a value that a description must not change. */
        static void reset() {
            any = "original";
            tree = new JsonPrimitive("original");
            nothing = JsonNull.INSTANCE;
            text = "original";
            number = 7;
            values = new ArrayList<>(List.of("original"));
            colour = new Colour();
            writeOnly = new Colour();
        }
    }

    /**
     * The configurations that keep the static fields bound, with the ones of the conformance
     * suites: none of them may make a description write into the class.
     */
    private static Map<String, GsonBuilder> configurationsBindingStatics() {
        Map<String, GsonBuilder> configurations = new LinkedHashMap<>();
        configurations.put("the plain exclusions",
                new GsonBuilder().excludeFieldsWithModifiers(Modifier.TRANSIENT));
        configurations.put("a naming policy", new GsonBuilder()
                .excludeFieldsWithModifiers(Modifier.TRANSIENT)
                .setFieldNamingPolicy(FieldNamingPolicy.UPPER_CAMEL_CASE));
        configurations.put("an adapter for the strings", new GsonBuilder()
                .excludeFieldsWithModifiers(Modifier.TRANSIENT)
                .registerTypeAdapter(String.class, new TextAdapter()));
        configurations.put("a version", new GsonBuilder()
                .excludeFieldsWithModifiers(Modifier.TRANSIENT).setVersion(2.0));
        configurations.put("a deserialization exclusion strategy", new GsonBuilder()
                .excludeFieldsWithModifiers(Modifier.TRANSIENT)
                .addDeserializationExclusionStrategy(byName("editable")));
        configurations.put("the expose annotation", new GsonBuilder()
                .excludeFieldsWithoutExposeAnnotation()
                .excludeFieldsWithModifiers(Modifier.TRANSIENT));
        return configurations;
    }

    /** Writes a string as it is: enough for the probe, which writes the value of a field. */
    static final class TextAdapter extends TypeAdapter<String> {

        @Override
        public void write(JsonWriter out, String value) throws IOException {
            out.value(value);
        }

        @Override
        public String read(JsonReader in) throws IOException {
            return in.nextString();
        }
    }

    private static Map<Field, Object> staticFieldsOf(Class<?> type) {
        Map<Field, Object> values = new LinkedHashMap<>();
        for (Class<?> current = type; current != null && current != Object.class;
             current = current.getSuperclass()) {
            for (Field field : current.getDeclaredFields()) {
                if (!field.isSynthetic() && Modifier.isStatic(field.getModifiers())) {
                    values.put(field, staticValue(field));
                }
            }
        }
        return values;
    }

    private static Object staticValue(Field field) {
        try {
            if (!field.canAccess(null)) {
                field.setAccessible(true);
            }
            return field.get(null);
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError("cannot read the static field " + field, exception);
        }
    }

    @Test
    void noConfigurationWritesIntoTheStaticFieldsOfTheClass() {
        for (Map.Entry<String, GsonBuilder> configuration
                : configurationsBindingStatics().entrySet()) {
            StaticFields.reset();
            Map<Field, Object> before = staticFieldsOf(StaticFields.class);
            GsonSerdeEngine engine = GsonSerdeEngine.of(configuration.getValue().create());

            section(engine, StaticFields.class);

            List<String> written = new ArrayList<>();
            for (Map.Entry<Field, Object> expected : before.entrySet()) {
                Object actual = staticValue(expected.getKey());
                if (!Objects.equals(expected.getValue(), actual)) {
                    written.add(expected.getKey().getName() + ": " + expected.getValue()
                            + " became " + actual);
                }
            }
            assertTrue(written.isEmpty(), "the description wrote into the static fields ["
                    + String.join(", ", written) + "] with " + configuration.getKey());
        }
    }

    @Test
    void aStaticFieldGsonSkipsOnReadIsDescribedAsSkipped() {
        GsonSerdeEngine engine = GsonSerdeEngine.of(new GsonBuilder()
                .excludeFieldsWithoutExposeAnnotation()
                .excludeFieldsWithModifiers(Modifier.TRANSIENT)
                .create());

        TypeKeys.Section section = section(engine, StaticFields.class);

        assertEquals(KeyEntry.Skip.ALWAYS, entry(section, "writeOnly").readSkip());
        assertEquals(KeyEntry.Skip.NEVER, entry(section, "writeOnly").writeSkip());
        assertEquals(KeyEntry.Skip.NEVER, entry(section, "colour").readSkip());
        assertEquals(KeyEntry.Skip.NEVER, entry(section, "any").readSkip());
    }

    @Test
    void theBodyOfAnEnumConstantIsDescribedAsItsEnum() {
        TypeKeys keys = engine().describe(WithBody.HIGH.getClass());

        TypeKeys.EnumConstants constants = assertInstanceOf(TypeKeys.EnumConstants.class, keys);
        assertEquals("HIGH", constants.writtenNames().get(WithBody.HIGH));
        assertEquals("LOW", constants.writtenNames().get(WithBody.LOW));
    }

    @Test
    void aBuiltInAdapterOfTheGsonDoesNotMakeAKeyUnreadable() {
        TypeKeys.Section section = section(engine(), Untyped.class);

        assertEquals(KeyEntry.Skip.NEVER, entry(section, "anything").readSkip());
        assertEquals(KeyEntry.Skip.NEVER, entry(section, "extra").readSkip());
        assertEquals(KeyEntry.Skip.NEVER, entry(section, "colour").readSkip());
    }

    @Test
    void aPrimitiveComponentOfARecordIsStillRead() {
        TypeKeys.Section section = section(engine(), Primitives.class);

        for (KeyEntry entry : section.entries()) {
            assertEquals(KeyEntry.Skip.NEVER, entry.readSkip(), entry.key());
        }
    }

    @Test
    void aContextUsesTheDescriberOfTheEngineThatWrites() {
        GsonSerdeEngine gson = GsonSerdeEngine.of(new GsonBuilder()
                .setFieldNamingPolicy(FieldNamingPolicy.UPPER_CAMEL_CASE)
                .create());

        Optional<ConfigKeyDescriber> writeSide =
                new SerdeContext(ObjectSerializer.standard(), gson).keyDescriber();
        Optional<ConfigKeyDescriber> readSide =
                new SerdeContext(gson, ObjectDeserializer.standard()).keyDescriber();

        TypeKeys defaultKeys = writeSide.orElseThrow().describe(Named.class);
        TypeKeys gsonKeys = readSide.orElseThrow().describe(Named.class);

        assertEquals("userName", assertInstanceOf(TypeKeys.Section.class, defaultKeys)
                .entries().get(0).key());
        assertEquals("UserName", assertInstanceOf(TypeKeys.Section.class, gsonKeys)
                .entries().get(0).key());
    }

    @Test
    void theAlternateNamesOfTheNamingStrategyAreAcceptedKeys() {
        assumeTrue(hasAlternateNames(),
                "FieldNamingStrategy.alternateNames appears in Gson 2.13.1");
        GsonSerdeEngine engine = namingEngine();

        TypeKeys.Section section = section(engine, Named.class);

        assertEquals(List.of("other"), entry(section, "userName").alternateKeys());
    }

    @Test
    void theAlternateNamesOfAStrategyOfAnotherPackageAreAcceptedKeys() {
        assumeTrue(hasAlternateNames(),
                "FieldNamingStrategy.alternateNames appears in Gson 2.13.1");
        GsonSerdeEngine engine = GsonSerdeEngine.of(new GsonBuilder()
                .setFieldNamingStrategy(AliasingStrategies.aliasing())
                .create());

        TypeKeys.Section section = section(engine, Named.class);

        assertEquals(List.of("alias"), entry(section, "userName").alternateKeys());
    }

    @Test
    void theNamingStrategyAddsNothingToTheAlternateNamesOfSerializedName() {
        assumeTrue(hasAlternateNames(),
                "FieldNamingStrategy.alternateNames appears in Gson 2.13.1");
        GsonSerdeEngine engine = namingEngine();
        TypeKeys.Section section = section(engine, Renamed.class);
        Config source = newConfig();
        source.set(List.of("other"), "read");

        Renamed read = engine.deserialize(source, Renamed.class);

        // Gson calls alternateNames only for a field without @SerializedName, and reads the keys of
        // the annotation: the describer follows, else it advertises a name Gson does not accept
        assertEquals(List.of("b", "c"), section.entries().get(0).alternateKeys());
        assertEquals("n", read.name);
    }

    private static GsonSerdeEngine namingEngine() {
        return GsonSerdeEngine.of(new GsonBuilder()
                .setFieldNamingStrategy(new NamingStrategy())
                .create());
    }

    private static Config newConfig() {
        return Config.of(LinkedHashMap::new, InMemoryFormat.defaultInstance());
    }

    /** A naming strategy that declares the method added in Gson 2.13.1, without overriding it. */
    static class NamingStrategy implements FieldNamingStrategy {

        @Override
        public String translateName(Field field) {
            return field.getName();
        }

        @SuppressWarnings("unused")
        public List<String> alternateNames(Field field) {
            return List.of("other");
        }
    }

    private static boolean hasAlternateNames() {
        try {
            FieldNamingStrategy.class.getMethod("alternateNames", Field.class);
            return true;
        } catch (NoSuchMethodException exception) {
            return false;
        }
    }

    private static ExclusionStrategy byName(String name) {
        return new ExclusionStrategy() {
            @Override
            public boolean shouldSkipField(FieldAttributes attributes) {
                return attributes.getName().equals(name);
            }

            @Override
            public boolean shouldSkipClass(Class<?> type) {
                return false;
            }
        };
    }
}
