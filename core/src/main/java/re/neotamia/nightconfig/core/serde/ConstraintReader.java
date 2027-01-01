package re.neotamia.nightconfig.core.serde;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.FieldConstraints.AllowedValues;
import re.neotamia.nightconfig.core.serde.FieldConstraints.Length;
import re.neotamia.nightconfig.core.serde.FieldConstraints.Maximum;
import re.neotamia.nightconfig.core.serde.FieldConstraints.Minimum;
import re.neotamia.nightconfig.core.serde.FieldConstraints.Pattern;
import re.neotamia.nightconfig.core.serde.FieldConstraints.Size;
import re.neotamia.nightconfig.core.serde.annotations.SerdeAllowedValues;
import re.neotamia.nightconfig.core.serde.annotations.SerdeDecimalMax;
import re.neotamia.nightconfig.core.serde.annotations.SerdeDecimalMin;
import re.neotamia.nightconfig.core.serde.annotations.SerdeLength;
import re.neotamia.nightconfig.core.serde.annotations.SerdeMax;
import re.neotamia.nightconfig.core.serde.annotations.SerdeMin;
import re.neotamia.nightconfig.core.serde.annotations.SerdePattern;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSize;

import java.lang.reflect.Field;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Reads the constraint annotations of a field into a {@link FieldConstraints}, refuses the
 * inconsistent declarations (research R13) and caches the result per declaring class.
 * <p>
 * The cache is a {@link ClassValue}: the constraints of a class are stored with that class, so the
 * cache does not keep a model class, nor its class loader, alive by itself (R11). It does not make
 * a class loader collectable that something else keeps alive, nor the loader of night-config while
 * a model class of a longer-lived loader holds its constraints. A refused declaration is not
 * cached: every use fails the same way.
 */
final class ConstraintReader {

    private static final Set<Class<?>> NUMERIC = Set.of(byte.class, short.class, int.class,
        long.class, float.class, double.class, Byte.class, Short.class, Integer.class, Long.class,
        Float.class, Double.class, BigInteger.class, BigDecimal.class);

    private static final ClassValue<Map<Field, FieldConstraints>> CACHE = new ClassValue<>() {
        @Override
        protected Map<Field, FieldConstraints> computeValue(@NotNull Class<?> type) {
            return new ConcurrentHashMap<>();
        }
    };

    /** The start of the message of an inconsistent declaration. */
    static final String PREFIX = "Invalid constraint on field ";

    /** Number of fields actually read (cache misses), for the tests of the caches. */
    static final AtomicLong READINGS = new AtomicLong();

    private ConstraintReader() {
    }

    /**
     * @return the constraints of a field, {@link FieldConstraints#NONE} if none
     * @throws SerdeException if the declaration is inconsistent
     */
    static @NotNull FieldConstraints of(@NotNull Field field) {
        Map<Field, FieldConstraints> cache = CACHE.get(field.getDeclaringClass());
        FieldConstraints cached = cache.get(field);
        if (cached != null) {
            return cached;
        }
        FieldConstraints read = read(field);
        FieldConstraints previous = cache.putIfAbsent(field, read);
        return previous == null ? read : previous;
    }

