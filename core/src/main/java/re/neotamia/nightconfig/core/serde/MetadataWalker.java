package re.neotamia.nightconfig.core.serde;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.NullObject;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.annotations.SerdeAssert;
import re.neotamia.nightconfig.core.serde.annotations.SerdeComment;
import re.neotamia.nightconfig.core.serde.annotations.SerdeConfig;
import re.neotamia.nightconfig.core.serde.annotations.SerdeDefault;
import re.neotamia.nightconfig.core.serde.annotations.SerdePhase;

import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * The walk of the metadata layer (contract metadata-layer M6): the sections a
 * {@link ConfigKeyDescriber} gives, and their occurrences in lists, arrays and dictionary values,
 * at any depth. On write, the walk follows the class of each value; on read, the declared type
 * and the shape of the raw values of the configuration. A {@link TypeKeys.Value} or a
 * {@link TypeKeys.EnumConstants} stops the descent.
 * <p>
 * The annotations are read with the rules of the default engine, reused from
 * {@link AnnotationProcessor} rather than recomputed, and the messages of the errors are those of
 * the default engine ({@code SerializerContext}, {@code DeserializerContext}), with the path of the
 * entry in addition.
 */
final class MetadataWalker {

    /**
     * The deepest value the walk follows: a deeper graph is a {@link SerdeException} rather than a
     * {@code StackOverflowError}, since the walk is recursive.
     */
    static final int MAX_DEPTH = 512;

    /** The most keys and indexes the path of an error of depth carries. */
    static final int MAX_PATH = 64;

    private final ConfigKeyDescriber describer;

    MetadataWalker(@NotNull ConfigKeyDescriber describer) {
        this.describer = describer;
    }

    // ====== write ======

    @NotNull
    WritePlan planWrite(@Nullable Object source, @Nullable Config destination) {
        EvaluationScope scope = EvaluationScope.claimAny();
        // the fast path of the constraints (C4): no declaration check, no check of the values, no snapshot when the source reaches no constraint
        boolean constraints = scope != null || ConstraintCheck.rootMayReachConstraint(source);
        if (constraints && source != null) {
            ConstraintCheck.checkDeclarationsOfValue(source);
        }
        Map<List<Object>, Object> replacements = new HashMap<>();
        Map<List<Object>, String> comments = new LinkedHashMap<>();
        Set<Object> onPath = Collections.newSetFromMap(new IdentityHashMap<>());
        WriteChecks checks = new WriteChecks(scope, constraints);
        walkWrite(source, null, List.of(), onPath, replacements, comments, checks);
        WritePlan plan = new WritePlan(replacements, comments, checks, destination);
        plan.decideBeforeConversion();
        return plan;
    }

    /**
     * The constraints and the assertions of a write, in field order (contract M10): the violations, the candidates (violations of an entry whose
     * inclusion the engine decides) and the failed assertions, kept without raising until the error can be chosen.
     */
    static final class WriteChecks {
        /**
         * One failure of an entry: its violations, or its failed assertion.
         *
         * @param conditions the paths of the entries on its path (itself included) whose inclusion the engine decides: the failure counts only
         *                   when the engine wrote every one of them; empty for a failure that counts whatever the engine writes
         */
        record Failure(List<Object> path, Field field, @Nullable Object value, List<FieldConstraints.Constraint> violated, List<List<Object>> conditions,
                       @Nullable RuntimeException assertion, List<EvaluationScope.Pending> pending) {
            /** @return true for a candidate: a failure whose inclusion the engine decides */
            boolean candidate() {
                return !conditions.isEmpty();
            }
        }

        final @Nullable EvaluationScope scope;
        /** False on the fast path: the source reaches no constraint. */
        final boolean constraints;
        final List<Failure> failures = new ArrayList<>();
        /** The conditional entries above the entry being walked (C3: a key the engine may leave out, with all it holds). */
        final List<List<Object>> conditions = new ArrayList<>();

        WriteChecks(@Nullable EvaluationScope scope, boolean constraints) {
            this.scope = scope;
            this.constraints = constraints;
        }
    }

