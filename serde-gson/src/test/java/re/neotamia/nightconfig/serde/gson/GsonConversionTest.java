package re.neotamia.nightconfig.serde.gson;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSyntaxException;
import com.google.gson.TypeAdapter;
import com.google.gson.TypeAdapterFactory;
import com.google.gson.ExclusionStrategy;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonSerializer;
import com.google.gson.FieldAttributes;
import com.google.gson.annotations.JsonAdapter;
import com.google.gson.annotations.SerializedName;
import com.google.gson.annotations.Since;
import com.google.gson.annotations.Until;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.ObjectSerializer;
import re.neotamia.nightconfig.core.serde.SerdeException;
import re.neotamia.nightconfig.json.JsonFormat;
import re.neotamia.nightconfig.serde.testkit.ConfigAssertions;
import re.neotamia.nightconfig.serde.testkit.Formats;
import re.neotamia.nightconfig.serde.testkit.model.Derived;
import re.neotamia.nightconfig.serde.testkit.model.Point;
import re.neotamia.nightconfig.toml.TomlFormat;

import java.io.IOException;
import java.io.StringReader;
import java.lang.reflect.Modifier;
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What the Gson engine converts, beyond the equivalence suite: the annotations and the adapters of
 * the supplied instance (contract engine-modules G1 to G3, G5), the numbers, the nulls, the order
 * of the keys and the rule S1.
 */
class GsonConversionTest {

    static class Renamed {
        @SerializedName("display-name")
        String displayName = "visible";

        int other = 7;
    }

    /** A type handled by an adapter registered on the Gson: written as a single value. */
    record Color(int red, int green, int blue) {
    }

    static class Palette {
        Color primary = new Color(1, 127, 255);
    }

    interface Named {
        String name();
    }

    static class NamedOne implements Named {
        String suffix = "!";

        @Override
        public String name() {
            return "one";
        }
    }

    static class Numbers {
        int intValue = 1;
        long longValue = 2L;
        short shortValue = 3;
        byte byteValue = 4;
        float floatValue = 5.5f;
        double doubleValue = 6.25d;
        char charValue = 'x';
        BigInteger bigInteger = new BigInteger("123456789012345678901234567890");
        BigDecimal bigDecimal = new BigDecimal("12345.6789");
    }

    static class Nullable {
        String text = null;
        int number = 1;
    }

    private static final Gson COLOR_GSON = new GsonBuilder()
            .registerTypeAdapter(Color.class, new ColorAdapter())
            .create();

    private static final Gson NAMED_GSON = new GsonBuilder()
            .registerTypeAdapterFactory(new NamedFactory())
            .create();

    /** Writes a colour as {@code #RRGGBB}, configured by the test. */
    static class ColorAdapter extends TypeAdapter<Color> {
        @Override
        public void write(JsonWriter out, Color value) throws IOException {
            if (value == null) {
                out.nullValue();
                return;
            }
            out.value(String.format("#%02X%02X%02X", value.red(), value.green(), value.blue()));
        }

        @Override
        public Color read(JsonReader in) throws IOException {
            if (in.peek() == com.google.gson.stream.JsonToken.NULL) {
                in.nextNull();
                return null;
            }
            if (in.peek() != com.google.gson.stream.JsonToken.STRING) {
                throw new IOException("not a colour: " + in.peek());
            }
            String text = in.nextString();
            return new Color(
                    Integer.parseInt(text.substring(1, 3), 16),
                    Integer.parseInt(text.substring(3, 5), 16),
                    Integer.parseInt(text.substring(5, 7), 16));
        }
    }

    /** Writes every {@link Named} by its name. */
    static class NamedFactory implements TypeAdapterFactory {
        @Override
        @SuppressWarnings({ "unchecked", "rawtypes" })
        public <T> TypeAdapter<T> create(Gson gson, TypeToken<T> type) {
            if (!Named.class.isAssignableFrom(type.getRawType())) {
                return null;
            }
            return (TypeAdapter<T>) new TypeAdapter<Named>() {
                @Override
                public void write(JsonWriter out, Named value) throws IOException {
                    out.value(value.name());
                }

                @Override
                public Named read(JsonReader in) throws IOException {
                    String name = in.nextString();
                    return () -> name;
                }
            };
        }
    }

    /**
     * A class whose adapter starts another read into an existing instance before it delegates: the
     * nested read must not consume the destination of the enclosing one (code review of the PR,
     * comment 5091409252).
     */
    @JsonAdapter(DelegatingReadFactory.class)
    static class Enclosing {
        String name = "n";
    }

    /** The instance of the nested read. */
    static class NestedRead {
        String text = "t";
    }

    /** The engine the adapter of {@link Enclosing} calls, once. */
    static final AtomicReference<GsonSerdeEngine> NESTED_READ = new AtomicReference<>();

    /** An adapter of {@link Enclosing} that delegates, after a nested read. */
    static final class DelegatingReadFactory implements TypeAdapterFactory {

        @Override
        public <T> TypeAdapter<T> create(Gson gson, TypeToken<T> type) {
            TypeAdapter<T> delegate = gson.getDelegateAdapter(this, type);
            return new TypeAdapter<>() {
                @Override
                public void write(JsonWriter out, T value) throws IOException {
                    delegate.write(out, value);
                }

                @Override
                public T read(JsonReader in) throws IOException {
                    GsonSerdeEngine engine = NESTED_READ.getAndSet(null);
                    if (engine != null) {
                        Config other = JsonFormat.fancyInstance().createConfig();
                        other.set("text", "nested");
                        engine.deserializeFields(other, new NestedRead());
                    }
                    return delegate.read(in);
                }
            };
        }
    }

    @Test
    void aNestedReadStartedByAnAdapterKeepsTheDestinationOfTheEnclosingRead() {
        GsonSerdeEngine engine = engine();
        Config config = JsonFormat.fancyInstance().createConfig();
        config.set("name", "outer");
        Enclosing destination = new Enclosing();

        NESTED_READ.set(engine);
        try {
            engine.deserializeFields(config, destination);
        } finally {
            NESTED_READ.set(null);
        }

        assertEquals("outer", destination.name);
    }

    /** A dictionary of the developer whose own argument is its key, its value fixed. */
    static class Buckets<K> extends LinkedHashMap<K, Filled> {
    }

    /** A class with an untyped field, the value a dictionary or a list of Gson. */
    static class Filled {
        String name = "n";
        Object extra = null;
    }

    /** A holder of collections whose elements Gson reads as values of no declared type. */
    static class Collections2 {
        Set<Object> items = new LinkedHashSet<>();
    }

    /** A holder of a sorted set of elements Gson reads as values of no declared type. */
    static class Sorted {
        SortedSet<Object> levels = new TreeSet<>();
    }

    /** A holder of a sorted set the developer ordered. */
    static class SortedByText {
        SortedSet<Object> levels = new TreeSet<>(Comparator.comparing(Object::toString));
    }

    /** A value no order compares. */
    static class Plain {
        int value = 1;
    }

    /** A number of the developer whose text is not a decimal. */
    static final class Ratio extends Number {

        @Override
        public int intValue() {
            return 0;
        }

        @Override
        public long longValue() {
            return 0L;
        }

        @Override
        public float floatValue() {
            return 0.5f;
        }

        @Override
        public double doubleValue() {
            return 0.5d;
        }

        @Override
        public String toString() {
            return "1/2";
        }
    }

    /** A holder of that number. */
    static class WithRatio {
        Number ratio = new Ratio();
    }

    /** A node of a graph an adapter of the developer points at, longer than the depth limit. */
    static class ChainNode {
        ChainNode next;
        Object meta;
    }

    /** What such an adapter keeps: a deep chain, and a dictionary the adapter set itself. */
    static class SharedRegistry {
        ChainNode head;
        Object settings;
    }

    /** A value no reflective adapter of Gson builds: the adapter of the test does. */
    static class AdaptedHandle {
        final String name;
        final SharedRegistry registry;

        AdaptedHandle(String name, SharedRegistry registry) {
            this.name = name;
            this.registry = registry;
        }
    }

    /** A holder of that value. */
    static class WithAdaptedHandle {
        AdaptedHandle handle;
    }

    /** A configuration the engine built, or the developer holds, next to untyped values. */
    static class WithConfigurations {
        Object any;
        Map<String, Object> map = new LinkedHashMap<>();
        List<Object> list = new ArrayList<>();
        Config section = Config.inMemory();
    }

    /** A sorted set declared raw, whose elements have no declared type either. */
    @SuppressWarnings("rawtypes")
    static class RawSorted {
        SortedSet levels = new TreeSet();
    }

    /** A holder of a sorted set of strings, which Gson orders itself. */
    static class SortedStrings {
        SortedSet<String> levels = new TreeSet<>();
    }

    /** An adapter of the developer for an untyped sorted set, which reads a text. */
    static final class TextSorted extends TypeAdapter<SortedSet<Object>> {

        @Override
        public void write(JsonWriter out, SortedSet<Object> value) throws IOException {
            out.value(String.join(",", value.stream().map(String::valueOf).toList()));
        }

        @Override
        public SortedSet<Object> read(JsonReader in) throws IOException {
            SortedSet<Object> read = new TreeSet<>();
            for (String part : in.nextString().split(",")) {
                read.add(part);
            }
            return read;
        }
    }

    /** A key of a dictionary whose name is the written name of another constant. */
    enum CollidingKey {
        @SerializedName("B")
        A,
        @SerializedName("A")
        B
    }

    /** A dictionary keyed by such an enum, whose values are sections. */
    static class CollidingDictionary {
        Map<CollidingKey, Filled> entries = new LinkedHashMap<>();
    }

    /** A key whose adapter reads "A" as no key and "B" as the constant A. */
    enum ShiftedKey {
        A,
        B
    }

    /** A dictionary keyed by that enum, whose values are sections. */
    static class ShiftedDictionary {
        Map<ShiftedKey, Filled> entries = new LinkedHashMap<>();
    }

    /** Reads "A" as null and "B" as {@code A}, so only the adapter knows which member is which. */
    static final class ShiftedKeyAdapter extends TypeAdapter<ShiftedKey> {
        @Override
        public void write(JsonWriter out, ShiftedKey value) throws IOException {
            out.value(value == null ? "A" : "B");
        }

        @Override
        public ShiftedKey read(JsonReader in) throws IOException {
            return in.nextString().equals("B") ? ShiftedKey.A : null;
        }
    }