    private static FieldConstraints read(Field field) {
        READINGS.incrementAndGet();
        SerdeMin min = field.getAnnotation(SerdeMin.class);
        SerdeMax max = field.getAnnotation(SerdeMax.class);
        SerdeDecimalMin decimalMin = field.getAnnotation(SerdeDecimalMin.class);
        SerdeDecimalMax decimalMax = field.getAnnotation(SerdeDecimalMax.class);
        SerdeLength length = field.getAnnotation(SerdeLength.class);
        SerdeSize size = field.getAnnotation(SerdeSize.class);
        SerdePattern pattern = field.getAnnotation(SerdePattern.class);
        SerdeAllowedValues allowed = field.getAnnotation(SerdeAllowedValues.class);
        if (min == null && max == null && decimalMin == null && decimalMax == null
            && length == null && size == null && pattern == null && allowed == null) {
            return FieldConstraints.NONE;
        }

        // the declared type
        Type declared = field.getGenericType();
        boolean variable = declared instanceof TypeVariable<?> || declared instanceof WildcardType;
        Class<?> type = field.getType();
        boolean numeric = !variable && NUMERIC.contains(type);
        boolean text = !variable && CharSequence.class.isAssignableFrom(type);
        boolean sized = !variable && (Collection.class.isAssignableFrom(type)
            || Map.class.isAssignableFrom(type) || UnmodifiableConfig.class.isAssignableFrom(type)
            || type.isArray());
        String typeName = declared.getTypeName();
        checkFamily(field, min != null, numeric, "@SerdeMin", typeName);
        checkFamily(field, max != null, numeric, "@SerdeMax", typeName);
        checkFamily(field, decimalMin != null, numeric, "@SerdeDecimalMin", typeName);
        checkFamily(field, decimalMax != null, numeric, "@SerdeDecimalMax", typeName);
        checkFamily(field, length != null, text, "@SerdeLength", typeName);
        checkFamily(field, size != null, sized, "@SerdeSize", typeName);
        checkFamily(field, pattern != null, text, "@SerdePattern", typeName);
        checkFamily(field, allowed != null, text, "@SerdeAllowedValues", typeName);

        // the bounds
        if (min != null && decimalMin != null) {
            throw invalid(field, "@SerdeMin and @SerdeDecimalMin cannot be combined");
        }
        if (max != null && decimalMax != null) {
            throw invalid(field, "@SerdeMax and @SerdeDecimalMax cannot be combined");
        }
        checkFinite(field, decimalMin == null ? null : describe(decimalMin),
            decimalMin == null ? 0 : decimalMin.value());
        checkFinite(field, decimalMax == null ? null : describe(decimalMax),
            decimalMax == null ? 0 : decimalMax.value());
        Minimum minimum = null;
        String minText = null;
        if (min != null) {
            minimum = new Minimum(BigDecimal.valueOf(min.value()), false);
            minText = "@SerdeMin(" + min.value() + ")";
        } else if (decimalMin != null) {
            minimum = new Minimum(BigDecimal.valueOf(decimalMin.value()), decimalMin.exclusive());
            minText = describe(decimalMin);
        }
        Maximum maximum = null;
        String maxText = null;
        if (max != null) {
            maximum = new Maximum(BigDecimal.valueOf(max.value()), false);
            maxText = "@SerdeMax(" + max.value() + ")";
        } else if (decimalMax != null) {
            maximum = new Maximum(BigDecimal.valueOf(decimalMax.value()), decimalMax.exclusive());
            maxText = describe(decimalMax);
        }
        if (minimum != null && maximum != null) {
            int order = minimum.value().compareTo(maximum.value());
            if (order > 0) {
                throw invalid(field, minText + " is above " + maxText);
            }
            if (order == 0 && (minimum.exclusive() || maximum.exclusive())) {
                throw invalid(field, minText + " and " + maxText + " give an empty interval");
            }
        }
        if (minimum != null || maximum != null) {
            checkCapacity(field, type, typeName, minimum, minText, maximum, maxText);
        }

        // length and size
        Length lengthConstraint = null;
        if (length != null) {
            checkRange(field, "@SerdeLength", length.min(), length.max());
            lengthConstraint = new Length(length.min(), length.max());
        }
        Size sizeConstraint = null;
        if (size != null) {
            checkRange(field, "@SerdeSize", size.min(), size.max());
            sizeConstraint = new Size(size.min(), size.max());
        }

        // text
        Pattern patternConstraint = null;
        if (pattern != null) {
            try {
                patternConstraint = new Pattern(PortablePattern.compile(pattern.value()));
            } catch (PortablePattern.RefusedException e) {
                throw new SerdeException(prefix(field) + "@SerdePattern(" + quote(pattern.value())
                    + "): " + e.getMessage(), e);
            }
        }
        AllowedValues allowedConstraint = null;
        if (allowed != null) {
            String[] values = allowed.value();
            if (values.length == 0) {
                throw invalid(field, "@SerdeAllowedValues is empty");
            }
            Set<String> seen = new HashSet<>();
            for (String value : values) {
                if (!seen.add(value)) {
                    throw invalid(field, "@SerdeAllowedValues repeats \"" + value + "\"");
                }
            }
            for (String value : values) {
                if (lengthConstraint != null && !lengthConstraint.accepts(value)) {
                    throw invalid(field, "@SerdeAllowedValues contains \"" + value
                        + "\", which @SerdeLength refuses");
                }
                if (patternConstraint != null && !patternConstraint.accepts(value)) {
                    throw invalid(field, "@SerdeAllowedValues contains \"" + value
                        + "\", which @SerdePattern refuses");
                }
            }
            allowedConstraint = new AllowedValues(List.of(values));
        }
        return new FieldConstraints(minimum, maximum, lengthConstraint, sizeConstraint,
            patternConstraint, allowedConstraint);
    }

    private static void checkFamily(Field field, boolean present, boolean applicable,
                                    String annotation, String typeName) {
        if (present && !applicable) {
            throw invalid(field, annotation + " does not apply to the type " + typeName);
        }
    }

    private static void checkFinite(Field field, @Nullable String annotation, double value) {
        if (annotation != null && !Double.isFinite(value)) {
            throw invalid(field, annotation + " is not a finite number");
        }
    }

    private static void checkRange(Field field, String annotation, int min, int max) {
        if (min < 0 || max < 0 || max < min) {
            throw invalid(field, annotation + "(min = " + min + ", max = " + max
                + ") is not a valid range");
        }
    }

