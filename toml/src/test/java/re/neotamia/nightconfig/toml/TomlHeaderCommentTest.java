package re.neotamia.nightconfig.toml;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.io.ParsingException;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

public class TomlHeaderCommentTest {
    private static final String NL = System.lineSeparator(); // the line break used by the TOML writer
    @Test
    public void testAHeaderAfterLeadingBlankLinesIsStillTheHeader() {
        CommentedConfig parsed = new TomlParser().parse(new StringReader("\n# h\n\na = 1\n"));
        assertEquals("h", parsed.getHeaderComment().strip());
        assertNull(parsed.getComment("a"));
        StringWriter out = new StringWriter();
        new TomlWriter().write(parsed, out);
        assertEquals("# h" + NL + NL + "a = 1" + NL, out.toString());
    }

    @Test
    public void testWriteAndReadHeaderComment() {
        CommentedConfig config = CommentedConfig.inMemory();
        config.setHeaderComment("This is a header comment\nSecond line of header\nThird line of header");
        config.set("database.host", "localhost");
        config.setComment("database.host", "Database connection host");
        config.set("database.port", 5432);
        config.setComment("database.port", "Database connection port");

        TomlWriter writer = new TomlWriter();
        StringWriter stringWriter = new StringWriter();

        System.out.println("[DEBUG_LOG] Writing config with header comment...");
        writer.write(config, stringWriter);

        String tomlString = stringWriter.toString();
        System.out.println("[DEBUG_LOG] Generated TOML with header comment:");
        System.out.println(tomlString);

        assertTrue(tomlString.contains("# This is a header comment"), "Should contain first header comment line");
        assertTrue(tomlString.contains("# Second line of header"), "Should contain second header comment line");
        assertTrue(tomlString.contains("# Third line of header"), "Should contain third header comment line");

        // Parse the TOML back
        TomlParser parser = new TomlParser();
        CommentedConfig parsedConfig = parser.parse(new StringReader(tomlString));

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

        TomlWriter writer = new TomlWriter();
        StringWriter stringWriter = new StringWriter();

        writer.write(config, stringWriter);
        String tomlString = stringWriter.toString();

        System.out.println("[DEBUG_LOG] Generated TOML with single line header:");
        System.out.println(tomlString);

        // Parse back
        TomlParser parser = new TomlParser();
        CommentedConfig parsedConfig = parser.parse(new StringReader(tomlString));

        assertEquals("Single line header comment", parsedConfig.getHeaderComment());
        assertNull(parsedConfig.getComment("key"), "No comment should be associated with 'key'");
        assertEquals("value", parsedConfig.get("key"));
    }

    @Test
    public void testNoHeaderComment() {
        CommentedConfig config = CommentedConfig.inMemory();
        config.set("key", "value");
        config.setComment("key", "Regular comment");

        TomlWriter writer = new TomlWriter();
        StringWriter stringWriter = new StringWriter();

        writer.write(config, stringWriter);
        String tomlString = stringWriter.toString();

        // Parse back
        TomlParser parser = new TomlParser();
        CommentedConfig parsedConfig = parser.parse(new StringReader(tomlString));

        assertNull(parsedConfig.getHeaderComment(), "Should have no header comment");
        assertEquals("value", parsedConfig.get("key"));
        assertEquals("Regular comment", parsedConfig.getComment("key"));
    }

    @Test
    public void testEmptyHeaderComment() {
        CommentedConfig config = CommentedConfig.inMemory();
        config.setHeaderComment("");
        config.set("key", "value");

        TomlWriter writer = new TomlWriter();
        StringWriter stringWriter = new StringWriter();

        writer.write(config, stringWriter);
        String tomlString = stringWriter.toString();

        // Parse back
        TomlParser parser = new TomlParser();
        CommentedConfig parsedConfig = parser.parse(new StringReader(tomlString));

        // Empty header comment should not be preserved
        assertNull(parsedConfig.getHeaderComment(), "Empty header comment should not be preserved");
        assertEquals("value", parsedConfig.get("key"));
    }

    @Test
    public void testHeaderThenBlankLineThenFirstKeyComment() {
        String toml = "# Settings\n# of the app\n\n# Host of the server\nhost = 'localhost'\n";

        CommentedConfig config = new TomlParser().parse(new StringReader(toml));

        assertEquals("Settings\nof the app", config.getHeaderComment(), "The header is the block at the top of the file");
        assertEquals("Host of the server", config.getComment("host"), "The key keeps only its own comment");
    }

