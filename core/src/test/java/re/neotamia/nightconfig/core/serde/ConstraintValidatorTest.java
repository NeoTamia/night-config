package re.neotamia.nightconfig.core.serde;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.Backup;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.BadInList;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.Box;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.BoxAdapter;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.Node;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.NullSkippedWithDefault;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.ServerConfig;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.ServerConfigWithBadNested;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.WithBadWriteDefault;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.WithBox;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.WithDefault;
import re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.WithSkip;
import re.neotamia.nightconfig.core.serde.annotations.SerdeAllowedValues;
import re.neotamia.nightconfig.core.serde.annotations.SerdeDecimalMax;
import re.neotamia.nightconfig.core.serde.annotations.SerdeDecimalMin;
import re.neotamia.nightconfig.core.serde.annotations.SerdeLength;
import re.neotamia.nightconfig.core.serde.annotations.SerdeMax;
import re.neotamia.nightconfig.core.serde.annotations.SerdeMin;
import re.neotamia.nightconfig.core.serde.annotations.SerdePattern;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSize;

import java.lang.reflect.Type;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The public check of an object and of the declarations of a model (contract constraints-api § 1
 * and § 3, C6; US2-5 to US2-7, US3-4, US4-4).
 */
class ConstraintValidatorTest {

    private final ObjectSerializer serializer = ObjectSerializer.standard();
    private final ConstraintValidator validator = SerdeConstraints.validator(
        ConfigKeyDescriber.of(serializer).orElseThrow());

    private static List<List<Object>> paths(List<ConstraintViolation> violations) {
        List<List<Object>> paths = new ArrayList<>();
        for (ConstraintViolation violation : violations) {
            paths.add(violation.path());
        }
        return paths;
    }

    private static ServerConfig invalidServer() {
        ServerConfig server = new ServerConfig();
        server.port = 0;
        server.name = "Bad Name";
        server.limits.players = 101;
        server.backups.get(1).port = 70000;
        server.weights.putAll(Map.of("b", 2, "c", 3, "d", 4));
        server.tags = new String[0];
        return server;
    }

    // ---- validate ----

    @Test
    void aValidObjectHasNoViolation() {
        assertEquals(List.of(), validator.validate(new ServerConfig()));
        assertEquals(List.of(), validator.validate(null));
    }

    @Test
    void theViolationsAreTheOnesOfAWriteOfTheSameObject() {
        ServerConfig server = invalidServer();
        List<ConstraintViolation> validated = validator.validate(server);
        SerdeConstraintException written = assertThrows(SerdeConstraintException.class,
            () -> serializer.serializeFields(server, Config.inMemory()));

        assertEquals(written.getViolations(), validated);
        assertEquals(List.of(List.of("port"), List.of("name"), List.of("limits", "players"),
            List.of("backups", 1, "port"), List.of("weights"), List.of("tags")),
            paths(validated));
    }

    @Test
    void validateGivesTheVerdictOfAWriteWithItsDefaultsAndSkips() {
        assertEquals(List.of(), validator.validate(new WithDefault()));
        List<ConstraintViolation> badDefault = validator.validate(new WithBadWriteDefault());
        assertEquals(List.of(List.of("name")), paths(badDefault));
        assertEquals("too long", badDefault.get(0).value());

        WithSkip skip = new WithSkip();
        skip.always = 0;
        skip.readSkipped = 0;
        assertEquals(List.of(List.of("readSkipped")), paths(validator.validate(skip)));
        assertEquals(List.of(), validator.validate(new NullSkippedWithDefault()));
    }

    @Test
    void aCycleEndsTheWalk() {
        Node node = new Node();
        node.next = node;
        assertEquals(List.of(List.of("value")), paths(validator.validate(node)));
    }

