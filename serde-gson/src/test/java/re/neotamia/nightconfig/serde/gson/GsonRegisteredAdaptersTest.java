package re.neotamia.nightconfig.serde.gson;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSerializer;
import com.google.gson.ReflectionAccessFilter;
import com.google.gson.TypeAdapter;
import com.google.gson.TypeAdapterFactory;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableConfig;

import java.io.IOException;
import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GsonRegisteredAdaptersTest {

    static class HoldsConfig {
        Config section;
    }

    static class Worker {
        Thread thread;
    }

    @Test
    void absentDelegateAccessKeepsGsonsWriteForADeserializerOnlyRegistration()
            throws ReflectiveOperationException {
        Gson gson = withConfigReader().create();
        Class<?> treeAdapter = gson.getAdapter(Config.class).getClass();
        Field serializer = treeAdapter.getDeclaredField("serializer");
        Field deserializer = treeAdapter.getDeclaredField("deserializer");
        assertTrue(serializer.trySetAccessible());
        assertTrue(deserializer.trySetAccessible());
        GsonSerdeEngine engine = new GsonSerdeEngine(gson,
                new GsonRegisteredAdapters(gson, serializer, deserializer, null));

        UnmodifiableConfig written = assertInstanceOf(UnmodifiableConfig.class,
                writeSection(engine));
        assertEquals(gson.toJsonTree(section("a", 1), Config.class).getAsJsonObject().size(),
                written.size());
        assertEquals("custom", readSection(engine).get("source"));
    }

    @Test
    void inaccessibleSerializerFieldKeepsGsonsCustomWriter() throws ReflectiveOperationException {
        Gson gson = withConfigReader().registerTypeAdapter(Config.class,
                (JsonSerializer<Config>) (value, type, context) -> new JsonPrimitive("written"))
                .create();
        Object adapter = gson.getAdapter(Config.class);
        Field serializer = adapter.getClass().getDeclaredField("serializer");
        assertFalse(serializer.canAccess(adapter));
        GsonSerdeEngine engine = new GsonSerdeEngine(gson,
                new GsonRegisteredAdapters(gson, serializer, null, null));

        assertEquals("written", writeSection(engine));
        assertEquals("custom", readSection(engine).get("source"));
    }

    @Test
    void theSectionWriterTakesOverWhenGsonsReadAdapterCannotBuildAWriteDelegate() {
        Gson gson = withConfigReader().addReflectionAccessFilter(type ->
                type == Config.class ? ReflectionAccessFilter.FilterResult.BLOCK_ALL
                        : ReflectionAccessFilter.FilterResult.INDECISIVE).create();
        GsonSerdeEngine engine = GsonSerdeEngine.of(gson);

        assertEquals(1, assertInstanceOf(UnmodifiableConfig.class, writeSection(engine))
                .getInt("a"));
        assertEquals("custom", readSection(engine).get("source"));
    }

    @Test
    void classificationDeclinesOwnershipWhenGsonCannotBuildAnAdapter() {
        Gson gson = new GsonBuilder()
                .addReflectionAccessFilter(type -> ReflectionAccessFilter.FilterResult.BLOCK_ALL)
                .create();

        assertFalse(new GsonRegisteredAdapters(gson).ownsRead(gson, Worker.class));
    }

    @Test
    void aSharedAdapterOwnsATypePlainGsonCannotReflectOn() {
        Worker worker = new Worker();
        worker.thread = new Thread();
        TypeAdapter<Worker> adapter = new TypeAdapter<>() {
            @Override
            public void write(JsonWriter out, Worker value) throws IOException {
                out.value("worker");
            }

            @Override
            public Worker read(JsonReader in) throws IOException {
                in.nextString();
                return worker;
            }
        };
        Gson gson = new GsonBuilder().registerTypeAdapter(Worker.class, adapter).create();

        assertTrue(new GsonRegisteredAdapters(gson).ownsRead(gson.newBuilder().create(),
                Worker.class));
        assertSame(worker, GsonSerdeEngine.of(gson).deserialize("worker", Worker.class));
    }

    static class FactoryModel {
        Object any;
    }

    @Test
    void aSettingsAwareFactoryCanChangeTheAdapterChainInTheDerivedGson() {
        TypeAdapter<FactoryModel> adapter = new TypeAdapter<>() {
            @Override
            public void write(JsonWriter out, FactoryModel value) throws IOException {
                out.value("factory");
            }

            @Override
            public FactoryModel read(JsonReader in) throws IOException {
                in.skipValue();
                FactoryModel result = new FactoryModel();
                result.any = new Gson().fromJson("{\"a\":1}", Object.class);
                return result;
            }
        };
        TypeAdapter<FactoryModel> wrapped = new GsonBuilder()
                .registerTypeAdapter(FactoryModel.class, adapter)
                .registerTypeAdapter(FactoryModel.class,
                        (JsonSerializer<FactoryModel>) (value, type, context) ->
                                new JsonPrimitive("wrapped"))
                .create().getAdapter(FactoryModel.class);
        Gson supplied = new GsonBuilder().registerTypeAdapterFactory(new TypeAdapterFactory() {
            @Override
            @SuppressWarnings("unchecked")
            public <T> TypeAdapter<T> create(Gson gson, TypeToken<T> type) {
                if (type.getRawType() == FactoryModel.class) {
                    return (TypeAdapter<T>) (gson.serializeNulls() ? wrapped : adapter);
                }
                return null;
            }
        }).create();

        FactoryModel read = GsonSerdeEngine.of(supplied).deserialize(
                section("any.a", 1), FactoryModel.class);

        assertEquals(1, assertInstanceOf(UnmodifiableConfig.class, read.any).getInt("a"));
    }

    static class ConfigDefault {
        Config section = Config.inMemory();
    }

    @Test
    void theSectionAdapterPreservesExplicitNullsInBothDirections() {
        GsonSerdeEngine engine = GsonSerdeEngine.of(new Gson());
        Config input = section("section", null);

        ConfigDefault read = engine.deserialize(input, ConfigDefault.class);
        Config written = (Config) engine.serialize(read, Config::inMemory);

        assertNull(read.section);
        assertTrue(written.contains("section"));
        assertNull(written.get("section"));
    }

    private static GsonBuilder withConfigReader() {
        return new GsonBuilder().registerTypeAdapter(Config.class,
                (JsonDeserializer<Config>) (json, type, context) -> section("source", "custom"));
    }

    private static Config readSection(GsonSerdeEngine engine) {
        return engine.<HoldsConfig>deserialize(section("section.a", 1), HoldsConfig.class).section;
    }

    private static Object writeSection(GsonSerdeEngine engine) {
        HoldsConfig model = new HoldsConfig();
        model.section = section("a", 1);
        return ((Config) engine.serialize(model, Config::inMemory)).get("section");
    }

    private static Config section(String key, Object value) {
        Config config = Config.inMemory();
        config.set(key, value);
        return config;
    }
}
