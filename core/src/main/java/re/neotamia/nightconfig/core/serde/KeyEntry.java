package re.neotamia.nightconfig.core.serde;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Type;
import java.util.List;
import java.util.Objects;

/**
 * One key of a {@link TypeKeys.Section}: the member it comes from, the name the engine writes, the
 * other names it accepts, and whether the engine skips it.
 * <p>
 * An entry with a {@link Skip#ALWAYS} in both directions is not a key of the file; it stays listed
 * so that an integrator knows that the member exists and is skipped (rule K2 of the fork contract).
 * The order of the entries is the order in which the engine writes them.
 *
 * @param javaName      the name of the field, the property or the component in Java
 * @param kind          the member the entry comes from
 * @param key           the key the engine writes; the empty string is a key, and a serializer
 *                      writes it (code review of the PR, comment 5091409249)
 * @param alternateKeys the other keys accepted on read, in the order of the engine; without
 *                      duplicate nor {@link #key}
 * @param valueType     the declared type, generic parameters included
 * @param writeSkip     whether the engine skips the key when it writes
 * @param readSkip      whether the engine skips the key when it reads
 * @param field         the field behind the member, {@code null} for a property without one
 * @see TypeKeys
 */
public record KeyEntry(
        @NotNull String javaName,
        @NotNull Kind kind,
        @NotNull String key,
        @NotNull List<String> alternateKeys,
        @NotNull Type valueType,
        @NotNull Skip writeSkip,
        @NotNull Skip readSkip,
        @Nullable Field field) {

    /**
     * Copies the alternate keys, so that the entry cannot change after it is given.
     *
     * @throws NullPointerException     if an argument other than {@code field} is null, or if an
     *                                  alternate key is null
     * @throws IllegalArgumentException if an alternate key is equal to {@code key} or repeated. An
     *                                  empty key and an empty alternate key are allowed: a
     *                                  configuration accepts them, and so does a serializer
     *                                  ({@code @SerdeKey("")})
     */
    public KeyEntry {
        Objects.requireNonNull(javaName, "javaName");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(alternateKeys, "alternateKeys");
        Objects.requireNonNull(valueType, "valueType");
        Objects.requireNonNull(writeSkip, "writeSkip");
        Objects.requireNonNull(readSkip, "readSkip");
        alternateKeys = List.copyOf(alternateKeys);
        for (String alternate : alternateKeys) {
            if (alternate.equals(key)) {
                throw new IllegalArgumentException("Invalid alternate key '" + alternate
                        + "' for " + javaName + ": a key must be distinct from '" + key + "'");
            }
        }
        if (alternateKeys.stream().distinct().count() != alternateKeys.size()) {
            throw new IllegalArgumentException("Repeated alternate key for " + javaName + ": "
                    + alternateKeys);
        }
    }

    /**
     * The member an entry comes from.
     */
    public enum Kind {
        /**
         * A field of the class.
         */
        FIELD,
        /**
         * A property of a bean model, when the engine describes properties rather than fields.
         */
        PROPERTY,
        /**
         * A component of a record.
         */
        RECORD_COMPONENT
    }

    /**
     * Whether an engine skips a key.
     */
    public enum Skip {
        /**
         * Never skipped in this direction.
         */
        NEVER,
        /**
         * Skipped according to the value; the key stays a declared key.
         */
        CONDITIONAL,
        /**
         * Always skipped in this direction.
         */
        ALWAYS
    }
}
