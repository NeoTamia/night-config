package re.neotamia.nightconfig.yaml;

import re.neotamia.nightconfig.core.CommentedConfig;
import org.junit.jupiter.api.Test;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Test class to verify YamlWriter and YamlParser correctly handle header comments
 */
public class YamlHeaderCommentTest {
    private static final String NL = "\n"; // the line break used by the YAML writer

    @Test
    public void testWriteAndReadHeaderComment() {
        // Create a commented config with header comment
        CommentedConfig config = CommentedConfig.inMemory();
        config.setHeaderComment("This is a header comment\nSecond line of header\nThird line of header");
        config.set("database.host", "localhost");
        config.setComment("database.host", "Database connection host");
        config.set("database.port", 5432);
        config.setComment("database.port", "Database connection port");

        // Write to YAML
        YamlWriter writer = new YamlWriter();
        StringWriter stringWriter = new StringWriter();

        System.out.println("[DEBUG_LOG] Writing config with header comment...");
        writer.write(config, stringWriter);

        String yamlString = stringWriter.toString();
        System.out.println("[DEBUG_LOG] Generated YAML with header comment:");
        System.out.println(yamlString);

        // Verify header comment is present in output
        assertTrue(yamlString.contains("# This is a header comment"), "Should contain first header comment line");
        assertTrue(yamlString.contains("# Second line of header"), "Should contain second header comment line");
        assertTrue(yamlString.contains("# Third line of header"), "Should contain third header comment line");

        // Parse the YAML back
        YamlParser parser = new YamlParser();
        CommentedConfig parsedConfig = parser.parse(new StringReader(yamlString));

        // Verify header comment is preserved
        String parsedHeaderComment = parsedConfig.getHeaderComment();
        assertNotNull(parsedHeaderComment, "Header comment should be preserved");
        assertTrue(parsedHeaderComment.contains("This is a header comment"), "Should contain first header comment line");
        assertTrue(parsedHeaderComment.contains("Second line of header"), "Should contain second header comment line");
        assertTrue(parsedHeaderComment.contains("Third line of header"), "Should contain third header comment line");
        assertNull(parsedConfig.getComment("database"), "No comment should be associated with the 'database' table itself");

        // Verify other comments and values are preserved
        assertEquals("localhost", parsedConfig.get("database.host"));
        assertEquals(5432, parsedConfig.getInt("database.port"));
        assertEquals("Database connection host", parsedConfig.getComment("database.host"));
        assertEquals("Database connection port", parsedConfig.getComment("database.port"));
    }

    @Test
    public void testWriteAndReadSingleLineHeaderComment() {
        CommentedConfig config = CommentedConfig.inMemory();
        config.setHeaderComment("Single line header comment");
        config.set("key", "value");

        YamlWriter writer = new YamlWriter();
        StringWriter stringWriter = new StringWriter();

        writer.write(config, stringWriter);
        String yamlString = stringWriter.toString();

        System.out.println("[DEBUG_LOG] Generated YAML with single line header:");
        System.out.println(yamlString);

        // Parse back
        YamlParser parser = new YamlParser();
        CommentedConfig parsedConfig = parser.parse(new StringReader(yamlString));

        assertEquals("Single line header comment", parsedConfig.getHeaderComment());
        assertEquals("value", parsedConfig.get("key"));
        assertNull(parsedConfig.getComment("key"), "No comment should be associated with 'key'");
    }

    @Test
    public void testNoHeaderComment() {
        CommentedConfig config = CommentedConfig.inMemory();
        config.set("key", "value");
        config.setComment("key", "Regular comment");

        YamlWriter writer = new YamlWriter();
        StringWriter stringWriter = new StringWriter();

        writer.write(config, stringWriter);
        String yamlString = stringWriter.toString();

        // Parse back
        YamlParser parser = new YamlParser();
        CommentedConfig parsedConfig = parser.parse(new StringReader(yamlString));

        assertNull(parsedConfig.getHeaderComment(), "Should have no header comment");
        assertEquals("value", parsedConfig.get("key"));
        assertEquals("Regular comment", parsedConfig.getComment("key"));
    }

