package re.neotamia.nightconfig.yaml;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.NullObject;

import re.neotamia.nightconfig.core.io.ParsingException;
import re.neotamia.nightconfig.core.io.WritingException;

import java.io.StringReader;
import java.io.StringWriter;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The values of the entries, as the writer that produces the events writes them: a number keeps its
 * kind, an enum its name, a string with line breaks its literal block, and a value the format does
 * not know is written as its text. A plain map is not a configuration: it carries no comment, and it
 * is written as a block mapping wherever it appears.
 *
 * @author NeoTamia
 */
public class YamlWriterValueTest {

    private static CommentedConfig read(String text) {
        return new YamlParser().parse(new StringReader(text));
    }

    private static String write(Config config) {
        StringWriter out = new StringWriter();
        new YamlWriter().write(config, out);
        return out.toString();
    }

    @Test
    public void testTheValuesOfTheEntriesKeepTheirKind() {
        CommentedConfig config = CommentedConfig.inMemory();
        config.set("integer", 1);
        config.set("long", 2L);
        config.set("double", 1.5);
        config.set("float", 2.5f);
        config.set("boolean", true);
        config.set("enum", java.time.DayOfWeek.MONDAY);
        config.set("multiline", "first\nsecond");
        config.set("date", LocalDate.of(2024, 1, 2));

        assertEquals("integer: 1\nlong: 2\ndouble: 1.5\nfloat: 2.5\nboolean: true\n"
                + "enum: MONDAY\nmultiline: |-\n  first\n  second\ndate: 2024-01-02\n", write(config));
    }

    @Test
    public void testAMapInsideAListIsWrittenAsABlockMapping() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("k", 1);
        CommentedConfig config = CommentedConfig.inMemory();
        config.set("m", List.of(map));

