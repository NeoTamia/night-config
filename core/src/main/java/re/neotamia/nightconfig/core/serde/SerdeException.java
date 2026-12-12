package re.neotamia.nightconfig.core.serde;

/**
 * Thrown when an error occurs during the serialization
 * or deserialization process.
 */
public class SerdeException extends RuntimeException {

    private static final long serialVersionUID = 348485339422342880L;

    /**
     * Throws a serialization or deserialization error.
     *
     * @param message description of the error
     */
    public SerdeException(String message) {
        super(message);
    }

    /**
     * Throws a serialization or deserialization error, caused by another exception.
     *
     * @param message description of the error
     * @param cause   the exception that caused it
     */
    public SerdeException(String message, Throwable cause) {
        super(message, cause);
    }
}
