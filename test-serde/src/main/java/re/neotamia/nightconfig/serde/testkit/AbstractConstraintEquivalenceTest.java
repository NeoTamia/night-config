package re.neotamia.nightconfig.serde.testkit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.AssertionFailure;
import re.neotamia.nightconfig.core.serde.ConfigDeserializer;
import re.neotamia.nightconfig.core.serde.ConfigSerializer;
import re.neotamia.nightconfig.core.serde.ConstraintViolation;
import re.neotamia.nightconfig.core.serde.FieldViolation;
import re.neotamia.nightconfig.core.serde.ModelEvaluation;
import re.neotamia.nightconfig.core.serde.ObjectDeserializer;
import re.neotamia.nightconfig.core.serde.ObjectSerializer;
import re.neotamia.nightconfig.core.serde.SerdeAssertException;
import re.neotamia.nightconfig.core.serde.SerdeConstraintException;
import re.neotamia.nightconfig.core.serde.SerdeConstraints;
import re.neotamia.nightconfig.core.serde.SerdeContext;
import re.neotamia.nightconfig.core.serde.SerdeEvaluator;
import re.neotamia.nightconfig.serde.testkit.Formats.Format;
import re.neotamia.nightconfig.serde.testkit.model.ConstraintModel;
import re.neotamia.nightconfig.serde.testkit.model.ConstraintModel.AssertThenConstraint;
import re.neotamia.nightconfig.serde.testkit.model.ConstraintModel.Backup;
import re.neotamia.nightconfig.serde.testkit.model.ConstraintModel.ConstraintThenAssert;
import re.neotamia.nightconfig.serde.testkit.model.ConstraintModel.Parent;
import re.neotamia.nightconfig.serde.testkit.model.ConstraintModel.SharedPair;
import re.neotamia.nightconfig.serde.testkit.model.ConstraintModel.Throwing;
import re.neotamia.nightconfig.serde.testkit.model.ConstraintModel.TwoConditions;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The constraint equivalence suite of a conversion engine (spec 004, SC-005, contract constraints-api § 9 and § 10): the engine under test raises the
 * same {@link SerdeConstraintException}, with the same violations in the same order (path, constraint, value), as the default engine, on read and on
 * write, in every format of the fork; a read into an existing object is restored; the evaluation of a read or a write gives the same failures.
 * <p>
 * A subclass gives the engine under test; {@code DefaultEngineConstraintEquivalenceTest} gives the default engine, which checks the mechanics of the
 * suite.
 */
public abstract class AbstractConstraintEquivalenceTest {

    /** @return the serializer of the engine under test */
    protected abstract ConfigSerializer engineSerializer();

    /** @return the deserializer of the engine under test */
    protected abstract ConfigDeserializer engineDeserializer();

    /**
     * A model whose constrained field is renamed by the engine.
     *
     * @param model an instance whose renamed field violates its constraint
     * @param key   the key the engine writes the field under
     */
    public record Renamed(Object model, String key) {
    }

    /** @return a model whose constrained field the engine renames, with its expected key */
    protected abstract Renamed renamedField();

    private final ObjectSerializer referenceSerializer = ObjectSerializer.standard();
    private final ObjectDeserializer referenceDeserializer = ObjectDeserializer.standard();

    private SerdeContext reference() {
        return new SerdeContext(referenceSerializer, referenceDeserializer);
    }

    private SerdeContext engine() {
        return new SerdeContext(engineSerializer(), engineDeserializer());
    }

    static Stream<Arguments> formats() {
        return Formats.all().stream().map(Arguments::of);
    }

    // ====== helpers ======

    /** A violation as compared: its path, the class of its constraint and its value. */
    private static List<String> described(List<? extends FieldViolation> violations) {
        List<String> result = new ArrayList<>();
        for (FieldViolation violation : violations) {
            String what = violation instanceof ConstraintViolation constraint
                ? constraint.constraint().getClass().getSimpleName() : ((AssertionFailure)violation).condition().name();
            Object value = violation.value();
            // a section is compared by its class: two engines build two instances
            String shown = value == null || value instanceof CharSequence || value instanceof Number || value instanceof Boolean
                ? String.valueOf(value) : value.getClass().getSimpleName();
            result.add(violation.path() + " " + what + " " + shown);
        }
        return result;
    }

    private static List<String> violationsOf(Runnable conversion) {
        SerdeConstraintException error = assertThrows(SerdeConstraintException.class, conversion::run);
        return described(error.getViolations());
    }

    private static Config valid(Format format) {
        Config config = format.createConfig();
        ObjectSerializer.standard().serializeFields(new ConstraintModel(), config);
        return config;
    }

