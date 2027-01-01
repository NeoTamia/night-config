package re.neotamia.nightconfig.serde.gson;

import com.google.gson.Gson;
import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.serde.SerdeException;
import re.neotamia.nightconfig.core.serde.annotations.SerdeAssert;
import re.neotamia.nightconfig.core.serde.annotations.SerdeComment;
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

    static final class SetHolder {
        public Set<MetadataSection> places = new LinkedHashSet<>();
    }

    @Test
    void theMetadataOfAClassTheProbeCannotDescribeIsNotApplied() {
        CommentedConfig written = engine.serializeFields(new NoDefaultConstructor(""),
                CommentedConfig::inMemory);

        // the assertion is not checked and the comment is not set: the layer sees an opaque value
        assertEquals("", written.get(List.of("value")));
        assertNull(written.getComment(List.of("value")));
        assertThrows(SerdeException.class, () -> engine.describe(NoDefaultConstructor.class));
    }

    @Test
    void theMetadataOfARecordThatRefusesTheDefaultValuesIsNotApplied() {
        CommentedConfig written = engine.serializeFields(new Strict("steve"),
                CommentedConfig::inMemory);

        assertEquals("steve", written.get(List.of("name")));
        assertNull(written.getComment(List.of("name")));
        Strict read = engine.deserialize(written, Strict.class);
        assertEquals(new Strict("steve"), read);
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
