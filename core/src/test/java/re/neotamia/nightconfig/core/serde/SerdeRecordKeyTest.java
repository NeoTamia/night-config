package re.neotamia.nightconfig.core.serde;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.serde.annotations.SerdeKey;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Deserialization of records: a component is read with the same key it is written with, that is
 * {@code @SerdeKey} (or {@code @SerdeConfig}) first, then the naming strategy of the deserializer
 * (spec 001, FR-024).
 */
class SerdeRecordKeyTest {

    record Settings(int maxPlayers, String serverName) {
    }

    record Renamed(int id, @SerdeKey("custom") String name) {
    }

    record Position(int x, int y) {
    }

    static class Meta {
        int level;
    }

    record Wrapped(Position position, Meta meta) {
    }

    /** (a) A round trip with a naming strategy reads the transformed keys. */
    @Test
    void roundTripUsesTheNamingStrategy() {
        ObjectSerializer serializer = ObjectSerializer.builder().withNamingStrategy(NamingStrategy.SNAKE_CASE).build();
        ObjectDeserializer deserializer = ObjectDeserializer.builder().withNamingStrategy(NamingStrategy.SNAKE_CASE)
                .build();
        Settings settings = new Settings(8, "survival");

        Config config = serializer.serializeFields(settings, Config::inMemory);
        assertTrue(config.contains("max_players"), "the serializer must write the transformed key: " + config);

        Settings read = deserializer.deserializeToRecord(config, Settings.class);
        assertEquals(settings, read);
    }

    /** (b) A component annotated with {@code @SerdeKey} is read from its annotation. */
    @Test
    void readsTheSerdeKeyOfAComponent() {
        ObjectDeserializer deserializer = ObjectDeserializer.standard();
        Config config = Config.inMemory();
        config.set("id", 5);
        config.set("custom", "value");

        Renamed renamed = deserializer.deserializeToRecord(config, Renamed.class);
        assertEquals(5, renamed.id());
        assertEquals("value", renamed.name());
    }

    /** (c) A component that is a record or a plain object is read from a sub-configuration. */
    @Test
    void readsNestedRecordsAndPojos() {
        ObjectDeserializer deserializer = ObjectDeserializer.standard();
        Config config = Config.inMemory();
        config.set("position.x", 1);
        config.set("position.y", 2);
        config.set("meta.level", 3);

        Wrapped wrapped = deserializer.deserializeToRecord(config, Wrapped.class);
        assertEquals(new Position(1, 2), wrapped.position());
        assertEquals(3, wrapped.meta().level);
    }

    /** (d) A missing component is reported with the record and the key it expected. */
    @Test
    void missingComponentMessageNamesTheRecordAndTheKey() {
        ObjectDeserializer deserializer = ObjectDeserializer.standard();
        Config config = Config.inMemory();
        config.set("serverName", "survival");

        SerdeException exception = assertThrows(SerdeException.class,
                () -> deserializer.deserializeToRecord(config, Settings.class));
        String message = String.valueOf(exception.getMessage());
        assertTrue(message.contains("Settings"), "the message must name the record: " + message);
        assertTrue(message.contains("maxPlayers"), "the message must name the missing key: " + message);
    }
}
