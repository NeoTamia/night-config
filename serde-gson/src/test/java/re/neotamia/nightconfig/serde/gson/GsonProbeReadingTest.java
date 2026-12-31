package re.neotamia.nightconfig.serde.gson;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.InstanceCreator;
import com.google.gson.JsonSyntaxException;
import com.google.gson.TypeAdapter;
import com.google.gson.annotations.JsonAdapter;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.serde.KeyEntry;
import re.neotamia.nightconfig.core.serde.SerdeException;
import re.neotamia.nightconfig.core.serde.TypeKeys;

import java.io.IOException;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The reads the key probe makes on the members of a class: an adapter that asks the reader for the
 * value without peeking the token first, an adapter that swallows the refusal and then asks to skip
 * the value it was denied, a field that holds its own instance, and the fresh instance the write
 * probe shares with the observation of the fields that hold it (contract key-access K7, E14).
 */
class GsonProbeReadingTest {

    static class ProbeRoot {
        static ProbeRoot shared;

        ProbeRoot self = this;
        int other = 1;
    }

    @Test
    void theWriteProbeOnlyReportsInstanceSelfReferences() {
        ProbeRoot fresh = new ProbeRoot();
        ProbeRoot.shared = fresh;
        try {
            Gson gson = new GsonBuilder().serializeNulls().registerTypeAdapter(ProbeRoot.class,
                    (InstanceCreator<ProbeRoot>) type -> fresh).create();

            GsonFieldProbe.Written written = new GsonFieldProbe(gson).writtenOf(ProbeRoot.class);

            assertEquals(Set.of("other"), written.keys());
            assertEquals(Set.of("self"), written.selfReferences());
        } finally {
            ProbeRoot.shared = null;
        }
    }

    @Test
    void skippingTheWholeInputDoesNotMarkItsMembersAsSkipped() {
        Gson gson = new GsonBuilder().registerTypeAdapter(ProbeRoot.class,
                new TypeAdapter<ProbeRoot>() {
                    @Override
                    public void write(JsonWriter out, ProbeRoot value) throws IOException {
                        out.nullValue();
                    }

                    @Override
                    public ProbeRoot read(JsonReader in) throws IOException {
                        in.skipValue();
                        return new ProbeRoot();
                    }
                }).create();

        assertEquals(Set.of(), new GsonFieldProbe(gson)
                .skippedOnRead(ProbeRoot.class, List.of("self", "other")));
    }

    @Test
    void aReaderFailureBeforeAKeyDoesNotMarkThatKeyAsSkipped() {
        Gson gson = new GsonBuilder().registerTypeAdapter(ProbeRoot.class,
                new RawAdapter() {
                    @Override
                    public Object read(JsonReader in) {
                        throw new JsonSyntaxException("root was refused");
                    }
                }).create();

        assertEquals(Set.of(), new GsonFieldProbe(gson)
                .skippedOnRead(ProbeRoot.class, List.of("other")));
    }

    /** An adapter of a member that reads a value without peeking the token first. */
    abstract static class RawAdapter extends TypeAdapter<Object> {

        @Override
        public void write(JsonWriter out, Object value) throws IOException {
            out.nullValue();
        }
    }

    /** Reads a null. */
    static final class RawNull extends RawAdapter {

        @Override
        public Object read(JsonReader in) throws IOException {
            in.nextNull();
            return null;
        }
    }

    /** Reads a string. */
    static final class RawText extends RawAdapter {

        @Override
        public Object read(JsonReader in) throws IOException {
            return in.nextString();
        }
    }

    /** Reads a boolean. */
    static final class RawFlag extends RawAdapter {

        @Override
        public Object read(JsonReader in) throws IOException {
            return in.nextBoolean();
        }
    }

    /** Reads a decimal. */
    static final class RawDecimal extends RawAdapter {

        @Override
        public Object read(JsonReader in) throws IOException {
            return in.nextDouble();
        }
    }

    /** Reads a wide integer. */
    static final class RawWide extends RawAdapter {

        @Override
        public Object read(JsonReader in) throws IOException {
            return in.nextLong();
        }
    }

    /** Reads an integer. */
    static final class RawNumber extends RawAdapter {

        @Override
        public Object read(JsonReader in) throws IOException {
            return in.nextInt();
        }
    }

    /** Opens a list. */
    static final class RawElements extends RawAdapter {

        @Override
        public Object read(JsonReader in) throws IOException {
            in.beginArray();
            return null;
        }
    }

    /** Swallows the refusal of the probe and asks to skip the value it was denied. */
    static final class Swallowing extends RawAdapter {