    /** A holder of a sorted set of a type that is not comparable. */
    static class SortedOfPlain {
        SortedSet<Plain> items = new TreeSet<>();
    }

    /**
     * A destination the describer refuses: its only constructor rejects the instance a probe would
     * build, so no field of it is known to the read.
     */
    static class NoDefault {
        Object cache = new LinkedHashMap<>();

        NoDefault(int value) {
            if (value <= 0) {
                throw new IllegalArgumentException("the probe cannot build this instance");
            }
            ((Map<String, Integer>) cache).put("kept", 1);
        }
    }

    @Test
    void theValueTypeOfADictionarySubclassIsResolvedThroughItsSupertype() {
        Config inner = JsonFormat.fancyInstance().createConfig();
        inner.set("name", "read");
        Config extra = JsonFormat.fancyInstance().createConfig();
        extra.set("k", 1);
        inner.set("extra", extra);
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("a", inner);

        Buckets<String> read = engine().deserialize(source,
                new TypeToken<Buckets<String>>() {
                }.getType());

        assertInstanceOf(UnmodifiableConfig.class, read.get("a").extra);
        assertEquals("read", read.get("a").name);
    }

    @Test
    void theElementsOfASetAreConvertedLikeThoseOfAList() {
        Config element = JsonFormat.fancyInstance().createConfig();
        element.set("k", 1);
        Config source = JsonFormat.fancyInstance().createConfig();
        List<Object> elements = new ArrayList<>();
        elements.add(element);
        source.set("items", elements);

        Collections2 read = engine().deserialize(source, Collections2.class);

        assertEquals(1, read.items.size());
        assertInstanceOf(UnmodifiableConfig.class, read.items.iterator().next());
    }

    @Test
    void aSortedSetOfScalarsStaysSorted() {
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("levels", List.of("c", "a", "b"));

        Sorted read = engine().deserialize(source, Sorted.class);

        assertInstanceOf(TreeSet.class, read.levels);
        assertEquals(List.of("a", "b", "c"), new ArrayList<>(read.levels));
    }

    @Test
    void aSortedSetOfSectionsIsRefusedWithAMessageThatNamesTheOrder() {
        Config element = JsonFormat.fancyInstance().createConfig();
        element.set("k", 1);
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("levels", List.of(element));

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().deserialize(source, Sorted.class));

