package re.neotamia.nightconfig.serde.jackson;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.Config;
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
import tools.jackson.core.JacksonException;
import tools.jackson.core.TokenStreamLocation;
import tools.jackson.core.exc.StreamConstraintsException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.cfg.EnumFeature;
import tools.jackson.databind.cfg.MapperBuilder;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * A conversion engine backed by a Jackson 3 {@link ObjectMapper} configured by the developer.
 * <p>
 * The engine converts through the {@link JsonNode} tree, so that the annotations, the modules and
 * the serializers of Jackson are used in both directions: writing an object into a configuration
 * and reading it back go through the same rules as {@code ObjectMapper.valueToTree} and
 * {@code ObjectReader.readValue(JsonNode)}.
 *
 * <h2>Usage</h2>
 *
 * <pre>{@code
 * JacksonSerdeEngine engine = JacksonSerdeEngine.of(JsonMapper.builder().build());
 * config.setSerdeContext(engine.serdeContext());
 * config.setTyped("spawn", new Location(world, x, y, z));
 * Location spawn = config.getTyped("spawn", Location.class);
 * }</pre>
 *
 * <h2>Settings imposed on the derived instance</h2>
 * <p>
 * The engine never uses the supplied mapper directly: it derives its own with
 * {@link ObjectMapper#rebuild()}, which takes over every setting of the supplied one, and changes
 * only what the fork needs:
 * <ul>
 * <li>the default inclusion is {@code ALWAYS}, so that a {@code null} field produces the same entry
 * as with the default engine (FR-013); a {@code @JsonInclude} annotation stays;</li>
 * <li>{@code ACCEPT_FLOAT_AS_INT} is disabled, so a decimal towards an integer is refused, and a
 * {@code byte} keeps its type and its range ({@link ExactNumbers}, FR-014);</li>
 * <li>an enum constant is written and read under its name, not its {@code toString()};</li>
 * <li>the properties follow the order of the default engine ({@link DeclarationOrder}, FR-016);
 * </li>
 * <li>the untyped values read, and the configurations held, are configuration values
 * ({@link ConfigValues}, rule S1).</li>
 * </ul>
 *
 * <h2>Errors</h2>
 * <p>
 * Every conversion error is a {@link SerdeException} whose cause is the exception of Jackson and
 * whose {@link SerdeException#getConfigPath()} is the path of {@code JacksonException.getPath()},
 * in configuration keys and list indexes.
 */
public final class JacksonSerdeEngine
        implements ConfigSerializer, ConfigDeserializer, ConfigKeyDescriber {

    /** The most keys and indexes an error path carries: the path of a cycle is cut there. */
    static final int MAX_PATH = 64;

    /** The longest message of Jackson an error of the engine repeats. */
    private static final int MAX_MESSAGE = 1000;

    private final ObjectMapper mapper;
    private final JsonNodeConverter.Enums enums;
    private final JsonNodeConverter converter;
    private final JacksonKeyDescriber keyDescriber;
    private final ConcurrentHashMap<Type, TypeKeys> keys = new ConcurrentHashMap<>();
    /** The metadata layer of the fork, which finds the sections with this engine (J6, G7). */
    private final SerdeMetadata metadata;
    /** The explanation of a cycle or of a depth Jackson failed on. */
    private final WriteGuard guard;

    private JacksonSerdeEngine(@NotNull ObjectMapper supplied,
                               @Nullable NamingStrategy namingStrategy) {
        this.mapper = derive(supplied, namingStrategy);
        this.enums = mapper::valueToTree;
        this.converter = new JsonNodeConverter(JsonNodeConverter.Decisions.NONE, enums);
        this.keyDescriber = new JacksonKeyDescriber(mapper);
        this.metadata = SerdeMetadata.of(this);
        this.guard = new WriteGuard(this);
    }

    static {
        // the location of an error of Jackson is initialized here, with a whole stack: a first
        // error of Jackson in the deepest frame of a recursion would fail to initialize it, and
        // every later error of the JVM with it (review of Phase 6)
        Objects.requireNonNull(TokenStreamLocation.NA, "TokenStreamLocation.NA");
    }

    /**
     * Describes the keys Jackson writes and reads for a type (contract key-access K1 to K3).
     * <p>
     * The description is computed once per type and kept: the derived mapper is immutable, so the
     * answer cannot age (rule K7).
     *
     * @param type the type to describe, generic parameters included
     * @return how Jackson writes values of this type
     * @throws SerdeException if Jackson cannot describe the type key by key: a property
     *                        {@code @JsonUnwrapped}, an any-getter or an any-setter (rule K5)
     */
    @Override
    public @NotNull TypeKeys describe(@NotNull Type type) {
        Objects.requireNonNull(type, "type");
        TypeKeys known = keys.get(type);
        if (known != null) {
            return known;
        }
        TypeKeys described = keyDescriber.describe(type);
        TypeKeys previous = keys.putIfAbsent(type, described);
        return previous == null ? described : previous;
    }

    /**
     * Creates an engine for this mapper, without naming bridge.
     *
     * @param mapper the mapper configured by the developer, never modified
     * @return an engine that converts with this mapper
     * @throws NullPointerException if {@code mapper} is null
     */
    public static @NotNull JacksonSerdeEngine of(@NotNull ObjectMapper mapper) {
        return builder(mapper).build();
    }

    /**
     * Creates a builder for an engine backed by this mapper.
     *
     * @param mapper the mapper configured by the developer, never modified
     * @return a new builder
     * @throws NullPointerException if {@code mapper} is null
     */
    public static @NotNull Builder builder(@NotNull ObjectMapper mapper) {
        return new Builder(mapper);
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
        JsonNode tree = toTree(value);
        Object written = writeConverter(plan, value)
                .toConfigValue(tree, configSupplier, new ArrayList<>());
        // also for a value that is not a configuration (a list of sections): the constraints that wait for the keys written are decided here (M10)
        plan.applyComments(written);
        return written;
    }

    @Override
    public void serializeFields(@NotNull Object source, @NotNull Config destination) {
        WritePlan plan = metadata.planWrite(source, destination);
        JsonNode tree = toTree(source);
        if (!(tree instanceof ObjectNode object)) {
            throw new SerdeException(source.getClass().getName()
                    + " is written as a single value by Jackson, not as a section: it cannot be"
                    + " written as the fields of a configuration");
        }
        writeConverter(plan, source).writeMembers(object, destination, new ArrayList<>());
        plan.applyComments(destination);
    }

    @Override
    public <T> T deserialize(@NotNull Object configValue, @NotNull Type targetType) {
        // an entry a default value replaces is left out of the tree: Jackson never converts it
        ReadPlan plan = metadata.planRead(configValue, targetType);
        JsonNode tree = readConverter(plan).toTree(configValue, new ArrayList<>());
        T read;
        try {
            read = mapper.readerFor(mapper.constructType(targetType)).readValue(tree);
        } catch (RuntimeException exception) {
            throw conversionError("read " + targetType.getTypeName(), exception);
        }
        if (read != null) {
            plan.complete(read);
        }
        return read;
    }

    @Override
    public void deserializeFields(@NotNull UnmodifiableConfig source, @NotNull Object destination) {
        if (destination.getClass().isRecord()) {
            // Jackson builds a record from its components and leaves an existing one as it is: a
            // read into it would change nothing in silence (review of Phase 6)
            throw new SerdeException("Cannot read into an existing "
                    + destination.getClass().getName() + ": a record is built from its components"
                    + " by Jackson, so its fields cannot be filled. Read a new instance instead");
        }
        ReadPlan plan = metadata.planReadInto(source, destination);
        JsonNode tree = readConverter(plan).toTree(source, new ArrayList<>());
        try {
            mapper.readerForUpdating(destination).readValue(tree);
        } catch (RuntimeException exception) {
            throw conversionError("read into an existing " + destination.getClass().getName(),
                    exception);
        }
        plan.complete(destination);
    }

    /**
     * @param plan the plan of the write
     * @param root the value written, at the root of the conversion
     * @return a converter that writes the default values of the plan in place of the members
     */
    private JsonNodeConverter writeConverter(@NotNull WritePlan plan, @NotNull Object root) {
        return new JsonNodeConverter(new JsonNodeConverter.Decisions() {
            @Override
            public @Nullable JsonNode replacementTree(List<Object> path) {
                if (!plan.replaces(path)) {
                    return null;
                }
                Object replacement = plan.replacement(path);
                if (replacement == null) {
                    return JsonNodeFactory.instance.nullNode();
                }
                // the default value is written as Jackson writes a value of the declared type of
                // the property
                Type declared = declaredTypeAt(root, path, plan, replacement);
                try {
                    return mapper.writerFor(mapper.constructType(declared))
                            .valueToTree(replacement);
                } catch (RuntimeException exception) {
                    SerdeException error = conversionError("write the default value of "
                            + JsonNodeConverter.render(path), exception);
                    throw new SerdeException(error.getMessage(), exception, List.copyOf(path));
                }
            }
        }, enums);
    }

    /**
     * @param plan the plan of the read
     * @return a converter that leaves the entries the plan omits out of the tree
     */
    private JsonNodeConverter readConverter(@NotNull ReadPlan plan) {
        return new JsonNodeConverter(new JsonNodeConverter.Decisions() {
            @Override
            public boolean omits(List<Object> path) {
                return plan.omits(path);
            }
        }, enums);
    }

    /**
     * The declared type of the property a default value replaces: the path is followed from the
     * value written, through the values of the fields, the default values of the plan, the
     * elements of the lists and the values of the dictionaries, to the section that holds it.
     *
     * @return the declared type, or the class of the default value when the path cannot be
     *         followed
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
                return index < Array.getLength(parent) ? Array.get(parent, index) : null;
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

    @Override
    public <R extends Record> R deserializeToRecord(@NotNull UnmodifiableConfig source,
                                                    @NotNull Class<R> recordClass) {
        if (!recordClass.isRecord()) {
            throw new IllegalArgumentException("Argument recordClass = " + recordClass
                    + " is not the class of a record!");
        }
        return deserialize(source, recordClass);
    }

    private JsonNode toTree(Object value) {
        try {
            return mapper.valueToTree(value);
        } catch (RuntimeException exception) {
            // Jackson breaks many cycles itself (an object identity, an ignoral of the back
            // reference, a serializer of the back field): the guard only explains a recursion
            // Jackson failed on, following the path Jackson reports, with a bounded path
            if (isRecursion(exception)) {
                SerdeException cycle = guard.find(value, exception, pathOf(exception));
                if (cycle != null) {
                    throw cycle;
                }
            }
            throw conversionError("write " + value.getClass().getName(), exception);
        } catch (StackOverflowError overflow) {
            SerdeException cycle = guard.find(value, overflow, List.of());
            throw cycle != null ? cycle : new SerdeException("Error while converting write "
                    + value.getClass().getName() + " with Jackson: the value is nested too deep",
                    overflow, List.of());
        }
    }

    /**
     * @return true if Jackson failed on an endless recursion: a {@code StackOverflowError} it
     *         caught, or the limit of nesting of its generator
     */
    private static boolean isRecursion(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof StackOverflowError
                    || cause instanceof StreamConstraintsException) {
                return true;
            }
        }
        return false;
    }

    /**
     * @param action    what the engine was doing
     * @param exception the failure
     * @return the error of the engine: a {@link SerdeException} of the fork as it is, otherwise a
     *         new one at the path Jackson reports
     */
    private static SerdeException conversionError(String action, RuntimeException exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof SerdeException serde) {
                return serde;
            }
        }
        List<Object> path = pathOf(exception);
        String where = path.isEmpty() ? "" : " at " + JsonNodeConverter.render(path);
        String message = exception instanceof JacksonException jackson
                ? jackson.getOriginalMessage() : exception.getMessage();
        if (message != null && message.length() > MAX_MESSAGE) {
            message = message.substring(0, MAX_MESSAGE) + "...";
        }
        return new SerdeException("Error while converting " + action + " with Jackson" + where
                + ": " + message, exception, path);
    }

    /**
     * @param exception a failure of Jackson
     * @return the path of the value in question, in keys and indexes, empty when Jackson gives none
     */
    static List<Object> pathOf(Throwable exception) {
        List<Object> path = new ArrayList<>();
        if (exception instanceof JacksonException jackson) {
            for (JacksonException.Reference reference : jackson.getPath()) {
                if (path.size() == MAX_PATH) {
                    // the path of a cycle repeats its keys hundreds of times: it is cut there
                    break;
                }
                if (reference.getPropertyName() != null) {
                    path.add(reference.getPropertyName());
                } else if (reference.getIndex() >= 0) {
                    path.add(reference.getIndex());
                }
            }
        }
        return path;
    }

    private static ObjectMapper derive(@NotNull ObjectMapper supplied,
                                       @Nullable NamingStrategy namingStrategy) {
        MapperBuilder<?, ?> builder = supplied.rebuild();
        if (namingStrategy != null) {
            builder.propertyNamingStrategy(JacksonNamingBridge.of(namingStrategy));
        }
        builder.changeDefaultPropertyInclusion(inclusion -> inclusion
                .withValueInclusion(JsonInclude.Include.ALWAYS)
                .withContentInclusion(JsonInclude.Include.ALWAYS));
        builder.disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT);
        // a constant is written and read under its name, like the default engine, where Jackson 3
        // uses toString() by default (review of Phase 6)
        builder.disable(EnumFeature.WRITE_ENUMS_USING_TO_STRING,
                EnumFeature.READ_ENUMS_USING_TO_STRING);
        builder.addModule(DeclarationOrder.module());
        builder.addModule(ExactNumbers.module());
        builder.addModule(ConfigValues.module());
        return builder.build();
    }

    /**
     * Builder of a {@link JacksonSerdeEngine}.
     */
    public static final class Builder {

        private final ObjectMapper mapper;

        private @Nullable NamingStrategy namingStrategy;

        private Builder(@NotNull ObjectMapper mapper) {
            this.mapper = Objects.requireNonNull(mapper, "mapper");
        }

        /**
         * Applies a naming strategy of the fork to the derived mapper, through
         * {@link JacksonNamingBridge} (FR-042): every implicit name is named by the strategy,
         * except a property that carries {@code @JsonProperty} with a name, which keeps it.
         * Without this option, the naming strategy of the supplied mapper is kept.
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
         * Creates the engine, with a mapper derived from the supplied one.
         *
         * @return a new engine
         */
        public @NotNull JacksonSerdeEngine build() {
            return new JacksonSerdeEngine(mapper, namingStrategy);
        }
    }
}
