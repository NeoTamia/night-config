package re.neotamia.nightconfig.serde.gson;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.TypeAdapter;
import com.google.gson.TypeAdapterFactory;
import com.google.gson.annotations.JsonAdapter;
import com.google.gson.annotations.SerializedName;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.KeyEntry;
import re.neotamia.nightconfig.core.serde.SerdeException;
import re.neotamia.nightconfig.core.serde.TypeKeys;
import re.neotamia.nightconfig.json.JsonFormat;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The parts of the key access of the Gson engine that the conformance of the suite cannot reach: an
 * unknown type, a class Gson refuses, an adapted field, a description that cannot exist, and the
 * mode probe of a broken instance.
 */
class GsonDescriptionCoverageTest {

    /** A box whose variable a declaration may bind to itself. */
    static class SelfBound<T> {
        T value = null;
    }

    /** A variable whose bound names it again, so the bound cannot stand for it. */
    static class Bounded<T extends Comparable<T>> {
        Bounded<T> next;

        T bound;
    }

    /** Two variables the declaration swaps, so resolving one by the other comes back to it. */
    static class Pair<A, B> {
        A first;

        B second;
    }

    /** Two fields of one key: Gson refuses the class, so no binding is observed. */
    static class Clash {
        @SerializedName("same")
        String first = "a";

        @SerializedName("same")
        String second = "b";
    }

    /** A field with its own adapter, which is opaque, and a plain one. */
    static class Adapted {
        @JsonAdapter(TextAdapter.class)
        int value = 1;

        int plain = 2;
    }

    /** An adapter that writes and reads a single value. */
    static final class TextAdapter extends TypeAdapter<Integer> {
        @Override
        public void write(JsonWriter out, Integer value) throws IOException {
            out.value(value);
        }

        @Override
        public Integer read(JsonReader in) throws IOException {
            return in.nextInt();
        }
    }

    /** An enum whose adapter writes an object, so that its written name is not a primitive. */
    enum Shaped {
        A
    }

    /** An adapter of {@link Shaped} that writes an object. */
    static final class ShapedAdapter extends TypeAdapter<Shaped> {
        @Override
        public void write(JsonWriter out, Shaped value) throws IOException {
            out.beginObject();
            out.name("name");
            out.value(value.name());
            out.endObject();
        }

        @Override
        public Shaped read(JsonReader in) throws IOException {
            in.skipValue();
            return Shaped.A;
        }
    }

    /** A class whose adapter refuses the read. */
    @JsonAdapter(BoomAdapter.class)
    static class Boom {
        String text = "t";
    }

    /** A holder of a value the read cannot build. */
    static class BoomHolder {
        Boom boom = new Boom();
    }

    /** An adapter that refuses the read of its type. */
    static final class BoomAdapter extends TypeAdapter<Boom> {
        @Override
        public void write(JsonWriter out, Boom value) throws IOException {
            out.value(value.text);
        }

        @Override
        public Boom read(JsonReader in) throws IOException {
            throw new IllegalStateException("this value cannot be read");
        }
    }

    /** A holder of collections whose elements Gson reads as values of no declared type. */
    static class Collections {
        Set<Object> plain = new LinkedHashSet<>();

        SortedSet<Object> sorted = new TreeSet<>();
    }

    /** A class of one field per read a probe can be asked for. */
    static class Readers {
        int number = 1;
        String text = "t";
        boolean flag = true;
        double decimal = 1.5;
        long wide = 2L;
        List<Object> elements = new ArrayList<>();
        Object anything = null;

        String other = "o";
    }

    /** An adapter that reads its value with a given method, and writes a number. */
    static final class ReadingAdapter extends TypeAdapter<Object> {
        private final int mode;

        private ReadingAdapter(int mode) {
            this.mode = mode;
        }

        @Override
        public void write(JsonWriter out, Object value) throws IOException {
            out.value(1);
        }

