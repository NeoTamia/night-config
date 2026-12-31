package re.neotamia.nightconfig.serde.testkit;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.serde.testkit.Formats.Format;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The shared assertions of the engine suites: deep comparison of two configurations and check that
 * a written configuration carries no engine object. The comparison has to name the path of the
 * difference, since a diff of two configurations of a dozen keys is unreadable otherwise.
 */
class ConfigAssertionsTest {

    /** A class of this package, to check that no value comes from a given package. */
    static class Foreign {
        final String text = "foreign";
    }

    private static Config configWithSection() {
        Config config = Config.inMemory();
        config.set("name", "server");
        Config section = config.createSubConfig();
        section.set("port", 25565);
        section.set("motd", "hello");
        config.set("network", section);
        List<Object> servers = new ArrayList<>();
        Config first = config.createSubConfig();
        first.set("port", 1);
        servers.add(first);
        config.set("servers", servers);
        return config;
    }

    @Test
    void equalConfigurationsPass() {
        ConfigAssertions.assertSameConfig(configWithSection(), configWithSection());
    }

    @Test
    void anotherKeyOrderFails() {
        Config expected = Config.inMemory();
        expected.set("a", 1);
        expected.set("b", 2);
        Config actual = Config.inMemory();
        actual.set("b", 2);
        actual.set("a", 1);

        AssertionError error = assertThrows(AssertionError.class,
                () -> ConfigAssertions.assertSameConfig(expected, actual));

        assertTrue(error.getMessage().contains("a"), error.getMessage());
    }

    @Test
    void anotherValueFailsWithThePath() {
        Config expected = Config.inMemory();
        Config expectedSection = expected.createSubConfig();
        expectedSection.set("port", 25565);
        expected.set("network", expectedSection);
        Config actual = Config.inMemory();
        Config actualSection = actual.createSubConfig();
        actualSection.set("port", 25566);
        actual.set("network", actualSection);

        AssertionError error = assertThrows(AssertionError.class,
                () -> ConfigAssertions.assertSameConfig(expected, actual));

        assertTrue(error.getMessage().contains("network.port"), error.getMessage());
    }

    @Test
    void anotherClassOfValueFails() {
        Config expected = Config.inMemory();
        expected.set("a", 1);
        Config actual = Config.inMemory();
        actual.set("a", 1L);

        AssertionError error = assertThrows(AssertionError.class,
                () -> ConfigAssertions.assertSameConfig(expected, actual));

        assertTrue(error.getMessage().contains("Integer"), error.getMessage());
        assertTrue(error.getMessage().contains("Long"), error.getMessage());
    }

    @Test
    void aSectionAgainstADictionaryFails() {
        Config expected = Config.inMemory();
        expected.set("a", expected.createSubConfig());
        Config actual = Config.inMemory();
        Map<String, Object> dictionary = new LinkedHashMap<>();
        actual.set("a", dictionary);

        assertThrows(AssertionError.class,
                () -> ConfigAssertions.assertSameConfig(expected, actual));
    }

    @Test
    void aListOfAnotherSizeFails() {
        Config expected = Config.inMemory();
        expected.set("a", new ArrayList<>(List.of(1, 2)));
        Config actual = Config.inMemory();
        actual.set("a", new ArrayList<>(List.of(1)));

        assertThrows(AssertionError.class,
                () -> ConfigAssertions.assertSameConfig(expected, actual));
    }

    @Test
    void noForeignClassPasses() {
        Config config = configWithSection();
        config.set("plain", 1);

        ConfigAssertions.assertNoClassesFrom(config, "com.google.gson.", "tools.jackson.");
    }

    @Test
    void aForeignClassInASectionFails() {
        Config config = configWithSection();
        Config section = config.get("network");
        section.set("engine", new Foreign());

        AssertionError error = assertThrows(AssertionError.class,
                () -> ConfigAssertions.assertNoClassesFrom(config,
                        getClass().getPackageName() + "."));

        assertTrue(error.getMessage().contains("network.engine"), error.getMessage());
    }

    @Test
    void aForeignClassInAListFails() {
        Config config = configWithSection();
        List<Object> servers = config.get("servers");
        servers.add(new Foreign());

        AssertionError error = assertThrows(AssertionError.class,
                () -> ConfigAssertions.assertNoClassesFrom(config,
                        getClass().getPackageName() + "."));

        assertTrue(error.getMessage().contains("servers[1]"), error.getMessage());
    }

    @Test
    void aForeignContainerClassInAListFails() {
        Config config = Config.inMemory();
        List<Object> values = new ArrayList<>();
        values.add(java.util.concurrent.CopyOnWriteArrayList.class.getName().isEmpty()
                ? null
                : new java.util.concurrent.CopyOnWriteArrayList<>(List.of(1)));
        config.set("values", values);

        AssertionError error = assertThrows(AssertionError.class,
                () -> ConfigAssertions.assertNoClassesFrom(config, "java.util.concurrent."));

        assertTrue(error.getMessage().contains("values[0]"), error.getMessage());
    }

    @Test
    void aForeignDictionaryInsideAListFails() {
        Config config = Config.inMemory();
        List<Object> values = new ArrayList<>();
        values.add(Collections.unmodifiableMap(new LinkedHashMap<>(Map.of("a", 1))));
        config.set("values", values);

        AssertionError error = assertThrows(AssertionError.class,
                () -> ConfigAssertions.assertNoClassesFrom(config, "java.util.Collections"));

        assertTrue(error.getMessage().contains("values[0]"), error.getMessage());
    }

    @Test
    void theFourFormatsAndTheCommentedOnes() {
        assertEquals(4, Formats.all().size());
        assertEquals(3, Formats.commented().size());
        for (Format commented : Formats.commented()) {
            assertTrue(commented.supportsComments(), commented.name());
            assertTrue(Formats.all().contains(commented), commented.name());
        }
        for (Format format : Formats.all()) {
            assertEquals(format.supportsComments(), Formats.commented().contains(format),
                    format.name());
        }
    }

    @Test
    void everyFormatWritesAndParsesBackItsOwnText() {
        for (Format format : Formats.all()) {
            Config written = configWithSection();
            UnmodifiableConfig readBack = format.parse(format.writeToString(written));

            ConfigAssertions.assertSameConfig(written, readBack);
        }
    }
}
