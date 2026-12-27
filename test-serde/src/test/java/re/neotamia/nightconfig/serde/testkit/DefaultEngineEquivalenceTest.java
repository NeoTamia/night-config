package re.neotamia.nightconfig.serde.testkit;

import re.neotamia.nightconfig.core.serde.ConfigDeserializer;
import re.neotamia.nightconfig.core.serde.ConfigSerializer;
import re.neotamia.nightconfig.core.serde.ObjectDeserializer;
import re.neotamia.nightconfig.core.serde.ObjectSerializer;

/**
 * The equivalence suite run with the default engine: it checks the mechanics of the suite, which
 * must pass from the start. A failure here reveals a defect of the suite, not of an engine.
 */
class DefaultEngineEquivalenceTest extends AbstractEngineEquivalenceTest {

    @Override
    protected ConfigSerializer engineSerializer() {
        return ObjectSerializer.standard();
    }

    @Override
    protected ConfigDeserializer engineDeserializer() {
        return ObjectDeserializer.standard();
    }
}
