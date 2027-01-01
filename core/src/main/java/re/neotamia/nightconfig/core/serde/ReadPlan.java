package re.neotamia.nightconfig.core.serde;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.serde.annotations.SerdeDefault;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * What the metadata layer decided for one read: the entries the engine must not convert, because
 * a default value replaces them, and the assertions to check once the engine has built its result
 * (contract metadata-layer § 3).
 * <p>
 * A plan is made by {@link SerdeMetadata#planRead(Object, java.lang.reflect.Type)} or
 * {@link SerdeMetadata#planReadInto(re.neotamia.nightconfig.core.UnmodifiableConfig, Object)} for
 * one conversion, used by the engine during that conversion, then abandoned. It is not shared
 * between threads.
 * <p>
 * Paths are lists of keys ({@link String}) and list indexes ({@link Integer}), from the root of the
 * conversion to the entry; a key is the one present in the configuration, the key of the entry or
 * the alternate name read in its place (rule M8).
 */
public final class ReadPlan {

    /** What the completion does, from the root of the read; null when it does nothing. */
    private final @Nullable MetadataWalker.Node root;

    /** The default value that replaces each omitted entry. */
    private final Map<List<Object>, SerdeDefault> omitted;

    ReadPlan(@Nullable MetadataWalker.Node root, @NotNull Map<List<Object>, SerdeDefault> omitted) {
        this.root = root;
        this.omitted = omitted;
    }

    /**
     * Whether the engine leaves an entry out of its conversion: a default value replaces it, and
     * the raw value is never converted (rule M2).
     *
     * @param path the path of the entry about to be read
     * @return true if the engine must not convert the entry at this path
     */
    public boolean omits(@NotNull List<Object> path) {
        return omitted.containsKey(Objects.requireNonNull(path, "path"));
    }

    /**
     * Completes the result the engine built: assigns the default values to the omitted entries,
     * then checks the assertions of the {@code DESERIALIZING} phase on the result and on every
     * section reachable from it. The fields of a section are checked before the field that holds
     * it (post-order, rule M3), like the default engine does.
     *
     * @param result the object the engine built, or the destination it filled
     * @throws SerdeAssertException if an assertion fails, with the path of the entry
     * @throws SerdeException       if a default value provider is invalid or fails
     */
    public void complete(@NotNull Object result) {
        Objects.requireNonNull(result, "result");
        if (root != null) {
            root.complete(result);
        }
    }
}
