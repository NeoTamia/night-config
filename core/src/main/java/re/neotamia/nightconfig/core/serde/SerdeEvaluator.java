package re.neotamia.nightconfig.core.serde;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.serde.annotations.SerdePhase;

import java.lang.reflect.Field;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Evaluates every assertion and every constraint of a read or a write, instead of stopping at the
 * first failure.
 * <p>
 * The evaluator runs the real conversion of the engines of a context in a collecting mode: a
 * failed assertion keeps its value and the conversion goes on, so that the result holds every
 * failed condition of every {@code @SerdeAssert} ({@link AssertionFailure}), with its path, and
 * every constraint violation ({@link ConstraintViolation}). Neither method raises
 * {@link SerdeAssertException} nor {@link SerdeConstraintException}; an error of another kind (a
 * wrong type, a missing key, a check that cannot be resolved) stops the evaluation with a
 * {@link SerdeEvaluationException} that carries what was collected before it. An inconsistent
 * declaration reachable from the declared types is raised before the conversion, as for a normal
 * conversion.
 * <p>
 * The collecting mode is bound to the thread of the call and to its duration: the same engines,
 * used anywhere else (another thread, a normal call, a conversion started by a {@code CUSTOM}
 * check), raise as usual. Obtained by {@link SerdeConstraints#evaluator(SerdeContext)}.
 */
public final class SerdeEvaluator {

    private final SerdeContext context;
    private final ConfigKeyDescriber describer;

    SerdeEvaluator(@NotNull SerdeContext context, @NotNull ConfigKeyDescriber describer) {
        this.context = Objects.requireNonNull(context, "context");
        this.describer = Objects.requireNonNull(describer, "describer");
    }

    /**
     * Reads a configuration value with the deserializer of the context, in the collecting mode.
     *
     * @param source the configuration value to read
     * @param type   the target type
     * @return the value read, the assertion failures in the order of the conversion and the
     * constraint violations in walk order
     * @throws SerdeException           if a declaration reachable from the type is inconsistent
     * @throws SerdeEvaluationException if the read stops on another error
     */
    public @NotNull ModelEvaluation evaluateRead(@NotNull Object source, @NotNull Type type) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(type, "type");
        ConstraintCheck.checkDeclarations(type);
        ConfigDeserializer deserializer = context.getConfigDeserializer();
        EvaluationScope scope = EvaluationScope.open(SerdePhase.DESERIALIZING, deserializer);
        Object result;
        try {
            result = deserializer.deserialize(source, type);
            if (!scope.constraintsChecked) {
                // an engine that checks no constraint itself: walk the result
                ReadWalker walker = new ReadWalker(describer);
                walker.walkValue(result, type, source, false);
                scope.violations.addAll(walker.violations);
            }
        } catch (RuntimeException e) {
            throw new SerdeEvaluationException(e, scope.partial());
        } finally {
            scope.close();
        }
        return new ModelEvaluation(result, scope.failures, scope.violations,
            SerdePhase.DESERIALIZING);
    }

    /**
     * Writes a value with the serializer of the context into a scratch configuration
     * ({@code Config.inMemory()}), in the collecting mode.
     *
     * @param value the value to write, may be null
     * @return the constraint violations in walk order and the assertion failures in the order of
     * the conversion; an empty evaluation for null; the result is null
     * @throws SerdeException           if a declaration reachable from the class of the value is
     *                                  inconsistent
     * @throws SerdeEvaluationException if the write stops on another error
     */
    public @NotNull ModelEvaluation evaluateWrite(@Nullable Object value) {
        if (value == null) {
            return new ModelEvaluation(null, List.of(), List.of(), SerdePhase.SERIALIZING);
        }
        ConstraintCheck.checkDeclarationsOfValue(value);
        ConfigSerializer serializer = context.getConfigSerializer();
        EvaluationScope scope = EvaluationScope.open(SerdePhase.SERIALIZING, serializer);
        try {
            serializer.serializeFields(value, Config.inMemory());
            if (!scope.constraintsChecked) {
                scope.violations.addAll(new ConstraintValidator(describer).validate(value));
            }
        } catch (RuntimeException e) {
            throw new SerdeEvaluationException(e, scope.partial());
        } finally {
            scope.close();
        }
        return new ModelEvaluation(null, scope.failures, scope.violations,
            SerdePhase.SERIALIZING);
    }

    /** The walk of a read, for an engine that checks no constraint itself (E4). */
    private static final class ReadWalker extends ConstraintWalker {
        private static final ObjectDeserializer DEFAULTS = ObjectDeserializer.blankBuilder()
            .build();
        final List<ConstraintViolation> violations = new ArrayList<>();

        ReadWalker(ConfigKeyDescriber describer) {
            super(Direction.READ, describer);
        }

        @Override
        void visitSection(Object instance, TypeKeys.Section section, Class<?> view,
                          @Nullable Object source, boolean unconverted) {
            for (KeyEntry entry : section.entries()) {
                Field field = entry.field();
                if (field == null || skippedAlways(entry)) {
                    continue;
                }
                Object entrySource = entrySource(source, entry);
                if (entrySource == ABSENT && entry.writeSkip() == KeyEntry.Skip.CONDITIONAL
                    && DEFAULTS.findDefaultValueSupplier(null, field, instance) == null) {
                    continue; // the value implied by a key skipped on write, not a value read
                }
                Object value = read(field, instance);
                if (value == INACCESSIBLE) {
                    continue;
                }
                path.add(entry.key());
                try {
                    if (value != null) {
                        for (FieldConstraints.Constraint constraint
                            : SerdeConstraints.of(field).violatedBy(value)) {
                            violations.add(ConstraintViolation.of(currentPath(), field,
                                constraint, value));
                        }
                    }
                    walkValue(value, entry.valueType(), entrySource == ABSENT ? null : entrySource,
                        false);
                } finally {
                    path.remove(path.size() - 1);
                }
            }
        }
    }
}
