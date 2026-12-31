package re.neotamia.nightconfig.core.serde.annotations;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * The text must contain a match of the pattern.
 * <p>
 * The pattern is an ECMA-262 regular expression (Unicode mode, flag {@code u}) restricted to the
 * portable subset described in the README of night-config (section "Constraints"): literals,
 * escapes, classes, {@code .}, {@code ^}, {@code $}, {@code \b}, groups, lookaheads, alternations
 * and quantifiers. It has the ECMA-262 meaning, so the verdict is the one of a JSON Schema
 * validator. Any other construct (lookbehind, backreference, named group, inline flag, possessive
 * quantifier, Unicode property...) is refused at the first use of the class, with its name and its
 * position. The pattern is searched anywhere in the text: write {@code ^} and {@code $} for a
 * whole match.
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
 * {@code @SerdePattern("^[a-z][a-z0-9_]*$")}
 * String name = "server";
 * </code></pre>
 *
 * @see re.neotamia.nightconfig.core.serde.FieldConstraints.Pattern
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.FIELD, ElementType.RECORD_COMPONENT})
public @interface SerdePattern {
    /**
     * @return the pattern, in the portable subset of ECMA-262
     */
    String value();
}
