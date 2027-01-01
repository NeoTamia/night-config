package re.neotamia.nightconfig.serde.jackson;

import re.neotamia.nightconfig.core.serde.ConfigDeserializer;
import re.neotamia.nightconfig.core.serde.ConfigSerializer;
import re.neotamia.nightconfig.serde.testkit.AbstractEngineEquivalenceTest;
import tools.jackson.databind.json.JsonMapper;

/**
 * The equivalence suite run with Jackson (US4-1): a default mapper, without any module of the user.
 */
class JacksonEquivalenceTest extends AbstractEngineEquivalenceTest {

    private final JacksonSerdeEngine engine = JacksonSerdeEngine.of(JsonMapper.builder().build());

    @Override
    protected ConfigSerializer engineSerializer() {
        return engine;
    }

    @Override
    protected ConfigDeserializer engineDeserializer() {
        return engine;
    }
}
