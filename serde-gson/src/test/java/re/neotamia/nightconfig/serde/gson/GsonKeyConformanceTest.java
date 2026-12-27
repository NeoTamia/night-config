package re.neotamia.nightconfig.serde.gson;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.TypeAdapter;
import com.google.gson.annotations.Expose;
import com.google.gson.annotations.JsonAdapter;
import com.google.gson.annotations.SerializedName;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.serde.ConfigDeserializer;
import re.neotamia.nightconfig.core.serde.ConfigKeyDescriber;
import re.neotamia.nightconfig.core.serde.ConfigSerializer;
import re.neotamia.nightconfig.core.serde.KeyEntry;
import re.neotamia.nightconfig.core.serde.TypeKeys;
import re.neotamia.nightconfig.serde.testkit.AbstractKeyConformanceTest;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/**
 * The key access of the Gson engine, confronted with what Gson writes and reads (contract key-access
 * K3, research R12): the models of the equivalence suite, plus the renames, the alternate names, the
 * exclusions and the adapters that only Gson expresses.
 */
class GsonKeyConformanceTest extends AbstractKeyConformanceTest {

    /** A rename with two alternate names, a transient field, and a plain key. */
    static class Renamed {
        @SerializedName(value = "label", alternate = {"caption", "title"})
        String name = "n";

        transient String cache = "c";

        int count = 2;
    }

    /** A field exposed for writing only, and a field written by its own adapter. */
    static class Exposed {
        @Expose(serialize = false)
        String hidden = "h";

        @JsonAdapter(ColourAdapter.class)
        Colour colour = new Colour();

        String text = "t";
    }

    /** An enum whose first constant is renamed. */
    enum Level {
        @SerializedName("low")
        LOW,
        HIGH
    }

    /** A type Gson writes as a single value through an adapter. */
    static class Colour {
        int value = 1;
    }

    static final class ColourAdapter extends TypeAdapter<Colour> {

        @Override
        public void write(JsonWriter out, Colour value) throws IOException {
            out.value(value.value);
        }

        @Override
        public Colour read(JsonReader in) throws IOException {
            Colour colour = new Colour();
            colour.value = in.nextInt();
            return colour;
        }
    }

    static class Labelled {
        Level level = Level.LOW;
    }

    @Override
    protected ConfigSerializer engineSerializer() {
        return engine();
    }

    @Override
    protected ConfigDeserializer engineDeserializer() {
        return engine();
    }

    @Override
    protected ConfigKeyDescriber describer() {
        return engine();
    }

    @Override
    protected List<Object> extraSamples() {
        return List.of(new Renamed(), new Exposed(), new Labelled());
    }

    private static GsonSerdeEngine engine() {
        return GsonSerdeEngine.of(new Gson());
    }

    @Test
    void anAlternateNameOfGsonIsAnAcceptedKey() {
        TypeKeys.Section section = assertInstanceOf(TypeKeys.Section.class,
                engine().describe(Renamed.class));

        assertEquals("label", section.entries().get(0).key());
        assertEquals(List.of("caption", "title"), section.entries().get(0).alternateKeys());
    }

    @Test
    void aTransientFieldIsSkippedInBothDirections() {
        TypeKeys.Section section = assertInstanceOf(TypeKeys.Section.class,
                engine().describe(Renamed.class));

        assertEquals(KeyEntry.Skip.ALWAYS, entry(section, "cache").writeSkip());
        assertEquals(KeyEntry.Skip.ALWAYS, entry(section, "cache").readSkip());
    }

    @Test
    void aFieldExposedForWritingOnlyIsSkippedOnRead() {
        GsonSerdeEngine engine = GsonSerdeEngine.of(new GsonBuilder()
                .excludeFieldsWithoutExposeAnnotation()
                .create());

        TypeKeys.Section section = assertInstanceOf(TypeKeys.Section.class,
                engine.describe(Exposed.class));

        assertEquals(List.of("hidden", "colour", "text"), section.entries().stream()
                .map(KeyEntry::key).toList());
        assertEquals(KeyEntry.Skip.ALWAYS, entry(section, "hidden").writeSkip());
        assertEquals(KeyEntry.Skip.NEVER, entry(section, "hidden").readSkip());
        assertEquals(KeyEntry.Skip.ALWAYS, entry(section, "text").writeSkip());
    }

    @Test
    void aRenamedConstantIsWrittenUnderItsName() {
        TypeKeys.EnumConstants constants = assertInstanceOf(TypeKeys.EnumConstants.class,
                engine().describe(Level.class));

        assertEquals("low", constants.writtenNames().get(Level.LOW));
        assertEquals("HIGH", constants.writtenNames().get(Level.HIGH));
    }

    private static KeyEntry entry(TypeKeys.Section section, String key) {
        for (KeyEntry entry : section.entries()) {
            if (entry.key().equals(key)) {
                return entry;
            }
        }
        throw new AssertionError("no entry for the key " + key + " in "
                + section.entries().stream().map(KeyEntry::key).toList());
    }
}
