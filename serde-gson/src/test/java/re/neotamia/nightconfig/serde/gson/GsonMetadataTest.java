package re.neotamia.nightconfig.serde.gson;

import com.google.gson.Gson;
import re.neotamia.nightconfig.core.serde.NamingStrategy;
import re.neotamia.nightconfig.core.serde.SerdeContext;
import re.neotamia.nightconfig.serde.testkit.AbstractMetadataEquivalenceTest;

/**
 * The metadata equivalence suite with Gson (SC-005): the comments, the default values and the
 * assertions of the fork, applied by the metadata layer, with the naming strategy of the fork
 * bridged to Gson.
 */
class GsonMetadataTest extends AbstractMetadataEquivalenceTest {

    @Override
    protected SerdeContext engineContext(NamingStrategy strategy) {
        return GsonSerdeEngine.builder(new Gson()).namingStrategy(strategy).build().serdeContext();
    }

    @Override
    protected boolean reportsPaths() {
        return true;
    }
}
