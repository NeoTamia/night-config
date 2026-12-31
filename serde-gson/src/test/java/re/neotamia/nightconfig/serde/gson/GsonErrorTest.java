package re.neotamia.nightconfig.serde.gson;

import com.google.gson.ExclusionStrategy;
import com.google.gson.FieldAttributes;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.TypeAdapter;
import com.google.gson.TypeAdapterFactory;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonIOException;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSerializer;
import com.google.gson.JsonSyntaxException;
import com.google.gson.annotations.Expose;
import com.google.gson.annotations.JsonAdapter;
import com.google.gson.annotations.SerializedName;
import com.google.gson.annotations.Until;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.serde.SerdeException;
import re.neotamia.nightconfig.json.JsonFormat;
import re.neotamia.nightconfig.toml.TomlFormat;

import java.io.IOException;
import java.lang.reflect.Modifier;
import java.lang.reflect.Type;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The errors of the Gson engine (contract engine-modules G6, FR-012, FR-015, FR-017, SC-003): every
 * failure is a {@link SerdeException} whose cause is the Gson exception and whose
 * {@link SerdeException#getConfigPath()} is the path of the value in question.
 */
class GsonErrorTest {

    interface Contract {
    }

    abstract static class AbstractInner {
    }

    static class NoDefaultConstructor {
        private final int value;

        NoDefaultConstructor(int value) {
            this.value = value;
        }
    }

    static class Inner {
        int value = 0;
    }

    static class InterfaceHolder {
        Contract inner = null;
    }

    static class AbstractHolder {
        AbstractInner inner = null;
    }

    static class NoDefaultConstructorHolder {
        NoDefaultConstructor inner = null;
    }

    static class Server {
        int port = 0;
    }

    static class SectionHolder {
        Host section = new Host();
    }

    static class ServerListHolder {
        List<Server> servers = new ArrayList<>();
    }

    enum Level {
        @SerializedName("low")
        LOW,
        HIGH
    }

    static class LevelHolder {
        Level level = Level.LOW;
    }

    static class DateHolder {
        LocalDate date = null;
    }

    /** A type whose adapter refuses to write it. */
    record Failing(int value) {
    }

    static class FailingHolder {
        Failing field = new Failing(1);
    }

    /** A holder whose map writes one value, then one whose adapter refuses. */
    static class MixedMap {
        Map<String, Object> entries = new LinkedHashMap<>();
    }

    /** A holder whose list writes one value, then one whose adapter refuses. */
    static class MixedList {
        List<Object> entries = new ArrayList<>();
    }

    /** A holder whose array writes one value, then one whose adapter refuses. */
    static class MixedArray {
        Object[] entries = new Object[0];
    }

    /** A holder whose first field writes, and whose second one refuses. */
    static class MixedFields {
        String ok = "fine";

        Failing bad = new Failing(2);
    }

    /** A chain of holders, deeper than the descent of an error follows. */
    static class Chained {
        Chained next = null;

        Failing bad = null;
    }

    /** A holder the describer refuses: no instance can be built for its probe. */
    static class RefusedWrite {
        private final int value;

        Failing bad = new Failing(2);

        RefusedWrite(int value) {
            this.value = value;
        }
    }

    /** A record the describer refuses, whose component holds the value that fails. */
    record RefusedRead(int port, Server server) {
        RefusedRead {
            if (port <= 0) {
                throw new IllegalArgumentException("a port is positive");
            }
        }
    }

    /** A class whose static field holds a value the engine cannot write. */
    static class StaticBad {
        static double bad = Double.NaN;

        int value = 1;
    }

    @Test
    void anErrorInAStaticFieldNamesTheField() {
        GsonSerdeEngine engine = GsonSerdeEngine.of(new GsonBuilder()
                .excludeFieldsWithModifiers(Modifier.TRANSIENT)
                .create());

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine.serializeFields(new StaticBad(), config()));

        assertEquals(List.of("bad"), error.getConfigPath());
    }

    /** A dictionary whose key is renamed by Gson, and whose value cannot be written. */
    static class RenamedKeyMap {
        Map<RenamedLevel, Failing> entries = new LinkedHashMap<>();
    }

    /** An enum whose constants are written under another name. */
    enum RenamedLevel {
        @SerializedName("low")
        LOW,
        @SerializedName("hi")
        HIGH
    }

    /** The value of a dictionary of {@link IntKeyMap}. */
    static class Host {
        int port = 1;
    }

    /** A holder of a generic value, so that the member type is a type variable of the holder. */
    static class BoxHolder {
        Box<Integer> box = new Box<>();
    }

    /** A generic holder. */
    static class Box<T> {
        T value;
    }

    /** A dictionary whose keys are integers: the text of a key has to be read as one. */
    static class IntKeyMap {
        Map<Integer, Host> entries = new LinkedHashMap<>();
    }

    /** Two fields of the same key: a transient interface, and a visible string. */
    static class CollidingKeys {
        transient Contract data = null;

        @SerializedName("data")
        String payload = "fine";

        Host section = new Host();
    }

    @Test
    void aKeyOfADictionaryIsNamedAsGsonWritesIt() {
        RenamedKeyMap source = new RenamedKeyMap();
        source.entries.put(RenamedLevel.HIGH, new Failing(2));

        SerdeException error = assertThrows(SerdeException.class,
                () -> failingEngine().serializeFields(source, config()));

        // a simple dictionary key is written with the text of the key, not with its adapter
        assertEquals(List.of("entries", "HIGH"), error.getConfigPath());
    }

    @Test
    void aKeyOfAComplexDictionaryIsNamedAsItsAdapterWritesIt() {
        GsonSerdeEngine engine = GsonSerdeEngine.of(new GsonBuilder()
                .registerTypeAdapter(Failing.class, failingAdapter())
                .enableComplexMapKeySerialization()
                .create());
        RenamedKeyMap source = new RenamedKeyMap();
        source.entries.put(RenamedLevel.HIGH, new Failing(2));

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine.serializeFields(source, config()));

        assertEquals(List.of("entries", "hi"), error.getConfigPath());
    }

    @Test
    void thePathOfAGenericMemberKeepsTheBindingsOfTheType() {
        Config box = config();
        box.set("value", "abc");
        Config source = config();
        source.set("box", box);

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().deserialize(source, BoxHolder.class));

        assertEquals(List.of("box", "value"), error.getConfigPath());
    }

    @Test
    void aKeyThatCannotBeReadIsTheMemberAtFault() {
        Config entry = config();
        entry.set("port", 5);
        Config map = config();
        map.set("abc", entry);
        Config source = config();
        source.set("entries", map);

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().deserialize(source, IntKeyMap.class));

        assertEquals(List.of("entries", "abc"), error.getConfigPath());
    }

    @Test
    void ofTwoFieldsOfTheSameKeyThePathNamesTheBoundOne() {
        Config section = config();
        section.set("port", "abc");
        Config source = config();
        source.set("data", "fine");
        source.set("section", section);

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().deserialize(source, CollidingKeys.class));

        assertEquals(List.of("section", "port"), error.getConfigPath());
    }

    private static GsonSerdeEngine engine() {
        return GsonSerdeEngine.of(new Gson());
    }

    private static Config config() {
        return JsonFormat.fancyInstance().createConfig();
    }

    private static Config section(Config parent, String key) {
        Config section = parent.createSubConfig();
        parent.set(key, section);
        return section;
    }

    @Test
    void anInterfaceFieldNamesTheTypeAndThePath() {
        Config source = config();
        section(source, "inner").set("value", 1);

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().deserialize(source, InterfaceHolder.class));

        assertTrue(error.getMessage().contains(Contract.class.getName()), error.getMessage());
        assertEquals(List.of("inner"), error.getConfigPath());
        assertCause(error, JsonIOException.class, "Interfaces can't be instantiated");
    }

    @Test
    void anAbstractClassFieldNamesTheTypeAndThePath() {
        Config source = config();
        section(source, "inner").set("value", 1);

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().deserialize(source, AbstractHolder.class));

        assertTrue(error.getMessage().contains(AbstractInner.class.getName()), error.getMessage());
        assertEquals(List.of("inner"), error.getConfigPath());
        assertCause(error, JsonIOException.class, "Abstract classes can't be instantiated");
    }

    @Test
    void aClassWithoutUsableConstructorNamesTheTypeAndThePath() {
        Config source = config();
        section(source, "inner").set("value", 1);

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().deserialize(source, NoDefaultConstructorHolder.class));

        assertTrue(error.getMessage().contains(NoDefaultConstructor.class.getName()),
                error.getMessage());
        assertEquals(List.of("inner"), error.getConfigPath());
        assertCause(error, JsonIOException.class, "usage of JDK Unsafe is disabled");
    }

    @Test
    void aWronglyTypedValueNamesThePath() {
        Config source = config();
        section(source, "section").set("port", "abc");

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().deserialize(source, SectionHolder.class));

        assertEquals(List.of("section", "port"), error.getConfigPath());
        assertNotANumber(error, "abc");
    }

    @Test
    void anErrorInAListCarriesTheIndex() {
        Config source = config();
        List<Object> servers = new ArrayList<>();
        Config first = source.createSubConfig();
        first.set("port", 1);
        Config second = source.createSubConfig();
        second.set("port", "abc");
        servers.add(first);
        servers.add(second);
        source.set("servers", servers);

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().deserialize(source, ServerListHolder.class));

        assertEquals(List.of("servers", 1, "port"), error.getConfigPath());
        assertNotANumber(error, "abc");
    }

    @Test
    void anUnknownConstantIsAnErrorThatListsTheAcceptedNames() {
        Config source = config();
        source.set("level", "unknown");

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().deserialize(source, LevelHolder.class));

        assertEquals(List.of("level"), error.getConfigPath());
        assertCause(error, JsonSyntaxException.class, "Unknown constant");
        assertTrue(error.getMessage().contains("low"), error.getMessage());
        assertTrue(error.getMessage().contains("HIGH"), error.getMessage());
    }

    @Test
    void aValueWithoutJsonRepresentationNamesThePathAndTheType() {
        Config source = TomlFormat.instance().createConfig();
        source.set("date", LocalDate.of(2026, 12, 27));

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().deserialize(source, DateHolder.class));

        assertEquals(List.of("date"), error.getConfigPath());
        assertTrue(error.getMessage().contains(LocalDate.class.getName()), error.getMessage());
    }

    @Test
    void aWriteErrorOfASubclassNamesThePathThroughItsDeclaredType() {
        SerdeException error = assertThrows(SerdeException.class,
                () -> GsonSerdeEngine.of(new Gson()).serializeFields(new Drawing(),
                        JsonFormat.fancyInstance()::createConfig));

        assertEquals(List.of("mid", "shape", "radius"), error.getConfigPath(),
                "Gson writes a value of a declared type that is not final with the adapter of its"
                        + " runtime class, so the locator descends with it");
    }

    static class WholeSequence {
        int[] array = {1, 2};
        List<Integer> list = List.of(1, 2);
    }

    @Test
    void arrayWriterFailureStaysAtTheArrayWhenItsElementsAreValid() {
        Gson gson = new GsonBuilder().registerTypeAdapter(int[].class,
                (JsonSerializer<int[]>) (value, type, context) -> {
                    throw new IllegalStateException("array writer rejected the container");
                }).create();

        SerdeException error = assertThrows(SerdeException.class, () ->
                GsonSerdeEngine.of(gson).serializeFields(new WholeSequence(), config()));

        assertEquals(List.of("array"), error.getConfigPath());
        assertCause(error, IllegalStateException.class, "array writer rejected the container");
    }

    @Test
    void listWriterFailureStaysAtTheListWhenItsElementsAreValid() {
        Type list = new TypeToken<List<Integer>>() {}.getType();
        Gson gson = new GsonBuilder().registerTypeAdapter(list,
                (JsonSerializer<List<Integer>>) (value, type, context) -> {
                    throw new IllegalStateException("list writer rejected the container");
                }).create();

        SerdeException error = assertThrows(SerdeException.class, () ->
                GsonSerdeEngine.of(gson).serializeFields(new WholeSequence(), config()));

        assertEquals(List.of("list"), error.getConfigPath());
        assertCause(error, IllegalStateException.class, "list writer rejected the container");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void mapReaderFailureStaysAtTheMapWhenItsEntriesAreValid(boolean raw) {
        Type map = raw ? Map.class : new TypeToken<Map<String, Integer>>() {}.getType();
        Gson gson = new GsonBuilder().registerTypeAdapter(map,
                (JsonDeserializer<Map<String, Integer>>) (value, type, context) -> {
                    throw new JsonSyntaxException("map reader rejected the container");
                }).create();
        Config input = config();
        input.set("a", 1);

        SerdeException error = assertThrows(SerdeException.class, () ->
                GsonSerdeEngine.of(gson).deserialize(input, map));

        assertEquals(List.of(), error.getConfigPath());
        assertCause(error, JsonSyntaxException.class, "map reader rejected the container");
    }

    @Test
    void readLocationStopsAtItsDepthLimitAndKeepsTheOriginalFailure() {
        Type type = Integer.class;
        Object input = "bad";
        for (int level = 0; level < 30; level++) {
            type = TypeToken.getParameterized(List.class, type).getType();
            input = List.of(input);
        }
        Type target = type;
        Object source = input;

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().deserialize(source, target));

        assertEquals(Collections.nCopies(24, 0), error.getConfigPath());
        assertTrue(error.getMessage().contains("bad"), error.getMessage());
    }

    @Test
    void aSubtypeWriterTakesPrecedenceOverTheDeclaredWriterWhenBothAreRegistered() {
        Gson gson = new GsonBuilder()
                .registerTypeAdapter(Shape.class,
                        (JsonSerializer<Shape>) (value, type, context) -> new JsonPrimitive("shape"))
                .registerTypeAdapter(Circle.class,
                        (JsonSerializer<Circle>) (value, type, context) -> {
                            throw new IllegalStateException("circle writer rejected the value");
                        }).create();

        SerdeException error = assertThrows(SerdeException.class, () ->
                GsonSerdeEngine.of(gson).serializeFields(new Drawing(), config()));

        assertEquals(List.of("mid", "shape"), error.getConfigPath());
        assertCause(error, IllegalStateException.class, "circle writer rejected the value");
    }

    @Test
    void anUnavailableSubtypeAdapterDoesNotReplaceTheOriginalWriteError() {
        Gson gson = new GsonBuilder().registerTypeAdapterFactory(new TypeAdapterFactory() {
            @Override
            public <T> TypeAdapter<T> create(Gson instance, TypeToken<T> type) {
                if (type.getRawType() == Circle.class) {
                    throw new IllegalStateException("circle writer could not be created");
                }
                return null;
            }
        }).create();

        SerdeException error = assertThrows(SerdeException.class, () ->
                GsonSerdeEngine.of(gson).serializeFields(new Drawing(), config()));

        assertEquals(List.of(), error.getConfigPath());
        assertCause(error, IllegalStateException.class, "circle writer could not be created");
    }

    @Test
    void anAdapterErrorOnWriteNamesThePath() {
        Gson gson = new GsonBuilder()
                .registerTypeAdapter(Failing.class, new com.google.gson.TypeAdapter<Failing>() {
                    @Override
                    public void write(com.google.gson.stream.JsonWriter out, Failing value) {
                        throw new IllegalStateException("this type cannot be written");
                    }

                    @Override
                    public Failing read(com.google.gson.stream.JsonReader in) {
                        return new Failing(0);
                    }
                })
                .create();

        SerdeException error = assertThrows(SerdeException.class,
                () -> GsonSerdeEngine.of(gson).serializeFields(new FailingHolder(),
                        JsonFormat.fancyInstance()::createConfig));

        assertEquals(List.of("field"), error.getConfigPath());
        assertCause(error, IllegalStateException.class, "this type cannot be written");
    }

    /** A shape whose runtime class is a subclass, which Gson writes with the subclass adapter. */
    static class Shape {
        String name = "s";
    }

    static class Circle extends Shape {
        double radius = Double.NaN;
    }

    static class Mid {
        String label = "m";
        Shape shape = new Circle();
    }

    static class Drawing {
        Mid mid = new Mid();
    }

    /** A type a field writes with an adapter of its own: the locator must not descend into it. */
    static class Hex {
        int value = 0;
    }

    static class HexAdapter extends TypeAdapter<Hex> {
        @Override
        public void write(JsonWriter out, Hex value) throws IOException {
            out.value(value.value);
        }

        @Override
        public Hex read(JsonReader in) throws IOException {
            Hex hex = new Hex();
            hex.value = in.nextInt();
            return hex;
        }
    }

    static class AdaptedHolder {
        @JsonAdapter(HexAdapter.class)
        Hex color = new Hex();

        Host section = new Host();
    }

    static class TransientHolder {
        transient Server cache = new Server();

        Host section = new Host();
    }

    /** A class whose only field is exposed, as the configuration of {@link ExposedReadHolder}. */
    static class ExposedServer {
        @Expose
        int port = 0;
    }

    /** A field Gson does not read, because of {@code excludeFieldsWithoutExposeAnnotation()}. */
    static class ExposedReadHolder {
        @Expose(deserialize = false)
        Contract ignored = null;

        @Expose
        ExposedServer section = new ExposedServer();
    }

    /** A field an exclusion strategy of the developer does not read. */
    static class StrategyHolder {
        Contract excluded = null;

        Host section = new Host();
    }

    /** A field Gson does not read, because of the version it is configured with. */
    static class VersionedHolder {
        @Until(1.0)
        Contract legacy = null;

        Host section = new Host();
    }

    /** A transient field that is a key, because only the static fields are excluded. */
    static class TransientKeyHolder {
        transient Server cache = new Server();
    }

    /** A field Gson does not write, because of {@code excludeFieldsWithoutExposeAnnotation()}. */
    static class ExposedWriteHolder {
        @Expose(serialize = false)
        Failing ignored = new Failing(2);

        @Expose
        Failing written = new Failing(2);
    }

    static class ServerMap {
        Map<String, Server> servers = new LinkedHashMap<>();
    }

    static class ServerArray {
        Server[] servers = new Server[0];
    }

    @Test
    void anAdaptedFieldDoesNotStealThePath() {
        Config source = config();
        source.set("color", 5);
        section(source, "section").set("port", "abc");

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().deserialize(source, AdaptedHolder.class));

        assertEquals(List.of("section", "port"), error.getConfigPath());
    }

    @Test
    void aTransientFieldDoesNotStealThePath() {
        Config source = config();
        source.set("cache", "abc");
        section(source, "section").set("port", "abc");

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().deserialize(source, TransientHolder.class));

        assertEquals(List.of("section", "port"), error.getConfigPath());
    }

    /** One bad read, whose path must be the same from any thread. */
    private record BadRead(Config source, Class<?> type, List<Object> path) {
    }

    /** Bad reads of several classes, one description per class, all at once. */
    private static List<BadRead> badReads() {
        List<BadRead> reads = new ArrayList<>();
        for (Class<?> type : List.of(InterfaceHolder.class, AbstractHolder.class,
                NoDefaultConstructorHolder.class)) {
            Config source = config();
            section(source, "inner").set("value", 1);
            reads.add(new BadRead(source, type, List.of("inner")));
        }
        Config section = config();
        section(section, "section").set("port", "abc");
        reads.add(new BadRead(section, SectionHolder.class, List.of("section", "port")));

        Config list = config();
        List<Object> servers = new ArrayList<>();
        Config first = list.createSubConfig();
        first.set("port", 1);
        Config second = list.createSubConfig();
        second.set("port", "abc");
        servers.add(first);
        servers.add(second);
        list.set("servers", servers);
        reads.add(new BadRead(list, ServerListHolder.class, List.of("servers", 1, "port")));

        Config level = config();
        level.set("level", "unknown");
        reads.add(new BadRead(level, LevelHolder.class, List.of("level")));

        Config date = TomlFormat.instance().createConfig();
        date.set("date", LocalDate.of(2026, 12, 27));
        reads.add(new BadRead(date, DateHolder.class, List.of("date")));

        Config map = config();
        Config configs = map.createSubConfig();
        Config entry = configs.createSubConfig();
        entry.set("port", "abc");
        configs.set("a", entry);
        map.set("servers", configs);
        reads.add(new BadRead(map, ServerMap.class, List.of("servers", "a", "port")));

        Config array = config();
        Config arraySection = array.createSubConfig();
        arraySection.set("port", 1);
        Config badArray = array.createSubConfig();
        badArray.set("port", "abc");
        array.set("servers", List.of(arraySection, badArray));
        reads.add(new BadRead(array, ServerArray.class, List.of("servers", 1, "port")));

        Config adapted = config();
        adapted.set("color", 5);
        section(adapted, "section").set("port", "abc");
        reads.add(new BadRead(adapted, AdaptedHolder.class, List.of("section", "port")));

        Config transient_ = config();
        transient_.set("cache", "abc");
        section(transient_, "section").set("port", "abc");
        reads.add(new BadRead(transient_, TransientHolder.class,
                List.of("section", "port")));
        return reads;
    }

    @Test
    void everyThreadFindsTheSamePath() throws Exception {
        GsonSerdeEngine engine = engine();
        List<BadRead> reads = badReads();
        int threads = 16;
        int rounds = 150;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (int thread = 0; thread < threads; thread++) {
                int offset = thread;
                futures.add(pool.submit(() -> {
                    for (int round = 0; round < rounds; round++) {
                        BadRead read = reads.get((offset + round) % reads.size());
                        SerdeException error = assertThrows(SerdeException.class,
                                () -> engine.deserialize(read.source(), read.type()));
                        assertEquals(read.path(), error.getConfigPath(),
                                "the path of " + read.type().getSimpleName() + " found by thread "
                                        + offset);
                    }
                    return null;
                }));
            }
            for (Future<?> future : futures) {
                future.get();
            }
        } finally {
            pool.shutdown();
        }
    }

    @Test
    void aFieldExcludedOnReadDoesNotStealThePath() {
        GsonSerdeEngine engine = GsonSerdeEngine.of(
                new GsonBuilder().excludeFieldsWithoutExposeAnnotation().create());
        Config source = config();
        section(source, "ignored").set("port", "abc");
        section(source, "section").set("port", "abc");

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine.deserialize(source, ExposedReadHolder.class));

        assertEquals(List.of("section", "port"), error.getConfigPath());
    }

    @Test
    void aFieldSkippedByAnExclusionStrategyDoesNotStealThePath() {
        ExclusionStrategy skipsExcluded = new ExclusionStrategy() {
            @Override
            public boolean shouldSkipField(FieldAttributes field) {
                return field.getName().equals("excluded");
            }

            @Override
            public boolean shouldSkipClass(Class<?> type) {
                return false;
            }
        };
        GsonSerdeEngine engine = GsonSerdeEngine.of(new GsonBuilder()
                .addDeserializationExclusionStrategy(skipsExcluded)
                .create());
        Config source = config();
        section(source, "excluded").set("port", "abc");
        section(source, "section").set("port", "abc");

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine.deserialize(source, StrategyHolder.class));

        assertEquals(List.of("section", "port"), error.getConfigPath());
    }

    @Test
    void aFieldOutOfTheVersionDoesNotStealThePath() {
        GsonSerdeEngine engine = GsonSerdeEngine.of(new GsonBuilder().setVersion(2.0).create());
        Config source = config();
        section(source, "legacy").set("port", "abc");
        section(source, "section").set("port", "abc");

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine.deserialize(source, VersionedHolder.class));

        assertEquals(List.of("section", "port"), error.getConfigPath());
    }

    @Test
    void aTransientFieldGsonReadsIsAKey() {
        GsonSerdeEngine engine = GsonSerdeEngine.of(new GsonBuilder()
                .excludeFieldsWithModifiers(Modifier.STATIC)
                .create());
        Config source = config();
        section(source, "cache").set("port", "abc");

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine.deserialize(source, TransientKeyHolder.class));

        assertEquals(List.of("cache", "port"), error.getConfigPath());
    }

    @Test
    void aFieldExcludedOnWriteDoesNotStealThePath() {
        GsonSerdeEngine engine = GsonSerdeEngine.of(new GsonBuilder()
                .excludeFieldsWithoutExposeAnnotation()
                .registerTypeAdapter(Failing.class, failingAdapter())
                .create());

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine.serializeFields(new ExposedWriteHolder(),
                        JsonFormat.fancyInstance()::createConfig));

        assertEquals(List.of("written"), error.getConfigPath());
    }

    @Test
    void anErrorInAMapCarriesTheKey() {
        Config source = config();
        Config servers = source.createSubConfig();
        Config first = servers.createSubConfig();
        first.set("port", "abc");
        servers.set("a", first);
        source.set("servers", servers);

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().deserialize(source, ServerMap.class));

        assertEquals(List.of("servers", "a", "port"), error.getConfigPath());
    }

    @Test
    void anErrorInAnArrayCarriesTheIndex() {
        Config source = config();
        List<Object> servers = new ArrayList<>();
        Config first = source.createSubConfig();
        first.set("port", 1);
        Config second = source.createSubConfig();
        second.set("port", "abc");
        servers.add(first);
        servers.add(second);
        source.set("servers", servers);

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().deserialize(source, ServerArray.class));

        assertEquals(List.of("servers", 1, "port"), error.getConfigPath());
    }

    @Test
    void theJavaNameOfARenamedConstantIsRefused() {
        Config source = config();
        source.set("level", "LOW");

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().deserialize(source, LevelHolder.class));

        assertEquals(List.of("level"), error.getConfigPath());
        assertCause(error, JsonSyntaxException.class, "Unknown constant \"LOW\"");
    }

    @Test
    void anErrorInAMapOnWriteCarriesTheKey() {
        GsonSerdeEngine engine = failingEngine();
        FailingMapHolder source = new FailingMapHolder();
        source.entries.put("a", new Failing(2));

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine.serializeFields(source, JsonFormat.fancyInstance()::createConfig));

        assertEquals(List.of("entries", "a"), error.getConfigPath());
    }

    @Test
    void anErrorInAListOnWriteCarriesTheIndex() {
        GsonSerdeEngine engine = failingEngine();
        FailingListHolder source = new FailingListHolder();
        source.entries.add(new Failing(1));
        source.entries.add(new Failing(2));

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine.serializeFields(source, JsonFormat.fancyInstance()::createConfig));

        assertEquals(List.of("entries", 1), error.getConfigPath());
    }

    @Test
    void anErrorInAnArrayOnWriteCarriesTheIndex() {
        GsonSerdeEngine engine = failingEngine();
        FailingArrayHolder source = new FailingArrayHolder();
        source.entries = new Failing[] {new Failing(1), new Failing(2)};

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine.serializeFields(source, JsonFormat.fancyInstance()::createConfig));

        assertEquals(List.of("entries", 1), error.getConfigPath());
    }

    @Test
    void anErrorAfterAValidMemberOfAMapOnWriteCarriesTheKey() {
        GsonSerdeEngine engine = failingEngine();
        MixedMap source = new MixedMap();
        source.entries.put("ok", "fine");
        source.entries.put("bad", new Failing(2));

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine.serializeFields(source, JsonFormat.fancyInstance()::createConfig));

        assertEquals(List.of("entries", "bad"), error.getConfigPath());
    }

    @Test
    void anErrorAfterAValidElementOfAListOnWriteCarriesTheIndex() {
        GsonSerdeEngine engine = failingEngine();
        MixedList source = new MixedList();
        source.entries.add("fine");
        source.entries.add(new Failing(2));

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine.serializeFields(source, JsonFormat.fancyInstance()::createConfig));

        assertEquals(List.of("entries", 1), error.getConfigPath());
    }

    @Test
    void anErrorAfterAValidElementOfAnArrayOnWriteCarriesTheIndex() {
        GsonSerdeEngine engine = failingEngine();
        MixedArray source = new MixedArray();
        source.entries = new Object[] {"fine", new Failing(2)};

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine.serializeFields(source, JsonFormat.fancyInstance()::createConfig));

        assertEquals(List.of("entries", 1), error.getConfigPath());
    }

    @Test
    void anErrorAfterAValidFieldOnWriteCarriesTheKey() {
        GsonSerdeEngine engine = failingEngine();

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine.serializeFields(new MixedFields(),
                        JsonFormat.fancyInstance()::createConfig));

        assertEquals(List.of("bad"), error.getConfigPath());
    }

    @Test
    void anErrorAfterAValidMemberOfAMapOnReadCarriesTheKey() {
        Config source = config();
        Config servers = source.createSubConfig();
        Config first = servers.createSubConfig();
        first.set("port", 1);
        servers.set("a", first);
        Config second = servers.createSubConfig();
        second.set("port", "abc");
        servers.set("b", second);
        source.set("servers", servers);

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().deserialize(source, ServerMap.class));

        assertEquals(List.of("servers", "b", "port"), error.getConfigPath());
    }

    @Test
    void anErrorDeeperThanTheDescentKeepsThePathItReached() {
        GsonSerdeEngine engine = failingEngine();
        Chained head = new Chained();
        Chained current = head;
        for (int index = 0; index < 30; index++) {
            current.next = new Chained();
            current = current.next;
        }
        current.bad = new Failing(1);

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine.serializeFields(head, JsonFormat.fancyInstance()::createConfig));

        assertEquals(24, error.getConfigPath().size(),
                "the descent keeps the path it reached: " + error.getConfigPath());
    }

    @Test
    void aClassTheDescriberRefusesStillGivesThePathOfItsError() {
        GsonSerdeEngine engine = failingEngine();

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine.serializeFields(new RefusedWrite(1),
                        JsonFormat.fancyInstance()::createConfig));

        assertEquals(List.of("bad"), error.getConfigPath());
    }

    @Test
    void aClassTheDescriberRefusesGivesThePathOfItsErrorOnRead() {
        Config source = config();
        source.set("port", 1);
        Config server = section(source, "server");
        server.set("port", "abc");

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().deserialize(source, RefusedRead.class));

        assertEquals(List.of("server", "port"), error.getConfigPath());
    }

    @Test
    void anErrorOfTheEngineIsNotWrappedTwice() {
        GsonSerdeEngine engine = GsonSerdeEngine.of(new GsonBuilder()
                .registerTypeAdapter(Own.class, new OwnAdapter())
                .create());

        SerdeException onWrite = assertThrows(SerdeException.class,
                () -> engine.serialize(new Own(1), JsonFormat.fancyInstance()::createConfig));
        SerdeException onRead = assertThrows(SerdeException.class,
                () -> engine.deserialize(1, Own.class));

        assertEquals("the error of the developer", onWrite.getMessage());
        assertEquals("the error of the developer", onRead.getMessage());
    }

    @Test
    @SuppressWarnings({ "unchecked", "rawtypes" })
    void onlyARecordCanBeReadIntoARecord() {
        // the bound of the signature makes the case unreachable from typed code: the guard is a
        // defensive check, proven with a raw cast
        Class<? extends Record> notARecord = (Class) SectionHolder.class;

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> engine().deserializeToRecord(config(), notARecord));

        assertTrue(error.getMessage().contains("not the class of a record"), error.getMessage());
    }

    /** An engine whose adapter refuses one value of {@link Failing}, and writes the others. */
    private static GsonSerdeEngine failingEngine() {
        return GsonSerdeEngine.of(new GsonBuilder()
                .registerTypeAdapter(Failing.class, failingAdapter())
                .create());
    }

    /** An adapter that refuses the value {@code new Failing(2)}, and writes the others. */
    private static TypeAdapter<Failing> failingAdapter() {
        return new TypeAdapter<>() {
            @Override
            public void write(JsonWriter out, Failing value) throws IOException {
                if (value.value() == 2) {
                    throw new IllegalStateException("this value cannot be written");
                }
                out.value(value.value());
            }

            @Override
            public Failing read(JsonReader in) throws IOException {
                return new Failing(in.nextInt());
            }
        };
    }

    /** A type whose adapter raises an error of the engine itself. */
    record Own(int value) {
    }

    static class OwnAdapter extends TypeAdapter<Own> {
        @Override
        public void write(JsonWriter out, Own value) {
            throw new SerdeException("the error of the developer");
        }

        @Override
        public Own read(JsonReader in) {
            throw new SerdeException("the error of the developer");
        }
    }

    static class FailingMapHolder {
        Map<String, Failing> entries = new LinkedHashMap<>();
    }

    static class FailingListHolder {
        List<Failing> entries = new ArrayList<>();
    }

    static class FailingArrayHolder {
        Failing[] entries = new Failing[0];
    }

    /**
     * Pins the error of Gson for a value that is not of the type of the field. Both bounds wrap a
     * {@code NumberFormatException} in a {@code JsonSyntaxException}, but the text of the inner
     * error differs: {@code For input string: "abc"} at 2.10.1, and
     * {@code Expected an int but was abc at path ...} at 2.15.0. The message of the value is
     * therefore checked on the deepest cause.
     *
     * @param error the error of the engine
     * @param value the value Gson refused
     */
    private static void assertNotANumber(SerdeException error, String value) {
        assertCause(error, JsonSyntaxException.class, value);
        Throwable deepest = error.getCause();
        while (deepest.getCause() != null) {
            deepest = deepest.getCause();
        }
        assertEquals(NumberFormatException.class, deepest.getClass(),
                "unexpected cause: " + deepest);
        assertTrue(deepest.getMessage().contains(value), deepest.getMessage());
    }

    /**
     * Pins the exception of Gson that the engine carried, and its message: an error of the engine
     * has to be the error of the conversion, not any runtime failure of the module.
     *
     * @param error   the error of the engine
     * @param type    the class of the expected cause
     * @param message a part of the expected message of the cause
     */
    private static void assertCause(SerdeException error, Class<? extends Throwable> type,
                                    String message) {
        Throwable cause = error.getCause();
        assertNotNull(cause, "the cause of " + error.getMessage() + " is null");
        assertEquals(type, cause.getClass(), "unexpected cause: " + cause);
        assertTrue(cause.getMessage().contains(message), cause.getMessage());
    }
}
