package re.neotamia.nightconfig.core.serde;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableConfig;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * What the metadata layer decided for one write: the default values to write in place of the
 * values of the fields, and the comments of the written keys (contract metadata-layer § 2).
 * <p>
 * A plan is made by {@link SerdeMetadata#planWrite(Object)} for one conversion, used by the engine
 * during that conversion, then abandoned. It is not shared between threads.
 * <p>
 * Paths are lists of keys ({@link String}) and list indexes ({@link Integer}), from the root of the
 * conversion to the entry; the keys are those the engine writes ({@link KeyEntry#key()}).
 */
public final class WritePlan {

    /** The default value to write at each path, possibly null. */
    private final Map<List<Object>, Object> replacements;

    /** The comment of each commented field, in write order. */
    private final Map<List<Object>, String> comments;

    WritePlan(@NotNull Map<List<Object>, Object> replacements,
              @NotNull Map<List<Object>, String> comments) {
        this.replacements = replacements;
        this.comments = comments;
    }

    /**
     * Whether the engine writes a default value instead of the value of the field at a path.
     *
     * @param path the path of the entry about to be written
     * @return true if the engine must write {@link #replacement(List)} instead of the value of the
     *         field
     */
    public boolean replaces(@NotNull List<Object> path) {
        return replacements.containsKey(Objects.requireNonNull(path, "path"));
    }

    /**
     * The default value to write at a path, which the engine converts with the declared type of
     * the field, through its own write path, in place of the value of the field.
     *
     * @param path the path of the entry about to be written
     * @return the default value, possibly null
     * @throws IllegalArgumentException if {@link #replaces(List)} is false for this path
     */
    public @Nullable Object replacement(@NotNull List<Object> path) {
        if (!replaces(path)) {
            throw new IllegalArgumentException("No default value replaces the entry at " + path);
        }
        return replacements.get(path);
    }

    /**
     * Sets the comments of the written fields on a written configuration. A comment is set only on
     * a key that was written, in a section that is a {@link CommentedConfig}: the sections of the
     * configuration and those of its lists are reached by the path of each comment, and nothing is
     * done for a configuration that does not keep comments (rule M1).
     *
     * @param written the configuration the engine wrote, at the root of the conversion
     */
    public void applyComments(@NotNull Config written) {
        Objects.requireNonNull(written, "written");
        for (Map.Entry<List<Object>, String> comment : comments.entrySet()) {
            List<Object> path = comment.getKey();
            Object section = sectionOf(written, path);
            Object key = path.get(path.size() - 1);
            if (section instanceof CommentedConfig commented && key instanceof String name
                    && commented.contains(List.of(name))) {
                commented.setComment(List.of(name), comment.getValue());
            }
        }
    }

    /**
     * @return the value that holds the last element of the path, or null if the configuration does
     *         not have it
     */
    private static @Nullable Object sectionOf(Config written, List<Object> path) {
        Object current = written;
        for (int i = 0; i < path.size() - 1 && current != null; i++) {
            Object step = path.get(i);
            if (step instanceof String key && current instanceof UnmodifiableConfig config) {
                current = config.getRaw(List.of(key));
            } else if (step instanceof Integer index && current instanceof List<?> list
                    && index >= 0 && index < list.size()) {
                current = list.get(index);
            } else {
                current = null;
            }
        }
        return current;
    }
}
