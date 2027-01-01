package re.neotamia.nightconfig.core.serde;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.serde.annotations.SerdeDefault;

import java.lang.reflect.Type;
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

    /** The raw source of the read, followed by the check of the constraints (R8). */
    private final Object source;

    /** The target type of the read. */
    private final Type target;

    /** The describer whose keys the check of the constraints walks. */
    private final ConfigKeyDescriber describer;

    /** The destination of {@code planReadInto}, restored on a constraint error (R8b); null otherwise. */
    private final @Nullable ConstraintCheck.ReadSnapshot snapshot;

    /** The evaluation this plan records into (E3), null for a normal read. */
    private final @Nullable EvaluationScope scope;

    ReadPlan(@Nullable MetadataWalker.Node root, @NotNull Map<List<Object>, SerdeDefault> omitted, @NotNull Object source, @NotNull Type target,
             @NotNull ConfigKeyDescriber describer, @Nullable ConstraintCheck.ReadSnapshot snapshot, @Nullable EvaluationScope scope) {
        this.root = root;
        this.omitted = omitted;
        this.source = source;
        this.target = target;
        this.describer = describer;
        this.snapshot = snapshot;
        this.scope = scope;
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
     * <p>
     * Then the constraints of the result are checked, in the read direction, with the source of the read (contract M12): a violation raises a
     * {@link SerdeConstraintException}, after the destination of {@link SerdeMetadata#planReadInto} is restored to its state before the read. In an
     * evaluation, the assertion failures and the violations are recorded instead, and nothing is restored (E3).
     *
     * @param result the object the engine built, or the destination it filled
     * @throws SerdeAssertException     if an assertion fails, with the path of the entry
     * @throws SerdeConstraintException if a value read violates a constraint
     * @throws SerdeException           if a default value provider is invalid or fails, or if a declaration met by the check is inconsistent
     */
    public void complete(@NotNull Object result) {
        Objects.requireNonNull(result, "result");
        if (root != null) {
            MetadataWalker.complete(root, result, scope);
        }
        if (scope == null && !ConstraintCheck.mayReachConstraint(target)) {
            return;
        }
        ReadConstraintWalker walker = new ReadConstraintWalker(describer);
        try {
            walker.walkValue(result, target, source, false);
        } catch (SerdeException e) {
            if (scope == null && snapshot != null) {
                snapshot.restore(e);
            }
            throw e;
        }
        if (scope != null) {
            scope.violations.addAll(walker.violations);
            scope.constraintsChecked = true;
            return;
        }
        if (!walker.violations.isEmpty()) {
            SerdeConstraintException error = new SerdeConstraintException(walker.violations);
            if (snapshot != null) {
                snapshot.restore(error);
            }
            throw error;
        }
    }
}