    @Test
    public void testHeaderAloneLeavesFirstKeyUncommented() {
        String toml = "# Settings\n\nhost = 'localhost'\n";

        CommentedConfig config = new TomlParser().parse(new StringReader(toml));

        assertEquals("Settings", config.getHeaderComment());
        assertNull(config.getComment("host"), "A header is not the comment of the first key");
    }

    @Test
    public void testHeaderWithoutBlankLineIsTheFirstKeyComment() {
        String toml = "# Settings\n# of the app\nhost = 'localhost'\n";

        CommentedConfig config = new TomlParser().parse(new StringReader(toml));

        assertNull(config.getHeaderComment(), "Without a blank line there is no header");
        assertEquals("Settings\nof the app", config.getComment("host"));
    }

    @Test
    public void testHeaderIsSeparatedFromFirstTable() {
        String toml = "# Settings\n\n# Database settings\n[database]\n# Host of the database\nhost = 'localhost'\n";

        CommentedConfig config = new TomlParser().parse(new StringReader(toml));

        assertEquals("Settings", config.getHeaderComment());
        assertEquals("Database settings", config.getComment("database"), "The table keeps only its own comment");
        assertEquals("Host of the database", config.getComment("database.host"));
    }

    @Test
    public void testHeaderIsSeparatedFromFirstTableWithoutComment() {
        String toml = "# Settings\n\n[database]\nhost = 'localhost'\n";

        CommentedConfig config = new TomlParser().parse(new StringReader(toml));

        assertEquals("Settings", config.getHeaderComment());
        assertNull(config.getComment("database"));
    }

    @Test
    public void testHeaderIsSeparatedFromFirstArrayOfTables() {
        String toml = "# Settings\n\n# Extra entry\n[[entries]]\nname = 'a'\n";

        CommentedConfig config = new TomlParser().parse(new StringReader(toml));

        assertEquals("Settings", config.getHeaderComment());
        assertEquals("Extra entry", config.getComment("entries"), "The array of tables keeps only its own comment");
        assertEquals("a", config.<List<CommentedConfig>>get("entries").getFirst().get("name"));
    }

    @Test
    public void testTooManyCommentLines() {
        String toml = "# Settings\n\n\n# Entry\n[[entries]]\nname = 'a'\n";

        CommentedConfig config = new TomlParser().parse(new StringReader(toml));

        assertEquals("Settings", config.getHeaderComment());
        assertEquals("Entry", config.getComment("entries"));
    }

    @Test
    public void testWrittenHeaderIsFollowedByBlankLine() {
        CommentedConfig withKey = CommentedConfig.inMemory();
        withKey.setHeaderComment("Settings");
        withKey.set("host", "localhost");

        assertEquals(join("# Settings", "", "host = \"localhost\"", ""), write(withKey));

        CommentedConfig withTable = CommentedConfig.inMemory();
        withTable.setHeaderComment("Settings");
        withTable.set("database.host", "localhost");

        assertEquals(join("# Settings", "", "[database]", "\thost = \"localhost\"", ""), write(withTable));

        CommentedConfig withArrayOfTables = CommentedConfig.inMemory();
        withArrayOfTables.setHeaderComment("Settings");
        CommentedConfig entry = withArrayOfTables.createSubConfig();
        entry.set("name", "a");
        withArrayOfTables.set("entries", List.of(entry));

        assertEquals(join("# Settings", "", "[[entries]]", "\tname = \"a\"", ""), write(withArrayOfTables));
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
        assertTrue(written.contains(join("# Host of the server", "host = \"localhost\"", "")), written);

        for (int i = 0; i < 3; i++) {
            CommentedConfig parsed = new TomlParser().parse(new StringReader(written));
            assertEquals("Settings\nof the app", parsed.getHeaderComment(), "Round trip #" + (i + 1));
            String rewritten = write(withComments(parsed));
            assertEquals(written, rewritten, "Round trip #" + (i + 1) + " must be byte-identical");
            written = rewritten;
        }
    }

    @Test
    public void testMultilineKeyCommentLosesTheSpaceAfterTheHash() {
        String toml = "# k1\n# k2\nkey = 1\n";

        CommentedConfig config = new TomlParser().parse(new StringReader(toml));

        assertNull(config.getHeaderComment());
        assertEquals("k1\nk2", config.getComment("key"));
    }

