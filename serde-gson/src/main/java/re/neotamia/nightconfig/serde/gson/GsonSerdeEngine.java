package re.neotamia.nightconfig.serde.gson;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonIOException;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.google.gson.JsonSyntaxException;
import com.google.gson.TypeAdapter;
import com.google.gson.TypeAdapterFactory;
import com.google.gson.annotations.SerializedName;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableCommentedConfig;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.ConfigDeserializer;
import re.neotamia.nightconfig.core.serde.ConfigKeyDescriber;
import re.neotamia.nightconfig.core.serde.ConfigSerializer;
import re.neotamia.nightconfig.core.serde.KeyEntry;
import re.neotamia.nightconfig.core.serde.NamingStrategy;
import re.neotamia.nightconfig.core.serde.ReadPlan;
import re.neotamia.nightconfig.core.serde.SerdeContext;
import re.neotamia.nightconfig.core.serde.SerdeException;
import re.neotamia.nightconfig.core.serde.SerdeMetadata;
import re.neotamia.nightconfig.core.serde.TypeKeys;
import re.neotamia.nightconfig.core.serde.WritePlan;

import java.io.IOException;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * A conversion engine backed by a Gson instance configured by the developer.
 * <p>
 * The engine converts through the {@link JsonElement} tree, so that the annotations and the
 * adapters of Gson are used in both directions: writing an object into a configuration and reading
 * it back go through the same rules as {@code Gson.toJsonTree} and {@code Gson.fromJson}.
 *
 * <h2>Usage</h2>
 *
 * <pre>{@code
 * GsonSerdeEngine engine = GsonSerdeEngine.of(new Gson());
 * config.setSerdeContext(engine.serdeContext());
 * config.setTyped("spawn", new Location(world, x, y, z));
 * Location spawn = config.getTyped("spawn", Location.class);
 * }</pre>
 *
 * <h2>Construction and Gson version</h2>
 * <p>
 * The engine never uses the supplied instance directly: it derives its own instance with
 * {@link Gson#newBuilder()}, which takes over every setting of the supplied one, so that an
 * instance of the developer is never modified. Gson is not a dependency of the module, it is
 * provided by the environment (Minecraft, server); the module is compiled against Gson 2.10.1 and
 * tested against 2.10.1 and 2.15.0, the bounds of the supported range.
 *
 * <h2>Settings imposed on the derived instance</h2>
 * <ul>
 * <li>null fields are written ({@code serializeNulls}), so that a {@code null} field produces the
 * same entry as with the default engine (FR-013);</li>
 * <li>numbers keep their Java type, and a lossy conversion towards an integer is refused
 * ({@link ExactNumberStrategy}, {@link IntegralNumbers}, FR-014);</li>
 * <li>enums are strict: an unknown name is an error that lists the accepted names
 * ({@link StrictEnums}, FR-015);</li>
 * <li>Gson does not construct an object through {@code Unsafe}: a class without a usable
 * no-argument constructor, and without an {@code InstanceCreator}, is refused instead of being
 * partially built (FR-017, rule D1).</li>
 * </ul>
 * <p>
 * The output options of the supplied instance (indentation, HTML escaping) have no effect: the text
 * of the file is written by the format of the fork.
 *
 * <h2>Errors</h2>
 * <p>
 * Every conversion error is a {@link SerdeException} whose cause is the Gson exception and whose
 * {@link SerdeException#getConfigPath()} is the path of the value in question, in configuration
 * keys and list indexes.
 */
public final class GsonSerdeEngine
        implements ConfigSerializer, ConfigDeserializer, ConfigKeyDescriber {

    private final Gson gson;
    private final GsonRegisteredAdapters registeredAdapters;
    private final JsonTreeConverter.Enums enums;
    private final JsonTreeConverter converter;
    /** The metadata layer of the fork, which finds the sections with this engine (G7). */
    private final SerdeMetadata metadata;
    private final GsonKeyDescriber keyDescriber;
    private final GsonErrorLocator locator;
    private final ExistingInstanceReader existingInstances;
    private final ConcurrentHashMap<Type, TypeKeys> keys = new ConcurrentHashMap<>();
    /** The fields each class binds on read, observed once: they decide a key two fields share. */
    private final ConcurrentHashMap<Class<?>, Set<Field>> bound = new ConcurrentHashMap<>();
    private final Map<Type, Boolean> opaqueTypes = new ConcurrentHashMap<>();

    /** The members of a read, which the conversion asks at every level of the tree. */
    private final UntypedValues.Members members = new UntypedValues.Members() {

        @Override
        public boolean isOpaque(@NotNull Type type) {
            return opaqueTypes.computeIfAbsent(type, key ->
                    registeredAdapters.ownsRead(gson, key));
        }

        @Override
        public @Nullable Map<Field, JsonElement> fieldsOf(@Nullable JsonElement member,
                                                          @NotNull Type type) {
            return readFields(member, type);
        }

        @Override
        public @Nullable Object readKeyAsGson(@NotNull String name, @NotNull Type keyType) {
            return GsonSerdeEngine.this.readKeyAsGson(name, keyType);
        }
    };
    /**
     * Whether the instance of Gson writes a dictionary as pairs of key and value, which
     * {@code enableComplexMapKeySerialization()} turns on: a simple key is written with its text,
     * whatever its adapter writes.
     */
    private final boolean complexMapKeys;

    /** The types the describer refuses: the fallback of a read is decided once per type. */
    private final Set<Type> unreadable = ConcurrentHashMap.newKeySet();

    /** The reason the describer gave for each type of {@link #unreadable}. */
    private final Map<Type, String> refusals = new ConcurrentHashMap<>();

    /**
     * The sections the metadata layer walks for the types of {@link #unreadable}: the fields Gson
     * binds, once found without annotation of the fork (rule M9, G7).
     */
    private final Map<Type, TypeKeys.Section> undescribed = new ConcurrentHashMap<>();

    private GsonSerdeEngine(@NotNull Gson supplied) {
        this(supplied, new GsonRegisteredAdapters(supplied));
    }

    GsonSerdeEngine(@NotNull Gson supplied, @NotNull GsonRegisteredAdapters registeredAdapters) {
        // a configuration is written by the engine itself, as the section it is, so the adapters of
        // the derived instance need the converter, which needs the instance: the adapter holds it
        // once both exist
        this.registeredAdapters = registeredAdapters;
        ConfigAdapters configAdapters = new ConfigAdapters(registeredAdapters);
        this.gson = derive(supplied, configAdapters);
        this.complexMapKeys = writesAdapterKeys(gson);
        // an enum value of the configuration is written as Gson writes the constant, so that a
        // @SerializedName is used and the read of the tree is the read of Gson
        this.enums = constant -> gson.toJsonTree(constant, constant.getDeclaringClass());
        this.converter = new JsonTreeConverter(enums);
        configAdapters.converter(converter);
        this.keyDescriber = new GsonKeyDescriber(gson);
        // one locator per engine: it describes through the cache of the engine, and keeps one
        // default Gson for the comparisons of adapters
        this.locator = new GsonErrorLocator(gson, this);
        // one reader per engine: it builds the instance of Gson it needs for a class once, and
        // keeps it, since a read of a file fills many objects of the same classes
        this.existingInstances = new ExistingInstanceReader(gson);
        this.metadata = SerdeMetadata.of(this::describeForMetadata);
    }

    /**
     * Describes the keys Gson writes and reads for a type (contract key-access K1 to K3).
     * <p>
     * The description is computed once per type and kept: the derived instance is immutable, so the
     * answer cannot age (rule K7). The cost of a first call is the cost of the probe, which builds
     * a
     * fresh instance and writes it, then reads one key at a time.
     *
     * @param type the type to describe, generic parameters included
     * @return how Gson writes values of this type
     * @throws SerdeException if Gson cannot describe the type key by key: a class it cannot
     *                        instantiate for the probe, or a constructor that refuses the default
     *                        values (rule K5)
     */
    @Override
    public @NotNull TypeKeys describe(@NotNull Type type) {
        Objects.requireNonNull(type, "type");
        return keys.computeIfAbsent(type, keyDescriber::describe);
    }

    /**
     * Creates an engine for this Gson instance, without naming bridge.
     *
     * @param gson the instance configured by the developer, never modified
     * @return an engine that converts with this instance
     * @throws NullPointerException if {@code gson} is null
     */
    public static @NotNull GsonSerdeEngine of(@NotNull Gson gson) {
        return builder(gson).build();
    }

    /**
     * Creates a builder for an engine backed by this Gson instance.
     *
     * @param gson the instance configured by the developer, never modified
     * @return a new builder
     * @throws NullPointerException if {@code gson} is null
     */
    public static @NotNull Builder builder(@NotNull Gson gson) {
        return new Builder(gson);
    }

    /**
     * Creates a new conversion context that reads and writes with this engine.
     *
     * @return a new {@link SerdeContext}, attached with
     *         {@link Config#setSerdeContext(SerdeContext)}
     */
    public @NotNull SerdeContext serdeContext() {
        return new SerdeContext(this, this);
    }

    @Override
    public @Nullable Object serialize(@Nullable Object value,
                                      @NotNull Supplier<? extends Config> configSupplier) {
        if (value == null) {
            return null;
        }
        // the metadata of the fork is resolved before the conversion: an assertion that fails
        // leaves nothing written (metadata-layer § 4)
        WritePlan plan = metadata.planWrite(value);
        JsonElement tree = toTree(value);
        Object written = writeConverter(plan, value)
                .toConfigValue(tree, configSupplier, new ArrayList<>());
        // also for a value that is not a configuration (a list of sections): the constraints that wait for the keys written are decided here (M10)
        plan.applyComments(written);
        return written;
    }

    @Override
    public void serializeFields(@NotNull Object source, @NotNull Config destination) {
        WritePlan plan = metadata.planWrite(source, destination);
        JsonElement tree = toTree(source);
        if (!(tree instanceof JsonObject object)) {
            throw new SerdeException(source.getClass().getName()
                    + " is written as a single value by Gson, not as a section: it cannot be"
                    + " written as the fields of a configuration");
        }
        writeConverter(plan, source).writeMembers(object, destination, new ArrayList<>());
        plan.applyComments(destination);
    }

    @Override
    public <T> T deserialize(@NotNull Object configValue, @NotNull Type targetType) {
        // an entry a default value replaces is left out of the tree: Gson never converts it
        ReadPlan plan = metadata.planRead(configValue, targetType);
        JsonElement tree = readConverter(plan).toTree(configValue, new ArrayList<>());
        try {
            // only the fields the read fills are converted: a value the constructor of the type
            // built for a key the configuration does not carry is not one Gson read (E14)
            @SuppressWarnings("unchecked")
            T read = (T) UntypedValues.toConfigValues(gson.fromJson(tree, targetType), targetType,
                    Set.of(), tree, members);
            if (read != null) {
                plan.complete(read);
            }
            return read;
        } catch (SerdeException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw conversionError("read " + targetType.getTypeName(), exception,
                    locator.forRead(tree, targetType));
        }
    }

    @Override
    public void deserializeFields(@NotNull UnmodifiableConfig source, @NotNull Object destination) {
        ReadPlan plan = metadata.planReadInto(source, destination);
        JsonElement tree = readConverter(plan).toTree(source, new ArrayList<>());
        try {
            // the read fills the fields whose key is in the tree, and leaves the others alone: the
            // containers of the fields it may fill hold the values of the developer, not those of
            // Gson, so they are recorded before the read and kept (E14)
            Map<Field, JsonElement> readFields = readFields(tree, destination.getClass());
            // a class the describer refuses has no known fields: no container is known to be
            // outside the read either, so every container of the destination is kept
            // (code review of the PR, comment 5091409309)
            Set<Object> kept = UntypedValues.containersOfTheRead(destination,
                    readFields == null ? null : readFields.keySet());
            existingInstances.readInto(tree, destination);
            UntypedValues.toConfigValues(destination, destination.getClass(), kept, tree,
                    members);
            plan.complete(destination);
        } catch (SerdeException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw conversionError("read into an existing " + destination.getClass().getName(),
                    exception, locator.forRead(tree, destination.getClass()));
        }
    }

    @Override
    public <R extends Record> R deserializeToRecord(@NotNull UnmodifiableConfig source,
                                                    @NotNull Class<R> recordClass) {
        if (!recordClass.isRecord()) {
            throw new IllegalArgumentException("Argument recordClass = " + recordClass
                    + " is not the class of a record!");
        }
        return deserialize(source, recordClass);
    }

    /**
     * @param plan the plan of the write
     * @param root the value written, at the root of the conversion
     * @return a converter that writes the default values of the plan in place of the members
     */
    private JsonTreeConverter writeConverter(@NotNull WritePlan plan, @NotNull Object root) {
        return new JsonTreeConverter(new JsonTreeConverter.Decisions() {
            @Override
            public @Nullable JsonElement replacementTree(List<Object> path) {
                if (!plan.replaces(path)) {
                    return null;
                }
                Object replacement = plan.replacement(path);
                if (replacement == null) {
                    return JsonNull.INSTANCE;
                }
                // the default value is written as Gson writes a value of the declared type of the
                // field, which is the adapter the field itself would be written with
                Type declared = declaredTypeAt(root, path, plan, replacement);
                try {
                    return gson.toJsonTree(replacement, declared);
                } catch (SerdeException exception) {
                    throw exception;
                } catch (RuntimeException exception) {
                    throw conversionError("write the default value of " + JsonTreeConverter
                            .render(path), exception, List.copyOf(path));
                }
            }
        }, enums);
    }

    /**
     * @param plan the plan of the read
     * @return a converter that leaves the entries the plan omits out of the tree
     */
    private JsonTreeConverter readConverter(@NotNull ReadPlan plan) {
        return new JsonTreeConverter(new JsonTreeConverter.Decisions() {
            @Override
            public boolean omits(List<Object> path) {
                return plan.omits(path);
            }
        }, enums);
    }

    /**
     * The declared type of the field a default value replaces: the path is followed from the value
     * written, through the values of the fields, the default values of the plan, the elements of
     * the lists and the values of the dictionaries, to the section that holds the field.
     *
     * @param root        the value written
     * @param path        the path of the field
     * @param plan        the plan of the write
     * @param replacement the default value
     * @return the declared type of the field, or the class of the default value when the path
     *         cannot be followed
     */
    private Type declaredTypeAt(Object root, List<Object> path, WritePlan plan,
                                Object replacement) {
        Object parent = root;
        for (int i = 0; i < path.size() - 1 && parent != null; i++) {
            List<Object> prefix = path.subList(0, i + 1);
            parent = plan.replaces(prefix) ? plan.replacement(prefix)
                    : childOf(parent, path.get(i));
        }
        if (parent != null) {
            KeyEntry entry = entryOf(parent.getClass(), path.get(path.size() - 1));
            if (entry != null) {
                return entry.valueType();
            }
        }
        return replacement.getClass();
    }

    private @Nullable Object childOf(Object parent, Object step) {
        if (step instanceof Integer index) {
            if (parent instanceof List<?> list) {
                return index < list.size() ? list.get(index) : null;
            }
            if (parent.getClass().isArray()) {
                return index < Array.getLength(parent)
                        ? Array.get(parent, index) : null;
            }
            if (parent instanceof Iterable<?> iterable) {
                int position = 0;
                for (Object element : iterable) {
                    if (position++ == index) {
                        return element;
                    }
                }
            }
            return null;
        }
        if (parent instanceof Map<?, ?> map) {
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (String.valueOf(entry.getKey()).equals(step)) {
                    return entry.getValue();
                }
            }
            return null;
        }
        KeyEntry entry = entryOf(parent.getClass(), step);
        if (entry == null || entry.field() == null) {
            return null;
        }
        try {
            Field field = entry.field();
            field.setAccessible(true);
            return field.get(parent);
        } catch (ReflectiveOperationException | RuntimeException exception) {
            return null;
        }
    }

    private @Nullable KeyEntry entryOf(Class<?> owner, Object key) {
        TypeKeys description;
        try {
            description = describe(owner);
        } catch (RuntimeException exception) {
            return null;
        }
        if (description instanceof TypeKeys.Section section) {
            for (KeyEntry entry : section.entries()) {
                if (entry.key().equals(key) && entry.field() != null
                        && entry.writeSkip() != KeyEntry.Skip.ALWAYS) {
                    return entry;
                }
            }
        }
        return null;
    }

    /**
     * The fields of a type that a member of the tree fills: the members the description of the
     * type binds on read whose key, or one of whose alternate names, is a key of that member
     * (E14). The description decides, so every exclusion of the supplied instance is honoured: a
     * transient field that a {@code @SerializedName} of another field shadows, a static field the
     * exclusions keep, and an alternate name of the naming strategy are all read as Gson reads
     * them. The members of a read are computed level by level, this way, so an object Gson built
     * for a section of the file keeps the defaults of its constructor.
     *
     * @param member the member of the tree a value comes from, or null when it comes from none
     * @param type   the type the member is read into, generic parameters included
     * @return the member of the tree that fills each field, by java name, or null when the fields
     *         cannot be decided, in which case every field the conversion can convert is followed
     */
    private @Nullable Map<Field, JsonElement> readFields(@Nullable JsonElement member,
                                                         @NotNull Type type) {
        if (member == null) {
            return null;
        }
        if (!(member instanceof JsonObject object)) {
            // a single value fills no field of an object
            return Map.of();
        }
        TypeKeys description;
        if (unreadable.contains(type)) {
            return null;
        }
        try {
            description = describe(type);
        } catch (DefaultEngineAnnotations.Refusal refusal) {
            // an annotation Gson does not apply is not a limit of the probe: the type is never
            // kept as unreadable, so that the metadata layer still raises it (review of phase 5)
            return null;
        } catch (RuntimeException exception) {
            // a class the describer refuses (rule K5): its keys are unknown, so the conversion
            // follows every field it can convert, and the refusal is kept for the next reads
            refuse(type, exception);
            return null;
        }
        if (!(description instanceof TypeKeys.Section)) {
            // a class written as a single value has no members to name: the conversion follows
            // every field it can convert, which is what a factory that leaves the fields to Gson
            // needs
            return null;
        }
        Set<Field> boundFields = boundFieldsOf(TypeToken.get(type).getRawType());
        Map<Field, JsonElement> fields = new HashMap<>();
        for (Map.Entry<String, JsonElement> entry : object.entrySet()) {
            for (KeyEntry key : GsonFields.readEntries(description, entry.getKey(),
                    boundFields)) {
                fields.put(key.field(), entry.getValue());
            }
        }
        return fields;
    }

    /**
     * The description the metadata layer walks. A refusal of an annotation of the default engine
     * is surfaced, so that every conversion raises it (contract engine-modules § 4). Any other
     * refusal of the describer (a class the probe cannot instantiate, an adapter Gson cannot
     * build) gives the section of the fields Gson binds ({@link UndescribedSections}): an
     * annotation of the fork on one of them is refused, never skipped in silence (rule M9, G7),
     * and the layer follows their values, so the sections below the type get their metadata. The
     * conversion goes on with Gson, which raises its own error, at its own path, if it cannot
     * convert the type. The refusal of the describer is kept, so a type is probed once, and so is
     * a section found without annotation of the fork.
     *
     * @param type a type the layer walks
     * @return its description, the section of its bound fields when the describer refuses it, or
     *         an opaque value for a type whose fields are not those of a file
     * @throws SerdeException if a field of the type, or of a type below it, carries an annotation
     *                        of the fork that the engine cannot apply
     */
    private @NotNull TypeKeys describeForMetadata(@NotNull Type type) {
        if (!unreadable.contains(type)) {
            try {
                return describe(type);
            } catch (DefaultEngineAnnotations.Refusal refusal) {
                throw refusal;
            } catch (RuntimeException exception) {
                refuse(type, exception);
            }
        }
        TypeKeys.Section known = undescribed.get(type);
        if (known != null) {
            return known;
        }
        TypeKeys.Section section = UndescribedSections.sectionOf(gson, type,
                refusals.getOrDefault(type, "the describer of Gson refuses it"));
        if (section == null) {
            return new TypeKeys.Value(type, TypeKeys.Value.Reason.ADAPTER);
        }
        // only a section without annotation of the fork is kept: a refusal is raised again by
        // every conversion
        undescribed.putIfAbsent(type, section);
        return section;
    }

    /**
     * Keeps the refusal of the describer for a type, so that it is probed once and its reason is
     * given by the messages of the metadata layer.
     */
    private void refuse(@NotNull Type type, @NotNull RuntimeException exception) {
        refusals.putIfAbsent(type, String.valueOf(exception.getMessage()));
        unreadable.add(type);
    }

    /**
     * @param raw a class
     * @return the description of that class, from the cache of the engine
     * @throws SerdeException if Gson cannot describe the class key by key
     */
    @NotNull TypeKeys describeForLocator(@NotNull Class<?> raw) {
        return describe(raw);
    }

    /**
     * The entries a read of this type binds a key as, the field Gson binds first: the describer
     * says which key reads which field, and the bindings of the instance tell two fields of the
     * same key apart (contract key-access K1, rule K7).
     *
     * @param type the type the tree is read into, generic parameters included
     * @param key  a key of the tree
     * @return the entries the read binds the key as, empty when it binds none
     */
    @NotNull List<KeyEntry> readEntriesFor(@NotNull Type type, @NotNull String key) {
        TypeKeys description;
        try {
            description = describe(type);
        } catch (RuntimeException exception) {
            return List.of();
        }
        return GsonFields.readEntries(description, key,
                boundFieldsOf(TypeToken.get(type).getRawType()));
    }

    /**
     * @param key     a key of a dictionary of the developer
     * @param keyType the declared type of the keys of that dictionary
     * @return the name the configuration gives that key, which is the name Gson writes when the
     *         adapter of the key type writes a single value
     */
    @SuppressWarnings("unchecked")
    @NotNull String writtenKey(@NotNull Object key, @NotNull Type keyType) {
        if (!complexMapKeys) {
            // Gson writes a simple key with the text of the key, which is the name of an enum
            // constant and not its @SerializedName (code review of the PR, comment 5091600239)
            return String.valueOf(key);
        }
        try {
            TypeAdapter<Object> adapter =
                    (TypeAdapter<Object>) gson.getAdapter(TypeToken.get(keyType));
            JsonElement tree = adapter.toJsonTree(key);
            return tree != null && tree.isJsonPrimitive()
                    ? tree.getAsString() : String.valueOf(key);
        } catch (RuntimeException exception) {
            // a key the adapter cannot write is named by its text
            return String.valueOf(key);
        }
    }

    /**
     * @param type a class
     * @return the fields a read binds, observed once per class
     */
    @NotNull Set<Field> boundFieldsOf(@NotNull Class<?> type) {
        return bound.computeIfAbsent(type, key -> GsonFields.boundFields(gson, key));
    }

    /**
     * Reads the key of a name of the tree with the adapter of the declared type, which is how Gson
     * reads a key: an enum under its {@code @SerializedName}, a number under any text the
     * configuration gave it.
     *
     * @param name    a key of the tree
     * @param keyType the declared type of the keys of the dictionary
     * @return the key Gson reads, or null when it cannot read it
     */
    @Nullable Object readKey(@NotNull String name, @NotNull Type keyType) {
        try {
            TypeAdapter<?> adapter = gson.getAdapter(TypeToken.get(keyType));
            @SuppressWarnings("unchecked")
            Object byAdapter = ((TypeAdapter<Object>) adapter).fromJsonTree(new JsonPrimitive(name));
            if (byAdapter != null) {
                // the adapter is what Gson read the key with: a name that collides with the java
                // name of another constant still pairs with the constant Gson kept
                // (code review of the PR, comment 5092373569)
                return byAdapter;
            }
        } catch (RuntimeException ignored) {
            // the adapter cannot read the name: the text of the key may still be one
        }
        return keyOfText(name, keyType);
    }

    /**
     * Reads the key of a name of the tree with the adapter of the declared type only, which is what
     * the dictionary adapter of Gson does.
     *
     * @param name    a key of the tree
     * @param keyType the declared type of the keys of the dictionary
     * @return the key the adapter reads, possibly null
     */
    @Nullable Object readKeyAsGson(@NotNull String name, @NotNull Type keyType) {
        @SuppressWarnings("unchecked")
        TypeAdapter<Object> adapter = (TypeAdapter<Object>) gson.getAdapter(TypeToken.get(keyType));
        return adapter.fromJsonTree(new JsonPrimitive(name));
    }

    /**
     * @param name    the name of a key of a dictionary written by a simple mode
     * @param keyType the declared type of the keys
     * @return the key whose text is that name, or null when none of them has that text
     */
    private @Nullable Object keyOfText(@NotNull String name, @NotNull Type keyType) {
        Class<?> raw = UntypedValues.rawOf(keyType);
        if (raw != null && raw.isEnum()) {
            for (Object constant : raw.getEnumConstants()) {
                if (String.valueOf(constant).equals(name)) {
                    return constant;
                }
            }
        }
        return null;
    }

    /**
     * A key whose text and written form differ, so that the mode of a dictionary is observed
     * rather than guessed: the mode has no public accessor.
     */
    private enum ModeProbe {
        @SerializedName("written")
        TEXT;

        @Override
        public String toString() {
            return "text";
        }
    }

    /**
     * The mode of the dictionaries of an instance of Gson, observed on a one entry dictionary
     * whose key writes another text than its own: a simple key is named by its text, and
     * {@code enableComplexMapKeySerialization()} makes Gson name it by what its adapter writes.
     *
     * @param gson an instance of Gson
     * @return true if a simple key is written with the form of its adapter
     */
    private static boolean writesAdapterKeys(@NotNull Gson gson) {
        Map<ModeProbe, Integer> probe = new LinkedHashMap<>();
        probe.put(ModeProbe.TEXT, 1);
        try {
            JsonElement tree = gson.toJsonTree(probe,
                    new TypeToken<Map<ModeProbe, Integer>>() {
                    }.getType());
            // the probe key writes a single value, so the dictionary is an object either way: what
            // changes is the name of its entry, which is the text of the key in a simple
            // dictionary and what its adapter writes in a complex one
            return tree instanceof JsonObject object && object.has("written");
        } catch (RuntimeException exception) {
            // a factory of the developer refuses this dictionary: its keys are named by their text,
            // which is the mode the engine assumes when it cannot observe it
            return false;
        }
    }

    private JsonElement toTree(Object value) {
        Class<?> type = value.getClass();
        if (UnnamedClasses.refuses(type)) {
            throw UnnamedClasses.refusal(type, List.of());
        }
        try {
            return gson.toJsonTree(value, value.getClass());
        } catch (SerdeException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw conversionError("write " + value.getClass().getName(), exception,
                    locator.forWrite(value));
        }
    }

    private SerdeException conversionError(String action, RuntimeException cause,
                                           List<Object> path) {
        String where = path.isEmpty() ? "" : " at " + JsonTreeConverter.render(path);
        return new SerdeException("Error while converting " + action + " with Gson" + where + ": "
                + cause.getMessage() + sortedSetHint(cause), cause, path);
    }

    /**
     * The explanation a sorted set of a declared type is missing when Gson fails on one: it reads
     * the elements into a {@code TreeSet} of its own, whose {@code add} compares them, and an
     * element of a declared type that is not {@code Comparable} fails there. Gson reports nothing
     * but a {@code ClassCastException} naming {@code Comparable}, so the hint is added on that
     * message, at both bounds of Gson (E14). The sections of an untyped element have their own
     * message, from {@link UntypedSortedSets}, which knows that the elements are untyped.
     *
     * @param cause the failure of Gson
     * @return the sentence to append to the message, empty when the failure is another one
     */
    private static String sortedSetHint(@NotNull RuntimeException cause) {
        for (Throwable current = cause; current != null; current = current.getCause()) {
            if (current instanceof ClassCastException
                    && String.valueOf(current.getMessage()).contains("java.lang.Comparable")) {
                return ". " + UntypedSortedSets.ORDER;
            }
        }
        return "";
    }

    private static Gson derive(@NotNull Gson supplied, @NotNull ConfigAdapters configAdapters) {
        return supplied.newBuilder()
                .serializeNulls()
                .setObjectToNumberStrategy(ExactNumberStrategy.INSTANCE)
                .setNumberToNumberStrategy(ExactNumberStrategy.INSTANCE)
                .registerTypeAdapterFactory(IntegralNumbers.INSTANCE)
                .registerTypeAdapterFactory(StrictEnums.INSTANCE)
                .registerTypeAdapterFactory(new UntypedSortedSets())
                .registerTypeAdapterFactory(configAdapters)
                .disableJdkUnsafe()
                .create();
    }

    /**
     * Writes a configuration as the section it is, and reads a section back into one, so that a
     * configuration the engine built, or the developer holds, is not written as the fields of
     * {@code SimpleConfig} (rule S1, E14). A field declared as a {@link Config}, a
     * {@link UnmodifiableConfig} or a commented configuration holds the section of the file.
     */
    private static final class ConfigAdapters implements TypeAdapterFactory {

        private final GsonRegisteredAdapters registeredAdapters;
        private final Map<Class<?>, Optional<TypeAdapter<UnmodifiableConfig>>> interfaceWriters =
                new ConcurrentHashMap<>();
        private @Nullable JsonTreeConverter converter;

        private ConfigAdapters(GsonRegisteredAdapters registeredAdapters) {
            this.registeredAdapters = registeredAdapters;
        }

        /**
         * @param converter the converter of the engine, which exists once the instance does
         */
        void converter(@NotNull JsonTreeConverter converter) {
            this.converter = converter;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> @Nullable TypeAdapter<T> create(@NotNull Gson gson,
                                                   @NotNull TypeToken<T> type) {
            if (!UnmodifiableConfig.class.isAssignableFrom(type.getRawType())) {
                return null;
            }
            TypeAdapter<UnmodifiableConfig> reader = null;
            TypeAdapter<UnmodifiableConfig> writer = null;
            try {
                TypeAdapter<UnmodifiableConfig> delegate =
                        (TypeAdapter<UnmodifiableConfig>) gson.getDelegateAdapter(this, type);
                if (registeredAdapters.ownsRead(type, delegate)) {
                    reader = delegate;
                }
                if (registeredAdapters.ownsWrite(type, delegate)) {
                    writer = delegate;
                }
                if (reader != null && writer != null) {
                    return null;
                }
            } catch (JsonIOException inaccessible) {
                // A config implementation can hold JVM internals that Gson cannot reflect on.
                // The default config adapter only needs the public configuration API.
            }
            return (TypeAdapter<T>) new Adapter(gson, this, type.getRawType(), reader, writer);
        }

        @Nullable TypeAdapter<UnmodifiableConfig> interfaceWriter(Gson gson, Class<?> raw) {
            return interfaceWriters.computeIfAbsent(raw,
                    type -> Optional.ofNullable(findInterfaceWriter(gson, type))).orElse(null);
        }

        /**
         * A runtime config adapter would otherwise shadow an exact registration on one of
         * its interfaces when Gson picks the writer of a field.
         */
        @SuppressWarnings("unchecked")
        private @Nullable TypeAdapter<UnmodifiableConfig> findInterfaceWriter(Gson gson,
                                                                             Class<?> raw) {
            for (Class<?> contract : List.of(CommentedConfig.class,
                    UnmodifiableCommentedConfig.class, Config.class, UnmodifiableConfig.class)) {
                if (contract != raw && contract.isAssignableFrom(raw)) {
                    TypeToken<?> type = TypeToken.get(contract);
                    TypeAdapter<?> delegate = gson.getDelegateAdapter(this, type);
                    if (registeredAdapters.ownsWrite(type, delegate)) {
                        return (TypeAdapter<UnmodifiableConfig>) delegate;
                    }
                }
            }
            return null;
        }

        @NotNull
        JsonTreeConverter converter() {
            return Objects.requireNonNull(converter, "converter");
        }
    }

    /** The adapter of a configuration: the tree of its members, and back. */
    private static final class Adapter extends TypeAdapter<UnmodifiableConfig> {

        private final Gson gson;

        private final ConfigAdapters owner;

        private final Class<?> raw;
        private final @Nullable TypeAdapter<UnmodifiableConfig> reader;
        private final @Nullable TypeAdapter<UnmodifiableConfig> writer;

        private Adapter(Gson gson, ConfigAdapters owner, Class<?> raw,
                        @Nullable TypeAdapter<UnmodifiableConfig> reader,
                        @Nullable TypeAdapter<UnmodifiableConfig> writer) {
            this.gson = gson;
            this.owner = owner;
            this.raw = raw;
            this.reader = reader;
            this.writer = writer;
        }

        @Override
        public void write(@NotNull JsonWriter out, @Nullable UnmodifiableConfig value)
                throws IOException {
            if (writer != null) {
                writer.write(out, value);
                return;
            }
            if (value == null) {
                out.nullValue();
                return;
            }
            TypeAdapter<UnmodifiableConfig> interfaceWriter = owner.interfaceWriter(gson, raw);
            if (interfaceWriter != null) {
                interfaceWriter.write(out, value);
                return;
            }
            JsonElement tree = owner.converter().toTree(value, new ArrayList<>());
            gson.getAdapter(JsonElement.class).write(out, tree);
        }

        @Override
        public @Nullable UnmodifiableConfig read(@NotNull JsonReader in) throws IOException {
            if (reader != null) {
                return reader.read(in);
            }
            JsonElement tree = gson.getAdapter(JsonElement.class).read(in);
            if (tree == null || tree.isJsonNull()) {
                return null;
            }
            if (!(tree instanceof JsonObject object)) {
                throw new JsonSyntaxException("A configuration is a section, but the file gives "
                        + tree.getClass().getSimpleName() + " at " + in.getPath()
                        + ", so it cannot fill a configuration");
            }
            Config config = UnmodifiableCommentedConfig.class.isAssignableFrom(raw)
                    ? CommentedConfig.inMemory() : Config.inMemory();
            if (!raw.isInstance(config)) {
                throw new JsonSyntaxException("Cannot build a configuration of type "
                        + raw.getTypeName() + " at " + in.getPath());
            }
            owner.converter().writeMembers(object, config, new ArrayList<>());
            return config;
        }
    }

    /**
     * Builder of a {@link GsonSerdeEngine}.
     */
    public static final class Builder {

        private final Gson gson;

        private @Nullable NamingStrategy namingStrategy;

        private Builder(@NotNull Gson gson) {
            this.gson = Objects.requireNonNull(gson, "gson");
        }

        /**
         * Applies a naming strategy of the fork to the derived instance, through
         * {@link GsonNamingBridge} (FR-042): every field is named by the strategy, except a field
         * that carries {@code @SerializedName}, which keeps its name. Without this option, the
         * naming strategy of the supplied instance is kept.
         *
         * @param strategy the naming strategy of the fork
         * @return this builder
         * @throws NullPointerException if {@code strategy} is null
         */
        public @NotNull Builder namingStrategy(@NotNull NamingStrategy strategy) {
            this.namingStrategy = Objects.requireNonNull(strategy, "strategy");
            return this;
        }

        /**
         * Creates the engine, with an instance derived from the supplied one.
         *
         * @return a new engine
         */
        public @NotNull GsonSerdeEngine build() {
            // the bridge is one more setting of the instance the engine derives from, so the
            // supplied instance is never modified
            Gson base = namingStrategy == null ? gson : gson.newBuilder()
                    .setFieldNamingStrategy(GsonNamingBridge.of(namingStrategy))
                    .create();
            return new GsonSerdeEngine(base);
        }
    }
}
