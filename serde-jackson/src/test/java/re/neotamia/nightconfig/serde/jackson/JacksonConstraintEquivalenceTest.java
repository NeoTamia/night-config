package re.neotamia.nightconfig.serde.jackson;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonMerge;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.serde.ConfigDeserializer;
import re.neotamia.nightconfig.core.serde.ConfigSerializer;
import re.neotamia.nightconfig.core.serde.ConstraintViolation;
import re.neotamia.nightconfig.core.serde.SerdeAssertException;
import re.neotamia.nightconfig.core.serde.SerdeConstraintException;
import re.neotamia.nightconfig.core.serde.SerdeConstraints;
import re.neotamia.nightconfig.core.serde.annotations.SerdeAssert;
import re.neotamia.nightconfig.core.serde.annotations.SerdeAssert.AssertThat;
import re.neotamia.nightconfig.core.serde.annotations.SerdeLength;
import re.neotamia.nightconfig.core.serde.annotations.SerdeMax;
import re.neotamia.nightconfig.core.serde.annotations.SerdeMin;
import re.neotamia.nightconfig.serde.testkit.AbstractConstraintEquivalenceTest;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.annotation.JsonSerialize;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The constraint equivalence suite with Jackson (spec 004, US4, M10 to M13), and the inclusion rules of Jackson ({@code @JsonInclude}) that only the
 * conversion decides.
 */
class JacksonConstraintEquivalenceTest extends AbstractConstraintEquivalenceTest {

    private final JacksonSerdeEngine engine = JacksonSerdeEngine.builder(JsonMapper.builder().build()).build();

    public static class RenamedModel {
        @JsonProperty("server-port")
        @SerdeMin(1)
        public int port = 0;
    }

    @Override
    protected ConfigSerializer engineSerializer() {
        return engine;
    }

    @Override
    protected ConfigDeserializer engineDeserializer() {
        return engine;
    }

    @Override
    protected Renamed renamedField() {
        return new Renamed(new RenamedModel(), "server-port");
    }

    // ====== conditional keys (M10) ======

    public static class NonNull {
        @JsonInclude(JsonInclude.Include.NON_NULL)
        @SerdeLength(min = 1)
        public String s = "";
    }

    public static class NonEmpty {
        @JsonInclude(JsonInclude.Include.NON_EMPTY)
        @SerdeLength(min = 1)
        public String s = "";
    }

    public static class NonNullThenAssert {
        @JsonInclude(JsonInclude.Include.NON_NULL)
        @SerdeLength(min = 1)
        public String s = "";
        @SerdeAssert(AssertThat.NOT_NULL)
        public String owner = null;
    }

    public static class NonNullThenViolation {
        @JsonInclude(JsonInclude.Include.NON_NULL)
        @SerdeLength(min = 1)
        public String s = "";
        @SerdeMin(1)
        public int port = 0;
    }

    public static class AssertThenNonNull {
        @SerdeAssert(AssertThat.NOT_NULL)
        public String owner = null;
        @JsonInclude(JsonInclude.Include.NON_NULL)
        @SerdeLength(min = 1)
        public String s = "";
    }

    private static List<List<Object>> paths(SerdeConstraintException error) {
        return error.getViolations().stream().map(ConstraintViolation::path).toList();
    }

    @Test
    void anEmptyTextWrittenUnderNonNullIsReportedAndLeavesTheDestinationAsBefore() {
        CommentedConfig destination = CommentedConfig.inMemory();
        destination.set("kept", 1);
        destination.setComment("kept", "the comment");
        SerdeConstraintException error = assertThrows(SerdeConstraintException.class, () -> engine.serializeFields(new NonNull(), destination));
        assertEquals(List.of(List.of("s")), paths(error));
        assertEquals(Map.of("kept", 1), destination.valueMap());
        assertEquals("the comment", destination.getComment("kept"));
        assertThrows(SerdeConstraintException.class, () -> engine.serialize(new NonNull(), Config::inMemory));
    }

    @Test
    void anEmptyTextNotWrittenUnderNonEmptyIsNotReported() {
        Config written = assertDoesNotThrow(() -> engine.serializeFields(new NonEmpty(), Config::inMemory));
        assertEquals(Map.of(), written.valueMap());
        assertDoesNotThrow(() -> engine.serialize(new NonEmpty(), Config::inMemory));
    }

    @Test
    void theWrittenCandidateComesBeforeALaterFailure() {
        SerdeConstraintException beforeAssert = assertThrows(SerdeConstraintException.class,
            () -> engine.serializeFields(new NonNullThenAssert(), Config.inMemory()));
        assertEquals(List.of(List.of("s")), paths(beforeAssert));
        SerdeConstraintException beforeViolation = assertThrows(SerdeConstraintException.class,
            () -> engine.serializeFields(new NonNullThenViolation(), Config.inMemory()));
        assertEquals(List.of(List.of("s"), List.of("port")), paths(beforeViolation));
    }

    @Test
    void aFailedAssertionBeforeEveryCandidateIsRaisedBeforeTheConversion() {
        Config destination = Config.inMemory();
        assertThrows(SerdeAssertException.class, () -> engine.serializeFields(new AssertThenNonNull(), destination));
        assertEquals(Map.of(), destination.valueMap());
    }

    @Test
    void validateReportsACandidateThatJacksonDoesNotWrite() {
        assertEquals(1, SerdeConstraints.validator(engine).validate(new NonEmpty()).size());
    }

    // ====== @JsonMerge (C7) ======

    public static class Inner {
        @SerdeMax(100)
        public int players = 10;
    }

