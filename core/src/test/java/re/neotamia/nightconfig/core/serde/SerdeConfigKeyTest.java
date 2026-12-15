package re.neotamia.nightconfig.core.serde;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.serde.annotations.SerdeComment;
import re.neotamia.nightconfig.core.serde.annotations.SerdeConfig;
import re.neotamia.nightconfig.core.serde.annotations.SerdeKey;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Key of a field annotated with {@code @SerdeConfig}: a non-blank {@code key} wins, then a standalone
 * {@code @SerdeKey}, then the naming strategy, exactly like a field without {@code @SerdeConfig}.
 */
class SerdeConfigKeyTest {

    static class Commented {
        @SerdeConfig(comments = @SerdeComment("Maximum number of players"))
        int maxPlayers = 8;

        @SerdeComment("Name of the server")
        String serverName = "survival";
    }

    static class Explicit {
        @SerdeConfig(key = "explicitKey", comments = @SerdeComment("x"))
        int maxPlayers = 8;
    }

    static class WithSerdeKey {
        @SerdeConfig(comments = @SerdeComment("x"))
        @SerdeKey("fromSerdeKey")
        int maxPlayers = 8;
    }

    static class BothKeys {
        @SerdeConfig(key = "fromConfig")
        @SerdeKey("fromSerdeKey")
        int maxPlayers = 8;
    }

    static class Section {
        @SerdeConfig(comments = @SerdeComment("Seconds before a player is kicked"))
        int idleTimeout = 30;
    }

    static class Outer {
        @SerdeConfig(comments = @SerdeComment("Network settings"))
        Section networkSettings = new Section();
    }

    record Settings(@SerdeConfig(comments = @SerdeComment("x")) int maxPlayers, String serverName) {
    }

    private static ObjectSerializer serializer(final NamingStrategy strategy) {
        return ObjectSerializer.builder().withNamingStrategy(strategy).build();
    }

    private static ObjectDeserializer deserializer(final NamingStrategy strategy) {
        return ObjectDeserializer.builder().withNamingStrategy(strategy).build();
    }

    @Test
    void serdeConfigWithoutKeyUsesKebabCaseOnWrite() {
        final CommentedConfig config = serializer(NamingStrategy.KEBAB_CASE)
                .serializeFields(new Commented(), CommentedConfig::inMemory);

        assertTrue(config.contains(List.of("max-players")), "the key must follow the naming strategy: " + config);
        assertFalse(config.contains(List.of("maxPlayers")), "the raw field name must not be written: " + config);
        assertEquals("Maximum number of players", config.getComment(List.of("max-players")));
        assertTrue(config.contains(List.of("server-name")), config.toString());
    }

    @Test
    void serdeConfigWithoutKeyUsesKebabCaseOnRead() {
        final Config config = Config.inMemory();
        config.set(List.of("max-players"), 20);
        config.set(List.of("server-name"), "creative");

        final Commented read = deserializer(NamingStrategy.KEBAB_CASE).deserializeFields(config, Commented::new);
        assertEquals(20, read.maxPlayers);
        assertEquals("creative", read.serverName);
    }

    @Test
    void serdeConfigWithoutKeyUsesSnakeCaseOnWriteAndRead() {
        final Config config = serializer(NamingStrategy.SNAKE_CASE).serializeFields(new Commented(), Config::inMemory);
        assertTrue(config.contains(List.of("max_players")), "the key must follow the naming strategy: " + config);

        config.set(List.of("max_players"), 42);
        final Commented read = deserializer(NamingStrategy.SNAKE_CASE).deserializeFields(config, Commented::new);
        assertEquals(42, read.maxPlayers);
    }

    @Test
    void serdeConfigKeyIsUsedAsIs() {
        final Config config = serializer(NamingStrategy.KEBAB_CASE).serializeFields(new Explicit(), Config::inMemory);
        assertTrue(config.contains(List.of("explicitKey")), "an explicit key is not transformed: " + config);
        assertFalse(config.contains(List.of("max-players")), config.toString());

        config.set(List.of("explicitKey"), 3);
        final Explicit read = deserializer(NamingStrategy.KEBAB_CASE).deserializeFields(config, Explicit::new);
        assertEquals(3, read.maxPlayers);
    }

    @Test
    void serdeConfigWithoutKeyFallsBackToSerdeKey() {
        final Config config =
                serializer(NamingStrategy.KEBAB_CASE).serializeFields(new WithSerdeKey(), Config::inMemory);
        assertTrue(config.contains(List.of("fromSerdeKey")), "@SerdeKey must be used: " + config);

        config.set(List.of("fromSerdeKey"), 4);
        final WithSerdeKey read =
                deserializer(NamingStrategy.KEBAB_CASE).deserializeFields(config, WithSerdeKey::new);
        assertEquals(4, read.maxPlayers);
    }

    @Test
    void serdeConfigKeyWinsOverSerdeKey() {
        final Config config = serializer(NamingStrategy.KEBAB_CASE).serializeFields(new BothKeys(), Config::inMemory);
        assertTrue(config.contains(List.of("fromConfig")), "@SerdeConfig.key must win: " + config);
        assertFalse(config.contains(List.of("fromSerdeKey")), config.toString());
    }

    @Test
    void recordComponentWithSerdeConfigUsesTheNamingStrategy() {
        final Settings settings = new Settings(12, "hub");
        final Config config = serializer(NamingStrategy.KEBAB_CASE).serializeFields(settings, Config::inMemory);
        assertTrue(config.contains(List.of("max-players")), "the key must follow the naming strategy: " + config);

        final Settings read = deserializer(NamingStrategy.KEBAB_CASE).deserializeToRecord(config, Settings.class);
        assertEquals(settings, read);
    }

    @Test
    void nestedSectionWithSerdeConfigUsesTheNamingStrategy() {
        final CommentedConfig config = serializer(NamingStrategy.KEBAB_CASE)
                .serializeFields(new Outer(), CommentedConfig::inMemory);
        assertTrue(config.contains(List.of("network-settings", "idle-timeout")),
                "the section and its entry must follow the naming strategy: " + config);
        assertEquals("Network settings", config.getComment(List.of("network-settings")));

        config.set(List.of("network-settings", "idle-timeout"), 60);
        final Outer read = deserializer(NamingStrategy.KEBAB_CASE).deserializeFields(config, Outer::new);
        assertEquals(60, read.networkSettings.idleTimeout);
    }
}
