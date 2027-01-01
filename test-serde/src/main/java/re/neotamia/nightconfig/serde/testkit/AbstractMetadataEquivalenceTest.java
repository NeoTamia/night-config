package re.neotamia.nightconfig.serde.testkit;

import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.NullObject;
import re.neotamia.nightconfig.core.UnmodifiableCommentedConfig;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.NamingStrategy;
import re.neotamia.nightconfig.core.serde.SerdeAssertException;
import re.neotamia.nightconfig.core.serde.SerdeContext;
import re.neotamia.nightconfig.core.serde.SerdeException;
import re.neotamia.nightconfig.serde.testkit.Formats.Format;
import re.neotamia.nightconfig.serde.testkit.model.MetadataDefaults;
import re.neotamia.nightconfig.serde.testkit.model.MetadataModel;
import re.neotamia.nightconfig.serde.testkit.model.MetadataSection;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The metadata equivalence suite of a conversion engine (SC-005, contract metadata-layer M1 to M4
 * and M7): the comments, the default values and the assertions of {@link MetadataModel} are applied
 * by the engine under test as by the default engine, in kebab-case and in every format of the fork
 * that accepts comments.
 * <p>
 * The reference is the default engine with the same naming strategy. A subclass gives the engine
 * under test; {@code DefaultEngineMetadataEquivalenceTest} gives the default engine, which checks
 * the mechanics of the suite.
 * <p>
 * An assertion that fails is compared on the cause chain: both engines raise an exception whose
 * chain holds a {@link SerdeAssertException}, and the first of each chain has the same message. The
 * default engine wraps the assertion of a nested field in a {@link SerdeException}, the metadata
 * layer raises it directly (M3, M7). When the engine under test {@linkplain #reportsPaths() reports
 * paths}, the exception it raises carries the path of the entry.
 */
public abstract class AbstractMetadataEquivalenceTest {

    private static final NamingStrategy STRATEGY = NamingStrategy.KEBAB_CASE;

    /**
     * @param strategy the naming strategy of the fork the engine applies
     * @return a context that reads and writes with the engine under test
     */
    protected abstract SerdeContext engineContext(NamingStrategy strategy);

    /**
     * @return {@code true} if the engine under test fills {@link SerdeException#getConfigPath()},
     *         {@code false} for the default engine, which gives no path (P1)
     */
    protected abstract boolean reportsPaths();

    private SerdeContext reference() {
        return SerdeContext.builder().withNamingStrategy(STRATEGY).build();
    }

    private SerdeContext engine() {
        return engineContext(STRATEGY);
    }

    static Stream<Arguments> formats() {
        return Formats.commented().stream().map(Arguments::of);
    }

    static Stream<Arguments> formatsAndViolations() {
        return Formats.commented().stream().flatMap(format -> Arrays.stream(Violation.values())
                .map(violation -> Arguments.of(format, violation)));
    }

    // ====== comments (US2-1) and keys (US2-4) ======

