package re.neotamia.nightconfig.serde.gson;

import com.google.gson.FieldNamingStrategy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.InstanceCreator;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.TypeAdapter;
import com.google.gson.annotations.SerializedName;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.SerdeException;
import re.neotamia.nightconfig.json.JsonFormat;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Reading into an existing object (contract engine-modules G4, FR-018): Gson has no merge, the
 * module has to provide one. Only the fields whose key is present are replaced, the others keep
 * their value.
 */
class GsonExistingObjectTest {

    static class Partial {
        int a = 1;
        int b = 2;
    }

    static class Node {
        int value = 0;
        Node child = null;
    }

    /** A class without a no-argument constructor: Gson needs an InstanceCreator for it. */
    static class NodeWithConstructor {
        int value;
        NodeWithConstructor child;

        NodeWithConstructor(int value) {
            this.value = value;
        }
    }

    /** A type Gson writes as a single value: there is no field to fill. */
    record Opaque(int x) {
    }

    /** A class whose adapter writes it as a single value: there is no field to fill either. */
    static class Wrapped {
        int x = 1;
    }

    /** A destination with untyped fields, whose values are Gson's dictionaries of a section. */
    static class UntypedDestination {
        Object anything = null;

        List<Object> values = null;
    }

    /** A class with an untyped dictionary of its own. */
    static class OwnedMap {
        Object data = new LinkedHashMap<>(Map.of("a", 1));
    }

    /** A destination with untyped fields that the read does not touch. */
    static class UntouchedDestination {
        Object read = null;

        transient Object cache = new LinkedHashMap<>(Map.of("c", 1));

        transient OwnedMap owned = new OwnedMap();
    }

    /** A destination whose untyped values of other kinds must survive a read that ignores them. */
    static class Containers {
        String name = "n";

        Object tags = new TreeSet<>(Set.of("b", "a"));

        transient Object listeners = new CopyOnWriteArrayList<>(List.of("l"));

        List<Object> nested = new ArrayList<>(List.of(new LinkedList<>(List.of(1))));
    }

    /** A dictionary of the developer, shared through a static field. */
    static final Map<String, Object> DEFAULTS = new LinkedHashMap<>();

    /** A destination whose dictionary is the one of the developer. */
    static class Shared {
        String name = "n";

        Map<String, Object> options = DEFAULTS;
    }

    /** A list that counts the iterations, to prove that a read does not walk it. */
    static final class CountingList extends ArrayList<Object> {
        private final AtomicInteger iterations = new AtomicInteger();

        @Override
        public Iterator<Object> iterator() {
            iterations.incrementAndGet();
            return super.iterator();
        }

        private int iterations() {
            return iterations.get();
        }
    }

    /** A destination with a graph the read does not need, behind a transient field. */
    static class Wide {
        String name = "n";

        transient CountingList big = new CountingList();
    }

    /** A node of a deep chain, behind a transient field. */
    static class DeepNode {
        DeepNode next;
    }

    /** A destination with a deep chain behind a transient field. */
    static class Deep {
        String name = "n";

        transient DeepNode chain;
    }

    /** A destination whose untyped field shares its key with a field Gson does not read. */
    static class CollidingTransient {
        transient Object data = null;

        @SerializedName("data")
        Object payload = null;
    }

    /** The same, the field that Gson does not read being static. */
    static class CollidingStatic {
        static Object data = null;

        @SerializedName("data")
        Object payload = null;
    }

    /** A dictionary of the developer, held by the transient field of a collision. */
    static final Map<String, Object> SHARED_NESTED = new LinkedHashMap<>(Map.of("k", 1));

    /** The same, the field that Gson does not read holding a dictionary of the developer. */
    static class CollidingShared {
        transient Object data = SHARED_NESTED;

        @SerializedName("data")
        Object payload = null;
    }

    /** A destination whose field the naming strategy gives an alternate name. */
    static class Aliased {
        Object extras = null;
    }

