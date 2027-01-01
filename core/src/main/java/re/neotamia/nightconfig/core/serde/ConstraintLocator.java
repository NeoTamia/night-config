package re.neotamia.nightconfig.core.serde;

import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.serde.FieldConstraints.Constraint;

import java.lang.reflect.Field;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Supplier;

/**
 * Locating walk of the default engine (research R21, contract E7).
 * <p>
 * After a conversion, the walk runs on the result (read) or on the source (write) and maps the
 * tests of the field hook to paths: the k-th test of an (instance, field) gets the k-th path of the
 * instance followed by the key of the field. It follows only the fields that the hook tested, plus
 * the record components, which the hook never sees on read; the edge of a write default value is
 * followed through the value the hook tested.
 * <p>
 * On read only, an instance of which the hook tested no field was not converted by the engine (it
 * was built by code of the developer): the walk checks its described entries itself and reports
 * what it finds in or below it as not located, since the keys of the file are not known there. A
 * test that the walk never reaches is not located either. On read, the absent-key rule of C3 drops
 * the violations of an entry skipped on write under a condition whose key is absent from the
 * source, without a default value for a missing key.
 * <p>
 * The result is the located violations in walk order, then the ones not located.
 */
final class ConstraintLocator extends ConstraintWalker {

    private final ConstraintCheck.Frame frame;
    private final @Nullable BiPredicate<Field, Object> missingDefault;
    private final @Nullable EvaluationScope scope;
    private final List<AssertionFailure> selfFailures = new ArrayList<>();
    private final Map<Object, Map<Field, Integer>> occurrences = new IdentityHashMap<>();
    /** The view each instance was walked with (its declared class, or its runtime class). */
    private final Map<Object, List<Class<?>>> views = new IdentityHashMap<>();
    private final List<ConstraintViolation> located = new ArrayList<>();
    private final List<ConstraintViolation> notLocated = new ArrayList<>();

    /**
     * @param frame          the frame whose tests are located
     * @param describer      the describer of the engine
     * @param missingDefault on read, tells whether a default value applies to a missing key of a
     *                       field of an instance; null on write
     */
    private ConstraintLocator(ConstraintCheck.Frame frame, ConfigKeyDescriber describer,
                              @Nullable BiPredicate<Field, Object> missingDefault,
                              @Nullable EvaluationScope scope) {
        super(frame.direction, describer);
        this.frame = frame;
        this.missingDefault = missingDefault;
        this.scope = scope;
    }

    /**
     * The result of a locating walk.
     *
     * @param violations   the located violations in walk order, then the ones not located
     * @param selfFailures in an evaluation, the assertion failures of the instances that the engine
     *                     did not convert, which the walk asserts itself on read (not located)
     */
    record Located(List<ConstraintViolation> violations, List<AssertionFailure> selfFailures) {
    }

    private static final ClassValue<Boolean> MAY_REACH_CHECK = new ClassValue<>() {
        @Override
        protected Boolean computeValue(Class<?> type) {
            return ConstraintCheck.mayReach(type, true);
        }
    };

    /**
     * @return true if an instance of the class may hold a constraint or an assertion: the
     * reachability of an evaluation (contract E7)
     */
    static boolean mayReachCheck(Class<?> type) {
        return MAY_REACH_CHECK.get(type);
    }

    @Override
    boolean descendInto(Class<?> type) {
        if (scope == null) {
            return super.descendInto(type);
        }
        return mayReachCheck(type) && !ConstraintCheck.isJdk(type);
    }

    /**
     * Locates the tests of a frame.
     *
     * @param frame          the frame of the conversion
     * @param describer      the describer of the engine
     * @param root           the result (read) or the source (write) of the conversion
     * @param rootType       the declared type of the root: the target type of a read, the class of
     *                       the source of a write
     * @param closure        the classes of the developer that the declared types of the root reach,
     *                       computed when needed: a test of an instance that the walk never meets
     *                       is reported not located only when its class is one of them
     * @param source         the raw source of a read, null on write
     * @param missingDefault on read, whether a default value applies to a missing key
     * @param scope          the scope of an evaluation, null outside one
     * @return the violations, and in an evaluation the failures the walk found itself; the tests
     * reached at a located path get that path
     * @throws SerdeException if a declaration met by the walk is inconsistent
     */
    static Located locate(ConstraintCheck.Frame frame,
                                            ConfigKeyDescriber describer, @Nullable Object root,
                                            @Nullable Type rootType,
                                            Supplier<Set<Class<?>>> closure,
                                            @Nullable Object source,
                                            @Nullable BiPredicate<Field, Object> missingDefault,
                                            @Nullable EvaluationScope scope) {
        ConstraintLocator locator = new ConstraintLocator(frame, describer, missingDefault, scope);
        locator.walkValue(root, rootType, source, false);
        List<ConstraintViolation> result = new ArrayList<>(locator.located);
        result.addAll(locator.notLocated);
        // the tests the walk did not reach, judged per occurrence: each occurrence of an instance under a view that does not admit the field (a field
        // only a subtype declares) accounts for one test left over, in the order of the conversion, never reported; a test beyond them (the write of
        // an adapter) or of an instance never met is reported not located when the declared types of the root reach its class
        Map<Object, Map<Field, Integer>> discarded = new IdentityHashMap<>();
        for (ConstraintCheck.Test test : frame.tests()) {
            if (test.reached) {
                continue;
            }
            int hidden = 0;
            for (Class<?> view : locator.views.getOrDefault(test.instance, List.of())) {
                if (!test.field.getDeclaringClass().isAssignableFrom(view)) {
                    hidden++;
                }
            }
            Map<Field, Integer> counts = discarded.computeIfAbsent(test.instance, i -> new HashMap<>());
            int seen = counts.merge(test.field, 1, Integer::sum) - 1;
            if (seen < hidden || test.violated.isEmpty()) {
                continue;
            }
            if (closure.get().contains(test.instance.getClass())) {
                for (Constraint constraint : test.violated) {
                    result.add(ConstraintViolation.of(List.of(), test.field, constraint,
                        test.value));
                }
            }
        }
        return new Located(result, locator.selfFailures);
    }

