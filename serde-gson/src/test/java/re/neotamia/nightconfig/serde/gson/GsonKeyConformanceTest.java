package re.neotamia.nightconfig.serde.gson;

import com.google.gson.ExclusionStrategy;
import com.google.gson.FieldAttributes;
import com.google.gson.FieldNamingStrategy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.TypeAdapter;
import com.google.gson.annotations.Expose;
import com.google.gson.annotations.JsonAdapter;
import com.google.gson.annotations.SerializedName;
import com.google.gson.annotations.Since;
import com.google.gson.annotations.Until;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.serde.ConfigDeserializer;
import re.neotamia.nightconfig.core.serde.ConfigKeyDescriber;
import re.neotamia.nightconfig.core.serde.ConfigSerializer;
import re.neotamia.nightconfig.core.serde.KeyEntry;
import re.neotamia.nightconfig.core.serde.TypeKeys;
import re.neotamia.nightconfig.serde.testkit.AbstractKeyConformanceTest;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

/**
 * The key access of the Gson engine, confronted with what Gson writes and reads (contract
 * key-access K3, research R12): the models of the equivalence suite, plus the renames, the
 * alternate names, the exclusions and the adapters that only Gson expresses.
 */
class GsonKeyConformanceTest extends AbstractKeyConformanceTest {

    /** A rename with two alternate names, a transient field, and a plain key. */
    static class Renamed {
        @SerializedName(value = "label", alternate = {"caption", "title"})
        String name = "n";

        transient String cache = "c";

        int count = 2;
    }

    /**
     * A rename that holds a dot: the key of the description is one key, not a path, so a read of
     * the serialized key must not be split (code review of the PR, comment 5091409354).
     */
    static class Dotted {
        @SerializedName(value = "a.b", alternate = {"caption"})
        String caption = "dotted";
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

        @Override
        public boolean equals(Object other) {
            return other instanceof Colour colour && colour.value == value;
        }

        @Override
        public int hashCode() {
            return Integer.hashCode(value);
        }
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

    /** A field no read fills, whose alternate name is therefore never read either. */
    static class KeptTransient {
        @SerializedName(value = "label", alternate = {"caption"})
        transient String name = "n";
    }

    /** A field written with {@code @Expose} but not read, and a field read and written. */
    static class ExposedForReading {
        @Expose(deserialize = false)
        String hidden = "h";

        @Expose
        String text = "t";
    }

    /** A dictionary and a field the exclusion strategy of the developer skips. */
    static class Excluded {
        Map<String, Integer> counts = new LinkedHashMap<>();

        String skipped = "s";

        int kept = 1;
    }

    /** A field added in 2.0, a field removed in 1.0, and a field without a version. */
    static class Versioned {
        @Since(2.0)
        String fresh = "fresh";

        @Until(1.0)
        String legacy = "legacy";

        String plain = "plain";
    }

    /** A record: its components are the keys, and it has no no-argument constructor. */
    record Recorder(int count, String label) {
    }

    /** A field without {@code @SerializedName}: the strategy of the developer gives it an alias. */
    static class Aliased {
        String userName = "u";
    }

    /** A renamed field: the strategy of the developer adds no alias to it. */
    static class AliasedRenamed {
        @SerializedName("label")
        String name = "n";
    }

    /** A naming strategy that declares the method added in Gson 2.13.1, without overriding it. */
    static class AliasingStrategy implements FieldNamingStrategy {

        @Override
        public String translateName(Field field) {
            return field.getName();
        }

        @SuppressWarnings("unused")
        public List<String> alternateNames(Field field) {
            return List.of("other");
        }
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
        return List.of(new Renamed(), new Dotted(), new Exposed(), new Labelled(),
                new KeptTransient(), new Recorder(7, "record value"));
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

    private static GsonSerdeEngine exposedEngine() {
        return GsonSerdeEngine.of(new GsonBuilder()
                .excludeFieldsWithoutExposeAnnotation()
                .create());
    }