    /** A destination whose static field Gson binds, since the exclusions keep the statics. */
    static class BindingStatic {
        static Object shared = null;

        String name = "n";
    }

    private static GsonSerdeEngine engine() {
        return GsonSerdeEngine.of(new Gson());
    }

    private static GsonSerdeEngine bindingStaticsEngine() {
        return GsonSerdeEngine.of(new GsonBuilder()
                .excludeFieldsWithModifiers(Modifier.TRANSIENT)
                .create());
    }

    private static GsonSerdeEngine aliasingEngine() {
        return GsonSerdeEngine.of(new GsonBuilder()
                .setFieldNamingStrategy(new AliasingStrategy())
                .create());
    }

    @Test
    void onlyThePresentKeysAreReplaced() {
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("a", 10);
        Partial destination = new Partial();

        engine().deserializeFields(source, destination);

        assertEquals(10, destination.a);
        assertEquals(2, destination.b);
    }

    @Test
    void aNestedSectionIsANewObject() {
        Config source = JsonFormat.fancyInstance().createConfig();
        Config child = source.createSubConfig();
        child.set("value", 42);
        source.set("child", child);
        source.set("value", 7);
        Node destination = new Node();

        engine().deserializeFields(source, destination);

        assertEquals(7, destination.value);
        assertEquals(42, destination.child.value);
        assertNotSame(destination, destination.child);
    }

    @Test
    void anUntypedFieldOfAnExistingInstanceIsAConfigurationToo() {
        Config source = JsonFormat.fancyInstance().createConfig();
        Config section = source.createSubConfig();
        section.set("a", 1);
        source.set("anything", section);
        Config element = source.createSubConfig();
        element.set("b", 2);
        List<Object> values = new ArrayList<>();
        values.add(element);
        source.set("values", values);
        UntypedDestination destination = new UntypedDestination();

        engine().deserializeFields(source, destination);

        assertInstanceOf(UnmodifiableConfig.class, destination.anything);
        assertInstanceOf(UnmodifiableConfig.class, destination.values.get(0));
    }

    @Test
    void theUntypedValuesTheReadDidNotTouchAreLeftAsTheyAre() {
        Config source = JsonFormat.fancyInstance().createConfig();
        Config section = source.createSubConfig();
        section.set("r", 1);
        source.set("read", section);
        UntouchedDestination destination = new UntouchedDestination();
        Object cache = destination.cache;
        Object data = destination.owned.data;

        engine().deserializeFields(source, destination);

        assertInstanceOf(UnmodifiableConfig.class, destination.read);
        assertSame(cache, destination.cache,
                "a dictionary the read did not touch was replaced");
        assertSame(data, destination.owned.data,
                "a dictionary reachable from the destination was replaced");
    }

    @Test
    void theCollectionsTheReadDidNotTouchAreLeftAsTheyAre() {
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("name", "x");
        Containers destination = new Containers();
        Object tags = destination.tags;
        Object listeners = destination.listeners;
        Object nested = destination.nested.get(0);

        engine().deserializeFields(source, destination);

        assertSame(tags, destination.tags, "a set the read did not touch was rebuilt");
        assertSame(listeners, destination.listeners, "a list the read did not touch was rebuilt");
        assertSame(nested, destination.nested.get(0),
                "a list inside a list the read did not touch was rebuilt");
    }

    @Test
    void aReadNeverWritesIntoTheDictionaryOfTheDeveloper() {
        DEFAULTS.clear();
        DEFAULTS.put("tags", new TreeSet<>(Set.of("a")));
        DEFAULTS.put("dictionary", new LinkedHashMap<>(Map.of("k", 1)));
        Object tags = DEFAULTS.get("tags");
        Object dictionary = DEFAULTS.get("dictionary");
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("name", "x");

        engine().deserializeFields(source, new Shared());

        assertSame(tags, DEFAULTS.get("tags"), "a read wrote into a shared dictionary");
        assertSame(dictionary, DEFAULTS.get("dictionary"),
                "a read wrote into a shared dictionary");
    }

