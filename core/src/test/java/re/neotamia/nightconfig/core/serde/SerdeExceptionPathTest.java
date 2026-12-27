package re.neotamia.nightconfig.core.serde;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Path carried by the serde errors (contract key-access P1 to P3): a configuration key or a list
 * index, from the root to the value in question.
 */
class SerdeExceptionPathTest {

    private static final RuntimeException CAUSE = new RuntimeException("native error");

    @Test
    void constructorKeepsThePath() {
        SerdeException error = new SerdeException("m", CAUSE, List.of("a", 1, "b"));

        assertEquals(List.of("a", 1, "b"), error.getConfigPath());
        assertEquals("m", error.getMessage());
        assertEquals(CAUSE, error.getCause());
    }

    @Test
    void returnedPathIsNotModifiable() {
        List<Object> path = new SerdeException("m", CAUSE, List.of("a")).getConfigPath();

        assertThrows(UnsupportedOperationException.class, () -> path.add("b"));
    }

    @Test
    void pathIsCopied() {
        List<Object> source = new ArrayList<>(List.of("a"));
        SerdeException error = new SerdeException("m", CAUSE, source);

        source.add("b");

        assertEquals(List.of("a"), error.getConfigPath());
    }

    @Test
    void pathRefusesAnElementThatIsNeitherStringNorInteger() {
        assertThrows(IllegalArgumentException.class,
                () -> new SerdeException("m", CAUSE, List.of("a", 1L)));
    }

    @Test
    void existingConstructorsGiveAnEmptyPath() {
        assertTrue(new SerdeException("m").getConfigPath().isEmpty());
        assertTrue(new SerdeException("m", CAUSE).getConfigPath().isEmpty());
    }

    @Test
    void assertionExceptionCarriesThePath() {
        SerdeAssertException error = new SerdeAssertException("m", List.of("x"));
        assertEquals(List.of("x"), error.getConfigPath());
        assertEquals("m", error.getMessage());
    }

    @Test
    void assertionExceptionKeepsItsExistingConstructors() {
        assertTrue(new SerdeAssertException("m").getConfigPath().isEmpty());
        assertTrue(new SerdeAssertException("m", CAUSE).getConfigPath().isEmpty());
    }
}