    @Test
    public void testEmptyHeaderComment() {
        CommentedConfig config = CommentedConfig.inMemory();
        config.setHeaderComment("");
        config.set("key", "value");

        YamlWriter writer = new YamlWriter();
        StringWriter stringWriter = new StringWriter();

        writer.write(config, stringWriter);
        String yamlString = stringWriter.toString();

        // Parse back
        YamlParser parser = new YamlParser();
        CommentedConfig parsedConfig = parser.parse(new StringReader(yamlString));

        // Empty header comment should not be preserved
        assertNull(parsedConfig.getHeaderComment(), "Empty header comment should not be preserved");
        assertEquals("value", parsedConfig.get("key"));
    }

    @Test
    public void testHeaderThenBlankLineThenFirstKeyComment() {
        String yaml = "# Settings\n# of the app\n\n# Host of the server\nhost: localhost\n";

        CommentedConfig config = new YamlParser().parse(new StringReader(yaml));

        assertEquals("Settings\nof the app", config.getHeaderComment(), "The header is the block at the top of the file");
        assertEquals("Host of the server", config.getComment("host"), "The key keeps only its own comment");
    }

    @Test
    public void testHeaderAloneLeavesFirstKeyUncommented() {
        String yaml = "# Settings\n\nhost: localhost\n";

        CommentedConfig config = new YamlParser().parse(new StringReader(yaml));

        assertEquals("Settings", config.getHeaderComment());
        assertNull(config.getComment("host"), "A header is not the comment of the first key");
    }

    @Test
    public void testHeaderWithoutBlankLineIsTheFirstKeyComment() {
        String yaml = "# Settings\n# of the app\nhost: localhost\n";

        CommentedConfig config = new YamlParser().parse(new StringReader(yaml));

        assertNull(config.getHeaderComment(), "Without a blank line there is no header");
        assertEquals("Settings\nof the app", config.getComment("host"));
    }

    @Test
    public void testHeaderIsSeparatedFromFirstSection() {
        String yaml = "# Settings\n\n# Database settings\ndatabase:\n  # Host of the database\n  host: localhost\n";

        CommentedConfig config = new YamlParser().parse(new StringReader(yaml));

        assertEquals("Settings", config.getHeaderComment());
        assertEquals("Database settings", config.getComment("database"), "The section keeps only its own comment");
        assertEquals("Host of the database", config.getComment("database.host"));
    }

    @Test
    public void testHeaderIsSeparatedFromFirstSectionWithoutComment() {
        String yaml = "# Settings\n\ndatabase:\n  host: localhost\n";

        CommentedConfig config = new YamlParser().parse(new StringReader(yaml));

        assertEquals("Settings", config.getHeaderComment());
        assertNull(config.getComment("database"));
    }

    @Test
    public void testWrittenHeaderIsFollowedByBlankLine() {
        CommentedConfig withKey = CommentedConfig.inMemory();
        withKey.setHeaderComment("Settings");
        withKey.set("host", "localhost");

        assertEquals(join("# Settings", "", "host: localhost", ""), write(withKey));

        CommentedConfig withSection = CommentedConfig.inMemory();
        withSection.setHeaderComment("Settings");
        withSection.set("database.host", "localhost");

        assertEquals(join("# Settings", "", "database:", "  host: localhost", ""), write(withSection));
    }

    @Test
    public void testCommentRoundTripIsStable() {
        CommentedConfig config = CommentedConfig.inMemory();
        config.setHeaderComment("Settings\nof the app");
        config.set("host", "localhost");
        config.setComment("host", "Host of the server");
        config.set("database.port", 5432);
        config.setComment("database.port", "Port of the database");

        String written = write(config);
        assertTrue(written.startsWith(join("# Settings", "# of the app", "", "")), written);
        assertTrue(written.contains(join("# Host of the server", "host: localhost", "")), written);

        for (int i = 0; i < 3; i++) {
            CommentedConfig parsed = new YamlParser().parse(new StringReader(written));
            assertEquals("Settings\nof the app", parsed.getHeaderComment(), "Round trip #" + (i + 1));
            String rewritten = write(withComments(parsed));
            assertEquals(written, rewritten, "Round trip #" + (i + 1) + " must be byte-identical");
            written = rewritten;
        }
    }

