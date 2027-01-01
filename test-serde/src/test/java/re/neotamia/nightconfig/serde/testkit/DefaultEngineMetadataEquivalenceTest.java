package re.neotamia.nightconfig.serde.testkit;

import re.neotamia.nightconfig.core.serde.NamingStrategy;
import re.neotamia.nightconfig.core.serde.SerdeContext;

/**
 * The metadata equivalence suite run with the default engine: it checks the mechanics of the
 * suite, which must pass from the start. The default engine gives no path (P1).
 */
class DefaultEngineMetadataEquivalenceTest extends AbstractMetadataEquivalenceTest {

    @Override
    protected SerdeContext engineContext(NamingStrategy strategy) {
        return SerdeContext.builder().withNamingStrategy(strategy).build();
    }

    @Override
    protected boolean reportsPaths() {
        return false;
    }
}