    private void walkWrite(@Nullable Object value, @Nullable Type declared, List<Object> path, Set<Object> onPath, Map<List<Object>, Object> replacements,
                           Map<List<Object>, String> comments, WriteChecks checks) {
        if (isLeaf(value)) {
            return;
        }
        checkDepth(path, false);
        if (!onPath.add(value)) {
            // a scalar holds no metadata; an object already on the path is a cycle, which the
            // engine converts in its own way
            return;
        }
        try {
            TypeKeys keys = describe(value.getClass(), path);
            if (keys instanceof TypeKeys.Section section) {
                // the constraints follow the declared view of the value (contract C4)
                Class<?> view = ConstraintWalker.viewOf(declared, value.getClass());
                writeSection(value, section, view, path, onPath, replacements, comments, checks);
            } else if (keys instanceof TypeKeys.Value single) {
                if (single.reason() == TypeKeys.Value.Reason.COLLECTION
                        && !isPrimitiveArray(value)) {
                    int index = 0;
                    Type elementType = declared == null ? null : elementTypeOf(declared);
                    for (Object element : elementsOf(value)) {
                        // a scalar holds no metadata: its path is never built
                        if (!isLeaf(element)) {
                            walkWrite(element, elementType, append(path, index), onPath, replacements, comments, checks);
                        }
                        index++;
                    }
                } else if (single.reason() == TypeKeys.Value.Reason.MAP
                        && value instanceof Map<?, ?> map) {
                    Type valueType = declared == null ? null : typeArgument(declared, Map.class, 1);
                    for (Map.Entry<?, ?> entry : map.entrySet()) {
                        if (!isLeaf(entry.getValue())) {
                            walkWrite(entry.getValue(), valueType, append(path, String.valueOf(entry.getKey())), onPath, replacements, comments, checks);
                        }
                    }
                }
            }
        } finally {
            onPath.remove(value);
        }
    }

    private void writeSection(Object owner, TypeKeys.Section section, Class<?> view, List<Object> path, Set<Object> onPath,
                              Map<List<Object>, Object> replacements, Map<List<Object>, String> comments, WriteChecks checks) {
        for (KeyEntry entry : section.entries()) {
            Field field = entry.field();
            if (field == null || entry.writeSkip() == KeyEntry.Skip.ALWAYS) {
                continue;
            }
            List<Object> entryPath = append(path, entry.key());
            Object value = read(field, owner, entryPath);

            // the default value is written in place of the value of the field (M2, M4)
            Supplier<?> provider = writeDefault(value, field, owner, entryPath);
            if (provider != null) {
                try {
                    value = provider.get();
                } catch (Exception e) {
                    throw new SerdeException("Error in default value provider for field " + field,
                            e, entryPath);
                }
                replacements.put(entryPath, value);
            }

            // the constraints of the field before its assertions, as the default engine (M10, R20); a field only a subtype of the declared view
            // declares is never checked (C4)
            boolean conditional = entry.writeSkip() == KeyEntry.Skip.CONDITIONAL;
            if (conditional) {
                checks.conditions.add(entryPath);
            }
            List<List<Object>> conditions = List.copyOf(checks.conditions);
            List<FieldConstraints.Constraint> violated = checks.constraints && field.getDeclaringClass().isAssignableFrom(view)
                ? violatedBy(field, value, entryPath) : List.of();
            if (!violated.isEmpty()) {
                checks.failures.add(new WriteChecks.Failure(entryPath, field, value, violated, conditions, null, List.of()));
            }
            EvaluationScope nested = checks.scope == null ? EvaluationScope.active() : null;
            if (checks.scope != null) {
                checks.scope.markEvaluated(owner, field);
                List<EvaluationScope.Pending> pending = checks.scope.evaluate(field, owner, value);
                if (!pending.isEmpty()) {
                    // an assertion is raised whatever the engine writes (M3): in an evaluation it is recorded whatever the engine writes too
                    checks.failures.add(new WriteChecks.Failure(entryPath, field, value, List.of(), List.of(), null, pending));
                }
            } else if (nested != null) {
                // a nested plan of an evaluation (a serializer that re-enters the engine): its failed assertions are collected, not located, as with
                // the default engine (E1), unless the outer plan already evaluated them at their path (never raised, never evaluated twice)
                if (!nested.wasEvaluated(owner, field)) {
                    nested.markEvaluated(owner, field);
                    nested.addFailures(List.of(), field, nested.evaluate(field, owner, value));
                }
            } else {
                try {
                    checkAssertions(field, owner, value, SerdePhase.SERIALIZING, entryPath, "");
                } catch (SerdeAssertException e) {
                    // an assertion is raised whatever the engine writes, as the metadata layer of spec 003 does (M3)
                    checks.failures.add(new WriteChecks.Failure(entryPath, field, value, List.of(), List.of(), e, List.of()));
                }
            }

            String comment = commentOf(field);
            if (comment != null) {
                comments.put(entryPath, comment);
            }
            walkWrite(value, entry.valueType(), entryPath, onPath, replacements, comments, checks);
            if (conditional) {
                checks.conditions.remove(checks.conditions.size() - 1);
            }
        }
    }

