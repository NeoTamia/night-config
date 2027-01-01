package re.neotamia.nightconfig.serde.jackson;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import re.neotamia.nightconfig.core.serde.ConfigDeserializer;
import re.neotamia.nightconfig.core.serde.ConfigKeyDescriber;
import re.neotamia.nightconfig.core.serde.ConfigSerializer;
import re.neotamia.nightconfig.serde.testkit.AbstractKeyConformanceTest;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

/**
 * The key access of the Jackson engine, confronted with what Jackson writes and reads (contract
 * key-access K3): the models of the equivalence suite, plus the renames, the aliases, the
 * exclusions and the inclusions that only Jackson expresses.
 */
class JacksonKeyConformanceTest extends AbstractKeyConformanceTest {

    /** A rename with two aliases, an ignored field, and a plain key. */
    static class Renamed {
        @JsonProperty("label")
        @JsonAlias({"caption", "title"})
        public String name = "n";

        @JsonIgnore
        public String cache = "c";

        public int count = 2;
    }

    /** A property written only, a property read only, and a conditional one. */
    static class Accesses {
        @JsonProperty(access = JsonProperty.Access.READ_ONLY)
        public String shown = "s";

        @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
        public String secret = "p";

        @JsonInclude(JsonInclude.Include.NON_NULL)
        public String optional = "o";
    }

    /** An enum whose first constant is renamed. */
    enum Level {
        @JsonProperty("low")
        LOW,
        HIGH
    }

    static class Levelled {
        public Level level = Level.LOW;
        public List<Level> levels = List.of(Level.HIGH);
    }

    private final JacksonSerdeEngine engine = JacksonSerdeEngine.of(JsonMapper.builder().build());

    @Override
    protected ConfigSerializer engineSerializer() {
        return engine;
    }

    @Override
    protected ConfigDeserializer engineDeserializer() {
        return engine;
    }

    @Override
    protected ConfigKeyDescriber describer() {
        return engine;
    }

    @Override
    protected List<Object> extraSamples() {
        return List.of(new Renamed(), new Accesses(), new Levelled());
    }
}
