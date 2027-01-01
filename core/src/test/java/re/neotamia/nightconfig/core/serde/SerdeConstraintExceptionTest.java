package re.neotamia.nightconfig.core.serde;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.serde.FieldConstraints.AllowedValues;
import re.neotamia.nightconfig.core.serde.FieldConstraints.Length;
import re.neotamia.nightconfig.core.serde.FieldConstraints.Maximum;
import re.neotamia.nightconfig.core.serde.FieldConstraints.Minimum;
import re.neotamia.nightconfig.core.serde.FieldConstraints.Pattern;
import re.neotamia.nightconfig.core.serde.FieldConstraints.Size;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The violation of a constraint, its message and the error that carries every violation of a
 * conversion (contract constraints-api § 4 to § 6).
 */
class SerdeConstraintExceptionTest {

    static class Backup {
        int port;
    }

    private static final Field PORT;

    static {
        try {
            PORT = Backup.class.getDeclaredField("port");
        } catch (NoSuchFieldException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private static Minimum min(long v, boolean exclusive) {
        return new Minimum(BigDecimal.valueOf(v), exclusive);
    }

    private static Maximum max(String v, boolean exclusive) {
        return new Maximum(new BigDecimal(v), exclusive);
    }

    private static String message(List<Object> path, FieldConstraints.Constraint c, Object value) {
        return ConstraintViolation.of(path, PORT, c, value).message();
    }

    // ---- ConstraintViolation ----

    @Test
    void thePathIsCopied() {
        List<Object> path = new ArrayList<>(List.of("servers", 1, "port"));
        ConstraintViolation violation = new ConstraintViolation(path, PORT, min(1, false), 0, "m");
        path.add("x");

        assertEquals(List.of("servers", 1, "port"), violation.path());
        assertThrows(UnsupportedOperationException.class, () -> violation.path().add("y"));
    }

    @Test
    void aPathElementIsAKeyOrAnIndex() {
        assertThrows(IllegalArgumentException.class,
            () -> new ConstraintViolation(List.of("a", 1L), PORT, min(1, false), 0, "m"));
        assertThrows(NullPointerException.class,
            () -> new ConstraintViolation(List.of("a"), PORT, min(1, false), null, "m"));
        assertThrows(NullPointerException.class,
            () -> new ConstraintViolation(List.of("a"), null, min(1, false), 0, "m"));
    }

    @Test
    void theMessagesOfTheBounds() {
        List<Object> path = List.of("port");
        assertEquals("port: must be at least 1, found 0", message(path, min(1, false), 0));
        assertEquals("port: must be greater than 0, found 0",
            message(path, min(0, true), 0));
        assertEquals("port: must be at most 65535, found 70000",
            message(path, max("65535", false), 70000));
        assertEquals("port: must be less than 0.5, found 0.5",
            message(path, max("0.5", true), 0.5));
        assertEquals("port: must be at most 1000, found NaN",
            message(path, max("1E+3", false), Double.NaN));
    }

    @Test
    void theMessagesOfTheLength() {
        List<Object> path = List.of("name");
        assertEquals("name: must have between 1 and 16 characters, found \"\" (0 characters)",
            message(path, new Length(1, 16), ""));
        assertEquals("name: must have at least 2 characters, found \"a\" (1 characters)",
            message(path, new Length(2, Length.UNBOUNDED), "a"));
        assertEquals("name: must have at most 2 characters, found \"abc\" (3 characters)",
            message(path, new Length(0, 2), "abc"));
        assertEquals("name: must have exactly 2 characters, found \"abc\" (3 characters)",
            message(path, new Length(2, 2), "abc"));
    }

    @Test
    void theMessagesOfTheSize() {
        List<Object> path = List.of("servers");
        assertEquals("servers: must have between 1 and 5 elements, found 6 elements",
            message(path, new Size(1, 5), List.of(1, 2, 3, 4, 5, 6)));
        assertEquals("servers: must have at least 1 elements, found 0 elements",
            message(path, new Size(1, Size.UNBOUNDED), new String[0]));
        assertEquals("servers: must have at most 3 entries, found 4 entries",
            message(path, new Size(0, 3), Map.of("a", 1, "b", 2, "c", 3, "d", 4)));
        Config config = Config.inMemory();
        config.set("a", 1);
        assertEquals("servers: must have exactly 2 entries, found 1 entries",
            message(path, new Size(2, 2), config));
    }

    @Test
    void theMessagesOfThePatternAndOfTheAllowedValues() {
        List<Object> path = List.of("mode");
        assertEquals("mode: must match the pattern ^[a-z]+$, found \"A\"",
            message(path, new Pattern(PortablePattern.compile("^[a-z]+$")), "A"));
        assertEquals("mode: must be one of \"survival\", \"creative\", found \"x\"",
            message(path, new AllowedValues(List.of("survival", "creative")), "x"));
    }

    @Test
    void theDisplayPathWritesTheIndexesAndQuotesTheKeysWithADot() {
        assertEquals("servers[1].port: must be at least 1, found 0",
            message(List.of("servers", 1, "port"), min(1, false), 0));
        assertEquals("[0].port: must be at least 1, found 0",
            message(List.of(0, "port"), min(1, false), 0));
        assertEquals("weights.\"a.b\": must be at least 1, found 0",
            message(List.of("weights", "a.b"), min(1, false), 0));
        assertEquals("\"x[1]\": must be at least 1, found 0",
            message(List.of("x[1]"), min(1, false), 0));
    }

    @Test
    void aLongTextIsCutAfterOneHundredCodePoints() {
        String text = "\uD83D\uDE00".repeat(120);
        String expected = "name: must match the pattern ^a, found \""
            + "\uD83D\uDE00".repeat(100) + "...\"";
        assertEquals(expected, message(List.of("name"),
            new Pattern(PortablePattern.compile("^a")), text));
    }

    @Test
    void aViolationNotLocatedNamesTheFieldAndItsClass() {
        assertEquals("port of " + Backup.class.getName()
                + " (not located): must be at least 1, found 0",
            message(List.of(), min(1, false), 0));
    }

    // ---- SerdeConstraintException ----

    private static ConstraintViolation at(List<Object> path, int found) {
        return ConstraintViolation.of(path, PORT, min(1, false), found);
    }

    @Test
    void anEmptyListIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> new SerdeConstraintException(List.of()));
    }

