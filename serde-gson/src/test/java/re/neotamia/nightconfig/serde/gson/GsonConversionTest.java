package re.neotamia.nightconfig.serde.gson;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.TypeAdapter;
import com.google.gson.TypeAdapterFactory;
import com.google.gson.annotations.SerializedName;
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
import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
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

        assertThrows(SerdeException.class,
                () -> engine().serializeFields(source, TomlFormat.instance()::createConfig));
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

    private static List<String> keys(UnmodifiableConfig config) {
        List<String> keys = new ArrayList<>();
        for (UnmodifiableConfig.Entry entry : config.entrySet()) {
            keys.add(entry.getKey());
        }
        return keys;
    }
}
