package re.neotamia.nightconfig.serde.jackson;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.KeyEntry;
import re.neotamia.nightconfig.core.serde.NamingStrategy;
import re.neotamia.nightconfig.core.serde.ObjectSerializer;
import re.neotamia.nightconfig.core.serde.SerdeContext;
import re.neotamia.nightconfig.core.serde.TypeKeys;
import re.neotamia.nightconfig.core.serde.annotations.SerdeComment;
import re.neotamia.nightconfig.core.serde.annotations.SerdeConfig;
import re.neotamia.nightconfig.serde.testkit.ConfigAssertions;
import re.neotamia.nightconfig.serde.testkit.model.MetadataModel;
import re.neotamia.nightconfig.toml.TomlFormat;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The naming strategy of the fork applied to Jackson (FR-042, US2-4 to US2-6, contract J6): the
 * properties are taken from the public fields, and a {@code @JsonProperty} with a name wins.
 */
class JacksonNamingBridgeTest {

    public static final class Stats {
        public int maxHP = 20;

        @SerdeConfig(comments = @SerdeComment("The name of the account"))
        public String userName = "steve";

        @JsonProperty("shown-as")
        public String displayName = "Steve";
    }

    private static JacksonSerdeEngine kebab() {
        return JacksonSerdeEngine.builder(JsonMapper.builder().build())
                .namingStrategy(NamingStrategy.KEBAB_CASE).build();
    }

    private static List<String> keys(UnmodifiableConfig config) {
        List<String> keys = new ArrayList<>();
        config.entrySet().forEach(entry -> keys.add(entry.getKey()));
        return keys;
    }

    @Test
    void theBridgeGivesTheKeysOfTheStrategy() {
        Config written = kebab().serializeFields(new Stats(), Config::inMemory);

        assertEquals(List.of("max-hp", "user-name", "shown-as"), keys(written));
    }

    public static final class Acronyms {
        public int userID2Name = 1;
    }

    @Test
    void theStrategyOfJacksonGivesAnotherKeyThanTheStrategyOfTheFork() {
        JacksonSerdeEngine engine = JacksonSerdeEngine.of(JsonMapper.builder()
                .propertyNamingStrategy(PropertyNamingStrategies.KEBAB_CASE).build());

        String byJackson = keys(engine.serializeFields(new Acronyms(), Config::inMemory)).get(0);
        String byTheFork = keys(kebab().serializeFields(new Acronyms(), Config::inMemory)).get(0);

        assertEquals("user-id2-name", byTheFork);
        assertEquals("user-i-d2-name", byJackson);
        assertNotEquals(byTheFork, byJackson);
    }

    @Test
    void aJsonPropertyWinsOverTheBridge() {
        TypeKeys.Section section = (TypeKeys.Section) kebab().describe(Stats.class);

        assertEquals(List.of("max-hp", "user-name", "shown-as"),
                section.entries().stream().map(KeyEntry::key).toList());
    }

    @Test
    void aSerdeConfigWithoutKeyFollowsTheStrategyLikeTheDefaultEngine() {
        Config expected = Config.inMemory();
        ObjectSerializer.builder().withNamingStrategy(NamingStrategy.KEBAB_CASE).build()
                .serializeFields(new Stats(), expected);
        CommentedConfig actual = kebab().serializeFields(new Stats(), CommentedConfig::inMemory);

        assertTrue(expected.contains(List.of("user-name")));
        assertEquals("The name of the account", actual.getComment(List.of("user-name")));
    }

    @Test
    void theBridgeOnTheBuilderOfTheDeveloperGivesTheKeysOfTheOption() {
        JacksonSerdeEngine bridged = JacksonSerdeEngine.of(JsonMapper.builder()
                .propertyNamingStrategy(JacksonNamingBridge.of(NamingStrategy.KEBAB_CASE))
                .build());

        Config expected = kebab().serializeFields(new Stats(), Config::inMemory);
        Config actual = bridged.serializeFields(new Stats(), Config::inMemory);

        ConfigAssertions.assertSameConfig(expected, actual);
        Stats read = bridged.deserialize(expected, Stats.class);
        assertEquals("steve", read.userName);
        assertEquals(20, read.maxHP);
    }

    @Test
    void theBridgeRefusesANullStrategy() {
        assertThrows(NullPointerException.class, () -> JacksonNamingBridge.of(null));
        assertThrows(NullPointerException.class,
                () -> JacksonSerdeEngine.builder(JsonMapper.builder().build())
                        .namingStrategy(null));
    }

    @Test
    void aTomlFileOfTheDefaultEngineIsReadAndRewrittenByJackson() {
        MetadataModel model = new MetadataModel();
        SerdeContext reference = SerdeContext.builder()
                .withNamingStrategy(NamingStrategy.KEBAB_CASE).build();
        CommentedConfig byDefault = TomlFormat.newConfig();
        reference.getConfigSerializer().serializeFields(model, byDefault);
        String file = TomlFormat.instance().createWriter().writeToString(byDefault);
        Config parsed = TomlFormat.instance().createParser().parse(file);

        JacksonSerdeEngine engine = kebab();
        MetadataModel read = engine.deserialize(parsed, MetadataModel.class);
        CommentedConfig rewritten = TomlFormat.newConfig();
        engine.serializeFields(read, rewritten);
        Config reparsed = TomlFormat.instance().createParser()
                .parse(TomlFormat.instance().createWriter().writeToString(rewritten));

        assertEquals(model, read, "every value of the file is read back");
        ConfigAssertions.assertSameConfig(parsed, reparsed);
        Set<String> known = ((TypeKeys.Section) engine.describe(MetadataModel.class)).entries()
                .stream().map(KeyEntry::key).collect(Collectors.toSet());
        for (String key : keys(parsed)) {
            assertTrue(known.contains(key), "Jackson knows the key " + key);
        }
    }
}
