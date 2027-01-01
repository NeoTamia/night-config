package re.neotamia.nightconfig.serde.testkit;

import re.neotamia.nightconfig.core.serde.ConfigDeserializer;
import re.neotamia.nightconfig.core.serde.ConfigSerializer;
import re.neotamia.nightconfig.core.serde.ObjectDeserializer;
import re.neotamia.nightconfig.core.serde.ObjectSerializer;
import re.neotamia.nightconfig.core.serde.annotations.SerdeKey;
import re.neotamia.nightconfig.core.serde.annotations.SerdeMin;

/**
 * The constraint equivalence suite with the default engine as the engine under test: it checks the mechanics of the suite.
 */
class DefaultEngineConstraintEquivalenceTest extends AbstractConstraintEquivalenceTest {

    /** A constrained field renamed by {@code @SerdeKey}. */
    public static class RenamedModel {
        @SerdeKey("server-port")
        @SerdeMin(1)
        public int port = 0;
    }

    @Override
    protected ConfigSerializer engineSerializer() {
        return ObjectSerializer.standard();
    }

    @Override
    protected ConfigDeserializer engineDeserializer() {
        return ObjectDeserializer.standard();
    }

    @Override
    protected Renamed renamedField() {
        return new Renamed(new RenamedModel(), "server-port");
    }
}