    /** The constraints of a field that refuse a value; an error of the check (a pattern that exhausted the stack) at the path of the entry. */
    static List<FieldConstraints.Constraint> violatedBy(Field field, @Nullable Object value, List<Object> path) {
        FieldConstraints constraints = SerdeConstraints.of(field);
        try {
            return constraints.violatedBy(value);
        } catch (SerdeException e) {
            throw new SerdeException(ConstraintViolation.displayPath(path, field) + ": " + e.getMessage(), null, path);
        }
    }

    // ====== read ======

    @NotNull
    ReadPlan planRead(@NotNull Object source, @NotNull Type target, @Nullable Object destination) {
        // the declarations of the target first (M11), and the state of the destination to restore (R8b)
        ConstraintCheck.checkDeclarations(target);
        EvaluationScope scope = EvaluationScope.claimAny();
        ConstraintCheck.ReadSnapshot snapshot = destination != null && scope == null && ConstraintCheck.mayReachConstraint(target)
            ? new ConstraintCheck.ReadSnapshot(destination, describer) : null;
        Map<List<Object>, SerdeDefault> omitted = new HashMap<>();
        Node root = walkRead(source, target, List.of(), omitted);
        return new ReadPlan(root, omitted, source, target, describer, snapshot, scope);
    }

    /** The evaluation a completion records its assertion failures into, while it runs (E3). */
    private static final ThreadLocal<EvaluationScope> COMPLETING = new ThreadLocal<>();

    /** Completes a read, in the evaluation of the plan if any. */
    static void complete(Node root, Object result, @Nullable EvaluationScope scope) {
        EvaluationScope previous = COMPLETING.get();
        COMPLETING.set(scope);
        try {
            root.complete(result);
        } finally {
            if (previous == null) {
                COMPLETING.remove();
            } else {
                COMPLETING.set(previous);
            }
        }
    }