    public static class Merged {
        @SerdeMin(1)
        public int port = 1;
        @JsonMerge
        public Inner inner = new Inner();
        @JsonMerge
        public List<String> names = new ArrayList<>(List.of("a"));
    }

    @Test
    void aRefusedReadRestoresTheObjectsAndListsJacksonMergesIntoInPlace() {
        Merged existing = new Merged();
        Inner inner = existing.inner;
        List<String> names = existing.names;
        Config config = Config.inMemory();
        config.set("port", 0);
        Config innerConfig = Config.inMemory();
        innerConfig.set("players", 50);
        config.set("inner", innerConfig);
        config.set("names", List.of("b"));
        assertThrows(SerdeConstraintException.class, () -> engine.deserializeFields(config, existing));
        assertEquals(1, existing.port);
        assertSame(inner, existing.inner);
        assertEquals(10, existing.inner.players);
        assertSame(names, existing.names);
        assertEquals(List.of("a"), existing.names);
    }

    // ====== a list of sections at the root of serialize (M10) ======

    @Test
    void theCandidatesOfAListOfSectionsAreDecidedOnTheWrittenList() {
        assertDoesNotThrow(() -> engine.serialize(List.of(new NonEmpty(), new NonEmpty()), Config::inMemory));
        SerdeConstraintException error = assertThrows(SerdeConstraintException.class,
            () -> engine.serialize(List.of(new NonEmpty(), new NonNull()), Config::inMemory));
        assertEquals(List.of(List.of(1, "s")), paths(error));
    }

    // ====== review of phase 6 ======

    @Test
    void aCandidateThatJacksonDoesNotWriteIsNotReportedOverAKeyAlreadyInTheDestination() {
        Config destination = Config.inMemory();
        destination.set("s", "old");
        assertDoesNotThrow(() -> engine.serializeFields(new NonEmpty(), destination));
        assertEquals(Map.of("s", "old"), destination.valueMap());
    }

    /** A value filter that excludes every value. */
    public static class Always {
        @Override
        public boolean equals(Object other) {
            return true;
        }

        @Override
        public int hashCode() {
            return 0;
        }
    }

    public static class Low {
        @SerdeMin(1)
        public int x = 0;
    }

    public static class Filtered {
        @JsonInclude(value = JsonInclude.Include.CUSTOM, valueFilter = Always.class)
        public Low inner = new Low();
        @JsonInclude(value = JsonInclude.Include.CUSTOM, valueFilter = Always.class)
        public List<Low> list = List.of(new Low());
    }

    @Test
    void theValueOfAKeyJacksonDoesNotWriteIsNotCheckedBelowIt() {
        Config written = assertDoesNotThrow(() -> engine.serializeFields(new Filtered(), Config::inMemory));
        assertEquals(Map.of(), written.valueMap());
        assertDoesNotThrow(() -> engine.serialize(new Filtered(), Config::inMemory));
        assertTrue(SerdeConstraints.evaluator(engine.serdeContext()).orElseThrow().evaluateWrite(new Filtered()).isEmpty());
    }

    // ====== assertions of conditional keys stay unconditional (M3) ======

    public static class NullUnderNonNull {
        @JsonInclude(JsonInclude.Include.NON_NULL)
        @SerdeAssert(AssertThat.NOT_NULL)
        public String a = null;
    }

    public static class EmptyUnderNonEmpty {
        @JsonInclude(JsonInclude.Include.NON_EMPTY)
        @SerdeAssert(AssertThat.NOT_EMPTY)
        public String a = "";
    }

    public static class AssertedInner {
        @SerdeAssert(AssertThat.NOT_NULL)
        public String a = null;
    }

    public static class FilteredAsserted {
        @JsonInclude(value = JsonInclude.Include.CUSTOM, valueFilter = Always.class)
        public AssertedInner inner = new AssertedInner();
    }

    @Test
    void theAssertionsOfAConditionalKeyAreRaisedByTheWriteAndReportedByTheEvaluation() {
        var evaluator = SerdeConstraints.evaluator(engine.serdeContext()).orElseThrow();
        for (Object model : List.of(new NullUnderNonNull(), new EmptyUnderNonEmpty(), new FilteredAsserted())) {
            assertThrows(SerdeAssertException.class, () -> engine.serializeFields(model, Config.inMemory()), model.getClass().getSimpleName());
            assertEquals(1, evaluator.evaluateWrite(model).assertionFailures().size(), model.getClass().getSimpleName());
        }
    }

    // ====== a serializer that re-enters the engine during an evaluation (E5) ======

    public static class Checked {
        public static int calls;

        @SerdeAssert(value = AssertThat.CUSTOM, customCheck = "refuse")
        public String v = "x";

        public boolean refuse(String v) {
            calls++;
            return false;
        }
    }

    /** Writes a {@link Checked} through the engine itself, then as a text. */
    public static final class ReEntering extends ValueSerializer<Checked> {
        static JacksonSerdeEngine engine;

        @Override
        public void serialize(Checked value, JsonGenerator gen, SerializationContext ctxt) {
            engine.serialize(value, Config::inMemory);
            gen.writeString(value.v);
        }
    }

    public static class ReEnteringHolder {
        @JsonSerialize(using = ReEntering.class)
        public Checked inner = new Checked();
    }

    @Test
    void aSerializerThatReEntersTheEngineDuringAnEvaluationGivesEachFailureOnce() {
        ReEntering.engine = engine;
        Checked.calls = 0;
        var evaluation = SerdeConstraints.evaluator(engine.serdeContext()).orElseThrow().evaluateWrite(new ReEnteringHolder());
        assertEquals(1, evaluation.assertionFailures().size(), evaluation.assertionFailures()::toString);
        assertEquals(1, Checked.calls);
    }
}
