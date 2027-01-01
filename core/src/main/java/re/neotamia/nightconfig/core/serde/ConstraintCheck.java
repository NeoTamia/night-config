package re.neotamia.nightconfig.core.serde;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.CommentLayout;
import re.neotamia.nightconfig.core.CommentPosition;
import re.neotamia.nightconfig.core.CommentTarget;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.ListComments;
import re.neotamia.nightconfig.core.SimpleCommentLayout;
import re.neotamia.nightconfig.core.UnmodifiableCommentedConfig;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.UnmodifiableListComments;
import re.neotamia.nightconfig.core.serde.FieldConstraints.Constraint;
import re.neotamia.nightconfig.core.serde.annotations.SerdeAllowedValues;
import re.neotamia.nightconfig.core.serde.annotations.SerdeAssert;
import re.neotamia.nightconfig.core.serde.annotations.SerdeConfig;
import re.neotamia.nightconfig.core.serde.annotations.SerdeDecimalMax;
import re.neotamia.nightconfig.core.serde.annotations.SerdeDecimalMin;
import re.neotamia.nightconfig.core.serde.annotations.SerdeLength;
import re.neotamia.nightconfig.core.serde.annotations.SerdeMax;
import re.neotamia.nightconfig.core.serde.annotations.SerdeMin;
import re.neotamia.nightconfig.core.serde.annotations.SerdePattern;
import re.neotamia.nightconfig.core.serde.annotations.SerdePhase;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSize;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkip;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipSerializingIf;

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
import java.util.AbstractSet;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.ListIterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiPredicate;
import java.util.function.Predicate;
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

    /** The frames of the thread; null when none, so that a conversion without frame allocates
     * nothing. */
    private static final ThreadLocal<Deque<Frame>> FRAMES = new ThreadLocal<>();

    /** Hides the frames below it: pushed by an evaluation and while it runs a check. */
    private static final Frame BARRIER = new Frame(ConstraintWalker.Direction.READ, new Object(),
        null);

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
        /** In an evaluation, the failed conditions of the assertions of the field. */
        List<EvaluationScope.Pending> failures = List.of();
        /** Set by the locating walk when it reaches the test. */
        boolean reached;
        /** Set by the locating walk to the path of the test when it is located. */
        @Nullable List<Object> path;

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
        /** The evaluation this frame collects into, null for a normal conversion. */
        private final @Nullable EvaluationScope scope;

        Frame(ConstraintWalker.Direction direction, Object engine, @Nullable Object writeSource) {
            this(direction, engine, writeSource, null);
        }

        Frame(ConstraintWalker.Direction direction, Object engine, @Nullable Object writeSource,
              @Nullable EvaluationScope scope) {
            this.direction = direction;
            this.engine = engine;
            this.writeSource = writeSource;
            this.scope = scope;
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
                test.path = null;
            }
        }
    }

    private static @Nullable Frame currentFrame() {
        Deque<Frame> frames = FRAMES.get();
        Frame frame = frames == null ? null : frames.peek();
        return frame == BARRIER ? null : frame;
    }

    private static Frame push(Frame frame) {
        Deque<Frame> frames = FRAMES.get();
        if (frames == null) {
            frames = new ArrayDeque<>();
            FRAMES.set(frames);
        }
        frames.push(frame);
        return frame;
    }

    private static void pop(Frame frame) {
        Deque<Frame> frames = FRAMES.get();
        if (frames == null) {
            return;
        }
        if (frames.peek() == frame) {
            frames.pop();
        } else {
            frames.removeFirstOccurrence(frame);
        }
        if (frames.isEmpty()) {
            FRAMES.remove();
        }
    }

    /**
     * Hides the current frames from the field hook: an evaluation starts with no frame of the
     * conversions around it, and a check it runs converts as outside any frame.
     */
    static void pushBarrier() {
        push(BARRIER);
    }

    /** Removes the barrier pushed last. */
    static void popBarrier() {
        pop(BARRIER);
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
        if (frame != null && frame.scope != null && EvaluationScope.active() != frame.scope) {
            frame = null; // the frame of an evaluation that is not the active one: hidden
        }
        if (frame != null && frame.scope != null) {
            // the outermost entry of an evaluation: everything is collected, the conversion goes on
            Test collected = new Test(instance, field, value, violatedBy(frame, field, value));
            collected.failures = frame.scope.evaluate(field, instance, value);
            frame.add(collected);
            return true;
        }
        EvaluationScope scope = EvaluationScope.active();
        if (scope != null) {
            // a conversion inside an evaluation, not its outermost entry: its assertion failures
            // are collected (not located), its constraints behave as outside a scope (E1, E4)
            scope.addFailures(List.of(), field, scope.evaluate(field, instance, value));
            scope.converted(instance);
            test = (f, i, v) -> true;
        }
        if (frame == null) {
            return test.test(field, instance, value);
        }
        if (frame.direction == ConstraintWalker.Direction.WRITE) {
            frame.add(new Test(instance, field, value, violatedBy(frame, field, value)));
            boolean passed = test.test(field, instance, value);
            if (!passed && frame.hasViolations) {
                Object root = frame.writeSource;
                List<ConstraintViolation> violations = locate(frame, root,
                    root == null ? null : root.getClass(), null);
                // pending violations that are never reported (a field only a subtype declares):
                // the failed assertion is the error, raised by the context
                if (!violations.isEmpty()) {
                    SerdeConstraintException error = new SerdeConstraintException(violations);
                    frame.raised = error;
                    throw error;
                }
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
            SerdeException error = e.getMessage().startsWith(ConstraintReader.PREFIX) ? e
                : new SerdeException(ConstraintViolation.displayPath(List.of(), field) + ": "
                    + e.getMessage(), null, List.of());
            frame.raised = error;
            throw error;
        }
    }

    private static List<ConstraintViolation> locate(Frame frame, @Nullable Object root,
                                                    @Nullable Type rootType,
                                                    @Nullable Object source) {
        return locate(frame, root, rootType, source, null).violations();
    }

    private static ConstraintLocator.Located locate(Frame frame, @Nullable Object root,
                                                    @Nullable Type rootType,
                                                    @Nullable Object source,
                                                    @Nullable EvaluationScope scope) {
        frame.resetLocations();
        Supplier<Set<Class<?>>> closure = new Supplier<>() {
            private Set<Class<?>> classes;

            @Override
            public Set<Class<?>> get() {
                if (classes == null) {
                    classes = new HashSet<>();
                    if (frame.direction == ConstraintWalker.Direction.WRITE) {
                        staticClassesOfValue(root, classes);
                    } else if (rootType != null) {
                        classes.addAll(staticClasses(rootType));
                    }
                }
                return classes;
            }
        };
        BiPredicate<Field, Object> missingDefault = null;
        if (frame.direction == ConstraintWalker.Direction.READ
            && frame.engine instanceof AbstractObjectDeserializer deserializer) {
            missingDefault = (field, instance) ->
                deserializer.findDefaultValueSupplier(null, field, instance) != null;
        }
        return ConstraintLocator.locate(frame, frame.describer(), root, rootType, closure, source,
            missingDefault, scope);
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
        EvaluationScope scope = EvaluationScope.claim(serializer);
        if (scope != null && source != null) {
            return collect(scope, new Frame(ConstraintWalker.Direction.WRITE, serializer, source,
                scope), source, source.getClass(), null, conversion);
        }
        if (EvaluationScope.active() != null) {
            // a nested entry point of an evaluation: converts as outside its frame (E4)
            return hidingEvaluation(() -> checkedWrite(serializer, source, destination,
                conversion));
        }
        return checkedWrite(serializer, source, destination, conversion);
    }

    /** Runs a conversion with the frames of an evaluation hidden from the field hook. */
    private static <T> T hidingEvaluation(Supplier<T> conversion) {
        pushBarrier();
        try {
            return conversion.get();
        } finally {
            popBarrier();
        }
    }

    private static <T> T checkedWrite(ObjectSerializer serializer, @Nullable Object source,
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
            RuntimeException failure = failureOf(frame, e);
            if (failure != null) {
                if (snapshot != null) {
                    snapshot.restore();
                }
                throw failure;
            }
            throw e;
        } finally {
            pop(frame);
        }
        if (frame.hasViolations) {
            List<ConstraintViolation> violations = locate(frame, source, source.getClass(), null);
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
        EvaluationScope scope = EvaluationScope.claim(deserializer);
        if (scope != null) {
            return collect(scope, new Frame(ConstraintWalker.Direction.READ, deserializer, null,
                scope), null, type, source, conversion);
        }
        if (EvaluationScope.active() != null) {
            return hidingEvaluation(() -> checkedRead(deserializer, type, source, conversion));
        }
        return checkedRead(deserializer, type, source, conversion);
    }

    private static <T> T checkedRead(ObjectDeserializer deserializer, Type type,
                                     @Nullable Object source, Supplier<T> conversion) {
        if (!mayReachConstraint(type)) {
            return conversion.get();
        }
        checkDeclarations(type);
        Frame frame = push(new Frame(ConstraintWalker.Direction.READ, deserializer, null));
        T result;
        try {
            result = conversion.get();
        } catch (RuntimeException e) {
            RuntimeException failure = failureOf(frame, e);
            if (failure != null) {
                throw failure;
            }
            throw e;
        } finally {
            pop(frame);
        }
        List<ConstraintViolation> violations = locate(frame, result, type, source);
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
        EvaluationScope scope = EvaluationScope.claim(deserializer);
        if (scope != null) {
            collect(scope, new Frame(ConstraintWalker.Direction.READ, deserializer, null, scope),
                destination, destination.getClass(), source, () -> {
                    conversion.run();
                    return destination;
                });
            return;
        }
        if (EvaluationScope.active() != null) {
            hidingEvaluation(() -> {
                checkedReadInto(deserializer, destination, source, conversion);
                return null;
            });
            return;
        }
        checkedReadInto(deserializer, destination, source, conversion);
    }

    private static void checkedReadInto(ObjectDeserializer deserializer, Object destination,
                                        UnmodifiableConfig source, Runnable conversion) {
        if (!mayReachConstraint(destination.getClass())) {
            conversion.run();
            return;
        }
        checkDeclarations(destination.getClass());
        ReadSnapshot snapshot = new ReadSnapshot(destination,
            ConfigKeyDescriber.of(deserializer).orElseThrow());
        Frame frame = push(new Frame(ConstraintWalker.Direction.READ, deserializer, null));
        try {
            conversion.run();
        } catch (RuntimeException e) {
            RuntimeException failure = failureOf(frame, e);
            if (failure != null) {
                snapshot.restore(failure);
                throw failure;
            }
            throw e;
        } finally {
            pop(frame);
        }
        List<ConstraintViolation> violations;
        try {
            violations = locate(frame, destination, destination.getClass(), source);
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

    /**
     * Runs the outermost conversion of an evaluation (E4): everything the hooks and the locating
     * walk find is recorded in the scope, which is marked "constraints checked"; no destination is
     * restored. On another error, what was collected before it is recorded (on read, not located:
     * there is no result to walk) and the error is raised.
     *
     * @param root the root of the walk on write, or the destination of a read into an object;
     *             null for a read of a new value (the result is walked)
     */
    private static <T> T collect(EvaluationScope scope, Frame frame, @Nullable Object root,
                                 Type rootType, @Nullable Object source, Supplier<T> conversion) {
        push(frame);
        T result;
        try {
            result = conversion.get();
        } catch (RuntimeException e) {
            pop(frame);
            try {
                if (frame.direction == ConstraintWalker.Direction.WRITE) {
                    record(scope, frame, root, rootType, null);
                } else {
                    recordNotLocated(scope, frame);
                }
            } catch (RuntimeException walk) {
                e.addSuppressed(walk); // the error of the conversion is the one to raise
            }
            RuntimeException failure = failureOf(frame, e);
            throw failure != null ? failure : e;
        } finally {
            pop(frame); // also for an Error, so that no frame is left on the thread
        }
        Object walked = root != null ? root : result;
        record(scope, frame, walked, rootType, source);
        scope.constraintsChecked = true;
        return result;
    }

    private static void record(EvaluationScope scope, Frame frame, @Nullable Object root,
                               Type rootType, @Nullable Object source) {
        ConstraintLocator.Located located;
        try {
            located = locate(frame, root, rootType, source, scope);
        } catch (RuntimeException e) {
            recordNotLocated(scope, frame);
            throw e;
        }
        scope.violations.addAll(located.violations());
        for (Test test : frame.tests) {
            if (!test.failures.isEmpty()) {
                scope.addFailures(test.path == null ? List.of() : test.path, test.field,
                    test.failures);
            }
        }
        scope.failures.addAll(located.selfFailures());
    }

    private static void recordNotLocated(EvaluationScope scope, Frame frame) {
        for (Test test : frame.tests) {
            scope.addFailures(List.of(), test.field, test.failures);
            if (test.value != null) {
                for (Constraint constraint : test.violated) {
                    scope.violations.add(ConstraintViolation.of(List.of(), test.field, constraint,
                        test.value));
                }
            }
        }
    }

    /**
     * The failure of a frame in the cause chain of an error of its conversion: the error its hook
     * raised, else a {@link SerdeConstraintException} of a nested entry point (an adapter of the
     * developer that converts through a public entry point), which this frame takes as its own.
     *
     * @return the failure to raise unwrapped, null if the error is another conversion error
     */
    private static @Nullable RuntimeException failureOf(Frame frame, Throwable error) {
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        SerdeConstraintException nested = null;
        for (Throwable t = error; t != null && seen.add(t); t = t.getCause()) {
            if (t == frame.raised) {
                return frame.raised;
            }
            if (nested == null && t instanceof SerdeConstraintException constraint) {
                nested = constraint;
            }
        }
        return nested;
    }

    // ---- skips and defaults of a write, for validate (R8) ----

    /** A serializer without state, whose default values lookup reads the annotations only. */
    private static final ObjectSerializer DEFAULTS = ObjectSerializer.blankBuilder().build();

    /**
     * Evaluates the write skip predicates of a field on its raw value, as
     * {@code SerializerContext} does before the default value.
     *
     * @return true if a write skips the field
     */
    @SuppressWarnings("unchecked")
    static boolean skipsOnWrite(Field field, Object instance, @Nullable Object value) {
        SerdeConfig config = field.getAnnotation(SerdeConfig.class);
        if (config != null) {
            try {
                Predicate<?> skip = AnnotationProcessor.resolveSerdeConfigSkipPredicate(config,
                    instance, SerdePhase.SERIALIZING, field);
                if (skip != null && ((Predicate<Object>)skip).test(value)) {
                    return true;
                }
                skip = AnnotationProcessor.resolveSerdeConfigSkipSerializingIfPredicate(config,
                    instance, field);
                if (skip != null && ((Predicate<Object>)skip).test(value)) {
                    return true;
                }
            } catch (Exception e) {
                throw new SerdeException("Failed to resolve or apply skip predicate from "
                    + "SerdeConfig for serialization of field " + field, e);
            }
        }
        try {
            SerdeSkip skipAnnotation = field.getAnnotation(SerdeSkip.class);
            if (skipAnnotation != null && ((Predicate<Object>)AnnotationProcessor
                .resolveSkipPredicate(skipAnnotation, instance, SerdePhase.SERIALIZING, field))
                .test(value)) {
                return true;
            }
            SerdeSkipSerializingIf skipIf = field.getAnnotation(SerdeSkipSerializingIf.class);
            return skipIf != null && ((Predicate<Object>)AnnotationProcessor
                .resolveSkipSerializingIfPredicate(skipIf, instance, field)).test(value);
        } catch (Exception e) {
            throw new SerdeException("Failed to resolve or apply skip predicate for "
                + "serialization of field " + field, e);
        }
    }

    /**
     * @return the value a write writes for a field: its {@code SERIALIZING} default value when one
     * applies to the raw value, else the raw value
     */
    static @Nullable Object writeDefault(Field field, Object instance, @Nullable Object value) {
        Supplier<?> supplier = DEFAULTS.findDefaultValueSupplier(value, field, instance);
        if (supplier == null) {
            return value;
        }
        try {
            return supplier.get();
        } catch (Exception e) {
            throw new SerdeException("Error in default value provider for field " + field, e);
        }
    }

    // ---- fast path (R11) ----

    /**
     * @return true if a value of the type may hold a constrained field: a constraint annotation, an
     * open declared type, or a declared type that may reach one, followed through the type
     * arguments and the component types
     */
    static boolean mayReachConstraint(Type type) {
        if (type instanceof Class<?> c && !c.isArray()) {
            if (isClosedLeaf(c)) {
                return false;
            }
            if (isContainer(c) || c == Object.class || c.isInterface()
                || Modifier.isAbstract(c.getModifiers())) {
                return true;
            }
            return !isJdk(c) && MAY_REACH.get(c);
        }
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
        return mayReach(root, false);
    }

    /**
     * The closure of the fast path from a class.
     *
     * @param withAssertions true to count the assertions as well as the constraints (the
     *                       reachability of an evaluation)
     */
    static boolean mayReach(Class<?> root, boolean withAssertions) {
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
                    if (hasConstraint(field) || withAssertions && hasAssertion(field)) {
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
        return new AbstractSet<>() {
            @Override
            public boolean add(Class<?> c) {
                if (visited.add(c)) {
                    todo.push(c);
                    return true;
                }
                return false;
            }

            @Override
            public Iterator<Class<?>> iterator() {
                return visited.iterator();
            }

            @Override
            public int size() {
                return visited.size();
            }
        };
    }

    private static boolean hasAssertion(Field field) {
        if (field.getAnnotationsByType(SerdeAssert.class).length > 0) {
            return true;
        }
        SerdeConfig config = field.getAnnotation(SerdeConfig.class);
        return config != null && config.asserts().length > 0;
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
    static boolean isClosedLeaf(Class<?> c) {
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
        Set<Class<?>> classes = new LinkedHashSet<>();
        collectClasses(type, classes);
        for (Class<?> c : classes) {
            GRAPH_CHECKED.get(c);
        }
    }

    static void checkDeclarationsOfValue(Object value) {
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
        collectClasses(type, classes, new HashSet<>());
    }

    private static void collectClasses(Type type, Set<Class<?>> classes,
                                       Set<TypeVariable<?>> variables) {
        if (type instanceof Class<?> c) {
            if (c.isArray()) {
                collectClasses(c.getComponentType(), classes, variables);
            } else if (!isClosedLeaf(c) && !isJdk(c)) {
                classes.add(c);
            }
        } else if (type instanceof ParameterizedType p) {
            collectClasses(p.getRawType(), classes, variables);
            for (Type argument : p.getActualTypeArguments()) {
                collectClasses(argument, classes, variables);
            }
        } else if (type instanceof GenericArrayType a) {
            collectClasses(a.getGenericComponentType(), classes, variables);
        } else if (type instanceof WildcardType w) {
            for (Type bound : w.getUpperBounds()) {
                collectClasses(bound, classes, variables);
            }
        } else if (type instanceof TypeVariable<?> v && variables.add(v)) {
            // the bounds of a variable, once: T extends Comparable<T> refers to itself
            for (Type bound : v.getBounds()) {
                collectClasses(bound, classes, variables);
            }
        }
    }

    private static final ClassValue<Set<Class<?>>> STATIC_CLASSES = new ClassValue<>() {
        @Override
        protected Set<Class<?>> computeValue(@NotNull Class<?> type) {
            return Set.copyOf(computeStaticClasses(type));
        }
    };

    /**
     * The classes of the developer that the declared types reach from a type, by the rules of the
     * fast path: the type arguments of a class of the JDK that is not a container are not followed.
     */
    static Set<Class<?>> staticClasses(Type type) {
        if (type instanceof Class<?> c && !c.isArray()) {
            return STATIC_CLASSES.get(c);
        }
        return computeStaticClasses(type);
    }

    private static Set<Class<?>> computeStaticClasses(Type root) {
        Deque<Class<?>> todo = new ArrayDeque<>();
        Set<Class<?>> visited = new HashSet<>();
        explore(root, visitedAdder(todo, visited));
        while (!todo.isEmpty()) {
            Class<?> type = todo.pop();
            for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
                for (Field field : c.getDeclaredFields()) {
                    if (!Modifier.isStatic(field.getModifiers()) && !field.isSynthetic()) {
                        explore(field.getGenericType(), visitedAdder(todo, visited));
                    }
                }
            }
        }
        return visited;
    }

    /** {@link #staticClasses} of the runtime root of a write, followed into its elements. */
    private static void staticClassesOfValue(@Nullable Object value, Set<Class<?>> into) {
        if (value == null) {
            return;
        }
        if (value.getClass().isArray()) {
            if (!value.getClass().getComponentType().isPrimitive()) {
                for (int i = 0, n = Array.getLength(value); i < n; i++) {
                    staticClassesOfValue(Array.get(value, i), into);
                }
            }
        } else if (value instanceof Collection<?> collection) {
            for (Object element : collection) {
                staticClassesOfValue(element, into);
            }
        } else if (value instanceof Map<?, ?> map) {
            for (Object element : map.values()) {
                staticClassesOfValue(element, into);
            }
        } else {
            into.addAll(staticClasses(value.getClass()));
        }
    }

    private static void checkGraph(Class<?> root) {
        Deque<Class<?>> todo = new ArrayDeque<>();
        Set<Class<?>> visited = new HashSet<>();
        visited.add(root);
        todo.addLast(root);
        while (!todo.isEmpty()) {
            Class<?> type = todo.pollFirst();
            for (Class<?> c = type; c != null && c != Object.class; c = c.getSuperclass()) {
                for (Field field : c.getDeclaredFields()) {
                    if (Modifier.isStatic(field.getModifiers()) || field.isSynthetic()) {
                        continue;
                    }
                    SerdeConstraints.of(field);
                    Set<Class<?>> next = new LinkedHashSet<>();
                    collectClasses(field.getGenericType(), next);
                    for (Class<?> n : next) {
                        if (visited.add(n)) {
                            todo.addLast(n);
                        }
                    }
                }
            }
        }
    }

    // ---- snapshots ----

    /**
     * Snapshot of a configuration written into: its entries, their comments and its comment layout
     * (blank lines, the positions of the comments of each key, the comments of the list items, the
     * footer). The nested configurations are replaced by the engine, not modified, so they are kept
     * by reference (R20). The restore changes only what the write changed: it removes the keys the
     * write added and puts back the values and the comments it replaced.
     */
    static final class WriteSnapshot {
        private static final CommentTarget[] TARGETS = CommentTarget.values();
        private static final CommentPosition[] POSITIONS = CommentPosition.values();

        private final Config config;
        private final Map<String, Object> entries = new LinkedHashMap<>();
        private final Map<String, String> comments = new LinkedHashMap<>();
        private final @Nullable CommentLayout layout;

        /** The number of snapshots taken: a hook for the tests of the fast path of the metadata layer (M10), read by no production code. */
        static final AtomicLong TAKEN = new AtomicLong();

        WriteSnapshot(Config config) {
            TAKEN.incrementAndGet();
            this.config = config;
            for (UnmodifiableConfig.Entry entry : config.entrySet()) {
                entries.put(entry.getKey(), entry.getRawValue());
                if (entry instanceof UnmodifiableCommentedConfig.Entry commented) {
                    comments.put(entry.getKey(), commented.getComment());
                }
            }
            layout = config instanceof CommentedConfig commented
                ? SimpleCommentLayout.copyOf(commented, false) : null;
        }

        void restore() {
            List<String> added = new ArrayList<>();
            for (UnmodifiableConfig.Entry entry : config.entrySet()) {
                if (!entries.containsKey(entry.getKey())) {
                    added.add(entry.getKey());
                }
            }
            for (String key : added) {
                config.remove(List.of(key));
            }
            for (Map.Entry<String, Object> entry : entries.entrySet()) {
                if (config.getRaw(List.of(entry.getKey())) != entry.getValue()) {
                    config.set(List.of(entry.getKey()), entry.getValue());
                }
            }
            if (!(config instanceof CommentedConfig commented)) {
                return;
            }
            for (String key : added) {
                commented.removeComment(List.of(key));
            }
            for (Map.Entry<String, String> comment : comments.entrySet()) {
                List<String> path = List.of(comment.getKey());
                if (!Objects.equals(commented.getComment(path), comment.getValue())) {
                    if (comment.getValue() == null) {
                        commented.removeComment(path);
                    } else {
                        commented.setComment(path, comment.getValue());
                    }
                }
            }
            CommentLayout current = commented.getCommentLayout();
            if (current == null || layout == null) {
                return;
            }
            for (String key : added) {
                current.removeEntry(key);
            }
            for (String key : entries.keySet()) {
                restoreLayout(current, key);
            }
            if (!Objects.equals(current.getFooterComment(), layout.getFooterComment())) {
                current.setFooterComment(layout.getFooterComment());
            }
            if (current.getBlankLinesBeforeFooter() != layout.getBlankLinesBeforeFooter()) {
                current.setBlankLinesBeforeFooter(layout.getBlankLinesBeforeFooter());
            }
        }

        private void restoreLayout(CommentLayout current, String key) {
            for (CommentTarget target : TARGETS) {
                for (CommentPosition position : POSITIONS) {
                    if (target == CommentTarget.KEY && position == CommentPosition.BEFORE) {
                        continue; // the comment of the key, restored with the comments
                    }
                    String old = layout.getComment(key, target, position);
                    if (!Objects.equals(current.getComment(key, target, position), old)) {
                        current.setComment(key, target, position, old);
                    }
                }
            }
            if (current.getBlankLinesBefore(key) != layout.getBlankLinesBefore(key)) {
                current.setBlankLinesBefore(key, layout.getBlankLinesBefore(key));
            }
            UnmodifiableListComments old = layout.getListComments(key);
            UnmodifiableListComments now = current.getListComments(key);
            if (sameListComments(old, now)) {
                return;
            }
            current.removeListComments(key);
            if (old != null && !old.isEmpty()) {
                ListComments restored = current.getOrCreateListComments(key);
                for (int index : old.indices()) {
                    restored.setAbove(index, old.getAbove(index));
                    restored.setInline(index, old.getInline(index));
                }
                restored.setFingerprint(old.getFingerprint());
            }
        }

        private static boolean sameListComments(@Nullable UnmodifiableListComments a,
                                                @Nullable UnmodifiableListComments b) {
            boolean aEmpty = a == null || a.isEmpty();
            boolean bEmpty = b == null || b.isEmpty();
            if (aEmpty || bEmpty) {
                return aEmpty && bEmpty;
            }
            if (!a.indices().equals(b.indices())
                || !Objects.equals(a.getFingerprint(), b.getFingerprint())) {
                return false;
            }
            for (int index : a.indices()) {
                if (!Objects.equals(a.getAbove(index), b.getAbove(index))
                    || !Objects.equals(a.getInline(index), b.getInline(index))) {
                    return false;
                }
            }
            return true;
        }
    }

    /**
     * Snapshot of an object read into (R8b): the values of the non-static fields of the object
     * and of every section object reachable from it through the described entries, and the content
     * of the collections, maps and arrays held by these entries. The walk follows the description
     * only (never a transient field nor a field the describer does not list), iteratively, with a
     * set of the objects already seen.
     */
    static final class ReadSnapshot {
        private final List<Object[]> fields = new ArrayList<>(); // {instance, field, value}
        private final List<Object[]> containers = new ArrayList<>(); // {container, copy}

        ReadSnapshot(Object root, ConfigKeyDescriber describer) {
            Map<Class<?>, TypeKeys> described = new HashMap<>();
            Set<Object> visited = Collections.newSetFromMap(new IdentityHashMap<>());
            Deque<Object> todo = new ArrayDeque<>();
            todo.push(root);
            while (!todo.isEmpty()) {
                Object value = todo.pop();
                if (!visited.add(value)) {
                    continue;
                }
                try {
                    visit(value, describer, described, todo);
                } catch (RuntimeException e) {
                    // a container or a describer that refuses to be read: left as it is
                }
            }
        }

        private void visit(Object value, ConfigKeyDescriber describer,
                           Map<Class<?>, TypeKeys> described, Deque<Object> todo) {
            Class<?> type = value.getClass();
            if (value instanceof Collection<?> collection) {
                List<Object> copy = new ArrayList<>(collection.size());
                for (Object element : collection) {
                    copy.add(element);
                }
                containers.add(new Object[] {value, copy});
                pushAll(copy, todo);
            } else if (value instanceof Map<?, ?> map) {
                List<Object[]> copy = new ArrayList<>(map.size());
                for (Map.Entry<?, ?> entry : map.entrySet()) {
                    copy.add(new Object[] {entry.getKey(), entry.getValue()});
                    push(entry.getValue(), todo);
                }
                containers.add(new Object[] {value, copy});
            } else if (type.isArray()) {
                int length = Array.getLength(value);
                Object copy = Array.newInstance(type.getComponentType(), length);
                System.arraycopy(value, 0, copy, 0, length);
                containers.add(new Object[] {value, copy});
                if (!type.getComponentType().isPrimitive()) {
                    pushAll(Arrays.asList((Object[])copy), todo);
                }
            } else if (!isClosedLeaf(type) && !isJdk(type)) {
                TypeKeys keys = described.computeIfAbsent(type, describer::describe);
                if (!(keys instanceof TypeKeys.Section section)) {
                    return;
                }
                if (!type.isRecord()) {
                    for (Class<?> c = type; c != null && c != Object.class;
                         c = c.getSuperclass()) {
                        for (Field field : c.getDeclaredFields()) {
                            if (Modifier.isStatic(field.getModifiers())) {
                                continue;
                            }
                            Object fieldValue = ConstraintWalker.read(field, value);
                            if (fieldValue != ConstraintWalker.INACCESSIBLE) {
                                fields.add(new Object[] {value, field, fieldValue});
                            }
                        }
                    }
                }
                for (KeyEntry entry : section.entries()) {
                    Field field = entry.field();
                    if (field == null || entry.readSkip() == KeyEntry.Skip.ALWAYS) {
                        continue; // an entry the read never touches (a transient field of Gson) is not walked
                    }
                    Object fieldValue = ConstraintWalker.read(field, value);
                    if (fieldValue != ConstraintWalker.INACCESSIBLE) {
                        push(fieldValue, todo);
                    }
                }
            }
        }

        private static void pushAll(List<?> values, Deque<Object> todo) {
            for (Object value : values) {
                push(value, todo);
            }
        }

        /** Queues a value that may hold state to restore: not null, not a scalar. */
        private static void push(@Nullable Object value, Deque<Object> todo) {
            if (value != null && !isClosedLeaf(value.getClass())) {
                todo.push(value);
            }
        }

        /** Restores the state; an operation a container refuses is suppressed into the error. */
        void restore(Throwable error) {
            for (Object[] state : fields) {
                Field field = (Field)state[1];
                try {
                    Object current = field.get(state[0]);
                    boolean same = field.getType().isPrimitive()
                        ? Objects.equals(current, state[2]) : current == state[2];
                    if (!same) {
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
                    // an iterator, not get(i): linear on a LinkedList too
                    ListIterator<Object> current = list.listIterator();
                    for (Object element : old) {
                        if (current.next() != element) {
                            current.set(element);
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
