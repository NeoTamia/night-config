package re.neotamia.nightconfig.core.serde;

import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.serde.annotations.SerdeAssert;
import re.neotamia.nightconfig.core.serde.annotations.SerdeAssert.AssertThat;
import re.neotamia.nightconfig.core.serde.annotations.SerdeConfig;
import re.neotamia.nightconfig.core.serde.annotations.SerdePhase;

import java.lang.annotation.Annotation;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.Predicate;

/**
 * The collecting mode of an evaluation (research R19, contract constraints-api § 10, E1, E4 to
 * E6).
 * <p>
 * A scope is active on its thread for the duration of one call of {@link SerdeEvaluator}: a stack
 * of scopes in a {@link ThreadLocal}, opened before the conversion and closed in a
 * {@code finally} block. Inside a scope, the field hook of the default engine evaluates the
 * assertions itself, records one failure per failed condition and lets the conversion go on. The
 * scope is suspended while it runs the {@code CUSTOM} checks, so that a conversion started by a
 * check behaves as usual.
 * <p>
 * Only the outermost entry point of the engine of the evaluation ({@link #claim}) records the
 * constraint violations in the scope and marks it "constraints checked" (E4).
 */
final class EvaluationScope {

    private static final ThreadLocal<Deque<EvaluationScope>> SCOPES =
        ThreadLocal.withInitial(ArrayDeque::new);

    /** One failed condition, before its path is known. */
    record Pending(SerdeAssert assertion, AssertThat condition, @Nullable Object value,
                   @Nullable Throwable cause) {
    }

    final SerdePhase phase;
    private final Object owner;
    private boolean claimed;
    private int suspended;
    boolean constraintsChecked;
    final List<AssertionFailure> failures = new ArrayList<>();
    final List<ConstraintViolation> violations = new ArrayList<>();

    private EvaluationScope(SerdePhase phase, Object owner) {
        this.phase = phase;
        this.owner = owner;
    }

    /**
     * Opens a scope on the current thread.
     *
     * @param phase the phase of the conversion evaluated
     * @param owner the engine whose outermost entry point records the constraints
     */
    static EvaluationScope open(SerdePhase phase, Object owner) {
        EvaluationScope scope = new EvaluationScope(phase, owner);
        SCOPES.get().push(scope);
        return scope;
    }

    /** Closes the scope; the previous one, if any, is active again. */
    void close() {
        Deque<EvaluationScope> scopes = SCOPES.get();
        scopes.remove(this);
        if (scopes.isEmpty()) {
            SCOPES.remove();
        }
    }

    /** @return the scope of the current thread, null if none or if it is suspended */
    static @Nullable EvaluationScope active() {
        EvaluationScope scope = SCOPES.get().peek();
        if (scope == null) {
            SCOPES.remove();
            return null;
        }
        return scope.suspended == 0 ? scope : null;
    }

    /**
     * Claims the active scope for the outermost entry point of its engine.
     *
     * @param engine the engine of the entry point
     * @return the scope, or null if there is none, if it belongs to another engine, or if an entry
     * point already claimed it (a nested entry point behaves as outside a scope)
     */
    static @Nullable EvaluationScope claim(Object engine) {
        EvaluationScope scope = active();
        if (scope == null || scope.claimed || scope.owner != engine) {
            return null;
        }
        scope.claimed = true;
        return scope;
    }

    /** @return what the scope collected, as the partial evaluation of a stopped call */
    ModelEvaluation partial() {
        return new ModelEvaluation(null, failures, violations, phase);
    }

    /** Records failures with a path, empty if not located. */
    void addFailures(List<Object> path, Field field, List<Pending> pending) {
        for (Pending p : pending) {
            failures.add(AssertionFailure.of(path, field, p.assertion(), p.condition(), phase,
                p.value(), p.cause()));
        }
    }

