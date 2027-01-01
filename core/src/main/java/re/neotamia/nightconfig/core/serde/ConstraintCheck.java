package re.neotamia.nightconfig.core.serde;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableCommentedConfig;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.FieldConstraints.Constraint;
import re.neotamia.nightconfig.core.serde.annotations.SerdeAllowedValues;
import re.neotamia.nightconfig.core.serde.annotations.SerdeDecimalMax;
import re.neotamia.nightconfig.core.serde.annotations.SerdeDecimalMin;
import re.neotamia.nightconfig.core.serde.annotations.SerdeLength;
import re.neotamia.nightconfig.core.serde.annotations.SerdeMax;
import re.neotamia.nightconfig.core.serde.annotations.SerdeMin;
import re.neotamia.nightconfig.core.serde.annotations.SerdePattern;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSize;

import java.io.File;
import java.lang.annotation.Annotation;
import java.lang.reflect.Array;
import java.lang.reflect.Field;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URI;
import java.net.URL;
import java.nio.file.Path;
import java.time.temporal.Temporal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * The calls of the constraint check in the default engine (research R11, R12, R13, R20, R21;
 * contract constraints-api § 8).
 * <p>
 * The public entry points of {@link ObjectSerializer} and {@link ObjectDeserializer} route their
 * conversion through {@link #write} and {@link #read}: the declarations of the root are checked
 * before the conversion, a frame on a per-thread stack collects the tests of the field hook
 * ({@link #checkField}) of both contexts during it, and the locating walk gives the paths after it.
 * On a constraint error, the destination is restored before the error is raised: the entries and
 * comments of a configuration on write, the fields and the containers of an object on read.
 * <p>
 * The fast path: when the root cannot reach a constraint, nothing is checked, copied nor walked.
 */
final class ConstraintCheck {

    /** The assertion test of a context: {@code assertField} of the serializer or deserializer. */
    @FunctionalInterface
    interface AssertionTest {
        /**
         * @return false if an assertion of the field refuses the value
         */
        boolean test(Field field, Object instance, Object value);
    }

    private static final List<Class<? extends Annotation>> ANNOTATIONS = List.of(SerdeMin.class,
        SerdeMax.class, SerdeDecimalMin.class, SerdeDecimalMax.class, SerdeLength.class,
        SerdeSize.class, SerdePattern.class, SerdeAllowedValues.class);

    private static final ThreadLocal<Deque<Frame>> FRAMES =
        ThreadLocal.withInitial(ArrayDeque::new);

    private static final ClassValue<Boolean> MAY_REACH = new ClassValue<>() {
        @Override
        protected Boolean computeValue(@NotNull Class<?> type) {
            return computeMayReach(type);
        }
    };

    private static final ClassValue<Boolean> GRAPH_CHECKED = new ClassValue<>() {
        @Override
        protected Boolean computeValue(@NotNull Class<?> type) {
            checkGraph(type);
            return Boolean.TRUE;
        }
    };

    private ConstraintCheck() {
    }

    // ---- frames and tests ----

    /** One call of the field hook in a frame. */
    static final class Test {
        final Object instance;
        final Field field;
        final @Nullable Object value;
        final List<Constraint> violated;
        /** Set by the locating walk when it reaches the test. */
        boolean reached;

        Test(Object instance, Field field, @Nullable Object value, List<Constraint> violated) {
            this.instance = instance;
            this.field = field;
            this.value = value;
            this.violated = violated;
        }
    }

    /** The tests of the field hook during one conversion of an entry point. */
    static final class Frame {
        final ConstraintWalker.Direction direction;
        private final Object engine;
        private final @Nullable Object writeSource;
        private final List<Test> tests = new ArrayList<>();
        private final Map<Object, Map<Field, List<Test>>> byInstance = new IdentityHashMap<>();
        private boolean hasViolations;
        /** The error that the hook raised, to find in the cause chain of the conversion. */
        private @Nullable RuntimeException raised;

        Frame(ConstraintWalker.Direction direction, Object engine, @Nullable Object writeSource) {
            this.direction = direction;
            this.engine = engine;
            this.writeSource = writeSource;
        }

        List<Test> tests() {
            return tests;
        }

        boolean tested(Object instance) {
            return byInstance.containsKey(instance);
        }

        List<Test> testsOf(Object instance, Field field) {
            Map<Field, List<Test>> fields = byInstance.get(instance);
            if (fields == null) {
                return List.of();
            }
            return fields.getOrDefault(field, List.of());
        }

        void add(Test test) {
            tests.add(test);
            byInstance.computeIfAbsent(test.instance, i -> new LinkedHashMap<>())
                .computeIfAbsent(test.field, f -> new ArrayList<>(1)).add(test);
            hasViolations |= !test.violated.isEmpty();
        }

        private ConfigKeyDescriber describer() {
            return ConfigKeyDescriber.of(engine).orElseThrow();
        }

        private void resetLocations() {
            for (Test test : tests) {
                test.reached = false;
            }
        }
    }

    private static @Nullable Frame currentFrame() {
        return FRAMES.get().peek();
    }

    private static Frame push(Frame frame) {
        FRAMES.get().push(frame);
        return frame;
    }

    private static void pop(Frame frame) {
        Deque<Frame> frames = FRAMES.get();
        if (frames.peek() == frame) {
            frames.pop();
        } else {
            frames.remove(frame);
        }
    }

    /**
     * The field hook of {@link SerializerContext} and {@link DeserializerContext}: replaces their
     * assertion test. Outside a frame, runs the test unchanged. In a frame, counts the test of the
     * (instance, field) and records the constraint violations of the value: on write, the
     * constraints before the assertions, and a failed assertion while violations are pending raises
     * them; on read, the assertions first, then the constraints if they pass.
     *
     * @param field    the field converted
     * @param instance the instance of the field
     * @param value    the value written or assigned
     * @param test     the assertion test of the context
     * @return the result of the assertion test
     */
    static boolean checkField(Field field, Object instance, Object value, AssertionTest test) {
        Frame frame = currentFrame();
        if (frame == null) {
            return test.test(field, instance, value);
        }
        if (frame.direction == ConstraintWalker.Direction.WRITE) {
            frame.add(new Test(instance, field, value, violatedBy(frame, field, value)));
            boolean passed = test.test(field, instance, value);
            if (!passed && frame.hasViolations) {
                SerdeConstraintException error = new SerdeConstraintException(locate(frame,
                    frame.writeSource, null));
                frame.raised = error;
                throw error;
            }
            return passed;
        }
        if (!test.test(field, instance, value)) {
            return false;
        }
        frame.add(new Test(instance, field, value, violatedBy(frame, field, value)));
        return true;
    }

    private static List<Constraint> violatedBy(Frame frame, Field field, @Nullable Object value) {
        try {
            return SerdeConstraints.of(field).violatedBy(value);
        } catch (SerdeException e) {
            // an inconsistent declaration of an open type, or a pattern that exhausted the stack
            SerdeException error = e.getMessage().startsWith("Invalid constraint on field ") ? e
                : new SerdeException(ConstraintViolation.displayPath(List.of(), field) + ": "
                    + e.getMessage(), null, List.of());
            frame.raised = error;
            throw error;
        }
    }

    private static List<ConstraintViolation> locate(Frame frame, @Nullable Object root,
                                                    @Nullable Object source) {
        frame.resetLocations();
        java.util.function.BiPredicate<Field, Object> missingDefault = null;
        if (frame.direction == ConstraintWalker.Direction.READ
            && frame.engine instanceof AbstractObjectDeserializer deserializer) {
            missingDefault = (field, instance) ->
                deserializer.findDefaultValueSupplier(null, field, instance) != null;
        }
        return ConstraintLocator.locate(frame, frame.describer(), root, source, missingDefault);
    }

    // ---- write ----

    /**
     * Writes through a conversion of the serializer, with the check of the constraints.
     *
     * @param serializer  the engine
     * @param source      the value written
     * @param destination the configuration written into, null if the conversion creates it
     * @param conversion  the conversion, unchanged
     * @return the result of the conversion
     * @throws SerdeConstraintException if a written value violates a constraint; the destination is
     *                                  then restored to its state before the write
     */
    static <T> T write(ObjectSerializer serializer, @Nullable Object source,
                       @Nullable Config destination, Supplier<T> conversion) {
        if (source == null || !rootMayReachConstraint(source)) {
            return conversion.get();
        }
        checkDeclarationsOfValue(source);
        WriteSnapshot snapshot = destination == null ? null : new WriteSnapshot(destination);
        Frame frame = push(new Frame(ConstraintWalker.Direction.WRITE, serializer, source));
        T result;
        try {
            result = conversion.get();
        } catch (RuntimeException e) {
            RuntimeException raised = frame.raised;
            if (raised != null && inCauseChain(e, raised)) {
                if (snapshot != null) {
                    snapshot.restore();
                }
                throw raised;
            }
            throw e;
        } finally {
            pop(frame);
        }
        if (frame.hasViolations) {
            List<ConstraintViolation> violations = locate(frame, source, null);
            if (!violations.isEmpty()) {
                if (snapshot != null) {
                    snapshot.restore();
                }
                throw new SerdeConstraintException(violations);
            }
        }
        return result;
    }

    /**
     * {@link #write(ObjectSerializer, Object, Config, Supplier)}, for a conversion without
     * result.
     */
    static void write(ObjectSerializer serializer, @Nullable Object source,
                      @Nullable Config destination, Runnable conversion) {
        write(serializer, source, destination, () -> {
            conversion.run();
            return null;
        });
    }

    // ---- read ----

    /**
     * Reads a new value through a conversion of the deserializer, with the check of the
     * constraints.
     *
     * @param deserializer the engine
     * @param type         the target type
     * @param source       the raw value read
     * @param conversion   the conversion, unchanged
     * @return the result of the conversion
     * @throws SerdeConstraintException if a value read violates a constraint
     */
    static <T> T read(ObjectDeserializer deserializer, Type type, @Nullable Object source,
                      Supplier<T> conversion) {
        if (!mayReachConstraint(type)) {
            return conversion.get();
        }
        checkDeclarations(type);
        Frame frame = push(new Frame(ConstraintWalker.Direction.READ, deserializer, null));
        T result;
        try {
            result = conversion.get();
        } catch (RuntimeException e) {
            RuntimeException raised = frame.raised;
            if (raised != null && inCauseChain(e, raised)) {
                throw raised;
            }
            throw e;
        } finally {
            pop(frame);
        }
        List<ConstraintViolation> violations = locate(frame, result, source);
        if (!violations.isEmpty()) {
            throw new SerdeConstraintException(violations);
        }
        return result;
    }

    /**
     * Reads into an existing object through a conversion of the deserializer, with the check of
     * the constraints. On a constraint error, or an inconsistent declaration found during or after
     * the conversion, the object is restored to its state before the read (R8b).
     *
     * @param deserializer the engine
     * @param destination  the object read into
     * @param source       the configuration read
     * @param conversion   the conversion, unchanged
     * @throws SerdeConstraintException if a value read violates a constraint
     */
    static void readInto(ObjectDeserializer deserializer, Object destination,
                     UnmodifiableConfig source, Runnable conversion) {
        if (!mayReachConstraint(destination.getClass())) {
            conversion.run();
            return;
        }
        checkDeclarations(destination.getClass());
        ReadSnapshot snapshot = new ReadSnapshot(destination);
        Frame frame = push(new Frame(ConstraintWalker.Direction.READ, deserializer, null));
        try {
            conversion.run();
        } catch (RuntimeException e) {
            RuntimeException raised = frame.raised;
            if (raised != null && inCauseChain(e, raised)) {
                snapshot.restore(raised);
                throw raised;
            }
            throw e;
        } finally {
            pop(frame);
        }
        List<ConstraintViolation> violations;
        try {
            violations = locate(frame, destination, source);
        } catch (SerdeException e) {
            snapshot.restore(e);
            throw e;
        }
        if (!violations.isEmpty()) {
            SerdeConstraintException error = new SerdeConstraintException(violations);
            snapshot.restore(error);
            throw error;
        }
    }

    private static boolean inCauseChain(Throwable error, Throwable searched) {
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable t = error; t != null && seen.add(t); t = t.getCause()) {
            if (t == searched) {
                return true;
            }
        }
        return false;
    }

    // ---- fast path (R11) ----

    /**
     * @return true if a value of the type may hold a constrained field: a constraint annotation, an
     * open declared type, or a declared type that may reach one, followed through the type
     * arguments and the component types
     */
    static boolean mayReachConstraint(Type type) {
        Set<Class<?>> classes = new HashSet<>();
        if (explore(type, classes)) {
            return true;
        }
        for (Class<?> c : classes) {
            if (MAY_REACH.get(c)) {
                return true;
            }
        }
        return false;
    }

    /**
     * @return true if a runtime value, the root of a write, may hold a constrained field: a
     * collection, a map or an array is followed into its elements
     */
    static boolean rootMayReachConstraint(@Nullable Object value) {
        if (value == null) {
            return false;
        }
        Class<?> type = value.getClass();
        if (type.isArray()) {
            Class<?> component = type.getComponentType();
            if (component.isPrimitive()) {
                return false;
            }
            if (mayReachConstraint(component) && component != Object.class
                && !component.isInterface() && !Modifier.isAbstract(component.getModifiers())) {
                return true;
            }
            for (int i = 0, n = Array.getLength(value); i < n; i++) {
                if (rootMayReachConstraint(Array.get(value, i))) {
                    return true;
                }
            }
            return false;
        }
        if (value instanceof Collection<?> collection) {
            for (Object element : collection) {
                if (rootMayReachConstraint(element)) {
                    return true;
                }
            }
            return false;
        }
        if (value instanceof Map<?, ?> map) {
            for (Object element : map.values()) {
                if (rootMayReachConstraint(element)) {
                    return true;
                }
            }
            return false;
        }
        return mayReachConstraint(type);
    }

    private static boolean computeMayReach(Class<?> root) {
        Deque<Class<?>> todo = new ArrayDeque<>();
        Set<Class<?>> visited = new HashSet<>();
        if (explore(root, visitedAdder(todo, visited))) {
            return true;
        }
        while (!todo.isEmpty()) {
            Class<?> type = todo.pop();
            for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
                for (Field field : c.getDeclaredFields()) {
                    if (Modifier.isStatic(field.getModifiers()) || field.isSynthetic()) {
                        continue;
                    }
                    if (hasConstraint(field)) {
                        return true;
                    }
                    if (explore(field.getGenericType(), visitedAdder(todo, visited))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** A set that queues the classes not seen yet. */
    private static Set<Class<?>> visitedAdder(Deque<Class<?>> todo, Set<Class<?>> visited) {
        return new java.util.AbstractSet<>() {
            @Override
            public boolean add(Class<?> c) {
                if (visited.add(c)) {
                    todo.push(c);
                    return true;
                }
                return false;
            }

            @Override
            public java.util.Iterator<Class<?>> iterator() {
                return visited.iterator();
            }

            @Override
            public int size() {
                return visited.size();
            }
        };
    }

    private static boolean hasConstraint(Field field) {
        for (Class<? extends Annotation> annotation : ANNOTATIONS) {
            if (field.isAnnotationPresent(annotation)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Explores a declared type: adds the classes of the developer to follow, and tells whether the
     * type is open (a value of any class may be found there).
     *
     * @return true if the type is open
     */
    private static boolean explore(Type type, Set<Class<?>> classes) {
        if (type instanceof Class<?> c) {
            if (c.isArray()) {
                return explore(c.getComponentType(), classes);
            }
            if (isClosedLeaf(c)) {
                return false;
            }
            if (isContainer(c)) {
                return true; // a raw container: its elements are of any class
            }
            if (c == Object.class || c.isInterface() || Modifier.isAbstract(c.getModifiers())) {
                return true;
            }
            if (isJdk(c)) {
                return false;
            }
            classes.add(c);
            return false;
        }
        if (type instanceof ParameterizedType p) {
            Class<?> raw = (Class<?>)p.getRawType();
            boolean open = false;
            if (!isContainer(raw)) {
                if (isClosedLeaf(raw) || isJdk(raw)) {
                    return false;
                }
                open = explore(raw, classes);
            }
            for (Type argument : p.getActualTypeArguments()) {
                open |= explore(argument, classes);
            }
            return open;
        }
        if (type instanceof GenericArrayType a) {
            return explore(a.getGenericComponentType(), classes);
        }
        // a type variable or a wildcard
        return type instanceof TypeVariable<?> || type instanceof WildcardType;
    }

    private static boolean isContainer(Class<?> c) {
        return Collection.class.isAssignableFrom(c) || Map.class.isAssignableFrom(c)
            || Iterable.class.isAssignableFrom(c);
    }

    /** The scalar and standard classes of the default engine, the enums, the configurations. */
    private static boolean isClosedLeaf(Class<?> c) {
        return c.isPrimitive() || c.isEnum() || Enum.class.isAssignableFrom(c)
            || c == String.class || c == Character.class || c == Boolean.class
            || Number.class.isAssignableFrom(c) && c.getName().startsWith("java.")
            || c == Void.class || c == UUID.class || c == BigInteger.class
            || c == BigDecimal.class || Temporal.class.isAssignableFrom(c) || c == File.class
            || Path.class.isAssignableFrom(c) || c == URL.class || c == URI.class
            || UnmodifiableConfig.class.isAssignableFrom(c);
    }

    /** @return true for a class of the JDK, never descended into */
    static boolean isJdk(Class<?> c) {
        String name = c.getName();
        return name.startsWith("java.") || name.startsWith("javax.") || name.startsWith("jdk.")
            || name.startsWith("sun.") || name.startsWith("com.sun.");
    }

    // ---- declarations (R13) ----

    /**
     * Reads the constraints of every non-static field of every class reachable from a declared
     * type, through the declared types of the fields (type arguments and component types
     * included). Cached per class.
     *
     * @param type the root type
     * @throws SerdeException for the first inconsistent declaration
     */
    static void checkDeclarations(Type type) {
        Set<Class<?>> classes = new java.util.LinkedHashSet<>();
        collectClasses(type, classes);
        for (Class<?> c : classes) {
            GRAPH_CHECKED.get(c);
        }
    }

    private static void checkDeclarationsOfValue(Object value) {
        Class<?> type = value.getClass();
        if (type.isArray()) {
            if (!type.getComponentType().isPrimitive()) {
                checkDeclarations(type.getComponentType());
                for (int i = 0, n = Array.getLength(value); i < n; i++) {
                    Object element = Array.get(value, i);
                    if (element != null) {
                        checkDeclarationsOfValue(element);
                    }
                }
            }
        } else if (value instanceof Collection<?> collection) {
            for (Object element : collection) {
                if (element != null) {
                    checkDeclarationsOfValue(element);
                }
            }
        } else if (value instanceof Map<?, ?> map) {
            for (Object element : map.values()) {
                if (element != null) {
                    checkDeclarationsOfValue(element);
                }
            }
        } else {
            checkDeclarations(type);
        }
    }

    /** Collects the classes of the developer named by a declared type. */
    private static void collectClasses(Type type, Set<Class<?>> classes) {
        if (type instanceof Class<?> c) {
            if (c.isArray()) {
                collectClasses(c.getComponentType(), classes);
            } else if (!isClosedLeaf(c) && !isJdk(c)) {
                classes.add(c);
            }
        } else if (type instanceof ParameterizedType p) {
            collectClasses(p.getRawType(), classes);
            for (Type argument : p.getActualTypeArguments()) {
                collectClasses(argument, classes);
            }
        } else if (type instanceof GenericArrayType a) {
            collectClasses(a.getGenericComponentType(), classes);
        } else if (type instanceof WildcardType w) {
            for (Type bound : w.getUpperBounds()) {
                collectClasses(bound, classes);
            }
        }
    }

    private static void checkGraph(Class<?> root) {
        Deque<Class<?>> todo = new ArrayDeque<>();
        Set<Class<?>> visited = new HashSet<>();
        visited.add(root);
        todo.push(root);
        while (!todo.isEmpty()) {
            Class<?> type = todo.pop();
            for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
                for (Field field : c.getDeclaredFields()) {
                    if (Modifier.isStatic(field.getModifiers()) || field.isSynthetic()) {
                        continue;
                    }
                    SerdeConstraints.of(field);
                    Set<Class<?>> next = new java.util.LinkedHashSet<>();
                    collectClasses(field.getGenericType(), next);
                    for (Class<?> n : next) {
                        if (visited.add(n)) {
                            todo.push(n);
                        }
                    }
                }
            }
        }
    }

    // ---- snapshots ----

    /** Shallow snapshot of a configuration: its entries and its comments (R20). */
    private static final class WriteSnapshot {
        private final Config config;
        private final List<Map.Entry<String, Object>> entries = new ArrayList<>();
        private final Map<String, String> comments = new LinkedHashMap<>();

        WriteSnapshot(Config config) {
            this.config = config;
            for (UnmodifiableConfig.Entry entry : config.entrySet()) {
                entries.add(new java.util.AbstractMap.SimpleEntry<>(entry.getKey(),
                    entry.<Object>getRawValue()));
                if (entry instanceof UnmodifiableCommentedConfig.Entry commented
                    && commented.getComment() != null) {
                    comments.put(entry.getKey(), commented.getComment());
                }
            }
        }

        void restore() {
            config.clear();
            if (config instanceof CommentedConfig commented) {
                commented.clearComments();
            }
            for (Map.Entry<String, Object> entry : entries) {
                config.set(List.of(entry.getKey()), entry.getValue());
            }
            if (config instanceof CommentedConfig commented) {
                for (Map.Entry<String, String> comment : comments.entrySet()) {
                    commented.setComment(List.of(comment.getKey()), comment.getValue());
                }
            }
        }
    }

    /**
     * Snapshot of an object read into: the values of the non-static fields of the object and of
     * every object of the developer reachable from it, and the content of every collection, map
     * and array reachable from these fields (R8b).
     */
    private static final class ReadSnapshot {
        private final List<Object[]> fields = new ArrayList<>(); // {instance, field, value}
        private final List<Object[]> containers = new ArrayList<>(); // {container, copy}
        private final Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());

        ReadSnapshot(Object root) {
            visit(root);
        }

        private void visit(@Nullable Object value) {
            if (value == null || !visited.add(value)) {
                return;
            }
            Class<?> type = value.getClass();
            if (value instanceof List<?> list) {
                containers.add(new Object[] {value, new ArrayList<>(list)});
                list.forEach(this::visit);
            } else if (value instanceof Collection<?> collection) {
                containers.add(new Object[] {value, new ArrayList<>(collection)});
                collection.forEach(this::visit);
            } else if (value instanceof Map<?, ?> map) {
                containers.add(new Object[] {value, new ArrayList<>(map.entrySet().stream()
                    .map(e -> new Object[] {e.getKey(), e.getValue()}).toList())});
                map.values().forEach(this::visit);
            } else if (type.isArray()) {
                int length = Array.getLength(value);
                Object copy = Array.newInstance(type.getComponentType(), length);
                System.arraycopy(value, 0, copy, 0, length);
                containers.add(new Object[] {value, copy});
                if (!type.getComponentType().isPrimitive()) {
                    for (int i = 0; i < length; i++) {
                        visit(Array.get(value, i));
                    }
                }
            } else if (!isClosedLeaf(type) && !isJdk(type)) {
                for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
                    for (Field field : c.getDeclaredFields()) {
                        if (Modifier.isStatic(field.getModifiers())) {
                            continue;
                        }
                        Object fieldValue = ConstraintWalker.read(field, value);
                        if (fieldValue == ConstraintWalker.INACCESSIBLE) {
                            continue;
                        }
                        if (!type.isRecord()) {
                            fields.add(new Object[] {value, field, fieldValue});
                        }
                        visit(fieldValue);
                    }
                }
            }
        }

        /** Restores the state; an operation a container refuses is suppressed into the error. */
        void restore(Throwable error) {
            for (Object[] state : fields) {
                Field field = (Field)state[1];
                try {
                    if (field.get(state[0]) != state[2]) {
                        field.set(state[0], state[2]);
                    }
                } catch (ReflectiveOperationException | RuntimeException e) {
                    error.addSuppressed(e);
                }
            }
            for (Object[] state : containers) {
                try {
                    restoreContainer(state[0], state[1]);
                } catch (RuntimeException e) {
                    error.addSuppressed(e);
                }
            }
        }

        @SuppressWarnings({"unchecked", "rawtypes"})
        private static void restoreContainer(Object container, Object copy) {
            if (container instanceof List list) {
                List<Object> old = (List<Object>)copy;
                if (list.size() == old.size()) {
                    for (int i = 0; i < old.size(); i++) {
                        if (list.get(i) != old.get(i)) {
                            list.set(i, old.get(i));
                        }
                    }
                } else {
                    list.clear();
                    list.addAll(old);
                }
            } else if (container instanceof Collection collection) {
                List<Object> old = (List<Object>)copy;
                if (!sameElements(collection, old)) {
                    collection.clear();
                    collection.addAll(old);
                }
            } else if (container instanceof Map map) {
                List<Object[]> old = (List<Object[]>)copy;
                boolean sameKeys = map.size() == old.size();
                for (Object[] entry : old) {
                    sameKeys &= map.containsKey(entry[0]);
                }
                if (sameKeys) {
                    for (Object[] entry : old) {
                        if (map.get(entry[0]) != entry[1]) {
                            map.put(entry[0], entry[1]);
                        }
                    }
                } else {
                    map.clear();
                    for (Object[] entry : old) {
                        map.put(entry[0], entry[1]);
                    }
                }
            } else {
                int length = Array.getLength(copy);
                boolean primitive = container.getClass().getComponentType().isPrimitive();
                for (int i = 0; i < length; i++) {
                    Object old = Array.get(copy, i);
                    Object current = Array.get(container, i);
                    if (primitive ? !old.equals(current) : old != current) {
                        Array.set(container, i, old);
                    }
                }
            }
        }

        private static boolean sameElements(Collection<?> collection, List<Object> old) {
            if (collection.size() != old.size()) {
                return false;
            }
            int i = 0;
            for (Object element : collection) {
                if (element != old.get(i++)) {
                    return false;
                }
            }
            return true;
        }
    }
}
