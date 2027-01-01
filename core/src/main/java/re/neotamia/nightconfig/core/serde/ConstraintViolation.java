package re.neotamia.nightconfig.core.serde;

import org.jetbrains.annotations.NotNull;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.FieldConstraints.AllowedValues;
import re.neotamia.nightconfig.core.serde.FieldConstraints.Constraint;
import re.neotamia.nightconfig.core.serde.FieldConstraints.Length;
import re.neotamia.nightconfig.core.serde.FieldConstraints.Maximum;
import re.neotamia.nightconfig.core.serde.FieldConstraints.Minimum;
import re.neotamia.nightconfig.core.serde.FieldConstraints.Pattern;
import re.neotamia.nightconfig.core.serde.FieldConstraints.Size;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * One value that a constraint of its field refuses.
 *
 * @param path       the path of the value, from the root of the configuration, in configuration
 *                   keys ({@link String}) and list indexes ({@link Integer}); empty when the
 *                   violation is not located (a section converted by code of the developer)
 * @param field      the field that declares the constraint
 * @param constraint the constraint that refuses the value
 * @param value      the Java value checked
 * @param message    the description of the violation, with its display path
 */
public record ConstraintViolation(
    @NotNull List<Object> path,
    @NotNull Field field,
    @NotNull Constraint constraint,
    @NotNull Object value,
    @NotNull String message) implements FieldViolation {

    /** Number of code points of a text kept in a message. */
    private static final int MAX_TEXT = 100;

    /**
     * Checks and copies the path.
     *
     * @param path       the path, copied; its elements are keys and indexes
     * @param field      the field
     * @param constraint the constraint
     * @param value      the value checked, not null
     * @param message    the message
     * @throws IllegalArgumentException if an element of the path is neither a {@link String} nor
     *                                  an {@link Integer}
     */
    public ConstraintViolation {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(field, "field");
        Objects.requireNonNull(constraint, "constraint");
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(message, "message");
        for (Object element : path) {
            if (!(element instanceof String) && !(element instanceof Integer)) {
                throw new IllegalArgumentException("Invalid path element " + element
                    + ": a path is made of keys (String) and indexes (Integer)");
            }
        }
        path = List.copyOf(path);
    }

    /**
     * Builds a violation and its message (contract constraints-api § 6).
     *
     * @param path       the path of the value, empty if not located
     * @param field      the field that declares the constraint
     * @param constraint the constraint that refuses the value
     * @param value      the value checked
     */
    static @NotNull ConstraintViolation of(@NotNull List<Object> path, @NotNull Field field,
                                           @NotNull Constraint constraint,
                                           @NotNull Object value) {
        String message = displayPath(path, field) + ": " + reason(constraint, value) + ", found "
            + found(constraint, value);
        return new ConstraintViolation(path, field, constraint, value, message);
    }

    /**
     * The path as written in a message: keys joined by {@code .}, indexes in brackets, a key that
     * contains {@code .}, {@code [} or {@code ]} between double quotes; for an empty path,
     * {@code <field> of <declaring class> (not located)}.
     */
    static @NotNull String displayPath(@NotNull List<?> path, @NotNull Field field) {
        if (path.isEmpty()) {
            return field.getName() + " of " + field.getDeclaringClass().getName()
                + " (not located)";
        }
        StringBuilder display = new StringBuilder();
        for (Object element : path) {
            if (element instanceof Integer) {
                display.append('[').append(element).append(']');
                continue;
            }
            String key = String.valueOf(element);
            if (display.length() > 0) {
                display.append('.');
            }
            if (key.indexOf('.') >= 0 || key.indexOf('[') >= 0 || key.indexOf(']') >= 0) {
                display.append('"').append(key).append('"');
            } else {
                display.append(key);
            }
        }
        return display.toString();
    }

    private static String reason(Constraint constraint, Object value) {
        if (constraint instanceof Minimum m) {
            return (m.exclusive() ? "must be greater than " : "must be at least ")
                + m.value().toPlainString();
        }
        if (constraint instanceof Maximum m) {
            return (m.exclusive() ? "must be less than " : "must be at most ")
                + m.value().toPlainString();
        }
        if (constraint instanceof Length l) {
            return "must have " + range(l.min(), l.max(), Length.UNBOUNDED) + " characters";
        }
        if (constraint instanceof Size s) {
            return "must have " + range(s.min(), s.max(), Size.UNBOUNDED) + " " + unit(value);
        }
        if (constraint instanceof Pattern p) {
            return "must match the pattern " + p.source();
        }
        AllowedValues allowed = (AllowedValues)constraint;
        return "must be one of " + allowed.values().stream()
            .map(v -> "\"" + v + "\"").collect(Collectors.joining(", "));
    }

    private static String range(int min, int max, int unbounded) {
        if (min == max) {
            return "exactly " + min;
        }
        if (max == unbounded) {
            return "at least " + min;
        }
        if (min == 0) {
            return "at most " + max;
        }
        return "between " + min + " and " + max;
    }

    private static String unit(Object value) {
        return value instanceof Map<?, ?> || value instanceof UnmodifiableConfig
            ? "entries" : "elements";
    }

    private static String found(Constraint constraint, Object value) {
        if (constraint instanceof Size) {
            return Size.count(value) + " " + unit(value);
        }
        if (value instanceof CharSequence text) {
            String quoted = quote(text);
            if (constraint instanceof Length) {
                return quoted + " (" + Character.codePointCount(text, 0, text.length())
                    + " characters)";
            }
            return quoted;
        }
        return String.valueOf(value);
    }

    /** The value in a message: a text quoted (and cut), {@code null}, or {@code toString}. */
    static String display(Object value) {
        if (value instanceof CharSequence text) {
            return quote(text);
        }
        return String.valueOf(value);
    }

    private static String quote(CharSequence text) {
        String string = text.toString();
        if (string.codePointCount(0, string.length()) <= MAX_TEXT) {
            return "\"" + string + "\"";
        }
        return "\"" + string.substring(0, string.offsetByCodePoints(0, MAX_TEXT)) + "...\"";
    }
}