    @Test
    void aSectionConvertedByAnAdapterIsNotSeenByValidate() {
        ObjectSerializer boxSerializer = ObjectSerializer.builder().build();
        boxSerializer.registerTypeAdapter(new BoxAdapter());
        WithBox model = new WithBox();
        model.box = new Box<>(new Backup(0));

        SerdeConstraintException written = assertThrows(SerdeConstraintException.class,
            () -> boxSerializer.serializeFields(model, Config.inMemory()));
        assertEquals(List.of(List.of()), paths(written.getViolations()));
        assertEquals(List.of(), SerdeConstraints.validator(
            ConfigKeyDescriber.of(boxSerializer).orElseThrow()).validate(model));
    }

    @Test
    void aSharedInstanceIsReportedAtEachOfItsPaths() {
        ServerConfig server = new ServerConfig();
        Backup shared = new Backup(0);
        server.backups = List.of(shared, new Backup(1), shared);
        assertEquals(List.of(List.of("backups", 0, "port"), List.of("backups", 2, "port")),
            paths(validator.validate(server)));
    }

    @Test
    void validateNeverRaisesTheConstraintError() {
        assertDoesNotThrow(() -> validator.validate(invalidServer()));
    }

    // ---- the verdict of a described value equals the one of a read (US2-5, SC-002) ----

    static class Corpus {
        @SerdeMin(1) @SerdeMax(10)
        int integer;
        @SerdeDecimalMin(value = 0, exclusive = true) @SerdeDecimalMax(1)
        double decimal;
        @SerdeMax(9007199254740992L)
        long big;
        @SerdeMin(-5)
        BigInteger bigInteger;
        @SerdeDecimalMax(0.1)
        BigDecimal bigDecimal;
        @SerdeLength(min = 1, max = 3)
        String length;
        @SerdePattern("^[a-z]+\\d?$")
        String pattern;
        @SerdeAllowedValues({"a", "b"})
        String allowed;
        @SerdeSize(min = 1, max = 2)
        List<Integer> size;
    }

    @Test
    void theVerdictOfTheDescribedValueIsTheVerdictOfARead() throws Exception {
        Map<String, List<Object>> corpus = Map.of(
            "integer", List.of(0, 1, 5, 10, 11, -3),
            "decimal", List.of(0.0, 1e-300, 0.5, 1.0, 1.0000001, -1.0, Double.NaN),
            "big", List.of(9007199254740992L, 9007199254740993L, Long.MIN_VALUE),
            "bigInteger", List.of(BigInteger.valueOf(-6), BigInteger.valueOf(-5),
                BigInteger.TEN.pow(30)),
            "bigDecimal", List.of(new BigDecimal("0.1"), new BigDecimal("0.10000000000000001"),
                BigDecimal.ZERO),
            "length", List.of("", "a", "abc", "abcd", "\uD83D\uDE00\uD83D\uDE00\uD83D\uDE00"),
            "pattern", List.of("abc", "abc1", "Abc", "abc12", "", "\u0661"),
            "allowed", List.of("a", "b", "A", "c", ""),
            "size", List.of(List.of(), List.of(1), List.of(1, 2), List.of(1, 2, 3)));
        ObjectDeserializer deserializer = ObjectDeserializer.standard();
        int checked = 0;
        for (Map.Entry<String, List<Object>> kind : corpus.entrySet()) {
            FieldConstraints constraints = SerdeConstraints.of(
                Corpus.class.getDeclaredField(kind.getKey()));
            for (Object value : kind.getValue()) {
                Config config = serializer.serializeFields(validCorpus(), Config::inMemory);
                config.set(kind.getKey(), value);
                boolean accepted = constraints.violatedBy(value).isEmpty();
                boolean read;
                try {
                    deserializer.deserializeFields(config, Corpus::new);
                    read = true;
                } catch (SerdeConstraintException e) {
                    read = false;
                }
                assertEquals(accepted, read, kind.getKey() + " = " + value);
                checked++;
            }
        }
        assertTrue(checked >= 40);
    }

