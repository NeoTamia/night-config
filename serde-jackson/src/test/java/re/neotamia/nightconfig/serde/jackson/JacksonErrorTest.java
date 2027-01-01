package re.neotamia.nightconfig.serde.jackson;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.serde.SerdeException;
import re.neotamia.nightconfig.serde.testkit.model.Mode;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The errors of the conversion with Jackson (contract engine-modules J5, SC-003): a
 * {@link SerdeException} whose cause is the exception of Jackson, or of the serializer at fault,
 * and whose path is taken from {@code JacksonException.getPath()}.
 */
class JacksonErrorTest {

    private final JacksonSerdeEngine engine = JacksonSerdeEngine.of(JsonMapper.builder().build());

    interface Contract {
    }

    abstract static class AbstractInner {
    }

    static final class NoDefaultConstructor {
        public int value;

        NoDefaultConstructor(int value) {
            this.value = value;
        }
    }

    static final class InterfaceHolder {
        public Contract inner;
    }

    static final class AbstractHolder {
        public AbstractInner inner;
    }

    static final class NoConstructorHolder {
        public NoDefaultConstructor inner;
    }

    static final class Port {
        public int port;
    }

    static final class Section {
        public Port section = new Port();
    }

    static final class Servers {
        public List<Port> servers = new ArrayList<>();
    }

    static final class Moded {
        public Mode mode = Mode.ALPHA;
    }

    static final class Dated {
        public LocalDate date;
    }

    static final class Refusing extends ValueSerializer<Object> {
        @Override
        public void serialize(Object value, JsonGenerator gen, SerializationContext ctxt) {
            throw new IllegalStateException("this field cannot be written");
        }
    }

    static final class Broken {
        public int fine = 1;

        @JsonSerialize(using = Refusing.class)
        public Object broken = new Object();
    }

    private static Config withInner() {
        Config source = Config.inMemory();
        Config inner = source.createSubConfig();
        inner.set(List.of("value"), 1);
        source.set(List.of("inner"), inner);
        return source;
    }

    private static void assertJacksonCause(SerdeException error) {
        boolean found = false;
        for (Throwable cause = error.getCause(); cause != null; cause = cause.getCause()) {
            found |= cause.getClass().getName().startsWith("tools.jackson.");
        }
        assertTrue(found, "a cause of tools.jackson: " + error.getCause());
    }

    @Test
    void aTypeJacksonCannotConstructNamesTheTypeAndThePath() {
        for (Class<?> holder : List.of(InterfaceHolder.class, AbstractHolder.class,
                NoConstructorHolder.class)) {
            SerdeException error = assertThrows(SerdeException.class,
                    () -> engine.deserialize(withInner(), holder));

            assertEquals(List.of("inner"), error.getConfigPath(), holder.getName());
            assertJacksonCause(error);
        }
    }

    @Test
    void aWronglyTypedValueNamesThePath() {
        Config source = Config.inMemory();
        Config section = source.createSubConfig();
        section.set(List.of("port"), "abc");
        source.set(List.of("section"), section);

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine.deserialize(source, Section.class));

        assertEquals(List.of("section", "port"), error.getConfigPath());
        assertJacksonCause(error);
    }

    @Test
    void anErrorInAListCarriesTheIndex() {
        Config source = Config.inMemory();
        List<Config> servers = new ArrayList<>();
        for (Object port : List.of(1, "abc")) {
            Config server = source.createSubConfig();
            server.set(List.of("port"), port);
            servers.add(server);
        }
        source.set(List.of("servers"), servers);

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine.deserialize(source, Servers.class));

        assertEquals(List.of("servers", 1, "port"), error.getConfigPath());
    }

    @Test
    void anUnknownConstantIsAnErrorThatListsTheAcceptedNames() {
        Config source = Config.inMemory();
        source.set(List.of("mode"), "DELTA");

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine.deserialize(source, Moded.class));

        assertEquals(List.of("mode"), error.getConfigPath());
        for (Mode mode : Mode.values()) {
            assertTrue(error.getMessage().contains(mode.name()), error.getMessage());
        }
    }

    @Test
    void aDateThatIsNotOneNamesThePathAndTheType() {
        Config source = Config.inMemory();
        source.set(List.of("date"), "not a date");

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine.deserialize(source, Dated.class));

        assertEquals(List.of("date"), error.getConfigPath());
        assertTrue(error.getMessage().contains("java.time.LocalDate"), error.getMessage());
    }

    @Test
    void aSerializerThatFailsOnWriteNamesThePath() {
        SerdeException error = assertThrows(SerdeException.class,
                () -> engine.serializeFields(new Broken(), Config.inMemory()));

        assertEquals(List.of("broken"), error.getConfigPath());
        boolean found = false;
        for (Throwable cause = error.getCause(); cause != null; cause = cause.getCause()) {
            found |= cause instanceof IllegalStateException;
        }
        assertTrue(found, "the exception of the serializer is a cause");
    }

    @Test
    void onlyARecordCanBeReadIntoARecord() {
        assertThrows(IllegalArgumentException.class,
                () -> engine.deserializeToRecord(Config.inMemory(), (Class) Port.class));
    }
}