    @Test
    public void testMultilineCommentsRoundTripIsStable() {
        String toml = join(
                "# h1",
                "# h2",
                "",
                "# k1",
                "# k2",
                "host = \"localhost\"",
                "",
                "# t1",
                "# t2",
                "[database]",
                "\t# c1",
                "\t# c2",
                "\tport = 5432",
                "",
                "# e1",
                "# e2",
                "[[entries]]",
                "\t# n1",
                "\t# n2",
                "\tname = \"a\"",
                "");

        String written = toml;
        for (int i = 0; i < 3; i++) {
            CommentedConfig parsed = new TomlParser().parse(new StringReader(written));
            assertEquals("h1\nh2", parsed.getHeaderComment(), "Round trip #" + (i + 1));
            assertEquals("k1\nk2", parsed.getComment("host"), "Round trip #" + (i + 1));
            assertEquals("t1\nt2", parsed.getComment("database"), "Round trip #" + (i + 1));
            assertEquals("c1\nc2", parsed.getComment("database.port"), "Round trip #" + (i + 1));
            assertEquals("e1\ne2", parsed.getComment("entries"), "Round trip #" + (i + 1));
            String rewritten = write(withComments(parsed));
            assertEquals(written, rewritten, "Round trip #" + (i + 1) + " must be byte-identical");
            written = rewritten;
        }
    }

    @Test
    public void testHeaderControlCharacterIsRejected() {
        String toml = "# h\u0001\n\nkey = 1\n";

        assertThrows(ParsingException.class, () -> new TomlParser().parse(new StringReader(toml)));
    }

    @Test
    public void testHeaderMadeOfEmptyCommentLinesIsDropped() {
        String toml = "#\n#\n\nkey = 1\n";

        CommentedConfig config = new TomlParser().parse(new StringReader(toml));

        assertNull(config.getHeaderComment());
        assertNull(config.getComment("key"), "empty comment lines are neither a header nor a key comment");
        assertEquals(join("key = 1", ""), write(config));
    }

    @Test
    public void testPendingCommentDoesNotLeakIntoTheNextParse() {
        TomlParser parser = new TomlParser();
        parser.parse(new StringReader("# only a comment\n"));

        CommentedConfig config = parser.parse(new StringReader("key = 1\n"));

        assertNull(config.getHeaderComment());
        assertNull(config.getComment("key"), "a comment left pending by the previous parse must be dropped");
    }

    private static String join(String... lines) {
        return String.join(NL, lines);
    }

    private static String write(CommentedConfig config) {
        StringWriter stringWriter = new StringWriter();
        new TomlWriter().write(config, stringWriter);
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
        CommentedConfig config = new TomlParser()
                .parse(new StringReader("# header\n\n# above a\na = 1\n"));

        assertEquals("header", config.getHeaderComment());
        assertEquals("above a", config.getComment("a"));
    }

    @Test
    public void testTheHeaderIsWrittenOnceFollowedByABlankLine() {
        CommentedConfig config = CommentedConfig.inMemory();
        config.setHeaderComment("header");
        config.set("a", 1);

        StringWriter stringWriter = new StringWriter();
        new TomlWriter().write(config, stringWriter);

        assertEquals("# header\n\na = 1\n", stringWriter.toString());
    }

    @Test
    public void testABlockWithoutABlankLineIsTheCommentOfTheFirstKey() {
        CommentedConfig config = new TomlParser()
                .parse(new StringReader("# above a\na = 1\n"));

        assertNull(config.getHeaderComment());
        assertEquals("above a", config.getComment("a"));
    }

    private static String rewrite(String text) {
        StringWriter out = new StringWriter();
        new TomlWriter().write(new TomlParser().parse(new StringReader(text)), out);
        return out.toString();
    }

    /**
     * The blank lines below the one that ends the header are blank lines before the first entry,
     * whichever entry the writer writes first: a sub-configuration is written as a table, below
     * the simple entries.
     */
    @Test
    public void testTheBlankLinesOfTheFirstEntryWrittenAreKeptBelowTheHeader() {
        String written = rewrite("# h\n\nk0 = { x = 1 }\n\nk1 = 1.5\n");

        assertEquals("# h\n\n\nk1 = 1.5\n\n[k0]\n\tx = 1\n", written);
        assertEquals(written, rewrite(written), "a second write changes the file");
    }

    @Test
    public void testTheBlankLinesBelowTheHeaderAreTheOnesOfTheFirstEntry() {
        String written = rewrite("# h\n\n# c\n\nk = 1\n");

        assertEquals("# h\n\n\n# c\nk = 1\n", written);
        assertEquals(written, rewrite(written), "a second write changes the file");
    }
}
