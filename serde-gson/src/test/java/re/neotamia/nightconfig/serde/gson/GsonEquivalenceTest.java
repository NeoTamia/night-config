package re.neotamia.nightconfig.serde.gson;

import com.google.gson.Gson;
import re.neotamia.nightconfig.core.serde.ConfigDeserializer;
import re.neotamia.nightconfig.core.serde.ConfigSerializer;
import re.neotamia.nightconfig.serde.testkit.AbstractEngineEquivalenceTest;

/**
 * The equivalence suite run with Gson: the default instance of Gson, without any adapter of the
 * user. It runs at both bounds of the supported range (2.10.1 in {@code test}, 2.15.0 in
 * {@code gsonUpperBound}).
 */
class GsonEquivalenceTest extends AbstractEngineEquivalenceTest {

    private final GsonSerdeEngine engine = GsonSerdeEngine.of(new Gson());

    @Override
    protected ConfigSerializer engineSerializer() {
        return engine;
    }

    @Override
    protected ConfigDeserializer engineDeserializer() {
        return engine;
    }
}
