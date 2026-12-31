package re.neotamia.nightconfig.core.serde;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Thrown when an error occurs during the serialization
 * or deserialization process.
 */
public class SerdeException extends RuntimeException {

    private static final long serialVersionUID = 348485339422342880L;

    /**
     * the path of the value in question, from the root of the configuration; empty if unknown
     */
    private final List<Object> configPath;

    /**
     * Throws a serialization or deserialization error.
     *
     * @param message description of the error
     */
    public SerdeException(String message) {
        super(message);
        this.configPath = List.of();
    }

    /**
     * Throws a serialization or deserialization error, caused by another exception.
     *
     * @param message description of the error
     * @param cause   the exception that caused it
     */
    public SerdeException(String message, Throwable cause) {
        super(message, cause);
        this.configPath = List.of();
    }

    /**
     * Throws a serialization or deserialization error that carries the path of the value in
     * question, in configuration keys and list indexes.
     * <p>
     * The path is meant to be used by an integrator, without parsing the message: elements are
     * configuration keys ({@link String}) and list indexes ({@link Integer}), from the root to the
     * value that could not be converted.
     *
     * @param message    description of the error
     * @param cause      the exception that caused it, may be null
     * @param configPath the path of the value; copied, its elements being keys and indexes
     * @throws IllegalArgumentException if an element is neither a {@link String} nor an
     *                                  {@link Integer}
     */
    public SerdeException(@NotNull String message, @Nullable Throwable cause,
                          @NotNull List<?> configPath) {
        super(message, cause);
        this.configPath = copyPath(configPath);
    }

    /**
     * The path of the value in question, from the root of the configuration.
     * <p>
     * Elements are configuration keys ({@link String}) and list indexes ({@link Integer}). The list
     * is empty when the path is unknown, which is the case of the errors of the default engine.
     *
     * @return an unmodifiable list of keys and indexes
     */
    public @NotNull List<Object> getConfigPath() {
        return configPath;
    }

    private static List<Object> copyPath(@NotNull List<?> configPath) {
        Objects.requireNonNull(configPath, "configPath");
        List<Object> copy = new ArrayList<>(configPath.size());
        for (Object element : configPath) {
            if (!(element instanceof String) && !(element instanceof Integer)) {
                throw new IllegalArgumentException("Invalid element in the config path: " + element
                        + ". Only configuration keys (String) and list indexes (Integer)"
                        + " are allowed.");
            }
            copy.add(element);
        }
        return Collections.unmodifiableList(copy);
    }
}