    private static Corpus validCorpus() {
        Corpus corpus = new Corpus();
        corpus.integer = 1;
        corpus.decimal = 0.5;
        corpus.bigInteger = BigInteger.ZERO;
        corpus.bigDecimal = BigDecimal.ZERO;
        corpus.length = "a";
        corpus.pattern = "a";
        corpus.allowed = "a";
        corpus.size = List.of(1);
        return corpus;
    }

    // ---- checkDeclarations (US3-4) ----

    @Test
    void theDeclarationsOfNestedSectionsAreChecked() {
        SerdeException error = assertThrows(SerdeException.class,
            () -> validator.checkDeclarations(ServerConfigWithBadNested.class));
        assertTrue(error.getMessage().startsWith("Invalid constraint on field "
            + BadInList.class.getName() + ".value: "), error.getMessage());
        assertDoesNotThrow(() -> validator.checkDeclarations(ServerConfig.class));
    }

    static class WithBadInMap {
        Map<String, re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.BadInMap> map;
    }

    static class WithBadInArray {
        re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.BadInArray[] array;
    }

    @Test
    void theDeclarationsOfMapValuesAndArrayElementsAreChecked() {
        assertThrows(SerdeException.class, () -> validator.checkDeclarations(WithBadInMap.class));
        assertThrows(SerdeException.class,
            () -> validator.checkDeclarations(WithBadInArray.class));
    }

    // ---- validator of a context (FR-033, US4-4) ----

    /** An engine of another library: no key description. */
    static final class ExternalEngine implements ConfigSerializer, ConfigDeserializer {
        @Override
        public Object serialize(Object value, Supplier<? extends Config> configSupplier) {
            return value;
        }

        @Override
        public void serializeFields(Object source, Config destination) {
        }

        @Override
        public <T> T deserialize(Object configValue, Type targetType) {
            return null;
        }

        @Override
        public void deserializeFields(UnmodifiableConfig source, Object destination) {
        }
    }

    @Test
    void aContextGivesAValidatorOnlyWithADescriber() {
        SerdeContext context = new SerdeContext(ObjectSerializer.standard(),
            ObjectDeserializer.standard());
        ConstraintValidator fromContext = SerdeConstraints.validator(context).orElseThrow();
        assertEquals(paths(validator.validate(invalidServer())),
            paths(fromContext.validate(invalidServer())));

        ExternalEngine external = new ExternalEngine();
        assertTrue(SerdeConstraints.validator(new SerdeContext(external, external)).isEmpty());
    }

    // ---- pairing with the key description (US2-7) ----

    @Test
    void eachKeyOfTheDescriptionGivesTheConstraintsOfItsField() throws Exception {
        TypeKeys.Section section = (TypeKeys.Section)ConfigKeyDescriber.of(serializer)
            .orElseThrow().describe(ServerConfig.class);
        for (KeyEntry entry : section.entries()) {
            assertSame(SerdeConstraints.of(ServerConfig.class.getField(entry.javaName())),
                SerdeConstraints.of(entry.field()));
        }
        KeyEntry port = section.entries().get(0);
        assertEquals("port", port.key());
        assertEquals(2, SerdeConstraints.of(port.field()).all().size());
    }

    @Test
    void aRuntimeSubtypeIsValidatedWithTheDescriptionOfItsDeclaredClass() {
        assertEquals(List.of(), validator.validate(
            new re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.ViewA1()));
        assertEquals(List.of(), validator.validate(
            new re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.ViewA2()));
        assertEquals(List.of(List.of("a", "x")), paths(validator.validate(
            new re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.ViewA4())));
    }

    @Test
    void aSubtypeInstanceSharedWithABaseKeyIsReportedOnce() {
        assertEquals(List.of(List.of("b", "y")), paths(validator.validate(
            new re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.SharedSubFirst())));
        assertEquals(List.of(List.of("b", "y")), paths(validator.validate(
            new re.neotamia.nightconfig.core.serde.constraints.ConstraintModels.SharedBaseFirst())));
    }
}
