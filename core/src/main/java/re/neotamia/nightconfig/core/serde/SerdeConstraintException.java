package re.neotamia.nightconfig.core.serde;

import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;

/**
 * Thrown when a conversion finds values that the constraints of their fields refuse.
 * <p>
 * The error carries every violation of the conversion, not only the first one:
 * {@link #getViolations()} gives them in order (the located ones in the order of the walk of the
 * value, then the ones that could not be located), and {@link #getConfigPath()} gives the path of
 * the first located one. The message lists them, one per line:
 *
 * <pre>
 * 2 constraint violations:
 *   - port: must be at most 65535, found 70000
 *   - servers: must have between 1 and 5 elements, found 6 elements
 * </pre>
 *
 * The violations hold the fields and the values checked, which cannot be serialized: a
 * deserialized error keeps its message and its path, and its list of violations is empty.
 */
public final class SerdeConstraintException extends SerdeException {

    private static final long serialVersionUID = -3604516240361729406L;

    /** The violations; transient, so null after a Java deserialization. */
    private final transient List<ConstraintViolation> violations;

    /**
     * Creates the error of a conversion.
     *
     * @param violations the violations, non-empty, in order; copied
     * @throws IllegalArgumentException if the list is empty
     */
    public SerdeConstraintException(@NotNull List<ConstraintViolation> violations) {
        this(List.copyOf(Objects.requireNonNull(violations, "violations")), true);
    }

    private SerdeConstraintException(List<ConstraintViolation> violations, boolean copied) {
        super(message(violations), null, firstLocatedPath(violations));
        this.violations = violations;
    }

    /**
     * The violations of the conversion.
     *
     * @return an unmodifiable list: the located violations in walk order, then the ones not
     * located; empty after a Java deserialization of the error
     */
    public @NotNull List<ConstraintViolation> getViolations() {
        return violations == null ? List.of() : violations;
    }

    private static String message(List<ConstraintViolation> violations) {
        if (violations.isEmpty()) {
            throw new IllegalArgumentException("A SerdeConstraintException needs a violation");
        }
        StringBuilder message = new StringBuilder();
        message.append(violations.size()).append(violations.size() == 1
            ? " constraint violation:" : " constraint violations:");
        for (ConstraintViolation violation : violations) {
            message.append("\n  - ").append(violation.message());
        }
        return message.toString();
    }

    private static List<Object> firstLocatedPath(List<ConstraintViolation> violations) {
        for (ConstraintViolation violation : violations) {
            if (!violation.path().isEmpty()) {
                return violation.path();
            }
        }
        return List.of();
    }
}
