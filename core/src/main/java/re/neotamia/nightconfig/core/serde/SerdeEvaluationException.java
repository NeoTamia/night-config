package re.neotamia.nightconfig.core.serde;

import org.jetbrains.annotations.NotNull;
import re.neotamia.nightconfig.core.serde.annotations.SerdePhase;

import java.util.List;
import java.util.Objects;

/**
 * Raised when an evaluation ({@link SerdeEvaluator}) stops on an error that is neither an
 * assertion nor a constraint: a wrong type, a missing key without default value, an error of an
 * adapter, a check that cannot be resolved... The cause is that error, and the partial evaluation
 * holds what was collected before it.
 * <p>
 * The partial evaluation is not serialized: after a Java deserialization of the error, it is
 * empty.
 */
public final class SerdeEvaluationException extends SerdeException {

    private static final long serialVersionUID = 6082164392437210911L;

    private final SerdePhase phase;
    private final transient ModelEvaluation partialEvaluation;

    SerdeEvaluationException(@NotNull Throwable cause, @NotNull ModelEvaluation partialEvaluation) {
        super("The evaluation stopped on an error: " + (cause.getMessage() == null
            ? cause.getClass().getName() : cause.getMessage()), cause,
            cause instanceof SerdeException serde ? serde.getConfigPath() : List.of());
        this.partialEvaluation = Objects.requireNonNull(partialEvaluation, "partialEvaluation");
        this.phase = partialEvaluation.phase();
    }

    /**
     * What was collected before the error.
     *
     * @return the partial evaluation, whose result is null; an empty evaluation after a Java
     * deserialization of the error
     */
    public @NotNull ModelEvaluation getPartialEvaluation() {
        return partialEvaluation == null
            ? new ModelEvaluation(null, List.of(), List.of(), phase) : partialEvaluation;
    }
}
