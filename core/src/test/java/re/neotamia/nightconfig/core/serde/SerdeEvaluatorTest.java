package re.neotamia.nightconfig.core.serde;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.annotations.SerdeAssert.AssertThat;
import re.neotamia.nightconfig.core.serde.annotations.SerdePhase;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.AssertOnly;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.Backup;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.BadShape;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.EvalBackup;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.CountedInner;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.HandBuiltChild;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.HolderOfParent;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.HolderOfSkippedPort;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.HolderOfWrapper;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.ParentOfHandBuilt;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.SharedBaseFirst;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.SharedSubFirst;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.SkippedPort;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.Wrapper;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.ConvertingCheck;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.CustomSkip;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.ErrorCheck;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.EvalLimits;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.Named;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.WithDefaultSection;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.EvalRecord;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.HolderOfBad;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.Inner;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.InnerShared;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.Limits;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.MissingCheck;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.NestedEvaluation;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.NullIntDefault;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.Outer;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.Parent;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.Server;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.ServerConfig;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.Shape;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.SharedWrite;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.Stateful;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.StatefulHolder;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.Throwing;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.WriteDefaultThrows;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.WriteStaticDefaultThrows;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The evaluation of every assertion and constraint of a read or a write (contract
 * constraints-api § 10, E1 to E11; FR-035, FR-036; US2-8, US2-9).
 */
class SerdeEvaluatorTest {

    private final ObjectSerializer serializer = ObjectSerializer.standard();
    private final ObjectDeserializer deserializer = ObjectDeserializer.standard();
    private final SerdeContext context = new SerdeContext(serializer, deserializer);
    private final SerdeEvaluator evaluator = SerdeConstraints.evaluator(context).orElseThrow();

    // ---- helpers ----

    private Config written(Object model) {
        return serializer.serializeFields(model, Config::inMemory);
    }

    private static Config section(Object... keysAndValues) {
        Config config = Config.inMemory();
        for (int i = 0; i < keysAndValues.length; i += 2) {
            config.set((String)keysAndValues[i], keysAndValues[i + 1]);
        }
        return config;
    }

    private static List<String> describe(List<? extends FieldViolation> violations) {
        List<String> result = new ArrayList<>();
        for (FieldViolation violation : violations) {
            String what = violation instanceof AssertionFailure failure
                ? failure.condition().name() : "constraint";
            result.add(violation.path() + " " + what);
        }
        return result;
    }

    private Config invalidServerFile() {
        Config config = written(new Server());
        config.set("owner", null);
        config.set("motd", "");
        config.set("slots", 3);
        config.set("port", 70000);
        config.set("limits", section("players", 150));
        config.set("backups", List.of(section("name", "a"), section("name", "")));
        return config;
    }

    // ---- evaluateRead ----

    @Test
    void aReadCollectsEveryFailedConditionThenTheConstraints() {
        ModelEvaluation read = evaluator.evaluateRead(invalidServerFile(), Server.class);

        assertEquals(List.of("[owner] NOT_NULL", "[motd] NOT_EMPTY", "[slots] CUSTOM",
            "[limits, players] CUSTOM", "[backups, 1, name] NOT_EMPTY"),
            describe(read.assertionFailures()));
        assertEquals(List.of("[port] constraint"), describe(read.constraintViolations()));
        List<FieldViolation> all = new ArrayList<>(read.assertionFailures());
        all.addAll(read.constraintViolations());
        assertEquals(all, read.all());
        assertEquals(SerdePhase.DESERIALIZING, read.phase());

        Server server = assertInstanceOf(Server.class, read.result());
        assertNull(server.owner);
        assertEquals("", server.motd);
        assertEquals(3, server.slots);
        assertEquals(70000, server.port);

        AssertionFailure owner = read.assertionFailures().get(0);
        assertNull(owner.value());
        assertEquals(SerdePhase.DESERIALIZING, owner.phase());
        assertEquals(List.of(AssertThat.NOT_NULL), List.of(owner.assertion().value()));
        assertEquals("owner: fails NOT_NULL of @SerdeAssert, found null", owner.message());
        assertEquals("motd: fails NOT_EMPTY of @SerdeAssert, found \"\"",
            read.assertionFailures().get(1).message());
    }

