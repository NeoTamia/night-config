package re.neotamia.nightconfig.serde.jackson;

import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.serde.SerdeException;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A cycle written as the first failure of a fresh JVM (review of Phase 6): Jackson would catch the
 * overflow of the stack in its deepest frame and initialize its classes of errors without any stack
 * left, so that every later error of Jackson in the JVM would be a {@code NoClassDefFoundError}.
 * The class runs alone, in its own JVM, at both bounds of Jackson ({@code coldCycle} and
 * {@code coldCycleUpperBound} tasks): the first case must be the first conversion of the JVM.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class JacksonCycleTest {

    public static final class Link {
        public Link next;
    }

    public static final class Port {
        public int port;
    }

    @Test
    @Order(1)
    void aCycleIsAnErrorWithABoundedPathInAFreshJvm() {
        JacksonSerdeEngine engine = JacksonSerdeEngine.of(JsonMapper.builder().build());
        Link first = new Link();
        Link second = new Link();
        first.next = second;
        second.next = first;

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine.serializeFields(first, Config.inMemory()));

        assertTrue(error.getConfigPath().size() <= JacksonSerdeEngine.MAX_PATH,
                "path of " + error.getConfigPath().size() + " elements");
        assertTrue(error.getMessage().contains("cycle"), error.getMessage());
    }

    @Test
    @Order(2)
    void aLaterErrorOfJacksonIsStillASerdeException() {
        JacksonSerdeEngine engine = JacksonSerdeEngine.of(JsonMapper.builder().build());
        Config source = Config.inMemory();
        source.set(List.of("port"), "abc");

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine.deserialize(source, Port.class));

        assertEquals(List.of("port"), error.getConfigPath());
    }
}