        assertEquals(List.of("levels"), error.getConfigPath());
        assertTrue(error.getMessage().contains("sorted set"), error.getMessage());
        assertTrue(error.getMessage().contains("not Comparable"), error.getMessage());
    }

    @Test
    void theReadReplacesTheSortedSetOfTheDestinationAndItsComparator() {
        SortedByText destination = new SortedByText();
        SortedSet<Object> before = destination.levels;
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("levels", List.of(10, 2));

        engine().deserializeFields(source, destination);

        assertNotSame(before, destination.levels, "Gson builds the set of the read");
        assertNotSame(before.comparator(), destination.levels.comparator(),
                "the comparator of the destination is not the one of the read");
        assertEquals(List.of(2, 10), new ArrayList<>(destination.levels),
                "the set of the read orders the numbers by value, not by their text");
    }

    @Test
    void theNumbersOfASortedSetOfUntypedElementsAreOrderedByValue() {
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("levels", List.of(1, 2.5));

        Sorted read = engine().deserialize(source, Sorted.class);

        assertEquals(List.of(1, 2.5), new ArrayList<>(read.levels));
        assertInstanceOf(Integer.class, read.levels.iterator().next());
    }

    @Test
    void aSortedSetOfNumbersOrdersThemWhateverTheOrderOfTheFile() {
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("levels", List.of(2.5, 1));

        Sorted read = engine().deserialize(source, Sorted.class);

        assertEquals(List.of(1, 2.5), new ArrayList<>(read.levels));
    }

    @Test
    void aSortedSetOfNumbersKeepsOneOfTwoValuesThatAreEqual() {
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("levels", List.of(1, 1.0));

        Sorted read = engine().deserialize(source, Sorted.class);

        assertEquals(1, read.levels.size(), "two numbers of one value are one element");
        assertInstanceOf(Integer.class, read.levels.iterator().next());
    }

    @Test
    void aSortedSetOfBigNumbersIsOrderedByValue() {
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("levels", List.of(new BigInteger("12345678901234567891"),
                new BigInteger("12345678901234567890")));

        Sorted read = engine().deserialize(source, Sorted.class);

        assertEquals(new BigInteger("12345678901234567890"), new ArrayList<>(read.levels).get(0));
    }

    @Test
    void aSpecialNumberOfASortedSetIsOrderedWithoutADecimalForm() {
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("levels", List.of(Double.NaN, 1.0));

        Sorted read = engine().deserialize(source, Sorted.class);

        List<Object> elements = new ArrayList<>(read.levels);
        assertEquals(2, elements.size(), "a NaN is a number, so it is added after the others");
        assertEquals(1.0, elements.get(0));
        assertTrue(elements.get(1) instanceof Double number && Double.isNaN(number));
    }

    @Test
    void aSortedSetDeclaredRawOrdersItsNumbersToo() {
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("levels", List.of(2.5, 1));

        RawSorted read = engine().deserialize(source, RawSorted.class);

        assertEquals(List.of(1, 2.5), new ArrayList<>(read.levels));
    }

    @Test
    void aSortedSetOfStringsIsTheOneOfGson() {
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("levels", List.of("b", "a"));

        SortedStrings read = engine().deserialize(source, SortedStrings.class);

        assertEquals(List.of("a", "b"), new ArrayList<>(read.levels));
        assertNull(read.levels.comparator(), "the order of a declared type is Gson's");
    }

    @Test
    void aSortedSetOfValuesItCannotOrderSaysWhatItNeeds() {
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("levels", List.of("a", 1));

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().deserialize(source, Sorted.class));

        assertTrue(error.getMessage().contains("must be comparable"), error.getMessage());
    }

    @Test
    void aSortedSetOfAnAbsentValueIsNull() {
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("levels", null);

        Sorted read = engine().deserialize(source, Sorted.class);

        assertNull(read.levels);
    }

    @Test
    void aSortedSetOfAnElementItCannotOrderSaysWhatItNeeds() {
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("levels", Arrays.asList(1, null));

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().deserialize(source, Sorted.class));

        assertTrue(error.getMessage().contains("must be comparable"), error.getMessage());
    }

    @Test
    void aSortedSetIsWrittenAsAnArrayLikeAnyCollection() {
        Sorted source = new Sorted();
        source.levels.add("b");
        source.levels.add("a");

        Sorted read = engine().deserialize(writeFields(engine(), source), Sorted.class);

        assertEquals(List.of("a", "b"), new ArrayList<>(read.levels));
    }

    @Test
    void aSortedSetTheDeveloperAdaptsIsReadByThatAdapter() {
        GsonSerdeEngine engine = GsonSerdeEngine.of(new GsonBuilder()
                .registerTypeAdapter(new TypeToken<SortedSet<Object>>() {
                }.getType(), new TextSorted())
                .create());
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("levels", "b,a");

        Sorted read = engine.deserialize(source, Sorted.class);

        assertEquals(List.of("a", "b"), new ArrayList<>(read.levels));
    }

    @Test
    void aDictionaryKeyIsTheOneGsonReadsWhenTheNamesCollide() {
        // Gson reads "A" as the constant whose @SerializedName is "A", which is B, and "B" as A:
        // the name of a constant is the name its annotation gives it, not the java one
        Config byA = JsonFormat.fancyInstance().createConfig();
        byA.set("name", "written under A");
        Config extra = JsonFormat.fancyInstance().createConfig();
        extra.set("k", 1);
        byA.set("extra", extra);
        Config byB = JsonFormat.fancyInstance().createConfig();
        byB.set("name", "written under B");
        Config entries = JsonFormat.fancyInstance().createConfig();
        entries.set("A", byA);
        entries.set("B", byB);
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("entries", entries);

        CollidingDictionary read = engine().deserialize(source, CollidingDictionary.class);

        assertEquals("written under A", read.entries.get(CollidingKey.B).name,
                "the member written under A is read as the constant B");
        assertInstanceOf(UnmodifiableConfig.class, read.entries.get(CollidingKey.B).extra,
                "the conversion follows the member Gson read the value from");
        assertEquals("written under B", read.entries.get(CollidingKey.A).name);
    }

    @Test
    void aSortedSetOfATypeThatIsNotComparableSaysTheElementsMustBeComparable() {
        Config element = JsonFormat.fancyInstance().createConfig();
        element.set("k", 1);
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("items", List.of(element));

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().deserialize(source, SortedOfPlain.class));

        assertTrue(error.getMessage().contains("must be comparable"), error.getMessage());
        assertFalse(error.getMessage().contains("declare the type"), error.getMessage());
    }

    @Test
    void aConfigurationNestedTooDeeplyIsAnErrorAndNotAStackOverflow() {
        Config root = Config.inMemory();
        Config current = root;
        for (int i = 0; i < 20_000; i++) {
            Config next = Config.inMemory();
            current.set("level", next);
            current = next;
        }
        current.set("leaf", 1);

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().deserialize(root, Map.class));

        assertTrue(error.getMessage().contains("nested"), error.getMessage());
    }

    @Test
    void theContainersOfAClassTheDescriberRefusesAreKept() {
        NoDefault destination = new NoDefault(1);
        Object before = destination.cache;
        // the probe builds its instance with gson.fromJson, so the constructor of the class runs
        // and refuses the default values: the description of the class fails
        assertThrows(SerdeException.class, () -> engine().describe(NoDefault.class));

        engine().deserializeFields(JsonFormat.fancyInstance().createConfig(), destination);

        assertSame(before, destination.cache);
    }

    /** A superclass whose field a subclass shadows under another key. */
    static class ShadowParent {
        @SerializedName("parentData")
        Object data = new LinkedHashMap<>();

        Object parentData() {
            return data;
        }
    }

    /** The subclass: its field has the java name of the field of its superclass. */
    static class ShadowChild extends ShadowParent {
        @SerializedName("childData")
        Object data = null;

        Object childData() {
            return data;
        }
    }

    @Test
    void theKeyOfAFieldOfASubclassDoesNotFillTheFieldOfItsSuperclassOfTheSameName() {
        Config inner = JsonFormat.fancyInstance().createConfig();
        inner.set("k", 1);
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("childData", inner);

        ShadowChild read = engine().deserialize(source, ShadowChild.class);

        assertInstanceOf(UnmodifiableConfig.class, read.childData());
        assertInstanceOf(Map.class, read.parentData());
        assertFalse(read.parentData() instanceof UnmodifiableConfig);
    }

    /** A dictionary whose keys are enums renamed by Gson. */
    static class RenamedDictionary {
        Map<RenamedLevelForMap, Integer> entries = new LinkedHashMap<>();
    }

    /** An enum written under another name, used as a key. */
    enum RenamedLevelForMap {
        @SerializedName("low")
        LOW,
        @SerializedName("hi")
        HIGH
    }

    /** A field with a primary key and an alternate one, whose value is a section. */
    static class BothKeys {
        @SerializedName(value = "first", alternate = {"second"})
        Filled payload = null;
    }

    /** A key whose adapter refuses to write it. */
    static class ThrowingKey {
        @Override
        public String toString() {
            return "the key";
        }
    }

    /** A dictionary of such keys. */
    static class ThrowingKeys {
        Map<ThrowingKey, Integer> entries = new LinkedHashMap<>();
    }

    @Test
    void aDictionaryKeyItsAdapterCannotWriteFailsAtTheDictionary() {
        ThrowingKeys source = new ThrowingKeys();
        source.entries.put(new ThrowingKey(), 1);
        GsonSerdeEngine engine = GsonSerdeEngine.of(new GsonBuilder()
                .enableComplexMapKeySerialization()
                .registerTypeAdapter(ThrowingKey.class, new TypeAdapter<ThrowingKey>() {
                    @Override
                    public void write(JsonWriter out, ThrowingKey value) throws IOException {
                        throw new IllegalStateException("this key cannot be written");
                    }

                    @Override
                    public ThrowingKey read(JsonReader in) {
                        throw new UnsupportedOperationException("this key cannot be read");
                    }
                })
                .create());

        SerdeException error = assertThrows(SerdeException.class,
                () -> writeFields(engine, source));

        // the locator names the dictionary: a key that cannot be written is not the culprit of a
        // deeper failure (E14)
        assertEquals(List.of("entries"), error.getConfigPath());
        assertTrue(error.getMessage().contains("this key cannot be written"), error.getMessage());
    }

    /** A key whose adapter writes a structure, so a complex dictionary cannot name it itself. */
    static final class StructuredKey {

        @Override
        public String toString() {
            return "structured";
        }
    }

    /** A dictionary of such keys, whose value cannot be written. */
    static class StructuredKeys {
        Map<StructuredKey, Plain> entries = new LinkedHashMap<>();
    }

    @Test
    void aKeyItsAdapterWritesAsAStructureIsNamedByItsText() {
        StructuredKeys source = new StructuredKeys();
        source.entries.put(new StructuredKey(), new Plain());
        GsonSerdeEngine engine = GsonSerdeEngine.of(new GsonBuilder()
                .enableComplexMapKeySerialization()
                .registerTypeAdapter(StructuredKey.class, new TypeAdapter<StructuredKey>() {
                    @Override
                    public void write(JsonWriter out, StructuredKey value) throws IOException {
                        out.beginObject();
                        out.endObject();
                    }

                    @Override
                    public StructuredKey read(JsonReader in) {
                        throw new UnsupportedOperationException("this key cannot be read");
                    }
                })
                .registerTypeAdapter(Plain.class, new TypeAdapter<Plain>() {
                    @Override
                    public void write(JsonWriter out, Plain value) throws IOException {
                        throw new IllegalStateException("this value cannot be written");
                    }

                    @Override
                    public Plain read(JsonReader in) {
                        throw new UnsupportedOperationException("this value cannot be read");
                    }
                })
                .create());

        SerdeException error = assertThrows(SerdeException.class,
                () -> writeFields(engine, source));

        assertEquals(List.of("entries", "structured"), error.getConfigPath());
    }

    @Test
    void aDictionaryIsWrittenWithTheTextOfItsKeysUnlessGsonWritesTheirAdapter() {
        RenamedDictionary source = new RenamedDictionary();
        source.entries.put(RenamedLevelForMap.HIGH, 2);

        Config simple = writeFields(engine(), source);
        Config complex = writeFields(GsonSerdeEngine.of(new GsonBuilder()
                .enableComplexMapKeySerialization()
                .create()), source);

        assertEquals((Object) 2, simple.get("entries.HIGH"));
        assertNull(simple.get("entries.hi"));
        assertEquals((Object) 2, complex.get("entries.hi"));
        assertNull(complex.get("entries.HIGH"));
    }

    @Test
    void aKeyOfADictionaryIsPairedByTheNameOfItsMode() {
        assertEquals((Object) RenamedLevelForMap.HIGH,
                engine().readKey("HIGH", RenamedLevelForMap.class));
        assertEquals((Object) RenamedLevelForMap.HIGH,
                GsonSerdeEngine.of(new GsonBuilder().enableComplexMapKeySerialization().create())
                        .readKey("hi", RenamedLevelForMap.class));
        assertNull(engine().readKey("abc", int.class),
                "a key the adapter cannot read is no key of the dictionary");
    }

    @Test
    void aFactoryThatRefusesTheDictionaryLeavesTheSimpleMode() {
        // the mode probe writes a dictionary of one entry: a factory of the developer that refuses
        // it leaves the mode unobserved, and the engine names its keys by their text
        Gson gson = new GsonBuilder().registerTypeAdapterFactory(new TypeAdapterFactory() {
            @Override
            public <T> TypeAdapter<T> create(Gson ignored, TypeToken<T> type) {
                if (Map.class.isAssignableFrom(type.getRawType())) {
                    throw new IllegalStateException("no dictionary here");
                }
                return null;
            }
        }).create();

        RenamedDictionary source = new RenamedDictionary();
        source.entries.put(RenamedLevelForMap.HIGH, 2);

        // the factory still refuses the dictionary of the source, so the write fails, but the
        // engine was built and its keys were named by their text
        assertThrows(SerdeException.class, () -> writeFields(GsonSerdeEngine.of(gson), source));
    }

    @Test
    void aFieldFilledByItsPrimaryKeyAndItsAlternateKeyKeepsTheLastValueRead() {
        BothKeys first = engine().deserialize(bothKeys("a", "b"), BothKeys.class);
        BothKeys second = engine().deserialize(bothKeys("b", "a"), BothKeys.class);

        assertEquals("b", valueOf(first.payload));
        assertEquals("a", valueOf(second.payload));
    }

    @Test
    void theMemberGsonKeptDecidesTheFieldsTheConversionFollows() {
        // the first key fills only the name of the section, the last one its untyped extra: Gson
        // keeps the last value, so the conversion must follow the last member, or extra stays a
        // dictionary of Gson
        Config onlyName = JsonFormat.fancyInstance().createConfig();
        onlyName.set("name", "x");
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("first", onlyName);
        source.set("second", extra("b"));

        BothKeys read = engine().deserialize(source, BothKeys.class);

        assertEquals("b", valueOf(read.payload));
    }

    @Test
    void aKeyItsAdapterReadsAsNothingIsNotPairedByItsText() {
        // Gson reads "A" as the null key and "B" as A: the value of A comes from the member "B",
        // so pairing "A" by the text of the constant would follow the member without the extra
        GsonSerdeEngine engine = GsonSerdeEngine.of(new GsonBuilder()
                .registerTypeAdapter(ShiftedKey.class, new ShiftedKeyAdapter())
                .create());
        Config onlyName = JsonFormat.fancyInstance().createConfig();
        onlyName.set("name", "x");
        Config entries = JsonFormat.fancyInstance().createConfig();
        entries.set("A", onlyName);
        entries.set("B", extra("b"));
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("entries", entries);

        ShiftedDictionary read = engine.deserialize(source, ShiftedDictionary.class);

        assertEquals("b", valueOf(read.entries.get(ShiftedKey.A)));
    }

    private static Config bothKeys(String firstMember, String secondMember) {
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("first", extra(firstMember));
        source.set("second", extra(secondMember));
        return source;
    }

    private static Config extra(String member) {
        Config section = JsonFormat.fancyInstance().createConfig();
        Config extra = JsonFormat.fancyInstance().createConfig();
        extra.set(member, 1);
        section.set("extra", extra);
        return section;
    }

    private static Object valueOf(Filled filled) {
        assertInstanceOf(UnmodifiableConfig.class, filled.extra);
        return ((UnmodifiableConfig) filled.extra).entrySet().iterator().next().getKey();
    }

    private static GsonSerdeEngine engine() {
        return GsonSerdeEngine.of(new Gson());
    }

    private static Config writeFields(GsonSerdeEngine engine, Object source) {
        return engine.serializeFields(source, JsonFormat.fancyInstance()::createConfig);
    }

    @Test
    void aSerializedNameIsTheWrittenAndTheReadKey() {
        Config config = writeFields(engine(), new Renamed());

        assertEquals(List.of("display-name", "other"), keys(config));
        Renamed read = engine().deserialize(config, Renamed.class);
        assertEquals("visible", read.displayName);
    }

    @Test
    void aTypeAdapterIsUsedInBothDirections() {
        GsonSerdeEngine engine = GsonSerdeEngine.of(COLOR_GSON);

        Config written = writeFields(engine, new Palette());
        assertEquals(List.of("primary"), keys(written));
        assertEquals("#017FFF", written.get("primary"));

        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("primary", "#FF8000");
        Palette palette = engine.deserialize(source, Palette.class);
        assertEquals(new Color(255, 128, 0), palette.primary);
    }

    @Test
    void aTypeAdapterFactoryIsUsedInBothDirections() {
        GsonSerdeEngine engine = GsonSerdeEngine.of(NAMED_GSON);
        NamedOne source = new NamedOne();

        assertEquals("one", engine.serialize(source, JsonFormat.fancyInstance()::createConfig));
        Named read = engine.deserialize("one", Named.class);
        assertEquals("one", read.name());
    }

    @Test
    void aDictionaryWithNonTextualKeysIsWrittenWithTextKeys() {
        Map<Integer, String> source = new LinkedHashMap<>();
        source.put(1, "one");
        source.put(2, "two");
        Type type = new TypeToken<Map<Integer, String>>() {
        }.getType();

        Object written = engine().serialize(source, JsonFormat.fancyInstance()::createConfig);

        Config config = assertInstanceOf(Config.class, written);
        assertEquals(List.of("1", "2"), keys(config));
        assertEquals(source, engine().deserialize(config, type));
    }

    @Test
    void numbersKeepTheirJavaType() {
        Config config = writeFields(engine(), new Numbers());

        assertInstanceOf(Integer.class, config.get("intValue"));
        assertInstanceOf(Long.class, config.get("longValue"));
        assertInstanceOf(Short.class, config.get("shortValue"));
        assertInstanceOf(Byte.class, config.get("byteValue"));
        assertInstanceOf(Float.class, config.get("floatValue"));
        assertInstanceOf(Double.class, config.get("doubleValue"));
    }

    @Test
    void anUntypedTargetKeepsTheNumbersOfTheConfiguration() {
        Config config = Config.inMemory();
        config.set("integer", 42);
        config.set("long", 9007199254740993L);
        config.set("bigInteger", new BigInteger("123456789012345678901234567890"));
        config.set("double", 1.5d);
        Type type = new TypeToken<Map<String, Object>>() {
        }.getType();

        Map<String, Object> read = engine().deserialize(config, type);

        assertEquals(Integer.class, read.get("integer").getClass());
        assertEquals(Long.class, read.get("long").getClass());
        assertEquals(BigInteger.class, read.get("bigInteger").getClass());
        assertEquals(Double.class, read.get("double").getClass());
    }

    @Test
    void anIntegralDecimalIsAcceptedAndALossyOneRefused() {
        assertEquals(Integer.valueOf(3), engine().deserialize(3.0d, int.class));

        assertThrows(SerdeException.class, () -> engine().deserialize(3.5d, int.class));
    }

    @Test
    void theBigNumbersAreWrittenAsTextAndReadBack() {
        Numbers source = new Numbers();

        Config config = writeFields(engine(), source);

        assertInstanceOf(String.class, config.get("bigInteger"));
        assertInstanceOf(String.class, config.get("bigDecimal"));
        Numbers read = engine().deserialize(config, Numbers.class);
        assertEquals(source.bigInteger, read.bigInteger);
        assertEquals(0, source.bigDecimal.compareTo(read.bigDecimal));
    }

    @Test
    void aCharIsWrittenAsString() {
        Config config = writeFields(engine(), new Numbers());

        assertEquals("x", config.get("charValue"));
    }

    @Test
    void aNullFieldIsWrittenLikeTheDefaultEngine() {
        Nullable source = new Nullable();

        Config written = writeFields(engine(), source);
        Config reference = ObjectSerializer.standard()
                .serializeFields(source, JsonFormat.fancyInstance()::createConfig);

        assertEquals(keys(reference), keys(written));
        assertTrue(keys(written).contains("text"));
        assertNull(written.get("text"));
    }

    @Test
    void aNullTowardsAFormatThatRefusesItIsAnError() {
        Nullable source = new Nullable();

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().serializeFields(source, TomlFormat.instance()::createConfig));

        assertEquals(List.of("text"), error.getConfigPath());
    }

    @Test
    void theFieldsOfASubclassAreWrittenFirst() {
        Config config = writeFields(engine(), Derived.filled());

        assertEquals(List.of("derivedValue", "derivedName", "baseValue", "baseName"), keys(config));
    }

    @Test
    void theOutputOptionsOfGsonDoNotChangeTheConfiguration() {
        Gson pretty = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

        Config withOptions = writeFields(GsonSerdeEngine.of(pretty), Derived.filled());
        Config plain = writeFields(engine(), Derived.filled());

        ConfigAssertions.assertSameConfig(plain, withOptions);
    }

    @Test
    void theSuppliedInstanceIsNotModified() {
        Gson gson = new Gson();
        Nullable source = new Nullable();

        GsonSerdeEngine.of(gson).serializeFields(source, JsonFormat.fancyInstance()::createConfig);

        String text = gson.toJson(source);
        assertFalse(text.contains("\"text\""), text);
    }

    @Test
    void aScalarIsSerializedAsIs() {
        assertEquals("x", engine().serialize("x", JsonFormat.fancyInstance()::createConfig));
    }

    @Test
    void aListOfSectionsIsAListOfConfigurationsOfTheSupplier() {
        List<Point> points = List.of(new Point(1, 2));

        Object written = engine().serialize(points, () -> {
            Config config = JsonFormat.fancyInstance().createConfig();
            config.set("marker", true);
            return config;
        });

        List<?> list = assertInstanceOf(ArrayList.class, written);
        assertEquals(1, list.size());
        Config element = assertInstanceOf(Config.class, list.get(0));
        assertEquals(Boolean.TRUE, element.get("marker"));
        assertEquals(Integer.valueOf(1), element.get("x"));
    }

    @Test
    void aRecordIsBuiltInBothDirections() {
        Point point = new Point(3, -7);

        Config config = writeFields(engine(), point);

        assertEquals(List.of("x", "y"), keys(config));
        assertEquals(point, engine().deserializeToRecord(config, Point.class));
    }

    @Test
    void everyFormatWritesTheSameKeys() {
        for (Formats.Format format : Formats.all()) {
            Config config = engine().serializeFields(new Renamed(), format::createConfig);

            assertEquals(List.of("display-name", "other"), keys(config), format.name());
            Renamed read = engine().deserialize(config, Renamed.class);
            assertEquals("visible", read.displayName, format.name());
        }
    }

    @Test
    void anAdapterThatRefusesTheValueIsAnError() {
        GsonSerdeEngine engine = GsonSerdeEngine.of(COLOR_GSON);
        Config config = Config.inMemory();
        config.set("primary", 42);

        assertThrows(SerdeException.class, () -> engine.deserialize(config, Palette.class));
    }

    /** A field that keeps a raw tree, holding the lazily parsed numbers of {@code JsonParser}. */
    static class WithElement {
        JsonElement extra = null;
    }

    /** A field of arbitrary type, read as a configuration value by the default engine. */
    static class Untyped {
        Object anything = null;
    }

    /** An array of values of arbitrary type. */
    static class ArrayUntyped {
        Object[] anything = null;
    }

    /** A value of arbitrary type, in a private field: it is replaced through reflection. */
    static class PrivateUntyped {
        private Object anything = null;

        Object hidden() {
            return anything;
        }
    }

    /** A dictionary of values of arbitrary type, declared with a wildcard. */
    static class WildcardDictionary {
        Map<String, ?> values = null;
    }

    /** A list of values of arbitrary type, declared with a wildcard. */
    static class WildcardList {
        List<?> values = null;
    }

    /** A dictionary declared without type argument. */
    @SuppressWarnings("rawtypes")
    static class RawDictionary {
        Map values = null;
    }

    /** A collection declared without type argument. */
    @SuppressWarnings("rawtypes")
    static class RawCollection {
        Collection values = null;
    }

    /** An adapter of the developer that reads an untyped value as a dictionary of java.util. */
    static class UntypedMapAdapter extends TypeAdapter<Object> {

        @Override
        public void write(JsonWriter out, Object value) throws IOException {
            out.beginObject();
            out.endObject();
        }

        @Override
        public Object read(JsonReader in) throws IOException {
            Map<String, Object> map = new LinkedHashMap<>();
            in.beginObject();
            while (in.hasNext()) {
                map.put(in.nextName(), in.nextInt());
            }
            in.endObject();
            return map;
        }
    }

    /** A class read by an adapter of its own, which fills an untyped field with a dictionary. */
    static class OpaqueAdapter extends TypeAdapter<Opaque> {

        @Override
        public void write(JsonWriter out, Opaque value) throws IOException {
            out.beginObject();
            out.endObject();
        }

        @Override
        public Opaque read(JsonReader in) throws IOException {
            in.skipValue();
            Opaque opaque = new Opaque();
            opaque.data = new LinkedHashMap<>(Map.of("a", 1));
            return opaque;
        }
    }

    /** A class whose adapter decides what its fields hold. */
    @JsonAdapter(OpaqueAdapter.class)
    static class Opaque {
        Object data = null;
    }

    /** A class whose untyped field keeps the dictionary of its constructor. */
    static class WithDefaultMap {
        Object anything = new LinkedHashMap<>(Map.of("a", 1));
    }

    /**
     * A factory of the developer that hands the work to the adapter of Gson: Gson reads the fields
     * of the class, so its values are the ones of Gson.
     */
    static class WrappingFactory implements TypeAdapterFactory {

        @Override
        public <T> TypeAdapter<T> create(Gson gson, TypeToken<T> type) {
            if (type.getRawType() != Wrapped.class) {
                return null;
            }
            TypeAdapter<T> delegate = gson.getDelegateAdapter(this, type);
            return new TypeAdapter<T>() {
                @Override
                public void write(JsonWriter out, T value) throws IOException {
                    delegate.write(out, value);
                }

                @Override
                public T read(JsonReader in) throws IOException {
                    return delegate.read(in);
                }
            };
        }
    }

    /** A class whose factory leaves the fields to Gson. */
    @JsonAdapter(WrappingFactory.class)
    static class Wrapped {
        Object data = null;
        List<Object> list = null;
    }

    /** A factory of the developer that adapts nothing: it answers null for every type. */
    static final class NullFactory implements TypeAdapterFactory {

        @Override
        public <T> TypeAdapter<T> create(Gson gson, TypeToken<T> type) {
            return null;
        }
    }

    /** A class whose untyped field carries a factory that does not adapt it either. */
    static class FactoryFieldHolder {
        @JsonAdapter(NullFactory.class)
        Object any = null;
    }

    /** A dictionary of the developer, shared through a static field. */
    static final Map<String, Object> SHARED = new LinkedHashMap<>();

    /** A class whose untyped dictionary is the one of the developer. */
    static class SharedDictionary {
        Map<String, Object> options = SHARED;
    }

    /** A class that names itself: a value of it can be nested as deep as the file says. */
    static class Chain {
        Chain next = null;
    }

    /** A destination whose constructor builds a deep chain of typed nodes. */
    static class DeepChain {
        Chain chain = chainOf(600);
        String name = "n";

        private static Chain chainOf(int length) {
            Chain head = new Chain();
            Chain current = head;
            for (int index = 0; index < length; index++) {
                current.next = new Chain();
                current = current.next;
            }
            return head;
        }
    }

    /** The same, behind a transient field. */
    static class TransientDeepChain {
        String name = "n";

        transient Chain chain = DeepChain.chainOf(600);
    }

    /** A chain of typed nodes, as a constructor of a fixture builds it. */
    private static Chain chainOf(int length) {
        Chain head = new Chain();
        Chain current = head;
        for (int index = 0; index < length; index++) {
            current.next = new Chain();
            current = current.next;
        }
        return head;
    }

    /** An inner object of a section whose constructor builds a deep graph of typed values. */
    static class ChainInner {
        String name = "n";

        transient Chain chain = chainOf(600);
    }

    /** The outer object of that section. */
    static class ChainOuter {
        ChainInner inner = new ChainInner();
    }

    /** A dictionary of the developer, held by a default of an inner object. */
    static final Map<String, Object> NESTED_DEFAULTS = new LinkedHashMap<>();

    static {
        NESTED_DEFAULTS.put("m", new LinkedHashMap<>(Map.of("k", 1)));
    }

    /** An inner object whose constructor sets a dictionary of the developer. */
    static class DefaultsInner {
        String name = "n";

        Map<String, Object> opts = NESTED_DEFAULTS;
    }

    /** The outer object of that section. */
    static class DefaultsOuter {
        DefaultsInner inner = new DefaultsInner();
    }

    /** A record the probe cannot build: its constructor refuses the default of its component. */
    record CountedPort(int port) {
        static final AtomicInteger CONSTRUCTIONS = new AtomicInteger();

        CountedPort {
            CONSTRUCTIONS.incrementAndGet();
            if (port <= 0) {
                throw new IllegalArgumentException("a port is positive");
            }
        }
    }

    /** An enum whose constants are written under other names. */
    enum Level {
        LOW,
        @SerializedName("hi") HIGH
    }

    /** An enum whose text of a constant is not its name: Gson still writes the name. */
    enum Shout {
        LOW;

        @Override
        public String toString() {
            return "low!";
        }
    }

    /** A value of a dictionary, whose constructor builds a deep graph of typed values. */
    static class KeyedChain {
        String name = "n";

        transient Chain chain = chainOf(600);
    }

    /** A value of a dictionary, whose constructor sets a dictionary of the developer. */
    static class KeyedDefaults {
        String name = "n";

        Map<String, Object> opts = NESTED_DEFAULTS;
    }

    /** A dictionary keyed by an enum whose constants have names of their own. */
    static class LevelChainMap {
        Map<Level, KeyedChain> by = null;
    }

    /** The same, with a value whose constructor sets a dictionary of the developer. */
    static class LevelDefaultsMap {
        Map<Level, KeyedDefaults> by = null;
    }

    /** A dictionary keyed by an enum that overrides the text of its constants. */
    static class ShoutChainMap {
        Map<Shout, KeyedChain> by = null;
    }

    /** A dictionary keyed by a number, written with another text by the configuration. */
    static class DoubleChainMap {
        Map<Double, KeyedChain> by = null;
    }

    /** An enum whose constant is written under another name. */
    enum RenamedConstant {
        @SerializedName("low") LOW,
        HIGH
    }

    /** A holder of a constant of that enum, set by the configuration under its written name. */
    static class ConstantHolder {
        RenamedConstant level = null;
    }

    /** A record whose containers hold untyped values. */
    record Bag(String name, List<Object> items, Map<String, Object> extras) {
    }

    /** A holder of the integral types of every width. */
    static class Widths {
        byte small = 1;
        short medium = 2;
        int whole = 3;
        long wide = 4L;
        Integer nullable = Integer.valueOf(5);
    }

    /** A holder of a character and of a null value of the configuration. */
    static class Letter {
        char letter = 'a';
        String text = "text";
    }

    /** A destination whose fields hold the containers of the developer. */
    static class DeveloperContainers {
        Object map = new LinkedHashMap<>(Map.of("k", 1));
        Object list = new ArrayList<>(List.of(1));
        Object array = new int[] {1};
        Object scalar = "s";
    }

    /** A holder of records, in a field and in a list. */
    static class BagHolder {
        Bag bag = null;

        List<Bag> bags = null;
    }

    /** A class whose key moved between two fields across versions. */
    static class Versioned {
        @Since(2.0)
        @SerializedName("data")
        Object newData = new LinkedHashMap<>(Map.of("mine", 1));

        @Until(2.0)
        @SerializedName("data")
        Object oldData = null;
    }

    /** A class whose key is shared by a transient field and by a field a strategy excludes. */
    static class Swapped {
        transient Object data = null;

        @SerializedName("data")
        Object payload = new LinkedHashMap<>(Map.of("mine", 1));
    }

    /** A section whose own field shares the name of the excluded field of its holder. */
    static class Nested {
        Object payload;
    }

    static class SwappedWithNested {
        transient Object data = null;

        @SerializedName("data")
        Object payload = new LinkedHashMap<>(Map.of("mine", 1));

        Nested nested;
    }

    /** A configuration with one member. */
    private static Config member(String key, Object value) {
        Config config = Config.inMemory();
        config.set(key, value);
        return config;
    }

    /** An untyped value written by an adapter of the developer. */
    static class AdaptedMapHolder {
        @JsonAdapter(UntypedMapAdapter.class)
        Object anything = null;
    }

    /** A generic holder: the type of the value is the type parameter of the class. */
    static class Box<T> {
        T anything = null;
    }

    /** A value of a type that the declaration of the subclass gives to the parameter. */
    static class InnerValue {
        Object extra = null;
    }

    /** A subclass of a generic holder: the type argument comes from the superclass. */
    static class InnerBox extends Box<InnerValue> {
    }

    /** An array of a generic type. */
    static class GenericArrayHolder {
        List<?>[] values = null;
    }

    static class SpecialNumber {
        double value = 0d;
    }

    static class FloatNumber {
        float value = 0f;
    }

    @Test
    void theNumbersOfAJsonElementFieldKeepTheirType() {
        WithElement source = new WithElement();
        // 0.1 and 3.14 have no exact binary value: a comparison of the double with the exact
        // binary value would keep them decimals, which the formats store as text
        source.extra = JsonParser.parseString(
                "{\"a\":5,\"b\":1.5,\"ratio\":0.1,\"half\":0.5,\"pi\":3.14}");

        Config config = writeFields(engine(), source);

        assertInstanceOf(Integer.class, config.get("extra.a"));
        assertInstanceOf(Double.class, config.get("extra.b"));
        assertInstanceOf(Double.class, config.get("extra.ratio"));
        assertInstanceOf(Double.class, config.get("extra.half"));
        assertInstanceOf(Double.class, config.get("extra.pi"));

        WithElement read = engine().deserialize(config, WithElement.class);
        assertTrue(read.extra.getAsJsonObject().get("a").getAsJsonPrimitive().isNumber());
        assertEquals(5, read.extra.getAsJsonObject().get("a").getAsInt());
        assertEquals(1.5d, read.extra.getAsJsonObject().get("b").getAsDouble());
        assertEquals(0.1d, read.extra.getAsJsonObject().get("ratio").getAsDouble());
        assertEquals(0.5d, read.extra.getAsJsonObject().get("half").getAsDouble());
        assertEquals(3.14d, read.extra.getAsJsonObject().get("pi").getAsDouble());
    }

    @Test
    void anUntypedListOfSectionsIsAListOfConfigurations() {
        Config source = Config.inMemory();
        Config section = source.createSubConfig();
        section.set("a", 5);
        List<Object> values = new ArrayList<>();
        values.add(section);
        source.set("anything", values);

        Untyped read = engine().deserialize(source, Untyped.class);

        List<?> list = assertInstanceOf(List.class, read.anything);
        assertInstanceOf(UnmodifiableConfig.class, list.get(0));
    }

    @Test
    void anUntypedValueOfAPrivateFieldIsAConfigurationToo() {
        Config source = Config.inMemory();
        Config section = source.createSubConfig();
        section.set("a", 5);
        source.set("anything", section);

        PrivateUntyped read = engine().deserialize(source, PrivateUntyped.class);

        assertInstanceOf(UnmodifiableConfig.class, read.hidden());
    }

    @Test
    void aNullValueIsWrittenAsNull() {
        assertNull(engine().serialize(null, JsonFormat.fancyInstance()::createConfig));
    }

    @Test
    void anUntypedArrayIsConvertedToo() {
        Config source = Config.inMemory();
        Config section = source.createSubConfig();
        section.set("a", 5);
        source.set("anything", List.of(section));

        ArrayUntyped read = engine().deserialize(source, ArrayUntyped.class);

        assertInstanceOf(UnmodifiableConfig.class, read.anything[0]);
    }

    @Test
    void anUntypedSectionIsAConfigurationAndNotAnEngineClass() {
        Config source = Config.inMemory();
        Config section = source.createSubConfig();
        section.set("a", 5);
        source.set("anything", section);

        Untyped read = engine().deserialize(source, Untyped.class);

        UnmodifiableConfig value = assertInstanceOf(UnmodifiableConfig.class, read.anything);
        assertEquals(5, value.getInt("a"));
    }

    @Test
    void anUntypedValueOfADictionaryIsAConfigurationToo() {
        Config source = Config.inMemory();
        Config section = source.createSubConfig();
        section.set("a", 5);
        Config dictionary = source.createSubConfig();
        dictionary.set("nested", section);
        Type type = new TypeToken<Map<String, Object>>() {
        }.getType();

        Map<String, Object> read = engine().deserialize(dictionary, type);

        assertInstanceOf(UnmodifiableConfig.class, read.get("nested"));
    }

    @Test
    void aWildcardDictionaryHoldsConfigurations() {
        Config source = Config.inMemory();
        Config section = source.createSubConfig();
        section.set("a", 5);
        Config dictionary = source.createSubConfig();
        dictionary.set("nested", section);
        source.set("values", dictionary);

        WildcardDictionary read = engine().deserialize(source, WildcardDictionary.class);

        assertInstanceOf(UnmodifiableConfig.class, read.values.get("nested"));
    }

    @Test
    void aWildcardListHoldsConfigurations() {
        Config source = Config.inMemory();
        Config section = source.createSubConfig();
        section.set("a", 5);
        source.set("values", List.of(section));

        WildcardList read = engine().deserialize(source, WildcardList.class);

        assertInstanceOf(UnmodifiableConfig.class, read.values.get(0));
    }

    @Test
    @SuppressWarnings({ "unchecked", "rawtypes" })
    void aRawDictionaryHoldsConfigurations() {
        Config source = Config.inMemory();
        Config section = source.createSubConfig();
        section.set("a", 5);
        Config dictionary = source.createSubConfig();
        dictionary.set("nested", section);
        source.set("values", dictionary);

        RawDictionary read = engine().deserialize(source, RawDictionary.class);
        Map<String, Object> values = read.values;

        assertInstanceOf(UnmodifiableConfig.class, values.get("nested"));
    }

    @Test
    @SuppressWarnings({ "unchecked", "rawtypes" })
    void aRawCollectionHoldsConfigurations() {
        Config source = Config.inMemory();
        Config section = source.createSubConfig();
        section.set("a", 5);
        source.set("values", List.of(section));

        RawCollection read = engine().deserialize(source, RawCollection.class);
        Collection<Object> values = read.values;

        assertInstanceOf(UnmodifiableConfig.class, values.iterator().next());
    }

    @Test
    void aTypeVariableIsResolvedAgainstTheDeclaration() {
        Config source = Config.inMemory();
        Config section = source.createSubConfig();
        section.set("a", 5);
        source.set("anything", section);
        Type type = new TypeToken<Box<Object>>() {
        }.getType();

        Box<?> read = engine().deserialize(source, type);

        assertInstanceOf(UnmodifiableConfig.class, read.anything);
    }

    @Test
    void aTypeArgumentOfASuperclassIsResolved() {
        Config source = Config.inMemory();
        Config section = source.createSubConfig();
        section.set("a", 5);
        Config holder = source.createSubConfig();
        holder.set("extra", section);
        source.set("anything", holder);

        InnerBox read = engine().deserialize(source, InnerBox.class);

        InnerValue value = assertInstanceOf(InnerValue.class, read.anything);
        assertInstanceOf(UnmodifiableConfig.class, value.extra);
    }

    @Test
    void aGenericArrayIsConvertedToo() {
        Config source = Config.inMemory();
        Config section = source.createSubConfig();
        section.set("a", 5);
        source.set("values", List.of(List.of(section)));

        GenericArrayHolder read = engine().deserialize(source, GenericArrayHolder.class);

        assertInstanceOf(UnmodifiableConfig.class, read.values[0].get(0));
    }

    @Test
    void aDictionaryOfADeveloperAdapterIsLeftAsItIs() {
        Config source = Config.inMemory();
        Config dictionary = source.createSubConfig();
        dictionary.set("a", 5);
        source.set("anything", dictionary);

        AdaptedMapHolder read = engine().deserialize(source, AdaptedMapHolder.class);

        Map<?, ?> value = assertInstanceOf(Map.class, read.anything);
        assertEquals(5, value.get("a"));
    }

    @Test
    void anUntypedValueOfAClassWithAnAdapterIsLeftAsItIs() {
        Config source = Config.inMemory();
        source.set("anything", 1);

        Opaque read = engine().deserialize(source, Opaque.class);

        Map<?, ?> value = assertInstanceOf(Map.class, read.data);
        assertEquals(1, value.get("a"));
    }

    @Test
    void aReadNeverWritesIntoTheCollectionsOfADeveloperDictionary() {
        SHARED.clear();
        SHARED.put("tags", new TreeSet<>(Set.of("a")));
        Object tags = SHARED.get("tags");

        engine().deserialize(configWithSection("name", 1), SharedDictionary.class);

        assertSame(tags, SHARED.get("tags"), "the read wrote into a shared dictionary");
    }

    @Test
    void aReadNeverWritesIntoTheDictionariesOfADeveloperDictionary() {
        SHARED.clear();
        SHARED.put("dictionary", new LinkedHashMap<>(Map.of("k", 1)));
        Object dictionary = SHARED.get("dictionary");

        engine().deserialize(configWithSection("name", 1), SharedDictionary.class);

        assertSame(dictionary, SHARED.get("dictionary"),
                "the read wrote into a shared dictionary");
    }

    @Test
    void aDeepChainOfTypedValuesThatTheReadDoesNotCarryIsNotAnError() {
        Config source = Config.inMemory();
        source.set("name", "x");

        DeepChain read = engine().deserialize(source, DeepChain.class);

        assertEquals("x", read.name);
        assertNotNull(read.chain);
    }

    @Test
    void aDeepChainBehindATransientFieldIsNotAnError() {
        Config source = Config.inMemory();
        source.set("name", "x");

        TransientDeepChain read = engine().deserialize(source, TransientDeepChain.class);

        assertEquals("x", read.name);
        assertNotNull(read.chain);
    }

    @Test
    void theGraphOfANestedSectionIsNotWalked() {
        Config source = Config.inMemory();
        Config inner = source.createSubConfig();
        inner.set("name", "x");
        source.set("inner", inner);

        ChainOuter read = engine().deserialize(source, ChainOuter.class);

        assertEquals("x", read.inner.name);
    }

    @Test
    void theGraphOfANestedSectionIsNotWalkedByAReadIntoAnExistingObject() {
        Config source = Config.inMemory();
        Config inner = source.createSubConfig();
        inner.set("name", "x");
        source.set("inner", inner);
        ChainOuter destination = new ChainOuter();

        engine().deserializeFields(source, destination);

        assertEquals("x", destination.inner.name);
    }

    @Test
    void theDefaultsOfANestedSectionAreLeftAsTheyAre() {
        Config source = Config.inMemory();
        Config inner = source.createSubConfig();
        inner.set("name", "x");
        source.set("inner", inner);

        DefaultsOuter read = engine().deserialize(source, DefaultsOuter.class);

        assertEquals("x", read.inner.name);
        assertInstanceOf(LinkedHashMap.class, NESTED_DEFAULTS.get("m"),
                "the read converted the dictionary of a default of a nested object");
    }

    @Test
    void aTypeTheDescriberRefusesIsNotProbedOnEveryRead() {
        GsonSerdeEngine engine = engine();
        Config source = Config.inMemory();
        source.set("port", 25565);
        CountedPort.CONSTRUCTIONS.set(0);

        assertEquals(25565, engine.deserializeToRecord(source, CountedPort.class).port());
        int first = CountedPort.CONSTRUCTIONS.get();
        assertEquals(25565, engine.deserializeToRecord(source, CountedPort.class).port());
        int second = CountedPort.CONSTRUCTIONS.get();

        assertEquals(1, second - first,
                "the second read probed the type again: " + first + " then " + second);
    }

    @Test
    void aDictionaryKeyedByAnEnumDoesNotWalkTheGraphOfItsValues() {
        Config source = member("by", member("hi", member("name", "x")));

        LevelChainMap read = engine().deserialize(source, LevelChainMap.class);

        assertEquals("x", read.by.get(Level.HIGH).name);
    }

    @Test
    void aDictionaryKeyedByAnEnumLeavesTheDefaultsOfItsValues() {
        Config source = member("by", member("hi", member("name", "x")));

        LevelDefaultsMap read = engine().deserialize(source, LevelDefaultsMap.class);

        assertEquals("x", read.by.get(Level.HIGH).name);
        assertInstanceOf(LinkedHashMap.class, NESTED_DEFAULTS.get("m"),
                "the read converted the dictionary of a default of a value of a dictionary");
    }

    @Test
    void aDictionaryKeyedByAnEnumThatOverridesToStringFindsItsValues() {
        Config source = member("by", member("LOW", member("name", "x")));

        ShoutChainMap read = engine().deserialize(source, ShoutChainMap.class);

        assertEquals("x", read.by.get(Shout.LOW).name);
    }

    @Test
    void aDictionaryKeyedByANumberFindsItsValues() {
        Config source = member("by", member("1", member("name", "x")));

        DoubleChainMap read = engine().deserialize(source, DoubleChainMap.class);

        assertEquals("x", read.by.get(Double.valueOf(1d)).name);
    }

    @Test
    void theIntegralTypesOfEveryWidthRoundTrip() {
        Config source = Config.inMemory();
        source.set("small", 1);
        source.set("medium", 2);
        source.set("whole", 3);
        source.set("wide", 4);
        source.set("nullable", null);
        GsonSerdeEngine engine = engine();

        Widths read = engine.deserialize(source, Widths.class);
        Config written = writeFields(engine, read);

        assertEquals(1, read.small);
        assertEquals(2, read.medium);
        assertEquals(3, read.whole);
        assertEquals(4L, read.wide);
        assertNull(read.nullable);
        assertEquals(1, ((Number) written.get("small")).intValue());
        assertEquals(2, ((Number) written.get("medium")).intValue());
        assertEquals(3, ((Number) written.get("whole")).intValue());
        assertEquals(4L, ((Number) written.get("wide")).longValue());
        assertNull(written.get("nullable"));
    }

    @Test
    void aConfigurationHeldByAnObjectIsWrittenAsASection() {
        Config nested = JsonFormat.fancyInstance().createConfig();
        nested.set("a", 1);
        WithConfigurations holder = new WithConfigurations();
        holder.any = nested;
        holder.map.put("k", nested);
        holder.list.add(nested);
        holder.section.set("b", 2);

        Config written = JsonFormat.fancyInstance().createConfig();
        engine().serializeFields(holder, written);

        assertEquals(1, written.getInt("any.a"),
                "a configuration is written as the section it is, not as its fields");
        assertEquals(1, written.getInt("map.k.a"));
        List<?> writtenList = written.get("list");
        assertEquals(1, assertInstanceOf(UnmodifiableConfig.class, writtenList.get(0)).getInt("a"));
        assertEquals(2, written.getInt("section.b"));
    }

    @Test
    void aConfigurationFieldIsReadFromTheSectionOfTheFile() {
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("any.a", 1);
        source.set("section.b", 2);

        WithConfigurations read = engine().deserialize(source, WithConfigurations.class);

        UnmodifiableConfig any = assertInstanceOf(UnmodifiableConfig.class, read.any);
        assertEquals(1, any.getInt("a"));
        assertEquals(2, read.section.getInt("b"),
                "a field declared as a configuration holds the section of the file");
    }

    @Test
    void aConfigurationReadFromAFileIsWrittenBackAsTheSectionItCameFrom() {
        Config element = JsonFormat.fancyInstance().createConfig();
        element.set("d", 4);
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("any.a", 1);
        source.set("map.k.b", 2);
        source.set("list", List.of(element));
        source.set("section.c", 3);

        WithConfigurations read = engine().deserialize(source, WithConfigurations.class);
        Config written = JsonFormat.fancyInstance().createConfig();
        engine().serializeFields(read, written);

        assertEquals(1, written.getInt("any.a"),
                "the section of an untyped value is written back as a section");
        assertEquals(2, written.getInt("map.k.b"));
        List<?> writtenList = written.get("list");
        assertEquals(4, assertInstanceOf(UnmodifiableConfig.class, writtenList.get(0)).getInt("d"));
        assertEquals(3, written.getInt("section.c"));
    }

    @Test
    void aValueAnAdapterBuildsIsLeftAsItIs() {
        SharedRegistry registry = new SharedRegistry();
        ChainNode head = new ChainNode();
        ChainNode current = head;
        for (int i = 0; i < 600; i++) {
            current.next = new ChainNode();
            current = current.next;
        }
        registry.head = head;
        Map<String, Object> settings = new LinkedHashMap<>();
        settings.put("k", "v");
        registry.settings = settings;
        Gson gson = new GsonBuilder()
                .registerTypeAdapter(AdaptedHandle.class,
                        (JsonDeserializer<AdaptedHandle>) (json, type, context) ->
                                new AdaptedHandle(json.getAsJsonObject().get("name").getAsString(),
                                        registry))
                .registerTypeAdapter(AdaptedHandle.class,
                        (JsonSerializer<AdaptedHandle>) (source, type, context) -> {
                            JsonObject object = new JsonObject();
                            object.addProperty("name", source.name);
                            return object;
                        })
                .create();
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("handle.name", "spawn");

        WithAdaptedHandle read = GsonSerdeEngine.of(gson).deserialize(source,
                WithAdaptedHandle.class);

        assertEquals("spawn", read.handle.name);
        assertSame(settings, registry.settings,
                "the value the adapter built is not walked, so what it points at is left alone");
    }

    @Test
    void aNumberOfTheDeveloperThatIsNotADecimalIsAnErrorAtItsPath() {
        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().serialize(new WithRatio(), Config::inMemory));

        assertEquals(List.of("ratio"), error.getConfigPath());
        assertTrue(error.getMessage().contains("1/2"), error.getMessage());
    }

    @Test
    void aNumberTooWideForItsFieldIsAnError() {
        Config source = Config.inMemory();
        source.set("small", 1000);

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().deserialize(source, Widths.class));

        assertEquals(List.of("small"), error.getConfigPath());
        assertInstanceOf(JsonSyntaxException.class, error.getCause());
    }

    @Test
    void aQuotedIntegralValueTakesTheSameRangeCheckAsANumericOne() {
        Config source = Config.inMemory();
        source.set("small", "255");
        source.set("medium", "40000");

        SerdeException tooWideForAByte = assertThrows(SerdeException.class,
                () -> engine().deserialize(source, Widths.class));

        assertInstanceOf(JsonSyntaxException.class, tooWideForAByte.getCause());
        source.set("small", "12");
        SerdeException tooWideForAShort = assertThrows(SerdeException.class,
                () -> engine().deserialize(source, Widths.class));
        assertInstanceOf(JsonSyntaxException.class, tooWideForAShort.getCause());
    }

    @Test
    void aQuotedIntegralValueThatFitsIsRead() {
        Config source = Config.inMemory();
        source.set("small", "-128");
        source.set("medium", "32767");
        source.set("whole", "7");
        source.set("wide", "8");
        source.set("nullable", "9");

        Widths read = engine().deserialize(source, Widths.class);

        assertEquals((byte) -128, read.small);
        assertEquals((short) 32767, read.medium);
        assertEquals(7, read.whole);
        assertEquals(8L, read.wide);
        assertEquals(Integer.valueOf(9), read.nullable);
    }

    @Test
    void aControlCharacterOfAQuotedValueGivesTheErrorOfTheAdapterNotAParseError() {
        Config source = Config.inMemory();
        source.set("small", "1\n2");

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().deserialize(source, Widths.class));

        assertEquals(List.of("small"), error.getConfigPath());
        assertInstanceOf(JsonSyntaxException.class, error.getCause());
    }

    @Test
    void aCharacterOfTheConfigurationIsWrittenAsItsText() {
        Config source = Config.inMemory();
        source.set("letter", 'b');
        source.set("text", null);

        Letter read = engine().deserialize(source, Letter.class);

        assertEquals('b', read.letter);
        assertNull(read.text);
    }

    @Test
    void theContainersOfTheFieldsAReadFillsAreWalked() {
        Config source = Config.inMemory();
        source.set("map", member("k", 2));
        source.set("list", List.of(2));
        source.set("array", List.of(2));
        source.set("scalar", "t");
        DeveloperContainers destination = new DeveloperContainers();

        engine().deserializeFields(source, destination);

        UnmodifiableConfig map = assertInstanceOf(UnmodifiableConfig.class, destination.map);
        assertEquals(Integer.valueOf(2), map.get("k"));
        assertEquals(Integer.valueOf(2), ((List<?>) destination.list).get(0));
        assertEquals(Integer.valueOf(2), ((List<?>) destination.array).get(0));
        assertEquals("t", destination.scalar);
    }

    @Test
    void theDecisionsHookReplacesAMemberAndOmitsAnother() {
        JsonTreeConverter.Decisions decisions = new JsonTreeConverter.Decisions() {
            @Override
            public Object replacementFor(List<Object> path) {
                return path.size() == 1 && path.get(0).equals("b")
                        ? "replaced" : JsonTreeConverter.Decisions.NO_DECISION;
            }

            @Override
            public boolean omits(List<Object> path) {
                return path.size() == 1 && path.get(0).equals("c");
            }
        };
        JsonTreeConverter converter = new JsonTreeConverter(decisions,
                constant -> new JsonPrimitive(constant.name()));
        JsonObject tree = new JsonObject();
        tree.addProperty("a", 1);
        tree.addProperty("b", 2);
        tree.addProperty("c", 3);
        Config source = Config.inMemory();
        source.set("a", 1);
        source.set("b", 2);
        source.set("c", 3);

        Config written = (Config) converter.toConfigValue(tree,
                JsonFormat.fancyInstance()::createConfig, new ArrayList<>());
        JsonElement copied = converter.toTree(source, new ArrayList<>());

        assertEquals("replaced", written.get("b"));
        assertEquals(Integer.valueOf(3), written.get("c"));
        assertFalse(copied.getAsJsonObject().has("c"));
        assertEquals(2, copied.getAsJsonObject().get("b").getAsInt());
    }

    @Test
    void aRecordHoldsConfigurationsInItsContainers() {
        Config source = member("name", "r");
        source.set("items", List.of(member("a", 1)));
        source.set("extras", member("e", member("b", 2)));

        Bag read = engine().deserializeToRecord(source, Bag.class);

        assertInstanceOf(UnmodifiableConfig.class, read.items().get(0),
                "the list of the record holds a dictionary of Gson");
        assertInstanceOf(UnmodifiableConfig.class, read.extras().get("e"),
                "the dictionary of the record holds a dictionary of Gson");
    }

    @Test
    void aRecordInsideAContainerHoldsConfigurationsToo() {
        Config bag = member("name", "r");
        bag.set("items", List.of(member("a", 1)));
        bag.set("extras", member("e", member("b", 2)));
        Config source = member("bag", bag);
        source.set("bags", List.of(bag));

        BagHolder read = engine().deserialize(source, BagHolder.class);

        assertInstanceOf(UnmodifiableConfig.class, read.bag.items().get(0),
                "the record of a field holds a dictionary of Gson");
        assertInstanceOf(UnmodifiableConfig.class, read.bags.get(0).extras().get("e"),
                "the record of a list holds a dictionary of Gson");
    }

    @Test
    void theVersionDecidesWhichFieldOfASharedKeyIsRead() {
        GsonSerdeEngine engine = GsonSerdeEngine.of(new GsonBuilder().setVersion(1.0).create());
        Config source = member("data", member("x", 1));

        Versioned read = engine.deserialize(source, Versioned.class);

        assertInstanceOf(UnmodifiableConfig.class, read.oldData);
        assertInstanceOf(LinkedHashMap.class, read.newData,
                "the read converted the default of a field it does not read");
    }

    @Test
    void theStrategyDecidesWhichFieldOfASharedKeyIsRead() {
        ExclusionStrategy noPayload = new ExclusionStrategy() {
            @Override
            public boolean shouldSkipField(FieldAttributes attributes) {
                return attributes.getName().equals("payload");
            }

            @Override
            public boolean shouldSkipClass(Class<?> type) {
                return false;
            }
        };
        GsonSerdeEngine engine = GsonSerdeEngine.of(new GsonBuilder()
                .excludeFieldsWithModifiers(Modifier.STATIC)
                .setExclusionStrategies(noPayload)
                .create());
        Config source = member("data", member("x", 1));

        Swapped read = engine.deserialize(source, Swapped.class);

        assertInstanceOf(UnmodifiableConfig.class, read.data,
                "the field Gson binds kept the dictionary of Gson");
        assertInstanceOf(LinkedHashMap.class, read.payload,
                "the read converted the default of a field it does not read");
    }

    @Test
    void aFieldOfANestedTypeDoesNotMakeTheExcludedFieldOfItsHolderBound() {
        ExclusionStrategy noOwnPayload = new ExclusionStrategy() {
            @Override
            public boolean shouldSkipField(FieldAttributes attributes) {
                return attributes.getName().equals("payload")
                        && attributes.getDeclaringClass() != Nested.class;
            }

            @Override
            public boolean shouldSkipClass(Class<?> type) {
                return false;
            }
        };
        GsonSerdeEngine engine = GsonSerdeEngine.of(new GsonBuilder()
                .excludeFieldsWithModifiers(Modifier.STATIC)
                .setExclusionStrategies(noOwnPayload)
                .create());
        Config source = member("data", member("x", 1));

        SwappedWithNested read = engine.deserialize(source, SwappedWithNested.class);

        assertInstanceOf(UnmodifiableConfig.class, read.data,
                "the field Gson binds kept the dictionary of Gson");
        assertInstanceOf(LinkedHashMap.class, read.payload,
                "the field of a nested type made the excluded field of its holder bound");
    }

    @Test
    void anEnumValueOfTheConfigurationIsReadUnderItsWrittenName() {
        Config source = Config.inMemory();
        source.set("level", RenamedConstant.LOW);

        ConstantHolder read = engine().deserialize(source, ConstantHolder.class);

        assertEquals(RenamedConstant.LOW, read.level);
    }

    @Test
    void aValueNestedTooDeepIsAnError() {
        Config source = configWithSection("value", 1);
        for (int index = 0; index < 600; index++) {
            Config parent = Config.inMemory();
            parent.set("next", source);
            source = parent;
        }
        Config root = Config.inMemory();
        root.set("next", source);

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().deserialize(root, Chain.class));

        assertTrue(error.getMessage().contains("deep"), error.getMessage());
    }

    /** A configuration with one section under one key: what a read of a single key replaces. */
    private static Config configWithSection(String key, int value) {
        Config source = Config.inMemory();
        Config section = source.createSubConfig();
        section.set("key", value);
        source.set(key, section);
        return source;
    }

    @Test
    void anUntypedValueOfAFieldWhoseFactoryLeavesItToGsonIsAConfiguration() {
        Config source = Config.inMemory();
        Config section = source.createSubConfig();
        section.set("a", 1);
        source.set("any", section);

        FactoryFieldHolder read = engine().deserialize(source, FactoryFieldHolder.class);

        assertInstanceOf(UnmodifiableConfig.class, read.any);
    }

    @Test
    void anUntypedValueOfAClassWhoseFactoryLeavesTheFieldsToGsonIsAConfiguration() {
        Config source = Config.inMemory();
        Config section = source.createSubConfig();
        section.set("a", 1);
        source.set("data", section);
        Config element = source.createSubConfig();
        element.set("b", 2);
        List<Object> list = new ArrayList<>();
        list.add(element);
        source.set("list", list);

        Wrapped read = engine().deserialize(source, Wrapped.class);

        assertInstanceOf(UnmodifiableConfig.class, read.data);
        assertInstanceOf(UnmodifiableConfig.class, read.list.get(0));
    }

    @Test
    void theDictionaryOfAConstructorIsLeftAsItIs() {
        Config source = Config.inMemory();

        WithDefaultMap read = engine().deserialize(source, WithDefaultMap.class);

        // the configuration carries no key for the field: the read replaces nothing there, so the
        // dictionary of the constructor is not one Gson built (E14)
        assertInstanceOf(LinkedHashMap.class, read.anything,
                "the read replaced the dictionary of the constructor");
    }

    @Test
    void theNumbersThatJsonCannotCarryAreAnError() {
        SpecialNumber source = new SpecialNumber();
        source.value = Double.NaN;

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().serializeFields(source, JsonFormat.fancyInstance()::createConfig));

        assertEquals(List.of("value"), error.getConfigPath());
    }

    @Test
    void aDecimalTowardsAFloatIsAcceptedByGson() {
        Config source = Config.inMemory();
        source.set("value", 0.1d);

        FloatNumber read = engine().deserialize(source, FloatNumber.class);

        assertEquals(0.1f, read.value);
    }

    @Test
    void aLocalOrAnonymousClassIsAnExplicitError() {
        class Local {
            @SuppressWarnings("unused")
            int value = 1;
        }

        SerdeException onSerialize = assertThrows(SerdeException.class,
                () -> engine().serialize(new Local(), JsonFormat.fancyInstance()::createConfig));
        SerdeException onFields = assertThrows(SerdeException.class,
                () -> engine().serializeFields(new Local(),
                        JsonFormat.fancyInstance()::createConfig));
        SerdeException onAnonymous = assertThrows(SerdeException.class,
                () -> engine().serialize(new Object() {
                }, JsonFormat.fancyInstance()::createConfig));

        assertTrue(onSerialize.getMessage().contains(Local.class.getName()),
                onSerialize.getMessage());
        assertTrue(onFields.getMessage().contains(Local.class.getName()), onFields.getMessage());
        assertTrue(onAnonymous.getMessage().contains("anonymous"), onAnonymous.getMessage());
    }

    /** An enum whose constants have a body: the constant is an anonymous subclass of the enum. */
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

    /** A named class that holds an anonymous class in a field of type {@code Object}. */
    static class HoldsAnonymous {
        Object anything = new Object() {
            @Override
            public String toString() {
                return "anonymous";
            }
        };
    }

    /**
     * The gap E17: Gson answers a nested anonymous class with its own {@code Excluder} before any
     * factory of the module, so the refusal covers the root value only. The behaviour is pinned
     * rather than left silent, and documented in the README.
     */
    @Test
    void aNestedAnonymousClassIsLostAndTheLimitIsDocumented() {
        Config config = engine().serializeFields(new HoldsAnonymous(),
                JsonFormat.fancyInstance()::createConfig);

        assertNull(config.get("anything"));
    }

    @Test
    void anEnumConstantWithABodyIsWrittenUnderItsName() {
        assertEquals("HIGH", engine().serialize(WithBody.HIGH,
                JsonFormat.fancyInstance()::createConfig));
        assertEquals("LOW", engine().serialize(WithBody.LOW,
                JsonFormat.fancyInstance()::createConfig));

        Config config = JsonFormat.fancyInstance().createConfig();
        config.setSerdeContext(engine().serdeContext());
        config.setTyped("level", WithBody.HIGH);

        assertEquals("HIGH", config.get("level"));
        assertEquals(WithBody.HIGH, config.getTyped("level", WithBody.class));
    }

    @Test
    @SuppressWarnings({ "unchecked", "rawtypes" })
    void theBodyOfAnEnumConstantIsReadAsItsEnum() {
        Class body = WithBody.HIGH.getClass();

        Object read = engine().deserialize("HIGH", body);

        assertEquals(WithBody.HIGH, read);
    }

    @Test
    void theNumberStrategyGivesBackANumberOfAKnownClass() {
        assertEquals(5, ExactNumberStrategy.exact(5));
        assertEquals(5L, ExactNumberStrategy.exact(5L));
        assertEquals(5.5f, ExactNumberStrategy.exact(5.5f));
        assertEquals(new BigDecimal("1.25"), ExactNumberStrategy.exact(new BigDecimal("1.25")));
        assertEquals(new BigInteger("7"), ExactNumberStrategy.exact(new BigInteger("7")));
    }

    @Test
    void theNumberStrategyGivesTheClosestStandardTypeToAnotherClass() {
        assertEquals(Integer.valueOf(5), ExactNumberStrategy.exact(new TextNumber("5")));
        assertEquals(Long.valueOf(4294967296L),
                ExactNumberStrategy.exact(new TextNumber("4294967296")));
        assertEquals(Long.valueOf(Long.MAX_VALUE),
                ExactNumberStrategy.exact(new TextNumber(Long.toString(Long.MAX_VALUE))));
        assertEquals(new BigInteger("123456789012345678901234567890"),
                ExactNumberStrategy.exact(new TextNumber("123456789012345678901234567890")));
        assertEquals(Double.valueOf(1.5), ExactNumberStrategy.exact(new TextNumber("1.5")));
    }

    @Test
    void theNumberStrategyKeepsThePrecisionOfANonStandardDecimal() {
        // a double keeps 17 significant digits: the value below comes back as 1.2345678901234567E19
        assertEquals(new BigDecimal("12345678901234567890.5"),
                ExactNumberStrategy.exact(new TextNumber("12345678901234567890.5")));
        // a decimal beyond the range of a double would come back as an infinity
        assertEquals(new BigDecimal("123456789012345678901234567890.12345"),
                ExactNumberStrategy.exact(new TextNumber("123456789012345678901234567890.12345")));
    }

    @Test
    void theNumberStrategyKeepsTheDoubleOfAFractionOrAnExponent() {
        // a literal with a fraction or an exponent is a value a double carries, whatever the scale
        // of its decimal: 1.5e300 would otherwise become a three hundred digit integer
        assertEquals(Double.valueOf(1.5e300), ExactNumberStrategy.exact(new TextNumber("1.5e300")));
        assertEquals(Double.valueOf(1e10), ExactNumberStrategy.exact(new TextNumber("1e10")));
        assertEquals(Double.valueOf(5.0), ExactNumberStrategy.exact(new TextNumber("5.0")));
        // the sign of a zero is part of the value
        assertEquals(Double.valueOf(-0.0), ExactNumberStrategy.exact(new TextNumber("-0.0")));
    }

    @Test
    void theNumberStrategyRefusesWhatIsNotANumber() {
        JsonReader reader = new JsonReader(new StringReader("\"not a number\""));

        assertThrows(IllegalStateException.class,
                () -> ExactNumberStrategy.INSTANCE.readNumber(reader));
    }

    @Test
    void theContextOfTheEngineConvertsWithGson() {
        Object written = engine().serdeContext().serialize(new Point(1, 2));

        UnmodifiableConfig config = assertInstanceOf(UnmodifiableConfig.class, written);
        assertEquals(1, config.getInt("x"));
        assertEquals(2, config.getInt("y"));
    }

    @Test
    void aValueWrittenAsASingleValueCannotBeTheFieldsOfAConfiguration() {
        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().serializeFields("text", JsonFormat.fancyInstance()::createConfig));

        assertTrue(error.getMessage().contains("single value"), error.getMessage());
    }

    @Test
    void anEmptyStringSurvivesEveryFormatThatAcceptsIt() {
        // HOCON is left out on purpose: `HoconWriter.canBeUnquoted("")` answers true, and the
        // parser then refuses the empty text it wrote (see "Left open" in tasks.md)
        for (Formats.Format format : Formats.all()) {
            if (format.name().equals("hocon")) {
                continue;
            }
            Config written = engine().serializeFields(new Text(""), format::createConfig);

            Text read = engine().deserialize(format.parse(format.writeToString(written)),
                    Text.class);

            assertEquals("", read.text, format.name());
        }
    }

    /** A text field whose default value is not empty, so that a lost empty string shows. */
    static class Text {
        String text;

        Text() {
            this("default");
        }

        Text(String text) {
            this.text = text;
        }
    }

    /** A number of a class Gson creates when it reads text, which the strategy normalizes. */
    static class TextNumber extends Number {

        private final String text;

        TextNumber(String text) {
            this.text = text;
        }

        @Override
        public int intValue() {
            return new BigInteger(text).intValue();
        }

        @Override
        public long longValue() {
            return new BigInteger(text).longValue();
        }

        @Override
        public float floatValue() {
            return new BigDecimal(text).floatValue();
        }

        @Override
        public double doubleValue() {
            return new BigDecimal(text).doubleValue();
        }

        @Override
        public String toString() {
            return text;
        }
    }

    private static List<String> keys(UnmodifiableConfig config) {
        List<String> keys = new ArrayList<>();
        for (UnmodifiableConfig.Entry entry : config.entrySet()) {
            keys.add(entry.getKey());
        }
        return keys;
    }
}
