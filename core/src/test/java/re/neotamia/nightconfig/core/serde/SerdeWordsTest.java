package re.neotamia.nightconfig.core.serde;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.serde.annotations.SerdeComment;
import re.neotamia.nightconfig.core.serde.annotations.SerdeConfig;
import re.neotamia.nightconfig.core.serde.annotations.SerdeKey;
import re.neotamia.nightconfig.core.serde.annotations.SerdeWords;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Key of a field annotated with {@code @SerdeWords}: the words are joined by the naming strategy of the
 * (de)serializer, so that each format gets the key of its own convention.
 */
class SerdeWordsTest {

    /** Field names that the naming strategies split badly, and the words that fix them. */
    static class Hardware {
        @SerdeWords({"max", "hp", "value"})
        int maxHPValue = 100;

        @SerdeWords({"ipv4", "address"})
        String IPv4Address = "10.0.0.1";
    }

    private static ObjectSerializer serializer(final NamingStrategy strategy) {
        return ObjectSerializer.builder().withNamingStrategy(strategy).build();
    }

    private static ObjectDeserializer deserializer(final NamingStrategy strategy) {
        return ObjectDeserializer.builder().withNamingStrategy(strategy).build();
    }

    private static void roundTrip(final NamingStrategy strategy, final String hpKey, final String ipKey) {
        final Config config = serializer(strategy).serializeFields(new Hardware(), Config::inMemory);
        assertTrue(config.contains(hpKey), "expected the key " + hpKey + ": " + config);
        assertTrue(config.contains(ipKey), "expected the key " + ipKey + ": " + config);
        assertFalse(config.contains("maxHPValue"), "the field name must not be written: " + config);
        assertFalse(config.contains("IPv4Address"), "the field name must not be written: " + config);

        final Hardware read = deserializer(strategy).deserializeFields(config, Hardware::new);
        assertEquals(100, read.maxHPValue);
        assertEquals("10.0.0.1", read.IPv4Address);
    }

    @Test
    void identityJoinsTheWordsInCamelCase() {
        roundTrip(NamingStrategy.IDENTITY, "maxHpValue", "ipv4Address");
    }

    @Test
    void snakeCaseJoinsTheWordsWithUnderscores() {
        roundTrip(NamingStrategy.SNAKE_CASE, "max_hp_value", "ipv4_address");
    }

    @Test
    void kebabCaseJoinsTheWordsWithHyphens() {
        roundTrip(NamingStrategy.KEBAB_CASE, "max-hp-value", "ipv4-address");
    }

    @Test
    void camelCaseJoinsTheWordsInCamelCase() {
        roundTrip(NamingStrategy.CAMEL_CASE, "maxHpValue", "ipv4Address");
    }

    @Test
    void pascalCaseJoinsTheWordsWithACapitalOnEachWord() {
        roundTrip(NamingStrategy.PASCAL_CASE, "MaxHpValue", "Ipv4Address");
    }

    /** A strategy written as a lambda keeps the default {@code transformWords}: camel join, then the lambda. */
    @Test
    void aCustomStrategyGetsTheCamelJoinThenItsOwnTransformation() {
        final NamingStrategy upper = name -> name.toUpperCase(Locale.ROOT);

        final Config config = serializer(upper).serializeFields(new Hardware(), Config::inMemory);
        assertTrue(config.contains("MAXHPVALUE"), "camel join then upper case: " + config);
        assertTrue(config.contains("IPV4ADDRESS"), "camel join then upper case: " + config);

        final Hardware read = deserializer(upper).deserializeFields(config, Hardware::new);
        assertEquals(100, read.maxHPValue);
        assertEquals("10.0.0.1", read.IPv4Address);
    }

    static class ConfigKeyWins {
        @SerdeConfig(key = "fromConfig")
        @SerdeKey("fromSerdeKey")
        @SerdeWords({"from", "words"})
        int value = 1;
    }

    static class SerdeKeyWins {
        @SerdeKey("fromSerdeKey")
        @SerdeWords({"from", "words"})
        int value = 2;
    }

    static class KeylessConfig {
        @SerdeConfig(comments = @SerdeComment("Maximum number of players"))
        @SerdeWords({"max", "players"})
        int value = 8;
    }

    @Test
    void serdeConfigKeyWinsOverSerdeKeyAndWords() {
        final Config config =
                serializer(NamingStrategy.KEBAB_CASE).serializeFields(new ConfigKeyWins(), Config::inMemory);
        assertTrue(config.contains("fromConfig"), "an explicit key is not split: " + config);
        assertFalse(config.contains("fromSerdeKey"), config.toString());
        assertFalse(config.contains("from-words"), config.toString());

        config.set("fromConfig", 5);
        assertEquals(5, deserializer(NamingStrategy.KEBAB_CASE).deserializeFields(config, ConfigKeyWins::new).value);
    }

