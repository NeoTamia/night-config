package re.neotamia.nightconfig.core.serde;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.util.List;

/**
 * A value refused during a conversion: a failed constraint ({@link ConstraintViolation}) or a
 * failed condition of a {@code @SerdeAssert} ({@link AssertionFailure}), so that a report takes
 * both in one list.
 */
public sealed interface FieldViolation permits ConstraintViolation, AssertionFailure {

    /**
     * @return the path of the value, in configuration keys and list indexes; empty only when the
     * instance of the field is not located
     */
    @NotNull List<Object> path();

    /** @return the field whose declaration refused the value */
    @NotNull Field field();

    /** @return the value checked; null only for an {@link AssertionFailure} (NOT_NULL) */
    @Nullable Object value();

    /** @return the description of the violation, with its display path */
    @NotNull String message();
}
