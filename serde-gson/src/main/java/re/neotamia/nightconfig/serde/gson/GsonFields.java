package re.neotamia.nightconfig.serde.gson;

import com.google.gson.Gson;
import com.google.gson.annotations.SerializedName;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;

/**
 * The candidate fields of a class, with the key Gson gives them (research R12).
 * <p>
 * The candidates are the non-synthetic fields of the class then of its superclasses, in the order
 * Gson uses to bind them. A field is not a key because of its class: the exclusions (modifiers,
 * {@code @Expose}, {@code @Since}, exclusion strategies of the developer) are observed by
 * {@link GsonFieldProbe}, never recomputed.
 */
final class GsonFields {

    private GsonFields() {
    }

    /**
     * A field Gson may bind, with the names it gives it.
     *
     * @param field         the reflection field
     * @param key           the key Gson writes
     * @param alternateKeys the other names accepted on read, empty without
     *                      {@code @SerializedName}
     * @param valueType     the declared type, generic parameters included
     */
    record Candidate(@NotNull Field field, @NotNull String key, @NotNull List<String> alternateKeys,
                     @NotNull Type valueType) {

        /**
         * @return the name of the field in Java
         */
        @NotNull
        String javaName() {
            return field.getName();
        }
    }

    /**
     * @param gson the instance that gives the keys (its naming strategy applies)
     * @param type the class to inspect
     * @return the candidate fields, subclass first, in the order Gson binds them
     */
    static @NotNull List<Candidate> candidates(@NotNull Gson gson, @NotNull Class<?> type) {
        List<Candidate> candidates = new ArrayList<>();
        for (Class<?> current = type; current != null && current != Object.class;
             current = current.getSuperclass()) {
            for (Field field : current.getDeclaredFields()) {
                if (field.isSynthetic()) {
                    continue;
                }
                candidates.add(candidate(gson, field));
            }
        }
        return candidates;
    }

    private static Candidate candidate(Gson gson, Field field) {
        SerializedName serialized = field.getAnnotation(SerializedName.class);
        if (serialized != null) {
            return new Candidate(field, serialized.value(), List.of(serialized.alternate()),
                    field.getGenericType());
        }
        String key = gson.fieldNamingStrategy().translateName(field);
        return new Candidate(field, key, List.of(), field.getGenericType());
    }

    /**
     * @param gson the instance that gives the keys
     * @param type the class to inspect
     * @param key  a written key
     * @return the candidate whose key is this one, or null
     */
    static @Nullable Candidate find(@NotNull Gson gson, @NotNull Class<?> type,
                                    @NotNull String key) {
        for (Candidate candidate : candidates(gson, type)) {
            if (candidate.key().equals(key)) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * @param field a reflection field
     * @return true if the field is static
     */
    static boolean isStatic(@NotNull Field field) {
        return Modifier.isStatic(field.getModifiers());
    }
}
