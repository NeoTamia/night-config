package re.neotamia.nightconfig.serde.testkit;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.ConfigFormat;
import re.neotamia.nightconfig.core.InMemoryFormat;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.ConfigDeserializer;
import re.neotamia.nightconfig.core.serde.ConfigKeyDescriber;
import re.neotamia.nightconfig.core.serde.ConfigSerializer;
import re.neotamia.nightconfig.core.serde.KeyEntry;
import re.neotamia.nightconfig.core.serde.TypeKeys;
import re.neotamia.nightconfig.serde.testkit.model.Models;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The conformance of the key access of an engine with its conversion (contract key-access K3,
 * FR-023, SC-004): each answer of the describer is confronted with what the engine actually writes
 * and reads, on the models of the equivalence suite and on the samples the engine adds.
 * <p>
 * The suite is an abstract class: an engine module extends it with its engine and its describer, and
 * adds the samples that only its engine can express (renames, alternate names, exclusions,
 * adapters). A failure names the sample and the concern.
 */
public abstract class AbstractKeyConformanceTest {

    /**
     * @return the serializer of the engine under test
     */
    protected abstract ConfigSerializer engineSerializer();

    /**
     * @return the deserializer of the engine under test
     */
    protected abstract ConfigDeserializer engineDeserializer();

    /**
     * @return the describer of the engine under test
     */
    protected abstract ConfigKeyDescriber describer();

    /**
     * Instances specific to the engine under test: renames, alternate names, exclusions, types taken
     * by an adapter.
     *
     * @return the extra samples, empty by default
     */
    protected List<Object> extraSamples() {
        return List.of();
    }

    private List<Object> samples() {
        return Stream.concat(Models.all().stream(), extraSamples().stream()).toList();
    }

    /**
     * @return one dynamic test per sample, for each concern of the conformance
     */
    @TestFactory
    Collection<DynamicTest> theDescriptionMatchesTheConversion() {
        List<DynamicTest> tests = new ArrayList<>();
        List<Object> samples = samples();
        for (int index = 0; index < samples.size(); index++) {
            Object sample = samples.get(index);
            String name = sample.getClass().getSimpleName() + " (" + index + ")";
            tests.add(DynamicTest.dynamicTest(name + " writes the described keys",
                    () -> assertWrittenKeys(sample)));
            tests.add(DynamicTest.dynamicTest(name + " accepts the alternate keys",
                    () -> assertAlternateKeys(sample)));
            tests.add(DynamicTest.dynamicTest(name + " does not read a skipped key",
                    () -> assertSkippedKeyIsNotRead(sample)));
            tests.add(DynamicTest.dynamicTest(name + " writes an opaque value as a single value",
                    () -> assertAdapterIsSingleValue(sample)));
            tests.add(DynamicTest.dynamicTest(name + " writes a constant under its described name",
                    () -> assertEnumNames(sample)));
        }
        return tests;
    }

    private void assertWrittenKeys(Object sample) {
        TypeKeys keys = describer().describe(sample.getClass());
        if (keys instanceof TypeKeys.EnumConstants constants) {
            Object written = engineSerializer().serialize(sample,
                    () -> InMemoryFormat.defaultInstance().createConfig());
            assertEquals(constants.writtenNames().get(sample), written,
                    "the written name of the sample");
            return;
        }
        TypeKeys.Section section = sectionOf(sample);
        Config written = write(sample);

        assertEquals(writtenKeys(section), keysOf(written), "the written keys of the sample");
    }

    private void assertAlternateKeys(Object sample) {
        TypeKeys.Section section = sectionOf(sample);
        assumeFalse(sample.getClass().isRecord(), "a record has final components");
        Config written = write(sample);
        for (KeyEntry entry : section.entries()) {
            for (String alternate : entry.alternateKeys()) {
                Config source = newConfig();
                source.set(List.of(alternate), written.get(entry.key()));
                Object destination = Models.blank(sample.getClass());

                engineDeserializer().deserializeFields(source, destination);

                assertEquals(fieldValue(entry, sample), fieldValue(entry, destination),
                        "the field " + entry.javaName() + " read under the alternate key "
                                + alternate);
            }
        }
    }

