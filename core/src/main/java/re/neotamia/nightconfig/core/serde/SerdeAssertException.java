package re.neotamia.nightconfig.core.serde;

import re.neotamia.nightconfig.core.serde.annotations.SerdeAssert;

import java.util.List;

/**
 * Thrown when an assertion, specified on a field by an annotation of type
 * {@link SerdeAssert},
 * is not verified during (de)serialization.
 */
public final class SerdeAssertException extends SerdeException {

    private static final long serialVersionUID = 4461530961114830047L;

    /**
     * Throws a failed assertion.
     *
     * @param message description of the failure
     */
    public SerdeAssertException(String message) {
        super(message);
    }

    /**
     * Throws a failed assertion, caused by another exception.
     *
     * @param message description of the failure
     * @param cause   the exception that caused it
     */
    public SerdeAssertException(String message, Throwable cause) {
        super(message, cause);
    }

    /**
     * Throws a failed assertion that carries the path of the value in question.
     * <p>
     * Used by the metadata layer, which raises the assertion errors itself and knows the path of
     * the entry that failed.
     *
     * @param message    description of the failure
     * @param configPath the path of the value, in configuration keys and list indexes
     */
    SerdeAssertException(String message, List<?> configPath) {
        super(message, null, configPath);
    }
}
