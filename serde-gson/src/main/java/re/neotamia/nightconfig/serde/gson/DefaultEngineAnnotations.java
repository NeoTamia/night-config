package re.neotamia.nightconfig.serde.gson;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.serde.SerdeException;
import re.neotamia.nightconfig.core.serde.annotations.SerdeAssert;
import re.neotamia.nightconfig.core.serde.annotations.SerdeComment;
import re.neotamia.nightconfig.core.serde.annotations.SerdeConfig;
import re.neotamia.nightconfig.core.serde.annotations.SerdeDefault;
import re.neotamia.nightconfig.core.serde.annotations.SerdeKey;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkip;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipDeserializingIf;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipSerializingIf;

import java.lang.reflect.Field;
import java.util.List;

/**
 * The annotations of the default engine that change a key or the presence of a field, which Gson
 * does not apply (FR-019, contract engine-modules § 4, Gson column). A field that carries one is
 * refused with a {@link SerdeException} that names the class, the field, the annotation and the
 * equivalent of Gson, or says that there is none, at the key Gson gives the field (rule K5).
 * <p>
 * A {@code @SerdeConfig} that fills only {@code comments}, {@code defaults} or {@code asserts} is
 * not concerned: the metadata layer applies it.
 */
final class DefaultEngineAnnotations {

    private static final String TRANSIENT = "the transient modifier, or @Expose with"
            + " excludeFieldsWithoutExposeAnnotation()";
    private static final String NOT_WRITTEN = "@Expose(serialize = false) with"
            + " excludeFieldsWithoutExposeAnnotation()";
    private static final String NOT_READ = "@Expose(deserialize = false) with"
            + " excludeFieldsWithoutExposeAnnotation()";

    private DefaultEngineAnnotations() {
    }

    /**
     * @param owner the class described
     * @param field a field of that class, or of one of its superclasses
     * @param key   the key Gson gives the field
     * @throws SerdeException if the field carries an annotation of the default engine that changes
     *                        its key or its presence
     */
    static void refuse(@NotNull Class<?> owner, @NotNull Field field, @NotNull String key) {
        String refusal = refusalOf(field);
        if (refusal != null) {
            throw new Refusal("The field `" + field.getName() + "` of " + owner.getName()
                    + " carries " + refusal, List.of(key));
        }
    }

    /**
     * The refusal of an annotation of the default engine: the metadata layer surfaces it for every
     * conversion (contract engine-modules § 4), where the other refusals of the describer leave
     * the conversion to Gson.
     */
    static final class Refusal extends SerdeException {

        private static final long serialVersionUID = 1L;

        Refusal(String message, List<?> configPath) {
            super(message, null, configPath);
        }
    }

    /**
     * @param field a field
     * @return true if the field carries an annotation of the fork that the metadata layer applies,
     *         or one of the default engine that changes its key or its presence
     */
    static boolean carriesMetadata(@NotNull Field field) {
        return field.getAnnotationsByType(SerdeComment.class).length > 0
                || field.getAnnotationsByType(SerdeDefault.class).length > 0
                || field.getAnnotationsByType(SerdeAssert.class).length > 0
                || field.getAnnotation(SerdeConfig.class) != null
                || field.getAnnotation(SerdeKey.class) != null
                || field.getAnnotation(SerdeSkip.class) != null
                || field.getAnnotation(SerdeSkipSerializingIf.class) != null
                || field.getAnnotation(SerdeSkipDeserializingIf.class) != null;
    }

    /**
     * @param field a field
     * @return the refusal of the annotation of the default engine the field carries, or null
     */
    static @Nullable String refusalOf(@NotNull Field field) {
        SerdeKey serdeKey = field.getAnnotation(SerdeKey.class);
        if (serdeKey != null) {
            return "@SerdeKey(\"" + serdeKey.value() + "\"), which Gson does not apply: use"
                    + " @SerializedName(\"" + serdeKey.value() + "\") instead";
        }
        SerdeConfig config = field.getAnnotation(SerdeConfig.class);
        if (config != null) {
            // the test of the default engine (AnnotationProcessor.resolveSerdeConfigKey): a blank
            // key is no key, and the field follows the naming strategy
            if (!config.key().isBlank()) {
                return "@SerdeConfig(key = \"" + config.key() + "\"), which Gson does not apply:"
                        + " use @SerializedName(\"" + config.key() + "\") instead";
            }
            String skip = null;
            for (SerdeSkip element : config.skip()) {
                skip = skip != null ? skip : skipOf("@SerdeConfig(skip = ...)", element.value(),
                        SerdeSkip.SkipIf.ALWAYS, TRANSIENT);
            }
            for (SerdeSkipSerializingIf element : config.skipSerializingIf()) {
                skip = skip != null ? skip : skipOf("@SerdeConfig(skipSerializingIf = ...)",
                        element.value(), SerdeSkipSerializingIf.SkipSerIf.ALWAYS, NOT_WRITTEN);
            }
            for (SerdeSkipDeserializingIf element : config.skipDeserializingIf()) {
                skip = skip != null ? skip : skipOf("@SerdeConfig(skipDeserializingIf = ...)",
                        element.value(), SerdeSkipDeserializingIf.SkipDeIf.ALWAYS, NOT_READ);
            }
            if (skip != null) {
                return skip;
            }
        }
        SerdeSkip skip = field.getAnnotation(SerdeSkip.class);
        if (skip != null) {
            return skipOf("@SerdeSkip", skip.value(), SerdeSkip.SkipIf.ALWAYS, TRANSIENT);
        }
        SerdeSkipSerializingIf notWritten = field.getAnnotation(SerdeSkipSerializingIf.class);
        if (notWritten != null) {
            return skipOf("@SerdeSkipSerializingIf", notWritten.value(),
                    SerdeSkipSerializingIf.SkipSerIf.ALWAYS, NOT_WRITTEN);
        }
        SerdeSkipDeserializingIf notRead = field.getAnnotation(SerdeSkipDeserializingIf.class);
        if (notRead != null) {
            return skipOf("@SerdeSkipDeserializingIf", notRead.value(),
                    SerdeSkipDeserializingIf.SkipDeIf.ALWAYS, NOT_READ);
        }
        return null;
    }

    /**
     * @return the refusal of a skip annotation: its equivalent when it always skips, the absence
     *         of equivalent when it skips according to the value, null when there is no annotation
     */
    private static <E extends Enum<E>> @Nullable String skipOf(String annotation,
                                                               E[] conditions,
                                                               E always, String equivalent) {
        if (conditions == null) {
            return null;
        }
        for (E condition : conditions) {
            if (condition == always) {
                return annotation + " (ALWAYS), which Gson does not apply: use " + equivalent
                        + " instead";
            }
        }
        return annotation + " " + List.of(conditions) + ", which skips the field according to"
                + " its value: Gson has no equivalent, the field is always written and read";
    }
}