        static Object kept = "kept";

        @Override
        public Object read(JsonReader in) throws IOException {
            try {
                return in.nextInt();
            } catch (Throwable refused) {
                // a lenient adapter of the developer falls back on a value of its own and consumes
                // what it was denied: neither the key nor the field may look read
                in.skipValue();
                return 0;
            }
        }
    }

    /** A class of one field per read a member adapter can ask the reader for. */
    static class Asked {
        @JsonAdapter(value = RawNull.class, nullSafe = false)
        Object empty = null;

        @JsonAdapter(value = RawText.class, nullSafe = false)
        Object text = "t";

        @JsonAdapter(value = RawFlag.class, nullSafe = false)
        Object flag = true;

        @JsonAdapter(value = RawDecimal.class, nullSafe = false)
        Object decimal = 1.5;

        @JsonAdapter(value = RawWide.class, nullSafe = false)
        Object wide = 2L;

        @JsonAdapter(value = RawNumber.class, nullSafe = false)
        Object number = 1;

        @JsonAdapter(value = RawElements.class, nullSafe = false)
        Object elements = null;
    }

    /** A class whose only field is read by an adapter that swallows the refusal. */
    static class Swallowed {
        @JsonAdapter(value = Swallowing.class, nullSafe = false)
        Object number = 1;
    }

    /** A class of statics, which a description must never write. */
    static class Holding {
        static Object ANY = "kept";
        static String NAME = "kept";
        static int COUNT = 1;

        transient int plain = 1;
    }

    /** A class one field of which holds the instance itself. */
    static class Selfish {
        Selfish me = this;

        int value = 1;
    }

    /** A class no instance of which Gson can give the probe. */
    static class NoInstance {
        int value = 1;
    }

    private static KeyEntry entry(TypeKeys.Section section, String key) {
        for (KeyEntry entry : section.entries()) {
            if (entry.key().equals(key)) {
                return entry;
            }
        }
        throw new AssertionError("no entry for the key " + key);
    }

    @Test
    void aMemberAdapterThatReadsWithoutPeekingLeavesTheKeyRead() {
        TypeKeys.Section section = assertInstanceOf(TypeKeys.Section.class,
                GsonSerdeEngine.of(new Gson()).describe(Asked.class));

        for (KeyEntry entry : section.entries()) {
            assertEquals(KeyEntry.Skip.NEVER, entry.readSkip(), entry.key());
        }
        assertEquals(7, section.entries().size(), "every field of the class is a key");
    }

    @Test
    void anAdapterThatSwallowsTheRefusalCannotMakeItsKeyLookSkipped() {
        TypeKeys.Section section = assertInstanceOf(TypeKeys.Section.class,
                GsonSerdeEngine.of(new Gson()).describe(Swallowed.class));

        assertEquals(KeyEntry.Skip.NEVER, entry(section, "number").readSkip());
        assertEquals("kept", Swallowing.kept, "the description writes no static");
    }

    @Test
    void aDescriptionNeverWritesTheStaticsItReads() {
        Holding.ANY = "kept";
        Holding.NAME = "kept";
        Holding.COUNT = 1;
        GsonSerdeEngine engine = GsonSerdeEngine.of(new GsonBuilder()
                .excludeFieldsWithModifiers(Modifier.TRANSIENT)
                .create());

        TypeKeys.Section section = assertInstanceOf(TypeKeys.Section.class,
                engine.describe(Holding.class));

        assertNotNull(entry(section, "ANY"));
        assertEquals("kept", Holding.ANY);
        assertEquals("kept", Holding.NAME);
        assertEquals(1, Holding.COUNT);
    }

    @Test
    void aFieldThatHoldsItsOwnInstanceIsASkipOfTheValueNotOfTheExclusion() {
        TypeKeys.Section section = assertInstanceOf(TypeKeys.Section.class,
                GsonSerdeEngine.of(new Gson()).describe(Selfish.class));

        assertEquals(KeyEntry.Skip.CONDITIONAL, entry(section, "me").writeSkip());
        assertEquals(KeyEntry.Skip.NEVER, entry(section, "value").writeSkip());
    }

    @Test
    void aFreshInstanceThatGsonCannotBuildIsAnExplicitError() {
        Gson gson = new GsonBuilder()
                .registerTypeAdapter(NoInstance.class,
                        (InstanceCreator<NoInstance>) type -> null)
                .create();

        SerdeException error = assertThrows(SerdeException.class,
                () -> GsonSerdeEngine.of(gson).describe(NoInstance.class));

        assertTrue(error.getMessage().contains("no instance"), error.getMessage());
    }
}