    private static GsonSerdeEngine excludedEngine() {
        return GsonSerdeEngine.of(new GsonBuilder()
                .addSerializationExclusionStrategy(new SkipDictionaries())
                .addDeserializationExclusionStrategy(new SkipDictionaries())
                .create());
    }

    private static GsonSerdeEngine versionedEngine() {
        return GsonSerdeEngine.of(new GsonBuilder().setVersion(2.0).create());
    }

    private static GsonSerdeEngine aliasingEngine() {
        return GsonSerdeEngine.of(new GsonBuilder()
                .setFieldNamingStrategy(new AliasingStrategy())
                .create());
    }

    /** Skips the field named {@code skipped} and the dictionary of {@link Excluded}. */
    static class SkipDictionaries implements ExclusionStrategy {

        @Override
        public boolean shouldSkipField(FieldAttributes field) {
            if (field.getName().equals("skipped")) {
                return true;
            }
            // a declared dictionary is a parameterized type: its class is what a strategy sees,
            // and what it excludes is the dictionary of the sample, not the ones of the suite
            return field.getDeclaringClass() == Excluded.class
                    && Map.class.isAssignableFrom(field.getDeclaredClass());
        }

        @Override
        public boolean shouldSkipClass(Class<?> type) {
            return false;
        }
    }

    private static Excluded excludedSample() {
        Excluded sample = new Excluded();
        sample.counts.put("a", 1);
        sample.skipped = "sample";
        sample.kept = 7;
        return sample;
    }

    private static ExposedForReading exposedForReading() {
        ExposedForReading sample = new ExposedForReading();
        sample.hidden = "hidden";
        sample.text = "read me";
        return sample;
    }

    /**
     * The conformance of {@code excludeFieldsWithoutExposeAnnotation()}: the models of the suite
     * carry no {@code @Expose} field, so only the samples of the configuration are checked.
     */
    @Nested
    class WhenTheExposeAnnotationIsRequired extends AbstractKeyConformanceTest {

        @Override
        protected ConfigSerializer engineSerializer() {
            return exposedEngine();
        }

        @Override
        protected ConfigDeserializer engineDeserializer() {
            return exposedEngine();
        }

        @Override
        protected ConfigKeyDescriber describer() {
            return exposedEngine();
        }

        @Override
        protected List<Object> models() {
            return List.of();
        }

        @Override
        protected List<Object> extraSamples() {
            return List.of(new Exposed(), exposedForReading());
        }

        @Override
        protected boolean hasShapeOfItsType(KeyEntry entry) {
            return GsonKeyConformanceTest.this.hasShapeOfItsType(entry);
        }
    }

    /** The conformance of an exclusion strategy of the developer. */
    @Nested
    class WithAnExclusionStrategy extends AbstractKeyConformanceTest {

        @Override
        protected ConfigSerializer engineSerializer() {
            return excludedEngine();
        }

        @Override
        protected ConfigDeserializer engineDeserializer() {
            return excludedEngine();
        }

        @Override
        protected ConfigKeyDescriber describer() {
            return excludedEngine();
        }

        @Override
        protected List<Object> extraSamples() {
            return List.of(excludedSample());
        }
    }

    /** The conformance of a version, which {@code @Since} and {@code @Until} follow. */
    @Nested
    class WithAVersion extends AbstractKeyConformanceTest {

        @Override
        protected ConfigSerializer engineSerializer() {
            return versionedEngine();
        }

        @Override
        protected ConfigDeserializer engineDeserializer() {
            return versionedEngine();
        }

        @Override
        protected ConfigKeyDescriber describer() {
            return versionedEngine();
        }

        @Override
        protected List<Object> extraSamples() {
            return List.of(new Versioned());
        }
    }

    /** The conformance of a naming strategy, with the alternates the bound of Gson declares. */
    @Nested
    class WithANamingStrategy extends AbstractKeyConformanceTest {

