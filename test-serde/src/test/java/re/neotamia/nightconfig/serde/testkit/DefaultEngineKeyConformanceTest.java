package re.neotamia.nightconfig.serde.testkit;

import re.neotamia.nightconfig.core.serde.ConfigDeserializer;
import re.neotamia.nightconfig.core.serde.ConfigKeyDescriber;
import re.neotamia.nightconfig.core.serde.ConfigSerializer;
import re.neotamia.nightconfig.core.serde.ObjectDeserializer;
import re.neotamia.nightconfig.core.serde.ObjectSerializer;

/**
 * The key access of the default engine, confronted with its own conversion: it has to pass from the
 * start, and a failure reveals a defect of the describer or of the suite.
 */
public class DefaultEngineKeyConformanceTest extends AbstractKeyConformanceTest {

    private final ObjectSerializer serializer = ObjectSerializer.standard();
    private final ObjectDeserializer deserializer = ObjectDeserializer.standard();

    @Override
    protected ConfigSerializer engineSerializer() {
        return serializer;
    }

    @Override
    protected ConfigDeserializer engineDeserializer() {
        return deserializer;
    }

    @Override
    protected ConfigKeyDescriber describer() {
        return ConfigKeyDescriber.of(serializer)
                .orElseThrow(() -> new IllegalStateException("no describer"));
    }
}
