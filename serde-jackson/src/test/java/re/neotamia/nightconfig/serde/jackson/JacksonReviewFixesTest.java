package re.neotamia.nightconfig.serde.jackson;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.KeyEntry;
import re.neotamia.nightconfig.core.serde.ObjectSerializer;
import re.neotamia.nightconfig.core.serde.SerdeException;
import re.neotamia.nightconfig.core.serde.TypeKeys;
import re.neotamia.nightconfig.serde.testkit.model.Point;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The defects found by the review of Phase 6: the order of the accessors of a record, the arrays of
 * bytes, the range of a byte, the names of the constants, the ignored properties of a class, the
 * read into an existing record, the bytes of an untyped target, the duplicated keys and the paths
 * of a cycle.
 */
class JacksonReviewFixesTest {

    private final JacksonSerdeEngine engine = JacksonSerdeEngine.of(JsonMapper.builder().build());

    private static List<String> keys(UnmodifiableConfig config) {
        List<String> keys = new ArrayList<>();
        config.entrySet().forEach(entry -> keys.add(entry.getKey()));
        return keys;
    }

    private static List<String> describedKeys(TypeKeys keys) {
        return ((TypeKeys.Section) keys).entries().stream().map(KeyEntry::key).toList();
    }

    public static final class Settings {
        public int value = 1;

        @Override
        public boolean equals(Object other) {
            return other instanceof Settings settings && settings.value == value;
        }

        @Override
        public int hashCode() {
            return value;
        }
    }

    public record Rec(String name, Settings settings, boolean isolated, int getter, int port) {
    }

    public record EnRec(String name, boolean isEnabled, int port) {
    }

    @Test
    void theComponentsOfARecordAreWrittenInDeclarationOrder() {
        Rec rec = new Rec("n", new Settings(), true, 2, 3);
        EnRec enRec = new EnRec("n", true, 3);

        assertEquals(List.of("name", "settings", "isolated", "getter", "port"),
                keys(engine.serializeFields(rec, Config::inMemory)));
        assertEquals(List.of("name", "isEnabled", "port"),
                keys(engine.serializeFields(enRec, Config::inMemory)));
        assertEquals(List.of("name", "settings", "isolated", "getter", "port"),
                describedKeys(engine.describe(Rec.class)));
        assertEquals(List.of("name", "isEnabled", "port"),
                describedKeys(engine.describe(EnRec.class)));
        assertEquals(rec, engine.deserialize(engine.serializeFields(rec, Config::inMemory),
                Rec.class));
    }

    public static final class Bytes {
        public byte[] data = {1, -2, 3};
    }

    @Test
    void anArrayOfBytesIsWrittenAsAListOfBytesAndReadBack() {
        Config expected = Config.inMemory();
        ObjectSerializer.standard().serializeFields(new Bytes(), expected);
        Config written = engine.serializeFields(new Bytes(), Config::inMemory);

        assertEquals(expected.<Object>get(List.of("data")), written.get(List.of("data")));
        assertEquals(List.of((byte) 1, (byte) -2, (byte) 3), written.get(List.of("data")));
        assertArrayEquals(new byte[] {1, -2, 3},
                engine.<Bytes>deserialize(written, Bytes.class).data);
    }

    public static final class Small {
        public byte b;
        public Byte boxed;
    }

    @Test
    void aNumberOutOfTheRangeOfAByteIsRefused() {
        for (String key : List.of("b", "boxed")) {
            for (Object value : List.of(200, -129, 300L)) {
                Config source = Config.inMemory();
                source.set(List.of(key), value);

                SerdeException error = assertThrows(SerdeException.class,
                        () -> engine.deserialize(source, Small.class), key + " " + value);
                assertEquals(List.of(key), error.getConfigPath());
            }
        }
        Config valid = Config.inMemory();
        valid.set(List.of("b"), 127);
        valid.set(List.of("boxed"), (byte) -128);
        Small read = engine.deserialize(valid, Small.class);
        assertEquals((byte) 127, read.b);
        assertEquals((byte) -128, read.boxed);
    }

    public enum Speed {
        FAST, SLOW;

        @Override
        public String toString() {
            return name().toLowerCase() + "!";
        }
    }

    public static final class Moving {
        public Speed speed = Speed.FAST;
    }

    @Test
    void aConstantIsWrittenAndReadByItsNameLikeTheDefaultEngine() {
        Config expected = Config.inMemory();
        ObjectSerializer.standard().serializeFields(new Moving(), expected);
        Config written = engine.serializeFields(new Moving(), Config::inMemory);

        assertEquals("FAST", written.get(List.of("speed")));
        expected.set(List.of("speed"), "SLOW");
        assertEquals(Speed.SLOW, engine.<Moving>deserialize(expected, Moving.class).speed);
        assertEquals("FAST", ((TypeKeys.EnumConstants) engine.describe(Speed.class))
                .writtenNames().get(Speed.FAST));
    }

