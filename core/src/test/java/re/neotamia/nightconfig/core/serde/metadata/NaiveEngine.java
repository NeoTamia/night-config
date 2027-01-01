package re.neotamia.nightconfig.core.serde.metadata;

import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.NullObject;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.ConfigDeserializer;
import re.neotamia.nightconfig.core.serde.ConfigKeyDescriber;
import re.neotamia.nightconfig.core.serde.ConfigSerializer;
import re.neotamia.nightconfig.core.serde.KeyEntry;
import re.neotamia.nightconfig.core.serde.ReadPlan;
import re.neotamia.nightconfig.core.serde.SerdeMetadata;
import re.neotamia.nightconfig.core.serde.TypeKeys;
import re.neotamia.nightconfig.core.serde.WritePlan;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Supplier;

/**
 * A test engine that knows nothing of the annotations of the fork: it writes and reads the fields
 * of a section by reflection, under the keys of a {@link ConfigKeyDescriber}, and leaves the
 * comments, the default values and the assertions to the metadata layer, whose protocol it follows
 * (contract metadata-layer § 4). It only uses the public API of the layer.
 * <p>
 * It converts what the models of {@code SerdeMetadataTest} hold: strings, numbers, booleans,
 * enums, lists, sections and records. A key missing from the configuration leaves the field as the
 * constructor built it.
 */
public final class NaiveEngine implements ConfigSerializer, ConfigDeserializer {

    private final ConfigKeyDescriber describer;
    private final SerdeMetadata metadata;

    /**
     * @param describer the describer that gives the sections, the fields and their keys
     */
    public NaiveEngine(ConfigKeyDescriber describer) {
        this.describer = describer;
        this.metadata = SerdeMetadata.of(describer);
    }

    @Override
    public Object serialize(Object value,
                                      Supplier<? extends Config> configSupplier) {
        WritePlan plan = metadata.planWrite(value);
        Object written = write(value, configSupplier, plan, new ArrayList<>());
        if (written instanceof Config config) {
            plan.applyComments(config);
        }
        return written;
    }