    @Override
    void visitSection(Object instance, TypeKeys.Section section, Class<?> view,
                      @Nullable Object source, boolean unconverted) {
        views.computeIfAbsent(instance, i -> new ArrayList<>(1)).add(view);
        boolean tested = frame.tested(instance);
        boolean record = instance.getClass().isRecord();
        if (direction == Direction.WRITE && !tested) {
            // a write never checks what the engine did not convert: no skip evaluated twice. The note of an evaluation on an instance a nested entry
            // point converted is consulted on read only, where such an instance is self-checked without its assertions (E4)
            return;
        }
        boolean unconvertedHere = unconverted
            || (direction == Direction.READ && !tested && !record);
        for (KeyEntry entry : section.entries()) {
            Field field = entry.field();
            if (field == null || skippedAlways(entry)) {
                continue;
            }
            path.add(entry.key());
            try {
                visitEntry(instance, entry, field, source, record, unconvertedHere);
            } finally {
                path.remove(path.size() - 1);
            }
        }
    }

    private void visitEntry(Object instance, KeyEntry entry, Field field, @Nullable Object source,
                            boolean record, boolean unconverted) {
        Object entrySource = direction == Direction.READ ? entrySource(source, entry) : null;
        Object childSource = entrySource == ABSENT ? null : entrySource;
        if (unconverted) {
            // in or below an instance the engine did not convert: checked, not located
            ConstraintCheck.Test test = nextTest(instance, field);
            Object value;
            if (test != null) {
                test.reached = true;
                value = test.value;
                report(notLocated, List.of(), field, test.violated, value);
            } else {
                value = read(field, instance);
                if (value == INACCESSIBLE) {
                    return;
                }
                // the absent-key rule of C3, when the source of the instance is known (an instance a nested entry point read from its section)
                boolean implied = direction == Direction.READ && entrySource == ABSENT && entry.writeSkip() == KeyEntry.Skip.CONDITIONAL
                    && missingDefault != null && !missingDefault.test(field, instance);
                if (!implied) {
                    report(notLocated, List.of(), field, violatedBy(field, value), value);
                }
                if (scope != null && direction == Direction.READ
                    && !scope.isConverted(instance)) {
                    for (EvaluationScope.Pending p : scope.evaluate(field, instance, value)) {
                        selfFailures.add(AssertionFailure.of(List.of(), field, p.assertion(),
                            p.condition(), scope.phase, p.value(), p.cause()));
                    }
                }
            }
            walkValue(value, entry.valueType(), childSource, true);
            return;
        }
        if (direction == Direction.READ && record) {
            // a record component, which the hook never sees on read
            Object value = read(field, instance);
            if (value == INACCESSIBLE) {
                return;
            }
            report(located, currentPath(), field, violatedBy(field, value), value);
            walkValue(value, entry.valueType(), childSource, false);
            return;
        }
        ConstraintCheck.Test test = nextTest(instance, field);
        if (test == null) {
            return; // not tested by the hook: skipped by the engine, not followed
        }
        test.reached = true;
        test.path = currentPath();
        boolean dropped = direction == Direction.READ && entrySource == ABSENT
            && entry.writeSkip() == KeyEntry.Skip.CONDITIONAL && missingDefault != null
            && !missingDefault.test(field, instance);
        if (!dropped) {
            report(located, currentPath(), field, test.violated, test.value);
        }
        walkValue(test.value, entry.valueType(), childSource, false);
    }

    /** The constraints that refuse a value the walk checks itself. */
    private List<Constraint> violatedBy(Field field, @Nullable Object value) {
        FieldConstraints constraints = SerdeConstraints.of(field);
        try {
            return constraints.violatedBy(value);
        } catch (SerdeException e) {
            // a pattern that exhausted the stack: an error at this path, not a violation
            throw new SerdeException(ConstraintViolation.displayPath(path, field) + ": "
                + e.getMessage(), null, currentPath());
        }
    }

    private @Nullable ConstraintCheck.Test nextTest(Object instance, Field field) {
        List<ConstraintCheck.Test> tests = frame.testsOf(instance, field);
        if (tests.isEmpty()) {
            return null;
        }
        Map<Field, Integer> counts = occurrences.computeIfAbsent(instance, i -> new HashMap<>());
        int k = counts.merge(field, 1, Integer::sum) - 1;
        return k < tests.size() ? tests.get(k) : null;
    }

    private static void report(List<ConstraintViolation> into, List<Object> path, Field field,
                               List<Constraint> violated, @Nullable Object value) {
        if (value == null) {
            return;
        }
        for (Constraint constraint : violated) {
            into.add(ConstraintViolation.of(path, field, constraint, value));
        }
    }
}
