package re.neotamia.nightconfig.serde.jackson;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonAnyGetter;
import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.serde.ConfigKeyDescriber;
import re.neotamia.nightconfig.core.serde.KeyEntry;
import re.neotamia.nightconfig.core.serde.ObjectSerializer;
import re.neotamia.nightconfig.core.serde.SerdeException;
import re.neotamia.nightconfig.core.serde.TypeKeys;
import re.neotamia.nightconfig.serde.testkit.model.Derived;
import re.neotamia.nightconfig.serde.testkit.model.Point;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.module.SimpleModule;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The key access of the Jackson engine (US3 with Jackson, US4-2; contract key-access K1 to K3, K5,
 * K7).
 */
class JacksonKeyAccessTest {

    private final JacksonSerdeEngine engine = JacksonSerdeEngine.of(JsonMapper.builder().build());

    static class Player {
        @JsonProperty("display")
        public String displayName = "Steve";

        public int maxHealth = 20;
    }

    static class Aliased {
        @JsonAlias({"caption", "title"})
        public String label = "l";
    }

    static class Ignored {
        public int first = 1;

        @JsonIgnore
        public int hidden = 2;

        public int last = 3;
    }

    static class Accesses {
        @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
        public String secret = "s";

        @JsonProperty(access = JsonProperty.Access.READ_ONLY)
        public String shown = "v";
    }

    static class Included {
        @JsonInclude(JsonInclude.Include.NON_NULL)
        public String optional = "o";
    }

    record Color(int rgb) {
    }

    enum Level {
        @JsonProperty("low")
        LOW,
        HIGH
    }

    static class Inner {
        public int x = 1;
    }

    static class Unwrapped {
        @JsonUnwrapped
        public Inner inner = new Inner();
    }

    static class AnyGetter {
        private final Map<String, Object> extra = new LinkedHashMap<>();

        @JsonAnyGetter
        public Map<String, Object> extra() {
            return extra;
        }
    }

    static class AnySetter {
        public int known = 1;

        @JsonAnySetter
        public void put(String key, Object value) {
        }
    }

    private static TypeKeys.Section section(TypeKeys keys) {
        return assertInstanceOf(TypeKeys.Section.class, keys);
    }

    private static KeyEntry entry(TypeKeys.Section section, String javaName) {
        return section.entries().stream().filter(e -> e.javaName().equals(javaName)).findFirst()
                .orElseThrow();
    }

    @Test
    void theEngineIsItsOwnDescriber() {
        assertSame(engine, ConfigKeyDescriber.of(engine).orElseThrow());
        assertSame(engine, engine.serdeContext().keyDescriber().orElseThrow());
        assertEquals(Optional.of(engine), ConfigKeyDescriber.of(engine));
    }

    @Test
    void theKeysAreThoseOfJackson() {
        JacksonSerdeEngine snake = JacksonSerdeEngine.of(JsonMapper.builder()
                .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE).build());

        TypeKeys.Section keys = section(snake.describe(Player.class));