    /**
     * Refuses an interval that no value of the declared type satisfies (R13): the interval
     * intersected with the capacity of the type is empty or, for an integer type, holds no integer.
     */
    private static void checkCapacity(Field field, Class<?> type, String typeName,
                                      @Nullable Minimum minimum, @Nullable String minText,
                                      @Nullable Maximum maximum, @Nullable String maxText) {
        String bounds = minText == null ? maxText : maxText == null ? minText
            : minText + " and " + maxText;
        BigDecimal capacity = capacity(type);
        boolean integer = isInteger(type);
        if (integer) {
            // the integers of the interval, without the capacity of the type
            BigDecimal low = minimum == null ? null : lowestInteger(minimum);
            BigDecimal high = maximum == null ? null : highestInteger(maximum);
            if (low != null && high != null && low.compareTo(high) > 0) {
                throw invalid(field, bounds + " contain no value of the integer type " + typeName);
            }
            if (capacity != null) {
                BigDecimal lowest = capacity.negate().subtract(BigDecimal.ONE);
                if ((low != null && low.compareTo(capacity) > 0)
                    || (high != null && high.compareTo(lowest) < 0)) {
                    throw invalid(field, bounds + " and the type " + typeName
                        + " give an empty interval");
                }
            }
        } else if (capacity != null && minimum != null && maximum != null) {
            // float and double: the infinities rescue a single bound, not an interval
            BigDecimal lowest = capacity.negate();
            int low = minimum.value().compareTo(capacity);
            int high = maximum.value().compareTo(lowest);
            if (low > 0 || (low == 0 && minimum.exclusive())
                || high < 0 || (high == 0 && maximum.exclusive())) {
                throw invalid(field, bounds + " and the type " + typeName
                    + " give an empty interval");
            }
        }
    }

    private static boolean isInteger(Class<?> type) {
        return type == byte.class || type == Byte.class || type == short.class
            || type == Short.class || type == int.class || type == Integer.class
            || type == long.class || type == Long.class || type == BigInteger.class;
    }

    /**
     * @return the largest finite value of the type (the smallest is its opposite, or its opposite
     * minus one for an integer type), null if the type is unbounded
     */
    private static @Nullable BigDecimal capacity(Class<?> type) {
        if (type == byte.class || type == Byte.class) {
            return BigDecimal.valueOf(Byte.MAX_VALUE);
        }
        if (type == short.class || type == Short.class) {
            return BigDecimal.valueOf(Short.MAX_VALUE);
        }
        if (type == int.class || type == Integer.class) {
            return BigDecimal.valueOf(Integer.MAX_VALUE);
        }
        if (type == long.class || type == Long.class) {
            return BigDecimal.valueOf(Long.MAX_VALUE);
        }
        if (type == float.class || type == Float.class) {
            return new BigDecimal(Float.toString(Float.MAX_VALUE));
        }
        if (type == double.class || type == Double.class) {
            return BigDecimal.valueOf(Double.MAX_VALUE);
        }
        return null;
    }

    private static BigDecimal lowestInteger(Minimum minimum) {
        BigDecimal ceiling = minimum.value().setScale(0, RoundingMode.CEILING);
        boolean onBound = ceiling.compareTo(minimum.value()) == 0;
        return onBound && minimum.exclusive() ? ceiling.add(BigDecimal.ONE) : ceiling;
    }

    private static BigDecimal highestInteger(Maximum maximum) {
        BigDecimal floor = maximum.value().setScale(0, RoundingMode.FLOOR);
        boolean onBound = floor.compareTo(maximum.value()) == 0;
        return onBound && maximum.exclusive() ? floor.subtract(BigDecimal.ONE) : floor;
    }

    private static String describe(SerdeDecimalMin annotation) {
        return describeDecimal("@SerdeDecimalMin", annotation.value(), annotation.exclusive());
    }

    private static String describe(SerdeDecimalMax annotation) {
        return describeDecimal("@SerdeDecimalMax", annotation.value(), annotation.exclusive());
    }

    private static String describeDecimal(String name, double value, boolean exclusive) {
        return exclusive
            ? name + "(value = " + value + ", exclusive = true)"
            : name + "(" + value + ")";
    }

    /** @return the text as a Java string literal: quoted, its quotes and controls escaped */
    private static String quote(String text) {
        StringBuilder quoted = new StringBuilder(text.length() + 2).append('"');
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '"' -> quoted.append("\\\"");
                case '\\' -> quoted.append("\\\\");
                case '\n' -> quoted.append("\\n");
                case '\r' -> quoted.append("\\r");
                case '\t' -> quoted.append("\\t");
                default -> {
                    if (c < 0x20 || c == 0x7F) {
                        quoted.append(String.format("\\u%04X", (int)c));
                    } else {
                        quoted.append(c);
                    }
                }
            }
        }
        return quoted.append('"').toString();
    }

    private static String prefix(Field field) {
        return PREFIX + field.getDeclaringClass().getName() + "."
            + field.getName() + ": ";
    }

    private static SerdeException invalid(Field field, String reason) {
        return new SerdeException(prefix(field) + reason);
    }
}