    private static Config section(Format format, Object... keysAndValues) {
        Config config = format.createConfig();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            config.set(List.of((String)keysAndValues[i]), keysAndValues[i + 1]);
        }
        return config;
    }

    /** The invalid configurations of the read cases, built from a valid one. */
    private static List<Consumer<Config>> readCases(Format format) {
        return List.of(
            c -> c.set(List.of("port"), 70000),
            c -> c.set(List.of("ratio"), 0.0),
            c -> c.set(List.of("name"), "Not-A-Name-Of-Lowercase-Letters"),
            c -> c.set(List.of("mode"), "hardcore"),
            c -> c.set(List.of("servers"), List.of()),
            c -> c.set(List.of("limits"), section(format, "players", 101)),
            c -> c.set(List.of("backups"), List.of(section(format, "port", 1), section(format, "port", 0))),
            c -> c.set(List.of("point"), section(format, "x", -1, "y", 10)),
            c -> {
                c.set(List.of("port"), 0);
                c.set(List.of("limits"), section(format, "players", 101));
                c.set(List.of("backups"), List.of(section(format, "port", 0)));
            });
    }

    private static List<Consumer<ConstraintModel>> writeCases() {
        return List.of(
            m -> m.port = 0,
            m -> m.ratio = 1.5,
            m -> m.name = "",
            m -> m.mode = "x",
            m -> m.servers = List.of("a", "b", "c", "d", "e", "f"),
            m -> m.limits.players = 500,
            m -> m.backups.get(1).port = -4,
            m -> m.point = new ConstraintModel.Coordinates(-1, 99),
            m -> {
                m.port = 70000;
                m.limits.players = 101;
                m.backups.get(0).port = 0;
            });
    }

    // ====== read and write (US4-1, US4-2, M10, M12) ======

    @ParameterizedTest(name = "{0}")
    @MethodSource("formats")
    void aReadGivesTheSameViolations(Format format) {
        for (Consumer<Config> invalid : readCases(format)) {
            Config config = valid(format);
            invalid.accept(config);
            List<String> expected = violationsOf(() -> reference().getConfigDeserializer().deserialize(config, ConstraintModel.class));
            assertEquals(expected, violationsOf(() -> engine().getConfigDeserializer().deserialize(config, ConstraintModel.class)), config::toString);
            assertEquals(expected, violationsOf(() -> engineDeserializer().deserializeFields(config, new ConstraintModel())), config::toString);
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("formats")
    void aWriteGivesTheSameViolations(Format format) {
        for (Consumer<ConstraintModel> invalid : writeCases()) {
            ConstraintModel model = new ConstraintModel();
            invalid.accept(model);
            List<String> expected = violationsOf(() -> referenceSerializer.serializeFields(model, format.createConfig()));
            assertEquals(expected, violationsOf(() -> engineSerializer().serializeFields(model, format.createConfig())));
            assertEquals(expected, violationsOf(() -> engineSerializer().serialize(model, format::createConfig)));
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("formats")
    void aValidModelIsReadAndWrittenByBoth(Format format) {
        Config written = format.createConfig();
        assertDoesNotThrow(() -> engineSerializer().serializeFields(new ConstraintModel(), written));
        ConstraintModel read = assertDoesNotThrow(() -> engineDeserializer().deserialize(written, ConstraintModel.class));
        assertEquals(25565, read.port);
        assertEquals(2, read.backups.get(1).port);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("formats")
    void aRefusedWriteLeavesAnExistingConfigurationAsBefore(Format format) {
        ConstraintModel model = new ConstraintModel();
        model.port = 0;
        Config destination = format.createConfig();
        destination.set(List.of("kept"), "yes");
        assertThrows(SerdeConstraintException.class, () -> engineSerializer().serializeFields(model, destination));
        assertEquals(Map.of("kept", "yes"), destination.valueMap());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("formats")
    void aRefusedReadIntoAnExistingObjectRestoresIt(Format format) {
        Config config = valid(format);
        config.set(List.of("port"), 0);
        config.set(List.of("limits"), section(format, "players", 101));
        ConstraintModel existing = new ConstraintModel();
        ConstraintModel.Limits limits = existing.limits;
        List<Backup> backups = existing.backups;
        assertThrows(SerdeConstraintException.class, () -> engineDeserializer().deserializeFields(config, existing));
        assertEquals(25565, existing.port);
        assertSame(limits, existing.limits);
        assertEquals(10, existing.limits.players);
        assertSame(backups, existing.backups);
        assertEquals(2, existing.backups.size());
    }

    // ====== constraints and assertions (C5, M10) ======

    @Test
    void aViolationBeforeAFailedAssertionIsRaisedByBoth() {
        List<String> expected = violationsOf(() -> referenceSerializer.serializeFields(new ConstraintThenAssert(), Config.inMemory()));
        assertEquals(expected, violationsOf(() -> engineSerializer().serializeFields(new ConstraintThenAssert(), Config.inMemory())));
        assertThrows(SerdeAssertException.class, () -> referenceSerializer.serializeFields(new AssertThenConstraint(), Config.inMemory()));
        assertThrows(SerdeAssertException.class, () -> engineSerializer().serializeFields(new AssertThenConstraint(), Config.inMemory()));
    }

    @Test
    void aNormalReadRaisesTheNestedFailureFirst() {
        Config config = Config.inMemory();
        Config child = Config.inMemory();
        child.set(List.of("name"), "");
        config.set(List.of("child"), child);
        for (ConfigDeserializer deserializer : List.of(referenceDeserializer, engineDeserializer())) {
            Throwable error = assertThrows(RuntimeException.class, () -> deserializer.deserialize(config, Parent.class));
            while (!(error instanceof SerdeAssertException) && error.getCause() != null) {
                error = error.getCause();
            }
            assertInstanceOf(SerdeAssertException.class, error);
            assertTrue(error.getMessage().contains("name"), error::getMessage);
        }
    }

    // ====== the renamed field (US4-3, FR-051) ======

    @Test
    void aRenamedFieldIsReportedUnderTheKeyOfTheEngine() {
        Renamed renamed = renamedField();
        SerdeConstraintException error = assertThrows(SerdeConstraintException.class,
            () -> engineSerializer().serializeFields(renamed.model(), Config.inMemory()));
        assertEquals(List.of(renamed.key()), error.getViolations().get(0).path());
    }

    // ====== evaluation (E3, SC-008) ======

    private static SerdeEvaluator evaluator(SerdeContext context) {
        return SerdeConstraints.evaluator(context).orElseThrow();
    }

    private void assertSameEvaluation(ModelEvaluation expected, ModelEvaluation actual) {
        assertEquals(described(expected.assertionFailures()), described(actual.assertionFailures()));
        assertEquals(described(expected.constraintViolations()), described(actual.constraintViolations()));
        assertEquals(described(expected.all()), described(actual.all()));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("formats")
    void anEvaluatedReadGivesTheSameFailures(Format format) {
        Config config = valid(format);
        config.set(List.of("port"), 0);
        config.set(List.of("limits"), section(format, "players", 101));
        assertSameEvaluation(evaluator(reference()).evaluateRead(config, ConstraintModel.class),
            evaluator(engine()).evaluateRead(config, ConstraintModel.class));

        Config parent = section(format, "child", section(format, "name", ""));
        ModelEvaluation expected = evaluator(reference()).evaluateRead(parent, Parent.class);
        assertEquals(List.of("[child, name] NOT_EMPTY ", "[child] CUSTOM Child"), described(expected.assertionFailures()));
        assertSameEvaluation(expected, evaluator(engine()).evaluateRead(parent, Parent.class));

        Config throwing = section(format, "value", "v");
        ModelEvaluation thrown = evaluator(engine()).evaluateRead(throwing, Throwing.class);
        assertSameEvaluation(evaluator(reference()).evaluateRead(throwing, Throwing.class), thrown);
        assertInstanceOf(IllegalStateException.class, thrown.assertionFailures().get(0).cause());
    }

    @Test
    void anEvaluatedWriteGivesTheSameFailures() {
        ConstraintModel model = new ConstraintModel();
        model.port = 0;
        model.backups.get(1).port = 0;
        assertSameEvaluation(evaluator(reference()).evaluateWrite(model), evaluator(engine()).evaluateWrite(model));
        assertSameEvaluation(evaluator(reference()).evaluateWrite(new Parent()), evaluator(engine()).evaluateWrite(new Parent()));

        SharedPair pair = new SharedPair();
        pair.a = pair.b = new TwoConditions();
        ModelEvaluation expected = evaluator(reference()).evaluateWrite(pair);
        assertEquals(4, expected.assertionFailures().size());
        assertSameEvaluation(expected, evaluator(engine()).evaluateWrite(pair));
        assertFalse(expected.isEmpty());
    }

    /** @return the target type of the model of the suite */
    protected static Type modelType() {
        return ConstraintModel.class;
    }

    /** @return a section of the in-memory format, for the subclasses */
    protected static UnmodifiableConfig inMemory(Object... keysAndValues) {
        Config config = Config.inMemory();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            config.set(List.of((String)keysAndValues[i]), keysAndValues[i + 1]);
        }
        return config;
    }
}
