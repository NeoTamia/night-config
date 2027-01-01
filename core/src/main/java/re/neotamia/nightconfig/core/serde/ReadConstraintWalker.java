package re.neotamia.nightconfig.core.serde;

import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/**
 * The walk of a read that checks the constraints itself, with the keys of a describer: the check of the metadata layer after a read (contract M12), and
 * the fallback of the evaluator for an engine that checks no constraint itself (E4). It follows the raw source of the read in parallel (R8): an entry
 * skipped on write under a condition, whose key is absent from the source and that has no default value for a missing key, is not checked, since its
 * value is the one the skip implies.
 */
final class ReadConstraintWalker extends ConstraintWalker {

    private static final ObjectDeserializer DEFAULTS = ObjectDeserializer.blankBuilder().build();

    final List<ConstraintViolation> violations = new ArrayList<>();

    ReadConstraintWalker(ConfigKeyDescriber describer) {
        super(Direction.READ, describer);
    }

    @Override
    void visitSection(Object instance, TypeKeys.Section section, Class<?> view, @Nullable Object source, boolean unconverted) {
        for (KeyEntry entry : section.entries()) {
            Field field = entry.field();
            if (field == null || skippedAlways(entry)) {
                continue;
            }
            Object entrySource = entrySource(source, entry);
            if (entrySource == ABSENT && entry.writeSkip() == KeyEntry.Skip.CONDITIONAL && DEFAULTS.findDefaultValueSupplier(null, field, instance) == null) {
                continue; // the value implied by a key skipped on write, not a value read
            }
            Object value = read(field, instance);
            if (value == INACCESSIBLE) {
                continue;
            }
            path.add(entry.key());
            try {
                if (value != null) {
                    for (FieldConstraints.Constraint constraint : violatedBy(field, value)) {
                        violations.add(ConstraintViolation.of(currentPath(), field, constraint, value));
                    }
                }
                walkValue(value, entry.valueType(), entrySource == ABSENT ? null : entrySource, false);
            } finally {
                path.remove(path.size() - 1);
            }
        }
    }

    private List<FieldConstraints.Constraint> violatedBy(Field field, Object value) {
        FieldConstraints constraints = SerdeConstraints.of(field);
        try {
            return constraints.violatedBy(value);
        } catch (SerdeException e) {
            // a pattern that exhausted the stack: an error at this path, not a violation
            throw new SerdeException(ConstraintViolation.displayPath(path, field) + ": " + e.getMessage(), null, currentPath());
        }
    }
}
