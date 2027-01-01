package re.neotamia.nightconfig.core.serde;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.serde.annotations.SerdeAssert;
import re.neotamia.nightconfig.core.serde.annotations.SerdePhase;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Objects;

/**
 * One condition of one {@code @SerdeAssert} that refused the value of a field during an
 * evaluation ({@link SerdeEvaluator}).
 *
 * @param path      the path of the value; empty when the instance of the field is not located
 * @param field     the field whose assertion failed
 * @param assertion the annotation, standalone or one of {@code @SerdeConfig.asserts}
 * @param condition the condition of the annotation that failed
 * @param phase     {@link SerdePhase#SERIALIZING} (a write) or {@link SerdePhase#DESERIALIZING}
 *                  (a read), never {@link SerdePhase#BOTH}
 * @param value     the value checked, may be null
 * @param cause     the exception thrown by a {@code CUSTOM} check, null otherwise
 * @param message   the description of the failure, with its display path
 */
public record AssertionFailure(
    @NotNull List<Object> path,
    @NotNull Field field,
    @NotNull SerdeAssert assertion,
    @NotNull SerdeAssert.AssertThat condition,
    @NotNull SerdePhase phase,
    @Nullable Object value,
    @Nullable Throwable cause,
    @NotNull String message) implements FieldViolation {

    /**
     * Checks and copies the path.
     *
     * @throws IllegalArgumentException if an element of the path is neither a {@link String} nor
     *                                  an {@link Integer}, if the phase is {@code BOTH}, if the
     *                                  condition is not one of the annotation, or if a cause is
     *                                  given for a condition other than {@code CUSTOM}
     */
    public AssertionFailure {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(field, "field");
        Objects.requireNonNull(assertion, "assertion");
        Objects.requireNonNull(condition, "condition");
        Objects.requireNonNull(phase, "phase");
        Objects.requireNonNull(message, "message");
        for (Object element : path) {
            if (!(element instanceof String) && !(element instanceof Integer)) {
                throw new IllegalArgumentException("Invalid path element " + element
                    + ": a path is made of keys (String) and indexes (Integer)");
            }
        }
        if (phase == SerdePhase.BOTH) {
            throw new IllegalArgumentException("The phase of a failure is SERIALIZING or "
                + "DESERIALIZING");
        }
        if (!List.of(assertion.value()).contains(condition)) {
            throw new IllegalArgumentException(condition + " is not a condition of " + assertion);
        }
        if (cause != null && condition != SerdeAssert.AssertThat.CUSTOM) {
            throw new IllegalArgumentException("Only a CUSTOM check can throw");
        }
        path = List.copyOf(path);
    }

    /** Builds a failure and its message (contract constraints-api § 10). */
    static @NotNull AssertionFailure of(@NotNull List<Object> path, @NotNull Field field,
                                        @NotNull SerdeAssert assertion,
                                        @NotNull SerdeAssert.AssertThat condition,
                                        @NotNull SerdePhase phase, @Nullable Object value,
                                        @Nullable Throwable cause) {
        String display = ConstraintViolation.displayPath(path, field);
        String message = cause == null
            ? display + ": fails " + condition + " of @SerdeAssert, found "
                + ConstraintViolation.display(value)
            : display + ": the custom check " + assertion.customCheck() + " of @SerdeAssert threw "
                + cause.getClass().getName() + ": " + cause.getMessage();
        return new AssertionFailure(path, field, assertion, condition, phase, value, cause,
            message);
    }
}