    private @Nullable Node walkRead(@Nullable Object raw, Type declared, List<Object> path,
                                    Map<List<Object>, SerdeDefault> omitted) {
        if (!(raw instanceof UnmodifiableConfig) && !(raw instanceof List<?>)) {
            // a scalar of the configuration fills no section
            return null;
        }
        checkDepth(path, true);
        Class<?> declaredClass = rawClassOf(declared);
        if (declaredClass == null || isLeafClass(declaredClass)) {
            return null;
        }
        TypeKeys keys = describe(declared, path);
        if (keys instanceof TypeKeys.Section section) {
            return raw instanceof UnmodifiableConfig config
                    ? readSection(config, section, declaredClass.isRecord(), path, omitted)
                    : null;
        }
        if (!(keys instanceof TypeKeys.Value single)) {
            return null;
        }
        if (single.reason() == TypeKeys.Value.Reason.COLLECTION && raw instanceof List<?> list) {
            Type elementType = elementTypeOf(declared);
            Map<Integer, Node> elements = new LinkedHashMap<>();
            for (int i = 0; i < list.size(); i++) {
                Node node = walkRead(list.get(i), elementType, append(path, i), omitted);
                if (node != null) {
                    elements.put(i, node);
                }
            }
            return elements.isEmpty() ? null : new ElementsNode(path, elements);
        }
        if (single.reason() == TypeKeys.Value.Reason.MAP
                && raw instanceof UnmodifiableConfig config) {
            Type valueType = typeArgument(declared, Map.class, 1);
            Map<String, Node> values = new LinkedHashMap<>();
            for (UnmodifiableConfig.Entry entry : config.entrySet()) {
                Node node = walkRead(entry.getRawValue(), valueType,
                        append(path, entry.getKey()), omitted);
                if (node != null) {
                    values.put(entry.getKey(), node);
                }
            }
            return values.isEmpty() ? null : new ValuesNode(values);
        }
        return null;
    }

    private @Nullable Node readSection(UnmodifiableConfig config, TypeKeys.Section section,
                                       boolean record, List<Object> path,
                                       Map<List<Object>, SerdeDefault> omitted) {
        List<FieldNode> fields = new ArrayList<>();
        for (KeyEntry entry : section.entries()) {
            Field field = entry.field();
            if (field == null || entry.readSkip() == KeyEntry.Skip.ALWAYS) {
                continue;
            }
            // the raw value of the key, otherwise of the first alternate name present (M8)
            String key = entry.key();
            Object raw = config.getRaw(List.of(key));
            if (raw == null) {
                for (String alternate : entry.alternateKeys()) {
                    Object value = config.getRaw(List.of(alternate));
                    if (value != null) {
                        key = alternate;
                        raw = value;
                        break;
                    }
                }
            }
            List<Object> entryPath = append(path, key);

            // a record is read without metadata, like the default engine does (M5, gap E3); the
            // sections of its components are not records, and are read with theirs
            SerdeDefault applicable = record ? null : readDefault(raw, field, entryPath);
            boolean asserted = !record && hasAssertions(field, SerdePhase.DESERIALIZING);
            Node child = null;
            if (applicable != null) {
                omitted.put(entryPath, applicable);
            } else {
                child = walkRead(raw, entry.valueType(), entryPath, omitted);
            }
            if (applicable != null || asserted || child != null) {
                fields.add(new FieldNode(field, entryPath, applicable, asserted,
                        raw == NullObject.NULL_OBJECT, child));
            }
        }
        return fields.isEmpty() ? null : new SectionNode(fields);
    }

    /**
     * What the completion of a read does to a value the engine built.
     */
    interface Node {
        /**
         * @param value the value the engine built for the entry of this node, possibly null
         */
        void complete(@Nullable Object value);
    }

    /**
     * A section: the fields whose default value applies, whose assertions are checked, or that
     * hold sections, in write order.
     */
    private record SectionNode(List<FieldNode> fields) implements Node {
        @Override
        public void complete(@Nullable Object instance) {
            if (instance == null) {
                return;
            }
            for (FieldNode node : fields) {
                node.complete(instance);
            }
        }
    }

    /**
     * A field of a section: its default value is assigned, or its sections are completed, then its
     * assertions are checked, after those of its sections (post-order, M3).
     */
    private record FieldNode(Field field, List<Object> path, @Nullable SerdeDefault omitted,
                             boolean asserted, boolean nullValue, @Nullable Node child) {
        void complete(Object instance) {
            if (omitted != null) {
                Object value = defaultValue(omitted, field, instance, path);
                write(field, instance, value, path);
            } else if (child != null) {
                child.complete(read(field, instance, path));
            }
            if (asserted) {
                // the default engine turns a null value into null before it checks the
                // assertion, and then takes it for a missing key: its message says so, and the
                // message of the layer is the same (rule M3)
                String suffix = omitted == null && nullValue
                        ? " (implied by its missing key, skipped on save)" : "";
                EvaluationScope scope = COMPLETING.get();
                EvaluationScope nested = scope == null ? EvaluationScope.active() : null;
                if (scope != null) {
                    // an evaluation: every failed condition is recorded at its path, the read goes on (E3)
                    scope.addFailures(path, field, scope.evaluate(field, instance, read(field, instance, path)));
                } else if (nested != null) {
                    // a nested plan of an evaluation: collected, not located, as with the default engine (E1)
                    nested.addFailures(List.of(), field, nested.evaluate(field, instance, read(field, instance, path)));
                } else {
                    checkAssertions(field, instance, read(field, instance, path), SerdePhase.DESERIALIZING, path, suffix);
                }
            }
        }
    }