        @Override
        protected ConfigSerializer engineSerializer() {
            return aliasingEngine();
        }

        @Override
        protected ConfigDeserializer engineDeserializer() {
            return aliasingEngine();
        }

        @Override
        protected ConfigKeyDescriber describer() {
            return aliasingEngine();
        }

        @Override
        protected List<Object> models() {
            // the strategy gives every field of the suite an alias named other
            return List.of();
        }

        @Override
        protected List<Object> extraSamples() {
            return List.of(new Aliased(), new AliasedRenamed());
        }
    }

    /**
     * An adapter of the developer that falls back on a value when its own read fails: the refusal
     * of the probe is one of the failures it catches.
     */
    static final class LenientInt extends TypeAdapter<Integer> {

        @Override
        public void write(JsonWriter out, Integer value) throws IOException {
            out.value(value);
        }

        @Override
        public Integer read(JsonReader in) throws IOException {
            try {
                return in.nextInt();
            } catch (IllegalStateException | NumberFormatException exception) {
                in.skipValue();
                return 0;
            }
        }
    }

    /** An adapter of the same shape for the text values: it catches everything a read can throw. */
    static final class CatchingText extends TypeAdapter<String> {

        @Override
        public void write(JsonWriter out, String value) throws IOException {
            out.value(value);
        }

        @Override
        public String read(JsonReader in) throws IOException {
            try {
                return in.nextString();
            } catch (RuntimeException exception) {
                in.skipValue();
                return "FALLBACK";
            }
        }
    }

    /** A string adapter that skips the value and returns one of its own. */
    static final class SkipOnlyText extends TypeAdapter<String> {

        @Override
        public void write(JsonWriter out, String value) throws IOException {
            out.value(value);
        }

        @Override
        public String read(JsonReader in) throws IOException {
            in.skipValue();
            return "SKIPPED";
        }
    }

    /** A string adapter that catches every throwable, the refusal of the probe included. */
    static final class CatchAllText extends TypeAdapter<String> {

        @Override
        public void write(JsonWriter out, String value) throws IOException {
            out.value(value);
        }

        @Override
        public String read(JsonReader in) {
            try {
                return in.nextString();
            } catch (Throwable throwable) {
                return "THROWABLE";
            }
        }
    }

    /** A string adapter that never asks the reader for a value: the documented limit. */
    static final class NoReadText extends TypeAdapter<String> {

        @Override
        public void write(JsonWriter out, String value) throws IOException {
            out.value(value);
        }

        @Override
        public String read(JsonReader in) {
            return "CONSTANT";
        }
    }

    /** Static keys read through the adapters that fall back on a value. */
    static class FallbackFields {
        static int port = 25565;

        static String motd = "original";

        int editable = 1;
    }

    /** The same keys without the static fields: the values the adapters read for real. */
    static class FallbackSettings {
        int port = 25565;

        String motd = "original";
    }

    /** Static keys carrying adapters that the reader can or cannot refuse. */
    static class AdaptedStatics {
        @JsonAdapter(value = SkipOnlyText.class, nullSafe = false)
        static String skipped = "original";

        @JsonAdapter(value = NoReadText.class, nullSafe = false)
        static String constant = "original";

        @JsonAdapter(value = CatchAllText.class, nullSafe = false)
        static String caught = "original";

        int editable = 1;
    }

    private static GsonSerdeEngine fallbackEngine() {
        return GsonSerdeEngine.of(new GsonBuilder()
                .excludeFieldsWithModifiers(Modifier.TRANSIENT)
                .registerTypeAdapter(int.class, new LenientInt())
                .registerTypeAdapter(String.class, new CatchingText())
                .create());
    }

    /** The conformance of a Gson whose adapters fall back on a value when their read fails. */
    @Nested
    class WithFallbackAdapters extends AbstractKeyConformanceTest {

        @Override
        protected ConfigSerializer engineSerializer() {
            return fallbackEngine();
        }