    @Test
    void aReadDoesNotWalkTheTransientGraphOfTheDestination() {
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("name", "x");
        Wide destination = new Wide();
        for (int index = 0; index < 200_000; index++) {
            destination.big.add(new Object());
        }

        engine().deserializeFields(source, destination);

        assertEquals(0, destination.big.iterations(), "the read walked a transient graph");
    }

    @Test
    void aDeepGraphBehindATransientFieldIsNotWalked() {
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("name", "x");
        Deep destination = new Deep();
        DeepNode head = new DeepNode();
        DeepNode current = head;
        for (int index = 0; index < 200_000; index++) {
            current.next = new DeepNode();
            current = current.next;
        }
        destination.chain = head;

        engine().deserializeFields(source, destination);

        assertSame(head, destination.chain);
    }

    @Test
    void theDestinationItselfIsNeverReplaced() {
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("value", 7);
        Node destination = new Node();
        Node child = new Node();
        destination.child = child;

        engine().deserializeFields(source, destination);

        assertEquals(7, destination.value);
        assertEquals(0, child.value);
        assertNotSame(child, destination);
    }

    @Test
    void aRecordDestinationIsAnErrorThatSaysItIsARecord() {
        SerdeException error = assertThrows(SerdeException.class,
                () -> GsonSerdeEngine.of(opaqueGson()).deserializeFields(configWith("x", 3),
                        new Opaque(1)));

        assertTrue(error.getMessage().contains("a record"), error.getMessage());
    }

    @Test
    void aDestinationWrittenAsASingleValueIsAnErrorThatSaysSo() {
        SerdeException error = assertThrows(SerdeException.class,
                () -> GsonSerdeEngine.of(wrappedGson()).deserializeFields(configWith("x", 3),
                        new Wrapped()));

        assertTrue(error.getMessage().contains("single value"), error.getMessage());
    }

    private static Config configWith(String key, Object value) {
        Config config = JsonFormat.fancyInstance().createConfig();
        config.set(key, value);
        return config;
    }

    private Gson opaqueGson() {
        return new GsonBuilder()
                .registerTypeAdapter(Opaque.class, new TypeAdapter<Opaque>() {
                    @Override
                    public void write(JsonWriter out, Opaque value) throws IOException {
                        out.value(value.x());
                    }

                    @Override
                    public Opaque read(JsonReader in) throws IOException {
                        // the adapter builds its own instance: the destination cannot be filled
                        JsonParser.parseReader(in);
                        return new Opaque(1);
                    }
                })
                .create();
    }

    private Gson wrappedGson() {
        return new GsonBuilder()
                .registerTypeAdapter(Wrapped.class, new TypeAdapter<Wrapped>() {
                    @Override
                    public void write(JsonWriter out, Wrapped value) throws IOException {
                        out.value(value.x);
                    }

                    @Override
                    public Wrapped read(JsonReader in) throws IOException {
                        JsonParser.parseReader(in);
                        return new Wrapped();
                    }
                })
                .create();
    }

    @Test
    void aNestedInstanceComesFromTheInstanceCreatorOfTheDeveloper() {
        Gson gson = new GsonBuilder()
                .registerTypeAdapter(NodeWithConstructor.class,
                        (InstanceCreator<NodeWithConstructor>) type -> new NodeWithConstructor(0))
                .create();
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("value", 7);
        Config child = source.createSubConfig();
        child.set("value", 42);
        source.set("child", child);
        NodeWithConstructor destination = new NodeWithConstructor(0);

        GsonSerdeEngine.of(gson).deserializeFields(source, destination);

        assertEquals(7, destination.value);
        assertEquals(42, destination.child.value);
    }

    @Test
    void anEmptyConfigurationChangesNothing() {
        Config source = JsonFormat.fancyInstance().createConfig();
        Partial destination = new Partial();
        destination.a = 5;
        destination.b = 6;

        engine().deserializeFields(source, destination);

        assertEquals(5, destination.a);
        assertEquals(6, destination.b);
    }