    /**
     * The elements of a list of the configuration, read into a list or an array.
     */
    private record ElementsNode(List<Object> path, Map<Integer, Node> elements)
            implements Node {
        @Override
        public void complete(@Nullable Object value) {
            if (value == null) {
                return;
            }
            if (value instanceof List<?> list) {
                for (Map.Entry<Integer, Node> element : elements.entrySet()) {
                    if (element.getKey() < list.size()) {
                        element.getValue().complete(list.get(element.getKey()));
                    }
                }
            } else if (value.getClass().isArray()) {
                int length = Array.getLength(value);
                for (Map.Entry<Integer, Node> element : elements.entrySet()) {
                    if (element.getKey() < length) {
                        element.getValue().complete(Array.get(value, element.getKey()));
                    }
                }
            } else {
                // a set or another collection orders its elements in its own way: an element
                // cannot be paired with the entry of the configuration it comes from
                throw new SerdeException("The metadata of the sections of " + path
                        + " cannot be applied: the engine read them into a "
                        + value.getClass().getName() + ", which is neither a list nor an array, so"
                        + " its elements cannot be paired with the entries of the configuration",
                        null, path);
            }
        }
    }

    /**
     * The values of a dictionary of the configuration, read into a map.
     */
    private record ValuesNode(Map<String, Node> values) implements Node {
        @Override
        public void complete(@Nullable Object value) {
            if (!(value instanceof Map<?, ?> map)) {
                return;
            }
            for (Map.Entry<String, Node> entry : values.entrySet()) {
                String key = entry.getKey();
                if (map.containsKey(key)) {
                    entry.getValue().complete(map.get(key));
                    continue;
                }
                // a key the engine read into another type than a string: an enum, a number
                for (Map.Entry<?, ?> read : map.entrySet()) {
                    if (key.equals(String.valueOf(read.getKey()))) {
                        entry.getValue().complete(read.getValue());
                        break;
                    }
                }
            }
        }
    }

    // ====== annotations, with the rules of the default engine ======

    /**
     * The comment of a field (M1): the comments of {@code @SerdeConfig} if there are any, otherwise
     * its {@code @SerdeComment}s, joined by a new line.
     */
    static @Nullable String commentOf(@NotNull Field field) {
        SerdeConfig config = field.getAnnotation(SerdeConfig.class);
        if (config != null) {
            String comment = AnnotationProcessor.resolveSerdeConfigComment(config);
            if (comment != null) {
                return comment;
            }
        }
        return AnnotationProcessor.getSerdeComment(
                field.getDeclaredAnnotationsByType(SerdeComment.class));
    }

    /**
     * The provider of the default value written for a field, as
     * {@code ObjectSerializer.findDefaultValueSupplier} finds it (M2).
     */
    private static @Nullable Supplier<?> writeDefault(@Nullable Object value, Field field,
                                                      Object owner, List<Object> path) {
        try {
            EnumMap<SerdeDefault.WhenValue, SerdeDefault> defaults =
                    AnnotationProcessor.createSerdePhaseEnumMapEnumMap(field)
                            .get(SerdePhase.SERIALIZING);
            if (defaults == null) {
                return null;
            }
            SerdeDefault applicable;
            if (value == null) {
                applicable = defaults.get(SerdeDefault.WhenValue.IS_NULL);
            } else {
                SerdeDefault forEmpty = defaults.get(SerdeDefault.WhenValue.IS_EMPTY);
                applicable = forEmpty != null && Util.isEmpty(value) ? forEmpty : null;
            }
            return applicable == null ? null
                    : AnnotationProcessor.resolveConfigDefaultProvider(applicable, owner);
        } catch (SerdeException e) {
            throw withPath(e, path);
        }
    }

