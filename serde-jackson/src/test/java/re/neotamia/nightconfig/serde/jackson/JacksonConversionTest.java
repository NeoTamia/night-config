package re.neotamia.nightconfig.serde.jackson;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.ObjectSerializer;
import re.neotamia.nightconfig.core.serde.SerdeException;
import re.neotamia.nightconfig.json.JsonFormat;
import re.neotamia.nightconfig.serde.testkit.ConfigAssertions;
import re.neotamia.nightconfig.serde.testkit.model.Derived;
import re.neotamia.nightconfig.toml.TomlFormat;
import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The conversion with Jackson (contract engine-modules J1 to J4, J7).
 */
class JacksonConversionTest {

    private final JacksonSerdeEngine engine = JacksonSerdeEngine.of(JsonMapper.builder().build());

    private static List<String> keys(UnmodifiableConfig config) {
        List<String> keys = new ArrayList<>();
        config.entrySet().forEach(entry -> keys.add(entry.getKey()));
        return keys;
    }

    // ====== renames and modules (US4-2, US4-3) ======

    static final class Profile {
        @JsonProperty("display-name")
        public String displayName = "Steve";
    }

    @Test
    void aJsonPropertyRenamesTheKeyInBothDirections() {
        Config written = engine.serializeFields(new Profile(), Config::inMemory);
        assertEquals(List.of("display-name"), keys(written));

        written.set(List.of("display-name"), "Alex");
        Profile read = engine.deserialize(written, Profile.class);
        assertEquals("Alex", read.displayName);
    }

    record Color(int rgb) {
    }

    static final class Painted {
        public Color color = new Color(0x12ab34);
    }

    @Test
    void theSerializersOfAModuleAreUsedInBothDirections() {
        SimpleModule colors = new SimpleModule()
                .addSerializer(Color.class, new ValueSerializer<Color>() {
                    @Override
                    public void serialize(Color value, JsonGenerator gen,
                                          SerializationContext ctxt) {
                        gen.writeString(String.format("#%06x", value.rgb()));
                    }
                })
                .addDeserializer(Color.class, new ValueDeserializer<Color>() {
                    @Override
                    public Color deserialize(JsonParser p, DeserializationContext ctxt) {
                        return new Color(Integer.parseInt(p.getString().substring(1), 16));
                    }
                });
        JacksonSerdeEngine withColors = JacksonSerdeEngine.of(JsonMapper.builder()
                .addModule(colors).build());

        Config written = withColors.serializeFields(new Painted(), Config::inMemory);
        assertEquals("#12ab34", written.get(List.of("color")));

        written.set(List.of("color"), "#000001");
        assertEquals(new Color(1), withColors.<Painted>deserialize(written, Painted.class).color);
    }

    // ====== existing object (FR-018, J4) ======

    static final class Server {
        public String host = "localhost";
        public int port = 25565;
    }

    @Test
    void aReadIntoAnExistingObjectChangesOnlyTheKeysPresent() {
        Config partial = Config.inMemory();
        partial.set(List.of("port"), 8080);
        Server existing = new Server();
        existing.host = "example.org";

        engine.deserializeFields(partial, existing);

        assertEquals("example.org", existing.host);
        assertEquals(8080, existing.port);
    }

    // ====== numbers (FR-014, E10, E12, R15) ======

    public static final class Numbers {
        public int i = 1;
        public long l = 2L;
        public short s = 3;
        public byte b = 4;
        public float f = 5.5f;
        public double d = 6.5;
        public Short boxedShort = 7;
        public Byte boxedByte = 8;
        public BigInteger big = new BigInteger("123456789012345678901234567890");
        public BigDecimal decimal = new BigDecimal("1.25");
        public char c = 'x';

        @Override
        public boolean equals(Object other) {
            return other instanceof Numbers n && i == n.i && l == n.l && s == n.s && b == n.b
                    && f == n.f && d == n.d && Objects.equals(boxedShort, n.boxedShort)
                    && Objects.equals(boxedByte, n.boxedByte) && Objects.equals(big, n.big)
                    && Objects.equals(decimal, n.decimal) && c == n.c;
        }

        @Override
        public int hashCode() {
            return Objects.hash(i, l, s, b, f, d, big, decimal, c);
        }
    }

    @Test
    void theNumbersKeepTheirJavaType() {
        Config written = engine.serializeFields(new Numbers(), Config::inMemory);

        assertInstanceOf(Integer.class, written.get(List.of("i")));
        assertInstanceOf(Long.class, written.get(List.of("l")));
        assertInstanceOf(Short.class, written.get(List.of("s")));
        assertInstanceOf(Byte.class, written.get(List.of("b")));
        assertInstanceOf(Float.class, written.get(List.of("f")));
        assertInstanceOf(Double.class, written.get(List.of("d")));
        assertInstanceOf(Short.class, written.get(List.of("boxedShort")));
        assertInstanceOf(Byte.class, written.get(List.of("boxedByte")));
        assertEquals("123456789012345678901234567890", written.get(List.of("big")));
        assertEquals("1.25", written.get(List.of("decimal")));
        assertEquals("x", written.get(List.of("c")));

        assertEquals(new Numbers(), engine.deserialize(written, Numbers.class));
    }

    @Test
    void aByteIsWrittenLikeTheDefaultEngine() {
        Config expected = Config.inMemory();
        ObjectSerializer.standard().serializeFields(new Numbers(), expected);
        Config actual = engine.serializeFields(new Numbers(), Config::inMemory);

        assertEquals(expected.<Object>get(List.of("b")), actual.get(List.of("b")));
        assertEquals((byte) 9, engine.serialize((byte) 9, Config::inMemory));
    }

