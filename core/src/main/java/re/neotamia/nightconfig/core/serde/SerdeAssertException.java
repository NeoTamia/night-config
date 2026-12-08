package re.neotamia.nightconfig.core.serde;

import re.neotamia.nightconfig.core.serde.annotations.SerdeAssert;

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
}