        @Override
        protected ConfigDeserializer engineDeserializer() {
            return fallbackEngine();
        }

        @Override
        protected ConfigKeyDescriber describer() {
            return fallbackEngine();
        }

        @Override
        protected List<Object> models() {
            // the adapters of the configuration would read every text and every number of the suite
            return List.of();
        }

        @Override
        protected List<Object> extraSamples() {
            return List.of(new FallbackFields(), new FallbackSettings());
        }
    }

    @Test
    void anAdapterThatCatchesTheRefusalDoesNotMakeTheKeyUnreadable() {
        FallbackFields.port = 25565;
        FallbackFields.motd = "original";

        TypeKeys.Section section = assertInstanceOf(TypeKeys.Section.class,
                fallbackEngine().describe(FallbackFields.class));

        assertEquals(KeyEntry.Skip.NEVER, entry(section, "port").readSkip());
        assertEquals(KeyEntry.Skip.NEVER, entry(section, "motd").readSkip());
        assertEquals(25565, FallbackFields.port, "the description wrote into a static field");
        assertEquals("original", FallbackFields.motd, "the description wrote into a static field");
    }

    @Test
    void aKeyReadThroughAFallbackAdapterIsReadFromAConfiguration() {
        Config source = Config.inMemory();
        source.set("port", 7);
        source.set("motd", "hello");

        FallbackSettings read = fallbackEngine().deserialize(source, FallbackSettings.class);

        assertEquals(7, read.port);
        assertEquals("hello", read.motd);
    }

    @Test
    void anAdapterThatSkipsTheValueCannotWriteTheField() {
        AdaptedStatics.skipped = "original";

        TypeKeys.Section section = assertInstanceOf(TypeKeys.Section.class,
                GsonSerdeEngine.of(new GsonBuilder()
                        .excludeFieldsWithModifiers(Modifier.TRANSIENT)
                        .create()).describe(AdaptedStatics.class));

        assertEquals("original", AdaptedStatics.skipped,
                "an adapter that skips the value consumed it, so the description wrote the field");
        assertEquals(KeyEntry.Skip.ALWAYS, entry(section, "skipped").readSkip());
    }

    @Test
    void anAdapterThatCatchesEveryThrowableIsTheOtherDocumentedLimit() {
        AdaptedStatics.caught = "original";

        TypeKeys.Section section = assertInstanceOf(TypeKeys.Section.class,
                GsonSerdeEngine.of(new GsonBuilder()
                        .excludeFieldsWithModifiers(Modifier.TRANSIENT)
                        .create()).describe(AdaptedStatics.class));

        // an adapter that catches Throwable swallows the refusal too, which is the other limit
        // documented in E14, in the README and in GsonFieldProbe
        assertEquals("THROWABLE", AdaptedStatics.caught);
        assertEquals(KeyEntry.Skip.NEVER, entry(section, "caught").readSkip());
    }

    @Test
    void anAdapterThatNeverReadsIsTheDocumentedLimit() {
        AdaptedStatics.constant = "original";

        TypeKeys.Section section = assertInstanceOf(TypeKeys.Section.class,
                GsonSerdeEngine.of(new GsonBuilder()
                        .excludeFieldsWithModifiers(Modifier.TRANSIENT)
                        .create()).describe(AdaptedStatics.class));

        // an adapter that never asks the reader for a value cannot be refused: Gson assigns the
        // constant, which is the limit documented in E14, in the README and in GsonFieldProbe
        assertEquals("CONSTANT", AdaptedStatics.constant);
        assertEquals(KeyEntry.Skip.NEVER, entry(section, "constant").readSkip());
    }

    @Override
    protected boolean hasShapeOfItsType(KeyEntry entry) {
        // the adapter of an annotation applies to the field alone: the type of the field is
        // described as Gson writes it elsewhere
        return entry.field() == null || entry.field().getAnnotation(JsonAdapter.class) == null;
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
