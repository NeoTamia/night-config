package re.neotamia.nightconfig.core.serde.annotations;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The text must have between {@link #min()} and {@link #max()} Unicode code points.
 * <p>
 * The length counts code points, like JSON Schema: an emoji counts one, an unpaired surrogate
 * counts one. {@code 0 <= min <= max} is required.
 * <p>
 * Applies to the text fields: {@link String} and any type assignable to {@link CharSequence}.
 * <p>
 * A {@code null} value is never reported: combine with {@code @SerdeAssert(NOT_NULL)} to refuse it.
 * The constraint is checked in both directions, when a configuration is read into the object and
 * when the object is written to a configuration; a violation raises a
 * {@link re.neotamia.nightconfig.core.serde.SerdeConstraintException} that lists every violation
 * of the conversion. An
 * annotation on a type it does not apply to is an inconsistent declaration: it is refused with a
 * {@code SerdeException} when the constraints of the field are read, by
 * {@code SerdeConstraints.of(field)} or before a conversion of the default engine, which reads the
 * declarations of every field the model reaches. The refusal is per field: it is raised again at
 * every read of that field, while the other fields of the class stay readable.
 *
 * <pre><code>
 * {@code @SerdeLength(min = 1, max = 16)}
 * String name = "server";
 * </code></pre>
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.FIELD, ElementType.RECORD_COMPONENT})
public @interface SerdeLength {
    /**
     * @return the minimum length, 0 or more
     */
    int min() default 0;

    /**
     * @return the maximum length; {@link Integer#MAX_VALUE} for no maximum
     */
    int max() default Integer.MAX_VALUE;
}
