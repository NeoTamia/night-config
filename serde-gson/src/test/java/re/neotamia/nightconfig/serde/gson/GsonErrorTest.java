package re.neotamia.nightconfig.serde.gson;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonIOException;
import com.google.gson.annotations.SerializedName;
import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.serde.SerdeException;
import re.neotamia.nightconfig.json.JsonFormat;
import re.neotamia.nightconfig.toml.TomlFormat;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The errors of the Gson engine (contract engine-modules G6, FR-012, FR-015, FR-017, SC-003): every
 * failure is a {@link SerdeException} whose cause is the Gson exception and whose
 * {@link SerdeException#getConfigPath()} is the path of the value in question.
 */
class GsonErrorTest {

    interface Contract {
    }

    abstract static class AbstractInner {
    }

    static class NoDefaultConstructor {
        private final int value;

        NoDefaultConstructor(int value) {
            this.value = value;
        }
    }

    static class Inner {
        int value = 0;
    }

    static class InterfaceHolder {
        Contract inner = null;
    }

    static class AbstractHolder {
        AbstractInner inner = null;
    }

    static class NoDefaultConstructorHolder {
        NoDefaultConstructor inner = null;
    }

    static class Server {
        int port = 0;
    }

    static class SectionHolder {
        Server section = new Server();
    }

    static class ServerListHolder {
        List<Server> servers = new ArrayList<>();
    }

    enum Level {
        @SerializedName("low")
        LOW,
        HIGH
    }

    static class LevelHolder {
        Level level = Level.LOW;
    }

    static class DateHolder {
        LocalDate date = null;
    }

    /** A type whose adapter refuses to write it. */
    record Failing(int value) {
    }

    static class FailingHolder {
        Failing field = new Failing(1);
    }

    private static GsonSerdeEngine engine() {
        return GsonSerdeEngine.of(new Gson());
    }

    private static Config config() {
        return JsonFormat.fancyInstance().createConfig();
    }

    private static Config section(Config parent, String key) {
        Config section = parent.createSubConfig();
        parent.set(key, section);
        return section;
    }

    @Test
    void anInterfaceFieldNamesTheTypeAndThePath() {
        Config source = config();
        section(source, "inner").set("value", 1);

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().deserialize(source, InterfaceHolder.class));

        assertTrue(error.getMessage().contains(Contract.class.getName()), error.getMessage());
        assertEquals(List.of("inner"), error.getConfigPath());
        assertInstanceOfGson(error);
    }

    @Test
    void anAbstractClassFieldNamesTheTypeAndThePath() {
        Config source = config();
        section(source, "inner").set("value", 1);

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().deserialize(source, AbstractHolder.class));

        assertTrue(error.getMessage().contains(AbstractInner.class.getName()), error.getMessage());
        assertEquals(List.of("inner"), error.getConfigPath());
        assertInstanceOfGson(error);
    }

    @Test
    void aClassWithoutUsableConstructorNamesTheTypeAndThePath() {
        Config source = config();
        section(source, "inner").set("value", 1);

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().deserialize(source, NoDefaultConstructorHolder.class));

        assertTrue(error.getMessage().contains(NoDefaultConstructor.class.getName()),
                error.getMessage());
        assertEquals(List.of("inner"), error.getConfigPath());
        assertInstanceOfGson(error);
    }

    @Test
    void aWronglyTypedValueNamesThePath() {
        Config source = config();
        section(source, "section").set("port", "abc");

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().deserialize(source, SectionHolder.class));

        assertEquals(List.of("section", "port"), error.getConfigPath());
        assertInstanceOfGson(error);
    }

    @Test
    void anErrorInAListCarriesTheIndex() {
        Config source = config();
        List<Object> servers = new ArrayList<>();
        Config first = source.createSubConfig();
        first.set("port", 1);
        Config second = source.createSubConfig();
        second.set("port", "abc");
        servers.add(first);
        servers.add(second);
        source.set("servers", servers);

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().deserialize(source, ServerListHolder.class));

        assertEquals(List.of("servers", 1, "port"), error.getConfigPath());
        assertInstanceOfGson(error);
    }

    @Test
    void anUnknownConstantIsAnErrorThatListsTheAcceptedNames() {
        Config source = config();
        source.set("level", "unknown");

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().deserialize(source, LevelHolder.class));

        assertEquals(List.of("level"), error.getConfigPath());
        assertTrue(error.getMessage().contains("low"), error.getMessage());
        assertTrue(error.getMessage().contains("HIGH"), error.getMessage());
    }

    @Test
    void aValueWithoutJsonRepresentationNamesThePathAndTheType() {
        Config source = TomlFormat.instance().createConfig();
        source.set("date", LocalDate.of(2026, 12, 27));

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().deserialize(source, DateHolder.class));

        assertEquals(List.of("date"), error.getConfigPath());
        assertTrue(error.getMessage().contains(LocalDate.class.getName()), error.getMessage());
    }

    @Test
    void anAdapterErrorOnWriteNamesThePath() {
        Gson gson = new GsonBuilder()
                .registerTypeAdapter(Failing.class, new com.google.gson.TypeAdapter<Failing>() {
                    @Override
                    public void write(com.google.gson.stream.JsonWriter out, Failing value) {
                        throw new IllegalStateException("this type cannot be written");
                    }

                    @Override
                    public Failing read(com.google.gson.stream.JsonReader in) {
                        return new Failing(0);
                    }
                })
                .create();

        SerdeException error = assertThrows(SerdeException.class,
                () -> GsonSerdeEngine.of(gson).serializeFields(new FailingHolder(),
                        JsonFormat.fancyInstance()::createConfig));

        assertEquals(List.of("field"), error.getConfigPath());
        assertNotNull(error.getCause());
    }

    private static void assertInstanceOfGson(SerdeException error) {
        Throwable cause = error.getCause();
        assertNotNull(cause, "the cause of " + error.getMessage() + " is null");
        assertTrue(cause instanceof JsonIOException
                        || cause instanceof com.google.gson.JsonParseException
                        || cause instanceof IllegalStateException,
                "unexpected cause: " + cause.getClass().getName());
    }
}
