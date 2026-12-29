package re.neotamia.nightconfig.serde.gson;

import com.google.gson.ExclusionStrategy;
import com.google.gson.FieldAttributes;
import com.google.gson.Gson;
import com.google.gson.annotations.JsonAdapter;
import com.google.gson.annotations.SerializedName;
import com.google.gson.reflect.TypeToken;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.serde.KeyEntry;
import re.neotamia.nightconfig.core.serde.TypeKeys;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
     * @param type the type to inspect, generic parameters included: the type of a field is resolved
     *             against it, so a `Box<String>` gives a `String` for its `T value`
     * @return the candidate fields, subclass first, in the order Gson binds them
     */
    static @NotNull List<Candidate> candidates(@NotNull Gson gson, @NotNull Type type) {
        Class<?> raw = UntypedValues.rawOf(type);
        if (raw == null) {
            return List.of();
        }
        Map<TypeVariable<?>, Type> variables = UntypedValues.variables(type);
        List<Candidate> candidates = new ArrayList<>();
        for (Class<?> current = raw; current != null && current != Object.class;
             current = current.getSuperclass()) {
            for (Field field : current.getDeclaredFields()) {
                if (field.isSynthetic()) {
                    continue;
                }
                candidates.add(candidate(gson, field, variables));
            }
        }
        return candidates;
    }

    private static Candidate candidate(Gson gson, Field field,
                                       Map<TypeVariable<?>, Type> variables) {
        Type valueType = UntypedValues.resolve(field.getGenericType(), variables);
        SerializedName serialized = field.getAnnotation(SerializedName.class);
        if (serialized != null) {
            return new Candidate(field, serialized.value(), List.of(serialized.alternate()),
                    valueType);
        }
        String key = gson.fieldNamingStrategy().translateName(field);
        return new Candidate(field, key, List.of(), valueType);
    }

    /**
     * The candidate a key names, for the callers that have no description of the class: it answers
     * the written key and the alternate names of {@code @SerializedName}, so it cannot tell a field
     * Gson binds from one it skips, nor an alternate name of the naming strategy. A caller that can
     * describe the class uses {@link #readEntries} instead.
     *
     * @param gson the instance that gives the keys
     * @param type the type to inspect, generic parameters included
     * @param key  a key written by the engine, or one of its alternate names
     * @return the candidate that reads this key, or null
     */
    static @Nullable Candidate find(@NotNull Gson gson, @NotNull Type type,
                                    @NotNull String key) {
        for (Candidate candidate : candidates(gson, type)) {
            if (candidate.key().equals(key) || candidate.alternateKeys().contains(key)) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * The members a read binds a key as, taken from the description of a class: a candidate whose
     * key, or one of whose alternate names, is the given key is not enough, since a field that Gson
     * does not read may share it with the field it does read, and since the alternate names of the
     * naming strategy only exist from Gson 2.13.1. The description answers what the read really
     * binds (contract key-access K1, rule K7).
     * <p>
     * Two fields may share a key, and the description of a class is a list of keys: the verdicts of
     * a key are those of the fields that carry it. The field Gson binds is the one the exclusions
     * of the instance keep on read, which {@link #boundFields} observes; when none is known (a
     * class whose adapter cannot be built), every entry of the key is given, and the caller
     * decides.
     *
     * @param description the description of a class
     * @param key         a key of the tree
     * @param boundFields the fields the read binds, by identity
     * @return the entries the read binds the key as, empty when it binds no member for it: an
     *         unknown key, a member skipped on read, or a key of a class written as a single value
     */
    static @NotNull List<KeyEntry> readEntries(@NotNull TypeKeys description,
                                               @NotNull String key,
                                               @NotNull Set<Field> boundFields) {
        if (!(description instanceof TypeKeys.Section section)) {
            return List.of();
        }
        List<KeyEntry> entries = new ArrayList<>(1);
        List<KeyEntry> keys = new ArrayList<>(1);
        for (KeyEntry entry : section.entries()) {
            if (entry.field() == null || entry.readSkip() != KeyEntry.Skip.NEVER) {
                continue;
            }
            if (entry.key().equals(key) || entry.alternateKeys().contains(key)) {
                entries.add(entry);
                if (boundFields.contains(entry.field())) {
                    keys.add(entry);
                }
            }
        }
        // of two fields of the same key, Gson binds the one its exclusions keep, and the
        // description cannot tell them apart since it describes keys: the field the exclusions of
        // the instance keep on read wins, and the others are only returned when none is
        return keys.isEmpty() ? entries : keys;
    }

    /**
     * The fields Gson binds on read for a class, by java name, observed rather than recomputed: a
     * copy of the instance records the fields its exclusions keep, since a strategy added last is
     * only asked about the fields every other rule keeps (modifiers, {@code @Expose},
     * {@code @Since} and {@code @Until}, the strategies of the developer, its version).
     * <p>
     * Building the adapter of the class is what fills the set, so a class Gson cannot adapt gives
     * an empty set and the caller falls back on the description. The adapters of the field types
     * are built on the way, so only the fields declared by the class or one of its superclasses
     * are kept.
     *
     * @param gson the derived instance
     * @param type the class to observe
     * @return the fields a read binds, by the identity of the field: a field a subclass shadows
     *         stays distinct from the field of its superclass of the same name
     */
    static @NotNull Set<Field> boundFields(@NotNull Gson gson, @NotNull Class<?> type) {
        Set<Field> names = new LinkedHashSet<>();
        try {
            Gson recorder = gson.newBuilder()
                    .addDeserializationExclusionStrategy(new ExclusionStrategy() {
                        @Override
                        public boolean shouldSkipField(FieldAttributes attributes) {
                            // building the adapter of the class builds those of its field types
                            // too: only a field of the class or of a superclass is one of its own
                            if (attributes.getDeclaringClass().isAssignableFrom(type)) {
                                try {
                                    names.add(attributes.getDeclaringClass()
                                            .getDeclaredField(attributes.getName()));
                                } catch (NoSuchFieldException | RuntimeException ignored) {
                                    // a field the fork cannot name is one no conversion tracks
                                }
                            }
                            return false;
                        }

                        @Override
                        public boolean shouldSkipClass(Class<?> clazz) {
                            return false;
                        }
                    })
                    .create();
            recorder.getAdapter(TypeToken.get(type));
        } catch (RuntimeException exception) {
            // a class Gson cannot adapt has no field a read binds that the fork knows
            return Set.of();
        }
        return names;
    }

    /**
     * A field Gson binds: neither static, nor transient, nor synthetic, and without the adapter of
     * {@code @JsonAdapter}, which makes of it an opaque value. It is the fallback of the descent of
     * an error, for a class the describer refuses: {@link #boundFields} is the observed answer.
     *
     * @param field a reflection field
     * @return true if the field is a key of the engine, worth descending into
     */
    static boolean isKey(@NotNull Field field) {
        int modifiers = field.getModifiers();
        return !field.isSynthetic()
                && !Modifier.isStatic(modifiers)
                && !Modifier.isTransient(modifiers)
                && field.getAnnotation(JsonAdapter.class) == null;
    }
}
