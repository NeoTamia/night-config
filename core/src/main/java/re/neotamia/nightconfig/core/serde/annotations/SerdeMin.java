package re.neotamia.nightconfig.core.serde.annotations;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The value must be greater than or equal to {@link #value()}.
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
 * {@code @SerdeMin(1)} {@code @SerdeMax(65535)}
 * int port = 25565;
 * </code></pre>
 *
 * @see SerdeDecimalMin
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.FIELD, ElementType.RECORD_COMPONENT})
public @interface SerdeMin {
    /**
     * @return the inclusive lower bound
     */
    long value();
}
