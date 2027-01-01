package re.neotamia.nightconfig.serde.gson;

import com.google.gson.ExclusionStrategy;
import com.google.gson.FieldAttributes;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.annotations.JsonAdapter;
import com.google.gson.reflect.TypeToken;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.KeyEntry;
import re.neotamia.nightconfig.core.serde.SerdeException;
import re.neotamia.nightconfig.core.serde.TypeKeys;

import java.lang.reflect.Field;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The section the metadata layer walks for a class the describer of Gson refuses (rule M9, G7): a
 * class the probe cannot instantiate, a constructor that refuses the default values, an adapter
 * Gson cannot build. The layer cannot apply the metadata of such a class, but it must not skip in
 * silence an annotation of the fork, nor the sections below the class.
 * <p>
 * The section holds the fields Gson binds, observed without any instance, in each direction: a copy
 * of the instance of Gson records the fields its exclusions keep ({@code transient},
 * {@code static}, {@code @Expose}, versions, the strategies of the developer). A field that holds
 * its own adapter ({@code @JsonAdapter}) is bound but not walked, since its value is the business
 * of the adapter; a type with an adapter of its own is described as such by the describer, which
 * stops the walk there. When the adapter of the class cannot be built at all, the fields Gson would
 * bind by default ({@link GsonFields#isKey}) are taken instead.
 * <p>
 * A bound field that carries an annotation of the default engine that Gson does not apply is
 * refused with its equivalent (FR-019), and one that carries a metadata annotation of the fork with
 * a {@link SerdeException} that gives the reason of the describer: the keys and the construction of
 * the class are not known, so its own metadata cannot be applied. The other fields carry no
 * annotation of the fork, so the layer applies nothing to them, but it follows their values, by
 * their class on write and by their declared type on read, so the sections below the class get
 * their metadata, and a value whose class carries an annotation Gson does not apply is refused at
 * its path, list indexes included.
 * <p>
 * A class of the JDK, of Gson or of Kotlin, an enum, an array, a collection, a dictionary and a
 * configuration are never given a section: their fields are not those of a file.
 */
final class UndescribedSections {

    private UndescribedSections() {
    }

    /**
     * @param gson   the derived instance of the engine
     * @param type   a type the describer refuses
     * @param reason the reason the describer gave, for the messages
     * @return the section of the fields Gson binds, or null when the type is not walked
     * @throws DefaultEngineAnnotations.Refusal if a bound field carries an annotation of the
     *     default engine that Gson does not apply, at its key
     * @throws SerdeException if a bound field carries a metadata annotation of the fork, at its
     *     key
     */
    static @Nullable TypeKeys.Section sectionOf(@NotNull Gson gson, @NotNull Type type,
                                                @NotNull String reason) {
        Class<?> raw = UntypedValues.rawOf(type);
        if (raw == null || !walked(raw)) {
            return null;
        }
        Set<Field> read = bound(gson, raw, false);
        Set<Field> written = bound(gson, raw, true);
        KeyEntry.Kind kind = raw.isRecord() ? KeyEntry.Kind.RECORD_COMPONENT : KeyEntry.Kind.FIELD;
        List<KeyEntry> entries = new ArrayList<>();
        for (GsonFields.Candidate candidate : GsonFields.candidates(gson, type)) {
            Field field = candidate.field();
            boolean isRead = read == null ? GsonFields.isKey(field) : read.contains(field);
            boolean isWritten = written == null ? GsonFields.isKey(field)
                    : written.contains(field);
            if (!isRead && !isWritten) {
                // a field Gson does not bind is not a key: its annotations change nothing
                continue;
            }
            String refusal = DefaultEngineAnnotations.refusalOf(field);
            if (refusal != null) {
                throw new DefaultEngineAnnotations.Refusal("The field `" + field.getName()
                        + "` of " + raw.getName() + " carries " + refusal,
                        List.of(candidate.key()));
            }
            if (DefaultEngineAnnotations.carriesMetadata(field)) {
                throw new SerdeException("The field `" + field.getName() + "` of "
                        + raw.getName() + " carries metadata annotations of the fork, which the"
                        + " Gson engine cannot apply to a class it cannot describe: " + reason
                        + ". Register an InstanceCreator that returns a valid instance, or remove"
                        + " the annotations", null, List.of(candidate.key()));
            }
            if (field.getAnnotation(JsonAdapter.class) != null) {
                // the value of the field is the business of its adapter
                continue;
            }
            entries.add(new KeyEntry(field.getName(), kind, candidate.key(),
                    alternates(candidate), candidate.valueType(),
                    isWritten ? KeyEntry.Skip.NEVER : KeyEntry.Skip.ALWAYS,
                    isRead ? KeyEntry.Skip.NEVER : KeyEntry.Skip.ALWAYS, field));
        }
        return new TypeKeys.Section(type, entries);
    }

    private static List<String> alternates(GsonFields.Candidate candidate) {
        Set<String> alternates = new LinkedHashSet<>(candidate.alternateKeys());
        alternates.remove(candidate.key());
        return List.copyOf(alternates);
    }

    /**
     * @return true for a class of the developer, whose fields are those of a section
     */
    private static boolean walked(Class<?> raw) {
        if (raw.isPrimitive() || raw.isArray() || raw.isEnum() || raw.isInterface()
                || Collection.class.isAssignableFrom(raw) || Map.class.isAssignableFrom(raw)
                || UnmodifiableConfig.class.isAssignableFrom(raw)) {
            return false;
        }
        String name = raw.getName();
        return !(name.startsWith("java.") || name.startsWith("javax.") || name.startsWith("jdk.")
                || name.startsWith("sun.") || name.startsWith("com.sun.")
                || name.startsWith("com.google.gson.") || name.startsWith("kotlin."));
    }

    /**
     * The fields Gson binds for a class in one direction, observed rather than recomputed: a
     * strategy added last is only asked about the fields every other rule of the instance keeps.
     *
     * @param gson      the derived instance
     * @param raw       the class
     * @param serialize true for the fields written, false for the fields read
     * @return the fields bound in that direction, or null when Gson cannot build the adapter of the
     *         class
     */
    private static @Nullable Set<Field> bound(Gson gson, Class<?> raw, boolean serialize) {
        Set<Field> fields = new LinkedHashSet<>();
        ExclusionStrategy recorder = new ExclusionStrategy() {
            @Override
            public boolean shouldSkipField(FieldAttributes attributes) {
                if (attributes.getDeclaringClass().isAssignableFrom(raw)) {
                    try {
                        fields.add(attributes.getDeclaringClass()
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
        };
        try {
            GsonBuilder builder = gson.newBuilder();
            if (serialize) {
                builder.addSerializationExclusionStrategy(recorder);
            } else {
                builder.addDeserializationExclusionStrategy(recorder);
            }
            builder.create().getAdapter(TypeToken.get(raw));
        } catch (RuntimeException exception) {
            return null;
        }
        return fields;
    }
}
