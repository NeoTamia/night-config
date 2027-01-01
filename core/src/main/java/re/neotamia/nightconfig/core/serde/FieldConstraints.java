package re.neotamia.nightconfig.core.serde;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.UnmodifiableConfig;

import java.lang.reflect.Array;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * The constraints declared on one field of a model, as an immutable value.
 * <p>
 * The set is read from the constraint annotations of the field by
 * {@link SerdeConstraints#of(java.lang.reflect.Field)}; it gives the integrator the bounds, the
 * length, the size, the pattern and the allowed values to export into a schema, and checks a
 * value with the verdict of a conversion ({@link #violatedBy(Object)}). A field without constraint
 * gives {@link #NONE}. Two fields with the same declarations give equal sets.
 */
public final class FieldConstraints {

    /** The empty set: a field without constraint. */
    public static final @NotNull FieldConstraints NONE =
        new FieldConstraints(null, null, null, null, null, null);

    private final @Nullable Minimum minimum;
    private final @Nullable Maximum maximum;
    private final @Nullable Length length;
    private final @Nullable Size size;
    private final @Nullable Pattern pattern;
    private final @Nullable AllowedValues allowedValues;
    private final List<Constraint> all;

    FieldConstraints(@Nullable Minimum minimum, @Nullable Maximum maximum, @Nullable Length length,
                     @Nullable Size size, @Nullable Pattern pattern,
                     @Nullable AllowedValues allowedValues) {
        this.minimum = minimum;
        this.maximum = maximum;
        this.length = length;
        this.size = size;
        this.pattern = pattern;
        this.allowedValues = allowedValues;
        List<Constraint> list = new ArrayList<>(6);
        for (Constraint c : new Constraint[] {minimum, maximum, length, size, pattern,
            allowedValues}) {
            if (c != null) {
                list.add(c);
            }
        }
        this.all = List.copyOf(list);
    }

    /** @return the lower bound, from {@code @SerdeMin} or {@code @SerdeDecimalMin} */
    public @NotNull Optional<Minimum> minimum() {
        return Optional.ofNullable(minimum);
    }

    /** @return the upper bound, from {@code @SerdeMax} or {@code @SerdeDecimalMax} */
    public @NotNull Optional<Maximum> maximum() {
        return Optional.ofNullable(maximum);
    }

    /** @return the length of a text, from {@code @SerdeLength} */
    public @NotNull Optional<Length> length() {
        return Optional.ofNullable(length);
    }

    /** @return the number of elements, from {@code @SerdeSize} */
    public @NotNull Optional<Size> size() {
        return Optional.ofNullable(size);
    }

    /** @return the pattern of a text, from {@code @SerdePattern} */
    public @NotNull Optional<Pattern> pattern() {
        return Optional.ofNullable(pattern);
    }

    /** @return the allowed texts, from {@code @SerdeAllowedValues} */
    public @NotNull Optional<AllowedValues> allowedValues() {
        return Optional.ofNullable(allowedValues);
    }

    /**
     * Every constraint of the set.
     *
     * @return an unmodifiable list, in the order minimum, maximum, length, size, pattern, allowed
     * values; empty if and only if {@link #isEmpty()}
     */
    public @NotNull List<Constraint> all() {
        return all;
    }

    /** @return true if the field declares no constraint */
    public boolean isEmpty() {
        return all.isEmpty();
    }

    /**
     * The constraints that refuse a value.
     *
     * @param value the value of the field, may be null
     * @return the constraints of {@link #all()} that do not accept the value, in order; empty for
     * null
     * @throws IllegalArgumentException if the value is of a type a constraint does not apply to
     */
    public @NotNull List<Constraint> violatedBy(@Nullable Object value) {
        if (value == null || all.isEmpty()) {
            return List.of();
        }
        List<Constraint> violated = null;
        for (Constraint constraint : all) {
            if (!constraint.accepts(value)) {
                if (violated == null) {
                    violated = new ArrayList<>(all.size());
                }
                violated.add(constraint);
            }
        }
        return violated == null ? List.of() : List.copyOf(violated);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof FieldConstraints other && all.equals(other.all);
    }

    @Override
    public int hashCode() {
        return all.hashCode();
    }

    @Override
    public String toString() {
        return "FieldConstraints" + all;
    }

    /** One constraint of a field. */
    public sealed interface Constraint
        permits Minimum, Maximum, Length, Size, Pattern, AllowedValues {
        /**
         * Checks a value.
         *
         * @param value the value, may be null
         * @return true if the value respects the constraint; always true for null
         * @throws IllegalArgumentException if the value is of a type the constraint does not apply
         *                                  to
         */
        boolean accepts(@Nullable Object value);
    }

    /**
     * A lower bound, compared exactly in decimal: NaN is refused, positive infinity accepted,
     * negative infinity refused.
     *
     * @param value     the bound, without trailing zeros
     * @param exclusive true if a value equal to the bound is refused
     */
    public record Minimum(@NotNull BigDecimal value, boolean exclusive) implements Constraint {
        /**
         * Checks and normalizes the bound.
         *
         * @param value     the bound; its trailing zeros are stripped
         * @param exclusive true if a value equal to the bound is refused
         */
        public Minimum {
            value = normalize(value);
        }

        @Override
        public boolean accepts(@Nullable Object value) {
            if (value == null) {
                return true;
            }
            int sign = compare(value, this.value);
            return exclusive ? sign > 0 : sign >= 0;
        }
    }

    /**
     * An upper bound, compared exactly in decimal: NaN is refused, positive infinity refused,
     * negative infinity accepted.
     *
     * @param value     the bound, without trailing zeros
     * @param exclusive true if a value equal to the bound is refused
     */
    public record Maximum(@NotNull BigDecimal value, boolean exclusive) implements Constraint {
        /**
         * Checks and normalizes the bound.
         *
         * @param value     the bound; its trailing zeros are stripped
         * @param exclusive true if a value equal to the bound is refused
         */
        public Maximum {
            value = normalize(value);
        }

        @Override
        public boolean accepts(@Nullable Object value) {
            if (value == null) {
                return true;
            }
            int sign = compare(value, this.value);
            if (sign == NAN) {
                return false;
            }
            return exclusive ? sign < 0 : sign <= 0;
        }
    }

    /**
     * The length of a text, in Unicode code points (an unpaired surrogate counts one).
     *
     * @param min the minimum length, 0 or more
     * @param max the maximum length, {@link #UNBOUNDED} for no maximum
     */
    public record Length(int min, int max) implements Constraint {
        /** A maximum that means no maximum. */
        public static final int UNBOUNDED = Integer.MAX_VALUE;

        /**
         * Checks the range.
         *
         * @param min the minimum length, 0 or more
         * @param max the maximum length, at least {@code min}
         * @throws IllegalArgumentException if {@code min < 0} or {@code max < min}
         */
        public Length {
            checkRange("Length", min, max);
        }

        @Override
        public boolean accepts(@Nullable Object value) {
            if (value == null) {
                return true;
            }
            CharSequence text = text(value, this);
            int count = Character.codePointCount(text, 0, text.length());
            return count >= min && count <= max;
        }
    }

    /**
     * The number of elements of a collection, an array, a map or a configuration (entries for a
     * map or a configuration).
     *
     * @param min the minimum number of elements, 0 or more
     * @param max the maximum number of elements, {@link #UNBOUNDED} for no maximum
     */
    public record Size(int min, int max) implements Constraint {
        /** A maximum that means no maximum. */
        public static final int UNBOUNDED = Integer.MAX_VALUE;

        /**
         * Checks the range.
         *
         * @param min the minimum number of elements, 0 or more
         * @param max the maximum number of elements, at least {@code min}
         * @throws IllegalArgumentException if {@code min < 0} or {@code max < min}
         */
        public Size {
            checkRange("Size", min, max);
        }

        @Override
        public boolean accepts(@Nullable Object value) {
            if (value == null) {
                return true;
            }
            int count = count(value);
            return count >= min && count <= max;
        }

        static int count(Object value) {
            if (value instanceof Collection<?> c) {
                return c.size();
            }
            if (value instanceof Map<?, ?> m) {
                return m.size();
            }
            if (value instanceof UnmodifiableConfig config) {
                return config.size();
            }
            if (value.getClass().isArray()) {
                return Array.getLength(value);
            }
            throw notApplicable(value, "Size");
        }
    }

    /**
     * A pattern of the portable subset of ECMA-262, searched anywhere in the text. Equal by
     * source.
     */
    public static final class Pattern implements Constraint {
        private final PortablePattern compiled;

        Pattern(@NotNull PortablePattern compiled) {
            this.compiled = Objects.requireNonNull(compiled, "compiled");
        }

        /** @return the pattern as written in {@code @SerdePattern} */
        public @NotNull String source() {
            return compiled.source();
        }

        /**
         * {@inheritDoc}
         *
         * @throws SerdeException if the match exhausts the stack of the thread
         */
        @Override
        public boolean accepts(@Nullable Object value) {
            return value == null || compiled.find(text(value, this));
        }

        PortablePattern compiled() {
            return compiled;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Pattern other && compiled.equals(other.compiled);
        }

        @Override
        public int hashCode() {
            return compiled.hashCode();
        }

        @Override
        public String toString() {
            return "Pattern[source=" + compiled.source() + "]";
        }
    }

    /**
     * The allowed texts, compared whole and case sensitive.
     *
     * @param values the allowed texts, in declaration order, non-empty and without repeat
     */
    public record AllowedValues(@NotNull List<String> values) implements Constraint {
        /**
         * Checks and copies the values.
         *
         * @param values the allowed texts, non-empty, without null nor repeat
         * @throws IllegalArgumentException if the list is empty or repeats a value
         */
        public AllowedValues {
            values = List.copyOf(values);
            if (values.isEmpty()) {
                throw new IllegalArgumentException("AllowedValues is empty");
            }
            Set<String> seen = new HashSet<>();
            for (String v : values) {
                if (!seen.add(v)) {
                    throw new IllegalArgumentException("AllowedValues repeats \"" + v + "\"");
                }
            }
        }

        @Override
        public boolean accepts(@Nullable Object value) {
            return value == null || values.contains(text(value, this).toString());
        }
    }

    // ---- shared helpers ----

    /** Returned by {@link #compare} when the value is NaN. */
    private static final int NAN = Integer.MIN_VALUE;

    /** Beyond this exponent, a bound is kept in scientific notation rather than expanded. */
    private static final int MAX_EXPANDED_EXPONENT = 1000;

    private static BigDecimal normalize(BigDecimal value) {
        Objects.requireNonNull(value, "value");
        BigDecimal stripped = value.stripTrailingZeros();
        // 1000 stays 1000, not 1E+3; a bound far beyond the range of any number type is not
        // expanded into a text of millions of digits
        boolean expand = stripped.scale() < 0 && stripped.scale() >= -MAX_EXPANDED_EXPONENT;
        return expand ? stripped.setScale(0) : stripped;
    }

    /**
     * Compares a numeric value with a bound (research R3).
     *
     * @return the sign of {@code value - bound}; {@code +1} for positive infinity, {@code -1} for
     * negative infinity, {@link #NAN} for NaN (refused by every bound)
     */
    private static int compare(Object value, BigDecimal bound) {
        BigDecimal n;
        if (value instanceof Integer || value instanceof Long || value instanceof Short
            || value instanceof Byte) {
            n = BigDecimal.valueOf(((Number)value).longValue());
        } else if (value instanceof BigInteger b) {
            n = new BigDecimal(b);
        } else if (value instanceof BigDecimal d) {
            n = d;
        } else if (value instanceof Double d) {
            if (d.isNaN()) {
                return NAN;
            }
            if (d.isInfinite()) {
                return d > 0 ? 1 : -1;
            }
            n = BigDecimal.valueOf(d);
        } else if (value instanceof Float f) {
            if (f.isNaN()) {
                return NAN;
            }
            if (f.isInfinite()) {
                return f > 0 ? 1 : -1;
            }
            n = new BigDecimal(Float.toString(f));
        } else {
            throw notApplicable(value, "a numeric bound");
        }
        return Integer.signum(n.compareTo(bound));
    }

    private static CharSequence text(Object value, Constraint constraint) {
        if (value instanceof CharSequence text) {
            return text;
        }
        throw notApplicable(value, constraint.getClass().getSimpleName());
    }

    private static void checkRange(String name, int min, int max) {
        if (min < 0 || max < min) {
            throw new IllegalArgumentException(
                name + "(min = " + min + ", max = " + max + ") is not a valid range");
        }
    }

    private static IllegalArgumentException notApplicable(Object value, String constraint) {
        return new IllegalArgumentException(
            constraint + " does not apply to a value of " + value.getClass().getName());
    }
}