    @JsonIgnoreProperties("hidden")
    public static final class IgnoredByClass {
        public int shown = 1;
        public int hidden = 2;
    }

    @Test
    void aPropertyIgnoredByItsClassIsSkipped() {
        TypeKeys.Section section = (TypeKeys.Section) engine.describe(IgnoredByClass.class);
        KeyEntry hidden = section.entries().stream().filter(e -> e.key().equals("hidden"))
                .findFirst().orElseThrow();

        assertEquals(KeyEntry.Skip.ALWAYS, hidden.readSkip());
        assertEquals(KeyEntry.Skip.ALWAYS, hidden.writeSkip());
        assertEquals(List.of("shown"), keys(engine.serializeFields(new IgnoredByClass(),
                Config::inMemory)));
    }

    @Test
    void aReadIntoAnExistingRecordIsRefused() {
        Config source = Config.inMemory();
        source.set(List.of("x"), 1);
        source.set(List.of("y"), 2);

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine.deserializeFields(source, new Point(0, 0)));
        assertTrue(error.getMessage().contains("record"), error.getMessage());
    }

    public static final class Untyped {
        public Map<String, Object> values = new LinkedHashMap<>();
        public Object any;
        public List<Object> list = new ArrayList<>();
    }

    @Test
    void aByteOfTheConfigurationStaysAByteInAnUntypedTarget() {
        Config source = Config.inMemory();
        Config values = source.createSubConfig();
        values.set(List.of("b"), (byte) 7);
        values.set(List.of("s"), (short) 8);
        source.set(List.of("values"), values);
        source.set(List.of("any"), (byte) 9);
        source.set(List.of("list"), List.of((byte) 1, 2));

        Untyped read = engine.deserialize(source, Untyped.class);

        assertInstanceOf(Byte.class, read.values.get("b"));
        assertInstanceOf(Short.class, read.values.get("s"));
        assertInstanceOf(Byte.class, read.any);
        assertEquals(List.of((byte) 1, 2), read.list);
    }

    public static final class TwoX {
        @JsonIgnore
        public int x = 1;

        @JsonProperty("x")
        public int other = 2;
    }

    @Test
    void aKeyIsDescribedOnceWhenAnIgnoredFieldSharesIt() {
        TypeKeys.Section section = (TypeKeys.Section) engine.describe(TwoX.class);

        assertEquals(1, section.entries().stream().filter(e -> e.key().equals("x")).count());
        KeyEntry x = section.entries().stream().filter(e -> e.key().equals("x")).findFirst()
                .orElseThrow();
        assertEquals("other", x.javaName());
        assertEquals(KeyEntry.Skip.NEVER, x.writeSkip());
    }

    public static final class ByteArray {
        public byte[] arr = {};
    }

    @Test
    void anElementOfAnArrayOfBytesOutOfItsRangeIsRefused() {
        Config source = Config.inMemory();
        source.set(List.of("arr"), List.of(1, 200));

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine.deserialize(source, ByteArray.class));

        assertEquals("arr", error.getConfigPath().get(0));
        Config valid = Config.inMemory();
        valid.set(List.of("arr"), List.of(1, (byte) -128, 127));
        assertArrayEquals(new byte[] {1, -128, 127},
                engine.<ByteArray>deserialize(valid, ByteArray.class).arr);
    }

    @Test
    void aTextIsNotReadIntoAByteNorIntoAnArrayOfBytes() {
        Config number = Config.inMemory();
        number.set(List.of("b"), "200");
        Config small = Config.inMemory();
        small.set(List.of("b"), "12");
        Config base64 = Config.inMemory();
        base64.set(List.of("arr"), "AQI=");

        assertEquals(List.of("b"), assertThrows(SerdeException.class,
                () -> engine.deserialize(number, Small.class)).getConfigPath());
        assertEquals(List.of("b"), assertThrows(SerdeException.class,
                () -> engine.deserialize(small, Small.class)).getConfigPath());
        assertEquals(List.of("arr"), assertThrows(SerdeException.class,
                () -> engine.deserialize(base64, ByteArray.class)).getConfigPath());
    }

    public static final class Chain {
        public Chain next;
    }

    @Test
    void aGraphNestedTooDeepIsAnError() {
        Chain root = new Chain();
        Chain current = root;
        for (int i = 0; i < 20_000; i++) {
            current.next = new Chain();
            current = current.next;
        }

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine.serializeFields(root, Config.inMemory()));

        assertTrue(error.getConfigPath().size() <= JacksonSerdeEngine.MAX_PATH,
                "path of " + error.getConfigPath().size() + " elements");
    }

    @Test
    void theBridgeIsNotSerializable() {
        assertThrows(java.io.NotSerializableException.class, () -> {
            try (java.io.ObjectOutputStream out = new java.io.ObjectOutputStream(
                    java.io.OutputStream.nullOutputStream())) {
                out.writeObject(JacksonNamingBridge.of(
                        re.neotamia.nightconfig.core.serde.NamingStrategy.KEBAB_CASE));
            }
        });
    }
}