    /**
     * The default value read for a field instead of its raw value, as
     * {@code AbstractObjectDeserializer.findDefaultValueSupplier} finds it (M2).
     */
    private static @Nullable SerdeDefault readDefault(@Nullable Object raw, Field field,
                                                      List<Object> path) {
        try {
            EnumMap<SerdeDefault.WhenValue, SerdeDefault> defaults =
                    AnnotationProcessor.createSerdePhaseEnumMapEnumMap(field)
                            .get(SerdePhase.DESERIALIZING);
            if (defaults == null) {
                return null;
            }
            if (raw == null) {
                return defaults.get(SerdeDefault.WhenValue.IS_MISSING);
            }
            if (raw == NullObject.NULL_OBJECT) {
                return defaults.get(SerdeDefault.WhenValue.IS_NULL);
            }
            SerdeDefault forEmpty = defaults.get(SerdeDefault.WhenValue.IS_EMPTY);
            return forEmpty != null && Util.isEmpty(raw) ? forEmpty : null;
        } catch (SerdeException e) {
            throw withPath(e, path);
        }
    }

    /**
     * @return the default value of a read, from the provider resolved on the object the engine
     *         built
     */
    private static Object defaultValue(SerdeDefault annotation, Field field, Object instance,
                                       List<Object> path) {
        Supplier<?> provider;
        try {
            provider = AnnotationProcessor.resolveConfigDefaultProvider(annotation, instance);
        } catch (SerdeException e) {
            throw withPath(e, path);
        }
        try {
            return provider.get();
        } catch (Exception e) {
            throw new SerdeException("Error in default value provider for field " + field, e,
                    path);
        }
    }

    /**
     * @return true if the field carries an assertion of this phase or of both phases
     */
    private static boolean hasAssertions(Field field, SerdePhase phase) {
        SerdeConfig config = field.getAnnotation(SerdeConfig.class);
        if (config != null && appliesTo(config.asserts(), phase)) {
            return true;
        }
        return appliesTo(field.getAnnotationsByType(SerdeAssert.class), phase);
    }

    private static boolean appliesTo(SerdeAssert[] annotations, SerdePhase phase) {
        for (SerdeAssert annotation : annotations) {
            if (annotation.phase() == phase || annotation.phase() == SerdePhase.BOTH) {
                return true;
            }
        }
        return false;
    }

    /**
     * Checks the assertions of a field on its effective value, as the contexts of the default
     * engine do: those of {@code @SerdeConfig} first, then the standalone ones (M3).
     *
     * @param suffix the end of the message, which the default engine gives a null value read
     * @throws SerdeAssertException if an assertion fails, with the path of the entry
     */
    @SuppressWarnings("unchecked")
    private static void checkAssertions(Field field, Object owner, @Nullable Object value,
                                SerdePhase phase, List<Object> path, String suffix) {
        String direction = phase == SerdePhase.SERIALIZING ? "serialization" : "deserialization";
        boolean valid = true;
        SerdeConfig config = field.getAnnotation(SerdeConfig.class);
        if (config != null) {
            try {
                Predicate<?> predicate = AnnotationProcessor.resolveSerdeConfigAssertPredicate(
                        config, owner, phase, field);
                valid = predicate == null || ((Predicate<Object>) predicate).test(value);
            } catch (Exception e) {
                throw new SerdeException("Failed to resolve or apply assertion from SerdeConfig"
                        + " for " + direction + " of field " + field, e, path);
            }
        }
        SerdeAssert[] annotations = field.getAnnotationsByType(SerdeAssert.class);
        if (valid && annotations.length > 0) {
            try {
                Predicate<?> predicate = AnnotationProcessor.resolveAssertPredicate(annotations,
                        owner, phase, field);
                valid = predicate == null || ((Predicate<Object>) predicate).test(value);
            } catch (Exception e) {
                throw new SerdeException("Failed to resolve or apply assertion for " + direction
                        + " of field " + field, e, path);
            }
        }
        if (!valid) {
            throw new SerdeAssertException("Field `" + field + "` has an invalid value: " + value
                    + suffix, path);
        }
    }