    @Test
    void aValidReadHasNoFailure() {
        ModelEvaluation read = evaluator.evaluateRead(written(new Server()), Server.class);
        assertTrue(read.isEmpty());
        assertEquals(List.of(), read.all());
    }

    @Test
    void aSerdeConfigAssertionAndASerializingOnlyAssertionFollowTheirPhase() {
        Config config = written(new Server());
        config.set("description", "");
        config.set("writeOnly", null);
        ModelEvaluation read = evaluator.evaluateRead(config, Server.class);
        assertEquals(List.of("[description] NOT_EMPTY"), describe(read.assertionFailures()));
    }

    @Test
    void aModelWithAssertionsOnlyGetsItsRealPaths() {
        ModelEvaluation read = evaluator.evaluateRead(section("value", null), AssertOnly.class);
        assertEquals(List.of("[value] NOT_NULL"), describe(read.assertionFailures()));
    }

    @Test
    void anInstanceBuiltByTheDeveloperGetsItsFailuresNotLocated() {
        ObjectDeserializer engine = ObjectDeserializer.builder().build();
        engine.registerDeserializerProvider((valueClass, resultType) ->
            resultType.getFullType() == Limits.class
                ? (ValueDeserializer<Object, Object>)(value, type, ctx) -> new Limits(101)
                : null);
        SerdeEvaluator own = SerdeConstraints.evaluator(new SerdeContext(serializer, engine))
            .orElseThrow();
        ModelEvaluation read = own.evaluateRead(written(new ServerConfig()), ServerConfig.class);
        assertEquals(List.of("[] constraint"), describe(read.constraintViolations()));
        assertEquals("players of " + Limits.class.getName()
            + " (not located): must be at most 100, found 101",
            read.constraintViolations().get(0).message());
    }

    @Test
    void theComponentsOfARecordAreNotAssertedOnReadButItsNestedClassIs() {
        ModelEvaluation read = evaluator.evaluateRead(section("name", "",
            "nested", section("name", "")), EvalRecord.class);
        assertEquals(List.of("[nested, name] NOT_EMPTY"), describe(read.assertionFailures()));

        ModelEvaluation write = evaluator.evaluateWrite(new EvalRecord("", new EvalBackup("")));
        assertEquals(List.of("[name] NOT_EMPTY", "[nested, name] NOT_EMPTY"),
            describe(write.assertionFailures()));
    }

    // ---- order (E8) ----

    @Test
    void aReadAssertsPostOrderAndAWritePreOrder() {
        ModelEvaluation read = evaluator.evaluateRead(section("child", section("name", "")),
            Parent.class);
        assertEquals(List.of("[child, name] NOT_EMPTY", "[child] CUSTOM"),
            describe(read.assertionFailures()));

        ModelEvaluation write = evaluator.evaluateWrite(new Parent());
        assertEquals(List.of("[child] CUSTOM", "[child, name] NOT_EMPTY"),
            describe(write.assertionFailures()));
    }

    // ---- evaluateWrite ----

    @Test
    void aWriteCollectsTheConstraintsThenTheAssertions() {
        Server server = new Server();
        server.owner = null;
        server.port = 70000;
        ModelEvaluation write = evaluator.evaluateWrite(server);

        assertEquals(List.of("[port] constraint"), describe(write.constraintViolations()));
        assertEquals(List.of("[owner] NOT_NULL"), describe(write.assertionFailures()));
        List<FieldViolation> all = new ArrayList<>(write.constraintViolations());
        all.addAll(write.assertionFailures());
        assertEquals(all, write.all());
        assertNull(write.result());
        assertEquals(SerdePhase.SERIALIZING, write.phase());
        assertEquals(SerdePhase.SERIALIZING, write.assertionFailures().get(0).phase());
        assertTrue(evaluator.evaluateWrite(null).isEmpty());
    }

