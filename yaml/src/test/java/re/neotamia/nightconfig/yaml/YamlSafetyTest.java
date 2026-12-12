package re.neotamia.nightconfig.yaml;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.snakeyaml.engine.v2.api.LoadSettings;
import org.snakeyaml.engine.v2.nodes.Node;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.io.ParsingException;
import re.neotamia.nightconfig.core.io.ParsingMode;

import java.io.File;
import java.io.StringReader;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Safety of the two YAML reading paths, for both {@link UnknownTagPolicy} values.
 * <p>
 * The matrix is the one of {@code contracts/yaml-unknown-tags.md} section 2. The documents are
 * hostile on purpose: they carry unknown tags, class names, duplicate, recursive or non-scalar keys,
 * self-referencing structures and an alias bomb. What is checked, for every row:
 * <ul>
 * <li>Y1: no value stored in the configuration is a SnakeYAML Engine node;</li>
 * <li>Y2: no class is loaded nor instantiated from a tag (the counters of {@link SafetyCounters});</li>
 * <li>Y3: a rejected tag names the tag and its line;</li>
 * <li>Y4: no {@code Error} leaves the parser, the self-referencing structures included.</li>
 * </ul>
 */
class YamlSafetyTest {

    private static final String SENTINEL_TAG = "!!re.neotamia.nightconfig.yaml.SafetySentinel";

    /** The two reading paths of the parser. */
    enum ParsingPath {
        /** Destination is a {@link Config}: the parser composes and constructs the document. */
        PLAIN,
        /** Destination is a {@link CommentedConfig}: the parser walks the nodes to keep comments. */
        COMMENTED
    }

    @BeforeEach
    void resetCounters() {
        SafetyCounters.LOADS.set(0);
        SafetyCounters.INSTANCES.set(0);
    }

    @AfterEach
    void nothingWasBuiltFromATag() {
        assertEquals(0, SafetyCounters.LOADS.get(), "a tag loaded a class");
        assertEquals(0, SafetyCounters.INSTANCES.get(), "a tag instantiated a class");
    }

    private static Config destination(ParsingPath path) {
        return path == ParsingPath.PLAIN ? Config.inMemory() : CommentedConfig.inMemory();
    }

    private static Config parse(String yaml, ParsingPath path, UnknownTagPolicy policy) {
        return parse(yaml, path, policy, YamlFormat.LOAD_SETTINGS);
    }

    private static Config parse(String yaml, ParsingPath path, UnknownTagPolicy policy,
                                LoadSettings settings) {
        YamlFormat format = YamlFormat.configuredInstance(
                settings, YamlFormat.DUMP_SETTINGS, policy);
        Config destination = destination(path);
        format.createParser().parse(new StringReader(yaml), destination, ParsingMode.REPLACE);
        assertNoEngineNode(destination);
        return destination;
    }

    private static void assertRejected(String yaml, ParsingPath path, UnknownTagPolicy policy) {
        assertRejected(yaml, path, policy, YamlFormat.LOAD_SETTINGS);
    }

    private static void assertRejected(String yaml, ParsingPath path, UnknownTagPolicy policy,
                                       LoadSettings settings) {
        ParsingException exception = assertThrows(ParsingException.class,
                () -> parse(yaml, path, policy, settings), "the document must be rejected");
        assertNotNullMessage(exception);
    }

    private static ParsingException assertRejectedWith(String yaml, ParsingPath path,
                                                       UnknownTagPolicy policy, String... needles) {
        return assertRejectedWith(yaml, path, policy, YamlFormat.LOAD_SETTINGS, needles);
    }

    private static ParsingException assertRejectedWith(String yaml, ParsingPath path,
                                                       UnknownTagPolicy policy, LoadSettings settings,
                                                       String... needles) {
        ParsingException exception = assertThrows(ParsingException.class,
                () -> parse(yaml, path, policy, settings), "the document must be rejected");
        for (String needle : needles) {
            if (!causeChainMentions(exception, needle)) {
                fail("no message of the cause chain contains '" + needle + "': " + describe(exception));
            }
        }
        return exception;
    }

