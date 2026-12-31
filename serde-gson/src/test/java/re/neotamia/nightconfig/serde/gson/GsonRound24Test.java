package re.neotamia.nightconfig.serde.gson;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonElement;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSerializationContext;
import com.google.gson.JsonSerializer;
import com.google.gson.TypeAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.SerdeException;

import java.io.IOException;
import java.lang.reflect.Type;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GsonRound24Test {

    static class HoldsConfig {
        Config section;
    }

    static class HoldsView {
        UnmodifiableConfig section;
    }

    @Test
    void aSerializerAboveAConfigTypeAdapterKeepsItsReader() {
        Gson gson = new GsonBuilder().registerTypeAdapter(Config.class, new ConfigAdapter())
                .registerTypeAdapter(Config.class, serializer()).create();

        assertEquals(Boolean.TRUE, read(GsonSerdeEngine.of(gson)).section.<Boolean>get("custom"));
    }

    @Test
    void aDeserializerAboveAConfigTypeAdapterKeepsItsWriter() {
        Gson gson = new GsonBuilder().registerTypeAdapter(Config.class, new ConfigAdapter())
                .registerTypeAdapter(Config.class, deserializer()).create();

        assertEquals("TYPE-ADAPTER", write(GsonSerdeEngine.of(gson)).get("section"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void unavailableDirectionHonorsBothDirectionsOfATreeRegistration(boolean hierarchy) {
        GsonBuilder builder = new GsonBuilder();
        if (hierarchy) {
            builder.registerTypeHierarchyAdapter(Config.class, new ConfigTreeAdapter());
        } else {
            builder.registerTypeAdapter(Config.class, new ConfigTreeAdapter());
        }
        GsonSerdeEngine engine = withoutDirectionAccess(builder.create());

        assertEquals(Boolean.TRUE, read(engine).section.<Boolean>get("custom"));
        assertEquals("TREE", write(engine).get("section"));
    }

    @Test
    void unavailableDirectionUsesGsonForASerializerOnlyRegistration() {
        GsonSerdeEngine engine = withoutDirectionAccess(new GsonBuilder()
                .registerTypeAdapter(Config.class, serializer()).create());

        assertEquals("TREE", write(engine).get("section"));
        SerdeException error = assertThrows(SerdeException.class, () -> read(engine));
        assertTrue(error.getMessage().contains("Interfaces"), error.getMessage());
    }

    @Test
    void unavailableDirectionUsesGsonForADeserializerOnlyRegistration() {
        Gson gson = new GsonBuilder().registerTypeAdapter(Config.class, deserializer()).create();
        GsonSerdeEngine engine = withoutDirectionAccess(gson);

        assertEquals(Boolean.TRUE, read(engine).section.<Boolean>get("custom"));
        UnmodifiableConfig written = assertInstanceOf(UnmodifiableConfig.class,
                write(engine).get("section"));
        assertEquals(gson.toJsonTree(section("a", 1), Config.class).getAsJsonObject().size(),
                written.size());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void writesAnUnmodifiableViewAsASection(boolean commented) {
        Config config = commented ? CommentedConfig.inMemory() : Config.inMemory();
        HoldsView model = new HoldsView();
        model.section = config.unmodifiable();
        config.set("a", 1);

        Config written = (Config) GsonSerdeEngine.of(new Gson()).serialize(model, Config::inMemory);

        assertEquals(1, written.getInt("section.a"));
    }

    private static GsonSerdeEngine withoutDirectionAccess(Gson gson) {
        return new GsonSerdeEngine(gson, new GsonRegisteredAdapters(gson, null, null, null));
    }

    private static HoldsConfig read(GsonSerdeEngine engine) {
        return engine.deserialize(section("section.a", 1), HoldsConfig.class);
    }

    private static Config write(GsonSerdeEngine engine) {
        HoldsConfig model = new HoldsConfig();
        model.section = section("a", 1);
        return (Config) engine.serialize(model, Config::inMemory);
    }

    private static JsonSerializer<Config> serializer() {
        return new ConfigTreeAdapter()::serialize;
    }

    private static JsonDeserializer<Config> deserializer() {
        return new ConfigTreeAdapter()::deserialize;
    }

    private static Config section(String key, Object value) {
        Config config = Config.inMemory();
        config.set(key, value);
        return config;
    }

    private static final class ConfigTreeAdapter
            implements JsonSerializer<Config>, JsonDeserializer<Config> {

        @Override
        public JsonElement serialize(Config value, Type type, JsonSerializationContext context) {
            return new JsonPrimitive("TREE");
        }

        @Override
        public Config deserialize(JsonElement json, Type type, JsonDeserializationContext context) {
            return section("custom", true);
        }
    }

    private static final class ConfigAdapter extends TypeAdapter<Config> {

        @Override
        public void write(JsonWriter out, Config value) throws IOException {
            out.value("TYPE-ADAPTER");
        }

        @Override
        public Config read(JsonReader in) throws IOException {
            in.skipValue();
            return section("custom", true);
        }
    }
}