    @Test
    void serdeKeyWinsOverWords() {
        final Config config = serializer(NamingStrategy.KEBAB_CASE).serializeFields(new SerdeKeyWins(), Config::inMemory);
        assertTrue(config.contains("fromSerdeKey"), "@SerdeKey must win over @SerdeWords: " + config);
        assertFalse(config.contains("from-words"), config.toString());

        config.set("fromSerdeKey", 6);
        assertEquals(6, deserializer(NamingStrategy.KEBAB_CASE).deserializeFields(config, SerdeKeyWins::new).value);
    }

    @Test
    void aSerdeConfigWithoutKeyUsesTheWords() {
        final CommentedConfig config =
                serializer(NamingStrategy.KEBAB_CASE).serializeFields(new KeylessConfig(), CommentedConfig::inMemory);
        assertTrue(config.contains(List.of("max-players")), "the words must win over the field name: " + config);
        assertFalse(config.contains(List.of("value")), config.toString());
        assertEquals("Maximum number of players", config.getComment(List.of("max-players")));

        config.set(List.of("max-players"), 16);
        assertEquals(16, deserializer(NamingStrategy.KEBAB_CASE).deserializeFields(config, KeylessConfig::new).value);
    }

    record Server(@SerdeWords({"max", "players"}) int slots, @SerdeWords({"server", "name"}) String label) {
    }

    @Test
    void recordComponentsUseTheWords() {
        final Config config = serializer(NamingStrategy.KEBAB_CASE)
                .serializeFields(new Server(8, "survival"), Config::inMemory);
        assertTrue(config.contains("max-players"), "the words must win over the component name: " + config);
        assertTrue(config.contains("server-name"), config.toString());

        final Server read = deserializer(NamingStrategy.KEBAB_CASE).deserializeToRecord(config, Server.class);
        assertEquals(new Server(8, "survival"), read);
    }

    /** A class whose own fields use {@code @SerdeWords}, used as a nested value. */
    static class Fan {
        @SerdeWords({"fan", "speed"})
        int fanSpeed = 3;
    }

    static class Rack {
        @SerdeWords({"main", "fan"})
        Fan mainFan = new Fan();

        @SerdeWords({"extra", "fans"})
        List<Fan> extraFans = new ArrayList<>(List.of(new Fan(), new Fan()));
    }

    @Test
    void aNestedObjectAndAListOfThemUseTheWordsOfTheirOwnClass() {
        final Config config = serializer(NamingStrategy.KEBAB_CASE).serializeFields(new Rack(), Config::inMemory);
        assertTrue(config.contains("main-fan"), "the nested object takes its key from the words: " + config);
        assertTrue(config.contains("extra-fans"), config.toString());
        assertFalse(config.contains("mainFan"), "the field name must not be written: " + config);

        final Config mainFan = config.getRaw("main-fan");
        assertTrue(mainFan.contains("fan-speed"), "the nested keys use the words of the nested class: " + mainFan);
        assertFalse(mainFan.contains("fanSpeed"), mainFan.toString());

        final List<Config> extraFans = config.getRaw("extra-fans");
        assertEquals(2, extraFans.size(), config.toString());
        assertTrue(extraFans.get(0).contains("fan-speed"), extraFans.toString());

        final Rack read = deserializer(NamingStrategy.KEBAB_CASE).deserializeFields(config, Rack::new);
        assertEquals(3, read.mainFan.fanSpeed);
        assertEquals(2, read.extraFans.size());
        assertEquals(3, read.extraFans.get(1).fanSpeed);
    }

    static class NoWord {
        @SerdeWords({})
        int value = 1;
    }

    static class EmptyWord {
        @SerdeWords({"max", ""})
        int value = 1;
    }

    static class HyphenatedWord {
        @SerdeWords({"max-hp", "value"})
        int value = 1;
    }

    static class SpacedWord {
        @SerdeWords({"max hp", "value"})
        int value = 1;
    }

    private static String messageOf(final Object instance) {
        final SerdeException exception = assertThrows(SerdeException.class,
                () -> serializer(NamingStrategy.KEBAB_CASE).serializeFields(instance, Config::inMemory));
        final String message = String.valueOf(exception.getMessage());
        assertTrue(message.contains(instance.getClass().getSimpleName()), "the message must name the class: " + message);
        assertTrue(message.contains("value"), "the message must name the field: " + message);
        return message;
    }

    @Test
    void anEmptyArrayOfWordsIsRejected() {
        final String message = messageOf(new NoWord());
        assertTrue(message.contains("at least one word"), message);
    }

    @Test
    void anEmptyWordIsRejected() {
        assertTrue(messageOf(new EmptyWord()).contains("\"\""), "the message must show the bad word");
    }

    @Test
    void aWordWithAHyphenIsRejected() {
        assertTrue(messageOf(new HyphenatedWord()).contains("max-hp"), "the message must show the bad word");
    }