    private void assertSkippedKeyIsNotRead(Object sample) {
        TypeKeys.Section section = sectionOf(sample);
        assumeFalse(sample.getClass().isRecord(), "a record has final components");
        Config written = write(sample);
        for (KeyEntry entry : section.entries()) {
            if (entry.readSkip() != KeyEntry.Skip.ALWAYS
                    || entry.writeSkip() == KeyEntry.Skip.ALWAYS) {
                continue;
            }
            Config source = newConfig();
            source.set(List.of(entry.key()), written.get(entry.key()));
            Object destination = Models.blank(sample.getClass());
            Object before = fieldValue(entry, destination);

            engineDeserializer().deserializeFields(source, destination);

            assertEquals(before, fieldValue(entry, destination),
                    "the field " + entry.javaName() + " is skipped on read");
        }
    }

    private void assertAdapterIsSingleValue(Object sample) {
        TypeKeys.Section section = sectionOf(sample);
        Config written = write(sample);
        for (KeyEntry entry : section.entries()) {
            TypeKeys keys = describer().describe(entry.valueType());
            if (!(keys instanceof TypeKeys.Value value)
                    || value.reason() != TypeKeys.Value.Reason.ADAPTER) {
                continue;
            }
            Object writtenValue = written.get(entry.key());
            assertFalse(writtenValue instanceof UnmodifiableConfig,
                    "the key " + entry.key() + " holds a section, not a single value");
        }
    }

    private void assertEnumNames(Object sample) {
        TypeKeys.Section section = sectionOf(sample);
        Config written = write(sample);
        for (KeyEntry entry : section.entries()) {
            TypeKeys keys = describer().describe(entry.valueType());
            if (!(keys instanceof TypeKeys.EnumConstants constants)) {
                continue;
            }
            Object value = fieldValue(entry, sample);
            if (value == null) {
                continue;
            }
            assertEquals(constants.writtenNames().get(value), written.get(entry.key()),
                    "the written name of the key " + entry.key());
        }
    }

    private Config write(Object sample) {
        Config destination = newConfig();
        engineSerializer().serializeFields(sample, destination);
        return destination;
    }

    /**
     * @return an empty configuration that keeps the order of the keys, which the contract requires
     *         (K1): the dictionary of {@code Config.inMemory()} is hash ordered
     */
    private static Config newConfig() {
        return Config.of(LinkedHashMap::new, InMemoryFormat.defaultInstance());
    }

    private TypeKeys.Section sectionOf(Object sample) {
        TypeKeys keys = describer().describe(sample.getClass());
        assumeTrue(keys instanceof TypeKeys.Section,
                sample.getClass().getSimpleName() + " is not written as a section, but as a "
                        + keys.getClass().getSimpleName());
        return (TypeKeys.Section) keys;
    }

    private static List<String> writtenKeys(TypeKeys.Section section) {
        List<String> keys = new ArrayList<>();
        for (KeyEntry entry : section.entries()) {
            if (entry.writeSkip() != KeyEntry.Skip.ALWAYS) {
                keys.add(entry.key());
            }
        }
        return keys;
    }

    private static List<String> keysOf(UnmodifiableConfig config) {
        List<String> keys = new ArrayList<>();
        for (UnmodifiableConfig.Entry entry : config.entrySet()) {
            keys.add(entry.getKey());
        }
        return keys;
    }

    private static Object fieldValue(KeyEntry entry, Object instance) {
        Field field = entry.field();
        assertNotNull(field, "no field for the key " + entry.key());
        try {
            if (!field.canAccess(instance)) {
                field.setAccessible(true);
            }
            return field.get(instance);
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError("cannot read the field " + field, exception);
        }
    }
}
