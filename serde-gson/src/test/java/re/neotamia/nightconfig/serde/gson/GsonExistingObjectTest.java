package re.neotamia.nightconfig.serde.gson;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.TypeAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.serde.SerdeException;
import re.neotamia.nightconfig.json.JsonFormat;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Reading into an existing object (contract engine-modules G4, FR-018): Gson has no merge, the
 * module has to provide one. Only the fields whose key is present are replaced, the others keep
 * their value.
 */
class GsonExistingObjectTest {

    static class Partial {
        int a = 1;
        int b = 2;
    }

    static class Node {
        int value = 0;
        Node child = null;
    }

    /** A type Gson writes as a single value: there is no field to fill. */
    record Opaque(int x) {
    }

    private static GsonSerdeEngine engine() {
        return GsonSerdeEngine.of(new Gson());
    }

    @Test
    void onlyThePresentKeysAreReplaced() {
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("a", 10);
        Partial destination = new Partial();

        engine().deserializeFields(source, destination);

        assertEquals(10, destination.a);
        assertEquals(2, destination.b);
    }

    @Test
    void aNestedSectionIsANewObject() {
        Config source = JsonFormat.fancyInstance().createConfig();
        Config child = source.createSubConfig();
        child.set("value", 42);
        source.set("child", child);
        source.set("value", 7);
        Node destination = new Node();

        engine().deserializeFields(source, destination);

        assertEquals(7, destination.value);
        assertEquals(42, destination.child.value);
        assertNotSame(destination, destination.child);
    }

    @Test
    void theDestinationItselfIsNeverReplaced() {
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("value", 7);
        Node destination = new Node();
        Node child = new Node();
        destination.child = child;

        engine().deserializeFields(source, destination);

        assertEquals(7, destination.value);
        assertEquals(0, child.value);
        assertNotSame(child, destination);
    }

    @Test
    void aDestinationHandledByAnAdapterIsAnError() {
        Gson gson = new GsonBuilder()
                .registerTypeAdapter(Opaque.class, new TypeAdapter<Opaque>() {
                    @Override
                    public void write(JsonWriter out, Opaque value) throws IOException {
                        out.value(value.x());
                    }

                    @Override
                    public Opaque read(JsonReader in) throws IOException {
                        return new Opaque(in.nextInt());
                    }
                })
                .create();
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("x", 3);

        assertThrows(SerdeException.class,
                () -> GsonSerdeEngine.of(gson).deserializeFields(source, new Opaque(1)));
    }

    @Test
    void anEmptyConfigurationChangesNothing() {
        Config source = JsonFormat.fancyInstance().createConfig();
        Partial destination = new Partial();
        destination.a = 5;
        destination.b = 6;

        engine().deserializeFields(source, destination);

        assertEquals(5, destination.a);
        assertEquals(6, destination.b);
    }
}