    @Test
    void aKeyOfATransientFieldGoesToTheFieldGsonBinds() {
        Config source = JsonFormat.fancyInstance().createConfig();
        Config section = source.createSubConfig();
        section.set("a", 1);
        source.set("data", section);
        CollidingTransient destination = new CollidingTransient();

        engine().deserializeFields(source, destination);

        assertInstanceOf(UnmodifiableConfig.class, destination.payload,
                "the read filled the transient field of the same key");
    }

    @Test
    void aKeyOfAStaticFieldGoesToTheFieldGsonBinds() {
        Config source = JsonFormat.fancyInstance().createConfig();
        Config section = source.createSubConfig();
        section.set("a", 1);
        source.set("data", section);
        CollidingStatic destination = new CollidingStatic();

        engine().deserializeFields(source, destination);

        assertInstanceOf(UnmodifiableConfig.class, destination.payload,
                "the read filled the static field of the same key");
    }

    @Test
    void theFieldOfASharedKeyThatGsonDoesNotReadIsNotConverted() {
        Config source = JsonFormat.fancyInstance().createConfig();
        Config section = source.createSubConfig();
        section.set("a", 1);
        source.set("data", section);
        CollidingShared destination = new CollidingShared();
        GsonSerdeEngine engine = engine();

        engine.deserializeFields(source, destination);
        CollidingShared read = engine.deserialize(source, CollidingShared.class);

        assertSame(SHARED_NESTED, destination.data,
                "the read converted the transient field of a shared key");
        assertSame(SHARED_NESTED, read.data,
                "the read converted the transient field of a shared key");
        assertInstanceOf(UnmodifiableConfig.class, destination.payload);
        assertInstanceOf(UnmodifiableConfig.class, read.payload);
    }

    @Test
    void aKeyOfAnAlternateNameOfTheNamingStrategyIsConverted() {
        assumeTrue(hasAlternateNames(),
                "FieldNamingStrategy.alternateNames appears in Gson 2.13.1");
        Config source = JsonFormat.fancyInstance().createConfig();
        Config section = source.createSubConfig();
        section.set("a", 1);
        source.set("legacyExtras", section);
        Aliased destination = new Aliased();

        aliasingEngine().deserializeFields(source, destination);

        assertInstanceOf(UnmodifiableConfig.class, destination.extras,
                "the alternate name of the naming strategy was not bound");
    }

    @Test
    void aStaticFieldThatGsonBindsIsConvertedToo() {
        Config source = JsonFormat.fancyInstance().createConfig();
        Config section = source.createSubConfig();
        section.set("a", 1);
        source.set("shared", section);
        source.set("name", "x");
        BindingStatic.shared = null;

        bindingStaticsEngine().deserialize(source, BindingStatic.class);

        assertInstanceOf(UnmodifiableConfig.class, BindingStatic.shared,
                "the static field Gson binds kept the dictionary of Gson");
    }

    @Test
    void theGsonOfAReadIsBuiltOncePerClass() {
        ExistingInstanceReader reader = new ExistingInstanceReader(new Gson());

        reader.readInto(new JsonObject(), new Partial());
        reader.readInto(new JsonObject(), new Partial());
        reader.readInto(new JsonObject(), new Node());

        assertEquals(2, reader.builds(), "a Gson was built for every read");
    }

    private static boolean hasAlternateNames() {
        try {
            FieldNamingStrategy.class.getMethod("alternateNames", Field.class);
            return true;
        } catch (NoSuchMethodException exception) {
            return false;
        }
    }

    /** A naming strategy that declares the method added in Gson 2.13.1, without overriding it. */
    static class AliasingStrategy implements FieldNamingStrategy {

        @Override
        public String translateName(Field field) {
            return field.getName();
        }

        @SuppressWarnings("unused")
        public List<String> alternateNames(Field field) {
            return field.getName().equals("extras") ? List.of("legacyExtras") : List.of();
        }
    }
}
