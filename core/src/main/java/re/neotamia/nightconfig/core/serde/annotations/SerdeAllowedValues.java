package re.neotamia.nightconfig.core.serde.annotations;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The text must be equal to one of the values, case sensitive.
 * <p>
 * The list must not be empty nor repeat a value, and each value must be accepted by the
 * {@link SerdeLength} and the {@link SerdePattern} of the same field.
 * <p>
 * Applies to the text fields: {@link String} and any type assignable to {@link CharSequence}.
 * <p>
 * A {@code null} value is never reported: combine with {@code @SerdeAssert(NOT_NULL)} to refuse it.
 * The constraint is checked in both directions, when a configuration is read into the object and
 * when the object is written to a configuration; a violation raises a
 * {@code SerdeConstraintException} that lists every violation of the conversion. An
 * annotation on a type it does not apply to is refused at the first use of the class, like any
 * inconsistent declaration.
 *
 * <pre><code>
 * {@code @SerdeAllowedValues({"survival", "creative"})}
 * String mode = "survival";
 * </code></pre>
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.FIELD, ElementType.RECORD_COMPONENT})
public @interface SerdeAllowedValues {
    /**
     * @return the allowed values, non-empty, without repeat
     */
    String[] value();
}