    /**
     * Parses into a destination that already holds a value, and checks that the refused document
     * left it unchanged.
     */
    private static void assertDestinationUnchanged(String yaml, ParsingPath path,
                                                   UnknownTagPolicy policy) {
        YamlFormat format = YamlFormat.configuredInstance(
                YamlFormat.LOAD_SETTINGS, YamlFormat.DUMP_SETTINGS, policy);
        Config destination = destination(path);
        destination.set("keep", 1);

        assertThrows(ParsingException.class,
                () -> format.createParser().parse(new StringReader(yaml), destination, ParsingMode.REPLACE),
                "the document must be rejected");

        assertEquals(1, destination.size(), "the destination was modified: " + destination);
        assertEquals(1, ((Number) entry(destination, "keep")).intValue(),
                "the destination was modified: " + destination);
    }

    private static void assertNotNullMessage(ParsingException exception) {
        if (exception.getMessage() == null && exception.getCause() == null) {
            fail("the ParsingException carries no message: " + describe(exception));
        }
    }

    private static boolean causeChainMentions(Throwable throwable, String needle) {
        Throwable current = throwable;
        while (current != null) {
            String message = current.getMessage();
            if (message != null && message.contains(needle)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private static String describe(Throwable throwable) {
        StringBuilder builder = new StringBuilder();
        Throwable current = throwable;
        while (current != null) {
            builder.append(current.getClass().getName()).append(": ").append(current.getMessage()).append('\n');
            current = current.getCause();
        }
        return builder.toString();
    }

    /** Reads an entry without inferring a type, which keeps assertEquals unambiguous. */
    private static Object entry(UnmodifiableConfig config, String key) {
        return config.get(key);
    }

    /** Y1: nothing of SnakeYAML Engine is stored in a configuration. */
    private static void assertNoEngineNode(Object value) {
        if (value instanceof UnmodifiableConfig config) {
            for (UnmodifiableConfig.Entry entry : config.entrySet()) {
                assertNoEngineNode(entry.getValue());
            }
            return;
        }
        if (value instanceof List<?> list) {
            for (Object element : list) {
                assertNoEngineNode(element);
            }
            return;
        }
        assertFalse(value instanceof Node, "a SnakeYAML Engine node was stored: " + value);
    }

    /** A scalar with an unknown tag. */
    @ParameterizedTest
    @EnumSource(ParsingPath.class)
    void unknownScalarTag(ParsingPath path) {
        String yaml = "a: !foo bar\n";

        assertRejectedWith(yaml, path, UnknownTagPolicy.REJECT, "foo", "line");

        Config kept = parse(yaml, path, UnknownTagPolicy.KEEP_RAW);
        assertEquals("bar", kept.get("a"));
    }

    /** A sequence with an unknown tag. */
    @ParameterizedTest
    @EnumSource(ParsingPath.class)
    void unknownSequenceTag(ParsingPath path) {
        String yaml = "a: !foo [1, 2]\n";

        assertRejectedWith(yaml, path, UnknownTagPolicy.REJECT, "foo", "line");

        Config kept = parse(yaml, path, UnknownTagPolicy.KEEP_RAW);
        assertEquals(List.of(1, 2), kept.get("a"));
    }

    /** A mapping with an unknown tag. */
    @ParameterizedTest
    @EnumSource(ParsingPath.class)
    void unknownMappingTag(ParsingPath path) {
        String yaml = "a: !foo {b: 1}\n";

        assertRejectedWith(yaml, path, UnknownTagPolicy.REJECT, "foo", "line");

        Config kept = parse(yaml, path, UnknownTagPolicy.KEEP_RAW);
        Object value = kept.get("a");
        assertInstanceOf(UnmodifiableConfig.class, value);
        assertEquals(1, ((Number) entry((UnmodifiableConfig) value, "b")).intValue());
    }

    /**
     * An explicit standard tag is read like an implicit one, whatever the policy: {@code !!str 123}
     * is "123", {@code !!int '7'} is 7. The engine returns the shared {@code Tag} instances only for
     * implicit tags, so a parser that compares tags by identity reads an explicit tag as an unknown
     * one.
     */
    @ParameterizedTest
    @EnumSource(ParsingPath.class)
    void explicitStandardScalarTags(ParsingPath path) {
        for (UnknownTagPolicy policy : UnknownTagPolicy.values()) {
            assertStandardScalar(path, policy, "a: !!str 123\n", "123");
            assertStandardScalar(path, policy, "a: !!str null\n", "null");
            assertStandardScalar(path, policy, "a: !!int '7'\n", 7);
            assertStandardScalar(path, policy, "a: !!int 7\n", 7);
            assertStandardScalar(path, policy, "a: !!bool 'true'\n", true);
            assertStandardScalar(path, policy, "a: !!float '1.5'\n", 1.5);
            assertStandardScalar(path, policy, "a: !!null ''\n", null);
            assertStandardScalar(path, policy, "a: !!null null\n", null);
        }
    }

    private static void assertStandardScalar(ParsingPath path, UnknownTagPolicy policy, String yaml,
                                             Object expected) {
        assertEquals(expected, entry(parse(yaml, path, policy), "a"),
                "wrong value for " + yaml.trim() + " with " + policy);
    }

    /** An explicit standard tag on a sequence, whatever the policy. */
    @ParameterizedTest
    @EnumSource(ParsingPath.class)
    void explicitStandardSequenceTag(ParsingPath path) {
        for (UnknownTagPolicy policy : UnknownTagPolicy.values()) {
            assertEquals(List.of(1, 2), entry(parse("a: !!seq [1, 2]\n", path, policy), "a"),
                    "wrong value with " + policy);
        }
    }

    /** An explicit standard tag on a mapping, whatever the policy. */
    @ParameterizedTest
    @EnumSource(ParsingPath.class)
    void explicitStandardMapTag(ParsingPath path) {
        for (UnknownTagPolicy policy : UnknownTagPolicy.values()) {
            Object value = entry(parse("a: !!map {b: 1}\n", path, policy), "a");
            assertInstanceOf(UnmodifiableConfig.class, value);
            assertEquals(1, ((Number) entry((UnmodifiableConfig) value, "b")).intValue(),
                    "wrong value with " + policy);
        }
    }

    /**
     * The tags the engine has a constructor for, but that the contract does not list as standard:
     * {@code !!binary}, {@code !!timestamp}, {@code !!java.util.UUID}… They are unknown, on both
     * paths, and never build their Java type.
     */
    @ParameterizedTest(name = "{0} {2}")
    @MethodSource("engineKnownTagRows")
    void tagTheEngineKnowsIsStillUnknown(ParsingPath path, String yaml, String needle, Object raw) {
        assertRejectedWith(yaml, path, UnknownTagPolicy.REJECT, needle, "line");

        assertEquals(raw, entry(parse(yaml, path, UnknownTagPolicy.KEEP_RAW), "a"));
    }

    static Stream<Arguments> engineKnownTagRows() {
        List<String[]> rows = List.of(
                new String[]{"a: !!binary \"aGk=\"\n", "binary", "aGk="},
                new String[]{"a: !!timestamp 2001-12-15T02:59:43.1Z\n", "timestamp",
                        "2001-12-15T02:59:43.1Z"},
                new String[]{"a: !!java.util.UUID '123e4567-e89b-12d3-a456-426614174000'\n", "java.util.UUID",
                        "123e4567-e89b-12d3-a456-426614174000"});
        return Stream.of(ParsingPath.values())
                .flatMap(path -> rows.stream().map(row -> Arguments.of(path, row[0], row[1], row[2])));
    }

    /** A {@code !!set} is a mapping with an unknown tag: it is kept raw as a configuration. */
    @ParameterizedTest
    @EnumSource(ParsingPath.class)
    void setTag(ParsingPath path) {
        String yaml = "a: !!set {b: null}\n";

        assertRejectedWith(yaml, path, UnknownTagPolicy.REJECT, "set", "line");

        Object value = entry(parse(yaml, path, UnknownTagPolicy.KEEP_RAW), "a");
        assertInstanceOf(UnmodifiableConfig.class, value);
        assertNull(entry((UnmodifiableConfig) value, "b"));
        assertFalse(value instanceof java.util.Set, "a Set was built from a tag");
    }

    /**
     * A tag constructor that the caller registered in {@code LoadSettings} is ignored: its tag is
     * unknown, like any other tag outside the contract. The counters of {@link SafetyCounters}
     * prove that the constructor was never called (Y2).
     */
    @ParameterizedTest
    @EnumSource(ParsingPath.class)
    void registeredTagConstructorIsIgnored(ParsingPath path) {
        LoadSettings settings = SafetyCounters.settingsWithSentinelConstructor();
        String yaml = "a: " + SENTINEL_TAG + " x\n";

        assertRejectedWith(yaml, path, UnknownTagPolicy.REJECT, settings, "SafetySentinel", "line");

        assertEquals("x", entry(parse(yaml, path, UnknownTagPolicy.KEEP_RAW, settings), "a"));
    }

    /** A tag that names a Java class: never instantiated, whatever the policy. */
    @ParameterizedTest
    @EnumSource(ParsingPath.class)
    void javaClassTag(ParsingPath path) {
        String yaml = "a: !!java.io.File /tmp/x\n";

        assertRejectedWith(yaml, path, UnknownTagPolicy.REJECT, "java.io.File", "line");

        Config kept = parse(yaml, path, UnknownTagPolicy.KEEP_RAW);
        Object value = kept.get("a");
        assertEquals("/tmp/x", value);
        assertFalse(value instanceof File, "a File was instantiated from a tag");
    }

    /** A tag that names the sentinel class of the tests. */
    @ParameterizedTest
    @EnumSource(ParsingPath.class)
    void sentinelScalarTag(ParsingPath path) {
        String yaml = "a: " + SENTINEL_TAG + " x\n";

        assertRejectedWith(yaml, path, UnknownTagPolicy.REJECT, "SafetySentinel", "line");

        Config kept = parse(yaml, path, UnknownTagPolicy.KEEP_RAW);
        assertEquals("x", kept.get("a"));
    }

    /** A mapping tag that names the sentinel class of the tests. */
    @ParameterizedTest
    @EnumSource(ParsingPath.class)
    void sentinelMappingTag(ParsingPath path) {
        String yaml = "a: " + SENTINEL_TAG + " {b: 1}\n";

        assertRejectedWith(yaml, path, UnknownTagPolicy.REJECT, "SafetySentinel", "line");

        Config kept = parse(yaml, path, UnknownTagPolicy.KEEP_RAW);
        Object value = kept.get("a");
        assertInstanceOf(UnmodifiableConfig.class, value);
        assertEquals(1, ((Number) entry((UnmodifiableConfig) value, "b")).intValue());
    }

    /**
     * A document whose root carries the tag the engine gives to a block of comments, but that holds
     * entries, is not a comment-only document: the policy sees its tag, on both paths. The tag is
     * not one of the seven of the contract, so {@code REJECT} names it, as before the comment work.
     */
    @ParameterizedTest
    @EnumSource(ParsingPath.class)
    void commentTagOnADocumentThatHoldsEntries(ParsingPath path) {
        String sequence = "!<tag:yaml.org,2002:comment> [a, !<tag:evil.com,2000:x> b]\n";
        assertRejectedWith(sequence, path, UnknownTagPolicy.REJECT, "unknown YAML tag");

        String mapping = "!<tag:yaml.org,2002:comment> {a: 1}\n";
        assertRejectedWith(mapping, path, UnknownTagPolicy.REJECT, "unknown YAML tag");

        // neutralised, the tag leaves a plain configuration: no entry is lost, as for any other tag
        // the contract does not list
        assertEquals(1, ((Number) entry(parse(mapping, path, UnknownTagPolicy.KEEP_RAW), "a")).intValue());
    }

    /** A document that holds nothing but comments carries the same tag, and is read. */
    @ParameterizedTest
    @EnumSource(ParsingPath.class)
    void commentTagOnACommentOnlyDocumentIsNotRefused(ParsingPath path) {
        Config config = parse("# only a comment\n", path, UnknownTagPolicy.REJECT);

        assertEquals(0, config.size());
    }

    /** A duplicated key is refused by both policies. */
    @ParameterizedTest
    @EnumSource(ParsingPath.class)
    void duplicateKey(ParsingPath path) {
        String yaml = "a: 1\na: 2\n";

        assertRejected(yaml, path, UnknownTagPolicy.REJECT);
        assertRejected(yaml, path, UnknownTagPolicy.KEEP_RAW);
    }

    /**
     * A refused duplicated key leaves the destination as it was: the check runs on the node graph,
     * before {@code prepareParsing} empties the destination, so a nested duplicate cannot leave a
     * half-written configuration either.
     */
    @ParameterizedTest
    @EnumSource(ParsingPath.class)
    void duplicateKeyLeavesTheDestinationUnchanged(ParsingPath path) {
        for (String yaml : List.of("a: 1\na: 2\n", "x: {a: 1, a: 2}\n")) {
            for (UnknownTagPolicy policy : UnknownTagPolicy.values()) {
                assertDestinationUnchanged(yaml, path, policy);
            }
        }
    }

    /** The caller's {@code setAllowDuplicateKeys(true)} is honoured on both paths: the last wins. */
    @ParameterizedTest
    @EnumSource(ParsingPath.class)
    void duplicateKeysAllowedByTheSettings(ParsingPath path) {
        LoadSettings settings = LoadSettings.builder().setAllowDuplicateKeys(true).build();

        assertEquals(2, entry(parse("a: 1\na: 2\n", path, UnknownTagPolicy.REJECT, settings), "a"));
    }

    /** A standard tag that does not match the kind of its node is refused, whatever the policy. */
    @ParameterizedTest(name = "{0} {2}")
    @MethodSource("tagOnTheWrongNodeKindRows")
    void tagOnTheWrongNodeKind(ParsingPath path, String yaml, String tag) {
        for (UnknownTagPolicy policy : UnknownTagPolicy.values()) {
            assertRejectedWith(yaml, path, policy, tag, "line");
        }
    }

    static Stream<Arguments> tagOnTheWrongNodeKindRows() {
        List<String[]> rows = List.of(
                new String[]{"m: !!str {b: 1}\n", "!!str"},
                new String[]{"m: !!int [1]\n", "!!int"},
                new String[]{"m: !!seq x\n", "!!seq"},
                new String[]{"m: !!seq {b: 1}\n", "!!seq"},
                new String[]{"m: !!map x\n", "!!map"},
                new String[]{"m: !!map [1]\n", "!!map"});
        return Stream.of(ParsingPath.values())
                .flatMap(path -> rows.stream().map(row -> Arguments.of(path, row[0], row[1])));
    }

    /**
     * A key that is not a string is read as its string form, on both paths: the plain path builds
     * the key with {@code StandardConstructor}, the commented one reads the text of the key node.
     */
    @ParameterizedTest
    @EnumSource(ParsingPath.class)
    void nonStringKey(ParsingPath path) {
        Config root = parse("1: x\ntrue: y\n", path, UnknownTagPolicy.REJECT);
        assertEquals("x", entry(root, "1"));
        assertEquals("y", entry(root, "true"));

        Object value = entry(parse("m: {1: x}\n", path, UnknownTagPolicy.REJECT), "m");
        assertInstanceOf(UnmodifiableConfig.class, value);
        assertEquals("x", entry((UnmodifiableConfig) value, "1"));
    }

    /** A key keeps the text written in the file on both paths, whatever scalar it looks like. */
    @ParameterizedTest
    @EnumSource(ParsingPath.class)
    void keyKeepsItsText(ParsingPath path) {
        Config root = parse("1e3: a\n1.50: b\n? \n: c\n", path, UnknownTagPolicy.REJECT);
        assertEquals("a", rawEntry(root, "1e3"));
        assertEquals("b", rawEntry(root, "1.50"));
        assertEquals("c", rawEntry(root, ""));

        Config distinct = parse("1.5: a\n1.50: b\n", path, UnknownTagPolicy.REJECT);
        assertEquals("a", rawEntry(distinct, "1.5"));
        assertEquals("b", rawEntry(distinct, "1.50"));
        assertRejected("1.5: a\n\"1.5\": b\n", path, UnknownTagPolicy.REJECT);
    }

    private static Object rawEntry(UnmodifiableConfig config, String key) {
        return config.get(List.of(key));
    }

    /** A key that is not a scalar is refused by both policies. */
    @ParameterizedTest
    @EnumSource(ParsingPath.class)
    void nonScalarKey(ParsingPath path) {
        String yaml = "{x: 1}: 2\n";

        assertRejected(yaml, path, UnknownTagPolicy.REJECT);
        assertRejected(yaml, path, UnknownTagPolicy.KEEP_RAW);
    }

    /** A key that contains its own anchor is refused by both policies. */
    @ParameterizedTest
    @EnumSource(ParsingPath.class)
    void recursiveKey(ParsingPath path) {
        String yaml = "&k [*k]: 1\n";

        assertRejected(yaml, path, UnknownTagPolicy.REJECT);
        assertRejected(yaml, path, UnknownTagPolicy.KEEP_RAW);
    }

    /** A value that contains its own anchor is refused by both policies, without any Error (Y4). */
    @ParameterizedTest
    @EnumSource(ParsingPath.class)
    void selfReferentialStructure(ParsingPath path) {
        String yaml = "a: &r [*r]\n";

        assertRejected(yaml, path, UnknownTagPolicy.REJECT);
        assertRejected(yaml, path, UnknownTagPolicy.KEEP_RAW);
    }

    /** More alias references than the configured maximum is refused by both policies. */
    @ParameterizedTest
    @EnumSource(ParsingPath.class)
    void aliasBomb(ParsingPath path) {
        String yaml = aliasBomb(10, 9);

        assertRejected(yaml, path, UnknownTagPolicy.REJECT);
        assertRejected(yaml, path, UnknownTagPolicy.KEEP_RAW);
    }

    /**
     * Builds an alias bomb: {@code levels} sequences, each one referencing the previous one
     * {@code references} times.
     */
    private static String aliasBomb(int levels, int references) {
        StringBuilder yaml = new StringBuilder();
        yaml.append("l0: &l0 [");
        for (int i = 0; i < references; i++) {
            if (i > 0) {
                yaml.append(", ");
            }
            yaml.append('x');
        }
        yaml.append("]\n");
        for (int level = 1; level <= levels; level++) {
            yaml.append("l").append(level).append(": &l").append(level).append(" [");
            for (int i = 0; i < references; i++) {
                if (i > 0) {
                    yaml.append(", ");
                }
                yaml.append("*l").append(level - 1);
            }
            yaml.append("]\n");
        }
        return yaml.toString();
    }
}
