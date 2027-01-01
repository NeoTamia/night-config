package re.neotamia.nightconfig.serde.jackson;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.serde.SerdeException;
import re.neotamia.nightconfig.core.serde.annotations.SerdeConfig;
import re.neotamia.nightconfig.core.serde.annotations.SerdeKey;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkip;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipDeserializingIf;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipSerializingIf;

import java.lang.reflect.Field;
import java.util.List;

/**
 * The annotations of the default engine that change a key or the presence of a field, which
 * Jackson does not apply (FR-019, contract engine-modules § 4, Jackson column). A field that
 * carries one is refused with a {@link SerdeException} that names the class, the field, the
 * annotation and the equivalent of Jackson, or says that there is none, at the key Jackson gives
 * the property (rule K5).
 * <p>
 * A {@code @SerdeConfig} that fills only {@code comments}, {@code defaults} or {@code asserts} is
 * not concerned: the metadata layer applies it.
 */
final class DefaultEngineAnnotations {

    private static final String IGNORED = "@JsonIgnore";
    private static final String NOT_WRITTEN = "@JsonProperty(access = WRITE_ONLY)";
    private static final String NOT_READ = "@JsonProperty(access = READ_ONLY)";
    private static final String BY_VALUE_ON_WRITE = "@JsonInclude(NON_NULL) or"
            + " @JsonInclude(NON_EMPTY) on write";
    private static final String CUSTOM_ON_WRITE = "@JsonInclude(value = CUSTOM, valueFilter = ...)"
            + " on write";

    private DefaultEngineAnnotations() {
    }

    /**
     * @param owner the class described
     * @param field a field of that class, or of one of its superclasses
     * @param key   the key Jackson gives the property of the field
     * @throws SerdeException if the field carries an annotation of the default engine that changes
     *                        its key or its presence
     */
    static void refuse(@NotNull Class<?> owner, @NotNull Field field, @NotNull String key) {
        String refusal = refusalOf(field);
        if (refusal != null) {
            throw new SerdeException("The field `" + field.getName() + "` of " + owner.getName()
                    + " carries " + refusal, null, List.of(key));
        }
    }

    private static @Nullable String refusalOf(Field field) {
        SerdeKey serdeKey = field.getAnnotation(SerdeKey.class);
        if (serdeKey != null) {
            return renamed("@SerdeKey(\"" + serdeKey.value() + "\")", serdeKey.value());
        }
        SerdeConfig config = field.getAnnotation(SerdeConfig.class);
        if (config != null) {
            // the test of the default engine (AnnotationProcessor.resolveSerdeConfigKey): a blank
            // key is no key, and the field follows the naming strategy
            if (!config.key().isBlank()) {
                return renamed("@SerdeConfig(key = \"" + config.key() + "\")", config.key());
            }
            String skip = null;
            for (SerdeSkip element : config.skip()) {
                skip = skip != null ? skip : skip("@SerdeConfig(skip = ...)", element.value());
            }
            for (SerdeSkipSerializingIf element : config.skipSerializingIf()) {
                skip = skip != null ? skip : notWritten("@SerdeConfig(skipSerializingIf = ...)",
                        element.value());
            }
            for (SerdeSkipDeserializingIf element : config.skipDeserializingIf()) {
                skip = skip != null ? skip : notRead("@SerdeConfig(skipDeserializingIf = ...)",
                        element.value());
            }
            if (skip != null) {
                return skip;
            }
        }
        SerdeSkip skip = field.getAnnotation(SerdeSkip.class);
        if (skip != null) {
            return skip("@SerdeSkip", skip.value());
        }
        SerdeSkipSerializingIf notWritten = field.getAnnotation(SerdeSkipSerializingIf.class);
        if (notWritten != null) {
            return notWritten("@SerdeSkipSerializingIf", notWritten.value());
        }
        SerdeSkipDeserializingIf notRead = field.getAnnotation(SerdeSkipDeserializingIf.class);
        if (notRead != null) {
            return notRead("@SerdeSkipDeserializingIf", notRead.value());
        }
        return null;
    }

    private static String renamed(String annotation, String key) {
        return annotation + ", which Jackson does not apply: use @JsonProperty(\"" + key
                + "\") instead";
    }

    private static String skip(String annotation, SerdeSkip.SkipIf[] conditions) {
        List<SerdeSkip.SkipIf> all = List.of(conditions);
        if (all.contains(SerdeSkip.SkipIf.ALWAYS)) {
            return always(annotation, IGNORED);
        }
        if (all.contains(SerdeSkip.SkipIf.CUSTOM)) {
            return annotation + " " + all + ", which Jackson does not apply: use "
                    + CUSTOM_ON_WRITE + "; there is no equivalent on read";
        }
        return annotation + " " + all + ", which Jackson does not apply: use "
                + BY_VALUE_ON_WRITE + "; there is no equivalent on read";
    }

    private static String notWritten(String annotation,
                                     SerdeSkipSerializingIf.SkipSerIf[] conditions) {
        List<SerdeSkipSerializingIf.SkipSerIf> all = List.of(conditions);
        if (all.contains(SerdeSkipSerializingIf.SkipSerIf.ALWAYS)) {
            return always(annotation, NOT_WRITTEN);
        }
        if (all.contains(SerdeSkipSerializingIf.SkipSerIf.CUSTOM)) {
            return annotation + " " + all + ", which Jackson does not apply: use "
                    + CUSTOM_ON_WRITE + " instead";
        }
        return annotation + " " + all + ", which Jackson does not apply: use "
                + BY_VALUE_ON_WRITE + " instead";
    }

    private static String notRead(String annotation,
                                  SerdeSkipDeserializingIf.SkipDeIf[] conditions) {
        List<SerdeSkipDeserializingIf.SkipDeIf> all = List.of(conditions);
        if (all.contains(SerdeSkipDeserializingIf.SkipDeIf.ALWAYS)) {
            return always(annotation, NOT_READ);
        }
        return noEquivalent(annotation, all);
    }

    private static String always(String annotation, String equivalent) {
        return annotation + " (ALWAYS), which Jackson does not apply: use " + equivalent
                + " instead";
    }

    private static String noEquivalent(String annotation, List<?> conditions) {
        return annotation + " " + conditions + ", which skips the field according to its value:"
                + " Jackson has no equivalent, the field is always written and read";
    }
}
