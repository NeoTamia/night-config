package re.neotamia.nightconfig.serde.jackson;

import com.fasterxml.jackson.annotation.JsonAnyGetter;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.serde.SerdeException;
import re.neotamia.nightconfig.core.serde.TypeKeys;
import re.neotamia.nightconfig.core.serde.annotations.SerdeAssert;
import re.neotamia.nightconfig.core.serde.annotations.SerdeComment;
import re.neotamia.nightconfig.core.serde.annotations.SerdeConfig;
import re.neotamia.nightconfig.core.serde.annotations.SerdeDefault;
import re.neotamia.nightconfig.core.serde.annotations.SerdeKey;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkip;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipDeserializingIf;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipSerializingIf;

import tools.jackson.databind.json.JsonMapper;

import java.lang.reflect.Constructor;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The annotations of the default engine that change a key or the presence of a field are refused
 * on a class converted by Jackson, with the equivalent of Jackson in the message (FR-019, contract
 * engine-modules § 4, Jackson column, SC-003); the constructs whose keys are not fixed are refused
 * on conversion, with the path (FR-024, US4-4).
 */
class JacksonForbiddenAnnotationsTest {

    private final JacksonSerdeEngine engine = JacksonSerdeEngine.of(JsonMapper.builder().build());

    static final class WithSerdeKey {
        @SerdeKey("renamed")
        public int value = 1;
    }

    static final class WithSerdeConfigKey {
        @SerdeConfig(key = "renamed")
        public int value = 1;
    }

    static final class WithSerdeSkip {
        @SerdeSkip
        public int value = 1;
    }

    static final class WithSerdeConfigSkip {
        @SerdeConfig(skip = @SerdeSkip)
        public int value = 1;
    }

    static final class WithSkipSerializing {
        @SerdeSkipSerializingIf
        public int value = 1;
    }

    static final class WithSerdeConfigSkipSerializing {
        @SerdeConfig(skipSerializingIf = @SerdeSkipSerializingIf)
        public int value = 1;
    }

    static final class WithSkipDeserializing {
        @SerdeSkipDeserializingIf
        public int value = 1;
    }

    static final class WithSerdeConfigSkipDeserializing {
        @SerdeConfig(skipDeserializingIf = @SerdeSkipDeserializingIf)
        public int value = 1;
    }

    static final class WithSkipIfNull {
        @SerdeSkip(SerdeSkip.SkipIf.IS_NULL)
        public String value = "x";
    }

    static final class WithSkipSerializingIfEmpty {
        @SerdeSkipSerializingIf(SerdeSkipSerializingIf.SkipSerIf.IS_EMPTY)
        public String value = "x";
    }

    static final class WithSkipDeserializingIfMissing {
        @SerdeSkipDeserializingIf(SerdeSkipDeserializingIf.SkipDeIf.IS_MISSING)
        public String value = "x";
    }

    static final class WithSkipIfCustom {
        @SerdeSkip(value = SerdeSkip.SkipIf.CUSTOM, customCheck = "skips")
        public String value = "x";

        private boolean skips(String value) {
            return false;
        }
    }

    /** A section that holds a refused class, to prove the path of a nested field. */
    static final class Holder {
        public Object inner;

        Holder(Object inner) {
            this.inner = inner;
        }

        Holder() {
        }
    }

    static final class WithMetadataOnly {
        @SerdeConfig(comments = @SerdeComment("A comment"))
        public int commented = 1;

        @SerdeConfig(defaults = @SerdeDefault(provider = "defaultValue",
                whenValue = SerdeDefault.WhenValue.IS_MISSING))
        public int defaulted = 2;

        @SerdeConfig(asserts = @SerdeAssert(SerdeAssert.AssertThat.NOT_NULL))
        public String asserted = "x";

        private int defaultValue() {
            return 3;
        }
    }