    /**
     * Evaluates the assertions of a field on a value (E5): each annotation of the phase, in
     * declaration order, is resolved first (a resolution error raises), then each of its conditions
     * is resolved alone and tested once.
     *
     * @return the failed conditions, in order
     */
    List<Pending> evaluate(Field field, Object instance, @Nullable Object value) {
        List<SerdeAssert> annotations = new ArrayList<>(List.of(
            field.getAnnotationsByType(SerdeAssert.class)));
        SerdeConfig config = field.getAnnotation(SerdeConfig.class);
        if (config != null) {
            annotations.addAll(List.of(config.asserts()));
        }
        List<Pending> failed = List.of();
        for (SerdeAssert annotation : annotations) {
            if (annotation.phase() != phase && annotation.phase() != SerdePhase.BOTH) {
                continue;
            }
            AnnotationProcessor.resolveAssertPredicate(new SerdeAssert[] {annotation}, instance,
                phase, field);
            for (AssertThat condition : annotation.value()) {
                boolean custom = condition == AssertThat.CUSTOM;
                CheckShape shape = custom ? shapeOf(annotation, instance, field) : CheckShape.NONE;
                if (custom && value == null && shape == CheckShape.METHOD
                    && field.getType().isPrimitive()) {
                    continue; // the check cannot be called on null
                }
                Predicate<Object> test = predicate(view(annotation, condition), instance, field);
                Pending failure = null;
                suspended++;
                try {
                    if (!test.test(value)) {
                        failure = new Pending(annotation, condition, value, null);
                    }
                } catch (RuntimeException e) {
                    Throwable cause = custom ? causeOf(e, shape) : null;
                    if (cause == null) {
                        throw e; // the check was not called: an error of the evaluation
                    }
                    failure = new Pending(annotation, condition, value, cause);
                } finally {
                    suspended--;
                }
                if (failure != null) {
                    if (failed.isEmpty()) {
                        failed = new ArrayList<>(2);
                    }
                    failed.add(failure);
                }
            }
        }
        return failed;
    }

    @SuppressWarnings("unchecked")
    private Predicate<Object> predicate(SerdeAssert view, Object instance, Field field) {
        Predicate<?> predicate = AnnotationProcessor.resolveAssertPredicate(
            new SerdeAssert[] {view}, instance, phase, field);
        return predicate == null ? v -> true : (Predicate<Object>)predicate;
    }

    /** The kind of code behind a {@code CUSTOM} check. */
    private enum CheckShape { NONE, FIELD, METHOD }

    /** Finds whether a check is a {@code Predicate} field or a method, as the engine finds it. */
    private static CheckShape shapeOf(SerdeAssert annotation, Object instance, Field field) {
        String name = annotation.customCheck();
        boolean methodOnly = name.endsWith("()");
        if (methodOnly) {
            name = name.substring(0, name.length() - 2);
        }
        boolean recurse = annotation.customClass() == Object.class;
        Class<?> start = recurse ? instance.getClass() : annotation.customClass();
        for (Class<?> c = start; c != null; c = recurse ? c.getSuperclass() : null) {
            if (!methodOnly) {
                try {
                    c.getDeclaredField(name);
                    return CheckShape.FIELD;
                } catch (NoSuchFieldException e) {
                    // not a field
                }
            }
            try {
                c.getDeclaredMethod(name, field.getType());
                return CheckShape.METHOD;
            } catch (NoSuchMethodException e) {
                // not a method of this class
            }
        }
        return CheckShape.METHOD;
    }

    /**
     * The exception thrown by the code of a check (E6): the target of an
     * {@link InvocationTargetException} for a method, any exception for a {@code Predicate} field
     * (below the wrappers of the engine).
     *
     * @return the cause, or null if the check was not called
     */
    private static @Nullable Throwable causeOf(Throwable error, CheckShape shape) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (t instanceof InvocationTargetException invocation) {
                return invocation.getTargetException();
            }
        }
        if (shape != CheckShape.FIELD) {
            return null;
        }
        Throwable cause = error;
        while (cause instanceof SerdeException && cause.getCause() != null) {
            cause = cause.getCause();
        }
        return cause;
    }

    /** A one-condition view of an annotation (R19). */
    private static SerdeAssert view(SerdeAssert annotation, AssertThat condition) {
        boolean custom = condition == AssertThat.CUSTOM;
        return new SerdeAssert() {
            @Override
            public AssertThat[] value() {
                return new AssertThat[] {condition};
            }

            @Override
            public Class<?> customClass() {
                return custom ? annotation.customClass() : Object.class;
            }

            @Override
            public String customCheck() {
                return custom ? annotation.customCheck() : "";
            }

            @Override
            public SerdePhase phase() {
                return annotation.phase();
            }

            @Override
            public Class<? extends Annotation> annotationType() {
                return SerdeAssert.class;
            }

            @Override
            public String toString() {
                return annotation.toString();
            }
        };
    }
}
