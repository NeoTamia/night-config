package re.neotamia.nightconfig.yaml;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentedConfig;

import java.io.StringWriter;
import java.time.LocalDate;
import java.util.LinkedHashMap;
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

    private static String write(CommentedConfig config) {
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
}
