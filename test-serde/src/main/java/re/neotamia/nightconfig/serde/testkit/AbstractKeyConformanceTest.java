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
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The conformance of the key access of an engine with its conversion (contract key-access K3,
 * FR-023, SC-004): each answer of the describer is confronted with what the engine actually writes
 * and reads, on the models of the equivalence suite and on the samples the engine adds.
 * <p>
 * The suite is an abstract class: an engine module extends it with its engine and its describer,
 * and adds the samples that only its engine can express (renames, alternate names, exclusions,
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
     * Instances specific to the engine under test: renames, alternate names, exclusions, types
     * taken by an adapter.
     *
     * @return the extra samples, empty by default
     */
    protected List<Object> extraSamples() {
        return List.of();
    }

    /**
     * The samples of the suite the configuration of the engine applies to. An engine whose
     * configuration names or excludes fields by their own name cannot use the models of the suite,
     * whose fields it would rename or exclude: it overrides this method with the models it can
     * express.
     *
     * @return the models of the equivalence suite, by default
     */
    protected List<Object> models() {
        return Models.all();
    }

    /**
     * Whether the shape check applies to a key. An engine whose field carries its own adapter
     * overrides this: the type of such a field is described as the engine writes it elsewhere,
     * while the key holds the single value of the adapter of the field.
     * <p>
     * A single value is also checked against the collections, so an engine whose adapter of the
     * developer writes an array or a list answers false here for the fields it cannot promise, and
     * the other concerns keep checking the key.
     *
     * @param entry a key of a sample
     * @return true, by default
     */
    protected boolean hasShapeOfItsType(KeyEntry entry) {
        return true;
    }

    private List<Object> samples() {
        return Stream.concat(models().stream(), extraSamples().stream()).toList();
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
            tests.add(DynamicTest.dynamicTest(name + " writes the shape it describes",
                    () -> assertTopLevelShape(sample)));
            tests.add(DynamicTest.dynamicTest(name + " writes the described keys",
                    () -> assertWrittenKeys(sample)));
            tests.add(DynamicTest.dynamicTest(name + " accepts the alternate keys",
                    () -> assertAlternateKeys(sample)));
            tests.add(DynamicTest.dynamicTest(name + " does not read a skipped key",
                    () -> assertSkippedKeyIsNotRead(sample)));
            tests.add(DynamicTest.dynamicTest(name + " reads a key it does not skip",
                    () -> assertReadKeyIsRead(sample)));
            tests.add(DynamicTest.dynamicTest(name + " writes each key in the shape it describes",
                    () -> assertShapeOfEachValue(sample)));
            tests.add(DynamicTest.dynamicTest(name + " writes an opaque value as a single value",
                    () -> assertAdapterIsSingleValue(sample)));
            tests.add(DynamicTest.dynamicTest(name + " writes a constant under its described name",
                    () -> assertEnumNames(sample)));
            tests.add(DynamicTest.dynamicTest(name + " keeps the static fields of its class",
                    () -> assertStaticFieldsAreKept(sample)));
        }
        return tests;
    }

    /**
     * The description of a class must agree with the shape the serializer writes for it: a section
     * is a configuration, a constant its written name, a single value neither. A description that
     * disagrees fails here instead of aborting the conversion checks with an assumption (code
     * review of the PR, comment 5091409380).
     *
     * @param sample a sample of the suite
     */
    private void assertTopLevelShape(Object sample) {
        TypeKeys keys = describer().describe(sample.getClass());
        Object written = engineSerializer().serialize(sample,
                () -> InMemoryFormat.defaultInstance().createConfig());
        String subject = sample.getClass().getSimpleName() + " is described as "
                + keys.getClass().getSimpleName();
        if (keys instanceof TypeKeys.Section) {
            assertInstanceOf(UnmodifiableConfig.class, written,
                    subject + " and written as a section");
        } else if (keys instanceof TypeKeys.EnumConstants constants) {
            assertEquals(constants.writtenNames().get(sample), written,
                    subject + " and written as the name of a constant");
        } else if (keys instanceof TypeKeys.Value described) {
            if (described.reason() == TypeKeys.Value.Reason.MAP) {
                assertInstanceOf(UnmodifiableConfig.class, written,
                        subject + " and written as a dictionary");
            } else if (described.reason() == TypeKeys.Value.Reason.COLLECTION) {
                assertInstanceOf(List.class, written, subject + " and written as a collection");
            } else {
                assertFalse(written instanceof UnmodifiableConfig,
                        subject + " and written as a single value, not as a section");
            }
        }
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
            if (entry.readSkip() == KeyEntry.Skip.ALWAYS) {
                // a key the read never fills cannot be filled by its alternate name either: the
                // destination keeps the value of its constructor (comment 5092373587)
                continue;
            }
            for (String alternate : entry.alternateKeys()) {
                Config source = newConfig();
                source.set(List.of(alternate), written.get(List.of(entry.key())));
                Object destination = Models.blank(sample.getClass());
                derange(entry, destination, sample);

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
            source.set(List.of(entry.key()), written.get(List.of(entry.key())));
            Object destination = Models.blank(sample.getClass());
            Object before = fieldValue(entry, destination);

            engineDeserializer().deserializeFields(source, destination);

            assertEquals(before, fieldValue(entry, destination),
                    "the field " + entry.javaName() + " is skipped on read");
        }
    }

    /**
     * The converse of {@link #assertSkippedKeyIsNotRead}: a key the description does not skip on
     * read is read, and gives the value of the sample back. The whole sample is read, since an
     * engine may require a key that it always reads (the default engine refuses a missing entry).
     */
    private void assertReadKeyIsRead(Object sample) {
        TypeKeys.Section section = sectionOf(sample);
        Config written = write(sample);
        Object destination;
        if (sample.getClass().isRecord()) {
            // a record has no no-argument constructor: it is read as a whole, by its components
            destination = engineDeserializer().deserialize(written, sample.getClass());
        } else {
            destination = Models.blank(sample.getClass());
            for (KeyEntry entry : section.entries()) {
                if (entry.readSkip() == KeyEntry.Skip.NEVER
                        && entry.writeSkip() != KeyEntry.Skip.ALWAYS) {
                    derange(entry, destination, sample);
                }
            }
            engineDeserializer().deserializeFields(written, destination);
        }

        for (KeyEntry entry : section.entries()) {
            if (entry.readSkip() != KeyEntry.Skip.NEVER
                    || entry.writeSkip() == KeyEntry.Skip.ALWAYS) {
                continue;
            }
            assertEquals(fieldValue(entry, sample), fieldValue(entry, destination),
                    "the field " + entry.javaName() + " read under the key " + entry.key());
        }
    }

    /**
     * Each key is written in the shape its type is described with: a section is a configuration, a
     * collection a list, a dictionary a configuration, and a single value neither of them.
     */
    private void assertShapeOfEachValue(Object sample) {
        TypeKeys.Section section = sectionOf(sample);
        Config written = write(sample);
        for (KeyEntry entry : section.entries()) {
            Object value = written.get(List.of(entry.key()));
            if (value == null || !hasShapeOfItsType(entry)) {
                continue;
            }
            TypeKeys keys = describer().describe(entry.valueType());
            String subject = "the key " + entry.key();
            if (keys instanceof TypeKeys.Section) {
                assertInstanceOf(UnmodifiableConfig.class, value, subject + " holds a section");
            } else if (keys instanceof TypeKeys.EnumConstants) {
                assertFalse(value instanceof UnmodifiableConfig,
                        subject + " holds the name of a constant, not a section");
            } else if (keys instanceof TypeKeys.Value described) {
                switch (described.reason()) {
                    case SCALAR, ADAPTER -> {
                        assertFalse(value instanceof UnmodifiableConfig,
                                subject + " holds a single value, not a section");
                        assertFalse(value instanceof List,
                                subject + " holds a single value, not a collection");
                    }
                    case COLLECTION -> assertInstanceOf(List.class, value,
                            subject + " holds a collection");
                    case MAP -> assertInstanceOf(UnmodifiableConfig.class, value,
                            subject + " holds a dictionary");
                }
            }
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
            Object writtenValue = written.get(List.of(entry.key()));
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
            if (value == null || !written.contains(List.of(entry.key()))) {
                // a key the sample does not write has no written name to compare: the written-key
                // check of the suite is the one that reports an omission it disagrees with
                continue;
            }
            assertEquals(constants.writtenNames().get(value), written.get(List.of(entry.key())),
                    "the written name of the key " + entry.key());
        }
    }

    /**
     * The description must not write into the class it describes: an engine that observes the keys
     * by reading one of them into the object would assign the static fields of the class, which a
     * description is not allowed to touch (rule K7).
     */
    private void assertStaticFieldsAreKept(Object sample) {
        Map<Field, Object> before = staticFieldsOf(sample.getClass());
        describer().describe(sample.getClass());
        for (Map.Entry<Field, Object> expected : before.entrySet()) {
            assertEquals(expected.getValue(), staticValue(expected.getKey()),
                    "the description wrote into the static field " + expected.getKey().getName()
                            + " of " + sample.getClass().getSimpleName());
        }
    }

    private static Map<Field, Object> staticFieldsOf(Class<?> type) {
        Map<Field, Object> values = new LinkedHashMap<>();
        for (Class<?> current = type; current != null && current != Object.class;
             current = current.getSuperclass()) {
            for (Field field : current.getDeclaredFields()) {
                int modifiers = field.getModifiers();
                if (field.isSynthetic() || !Modifier.isStatic(modifiers)) {
                    continue;
                }
                values.put(field, staticValue(field));
            }
        }
        return values;
    }

    private static Object staticValue(Field field) {
        try {
            if (!field.canAccess(null)) {
                field.setAccessible(true);
            }
            return field.get(null);
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError("cannot read the static field " + field, exception);
        }
    }

    private Config write(Object sample) {
        Config destination = newConfig();
        engineSerializer().serializeFields(sample, destination);
        return destination;
    }

    /**
     * @return an empty configuration that keeps the order of the keys, which the contract requires
     *         (K1). The dictionary is explicit so that the suite does not depend on
     *         {@code nightconfig.preserveInsertionOrder}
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

    /**
     * Starts the field of a key at a value a read must replace: a reference field becomes null, a
     * primitive leaves its blank value, so an engine that ignores the key cannot pass by reading
     * the value the sample already had (code review of the PR, comment 5091409364).
     *
     * @param entry       the key whose field is reset
     * @param destination the instance the suite reads into
     * @param sample      the sample the read must give back
     */
    private static void derange(KeyEntry entry, Object destination, Object sample) {
        Field field = entry.field();
        assertNotNull(field, "no field for the key " + entry.key());
        if (Modifier.isStatic(field.getModifiers())) {
            return;
        }
        Class<?> type = field.getType();
        Object value;
        if (!type.isPrimitive()) {
            value = null;
        } else if (type == boolean.class) {
            value = !((Boolean) fieldValue(entry, sample));
        } else if (type == char.class) {
            value = ((Character) fieldValue(entry, sample)) == 0 ? 'x' : (char) 0;
        } else if (type == int.class || type == long.class || type == float.class
                || type == double.class) {
            value = ((Number) fieldValue(entry, sample)).doubleValue() == 0 ? 1 : 0;
        } else {
            // a narrow primitive: its blank value is the only portable distinct one
            return;
        }
        try {
            if (!field.canAccess(destination)) {
                field.setAccessible(true);
            }
            field.set(destination, value);
        } catch (ReflectiveOperationException | RuntimeException exception) {
            throw new AssertionError("cannot reset the field " + field, exception);
        }
    }

    private static Object fieldValue(KeyEntry entry, Object instance) {
        Field field = entry.field();
        assertNotNull(field, "no field for the key " + entry.key());
        // a static field is a key of a configuration that keeps it: it belongs to the class
        Object target = Modifier.isStatic(field.getModifiers()) ? null : instance;
        try {
            if (!field.canAccess(target)) {
                field.setAccessible(true);
            }
            return field.get(target);
        } catch (ReflectiveOperationException exception) {
            throw new AssertionError("cannot read the field " + field, exception);
        }
    }
}