    @Test
    void aSharedInstanceFailsAtEachOfItsPathsOnWrite() {
        SharedWrite model = new SharedWrite();
        model.a = model.b = new EvalBackup("");
        assertEquals(List.of("[a, name] NOT_EMPTY", "[b, name] NOT_EMPTY"),
            describe(evaluator.evaluateWrite(model).assertionFailures()));

        ServerConfig server = new ServerConfig();
        Backup shared = new Backup(0);
        server.backups = List.of(shared, shared);
        assertEquals(List.of("[backups, 0, port] constraint", "[backups, 1, port] constraint"),
            describe(evaluator.evaluateWrite(server).constraintViolations()));
    }

    @Test
    void aSharedInnerFailsTwiceAtEachOfItsFivePaths() {
        Inner inner = new Inner();
        InnerShared model = new InnerShared();
        model.base = model.one = model.two = inner;
        model.list = List.of(inner);
        model.map = Map.of("k", inner);
        List<AssertionFailure> failures = evaluator.evaluateWrite(model).assertionFailures();

        assertEquals(10, failures.size());
        assertEquals(List.of(List.of("one", "text"), List.of("one", "text"),
            List.of("two", "text"), List.of("two", "text"), List.of("list", 0, "text"),
            List.of("list", 0, "text"), List.of("map", "k", "text"), List.of("map", "k", "text"),
            List.of("base", "text"), List.of("base", "text")),
            failures.stream().map(AssertionFailure::path).toList());
    }

    @Test
    void aStatefulCheckFailsAtItsSecondPathOnly() {
        StatefulHolder holder = new StatefulHolder();
        holder.a = holder.b = new Stateful();
        assertEquals(List.of("[b, value] CUSTOM"),
            describe(evaluator.evaluateWrite(holder).assertionFailures()));
    }

    // ---- conditions (E5) ----

    @Test
    void notNullAndCustomOnNullGiveOneFailure() {
        Config config = written(new Server());
        config.set("code", null);
        assertEquals(List.of("[code] NOT_NULL"),
            describe(evaluator.evaluateRead(config, Server.class).assertionFailures()));
    }

    @Test
    void aCustomCheckWithAPrimitiveParameterIsNotCalledOnNull() {
        SerdeEvaluationException error = assertThrows(SerdeEvaluationException.class,
            () -> evaluator.evaluateRead(Config.inMemory(), NullIntDefault.class));
        assertEquals(List.of("[] NOT_NULL"),
            describe(error.getPartialEvaluation().assertionFailures()));
        assertEquals("slots of " + NullIntDefault.class.getName()
            + " (not located): fails NOT_NULL of @SerdeAssert, found null",
            error.getPartialEvaluation().assertionFailures().get(0).message());
    }

    @Test
    void aThrowingCheckNextToAFailingConditionGivesTwoFailures() {
        Config config = written(new Server());
        config.set("note", "");
        ModelEvaluation read = evaluator.evaluateRead(config, Server.class);
        assertEquals(List.of("[note] NOT_EMPTY", "[note] CUSTOM"),
            describe(read.assertionFailures()));
        AssertionFailure thrown = read.assertionFailures().get(1);
        assertInstanceOf(IllegalStateException.class, thrown.cause());
        assertEquals("note: the custom check throwing of @SerdeAssert threw "
            + "java.lang.IllegalStateException: cannot check an empty note", thrown.message());
    }

    @Test
    void eachCheckIsCalledOncePerValue() {
        Server server = new Server();
        server.slots = 3;
        evaluator.evaluateWrite(server);
        assertEquals(1, server.evenCalls);
    }

    // ---- throwing checks (E6, FR-036) ----

    @Test
    void theCauseOfEachThrowingShapeIsTheExceptionOfTheCheck() {
        ModelEvaluation read = evaluator.evaluateRead(throwingFile(), Throwing.class);
        List<AssertionFailure> failures = read.assertionFailures();

        assertEquals(List.of("[first] CUSTOM", "[second] CUSTOM", "[third] CUSTOM",
            "[last] NOT_EMPTY"), describe(failures));
        assertEquals("static check a", assertInstanceOf(IllegalArgumentException.class,
            failures.get(0).cause()).getMessage());
        assertEquals("instance check b", assertInstanceOf(IllegalStateException.class,
            failures.get(1).cause()).getMessage());
        assertEquals("predicate c", assertInstanceOf(UnsupportedOperationException.class,
            failures.get(2).cause()).getMessage());
        assertNull(failures.get(3).cause());
    }