    // ====== reflection ======

    private static Object read(Field field, Object instance, List<Object> path) {
        try {
            makeAccessible(field);
            return field.get(instance);
        } catch (IllegalAccessException | RuntimeException e) {
            throw new SerdeException("Failed to read field `" + field + "`", e, path);
        }
    }

    private static void write(Field field, Object instance, @Nullable Object value,
                              List<Object> path) {
        try {
            makeAccessible(field);
            field.set(instance, value);
        } catch (IllegalAccessException | RuntimeException e) {
            throw new SerdeException("Could not assign the default value `" + value
                    + "` to the field " + field, e, path);
        }
    }

    private static void makeAccessible(Field field) {
        int modifiers = field.getModifiers();
        if (Modifier.isFinal(modifiers) || !Modifier.isPublic(modifiers)
                || !Modifier.isPublic(field.getDeclaringClass().getModifiers())) {
            field.setAccessible(true);
        }
    }

    // ====== the walk ======

    /**
     * @return the description of a type, an error of the describer being surfaced with the path
     *         of the section in front of its own (M9)
     */
    private TypeKeys describe(Type type, List<Object> path) {
        try {
            return describer.describe(type);
        } catch (SerdeException e) {
            List<Object> fullPath = new ArrayList<>(path);
            fullPath.addAll(e.getConfigPath());
            throw new SerdeException(e.getMessage(), e, fullPath);
        }
    }

    /**
     * The limit of the walk: a value that is not a scalar, more than {@link #MAX_DEPTH} keys and
     * list indexes below the root (its path is longer than that), is refused. The root is at
     * depth 0, a section of the root at depth 1, an element of a list of that section at depth 2.
     *
     * @param path the path of the value about to be walked
     * @param read true when the walk reads a configuration, false when it writes a value
     * @throws SerdeException if the path is longer than {@link #MAX_DEPTH}, with the first
     *                        {@link #MAX_PATH} elements of the path, in the message as well
     */
    private static void checkDepth(List<Object> path, boolean read) {
        if (path.size() > MAX_DEPTH) {
            List<Object> shown = path.subList(0, MAX_PATH);
            throw new SerdeException("The " + (read ? "configuration" : "value")
                    + " is nested more than " + MAX_DEPTH + " levels deep, at " + render(shown)
                    + "..., which the metadata layer does not walk", null, shown);
        }
    }

    private static String render(List<Object> path) {
        StringBuilder text = new StringBuilder();
        for (Object element : path) {
            if (element instanceof Integer index) {
                text.append('[').append(index).append(']');
            } else {
                if (text.length() > 0) {
                    text.append('.');
                }
                text.append(element);
            }
        }
        return text.toString();
    }

    private static SerdeException withPath(SerdeException e, List<Object> path) {
        return e.getConfigPath().isEmpty() ? new SerdeException(e.getMessage(), e, path) : e;
    }

    private static boolean isLeaf(@Nullable Object value) {
        return value == null || value == NullObject.NULL_OBJECT || isLeafClass(value.getClass());
    }

    /**
     * @return true for a class whose values hold no metadata: a scalar, an enum or a configuration
     */
    private static boolean isLeafClass(Class<?> cls) {
        return cls.isPrimitive()
                || CharSequence.class.isAssignableFrom(cls)
                || Number.class.isAssignableFrom(cls)
                || cls == Boolean.class
                || cls == Character.class
                || Enum.class.isAssignableFrom(cls)
                || UnmodifiableConfig.class.isAssignableFrom(cls);
    }