    @ParameterizedTest(name = "{0}")
    @MethodSource("formats")
    void writesTheSameComments(Format format) {
        MetadataModel model = new MetadataModel();

        Config expected = format.createConfig();
        reference().getConfigSerializer().serializeFields(model, expected);
        Config actual = format.createConfig();
        engine().getConfigSerializer().serializeFields(model, actual);

        ConfigAssertions.assertSameConfig(expected, actual);
        assertCommented(expected);
        assertSameComments(expected, actual, new ArrayList<>());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("formats")
    void serializesWithTheSameComments(Format format) {
        MetadataModel model = new MetadataModel();

        Object expected = reference().getConfigSerializer().serialize(model, format::createConfig);
        Object actual = engine().getConfigSerializer().serialize(model, format::createConfig);

        Config expectedConfig = assertInstanceOfConfig(expected);
        Config actualConfig = assertInstanceOfConfig(actual);
        ConfigAssertions.assertSameConfig(expectedConfig, actualConfig);
        assertCommented(expectedConfig);
        assertSameComments(expectedConfig, actualConfig, new ArrayList<>());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("formats")
    void writesTheKeysOfTheNamingStrategy(Format format) {
        Config actual = format.createConfig();
        engine().getConfigSerializer().serializeFields(new MetadataModel(), actual);

        assertTrue(actual.contains(List.of("max-hp")), "max-hp is written");
        assertTrue(actual.contains(List.of("user-name")), "user-name is written");
        assertFalse(actual.contains(List.of("maxHP")), "maxHP is not written");
        assertFalse(actual.contains(List.of("userName")), "userName is not written");
    }

    // ====== default values (US2-2) ======

    @ParameterizedTest(name = "{0}")
    @MethodSource("formats")
    void writesTheDefaultValuesOfTheSerializingPhase(Format format) {
        MetadataModel model = new MetadataModel();
        model.title = null; // IS_NULL, SERIALIZING, provider of the class
        model.tags = new ArrayList<>(); // IS_EMPTY, BOTH, provider of the class

        Config expected = format.createConfig();
        reference().getConfigSerializer().serializeFields(model, expected);
        Config actual = format.createConfig();
        engine().getConfigSerializer().serializeFields(model, actual);

        assertEquals(MetadataModel.DEFAULT_TITLE, expected.get(List.of("title")));
        assertEquals(MetadataModel.DEFAULT_TAGS, expected.get(List.of("tags")));
        ConfigAssertions.assertSameConfig(expected, actual);
        assertSameComments(expected, actual, new ArrayList<>());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("formats")
    void readsTheDefaultValuesOfTheDeserializingPhase(Format format) {
        Config source = sourceWithDefaults(format);

        MetadataModel expected = reference().getConfigDeserializer()
                .deserialize(source, MetadataModel.class);
        MetadataModel actual = engine().getConfigDeserializer()
                .deserialize(source, MetadataModel.class);

        assertDefaultsRead(expected);
        assertEquals(expected, actual);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("formats")
    void readsTheDefaultValuesIntoAnExistingObject(Format format) {
        Config source = sourceWithDefaults(format);

        MetadataModel expected = existingObject();
        reference().getConfigDeserializer().deserializeFields(source, expected);
        MetadataModel actual = existingObject();
        engine().getConfigDeserializer().deserializeFields(source, actual);

        assertDefaultsRead(expected);
        assertEquals(expected, actual);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("formats")
    void aSerializingDefaultIsNotReadAndAReadDefaultIsNotWritten(Format format) {
        // title has a default of the SERIALIZING phase only: a null value is read as null
        Config source = written(format);
        source.set(List.of("title"), NullObject.NULL_OBJECT);

        MetadataModel expected = reference().getConfigDeserializer()
                .deserialize(source, MetadataModel.class);
        MetadataModel actual = engine().getConfigDeserializer()
                .deserialize(source, MetadataModel.class);

        assertNull(expected.title);
        assertEquals(expected, actual);
    }

    // ====== assertions (US2-3) ======

    @ParameterizedTest(name = "{0}: {1}")
    @MethodSource("formatsAndViolations")
    void anAssertionThatFailsOnWriteIsTheSame(Format format, Violation violation) {
        MetadataModel model = new MetadataModel();
        violation.breakModel.accept(model);

        assertSameAssertion(
                () -> reference().getConfigSerializer()
                        .serializeFields(model, format.createConfig()),
                () -> engine().getConfigSerializer().serializeFields(model, format.createConfig()),
                violation.path);
    }

    @ParameterizedTest(name = "{0}: {1}")
    @MethodSource("formatsAndViolations")
    void anAssertionThatFailsOnReadIsTheSame(Format format, Violation violation) {
        Config source = written(format);
        violation.breakConfig.accept(source);

        assertSameAssertion(
                () -> reference().getConfigDeserializer().deserialize(source, MetadataModel.class),
                () -> engine().getConfigDeserializer().deserialize(source, MetadataModel.class),
                violation.path);
    }

    @ParameterizedTest(name = "{0}: {1}")
    @MethodSource("formatsAndViolations")
    void anAssertionThatFailsOnReadIntoAnExistingObjectIsTheSame(Format format,
                                                                  Violation violation) {
        Config source = written(format);
        violation.breakConfig.accept(source);

        assertSameAssertion(
                () -> reference().getConfigDeserializer()
                        .deserializeFields(source, new MetadataModel()),
                () -> engine().getConfigDeserializer()
                        .deserializeFields(source, new MetadataModel()),
                violation.path);
    }

    /**
     * An entry whose assertion fails, on write (a value of the model) and on read (a value of the
     * configuration), with the path of the entry in kebab-case.
     */
    enum Violation {
        /** {@code @SerdeAssert(NOT_EMPTY)} of a top-level field. */
        EMPTY_NAME(model -> model.name = "",
                config -> config.set(List.of("name"), ""),
                "name"),
        /** {@code @SerdeConfig(asserts = NOT_NULL)} of a top-level field. */
        NULL_USER_NAME(model -> model.userName = null,
                config -> config.set(List.of("user-name"), NullObject.NULL_OBJECT),
                "user-name"),
        /** {@code @SerdeAssert(CUSTOM)} of a top-level field. */
        INVALID_CODE(model -> model.code = "too long",
                config -> config.set(List.of("code"), "too long"),
                "code"),
        /** {@code @SerdeAssert(NOT_NULL)} of the field that holds a section. */
        NULL_HOME(model -> model.home = null,
                config -> config.set(List.of("home"), NullObject.NULL_OBJECT),
                "home"),
        /** {@code @SerdeAssert(NOT_EMPTY)} of a field of a nested section. */
        EMPTY_HOME_LABEL(model -> model.home.label = "",
                config -> config.set(List.of("home", "label"), ""),
                "home", "label"),
        /** {@code @SerdeAssert(NOT_EMPTY)} of a field of a section of a list. */
        EMPTY_VISITED_LABEL(model -> model.visited.get(1).label = "",
                config -> visitedSection(config, 1).set(List.of("label"), ""),
                "visited", 1, "label");

        private final Consumer<MetadataModel> breakModel;
        private final Consumer<Config> breakConfig;
        private final List<Object> path;

        Violation(Consumer<MetadataModel> breakModel, Consumer<Config> breakConfig,
                  Object... path) {
            this.breakModel = breakModel;
            this.breakConfig = breakConfig;
            this.path = List.of(path);
        }
    }

    // ====== helpers ======

    private Config written(Format format) {
        Config written = format.createConfig();
        reference().getConfigSerializer().serializeFields(new MetadataModel(), written);
        return written;
    }

    /**
     * @return a configuration written by the default engine, then changed so that every default
     *         value of the DESERIALIZING phase applies, at the root and in the sections
     */
    private Config sourceWithDefaults(Format format) {
        Config source = written(format);
        source.remove(List.of("level")); // IS_MISSING, provider of another class
        source.set(List.of("motd"), NullObject.NULL_OBJECT); // IS_NULL, provider of another class
        source.set(List.of("tags"), new ArrayList<>()); // IS_EMPTY, BOTH, provider of the class
        source.set(List.of("port"), ""); // IS_EMPTY towards an int: the string is not converted
        source.remove(List.of("user-name")); // IS_MISSING of a @SerdeConfig
        source.remove(List.of("home", "height")); // IS_MISSING of a nested section
        visitedSection(source, 1).remove(List.of("height")); // IS_MISSING of a section of a list
        return source;
    }

    private static Config visitedSection(Config config, int index) {
        List<?> visited = config.get(List.of("visited"));
        return (Config) visited.get(index);
    }

    private static MetadataModel existingObject() {
        MetadataModel existing = new MetadataModel();
        existing.level = 7;
        existing.motd = "existing";
        existing.port = 1;
        existing.userName = "existing";
        return existing;
    }

    private static void assertDefaultsRead(MetadataModel read) {
        // the suite proves something only if the reference applied every default
        assertEquals(MetadataDefaults.LEVEL, read.level, "level");
        assertEquals(MetadataDefaults.MOTD, read.motd, "motd");
        assertEquals(MetadataModel.DEFAULT_TAGS, read.tags, "tags");
        assertEquals(MetadataDefaults.PORT, read.port, "port");
        assertEquals(MetadataDefaults.USER_NAME, read.userName, "userName");
        assertEquals(MetadataSection.DEFAULT_HEIGHT, read.home.height, "home.height");
        assertEquals(MetadataSection.DEFAULT_HEIGHT, read.visited.get(1).height,
                "visited[1].height");
    }

    private static void assertCommented(Config written) {
        // the suite proves something only if the reference wrote the comments
        UnmodifiableCommentedConfig commented = (UnmodifiableCommentedConfig) written;
        assertEquals("The name of the player\nShown in the list of players",
                commented.getComment(List.of("name")));
        assertEquals("The name of the account", commented.getComment(List.of("user-name")));
        assertEquals("The maximum health", commented.getComment(List.of("max-hp")));
        assertEquals("The name of the place",
                ((UnmodifiableCommentedConfig) commented.get(List.of("home")))
                        .getComment(List.of("label")));
        assertEquals("The height of the place\nIn blocks",
                ((UnmodifiableCommentedConfig) visitedSection((Config) written, 1))
                        .getComment(List.of("height")));
    }

    private static Config assertInstanceOfConfig(Object written) {
        assertNotNull(written);
        assertTrue(written instanceof Config, "a section is written as a configuration: "
                + written.getClass());
        return (Config) written;
    }

    /**
     * Compares the comments of two configurations, at every depth, the sections of the lists
     * included.
     */
    private static void assertSameComments(UnmodifiableConfig expected, UnmodifiableConfig actual,
                                           List<Object> path) {
        for (UnmodifiableConfig.Entry entry : expected.entrySet()) {
            String key = entry.getKey();
            path.add(key);
            String expectedComment = expected instanceof UnmodifiableCommentedConfig commented
                    ? commented.getComment(List.of(key)) : null;
            String actualComment = actual instanceof UnmodifiableCommentedConfig commented
                    ? commented.getComment(List.of(key)) : null;
            assertEquals(expectedComment, actualComment, "comment at " + path);
            compareNestedComments(entry.getValue(), actual.get(List.of(key)), path);
            path.remove(path.size() - 1);
        }
    }

    private static void compareNestedComments(Object expected, Object actual, List<Object> path) {
        if (expected instanceof UnmodifiableConfig expectedSection) {
            assertTrue(actual instanceof UnmodifiableConfig, "a section at " + path);
            assertSameComments(expectedSection, (UnmodifiableConfig) actual, path);
        } else if (expected instanceof List<?> expectedList) {
            assertTrue(actual instanceof List<?>, "a list at " + path);
            List<?> actualList = (List<?>) actual;
            assertEquals(expectedList.size(), actualList.size(), "size of the list at " + path);
            for (int i = 0; i < expectedList.size(); i++) {
                path.add(i);
                compareNestedComments(expectedList.get(i), actualList.get(i), path);
                path.remove(path.size() - 1);
            }
        }
    }

    private void assertSameAssertion(Executable reference, Executable engine, List<Object> path) {
        Throwable expected = assertThrows(SerdeException.class, reference,
                "the default engine refuses the value");
        SerdeException actual = assertThrows(SerdeException.class, engine,
                "the engine refuses the value");

        SerdeAssertException expectedAssertion = firstAssertion(expected);
        SerdeAssertException actualAssertion = firstAssertion(actual);
        assertNotNull(expectedAssertion, () -> "no SerdeAssertException in " + chain(expected));
        assertNotNull(actualAssertion, () -> "no SerdeAssertException in " + chain(actual));
        assertEquals(expectedAssertion.getMessage(), actualAssertion.getMessage());
        if (reportsPaths()) {
            assertEquals(path, actual.getConfigPath(), "path of the failed assertion");
        }
    }

    private static SerdeAssertException firstAssertion(Throwable thrown) {
        for (Throwable current = thrown; current != null; current = current.getCause()) {
            if (current instanceof SerdeAssertException assertion) {
                return assertion;
            }
        }
        return null;
    }

    private static String chain(Throwable thrown) {
        StringBuilder chain = new StringBuilder();
        for (Throwable current = thrown; current != null; current = current.getCause()) {
            chain.append("\n  ").append(current);
        }
        return chain.toString();
    }
}