        assertEquals(List.of("display", "max_health"),
                keys.entries().stream().map(KeyEntry::key).toList());
        assertEquals(KeyEntry.Kind.PROPERTY, keys.entries().get(0).kind());
        assertEquals("displayName", keys.entries().get(0).javaName());
    }

    @Test
    void anAliasIsAnAlternateKey() {
        assertEquals(List.of("caption", "title"),
                section(engine.describe(Aliased.class)).entries().get(0).alternateKeys());
    }

    @Test
    void anIgnoredFieldIsSkippedInBothDirectionsAtItsPlace() {
        TypeKeys.Section keys = section(engine.describe(Ignored.class));

        assertEquals(List.of("first", "hidden", "last"),
                keys.entries().stream().map(KeyEntry::javaName).toList());
        assertEquals(KeyEntry.Skip.ALWAYS, entry(keys, "hidden").writeSkip());
        assertEquals(KeyEntry.Skip.ALWAYS, entry(keys, "hidden").readSkip());
    }

    @Test
    void theAccessOfAPropertySkipsItInOneDirection() {
        TypeKeys.Section keys = section(engine.describe(Accesses.class));

        assertEquals(KeyEntry.Skip.ALWAYS, entry(keys, "secret").writeSkip());
        assertEquals(KeyEntry.Skip.NEVER, entry(keys, "secret").readSkip());
        assertEquals(KeyEntry.Skip.NEVER, entry(keys, "shown").writeSkip());
        assertEquals(KeyEntry.Skip.ALWAYS, entry(keys, "shown").readSkip());
    }

    @Test
    void anInclusionIsAConditionalSkipOnWrite() {
        KeyEntry optional = section(engine.describe(Included.class)).entries().get(0);

        assertEquals(KeyEntry.Skip.CONDITIONAL, optional.writeSkip());
        assertEquals(KeyEntry.Skip.NEVER, optional.readSkip());
    }

    @Test
    void aTypeOfASerializerOfAModuleIsAnAdapter() {
        SimpleModule colors = new SimpleModule().addSerializer(Color.class,
                new ValueSerializer<Color>() {
                    @Override
                    public void serialize(Color value, JsonGenerator gen,
                                          SerializationContext ctxt) {
                        gen.writeNumber(value.rgb());
                    }
                });
        JacksonSerdeEngine withColors = JacksonSerdeEngine.of(JsonMapper.builder()
                .addModule(colors).build());

        assertEquals(new TypeKeys.Value(Color.class, TypeKeys.Value.Reason.ADAPTER),
                withColors.describe(Color.class));
    }

    @Test
    void anEnumGivesTheWrittenNames() {
        TypeKeys.EnumConstants constants = assertInstanceOf(TypeKeys.EnumConstants.class,
                engine.describe(Level.class));

        assertEquals("low", constants.writtenNames().get(Level.LOW));
        assertEquals("HIGH", constants.writtenNames().get(Level.HIGH));
    }

    @Test
    void aRecordIsDescribedByItsComponents() {
        TypeKeys.Section keys = section(engine.describe(Point.class));

        assertEquals(List.of("x", "y"), keys.entries().stream().map(KeyEntry::key).toList());
        assertEquals(KeyEntry.Kind.RECORD_COMPONENT, keys.entries().get(0).kind());
    }

    @Test
    void theEntriesFollowTheOrderOfTheDefaultEngine() {
        List<String> expected = section(ConfigKeyDescriber.of(ObjectSerializer.standard())
                .orElseThrow().describe(Derived.class)).entries().stream().map(KeyEntry::key)
                .toList();

        assertEquals(expected, section(engine.describe(Derived.class)).entries().stream()
                .map(KeyEntry::key).toList());
    }

    @Test
    void theSingleValuesAreDescribedAsSuch() {
        assertEquals(TypeKeys.Value.Reason.SCALAR,
                assertInstanceOf(TypeKeys.Value.class, engine.describe(String.class)).reason());
        assertEquals(TypeKeys.Value.Reason.COLLECTION,
                assertInstanceOf(TypeKeys.Value.class, engine.describe(List.class)).reason());
        assertEquals(TypeKeys.Value.Reason.MAP,
                assertInstanceOf(TypeKeys.Value.class, engine.describe(Map.class)).reason());
        assertEquals(TypeKeys.Value.Reason.SCALAR,
                assertInstanceOf(TypeKeys.Value.class, engine.describe(Object.class)).reason());
    }

    @Test
    void theConstructsWithoutFixedKeysAreRefused() {
        for (Class<?> type : List.of(Unwrapped.class, AnyGetter.class, AnySetter.class)) {
            SerdeException error = assertThrows(SerdeException.class,
                    () -> engine.describe(type), type.getName());
            assertTrue(error.getMessage().contains(type.getName()), error.getMessage());
        }
    }

    @Test
    void aDescriptionIsComputedOnce() {
        assertSame(engine.describe(Player.class), engine.describe(Player.class));
    }
}
