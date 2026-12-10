package re.neotamia.nightconfig.yaml;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;

import java.io.StringWriter;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The values of the entries, as the writer that produces the events writes them: a number keeps its
 * kind, an enum its name, a string with line breaks its literal block, and a value the format does
 * not know is written as its text. A plain map is not a configuration: it carries no comment, and it
 * is written as a block mapping wherever it appears.
 *
 * @author NeoTamia
 */
public class YamlWriterValueTest {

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

    @Test
    public void testACommentedConfigWritesTheValuesAsTheEngineDumpsThem() {
        CommentedConfig config = CommentedConfig.inMemory();
        fillWithRepresentedValues(config);

        assertEquals(REPRESENTED_VALUES, write(config));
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