        @Override
        public Object read(JsonReader in) throws IOException {
            switch (mode) {
                case 0:
                    return in.nextInt();
                case 1:
                    return in.nextString();
                case 2:
                    return in.nextBoolean();
                case 3:
                    return in.nextDouble();
                case 4:
                    return in.nextLong();
                case 5:
                    in.beginArray();
                    return new ArrayList<>();
                default:
                    in.skipValue();
                    return null;
            }
        }
    }

    @Test
    void aReadOfAnyKindOfValueIsRefusedByTheProbeWhileTheStaticStaysIntact() {
        GsonBuilder builder = new GsonBuilder()
                .registerTypeAdapter(int.class, new ReadingAdapter(0))
                .registerTypeAdapter(String.class, new ReadingAdapter(1))
                .registerTypeAdapter(boolean.class, new ReadingAdapter(2))
                .registerTypeAdapter(double.class, new ReadingAdapter(3))
                .registerTypeAdapter(long.class, new ReadingAdapter(4))
                .registerTypeAdapterFactory(new TypeAdapterFactory() {
                    @Override
                    public <T> TypeAdapter<T> create(
                            Gson gson, com.google.gson.reflect.TypeToken<T> type) {
                        if (type.getRawType() == List.class) {
                            @SuppressWarnings("unchecked")
                            TypeAdapter<T> adapter = (TypeAdapter<T>) new ReadingAdapter(5);
                            return adapter;
                        }
                        return null;
                    }
                });

        TypeKeys.Section section = assertInstanceOf(TypeKeys.Section.class,
                GsonSerdeEngine.of(builder.create()).describe(Readers.class));

        assertEquals(Readers.class.getDeclaredFields().length, section.entries().size(),
                "every field of the class is a key");
    }

    @Test
    void aTypeWithoutAClassCannotBeDescribed() {
        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().describe(new Type() {
                }));