    /**
     * @return true for an array of a primitive type, whose elements hold no metadata
     */
    private static boolean isPrimitiveArray(Object value) {
        Class<?> component = value.getClass().getComponentType();
        return component != null && component.isPrimitive();
    }

    private static Iterable<?> elementsOf(Object value) {
        if (value instanceof Iterable<?> iterable) {
            return iterable;
        }
        if (value.getClass().isArray()) {
            int length = Array.getLength(value);
            List<Object> elements = new ArrayList<>(length);
            for (int i = 0; i < length; i++) {
                elements.add(Array.get(value, i));
            }
            return elements;
        }
        return List.of();
    }

    private static List<Object> append(List<Object> path, Object element) {
        List<Object> appended = new ArrayList<>(path.size() + 1);
        appended.addAll(path);
        appended.add(element);
        return Collections.unmodifiableList(appended);
    }

    // ====== types ======

    private static @Nullable Class<?> rawClassOf(Type type) {
        if (type instanceof Class<?> cls) {
            return cls;
        }
        if (type instanceof ParameterizedType parameterized
                && parameterized.getRawType() instanceof Class<?> cls) {
            return cls;
        }
        if (type instanceof GenericArrayType array) {
            Class<?> component = rawClassOf(array.getGenericComponentType());
            return component == null ? null : Array.newInstance(component, 0).getClass();
        }
        if (type instanceof WildcardType wildcard && wildcard.getUpperBounds().length > 0) {
            return rawClassOf(wildcard.getUpperBounds()[0]);
        }
        if (type instanceof TypeVariable<?> variable && variable.getBounds().length > 0) {
            return rawClassOf(variable.getBounds()[0]);
        }
        return null;
    }

    private static Type elementTypeOf(Type declared) {
        if (declared instanceof Class<?> cls && cls.isArray()) {
            return cls.getComponentType();
        }
        if (declared instanceof GenericArrayType array) {
            return array.getGenericComponentType();
        }
        return typeArgument(declared, Iterable.class, 0);
    }

    /**
     * @param type   a declared type
     * @param target a generic class or interface the type extends
     * @param index  the index of a type parameter of {@code target}
     * @return the type argument of that parameter, resolved along the hierarchy of the type, or
     *         {@code Object} when the type does not give it
     */
    static @NotNull Type typeArgument(@NotNull Type type, @NotNull Class<?> target, int index) {
        Type found = findTypeArgument(type, target, index, Map.of());
        return found == null || found instanceof TypeVariable<?> ? Object.class : found;
    }

    private static @Nullable Type findTypeArgument(Type type, Class<?> target, int index,
                                                   Map<TypeVariable<?>, Type> bindings) {
        Class<?> raw;
        Map<TypeVariable<?>, Type> local;
        if (type instanceof ParameterizedType parameterized
                && parameterized.getRawType() instanceof Class<?> cls) {
            raw = cls;
            local = new HashMap<>();
            TypeVariable<?>[] variables = cls.getTypeParameters();
            Type[] arguments = parameterized.getActualTypeArguments();
            for (int i = 0; i < variables.length && i < arguments.length; i++) {
                Type argument = arguments[i];
                local.put(variables[i], argument instanceof TypeVariable<?> variable
                        && bindings.containsKey(variable) ? bindings.get(variable) : argument);
            }
        } else if (type instanceof Class<?> cls) {
            raw = cls;
            local = Map.of();
        } else {
            Class<?> bound = rawClassOf(type);
            return bound == null ? null : findTypeArgument(bound, target, index, Map.of());
        }
        if (raw == target) {
            return local.get(target.getTypeParameters()[index]);
        }
        List<Type> supertypes = new ArrayList<>();
        if (raw.getGenericSuperclass() != null) {
            supertypes.add(raw.getGenericSuperclass());
        }
        supertypes.addAll(List.of(raw.getGenericInterfaces()));
        for (Type supertype : supertypes) {
            Class<?> superClass = rawClassOf(supertype);
            if (superClass != null && target.isAssignableFrom(superClass)) {
                Type found = findTypeArgument(supertype, target, index, local);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}