    @Override
    public void serializeFields(Object source, Config destination) {
        WritePlan plan = metadata.planWrite(source);
        writeFields(source, destination, plan, new ArrayList<>());
        plan.applyComments(destination);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> T deserialize(Object configValue, Type targetType) {
        ReadPlan plan = metadata.planRead(configValue, targetType);
        Object read = read(configValue, targetType, plan, new ArrayList<>());
        plan.complete(read);
        return (T) read;
    }

    @Override
    public void deserializeFields(UnmodifiableConfig source, Object destination) {
        ReadPlan plan = metadata.planReadInto(source, destination);
        readFields(source, destination, plan, new ArrayList<>());
        plan.complete(destination);
    }

    // ====== write ======

    private Object write(Object value, Supplier<? extends Config> sections, WritePlan plan,
                         List<Object> path) {
        if (value == null || value instanceof String || value instanceof Number
                || value instanceof Boolean) {
            return value;
        }
        if (value instanceof Enum<?> constant) {
            return constant.name();
        }
        if (value instanceof Collection<?> collection) {
            List<Object> list = new ArrayList<>(collection.size());
            int index = 0;
            for (Object element : collection) {
                path.add(index++);
                list.add(write(element, sections, plan, path));
                path.remove(path.size() - 1);
            }
            return list;
        }
        Config section = sections.get();
        writeFields(value, section, plan, path);
        return section;
    }

    private void writeFields(Object source, Config destination, WritePlan plan,
                             List<Object> path) {
        TypeKeys.Section section = (TypeKeys.Section) describer.describe(source.getClass());
        for (KeyEntry entry : section.entries()) {
            if (entry.writeSkip() == KeyEntry.Skip.ALWAYS) {
                continue;
            }
            path.add(entry.key());
            Object value = plan.replaces(path) ? plan.replacement(path)
                    : get(entry.field(), source);
            destination.set(List.of(entry.key()),
                    write(value, destination::createSubConfig, plan, path));
            path.remove(path.size() - 1);
        }
    }

    // ====== read ======

    private Object read(Object raw, Type type, ReadPlan plan, List<Object> path) {
        if (raw == null || raw == NullObject.NULL_OBJECT) {
            return null;
        }
        Class<?> cls = rawClass(type);
        if (List.class.isAssignableFrom(cls)) {
            Type element = ((ParameterizedType) type).getActualTypeArguments()[0];
            List<Object> list = new ArrayList<>();
            int index = 0;
            for (Object value : (List<?>) raw) {
                path.add(index++);
                list.add(read(value, element, plan, path));
                path.remove(path.size() - 1);
            }
            return list;
        }
        if (cls.isEnum()) {
            for (Object constant : cls.getEnumConstants()) {
                if (((Enum<?>) constant).name().equals(raw)) {
                    return constant;
                }
            }
            throw new IllegalArgumentException("No constant " + raw + " in " + cls);
        }
        if (cls == int.class || cls == Integer.class) {
            return ((Number) raw).intValue();
        }
        if (cls == long.class || cls == Long.class) {
            return ((Number) raw).longValue();
        }
        if (cls == double.class || cls == Double.class) {
            return ((Number) raw).doubleValue();
        }
        if (!(raw instanceof UnmodifiableConfig config)) {
            return raw;
        }
        if (cls.isRecord()) {
            return readRecord(config, cls, plan, path);
        }
        Object instance = newInstance(cls);
        readFields(config, instance, plan, path);
        return instance;
    }

    private void readFields(UnmodifiableConfig source, Object destination, ReadPlan plan,
                            List<Object> path) {
        TypeKeys.Section section = (TypeKeys.Section) describer.describe(destination.getClass());
        for (KeyEntry entry : section.entries()) {
            if (entry.readSkip() == KeyEntry.Skip.ALWAYS) {
                continue;
            }
            String key = presentKey(source, entry);
            if (key == null) {
                continue;
            }
            path.add(key);
            if (!plan.omits(path)) {
                set(entry.field(), destination,
                        read(source.getRaw(List.of(key)), entry.valueType(), plan, path));
            }
            path.remove(path.size() - 1);
        }
    }

    private Object readRecord(UnmodifiableConfig source, Class<?> cls, ReadPlan plan,
                              List<Object> path) {
        TypeKeys.Section section = (TypeKeys.Section) describer.describe(cls);
        List<KeyEntry> entries = section.entries();
        Object[] values = new Object[entries.size()];
        Class<?>[] types = new Class<?>[entries.size()];
        for (int i = 0; i < entries.size(); i++) {
            KeyEntry entry = entries.get(i);
            types[i] = rawClass(entry.valueType());
            String key = presentKey(source, entry);
            if (key != null) {
                path.add(key);
                if (!plan.omits(path)) {
                    values[i] = read(source.getRaw(List.of(key)), entry.valueType(), plan, path);
                }
                path.remove(path.size() - 1);
            }
            if (values[i] == null && types[i].isPrimitive()) {
                values[i] = 0;
            }
        }
        try {
            Constructor<?> constructor = cls.getDeclaredConstructor(types);
            constructor.setAccessible(true);
            return constructor.newInstance(values);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * @return the key of the entry if present, otherwise its first alternate key present, or null
     */
    private static String presentKey(UnmodifiableConfig source, KeyEntry entry) {
        if (source.contains(List.of(entry.key()))) {
            return entry.key();
        }
        for (String alternate : entry.alternateKeys()) {
            if (source.contains(List.of(alternate))) {
                return alternate;
            }
        }
        return null;
    }

    // ====== reflection ======

    private static Class<?> rawClass(Type type) {
        if (type instanceof Class<?> cls) {
            return cls;
        }
        return (Class<?>) ((ParameterizedType) type).getRawType();
    }

    private static Object newInstance(Class<?> cls) {
        try {
            Constructor<?> constructor = cls.getDeclaredConstructor();
            constructor.setAccessible(true);
            return constructor.newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Object get(Field field, Object instance) {
        try {
            field.setAccessible(true);
            return field.get(instance);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void set(Field field, Object instance, Object value) {
        try {
            field.setAccessible(true);
            field.set(instance, value);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }
}