    @Test
    void outsideAnEvaluationAStaticCheckKeepsItsExceptionInTheCauseChain() {
        Config config = throwingFile();
        SerdeException error = assertThrows(SerdeException.class,
            () -> deserializer.deserializeFields(config, Throwing::new));
        assertTrue(hasCause(error, IllegalArgumentException.class, "static check a"),
            () -> chain(error));
    }

    @Test
    void outsideAnEvaluationAWriteDefaultProviderKeepsItsException() {
        SerdeException error = assertThrows(SerdeException.class,
            () -> serializer.serializeFields(new WriteDefaultThrows(), Config::inMemory));
        assertTrue(hasCause(error, IllegalStateException.class, "provider failed"),
            () -> chain(error));
        SerdeException staticError = assertThrows(SerdeException.class,
            () -> serializer.serializeFields(new WriteStaticDefaultThrows(), Config::inMemory));
        assertTrue(hasCause(staticError, IllegalStateException.class, "static provider failed"),
            () -> chain(staticError));
    }

    private static Config throwingFile() {
        return section("first", "a", "second", "b", "third", "c", "after", 1, "last", "");
    }

    private static boolean hasCause(Throwable error, Class<?> type, String message) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (type.isInstance(t) && message.equals(t.getMessage())) {
                return true;
            }
        }
        return false;
    }

    private static String chain(Throwable error) {
        StringBuilder chain = new StringBuilder();
        for (Throwable t = error; t != null; t = t.getCause()) {
            chain.append(t).append(" <- ");
        }
        return chain.toString();
    }

    @Test
    void aCheckNotFoundStopsTheEvaluation() {
        SerdeEvaluationException error = assertThrows(SerdeEvaluationException.class,
            () -> evaluator.evaluateRead(section("value", 1), MissingCheck.class));
        SerdeException cause = assertInstanceOf(SerdeException.class, error.getCause());
        assertTrue(cause.getMessage().contains("nope"), cause::getMessage);
    }

    // ---- scope (E1) ----

    @Test
    void aNormalConversionStillRaisesBeforeDuringAndAfterAnEvaluation() throws Exception {
        Config invalid = invalidServerFile();
        assertThrows(SerdeAssertException.class,
            () -> deserializer.deserializeFields(invalid, Server::new));

        assertThrows(SerdeEvaluationException.class,
            () -> evaluator.evaluateRead(section("value", 1), MissingCheck.class));
        assertThrows(SerdeAssertException.class,
            () -> deserializer.deserializeFields(invalid, Server::new));

        // a conversion on another thread during an evaluation raises
        NestedEvaluation.evaluator = value -> CompletableFuture.supplyAsync(() -> {
            try {
                deserializer.deserializeFields(invalid, Server::new);
                return "no error";
            } catch (SerdeAssertException e) {
                return "raised";
            }
        }).join();
        evaluator.evaluateRead(section("value", 1), NestedEvaluation.class);
        assertEquals("raised", NestedEvaluation.nestedResult);
    }

    @Test
    void aConversionInsideACheckRaisesAndANestedEvaluationHasItsOwnResult() {
        Config invalid = invalidServerFile();
        NestedEvaluation.evaluator = value -> {
            try {
                deserializer.deserializeFields(invalid, Server::new);
                return "no error";
            } catch (SerdeAssertException e) {
                return "raised";
            }
        };
        ModelEvaluation outer = evaluator.evaluateRead(section("value", 1),
            NestedEvaluation.class);
        assertEquals("raised", NestedEvaluation.nestedResult);
        assertEquals(List.of("[value] CUSTOM"), describe(outer.assertionFailures()));

        NestedEvaluation.evaluator = value -> evaluator.evaluateRead(invalid, Server.class);
        ModelEvaluation outerAgain = evaluator.evaluateRead(section("value", 1),
            NestedEvaluation.class);
        ModelEvaluation nested = (ModelEvaluation)NestedEvaluation.nestedResult;
        assertEquals(5, nested.assertionFailures().size());
        assertEquals(List.of("[value] CUSTOM"), describe(outerAgain.assertionFailures()));
    }

    // ---- other errors (E10) ----

    @Test
    void aWrongTypeStopsTheReadWithWhatWasCollectedBefore() throws Exception {
        Config config = written(new Server());
        config.set("owner", null);
        config.set("port", 70000);
        config.set("slots", "x");
        SerdeEvaluationException error = assertThrows(SerdeEvaluationException.class,
            () -> evaluator.evaluateRead(config, Server.class));

        ModelEvaluation partial = error.getPartialEvaluation();
        assertNull(partial.result());
        assertEquals(List.of("[] NOT_NULL"), describe(partial.assertionFailures()));
        // port comes after slots: it is not converted before the error
        assertEquals(List.of(), describe(partial.constraintViolations()));
        assertTrue(partial.assertionFailures().get(0).message().startsWith("owner of "
            + Server.class.getName() + " (not located): "));
        assertInstanceOf(RuntimeException.class, error.getCause());

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(error);
        }
        try (ObjectInputStream in = new ObjectInputStream(
            new ByteArrayInputStream(bytes.toByteArray()))) {
            SerdeEvaluationException read = (SerdeEvaluationException)in.readObject();
            assertTrue(read.getPartialEvaluation().isEmpty());
            assertEquals(error.getMessage(), read.getMessage());
        }
    }

    @Test
    void aStoppedWriteHoldsTheViolationsBeforeTheError() {
        ObjectSerializer engine = ObjectSerializer.builder().build();
        engine.registerSerializerForClass(Limits.class, (value, ctx) -> {
            throw new IllegalStateException("cannot write the limits");
        });
        SerdeEvaluator own = SerdeConstraints.evaluator(new SerdeContext(engine, deserializer))
            .orElseThrow();
        ServerConfig server = new ServerConfig();
        server.port = 0;
        server.backups.get(0).port = 0;
        SerdeEvaluationException error = assertThrows(SerdeEvaluationException.class,
            () -> own.evaluateWrite(server));
        assertEquals(List.of("[port] constraint"),
            describe(error.getPartialEvaluation().constraintViolations()));
    }

    @Test
    void anInconsistentDeclarationFoundByTheWalkStopsTheEvaluation() {
        ObjectDeserializer engine = ObjectDeserializer.builder().build();
        engine.registerDeserializerProvider((valueClass, resultType) ->
            resultType.getFullType() == Shape.class
                ? (ValueDeserializer<Object, Object>)(value, type, ctx) -> new BadShape()
                : null);
        SerdeEvaluator own = SerdeConstraints.evaluator(new SerdeContext(serializer, engine))
            .orElseThrow();
        SerdeEvaluationException error = assertThrows(SerdeEvaluationException.class,
            () -> own.evaluateRead(section("before", 1, "shape", section("value", 1)),
                HolderOfBad.class));
        assertTrue(error.getCause().getMessage().startsWith("Invalid constraint on field "
            + BadShape.class.getName()), error.getCause()::getMessage);
    }

    @Test
    void anInconsistentDeclarationFoundBeforeTheConversionRaisesAsUsual() {
        SerdeException error = assertThrows(SerdeException.class,
            () -> evaluator.evaluateRead(section("before", 1, "value", 5),
                re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.BadRange.class));
        assertTrue(!(error instanceof SerdeEvaluationException));
    }

    // ---- engines without constraint check (E4) ----

    /**
     * An engine with a describer that checks no constraint itself: it reads an {@link Outer} by
     * hand and its nested backup through the default engine.
     */
    static final class HandEngine implements ConfigSerializer, ConfigDeserializer,
        ConfigKeyDescriber {
        private final ObjectDeserializer nested = ObjectDeserializer.standard();
        private final ConfigKeyDescriber describer =
            ConfigKeyDescriber.of(ObjectSerializer.standard()).orElseThrow();

        @Override
        public Object serialize(Object value, Supplier<? extends Config> configSupplier) {
            Config config = configSupplier.get();
            serializeFields(value, config);
            return config;
        }

        @Override
        public void serializeFields(Object source, Config destination) {
            Outer outer = (Outer)source;
            destination.set("a", outer.a);
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> T deserialize(Object configValue, Type targetType) {
            UnmodifiableConfig config = (UnmodifiableConfig)configValue;
            Outer outer = new Outer();
            outer.a = config.getInt("a");
            outer.inner = nested.deserialize(config.get("inner"), Backup.class);
            return (T)outer;
        }

        @Override
        public void deserializeFields(UnmodifiableConfig source, Object destination) {
        }

        @Override
        public TypeKeys describe(Type type) {
            return describer.describe(type);
        }
    }

    @Test
    void theEvaluatorWalksForTheEnginesThatCheckNoConstraint() {
        HandEngine engine = new HandEngine();
        SerdeEvaluator hand = SerdeConstraints.evaluator(new SerdeContext(engine, engine))
            .orElseThrow();

        ModelEvaluation read = hand.evaluateRead(section("a", 5, "inner", section("port", 1)),
            Outer.class);
        assertEquals(List.of("[a] constraint"), describe(read.constraintViolations()));

        assertThrows(SerdeEvaluationException.class, () -> hand.evaluateRead(section("a", 1,
            "inner", section("port", 0)), Outer.class));

        Outer outer = new Outer();
        outer.a = 5;
        assertEquals(List.of("[a] constraint"),
            describe(hand.evaluateWrite(outer).constraintViolations()));
    }

    @Test
    void aContextWithoutDescriberGivesNoEvaluator() {
        ConstraintValidatorTest.ExternalEngine external =
            new ConstraintValidatorTest.ExternalEngine();
        assertTrue(SerdeConstraints.evaluator(new SerdeContext(external, external)).isEmpty());
    }

    // ---- the records of the evaluation ----

    @Test
    void theRecordsCheckTheirInvariants() throws Exception {
        var field = Server.class.getField("owner");
        var assertion = field.getAnnotationsByType(
            re.neotamia.nightconfig.core.serde.annotations.SerdeAssert.class)[0];
        assertThrows(IllegalArgumentException.class, () -> new AssertionFailure(List.of("owner"),
            field, assertion, AssertThat.NOT_NULL, SerdePhase.BOTH, null, null, "m"));
        assertThrows(IllegalArgumentException.class, () -> new AssertionFailure(List.of("owner"),
            field, assertion, AssertThat.NOT_EMPTY, SerdePhase.DESERIALIZING, null, null, "m"));
        assertThrows(IllegalArgumentException.class, () -> new AssertionFailure(List.of("owner"),
            field, assertion, AssertThat.NOT_NULL, SerdePhase.DESERIALIZING, null,
            new RuntimeException(), "m"));
        assertThrows(IllegalArgumentException.class, () -> new ModelEvaluation(null, List.of(),
            List.of(), SerdePhase.BOTH));
        ModelEvaluation empty = new ModelEvaluation(null, List.of(), List.of(),
            SerdePhase.SERIALIZING);
        assertTrue(empty.isEmpty());
        assertSame(List.of().getClass(), empty.all().getClass());
    }

    // ---- review of Phase 5 ----

    @Test
    void aFastPathConversionInsideACheckRaisesAsUsual() {
        ConvertingCheck.conversion = () -> deserializer.deserializeFields(section("name", ""),
            Named::new);
        ModelEvaluation read = evaluator.evaluateRead(section("value", 1), ConvertingCheck.class);
        assertInstanceOf(SerdeAssertException.class, ConvertingCheck.outcome);
        assertEquals(List.of(), describe(read.assertionFailures()));

        Named empty = new Named();
        empty.name = "";
        ConvertingCheck.conversion = () -> serializer.serializeFields(empty, Config::inMemory);
        ModelEvaluation write = evaluator.evaluateWrite(new ConvertingCheck());
        assertInstanceOf(SerdeAssertException.class, ConvertingCheck.outcome);
        assertEquals(List.of(), describe(write.assertionFailures()));
    }

    @Test
    void aNestedEvaluationOfAnotherEngineWithAFastPathConversionKeepsItsOwnResult() {
        HandEngine engine = new HandEngine();
        SerdeEvaluator hand = SerdeConstraints.evaluator(new SerdeContext(engine, engine))
            .orElseThrow();
        ConvertingCheck.conversion = () -> hand.evaluateRead(section("a", 1,
            "inner", section("port", 1)), Outer.class);
        ModelEvaluation outer = evaluator.evaluateRead(section("value", 1),
            ConvertingCheck.class);
        ModelEvaluation nested = assertInstanceOf(ModelEvaluation.class, ConvertingCheck.outcome);
        assertTrue(nested.isEmpty());
        assertTrue(outer.isEmpty());
    }

    @Test
    void anErrorOfACheckLeavesNoEvaluationOnTheThread() {
        assertThrows(AssertionError.class,
            () -> evaluator.evaluateRead(section("value", "v"), ErrorCheck.class));
        assertThrows(SerdeAssertException.class,
            () -> deserializer.deserializeFields(section("name", ""), Named::new));

        re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.Node node =
            new re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.Node();
        node.next = node;
        assertThrows(StackOverflowError.class, () -> evaluator.evaluateWrite(node));
        Named empty = new Named();
        empty.name = "";
        assertThrows(SerdeAssertException.class,
            () -> serializer.serializeFields(empty, Config::inMemory));
    }

    @Test
    void aCustomWriteSkipPredicateIsCalledOnce() {
        CustomSkip written = new CustomSkip();
        written.answers = new boolean[] {false};
        assertEquals(List.of("[port] constraint"),
            describe(evaluator.evaluateWrite(written).constraintViolations()));
        assertEquals(1, written.calls);

        CustomSkip skipped = new CustomSkip();
        skipped.answers = new boolean[] {true};
        assertTrue(evaluator.evaluateWrite(skipped).isEmpty());
        assertEquals(1, skipped.calls);
    }

    @Test
    void aSectionGivenByADefaultProviderIsLocatedOnWrite() {
        assertEquals(List.of("[limits, players] constraint"),
            describe(evaluator.evaluateWrite(new WithDefaultSection()).constraintViolations()));
    }

    @Test
    void anAdapterThatCallsTheEngineHasItsAssertionsCollectedAndItsViolationsRaised() {
        ObjectDeserializer engine = ObjectDeserializer.builder().build();
        engine.registerDeserializerProvider((valueClass, resultType) -> {
            // the adapter converts its section through a public entry point of the same engine
            if (resultType.getFullType() == EvalLimits.class) {
                return (ValueDeserializer<Object, Object>)(value, type, ctx) ->
                    engine.deserializeFields((UnmodifiableConfig)value, EvalLimits::new);
            }
            if (resultType.getFullType() == Limits.class) {
                return (ValueDeserializer<Object, Object>)(value, type, ctx) ->
                    engine.deserializeFields((UnmodifiableConfig)value, Limits::new);
            }
            return null;
        });
        SerdeEvaluator own = SerdeConstraints.evaluator(new SerdeContext(serializer, engine))
            .orElseThrow();

        Config server = written(new Server());
        server.set("limits", section("players", 150));
        assertEquals(List.of("[] CUSTOM"),
            describe(own.evaluateRead(server, Server.class).assertionFailures()));

        Config config = written(new ServerConfig());
        config.set("limits", section("players", 101));
        SerdeEvaluationException error = assertThrows(SerdeEvaluationException.class,
            () -> own.evaluateRead(config, ServerConfig.class));
        assertInstanceOf(SerdeConstraintException.class, error.getCause());
    }

    @Test
    void theCauseOfACheckIsItsOwnException() {
        IllegalStateException thrown = new IllegalStateException("thrown");
        assertSame(thrown, EvaluationScope.causeOf(new SerdeException("wrapped",
            new java.lang.reflect.InvocationTargetException(thrown)), false));
        assertNull(EvaluationScope.causeOf(new IllegalArgumentException("not called"), false));
        SerdeException own = new SerdeException("the check's own error");
        assertSame(own, EvaluationScope.causeOf(own, true));
    }

    @Test
    void theMessageOfAStoppedEvaluationNamesACauseWithoutMessage() {
        ObjectDeserializer engine = ObjectDeserializer.builder().build();
        engine.registerDeserializerProvider((valueClass, resultType) ->
            resultType.getFullType() == Limits.class
                ? (ValueDeserializer<Object, Object>)(value, type, ctx) -> {
                    throw new IllegalStateException();
                }
                : null);
        SerdeEvaluator own = SerdeConstraints.evaluator(new SerdeContext(serializer, engine))
            .orElseThrow();
        SerdeEvaluationException error = assertThrows(SerdeEvaluationException.class,
            () -> own.evaluateRead(written(new ServerConfig()), ServerConfig.class));
        assertTrue(!error.getMessage().endsWith(": null"), error::getMessage);
    }

    // ---- instances converted by a nested entry point (B-1) and shared subtypes (A-1) ----

    private static ObjectDeserializer nestedEngine() {
        ObjectDeserializer engine = ObjectDeserializer.builder().build();
        engine.registerDeserializerProvider((valueClass, resultType) -> {
            Type type = resultType.getFullType();
            if (type == SkippedPort.class) {
                return (ValueDeserializer<Object, Object>)(value, t, ctx) ->
                    engine.deserializeFields((UnmodifiableConfig)value, SkippedPort::new);
            }
            if (type == ParentOfHandBuilt.class) {
                return (ValueDeserializer<Object, Object>)(value, t, ctx) ->
                    engine.deserializeFields((UnmodifiableConfig)value, ParentOfHandBuilt::new);
            }
            if (type == HandBuiltChild.class) {
                return (ValueDeserializer<Object, Object>)(value, t, ctx) -> new HandBuiltChild();
            }
            if (type == Wrapper.class) {
                return (ValueDeserializer<Object, Object>)(value, t, ctx) -> new Wrapper(
                    engine.deserializeFields(((UnmodifiableConfig)value).get("inner"),
                        CountedInner::new));
            }
            return null;
        });
        return engine;
    }

    @Test
    void aViolationBelowANestedConversionIsKept() {
        ObjectDeserializer engine = nestedEngine();
        Config config = section("x", section("other", "o"));
        assertThrows(SerdeConstraintException.class,
            () -> engine.deserializeFields(config, HolderOfSkippedPort::new));
        SerdeEvaluator own = SerdeConstraints.evaluator(new SerdeContext(serializer, engine))
            .orElseThrow();
        ModelEvaluation read = own.evaluateRead(config, HolderOfSkippedPort.class);
        assertEquals(List.of("[] constraint"), describe(read.constraintViolations()));
    }

    @Test
    void anAssertionBelowANestedConversionIsKept() {
        ObjectDeserializer engine = nestedEngine();
        SerdeEvaluator own = SerdeConstraints.evaluator(new SerdeContext(serializer, engine))
            .orElseThrow();
        ModelEvaluation read = own.evaluateRead(section("x", section("other", "o",
            "child", section("name", "x"))), HolderOfParent.class);
        assertEquals(List.of("[] NOT_EMPTY"), describe(read.assertionFailures()));
    }

    @Test
    void anInstanceConvertedByANestedEntryIsNotAssertedTwice() {
        ObjectDeserializer engine = nestedEngine();
        SerdeEvaluator own = SerdeConstraints.evaluator(new SerdeContext(serializer, engine))
            .orElseThrow();
        CountedInner.calls = 0;
        ModelEvaluation read = own.evaluateRead(section("w", section("inner",
            section("text", ""))), HolderOfWrapper.class);
        assertEquals(List.of("[] NOT_EMPTY", "[] CUSTOM"), describe(read.assertionFailures()));
        assertEquals(1, CountedInner.calls);
    }

    @Test
    void aSubtypeInstanceSharedWithABaseKeyIsReportedOnceOnEvaluateWrite() {
        assertEquals(List.of("[b, y] constraint"),
            describe(evaluator.evaluateWrite(new SharedSubFirst()).constraintViolations()));
        assertEquals(List.of("[b, y] constraint"),
            describe(evaluator.evaluateWrite(new SharedBaseFirst()).constraintViolations()));
    }
}
