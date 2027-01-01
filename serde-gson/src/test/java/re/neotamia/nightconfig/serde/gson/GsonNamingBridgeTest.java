package re.neotamia.nightconfig.serde.gson;

import com.google.gson.FieldNamingPolicy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.annotations.SerializedName;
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

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The naming strategy of the fork applied to Gson (FR-042, US2-4 to US2-6, contract G9).
 */
class GsonNamingBridgeTest {

    public static final class Stats {
        public int maxHP = 20;

        @SerdeConfig(comments = @SerdeComment("The name of the account"))
        public String userName = "steve";

        @SerializedName("shown-as")
        public String displayName = "Steve";
    }

    private static GsonSerdeEngine kebab() {
        return GsonSerdeEngine.builder(new Gson()).namingStrategy(NamingStrategy.KEBAB_CASE)
                .build();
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
        assertEquals(20, (int) written.get(List.of("max-hp")));
    }

    @Test
    void thePolicyOfGsonGivesAnotherKeyThanTheStrategyOfTheFork() {
        GsonSerdeEngine engine = GsonSerdeEngine.of(new GsonBuilder()
                .setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_DASHES).create());

        Config written = engine.serializeFields(new Stats(), Config::inMemory);

        assertEquals(List.of("max-h-p", "user-name", "shown-as"), keys(written));
    }

    @Test
    void aSerializedNameWinsOverTheBridge() {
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
        assertTrue(actual.contains(List.of("user-name")));
        assertEquals("The name of the account", actual.getComment(List.of("user-name")));
    }

    @Test
    void theBridgeOnTheBuilderOfTheDeveloperGivesTheKeysOfTheOption() {
        GsonSerdeEngine bridged = GsonSerdeEngine.of(new GsonBuilder()
                .setFieldNamingStrategy(GsonNamingBridge.of(NamingStrategy.KEBAB_CASE)).create());

        Config expected = kebab().serializeFields(new Stats(), Config::inMemory);
        Config actual = bridged.serializeFields(new Stats(), Config::inMemory);

        ConfigAssertions.assertSameConfig(expected, actual);
        Stats read = bridged.deserialize(expected, Stats.class);
        assertEquals("steve", read.userName);
        assertEquals(20, read.maxHP);
    }

    @Test
    void theBridgeRefusesANullStrategy() {
        assertThrows(NullPointerException.class, () -> GsonNamingBridge.of(null));
        assertThrows(NullPointerException.class,
                () -> GsonSerdeEngine.builder(new Gson()).namingStrategy(null));
    }

    @Test
    void aTomlFileOfTheDefaultEngineIsReadAndRewrittenByGson() {
        MetadataModel model = new MetadataModel();
        SerdeContext reference = SerdeContext.builder()
                .withNamingStrategy(NamingStrategy.KEBAB_CASE).build();
        CommentedConfig byDefault = TomlFormat.newConfig();
        reference.getConfigSerializer().serializeFields(model, byDefault);
        String file = TomlFormat.instance().createWriter().writeToString(byDefault);
        Config parsed = TomlFormat.instance().createParser().parse(file);

        GsonSerdeEngine engine = kebab();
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
            assertTrue(known.contains(key), "Gson knows the key " + key);
        }
    }
}
