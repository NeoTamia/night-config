package re.neotamia.nightconfig.serde.testkit;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.ConfigDeserializer;
import re.neotamia.nightconfig.core.serde.ConfigSerializer;
import re.neotamia.nightconfig.core.serde.ObjectDeserializer;
import re.neotamia.nightconfig.core.serde.ObjectSerializer;
import re.neotamia.nightconfig.core.serde.SerdeContext;
import re.neotamia.nightconfig.serde.testkit.Formats.Format;
import re.neotamia.nightconfig.serde.testkit.model.Models;
import re.neotamia.nightconfig.serde.testkit.model.Point;
import re.neotamia.nightconfig.serde.testkit.model.Untyped;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The equivalence suite of a conversion engine (FR-031, SC-001): what the engine writes is compared
 * with what the default engine writes, for every model of {@link Models} and in every format of the
 * fork, then read back by the engine itself.
 * <p>
 * A subclass gives the engine under test; {@code DefaultEngineEquivalenceTest} gives the default
 * engine, which checks the mechanics of the suite.
 * <p>
 * Two cases do not apply to every shape of model, and are skipped rather than weakened: a scalar
 * model (the enum, written as a single value) has no fields to write and no fields to fill, so only
 * the value conversions apply to it, and a record has final components, so it is read back with
 * {@code deserialize} or {@code deserializeToRecord}, never into an existing object.
 */
public abstract class AbstractEngineEquivalenceTest {

    private static final String[] ENGINE_PACKAGES = { "com.google.gson.", "tools.jackson." };

    private static final ParameterizedType LIST_OF_POINTS = new ParameterizedType() {
        @Override
        public Type[] getActualTypeArguments() {
            return new Type[] { Point.class };
        }

        @Override
        public Type getRawType() {
            return List.class;
        }

        @Override
        public Type getOwnerType() {
            return null;
        }

        @Override
        public String toString() {
            return "List<" + Point.class.getName() + ">";
        }
    };

    /**
     * @return the engine that writes, under test
     */
    protected abstract ConfigSerializer engineSerializer();

    /**
     * @return the engine that reads, under test
     */
    protected abstract ConfigDeserializer engineDeserializer();

    static Stream<Arguments> formatsAndModels() {
        return Formats.all().stream().flatMap(format -> Models.all().stream()
                .map(model -> Arguments.of(format, model)));
    }

    static Stream<Arguments> formats() {
        return Formats.all().stream().map(format -> Arguments.of(format));
    }

    @ParameterizedTest(name = "{0}: {1}")
    @MethodSource("formatsAndModels")
    void writesTheFieldsOfASectionLikeTheDefaultEngine(Format format, Object model) {
        assumeTrue(hasFields(model), "a scalar model has no field to write");

        Config expected = format.createConfig();
        ObjectSerializer.standard().serializeFields(model, expected);
        Config actual = format.createConfig();
        engineSerializer().serializeFields(model, actual);

        ConfigAssertions.assertSameConfig(expected, actual);
        ConfigAssertions.assertNoClassesFrom(actual, ENGINE_PACKAGES);
    }

    @ParameterizedTest(name = "{0}: {1}")
    @MethodSource("formatsAndModels")
    void serializesAValueLikeTheDefaultEngine(Format format, Object model) {
        Object expected = ObjectSerializer.standard().serialize(model, format::createConfig);
        Object actual = engineSerializer().serialize(model, format::createConfig);

        assertSameSerializedValue(expected, actual);
        if (actual instanceof UnmodifiableConfig written) {
            ConfigAssertions.assertNoClassesFrom(written, ENGINE_PACKAGES);
        }
    }

    @ParameterizedTest(name = "{0}: {1}")
    @MethodSource("formatsAndModels")
    void readsBackWhatItWrote(Format format, Object model) {
        Object written = engineSerializer().serialize(model, format::createConfig);

        Object readBack = engineDeserializer().deserialize(written, model.getClass());

        assertEquals(model, readBack);
    }