    static Stream<Arguments> refused() {
        return Stream.of(
                Arguments.of(WithSerdeKey.class, "@SerdeKey", "@JsonProperty(\"renamed\")"),
                Arguments.of(WithSerdeConfigKey.class, "@SerdeConfig",
                        "@JsonProperty(\"renamed\")"),
                Arguments.of(WithSerdeSkip.class, "@SerdeSkip", "@JsonIgnore"),
                Arguments.of(WithSerdeConfigSkip.class, "@SerdeConfig", "@JsonIgnore"),
                Arguments.of(WithSkipSerializing.class, "@SerdeSkipSerializingIf",
                        "@JsonProperty(access = WRITE_ONLY)"),
                Arguments.of(WithSerdeConfigSkipSerializing.class, "@SerdeConfig",
                        "@JsonProperty(access = WRITE_ONLY)"),
                Arguments.of(WithSkipDeserializing.class, "@SerdeSkipDeserializingIf",
                        "@JsonProperty(access = READ_ONLY)"),
                Arguments.of(WithSerdeConfigSkipDeserializing.class, "@SerdeConfig",
                        "@JsonProperty(access = READ_ONLY)"),
                Arguments.of(WithSkipIfNull.class, "@SerdeSkip", "@JsonInclude"),
                Arguments.of(WithSkipSerializingIfEmpty.class, "@SerdeSkipSerializingIf",
                        "@JsonInclude"),
                Arguments.of(WithSkipDeserializingIfMissing.class, "@SerdeSkipDeserializingIf",
                        "no equivalent"),
                Arguments.of(WithSkipIfCustom.class, "@SerdeSkip", "no equivalent"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("refused")
    void describeRefusesTheAnnotation(Class<?> type, String annotation, String equivalent) {
        SerdeException error = assertThrows(SerdeException.class, () -> engine.describe(type));

        assertRefusal(error, type, annotation, equivalent);
        assertEquals(List.of("value"), error.getConfigPath());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("refused")
    void serializeFieldsRefusesTheAnnotation(Class<?> type, String annotation,
                                             String equivalent) throws Exception {
        Object instance = newInstance(type);

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine.serializeFields(instance, Config.inMemory()));

        assertRefusal(error, type, annotation, equivalent);
        assertEquals(List.of("value"), error.getConfigPath());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("refused")
    void theFieldOfANestedSectionIsNamedByItsPath(Class<?> type, String annotation,
                                                  String equivalent) throws Exception {
        Holder holder = new Holder(newInstance(type));

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine.serializeFields(holder, Config.inMemory()));

        assertRefusal(error, type, annotation, equivalent);
        assertEquals(List.of("inner", "value"), error.getConfigPath());
    }

    @Test
    void aSerdeConfigWithOnlyMetadataIsAccepted() {
        TypeKeys keys = engine.describe(WithMetadataOnly.class);
        CommentedConfig written = engine.serializeFields(new WithMetadataOnly(),
                CommentedConfig::inMemory);

        assertInstanceOf(TypeKeys.Section.class, keys);
        assertEquals("A comment", written.getComment(List.of("commented")));
        assertEquals(2, (int) written.get(List.of("defaulted")));
    }

    static final class Inner {
        public int x = 1;
    }

    static final class Unwrapped {
        @JsonUnwrapped
        public Inner inner = new Inner();
    }

    static final class AnyGetter {
        private final Map<String, Object> extra = new LinkedHashMap<>(Map.of("k", 1));

        @JsonAnyGetter
        public Map<String, Object> extra() {
            return extra;
        }
    }

    static final class AnySetter {
        public int known = 1;

        @JsonAnySetter
        public void put(String key, Object value) {
        }
    }

    @Test
    void anUnwrappedPropertyIsRefusedOnConversionWithThePath() {
        SerdeException top = assertThrows(SerdeException.class,
                () -> engine.serializeFields(new Unwrapped(), Config.inMemory()));
        SerdeException nested = assertThrows(SerdeException.class,
                () -> engine.serializeFields(new Holder(new Unwrapped()), Config.inMemory()));

        assertEquals(List.of("inner"), top.getConfigPath());
        assertEquals(List.of("inner", "inner"), nested.getConfigPath());
        assertTrue(top.getMessage().contains("@JsonUnwrapped"), top.getMessage());
    }

    @Test
    void anAnyGetterIsRefusedOnConversionWithThePath() {
        SerdeException error = assertThrows(SerdeException.class,
                () -> engine.serializeFields(new Holder(new AnyGetter()), Config.inMemory()));

        assertEquals(List.of("inner"), error.getConfigPath());
        assertTrue(error.getMessage().contains("any-getter"), error.getMessage());
    }

    @Test
    void anAnySetterIsRefusedOnConversion() {
        Config source = Config.inMemory();
        source.set(List.of("known"), 2);

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine.deserialize(source, AnySetter.class));

        assertEquals(List.of(), error.getConfigPath());
        assertTrue(error.getMessage().contains("any-setter"), error.getMessage());
    }

    private static void assertRefusal(SerdeException error, Class<?> type, String annotation,
                                      String equivalent) {
        String message = error.getMessage();
        assertTrue(message.contains(type.getName()), message);
        assertTrue(message.contains("value"), message);
        assertTrue(message.contains(annotation), message);
        assertTrue(message.contains(equivalent), message);
    }

    private static Object newInstance(Class<?> type) throws Exception {
        Constructor<?> constructor = type.getDeclaredConstructor();
        constructor.setAccessible(true);
        return constructor.newInstance();
    }
}
