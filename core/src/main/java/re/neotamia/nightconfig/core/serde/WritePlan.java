package re.neotamia.nightconfig.core.serde;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableConfig;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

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

    /** The constraints and the assertions of the write (contract M10). */
    private final MetadataWalker.WriteChecks checks;

    /** The destination of {@code serializeFields}, null for {@code serialize}. */
    private final @Nullable Config destination;

    /** The snapshot of the destination, taken only when an error waits for the conversion. */
    private @Nullable ConstraintCheck.WriteSnapshot snapshot;

    /** The paths the engine asked {@link #replaces(List)} for: the members the conversion wrote. */
    private final Set<List<Object>> written = new HashSet<>();

    /** True when the error waits for the keys the engine writes (a candidate comes first, M10). */
    private boolean deferred;

    WritePlan(@NotNull Map<List<Object>, Object> replacements, @NotNull Map<List<Object>, String> comments, @NotNull MetadataWalker.WriteChecks checks,
              @Nullable Config destination) {
        this.replacements = replacements;
        this.comments = comments;
        this.checks = checks;
        this.destination = destination;
    }

    /**
     * Chooses the error of the constraints and the assertions before the conversion, when the inclusion decision of the engine does not matter
     * (contract M10): without a candidate before the first failed assertion, the error is raised now; otherwise it waits for
     * {@link #applyComments(Object)}, and the destination is kept in a snapshot. In an evaluation, the failures are recorded instead (E3): at once
     * for the ones that do not depend on the conversion (E10), after it for the candidates.
     */
    void decideBeforeConversion() {
        List<MetadataWalker.WriteChecks.Failure> failures = checks.failures;
        EvaluationScope scope = checks.scope;
        if (scope != null) {
            scope.constraintsChecked = true;
            record(scope, false);
            deferred = failures.stream().anyMatch(MetadataWalker.WriteChecks.Failure::candidate);
            return;
        }
        for (MetadataWalker.WriteChecks.Failure failure : failures) {
            if (failure.candidate()) {
                deferred = true;
                snapshot = destination == null ? null : new ConstraintCheck.WriteSnapshot(destination);
                return;
            }
            if (failure.assertion() != null) {
                break;
            }
        }
        RuntimeException error = choose(false);
        if (error != null) {
            throw error;
        }
    }

    /** @return true if the engine wrote every conditional key on the path of a failure */
    private boolean counts(MetadataWalker.WriteChecks.Failure failure) {
        return written.containsAll(failure.conditions());
    }

    /**
     * The error of the failures in field order: at the first failed assertion, the violations before it if any, else the assertion; without a failed
     * assertion, every violation. A candidate counts only when the engine wrote every conditional key on its path.
     *
     * @param converted true after the conversion, when the written keys are known
     * @return the error to raise, or null if none
     */
    private @Nullable RuntimeException choose(boolean converted) {
        List<ConstraintViolation> violations = new ArrayList<>();
        for (MetadataWalker.WriteChecks.Failure failure : checks.failures) {
            if (failure.assertion() != null) {
                return violations.isEmpty() ? failure.assertion() : new SerdeConstraintException(violations);
            }
            if (failure.candidate() && (!converted || !counts(failure))) {
                continue;
            }
            for (FieldConstraints.Constraint constraint : failure.violated()) {
                violations.add(ConstraintViolation.of(failure.path(), failure.field(), constraint, failure.value()));
            }
        }
        return violations.isEmpty() ? null : new SerdeConstraintException(violations);
    }

    /**
     * Records the failures in an evaluation (E3).
     *
     * @param candidates false for the failures that do not depend on the conversion, true for the candidates the engine wrote
     */
    private void record(EvaluationScope scope, boolean candidates) {
        for (MetadataWalker.WriteChecks.Failure failure : checks.failures) {
            if (failure.candidate() != candidates || candidates && !counts(failure)) {
                continue;
            }
            for (FieldConstraints.Constraint constraint : failure.violated()) {
                scope.violations.add(ConstraintViolation.of(failure.path(), failure.field(), constraint, failure.value()));
            }
            scope.addFailures(failure.path(), failure.field(), failure.pending());
        }
    }

    /**
     * Whether the engine writes a default value instead of the value of the field at a path.
     *
     * @param path the path of the entry about to be written
     * @return true if the engine must write {@link #replacement(List)} instead of the value of the
     *         field
     */
    public boolean replaces(@NotNull List<Object> path) {
        Objects.requireNonNull(path, "path");
        // the engine asks for each member it writes: the written keys of the candidates (M10)
        written.add(List.copyOf(path));
        return replacements.containsKey(path);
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
        applyComments((Object)written);
    }

    /**
     * Completes a write once the engine converted the value: sets the comments of the written fields, as {@link #applyComments(Config)}, on a written
     * configuration, and raises the error of the constraints that waited for the keys the engine wrote (contract M10): a candidate counts only when
     * its key was written, in a configuration or in the sections of a written list. Before raising, the destination given to
     * {@link SerdeMetadata#planWrite(Object, Config)} is restored to its state before the write. {@code serialize} calls it with its result, a
     * configuration or not.
     *
     * @param written the value the engine wrote, at the root of the conversion, possibly null
     * @throws SerdeConstraintException if a written value violates a constraint
     * @throws SerdeAssertException     if an assertion failed and no written violation precedes it
     */
    public void applyComments(@Nullable Object written) {
        if (written instanceof Config config) {
            setComments(config);
        }
        if (!deferred) {
            return;
        }
        deferred = false;
        if (checks.scope != null) {
            record(checks.scope, true);
            return;
        }
        RuntimeException error = choose(true);
        if (error != null) {
            if (snapshot != null) {
                snapshot.restore();
            }
            throw error;
        }
    }

    private void setComments(Config written) {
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
    private static @Nullable Object sectionOf(Object written, List<Object> path) {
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
