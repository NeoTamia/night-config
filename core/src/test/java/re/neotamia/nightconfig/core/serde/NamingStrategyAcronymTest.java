package re.neotamia.nightconfig.core.serde;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import re.neotamia.nightconfig.core.Config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Word splitting of {@link NamingStrategy#SNAKE_CASE} and {@link NamingStrategy#KEBAB_CASE} around
 * acronyms: {@code maxHPValue} gives {@code max_hp_value} and {@code max-hp-value}, not
 * {@code max_hpvalue} and {@code max-hpvalue}.
 * <p>
 * The rule shared by the two strategies is: an uppercase letter starts a word when the previous
 * character is a lowercase letter or a digit, or when it follows an uppercase letter and is
 * followed by a lowercase letter, which makes it the last letter of an acronym. A lone plural
 * {@code s} stays in the acronym, so {@code userIDs} gives {@code user_ids}. A digit stays in the
 * previous word, so {@code item2D} gives {@code item2_d}: the capital after the digit starts a word
 * and the digit stays with {@code item}. Leading and trailing separators are kept verbatim, while a
 * run of separators between two words becomes a single separator.
 */
class NamingStrategyAcronymTest {

    @ParameterizedTest(name = "{0} -> {1} / {2}")
    @CsvSource(delimiter = '|', textBlock = """
            # An uppercase letter after a lowercase letter or a digit starts a word
            userName     | user_name     | user-name
            posX         | pos_x         | pos-x
            level2Boss   | level2_boss   | level2-boss
            # The last capital of an acronym starts a new word
            HTTPServer   | http_server   | http-server
            maxHPValue   | max_hp_value  | max-hp-value
            IOStream     | io_stream     | io-stream
            userID       | user_id       | user-id
            URL          | url           | url
            getURL       | get_url       | get-url
            parseXMLFile | parse_xml_file | parse-xml-file
            HTTPMethod   | http_method   | http-method
            XMLParser    | xml_parser    | xml-parser
            HTTPStatus   | http_status   | http-status
            # A lone plural s stays in the acronym instead of starting a word of its own
            userIDs      | user_ids      | user-ids
            URLs         | urls          | urls
            allowedIPs   | allowed_ips   | allowed-ips
            IDsList      | ids_list      | ids-list
            # The exception is a lone s only: a longer lowercase run after the capital still makes
            # it the last letter of the acronym, so both capitals of "max ID size" split
            maxIDsize    | max_i_dsize   | max-i-dsize
            # A digit stays in the previous word, the capital that follows it starts a new one
            item2D       | item2_d       | item2-d
            get2FACode   | get2_fa_code  | get2-fa-code
            B2B          | b2_b          | b2-b
            # A caseless letter (here 名, U+540D) is neither a word start nor a word boundary
            \u540DValue  | \u540Dvalue   | \u540Dvalue
            # A leading capital does not add a separator
            UserName     | user_name     | user-name
            # A run of separators between two words becomes one separator
            user_name    | user_name     | user-name
            user-name    | user_name     | user-name
            user_Name    | user_name     | user-name
            user-_Name   | user_name     | user-name
            User__Name   | user_name     | user-name
            # Leading and trailing separators are kept verbatim, so _value and value differ
            _value       | _value        | _value
            value_       | value_        | value_
            userName_    | user_name_    | user-name_
            __userName   | __user_name   | __user-name
            # A name without any lowercase letter is a constant
            MAX_VALUE    | max_value     | max-value
            simple       | simple        | simple
            # Known limits: a mixed-case token is not an acronym, users can set such a key with
            # @SerdeKey, so these two rows pin the limitation instead of hiding it
            IPv4Address  | i_pv4_address | i-pv4-address
            OAuth2       | o_auth2       | o-auth2
            """)
    void splitsAcronyms(final String input, final String snake, final String kebab) {
        assertEquals(snake, NamingStrategy.SNAKE_CASE.transformName(input));
        assertEquals(kebab, NamingStrategy.KEBAB_CASE.transformName(input));
    }

    /** {@code null} and empty names are returned unchanged, as before. */
    @Test
    void nullAndEmptyAreUnchanged() {
        NamingStrategy[] strategies = { NamingStrategy.SNAKE_CASE, NamingStrategy.KEBAB_CASE };
        for (NamingStrategy strategy : strategies) {
            assertNull(strategy.transformName(null));
            assertEquals("", strategy.transformName(""));
        }
    }

    /** A name made only of separators has no word to join, so it is returned unchanged. */
    @Test
    void namesMadeOnlyOfSeparatorsAreUnchanged() {
        NamingStrategy[] strategies = { NamingStrategy.SNAKE_CASE, NamingStrategy.KEBAB_CASE };
        for (NamingStrategy strategy : strategies) {
            for (String name : new String[] { "_", "-", "__", "__-", "$", "$$" }) {
                assertEquals(name, strategy.transformName(name), "unexpected " + strategy + " of " + name);
            }
        }
    }

    /**
     * Characters outside the basic multilingual plane are read by code point instead of by
     * {@code char}, so a non-BMP letter is not deleted: {@code \uD835\uDC00} is MATHEMATICAL BOLD
     * CAPITAL A, which has no lowercase mapping and no case-insensitive word split.
     */
    @Test
    void charactersOutsideTheBmpAreKept() {
        String input = "\uD835\uDC00bc";
        assertEquals(input, NamingStrategy.SNAKE_CASE.transformName(input));
        assertEquals(input, NamingStrategy.KEBAB_CASE.transformName(input));

        String name = "user\uD835\uDC00Name";
        assertEquals("user_\uD835\uDC00_name", NamingStrategy.SNAKE_CASE.transformName(name));
        assertEquals("user-\uD835\uDC00-name", NamingStrategy.KEBAB_CASE.transformName(name));
    }

    /** A separator of the input never doubles, whichever strategy reads it. */
    @Test
    void mixedSeparatorsAreCollapsed() {
        assertEquals("user_name", NamingStrategy.SNAKE_CASE.transformName("user-_Name"));
        assertEquals("user-name", NamingStrategy.KEBAB_CASE.transformName("user-_Name"));
        assertEquals("user_name", NamingStrategy.SNAKE_CASE.transformName("User__Name"));
        assertEquals("user-name", NamingStrategy.KEBAB_CASE.transformName("User__Name"));
        assertEquals("_user_name", NamingStrategy.SNAKE_CASE.transformName("_user__Name"));
        assertEquals("_user-name", NamingStrategy.KEBAB_CASE.transformName("_user__Name"));
    }

    static class AcronymFields {
        public int maxHPValue = 42;
        public int userIDs = 7;
    }

    /** The keys written by the serializer follow the same splitting. */
    @Test
    void serializationUsesTheSplitKeys() {
        ObjectSerializer kebab = ObjectSerializer.builder()
                .withNamingStrategy(NamingStrategy.KEBAB_CASE).build();
        ObjectSerializer snake = ObjectSerializer.builder()
                .withNamingStrategy(NamingStrategy.SNAKE_CASE).build();

        Config kebabConfig = kebab.serializeFields(new AcronymFields(), Config::inMemory);
        assertTrue(kebabConfig.contains("max-hp-value"), "unexpected keys: " + kebabConfig);
        assertEquals(42, kebabConfig.getInt("max-hp-value"));
        assertTrue(kebabConfig.contains("user-ids"), "unexpected keys: " + kebabConfig);
        assertEquals(7, kebabConfig.getInt("user-ids"));

        Config snakeConfig = snake.serializeFields(new AcronymFields(), Config::inMemory);
        assertTrue(snakeConfig.contains("max_hp_value"), "unexpected keys: " + snakeConfig);
        assertEquals(42, snakeConfig.getInt("max_hp_value"));
        assertTrue(snakeConfig.contains("user_ids"), "unexpected keys: " + snakeConfig);
        assertEquals(7, snakeConfig.getInt("user_ids"));
    }
}
