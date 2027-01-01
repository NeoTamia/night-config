package re.neotamia.nightconfig.serde.gson;

import com.google.gson.Gson;
import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.serde.SerdeException;
import re.neotamia.nightconfig.core.serde.annotations.SerdeAssert;
import re.neotamia.nightconfig.core.serde.annotations.SerdeComment;
import re.neotamia.nightconfig.core.serde.annotations.SerdeKey;
import re.neotamia.nightconfig.serde.testkit.model.MetadataSection;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The known limits of the metadata layer with Gson (contract metadata-layer M6 and M9, G7).
 */
class GsonMetadataLimitsTest {

    private final GsonSerdeEngine engine = GsonSerdeEngine.of(new Gson());

    /** A class the probe cannot instantiate, and that carries no annotation of the fork. */
    static final class Plain {
        public String value;

        Plain(String value) {
            this.value = value;
        }
    }

    /** A class the probe cannot instantiate: Gson writes it, the describer refuses it. */
    static final class NoDefaultConstructor {
        @SerdeComment("The value")
        @SerdeAssert(SerdeAssert.AssertThat.NOT_EMPTY)
        public String value;

        NoDefaultConstructor(String value) {
            this.value = value;
        }
    }

    /** A record whose canonical constructor refuses the default values of the probe. */
    record Strict(@SerdeComment("The name") String name) {
        Strict {
            Objects.requireNonNull(name, "name");
        }
    }

    /** A section that renames its field with an annotation Gson does not apply. */
    static final class Forbidden {
        @SerdeKey("custom")
        public String a = "a";
    }

    /** A section with an assertion, and nothing Gson refuses. */
    static final class Asserted {
        @SerdeAssert(SerdeAssert.AssertThat.NOT_NULL)
        public String v = "v";
    }

    /** A record the probe cannot describe, which holds a section Gson refuses. */
    record StrictWithForbidden(String name, Forbidden f) {
        StrictWithForbidden {
            Objects.requireNonNull(name, "name");
        }
    }

    /** A record the probe cannot describe, which holds a section with an assertion. */
    record StrictWithAsserted(String name, List<Asserted> items) {
        StrictWithAsserted {
            Objects.requireNonNull(name, "name");
        }
    }

    static final class SetHolder {
        public Set<MetadataSection> places = new LinkedHashSet<>();
    }

    @Test
    void aClassTheProbeCannotDescribeIsConvertedWhenItHasNoMetadata() {
        Config written = engine.serializeFields(new Plain("x"), Config::inMemory);

        assertEquals("x", written.get(List.of("value")));
        assertThrows(SerdeException.class, () -> engine.describe(Plain.class));
    }

    @Test
    void theMetadataOfAClassTheProbeCannotDescribeIsRefusedLoudly() {
        SerdeException error = assertThrows(SerdeException.class,
                () -> engine.serializeFields(new NoDefaultConstructor(""),
                        CommentedConfig::inMemory));

        assertEquals(List.of("value"), error.getConfigPath());
        assertTrue(error.getMessage().contains(NoDefaultConstructor.class.getName()),
                error.getMessage());
        assertTrue(error.getMessage().contains("metadata"), error.getMessage());
    }

    @Test
    void theMetadataOfARecordThatRefusesTheDefaultValuesIsRefusedLoudly() {
        SerdeException onWrite = assertThrows(SerdeException.class,
                () -> engine.serializeFields(new Strict("steve"), CommentedConfig::inMemory));
        Config source = Config.inMemory();
        source.set(List.of("name"), "steve");
        SerdeException onRead = assertThrows(SerdeException.class,
                () -> engine.deserialize(source, Strict.class));

        assertEquals(List.of("name"), onWrite.getConfigPath());
        assertEquals(List.of("name"), onRead.getConfigPath());
    }

    @Test
    void anAnnotationGsonDoesNotApplyIsRefusedBelowAClassTheProbeCannotDescribe() {
        StrictWithForbidden value = new StrictWithForbidden("n", new Forbidden());
        Config source = Config.inMemory();
        source.set(List.of("name"), "n");
        Config f = source.createSubConfig();
        f.set(List.of("a"), "a");
        source.set(List.of("f"), f);

        SerdeException onWrite = assertThrows(SerdeException.class,
                () -> engine.serializeFields(value, Config.inMemory()));
        SerdeException onRead = assertThrows(SerdeException.class,
                () -> engine.deserialize(source, StrictWithForbidden.class));

        for (SerdeException error : List.of(onWrite, onRead)) {
            assertEquals(List.of("f", "a"), error.getConfigPath());
            assertTrue(error.getMessage().contains("@SerializedName"), error.getMessage());
        }
    }

    @Test
    void theMetadataOfASectionBelowAClassTheProbeCannotDescribeIsRefusedLoudly() {
        StrictWithAsserted value = new StrictWithAsserted("n", List.of(new Asserted()));

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine.serializeFields(value, Config.inMemory()));

        assertEquals(List.of("items", "v"), error.getConfigPath());
        assertTrue(error.getMessage().contains(Asserted.class.getName()), error.getMessage());
    }

    @Test
    void aSetOfSectionsWithMetadataIsRefusedOnReadWithThePath() {
        Config source = Config.inMemory();
        Config place = source.createSubConfig();
        place.set(List.of("label"), "spawn");
        place.set(List.of("height"), 3);
        source.set(List.of("places"), new ArrayList<>(List.of(place)));

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine.deserialize(source, SetHolder.class));

        assertEquals(List.of("places"), error.getConfigPath());
        assertTrue(error.getMessage().contains("neither a list nor an array"), error.getMessage());
    }

    @Test
    void theCommentsOfAListOfSectionsAtTheRootAreNotPlaced() {
        Object written = engine.serialize(List.of(new MetadataSection("spawn")),
                CommentedConfig::inMemory);

        assertTrue(written instanceof List<?>, String.valueOf(written));
        CommentedConfig first = (CommentedConfig) ((List<?>) written).get(0);
        assertEquals("spawn", first.get(List.of("label")));
        assertNull(first.getComment(List.of("label")));
    }
}