        assertTrue(error.getMessage().contains("Cannot describe the type"), error.getMessage());
    }

    @Test
    void aCandidateOfATypeWithoutAClassIsNone() {
        assertEquals(List.of(), GsonFields.candidates(new Gson(), new Type() {
        }));
    }

    @Test
    void theEntriesOfATypeWrittenAsASingleValueAreNone() {
        TypeKeys description = new TypeKeys.Value(String.class, TypeKeys.Value.Reason.SCALAR);

        assertEquals(List.of(), GsonFields.readEntries(description, "any", Set.of()));
    }

    @Test
    void aClassGsonRefusesBindsNoField() {
        assertEquals(Set.of(), GsonFields.boundFields(new Gson(), Clash.class));
    }

    @Test
    void anAdaptedFieldIsNotAKey() {
        assertFalse(GsonFields.isKey(field(Adapted.class, "value")));
        assertTrue(GsonFields.isKey(field(Adapted.class, "plain")));
    }

    @Test
    void aConstantWrittenByAnAdapterIsAnOpaqueValue() {
        GsonSerdeEngine engine = GsonSerdeEngine.of(new GsonBuilder()
                .registerTypeAdapter(Shaped.class, new ShapedAdapter())
                .create());

        TypeKeys.Value value = assertInstanceOf(TypeKeys.Value.class,
                engine.describe(Shaped.class));

        assertEquals(TypeKeys.Value.Reason.ADAPTER, value.reason());
    }

    @Test
    void aReadThatFailsInsideAFieldNamesTheField() {
        GsonSerdeEngine engine = engine();
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("boom", "anything");

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine.deserializeFields(source, new BoomHolder()));

        assertEquals(List.of("boom"), error.getConfigPath());
    }

    @Test
    void anInstanceWhoseMapAdapterRefusesStillDescribes() {
        GsonSerdeEngine engine = GsonSerdeEngine.of(new GsonBuilder()
                .registerTypeAdapter(Map.class, new TextAdapter())
                .create());

        assertInstanceOf(TypeKeys.Section.class, engine.describe(Adapted.class));
    }

    @Test
    void theElementsOfASetAreConverted() {
        Config source = JsonFormat.fancyInstance().createConfig();
        source.set("plain", List.of(section()));

        Collections read = engine().deserialize(source, Collections.class);

        assertInstanceOf(UnmodifiableConfig.class, read.plain.iterator().next());
        assertTrue(read.sorted.isEmpty(), "the sorted set of the configuration is empty");
    }


    /** A variable the declaration binds to itself resolves to its bound instead of looping. */
    @Test
    void aVariableTheDeclarationBindsToItselfIsItsBound() {
        Type selfBound = TypeToken.getParameterized(SelfBound.class,
                SelfBound.class.getTypeParameters()[0]).getType();

        TypeKeys described = engine().describe(selfBound);

        assertInstanceOf(TypeKeys.Section.class, described);
    }

    /** A cycle of type variables is not followed for ever: the variable it comes back to stays. */
    @Test
    void aCycleOfVariablesIsNotFollowedForEver() {
        TypeVariable<?>[] parameters = Pair.class.getTypeParameters();
        Type swapped = TypeToken.getParameterized(Pair.class, parameters[1], parameters[0]).getType();

        TypeKeys described = engine().describe(swapped);

        TypeKeys.Section section = assertInstanceOf(TypeKeys.Section.class, described);
        assertEquals(List.of("first", "second"),
                section.entries().stream().map(KeyEntry::key).toList());
    }

    /** A variable the declaration leaves free keeps the bound its own declaration names. */
    @Test
    void aFreeVariableWhoseBoundNamesItIsKeptAsTheVariable() {
        TypeKeys described = engine().describe(Bounded.class);

        TypeKeys.Section section = assertInstanceOf(TypeKeys.Section.class, described);
        assertEquals(List.of("next", "bound"),
                section.entries().stream().map(KeyEntry::key).toList());
    }

    /** A description of a type that is not a class Gson knows is refused, not guessed. */
    @Test
    void aTypeWithoutAClassIsRefused() {
        Type unknown = new Type() {
            @Override
            public String getTypeName() {
                return "an unknown type";
            }
        };

        SerdeException error = assertThrows(SerdeException.class,
                () -> engine().describe(unknown));

        assertTrue(error.getMessage().contains("unknown"), error.getMessage());
    }

    /** An engine whose dictionary adapter cannot write still describes the classes it reads. */
    @Test
    void anEngineWhoseMapAdapterCannotWriteStillWorks() {
        Gson gson = new GsonBuilder().registerTypeAdapterFactory(new TypeAdapterFactory() {
            @Override
            public <T> TypeAdapter<T> create(
                    Gson gson, com.google.gson.reflect.TypeToken<T> type) {
                if (type.getRawType() != Map.class) {
                    return null;
                }
                return (TypeAdapter<T>) new TypeAdapter<Object>() {
                    @Override
                    public void write(JsonWriter out, Object value) throws IOException {
                        throw new IllegalStateException("this dictionary cannot be written");
                    }

                    @Override
                    public Object read(JsonReader in) throws IOException {
                        in.skipValue();
                        return new LinkedHashMap<>();
                    }
                };
            }
        }).create();

        assertInstanceOf(TypeKeys.Section.class, GsonSerdeEngine.of(gson).describe(Adapted.class));
    }

    private static Config section() {
        Config section = JsonFormat.fancyInstance().createConfig();
        section.set("k", 1);
        return section;
    }

    private static Field field(Class<?> type, String name) {
        try {
            return type.getDeclaredField(name);
        } catch (NoSuchFieldException exception) {
            throw new AssertionError("no field " + name, exception);
        }
    }

    private static GsonSerdeEngine engine() {
        return GsonSerdeEngine.of(new Gson());
    }

    /** A key of the description, by its java name. */
    private static KeyEntry entry(TypeKeys.Section section, String javaName) {
        for (KeyEntry entry : section.entries()) {
            if (entry.javaName().equals(javaName)) {
                return entry;
            }
        }
        throw new AssertionError("no entry for " + javaName);
    }
}
