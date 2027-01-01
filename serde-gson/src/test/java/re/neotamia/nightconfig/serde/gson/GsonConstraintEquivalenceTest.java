package re.neotamia.nightconfig.serde.gson;

import com.google.gson.Gson;
import com.google.gson.annotations.SerializedName;
import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.serde.ConfigDeserializer;
import re.neotamia.nightconfig.core.serde.ConfigSerializer;
import re.neotamia.nightconfig.core.serde.SerdeConstraintException;
import re.neotamia.nightconfig.core.serde.annotations.SerdeLength;
import re.neotamia.nightconfig.core.serde.annotations.SerdeMin;
import re.neotamia.nightconfig.serde.testkit.AbstractConstraintEquivalenceTest;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The constraint equivalence suite with Gson (spec 004, US4, M10 to M13), and the alternate names of Gson on read.
 */
class GsonConstraintEquivalenceTest extends AbstractConstraintEquivalenceTest {

    private final GsonSerdeEngine engine = GsonSerdeEngine.of(new Gson());

    public static class RenamedModel {
        @SerializedName("server-port")
        @SerdeMin(1)
        public int port = 0;
    }

    @Override
    protected ConfigSerializer engineSerializer() {
        return engine;
    }

    @Override
    protected ConfigDeserializer engineDeserializer() {
        return engine;
    }

    @Override
    protected Renamed renamedField() {
        return new Renamed(new RenamedModel(), "server-port");
    }

    public static class Child {
        @SerdeMin(1)
        public int port = 1;
    }

    public static class Parent {
        @SerializedName(value = "section", alternate = {"old-section"})
        public Child child = new Child();
    }

    @Test
    void aSectionReadUnderAnAlternateNameIsCheckedAtItsWrittenKey() {
        Config config = Config.inMemory();
        Config child = Config.inMemory();
        child.set("port", 0);
        config.set("old-section", child);
        SerdeConstraintException error = assertThrows(SerdeConstraintException.class, () -> engine.deserialize(config, Parent.class));
        assertEquals(List.of("section", "port"), error.getViolations().get(0).path());
    }

    public static class Titled {
        @SerdeLength(min = 1)
        public String s = "";
    }

    @Test
    void aWrittenViolationIsReportedOverAKeyAlreadyInTheDestinationAndAValidWriteKeepsTheOthers() {
        Config destination = Config.inMemory();
        destination.set("s", "old");
        destination.set("kept", 1);
        assertThrows(SerdeConstraintException.class, () -> engine.serializeFields(new Titled(), destination));
        assertEquals(Map.of("s", "old", "kept", 1), destination.valueMap());
        Titled valid = new Titled();
        valid.s = "new";
        engine.serializeFields(valid, destination);
        assertEquals(Map.of("s", "new", "kept", 1), destination.valueMap());
    }
}