    static final class Untyped {
        public Map<String, Object> values = new LinkedHashMap<>();
    }

    @Test
    void anUntypedTargetReceivesTheNumbersOfTheConfiguration() {
        Config source = Config.inMemory();
        Config values = source.createSubConfig();
        values.set(List.of("int"), 1);
        values.set(List.of("long"), 10_000_000_000L);
        values.set(List.of("big"), new BigInteger("123456789012345678901234567890"));
        values.set(List.of("double"), 2.5);
        source.set(List.of("values"), values);

        Untyped read = engine.deserialize(source, Untyped.class);

        assertInstanceOf(Integer.class, read.values.get("int"));
        assertInstanceOf(Long.class, read.values.get("long"));
        assertInstanceOf(BigInteger.class, read.values.get("big"));
        assertInstanceOf(Double.class, read.values.get("double"));
    }

    static final class Count {
        public int count;
    }

    @Test
    void aDecimalTowardsAnIntegerIsRefusedEvenWhole() {
        for (double decimal : new double[] {3.0, 3.5}) {
            Config source = Config.inMemory();
            source.set(List.of("count"), decimal);

            SerdeException error = assertThrows(SerdeException.class,
                    () -> engine.deserialize(source, Count.class));
            assertEquals(List.of("count"), error.getConfigPath());
        }
    }

    static final class IntKeys {
        public Map<Integer, String> names = new LinkedHashMap<>(Map.of(1, "one"));
    }

    @Test
    void aDictionaryWithIntegerKeysIsWrittenWithTextKeys() {
        Config written = engine.serializeFields(new IntKeys(), Config::inMemory);

        assertEquals("one", written.get(List.of("names", "1")));
        assertEquals(Map.of(1, "one"), engine.<IntKeys>deserialize(written, IntKeys.class).names);
    }

    // ====== nulls (FR-013, E6) ======

    static final class WithNulls {
        public String absent = null;

        @JsonInclude(JsonInclude.Include.NON_NULL)
        public String omitted = null;
    }

    @Test
    void aNullFieldIsWrittenWhateverTheInclusionOfTheMapper() {
        ObjectMapper nonNull = JsonMapper.builder()
                .changeDefaultPropertyInclusion(inclusion ->
                        inclusion.withValueInclusion(JsonInclude.Include.NON_NULL))
                .build();
        JacksonSerdeEngine withNonNull = JacksonSerdeEngine.of(nonNull);

        Config written = withNonNull.serializeFields(new WithNulls(),
                JsonFormat.fancyInstance()::createConfig);

        assertTrue(written.contains(List.of("absent")));
        assertNull(written.get(List.of("absent")));
        assertFalse(written.contains(List.of("omitted")), "an explicit @JsonInclude is kept");
        // the mapper of the developer is not modified (J1)
        assertEquals("{}", nonNull.writeValueAsString(new WithNulls()));
        assertTrue(nonNull.isEnabled(DeserializationFeature.ACCEPT_FLOAT_AS_INT));
    }

    // ====== order (FR-016, J3, R7) ======

    @JsonPropertyOrder({"b", "a"})
    static final class Ordered {
        public int a = 1;
        public int b = 2;
    }

    @Test
    void theKeysFollowTheOrderOfTheDefaultEngineDespiteTheSortOfJackson() {
        Config expected = Config.inMemory();
        ObjectSerializer.standard().serializeFields(Derived.filled(), expected);
        Config actual = engine.serializeFields(Derived.filled(), Config::inMemory);

        assertEquals(keys(expected), keys(actual));
        ConfigAssertions.assertSameConfig(expected, actual);
    }

    @Test
    void anExplicitOrderIsRespected() {
        Config written = engine.serializeFields(new Ordered(), Config::inMemory);

        assertEquals(List.of("b", "a"), keys(written));
    }

    // ====== native dates (E2, R15) ======

    static final class Dated {
        public LocalDate date = LocalDate.of(2000, 1, 1);
    }

    @Test
    void aNativeDateOfTheConfigurationIsReadAsIs() {
        Config source = TomlFormat.newConfig();
        source.set(List.of("date"), LocalDate.of(2026, 12, 31));
        Config untyped = TomlFormat.newConfig();
        Config values = untyped.createSubConfig();
        values.set(List.of("when"), LocalDate.of(2026, 12, 31));
        untyped.set(List.of("values"), values);

        assertEquals(LocalDate.of(2026, 12, 31),
                engine.<Dated>deserialize(source, Dated.class).date);
        assertEquals(LocalDate.of(2026, 12, 31),
                engine.<Untyped>deserialize(untyped, Untyped.class).values.get("when"));
    }

    // ====== visibility (E5, J7) ======

    static final class Hidden {
        private int secret = 1;
        public int shown = 2;

        int secret() {
            return secret;
        }
    }

    @Test
    void aPrivateFieldWithoutAccessorIsNotAProperty() {
        Config written = engine.serializeFields(new Hidden(), Config::inMemory);

        assertEquals(List.of("shown"), keys(written));
        written.set(List.of("secret"), 5);
        assertEquals(1, engine.<Hidden>deserialize(written, Hidden.class).secret());
    }

    // ====== single values (S1) ======

    @Test
    void aScalarAndAListAreSerializedAsSuch() {
        assertEquals("x", engine.serialize("x", Config::inMemory));
        Object list = engine.serialize(List.of(new Server()), Config::inMemory);
        assertInstanceOf(ArrayList.class, list);
        assertInstanceOf(Config.class, ((List<?>) list).get(0));
        List<Server> read = engine.deserialize(list, new TypeReference<List<Server>>() {
        }.getType());
        assertEquals(25565, read.get(0).port);
    }
}