    @Test
    void theViolationsKeepTheirOrderAndTheMessageListsThem() {
        ConstraintViolation first = at(List.of("a", "port"), 0);
        ConstraintViolation second = at(List.of("b", 1, "port"), -1);
        SerdeConstraintException error = new SerdeConstraintException(List.of(first, second));

        assertEquals(List.of(first, second), error.getViolations());
        assertEquals(List.of("a", "port"), error.getConfigPath());
        assertEquals("2 constraint violations:\n  - " + first.message() + "\n  - "
            + second.message(), error.getMessage());
        assertInstanceOf(SerdeException.class, error);
        assertNull(error.getCause());

        SerdeConstraintException one = new SerdeConstraintException(List.of(first));
        assertEquals("1 constraint violation:\n  - " + first.message(), one.getMessage());
    }

    @Test
    void theConfigPathIsTheOneOfTheFirstLocatedViolation() {
        ConstraintViolation notLocated = at(List.of(), 0);
        ConstraintViolation located = at(List.of("port"), 0);

        assertEquals(List.of("port"),
            new SerdeConstraintException(List.of(notLocated, located)).getConfigPath());
        assertEquals(List.of(), new SerdeConstraintException(List.of(notLocated)).getConfigPath());
    }

    @Test
    void theListIsCopiedAndUnmodifiable() {
        List<ConstraintViolation> list = new ArrayList<>(List.of(at(List.of("port"), 0)));
        SerdeConstraintException error = new SerdeConstraintException(list);
        list.clear();

        assertEquals(1, error.getViolations().size());
        assertThrows(UnsupportedOperationException.class, () -> error.getViolations().clear());
    }

    @Test
    void aSerializedErrorKeepsItsMessageAndPathButNotItsViolations() throws Exception {
        SerdeConstraintException error = new SerdeConstraintException(
            List.of(at(List.of("servers", 1, "port"), 0)));
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(error);
        }
        SerdeConstraintException read;
        try (ObjectInputStream in = new ObjectInputStream(
            new ByteArrayInputStream(bytes.toByteArray()))) {
            read = (SerdeConstraintException)in.readObject();
        }

        assertEquals(error.getMessage(), read.getMessage());
        assertEquals(List.of("servers", 1, "port"), read.getConfigPath());
        assertTrue(read.getViolations().isEmpty());
    }
}
