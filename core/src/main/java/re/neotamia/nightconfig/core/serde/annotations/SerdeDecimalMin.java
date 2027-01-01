package re.neotamia.nightconfig.core.serde.annotations;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The value must be greater than {@link #value()}, or equal to it unless {@link #exclusive()} is
 * true.
 * <p>
 * The bound is the shortest decimal text of the {@code double} ({@code 0.1} is {@code 0.1}, not
 * its binary approximation). It must be a finite number.
 * <p>
 * Applies to the numeric fields: {@code byte}, {@code short}, {@code int}, {@code long},
 * {@code float}, {@code double}, their wrappers, {@link java.math.BigInteger} and
 * {@link java.math.BigDecimal}. The comparison is exact, between decimal numbers: a {@code long}
 * above 2<sup>53</sup> or a {@code BigDecimal} is compared without rounding, a {@code float} by its
 * shortest decimal text. NaN violates every bound; positive infinity satisfies every minimum and
 * violates every maximum, negative infinity the reverse. A field has at most one lower bound
 * ({@link SerdeMin} or {@link SerdeDecimalMin}) and one upper bound ({@link SerdeMax} or
 * {@link SerdeDecimalMax}).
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
 * {@code @SerdeDecimalMin(value = 0, exclusive = true)} {@code @SerdeDecimalMax(1)}
 * double ratio = 0.5;
 * </code></pre>
 *
 * @see SerdeMin
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.FIELD, ElementType.RECORD_COMPONENT})
public @interface SerdeDecimalMin {
    /**
     * @return the lower bound, a finite number
     */
    double value();

    /**
     * @return true if a value equal to the bound is refused
     */
    boolean exclusive() default false;
}
