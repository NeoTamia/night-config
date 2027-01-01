package re.neotamia.nightconfig.serde.jackson;

import re.neotamia.nightconfig.core.serde.NamingStrategy;
import re.neotamia.nightconfig.core.serde.SerdeContext;
import re.neotamia.nightconfig.serde.testkit.AbstractMetadataEquivalenceTest;
import tools.jackson.databind.json.JsonMapper;

/**
 * The metadata equivalence suite with Jackson (SC-005): the comments, the default values and the
 * assertions of the fork, applied by the metadata layer, with the naming strategy of the fork
 * bridged to Jackson.
 */
class JacksonMetadataTest extends AbstractMetadataEquivalenceTest {

    @Override
    protected SerdeContext engineContext(NamingStrategy strategy) {
        return JacksonSerdeEngine.builder(JsonMapper.builder().build()).namingStrategy(strategy)
                .build().serdeContext();
    }

    @Override
    protected boolean reportsPaths() {
        return true;
    }
}