    @Test
    void aWordWithASpaceIsRejected() {
        assertTrue(messageOf(new SpacedWord()).contains("max hp"), "the message must show the bad word");
    }

    /** The words are resolved on the way in too, so a bad annotation fails before anything is read. */
    @Test
    void anInvalidWordIsRejectedWhenDeserializing() {
        final Config config = Config.inMemory();
        config.set("value", 5);

        final SerdeException exception = assertThrows(SerdeException.class,
                () -> deserializer(NamingStrategy.KEBAB_CASE).deserializeFields(config, EmptyWord::new));
        final String message = String.valueOf(exception.getMessage());
        assertTrue(message.contains(EmptyWord.class.getSimpleName()), "the message must name the class: " + message);
        assertTrue(message.contains("value"), "the message must name the field: " + message);
    }

    record BrokenComponent(@SerdeWords({"max-hp"}) int value) {
    }

    @Test
    void anInvalidWordIsRejectedOnARecordComponent() {
        final Config config = Config.inMemory();
        config.set("value", 5);

        final SerdeException exception = assertThrows(SerdeException.class,
                () -> deserializer(NamingStrategy.KEBAB_CASE).deserializeToRecord(config, BrokenComponent.class));
        final String message = String.valueOf(exception.getMessage());
        assertTrue(message.contains(BrokenComponent.class.getSimpleName()),
                "the message must name the class: " + message);
        assertTrue(message.contains("value"), "the message must name the field: " + message);
    }

    /** A word that starts with a digit is not glued to the previous one by a separator. */
    static class TwoFactor {
        @SerdeWords({"get", "2fa", "code"})
        int code = 1;
    }

    private static void assertDigitKeys(final NamingStrategy strategy, final String expectedKey) {
        final Config config = serializer(strategy).serializeFields(new TwoFactor(), Config::inMemory);
        assertTrue(config.contains(expectedKey), "expected the key " + expectedKey + ": " + config);

        final TwoFactor read = deserializer(strategy).deserializeFields(config, TwoFactor::new);
        assertEquals(1, read.code);
    }

    @Test
    void aWordStartingWithADigitIsKeptWholeByIdentity() {
        assertDigitKeys(NamingStrategy.IDENTITY, "get2faCode");
    }

    @Test
    void aWordStartingWithADigitIsKeptWholeBySnakeCase() {
        assertDigitKeys(NamingStrategy.SNAKE_CASE, "get_2fa_code");
    }

    @Test
    void aWordStartingWithADigitIsKeptWholeByKebabCase() {
        assertDigitKeys(NamingStrategy.KEBAB_CASE, "get-2fa-code");
    }

    @Test
    void aWordStartingWithADigitIsKeptWholeByCamelCase() {
        assertDigitKeys(NamingStrategy.CAMEL_CASE, "get2faCode");
    }

    @Test
    void aWordStartingWithADigitIsKeptWholeByPascalCase() {
        assertDigitKeys(NamingStrategy.PASCAL_CASE, "Get2faCode");
    }

    @Test
    void transformWordsJoinsTheWordsPerStrategy() {
        final List<String> words = List.of("max", "hp", "value");

        assertEquals("maxHpValue", NamingStrategy.IDENTITY.transformWords(words));
        assertEquals("max_hp_value", NamingStrategy.SNAKE_CASE.transformWords(words));
        assertEquals("max-hp-value", NamingStrategy.KEBAB_CASE.transformWords(words));
        assertEquals("maxHpValue", NamingStrategy.CAMEL_CASE.transformWords(words));
        assertEquals("MaxHpValue", NamingStrategy.PASCAL_CASE.transformWords(words));
        assertEquals("maxHpValue", NamingStrategy.CAMEL_CASE.transformWords(List.of("max", "HP", "VALUE")));
    }

    @Test
    void transformWordsOfASingleWordDoesNotAddASeparator() {
        final List<String> words = List.of("ipv4");

        assertEquals("ipv4", NamingStrategy.IDENTITY.transformWords(words));
        assertEquals("ipv4", NamingStrategy.SNAKE_CASE.transformWords(words));
        assertEquals("ipv4", NamingStrategy.KEBAB_CASE.transformWords(words));
        assertEquals("ipv4", NamingStrategy.CAMEL_CASE.transformWords(words));
        assertEquals("Ipv4", NamingStrategy.PASCAL_CASE.transformWords(words));
    }

    /**
     * {@code @SerdeWords} rejects an empty word, but the join helpers of {@link Util} stay tolerant,
     * so a direct {@code transformWords} call with an empty word does not throw.
     */
    @Test
    void theJoinHelpersTolerateAnEmptyWord() {
        final List<String> words = List.of("max", "", "value");

        assertEquals("max_value", Util.joinWords(words, "_"));
        assertEquals("maxValue", Util.joinCamelCase(words));
        assertEquals("MaxValue", Util.joinPascalCase(words));
    }
}