    @Test
    public void testHeaderAfterLeadingBlankLines() {
        String yaml = "\n\n# Settings\n\n# Host of the server\nhost: localhost\n";

        CommentedConfig config = new YamlParser().parse(new StringReader(yaml));

        assertEquals("Settings", config.getHeaderComment(), "blank lines before the header are ignored");
        assertEquals("Host of the server", config.getComment("host"));
    }

    @Test
    public void testHeaderMadeOfEmptyCommentLinesIsDropped() {
        String yaml = "#\n#\n\nkey: 1\n";

        CommentedConfig config = new YamlParser().parse(new StringReader(yaml));

        assertNull(config.getHeaderComment());
        assertNull(config.getComment("key"), "empty comment lines are neither a header nor a key comment");
        assertEquals(join("key: 1", ""), write(config));
    }

    private static String join(String... lines) {
        return String.join(NL, lines);
    }

    private static String write(CommentedConfig config) {
        StringWriter stringWriter = new StringWriter();
        new YamlWriter().write(config, stringWriter);
        return stringWriter.toString();
    }

    /**
     * Creates a new config with the same values, and copies the header and the comments of every key
     * from the given config. This is what a consumer does when it saves a config it has just read.
     */
    private static CommentedConfig withComments(CommentedConfig source) {
        CommentedConfig copy = CommentedConfig.copy(source);
        copyComments(source, copy);
        return copy;
    }

    private static void copyComments(CommentedConfig source, CommentedConfig destination) {
        if (source.getHeaderComment() != null)
            destination.setHeaderComment(source.getHeaderComment());
        for (CommentedConfig.Entry entry : source.entrySet()) {
            if (entry.getComment() != null)
                destination.setComment(Collections.singletonList(entry.getKey()), entry.getComment());
            if (entry.getValue() instanceof CommentedConfig subSource
                    && destination.get(entry.getKey()) instanceof CommentedConfig subDestination) {
                copyComments(subSource, subDestination);
            }
        }
    }

    @Test
    public void testTheHeaderIsDistinctFromTheCommentOfTheFirstKey() {
        CommentedConfig config = new YamlParser()
                .parse(new StringReader("# header\n\n# above a\na: 1\n"));

        assertEquals("header", config.getHeaderComment());
        assertEquals("above a", config.getComment("a"));
    }

    @Test
    public void testTheHeaderIsWrittenOnceFollowedByABlankLine() {
        CommentedConfig config = CommentedConfig.inMemory();
        config.setHeaderComment("header");
        config.set("a", 1);

        StringWriter stringWriter = new StringWriter();
        new YamlWriter().write(config, stringWriter);

        assertEquals("# header\n\na: 1\n", stringWriter.toString());
    }

    @Test
    public void testABlockWithoutABlankLineIsTheCommentOfTheFirstKey() {
        CommentedConfig config = new YamlParser()
                .parse(new StringReader("# above a\na: 1\n"));

        assertNull(config.getHeaderComment());
        assertEquals("above a", config.getComment("a"));
    }

    private static String rewrite(String text) {
        StringWriter out = new StringWriter();
        new YamlWriter().write(new YamlParser().parse(new StringReader(text)), out);
        return out.toString();
    }

    /**
     * The blank lines below the one that ends the header are blank lines before the first entry:
     * a blank line between the comment of the first key and the key is written above that comment,
     * below the header, and read back there (data-model § 6 bis).
     */
    @Test
    public void testTheBlankLinesBelowTheHeaderAreTheOnesOfTheFirstEntry() {
        String written = rewrite("# h\n\n# c\n\nk: 1\n");

        assertEquals("# h\n\n\n# c\nk: 1\n", written);
        assertEquals(written, rewrite(written), "a second write changes the file");
    }

    @Test
    public void testTheBlankLinesBelowTheHeaderAreKept() {
        String text = "# h\n\n\nk: 1\n";

        assertEquals(text, rewrite(text));
    }
}
