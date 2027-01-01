package re.neotamia.nightconfig.core.serde;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.serde.annotations.SerdePhase;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The result of an evaluated read or write ({@link SerdeEvaluator}): the value read, every failed
 * condition of the assertions and every constraint violation.
 *
 * @param result               the value read; null for a write
 * @param assertionFailures    the failed conditions, in the order of the conversion
 * @param constraintViolations the constraint violations, in walk order, the ones not located last
 * @param phase                {@link SerdePhase#SERIALIZING} (a write) or
 *                             {@link SerdePhase#DESERIALIZING} (a read)
 */
public record ModelEvaluation(
    @Nullable Object result,
    @NotNull List<AssertionFailure> assertionFailures,
    @NotNull List<ConstraintViolation> constraintViolations,
    @NotNull SerdePhase phase) {

    /**
     * Copies the lists.
     *
     * @throws IllegalArgumentException if the phase is {@code BOTH}
     */
    public ModelEvaluation {
        Objects.requireNonNull(phase, "phase");
        if (phase == SerdePhase.BOTH) {
            throw new IllegalArgumentException("The phase of an evaluation is SERIALIZING or "
                + "DESERIALIZING");
        }
        assertionFailures = List.copyOf(assertionFailures);
        constraintViolations = List.copyOf(constraintViolations);
    }

    /**
     * Every failure of the evaluation.
     *
     * @return an unmodifiable list: on read the assertion failures then the constraint violations,
     * on write the constraint violations then the assertion failures
     */
    public @NotNull List<FieldViolation> all() {
        List<FieldViolation> all = new ArrayList<>(assertionFailures.size()
            + constraintViolations.size());
        if (phase == SerdePhase.DESERIALIZING) {
            all.addAll(assertionFailures);
            all.addAll(constraintViolations);
        } else {
            all.addAll(constraintViolations);
            all.addAll(assertionFailures);
        }
        return List.copyOf(all);
    }

    /** @return true if nothing failed */
    public boolean isEmpty() {
        return assertionFailures.isEmpty() && constraintViolations.isEmpty();
    }
}