        assertEquals("m:\n  - k: 1\n", write(config));
    }

    /**
     * A plain map, or a list, holds any value: a null, a configuration without comments, another
     * plain map. Each one is written as the entry of a configuration would be, and read back.
     */
    @Test
    public void testTheValuesInsideAPlainMapOrAListAreWrittenAsAnyValue() {
        Config plain = Config.inMemory();
        plain.set("x", 1);
        Map<String, Object> inner = new LinkedHashMap<>();
        inner.put("y", 2);
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("config", plain);
        map.put("map", inner);
        map.put("none", null);
        // the object a configuration stores for a null value, as a map copied from one holds it
        map.put("nullObject", NullObject.NULL_OBJECT);
        CommentedConfig config = CommentedConfig.inMemory();
        config.set("m", map);
        config.set("l", java.util.Arrays.asList(1, null));
        config.set("c", plain);

        String written = write(config);

        assertEquals("m:\n  config:\n    x: 1\n  map:\n    y: 2\n  none: null\n"
                + "  nullObject: null\nl:\n  - 1\n  - null\nc:\n  x: 1\n", written);
        CommentedConfig read = read(written);
        assertEquals(1, read.<Integer>get("m.config.x"));
        assertEquals(2, read.<Integer>get("m.map.y"));
        assertEquals(java.util.Arrays.asList(1, null), read.get("l"));
        assertEquals(1, read.<Integer>get("c.x"));
    }

    /**
     * The values the representer of the engine knows, and that the writer of origin/dev wrote with
     * a {@code Dump}: a big number keeps its kind, an array and a set are collections, and the
     * special values of a floating point number have their YAML form.
     */
    private static void fillWithRepresentedValues(Config config) {
        config.set("bigint", new BigInteger("123456789012345678901234567890"));
        config.set("bigdec", new BigDecimal("1.50"));
        config.set("ints", new int[] {1, 2});
        config.set("bytes", new byte[] {1, 2, 3});
        config.set("set", new LinkedHashSet<>(List.of(1, 2)));
        config.set("nan", Double.NaN);
        config.set("inf", Double.POSITIVE_INFINITY);
        config.set("ninf", Double.NEGATIVE_INFINITY);
        config.set("fnan", Float.NaN);
        config.set("objs", new Object[] {"a", 1});
        config.set("list", List.of(Double.NaN, new LinkedHashSet<>(List.of("x"))));
    }

    /** What the writer of origin/dev wrote for {@link #fillWithRepresentedValues}. */
    private static final String REPRESENTED_VALUES = "bigint: 123456789012345678901234567890\n"
            + "bigdec: 1.50\n"
            + "ints:\n  - 1\n  - 2\n"
            + "bytes: !!binary |-\n  AQID\n"
            + "set: !!set\n  1: null\n  2: null\n"
            + "nan: .nan\n"
            + "inf: .inf\n"
            + "ninf: -.inf\n"
            + "fnan: .nan\n"
            + "objs:\n  - a\n  - 1\n"
            + "list:\n  - .nan\n  - !!set\n    x: null\n";

    @Test
    public void testAConfigWithoutCommentIsWrittenAsTheEngineDumpsIt() {
        Config config = Config.inMemory();
        fillWithRepresentedValues(config);

        assertEquals(REPRESENTED_VALUES, write(config));
    }

    /**
     * A value of a commented configuration is written so that the parser of the format reads it
     * back: the engine represents it when the node it builds carries a standard tag and reads back
     * as the same value, a number of the same kind or, for an array, a list of the same items;
     * otherwise it is written as its text, as origin/dev wrote it.
     */
    @Test
    public void testACommentedConfigWritesTheValuesSoThatTheyAreReadBack() {
        Object[][] cases = {
                // the value, what is written, what is read back
                {new LinkedHashSet<>(List.of(1, 2)), "v: '[1, 2]'\n", "[1, 2]"},
                {new byte[] {1, 2, 3}, "v:\n  - 1\n  - 2\n  - 3\n", List.of(1, 2, 3)},
                {new BigDecimal("1.50"), "v: '1.50'\n", "1.50"},
                {new BigInteger("5"), "v: 5\n", 5},
                {new BigInteger("3000000000"), "v: 3000000000\n", 3000000000L},
                {(short) 7, "v: 7\n", 7},
                {(byte) 8, "v: 8\n", 8},
                {new BigInteger("123456789012345678901234567890"),
                        "v: 123456789012345678901234567890\n",
                        new BigInteger("123456789012345678901234567890")},
                {new AtomicInteger(5), "v: '5'\n", "5"},
                {new AtomicLong(6), "v: '6'\n", "6"},
                {'c', "v: c\n", "c"},
                {DayOfWeek.MONDAY, "v: MONDAY\n", "MONDAY"},
                {UUID.fromString("123e4567-e89b-12d3-a456-426614174000"),
                        "v: 123e4567-e89b-12d3-a456-426614174000\n",
                        "123e4567-e89b-12d3-a456-426614174000"},
                {Optional.of("x"), "v: Optional[x]\n", "Optional[x]"},
                {Optional.empty(), "v: Optional.empty\n", "Optional.empty"},
                {LocalDate.of(2024, 1, 2), "v: 2024-01-02\n", "2024-01-02"},
                {LocalDateTime.of(2024, 1, 2, 3, 4, 5), "v: 2024-01-02T03:04:05\n",
                        "2024-01-02T03:04:05"},
                {OffsetDateTime.of(2024, 1, 2, 3, 4, 5, 0, ZoneOffset.UTC),
                        "v: 2024-01-02T03:04:05Z\n", "2024-01-02T03:04:05Z"},
                {Instant.ofEpochSecond(0), "v: 1970-01-01T00:00:00Z\n", "1970-01-01T00:00:00Z"},
                {Duration.ofSeconds(5), "v: PT5S\n", "PT5S"},
                {LocalTime.of(3, 4), "v: 03:04\n", "03:04"},
                {new int[] {1, 2}, "v:\n  - 1\n  - 2\n", List.of(1, 2)},
                {new char[] {'a', 'b'}, "v:\n  - a\n  - b\n", List.of("a", "b")},
                {new Object[] {"a", 1, new LinkedHashSet<>(List.of(3))},
                        "v:\n  - a\n  - 1\n  - '[3]'\n", List.of("a", 1, "[3]")},
                {0.1f, "v: 0.1\n", 0.1},
                {Float.NaN, "v: .nan\n", Double.NaN},
                {Double.NEGATIVE_INFINITY, "v: -.inf\n", Double.NEGATIVE_INFINITY},
        };
        for (Object[] c : cases) {
            CommentedConfig config = CommentedConfig.inMemory();
            config.set("v", c[0]);
            String what = c[0].getClass().getSimpleName();

            String written = write(config);

            assertEquals(c[1], written, what);
            assertEquals(c[2], read(written).get("v"), what);
        }
    }

    /**
     * A configuration without comments is dumped by the engine, as origin/dev did, whatever the
     * parser makes of it: a Java tag, {@code !!set} or {@code !!binary} is refused on reading.
     */
    @Test
    public void testAConfigWithoutCommentWritesTheValuesAsOriginDevDid() {
        Object[][] cases = {
                // the value, what is written, what is read back, or null if the file is refused
                {new LinkedHashSet<>(List.of(1, 2)), "v: !!set\n  1: null\n  2: null\n", null},
                {new byte[] {1, 2, 3}, "v: !!binary |-\n  AQID\n", null},
                {new BigDecimal("1.50"), "v: 1.50\n", 1.5},
                {new BigInteger("5"), "v: 5\n", 5},
                {new BigInteger("3000000000"), "v: 3000000000\n", 3000000000L},
                {(short) 7, "v: 7\n", 7},
                {(byte) 8, "v: 8\n", 8},
                {new AtomicInteger(5), "v: !!float '5'\n", 5.0},
                {'c', "v: c\n", "c"},
                {DayOfWeek.MONDAY, "v: MONDAY\n", "MONDAY"},
                {UUID.fromString("123e4567-e89b-12d3-a456-426614174000"),
                        "v: !!java.util.UUID '123e4567-e89b-12d3-a456-426614174000'\n", null},
                {Optional.of("x"), "v: !!java.util.Optional 'x'\n", null},
                {new int[] {1, 2}, "v:\n  - 1\n  - 2\n", List.of(1, 2)},
                {Float.NaN, "v: .nan\n", Double.NaN},
        };
        for (Object[] c : cases) {
            Config config = Config.inMemory();
            config.set("v", c[0]);
            String what = c[0].getClass().getSimpleName();

            String written = write(config);

            assertEquals(c[1], written, what);
            if (c[2] == null) {
                assertThrows(ParsingException.class, () -> read(written), what);
            } else {
                assertEquals(c[2], read(written).get("v"), what);
            }
        }
        // the engine has no representer for the types of java.time
        Config date = Config.inMemory();
        date.set("v", LocalDate.of(2024, 1, 2));
        assertThrows(WritingException.class, () -> write(date));
    }

    @Test
    public void testAValueTheEngineCannotDumpIsWrittenAsItsText() {
        CommentedConfig config = CommentedConfig.inMemory();
        config.set("uuid", java.util.UUID.fromString("123e4567-e89b-12d3-a456-426614174000"));
        config.set("date", LocalDate.of(2024, 1, 2));

        // as origin/dev wrote them for a commented configuration: no Java tag in the file
        assertEquals("uuid: 123e4567-e89b-12d3-a456-426614174000\ndate: 2024-01-02\n",
                write(config));
    }

    @Test
    public void testTheNumbersTheEngineDumpsAreReadBack() {
        CommentedConfig config = CommentedConfig.inMemory();
        config.set("bigint", new BigInteger("123456789012345678901234567890"));
        config.set("nan", Double.NaN);
        config.set("inf", Double.POSITIVE_INFINITY);
        config.set("ninf", Double.NEGATIVE_INFINITY);

        CommentedConfig read = new YamlParser().parse(new java.io.StringReader(write(config)));

        assertEquals(new BigInteger("123456789012345678901234567890"), read.get("bigint"));
        assertEquals(Double.NaN, read.<Double>get("nan"));
        assertEquals(Double.POSITIVE_INFINITY, read.<Double>get("inf"));
        assertEquals(Double.NEGATIVE_INFINITY, read.<Double>get("ninf"));
    }
}
