package re.neotamia.nightconfig.serde.gson;

import com.google.gson.ExclusionStrategy;
import com.google.gson.FieldAttributes;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.TypeAdapter;
import com.google.gson.annotations.Expose;
import com.google.gson.annotations.JsonAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.serde.SerdeAssertException;
import re.neotamia.nightconfig.core.serde.SerdeException;
import re.neotamia.nightconfig.core.serde.annotations.SerdeAssert;
import re.neotamia.nightconfig.core.serde.annotations.SerdeComment;
import re.neotamia.nightconfig.core.serde.annotations.SerdeKey;
import re.neotamia.nightconfig.serde.testkit.model.MetadataSection;

import java.io.IOException;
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
    void theMetadataOfASectionBelowAClassTheProbeCannotDescribeIsApplied() {
        Asserted invalid = new Asserted();
        invalid.v = null;
        StrictWithAsserted value = new StrictWithAsserted("n", List.of(new Asserted(), invalid));

        SerdeAssertException error = assertThrows(SerdeAssertException.class,
                () -> engine.serializeFields(value, Config.inMemory()));

        assertEquals(List.of("items", 1, "v"), error.getConfigPath());
        Config written = engine.serializeFields(new StrictWithAsserted("n",
                List.of(new Asserted())), Config::inMemory);
        assertEquals("v", ((Config) written.<List<?>>get(List.of("items")).get(0))
                .get(List.of("v")));
    }

    // ====== the fields Gson binds below a class the probe cannot describe ======

    /** A section with a comment, which a parent holds in the ways Gson does not write. */
    static final class Commented {
        @SerdeComment("c")
        public String v = "v";
    }

    /** Writes a commented section as a single string. */
    static final class CommentedAdapter extends TypeAdapter<Commented> {
        @Override
        public void write(JsonWriter out, Commented value) throws IOException {
            out.value(value.v);
        }

        @Override
        public Commented read(JsonReader in) throws IOException {
            Commented commented = new Commented();
            commented.v = in.nextString();
            return commented;
        }
    }

    static final class TransientParent {
        public String name;
        public transient Commented helper = new Commented();
        @SerdeComment("not written")
        public transient String note = "n";
        @SerdeComment("a static")
        public static String shared = "s";

        TransientParent(String name) {
            this.name = name;
        }
    }

    static final class ExposedParent {
        @Expose
        public String name;
        public Commented hidden = new Commented();

        ExposedParent(String name) {
            this.name = name;
        }
    }

    static final class AdaptedParent {
        public String name;
        @JsonAdapter(CommentedAdapter.class)
        public Commented adapted = new Commented();

        AdaptedParent(String name) {
            this.name = name;
        }
    }

    static final class AdaptedCommentParent {
        public String name;
        @SerdeComment("adapted")
        @JsonAdapter(CommentedAdapter.class)
        public Commented adapted = new Commented();

        AdaptedCommentParent(String name) {
            this.name = name;
        }
    }

    static final class PlainParent {
        public String name;
        public Commented commented = new Commented();

        PlainParent(String name) {
            this.name = name;
        }
    }

    static class Base {
        public String base = "b";
    }

    static final class ForbiddenSub extends Base {
        @SerdeKey("custom")
        public String sub = "s";
    }

    static final class HoldingValues {
        public String name;
        public Object any = new Forbidden();
        public Base base = new ForbiddenSub();
        public List<Object> list = new ArrayList<>();

        HoldingValues(String name) {
            this.name = name;
        }
    }

    private static ExclusionStrategy skipping(Class<?> type, String field) {
        return new ExclusionStrategy() {
            @Override
            public boolean shouldSkipField(FieldAttributes attributes) {
                return attributes.getName().equals(field);
            }

            @Override
            public boolean shouldSkipClass(Class<?> clazz) {
                return clazz == type;
            }
        };
    }

    @Test
    void aTransientOrStaticFieldGsonDoesNotBindIsNotRefused() {
        CommentedConfig written = engine.serializeFields(new TransientParent("n"),
                CommentedConfig::inMemory);

        assertEquals(List.of("name"), List.copyOf(written.valueMap().keySet()));
    }

    @Test
    void aFieldTheExposeAnnotationExcludesIsNotRefused() {
        GsonSerdeEngine exposed = GsonSerdeEngine.of(new GsonBuilder()
                .excludeFieldsWithoutExposeAnnotation().create());

        Config written = exposed.serializeFields(new ExposedParent("n"), Config::inMemory);

        assertEquals(List.of("name"), List.copyOf(written.valueMap().keySet()));
    }

    @Test
    void aFieldOrAClassAnExclusionStrategySkipsIsNotRefused() {
        for (ExclusionStrategy strategy : List.of(skipping(Void.class, "commented"),
                skipping(Commented.class, "none"))) {
            GsonSerdeEngine excluding = GsonSerdeEngine.of(new GsonBuilder()
                    .setExclusionStrategies(strategy).create());

            Config written = excluding.serializeFields(new PlainParent("n"), Config::inMemory);

            assertEquals(List.of("name"), List.copyOf(written.valueMap().keySet()));
        }
    }

    @Test
    void aFieldWithItsOwnAdapterIsNotRefused() {
        Config written = engine.serializeFields(new AdaptedParent("n"), Config::inMemory);

        assertEquals("v", written.get(List.of("adapted")));
    }

    @Test
    void aMetadataAnnotationOnAFieldWithItsOwnAdapterIsRefused() {
        SerdeException error = assertThrows(SerdeException.class,
                () -> engine.serializeFields(new AdaptedCommentParent("n"),
                        CommentedConfig::inMemory));

        assertEquals(List.of("adapted"), error.getConfigPath());
        assertTrue(error.getMessage().contains("metadata"), error.getMessage());
    }

    @Test
    void aTypeWithARegisteredAdapterIsNotRefused() {
        GsonSerdeEngine adapted = GsonSerdeEngine.of(new GsonBuilder()
                .registerTypeAdapter(Commented.class, new CommentedAdapter()).create());

        Config written = adapted.serializeFields(new PlainParent("n"), Config::inMemory);

        assertEquals("v", written.get(List.of("commented")));
    }

    @Test
    void theMetadataOfABoundSectionBelowAClassTheProbeCannotDescribeIsApplied() {
        CommentedConfig written = engine.serializeFields(new PlainParent("n"),
                CommentedConfig::inMemory);

        assertEquals("c", ((CommentedConfig) written.get(List.of("commented")))
                .getComment(List.of("v")));
    }

    @Test
    void theRuntimeClassOfAValueIsCheckedBelowAClassTheProbeCannotDescribe() {
        HoldingValues any = new HoldingValues("n");
        any.base = new Base();
        HoldingValues base = new HoldingValues("n");
        base.any = "plain";
        HoldingValues list = new HoldingValues("n");
        list.any = "plain";
        list.base = new Base();
        Asserted invalid = new Asserted();
        invalid.v = null;
        list.list.add("first");
        list.list.add(invalid);

        SerdeException onAny = assertThrows(SerdeException.class,
                () -> engine.serializeFields(any, Config.inMemory()));
        SerdeException onBase = assertThrows(SerdeException.class,
                () -> engine.serializeFields(base, Config.inMemory()));
        SerdeAssertException onList = assertThrows(SerdeAssertException.class,
                () -> engine.serializeFields(list, Config.inMemory()));

        assertEquals(List.of("any", "a"), onAny.getConfigPath());
        assertEquals(List.of("base", "sub"), onBase.getConfigPath());
        assertTrue(onBase.getMessage().contains("@SerializedName"), onBase.getMessage());
        assertEquals(List.of("list", 1, "v"), onList.getConfigPath());
    }

    @Test
    void theRefusalNamesTheCauseOfTheDescriber() {
        SerdeException error = assertThrows(SerdeException.class,
                () -> engine.serializeFields(new NoDefaultConstructor(""),
                        CommentedConfig::inMemory));

        assertTrue(error.getMessage().contains("no usable no-argument constructor")
                || error.getMessage().contains("fresh instance"), error.getMessage());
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
