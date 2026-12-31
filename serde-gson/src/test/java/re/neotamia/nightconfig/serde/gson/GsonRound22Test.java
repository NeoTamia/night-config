package re.neotamia.nightconfig.serde.gson;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSerializer;
import com.google.gson.TypeAdapter;
import com.google.gson.TypeAdapterFactory;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.concurrent.StampedConfig;
import re.neotamia.nightconfig.core.concurrent.SynchronizedConfig;
import re.neotamia.nightconfig.core.serde.SerdeException;

import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.Type;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GsonRound22Test {

    static class Cow {
        CopyOnWriteArrayList<Object> list;
    }

    static class Wrapped {
        Object any;
    }

    static class WithHandles {
        Set<GsonConversionTest.AdaptedHandle> handles;
    }

    static class WithConfig {
        Config section;
    }

    static class WithComments {
        CommentedConfig section;
    }

    static class Shape {
    }

    static class Circle extends Shape {
        double radius = Double.NaN;
    }

    static class Drawing {
        Shape shape = new Circle();
        double bad = Double.NaN;
    }

    @Test
    void replacesElementsInACopyOnWriteList() {
        Config source = Config.inMemory();
        source.set("list", List.of(section("a", 1), section("a", 2)));
        Cow read = engine().deserialize(source, Cow.class);

        assertEquals(2, read.list.size());
        assertEquals(1, assertInstanceOf(Config.class, read.list.get(0)).getInt("a"));
        assertEquals(2, assertInstanceOf(Config.class, read.list.get(1)).getInt("a"));
    }

    @Test
    void walksAValueReadThroughADelegatingFactory() {
        Gson gson = new GsonBuilder().registerTypeAdapterFactory(new TypeAdapterFactory() {
            @Override
            public <T> TypeAdapter<T> create(Gson instance, TypeToken<T> type) {
                if (type.getRawType() != Wrapped.class) {
                    return null;
                }
                TypeAdapter<T> delegate = instance.getDelegateAdapter(this, type);
                return new TypeAdapter<>() {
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
        }).create();

        Wrapped read = GsonSerdeEngine.of(gson).deserialize(section("any.a", 1), Wrapped.class);

        assertEquals(1, assertInstanceOf(Config.class, read.any).getInt("a"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void leavesAdapterBuiltSetElementsAlone(boolean directAdapter) {
        GsonConversionTest.SharedRegistry registry = new GsonConversionTest.SharedRegistry();
        registry.head = new GsonConversionTest.ChainNode();
        GsonConversionTest.ChainNode tail = registry.head;
        for (int i = 0; i < 600; i++) {
            tail.next = new GsonConversionTest.ChainNode();
            tail = tail.next;
        }
        GsonBuilder builder = new GsonBuilder();
        if (directAdapter) {
            builder.registerTypeAdapter(GsonConversionTest.AdaptedHandle.class,
                    new TypeAdapter<GsonConversionTest.AdaptedHandle>() {
                        @Override
                        public void write(JsonWriter out, GsonConversionTest.AdaptedHandle value)
                                throws IOException {
                            out.value(value.name);
                        }

                        @Override
                        public GsonConversionTest.AdaptedHandle read(JsonReader in)
                                throws IOException {
                            return new GsonConversionTest.AdaptedHandle(in.nextString(), registry);
                        }
                    });
        } else {
            builder.registerTypeAdapter(GsonConversionTest.AdaptedHandle.class,
                    (JsonDeserializer<GsonConversionTest.AdaptedHandle>) (json, type, context) ->
                            new GsonConversionTest.AdaptedHandle(json.getAsString(), registry));
        }

        WithHandles read = GsonSerdeEngine.of(builder.create()).deserialize(
                section("handles", List.of("spawn")), WithHandles.class);

        assertEquals(1, read.handles.size());
        GsonConversionTest.AdaptedHandle handle = read.handles.iterator().next();
        assertEquals("spawn", handle.name);
        assertSame(registry, handle.registry);
    }

    @Test
    void honorsARegisteredConfigDeserializer() {
        Config custom = section("custom", true);
        Gson gson = new GsonBuilder().registerTypeAdapter(Config.class,
                (JsonDeserializer<Config>) (json, type, context) -> custom).create();

        WithConfig read = GsonSerdeEngine.of(gson).deserialize(section("section.a", 1),
                WithConfig.class);

        assertSame(custom, read.section);
    }

    @Test
    void leavesSectionWritingToTheEngineForAReadOnlyConfigAdapter() {
        Gson gson = new GsonBuilder().registerTypeAdapter(Config.class,
                (JsonDeserializer<Config>) (json, type, context) -> section("custom", true))
                .create();
        WithConfig model = new WithConfig();
        model.section = section("a", 1);

        Config written = (Config) GsonSerdeEngine.of(gson).serialize(model, Config::inMemory);

        assertEquals(1, written.getInt("section.a"));
    }

    @Test
    void honorsARegisteredConfigSerializer() {
        Gson gson = new GsonBuilder().registerTypeHierarchyAdapter(UnmodifiableConfig.class,
                (JsonSerializer<UnmodifiableConfig>) (value, type, context) ->
                        new JsonPrimitive("CUSTOM")).create();
        WithConfig model = new WithConfig();
        model.section = section("a", 1);

        Config written = (Config) GsonSerdeEngine.of(gson).serialize(model, Config::inMemory);

        assertEquals("CUSTOM", written.get("section"));
    }

    @Test
    void honorsAnExactConfigSerializerForADeclaredConfigField() {
        Gson gson = new GsonBuilder().registerTypeAdapter(Config.class,
                (JsonSerializer<Config>) (value, type, context) ->
                        new JsonPrimitive("CUSTOM")).create();
        WithConfig model = new WithConfig();
        model.section = section("a", 1);

        Config written = (Config) GsonSerdeEngine.of(gson).serialize(model, Config::inMemory);

        assertEquals("CUSTOM", written.get("section"));
    }

    @Test
    void buildsACommentedConfigForACommentedField() {
        WithComments read = engine().deserialize(section("section.a", 1), WithComments.class);

        assertEquals(1, read.section.getInt("a"));
    }

    static class WithConcreteConfig {
        SynchronizedConfig section;
    }

    @Test
    void writesAConfigWithInaccessibleImplementationFields() {
        WithComments model = new WithComments();
        model.section = new StampedConfig();
        model.section.set("a", 1);

        Config written = (Config) engine().serialize(model, Config::inMemory);

        assertEquals(1, written.getInt("section.a"));
    }

    @Test
    void reportsAnUnsupportedConcreteConfigTypeAtItsPath() {
        SerdeException error = assertThrows(SerdeException.class, () ->
                engine().deserialize(section("section.a", 1), WithConcreteConfig.class));

        assertEquals(List.of("section"), error.getConfigPath());
        assertTrue(error.getMessage().contains("SynchronizedConfig"), error.getMessage());
        assertTrue(error.getMessage().contains("Cannot build a configuration of type"),
                error.getMessage());
    }

    @Test
    void findsTheFailingFieldWhenTheSubtypeHasAnAdaptedDeclaration() {
        Gson gson = new GsonBuilder().registerTypeAdapter(Shape.class,
                (JsonSerializer<Shape>) (value, type, context) -> new JsonPrimitive("shape"))
                .create();

        SerdeException error = assertThrows(SerdeException.class,
                () -> GsonSerdeEngine.of(gson).serialize(new Drawing(), Config::inMemory));

        assertEquals(List.of("bad"), error.getConfigPath());
    }

    @Test
    void reportsANonSectionConfigFieldAtItsPath() {
        SerdeException error = assertThrows(SerdeException.class, () ->
                engine().deserialize(section("section", 5), WithConfig.class));

        assertEquals(List.of("section"), error.getConfigPath());
    }

    @Test
    void leavesDoNotEnterTheIdentitySet() throws ReflectiveOperationException {
        Method convert = UntypedValues.class.getDeclaredMethod("convert", Object.class,
                Type.class, Map.class, Set.class, Set.class, int.class, JsonElement.class,
                UntypedValues.Members.class);
        convert.setAccessible(true);
        Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Object leaf : List.of("text", 123, 1.5, 'x', true)) {
            assertSame(leaf, convert.invoke(null, leaf, leaf.getClass(), Map.of(), visited,
                    Set.of(), 0, null, null));
        }
        assertTrue(visited.isEmpty(), "scalar leaves cannot introduce cycles");
    }

    private static GsonSerdeEngine engine() {
        return GsonSerdeEngine.of(new Gson());
    }

    private static Config section(String key, Object value) {
        Config config = Config.inMemory();
        config.set(key, value);
        return config;
    }
}
