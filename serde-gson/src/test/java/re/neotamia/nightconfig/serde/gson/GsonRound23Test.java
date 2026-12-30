package re.neotamia.nightconfig.serde.gson;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSerializer;
import com.google.gson.TypeAdapter;
import com.google.gson.TypeAdapterFactory;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.Config;

import java.io.IOException;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;

class GsonRound23Test {

    static class HoldsConfig {
        Config section;
    }

    static class Model {
        Object any;
    }

    static class HoldsHandles {
        GsonConversionTest.AdaptedHandle field;
        Set<GsonConversionTest.AdaptedHandle> set;
        List<GsonConversionTest.AdaptedHandle> list;
    }

    @Test
    void aGeneralWrappingFactoryKeepsConfigSectionWriting() {
        HoldsConfig model = new HoldsConfig();
        model.section = section("a", 1);

        Config written = (Config) wrappingEngine().serialize(model, Config::inMemory);

        assertEquals(1, written.getInt("section.a"));
    }

    @Test
    void aGeneralWrappingFactoryKeepsConfigSectionReading() {
        HoldsConfig read = wrappingEngine().deserialize(section("section.a", 1), HoldsConfig.class);

        assertEquals(1, read.section.getInt("a"));
    }

    @Test
    void aSerializerOnlyRegistrationLeavesTheReadWalkEnabled() {
        Gson gson = new GsonBuilder().registerTypeAdapter(Model.class,
                (JsonSerializer<Model>) (value, type, context) -> new JsonPrimitive("CUSTOM"))
                .create();

        Model model = GsonSerdeEngine.of(gson).deserialize(section("any.a", 1), Model.class);

        assertEquals(1, assertInstanceOf(Config.class, model.any).getInt("a"));
    }

    @Test
    void aSerializerOnlyConfigRegistrationStillReadsSections() {
        Gson gson = new GsonBuilder().registerTypeAdapter(Config.class,
                (JsonSerializer<Config>) (value, type, context) -> new JsonPrimitive("CUSTOM"))
                .create();

        HoldsConfig read = GsonSerdeEngine.of(gson).deserialize(
                section("section.a", 1), HoldsConfig.class);

        assertEquals(1, read.section.getInt("a"));
    }

    @Test
    void aHierarchyTypeAdapterOwnsItsResults() {
        HandleAdapter adapter = new HandleAdapter();
        Gson gson = new GsonBuilder()
                .registerTypeHierarchyAdapter(GsonConversionTest.AdaptedHandle.class, adapter)
                .create();

        assertAdapterOwnsResults(gson, adapter);
    }

    @Test
    void aFactoryReturningASharedAdapterOwnsItsResults() {
        HandleAdapter adapter = new HandleAdapter();
        Gson gson = new GsonBuilder().registerTypeAdapterFactory(new TypeAdapterFactory() {
            @Override
            @SuppressWarnings("unchecked")
            public <T> TypeAdapter<T> create(Gson instance, TypeToken<T> type) {
                return type.getRawType() == GsonConversionTest.AdaptedHandle.class
                        ? (TypeAdapter<T>) adapter : null;
            }
        }).create();

        assertAdapterOwnsResults(gson, adapter);
    }

    @Test
    void aSerializerAboveATypeAdapterKeepsItsReaderForHandles() {
        HandleAdapter adapter = new HandleAdapter();
        Gson gson = new GsonBuilder()
                .registerTypeAdapter(GsonConversionTest.AdaptedHandle.class, adapter)
                .registerTypeAdapter(GsonConversionTest.AdaptedHandle.class,
                        (JsonSerializer<GsonConversionTest.AdaptedHandle>) (value, type, context) ->
                                new JsonPrimitive(value.name))
                .create();

        assertAdapterOwnsResults(gson, adapter);
    }

    private static void assertAdapterOwnsResults(Gson gson, HandleAdapter adapter) {
        Config input = section("field", "field");
        input.set("set", List.of("set"));
        input.set("list", List.of("list"));

        HoldsHandles read = GsonSerdeEngine.of(gson).deserialize(input, HoldsHandles.class);

        assertEquals("field", read.field.name);
        assertEquals("set", read.set.iterator().next().name);
        assertEquals("list", read.list.get(0).name);
        assertSame(adapter.registry, read.field.registry);
        assertSame(adapter.registry, read.set.iterator().next().registry);
        assertSame(adapter.registry, read.list.get(0).registry);
    }

    private static GsonSerdeEngine wrappingEngine() {
        return GsonSerdeEngine.of(new GsonBuilder().registerTypeAdapterFactory(
                new TypeAdapterFactory() {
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
                                return delegate.read(in);
                            }
                        };
                    }
                }).create());
    }

    private static Config section(String key, Object value) {
        Config config = Config.inMemory();
        config.set(key, value);
        return config;
    }

    private static final class HandleAdapter extends TypeAdapter<GsonConversionTest.AdaptedHandle> {

        final GsonConversionTest.SharedRegistry registry = new GsonConversionTest.SharedRegistry();

        HandleAdapter() {
            registry.head = new GsonConversionTest.ChainNode();
            GsonConversionTest.ChainNode tail = registry.head;
            for (int i = 0; i < 600; i++) {
                tail.next = new GsonConversionTest.ChainNode();
                tail = tail.next;
            }
        }

        @Override
        public void write(JsonWriter out, GsonConversionTest.AdaptedHandle value)
                throws IOException {
            out.value(value.name);
        }

        @Override
        public GsonConversionTest.AdaptedHandle read(JsonReader in) throws IOException {
            return new GsonConversionTest.AdaptedHandle(in.nextString(), registry);
        }
    }
}