    @ParameterizedTest(name = "{0}: {1}")
    @MethodSource("formatsAndModels")
    void readsBackIntoAnExistingObject(Format format, Object model) {
        assumeTrue(hasFields(model), "a scalar model has no field to fill");
        assumeTrue(!model.getClass().isRecord(), "a record has final components");

        Config written = writeFields(format, model);
        Object destination = Models.blank(model.getClass());
        engineDeserializer().deserializeFields(written, destination);

        assertEquals(model, destination);
    }

    @ParameterizedTest(name = "{0}: record")
    @MethodSource("formats")
    void readsARecordWithDeserializeToRecord(Format format) {
        Point point = Point.filled();

        Config written = writeFields(format, point);

        assertEquals(point, engineDeserializer().deserializeToRecord(written, Point.class));
    }

    @ParameterizedTest(name = "{0}: {1}")
    @MethodSource("formatsAndModels")
    void typedAccessGoesThroughTheEngine(Format format, Object model) {
        Config config = format.createConfig();
        config.setSerdeContext(new SerdeContext(engineSerializer(), engineDeserializer()));

        config.setTyped("m", model);

        assertEquals(model, config.getTyped("m", model.getClass()));
    }

    @ParameterizedTest(name = "{0}: list of records")
    @MethodSource("formats")
    void typedAccessOfAListOfRecords(Format format) {
        List<Point> points = new ArrayList<>(List.of(Point.filled(), new Point(0, 0)));
        Config config = format.createConfig();
        config.setSerdeContext(new SerdeContext(engineSerializer(), engineDeserializer()));

        config.setTyped("l", points);

        assertEquals(points, config.getTyped("l", LIST_OF_POINTS));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("formats")
    void readsThenWritesTheUntypedValuesOfTheFile(Format format) {
        // the sections of the file become configurations in both engines, and a configuration
        // held by the model, or by a field declared as a Config, is written back as the section it
        // came from, never as the fields of its class (rule S1, E14)
        Config file = format.createConfig();
        Config any = file.createSubConfig();
        any.set("value", 1);
        file.set("any", any);
        Config mapped = file.createSubConfig();
        mapped.set("value", 2);
        Config dictionary = file.createSubConfig();
        dictionary.set("k", mapped);
        file.set("map", dictionary);
        Config listed = file.createSubConfig();
        listed.set("value", 3);
        file.set("list", List.of(listed));
        Config section = file.createSubConfig();
        section.set("value", 4);
        file.set("section", section);

        Untyped expected = ObjectDeserializer.standard().deserialize(file, Untyped.class);
        Untyped actual = engineDeserializer().deserialize(file, Untyped.class);

        assertEquals(expected, actual, "both engines read the same configurations");

        Config expectedWritten = format.createConfig();
        ObjectSerializer.standard().serializeFields(expected, expectedWritten);
        Config actualWritten = format.createConfig();
        engineSerializer().serializeFields(actual, actualWritten);

        ConfigAssertions.assertSameConfig(expectedWritten, actualWritten);
        ConfigAssertions.assertNoClassesFrom(actualWritten, ENGINE_PACKAGES);
    }

    @ParameterizedTest(name = "{0}: {1}")
    @MethodSource("formatsAndModels")
    void survivesTheTextRoundTrip(Format format, Object model) {
        assumeTrue(hasFields(model), "a scalar model has no section to write");

        Config written = writeFields(format, model);
        Config parsed = format.parse(format.writeToString(written));

        Object readBack = engineDeserializer().deserialize(parsed, model.getClass());

        assertEquals(model, readBack);
    }

    private Config writeFields(Format format, Object model) {
        return engineSerializer().serializeFields(model, format::createConfig);
    }

    private static boolean hasFields(Object model) {
        return !(model instanceof Enum<?>);
    }

    private static void assertSameSerializedValue(Object expected, Object actual) {
        if (expected instanceof UnmodifiableConfig expectedConfig
                && actual instanceof UnmodifiableConfig actualConfig) {
            ConfigAssertions.assertSameConfig(expectedConfig, actualConfig);
            return;
        }
        assertNotNull(actual, "the engine returned null for " + expected);
        assertEquals(expected.getClass(), actual.getClass());
        assertEquals(expected, actual);
    }
}
