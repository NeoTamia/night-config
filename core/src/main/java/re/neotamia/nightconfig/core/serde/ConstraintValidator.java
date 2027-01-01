package re.neotamia.nightconfig.core.serde;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Checks the constraints of an object without converting it, and the declarations of a model
 * without any value.
 * <p>
 * {@link #validate(Object)} gives the verdict of a write of the object: it walks the sections
 * reachable from the object with the describer, in the order of their keys, resolves the
 * {@code SERIALIZING} default values and evaluates the skip annotations of the fork as a write
 * would, and returns every violation, with its path. It never raises the
 * {@link SerdeConstraintException} of a conversion. Its verdict equals the one of a write when the
 * skip predicates and the default providers of the model are deterministic; a section converted by
 * an adapter of the developer is not seen (the describer stops at it), while a write checks it
 * and reports it not located.
 * <p>
 * Obtained by {@link SerdeConstraints#validator(ConfigKeyDescriber)} or
 * {@link SerdeConstraints#validator(SerdeContext)}. Stateless besides its describer.
 */
public final class ConstraintValidator {

    private final ConfigKeyDescriber describer;

    ConstraintValidator(@NotNull ConfigKeyDescriber describer) {
        this.describer = Objects.requireNonNull(describer, "describer");
    }

    /**
     * The violations that a write of the value would raise.
     *
     * @param value the object to check, may be null
     * @return the violations, in walk order (keys depth first, a field before the fields of its
     * value); empty if none
     * @throws SerdeException if a declaration is inconsistent, or if the describer fails
     */
    public @NotNull List<ConstraintViolation> validate(@Nullable Object value) {
        if (value == null || !ConstraintCheck.rootMayReachConstraint(value)) {
            return List.of();
        }
        Walker walker = new Walker(describer);
        walker.walkValue(value, value.getClass(), null, false);
        return List.copyOf(walker.violations);
    }

    /**
     * Reads the constraints of every field of every section reachable from a type, through the
     * declared types of the fields (type arguments of the collections and the maps, component
     * types of the arrays), without any value.
     *
     * @param type the type of the model
     * @throws SerdeException for the first inconsistent declaration
     */
    public void checkDeclarations(@NotNull Type type) {
        Objects.requireNonNull(type, "type");
        ConstraintCheck.checkDeclarations(type);
    }

    /** The walk of a write, with the skips and the default values of the fork (R8). */
    private static final class Walker extends ConstraintWalker {
        final List<ConstraintViolation> violations = new ArrayList<>();

        Walker(ConfigKeyDescriber describer) {
            super(Direction.WRITE, describer);
        }

        @Override
        void visitSection(Object instance, TypeKeys.Section section, Class<?> view,
                          @Nullable Object source, boolean unconverted) {
            for (KeyEntry entry : section.entries()) {
                Field field = entry.field();
                if (field == null || skippedAlways(entry)) {
                    continue;
                }
                Object raw = read(field, instance);
                if (raw == INACCESSIBLE) {
                    continue;
                }
                if (entry.writeSkip() == KeyEntry.Skip.CONDITIONAL
                    && ConstraintCheck.skipsOnWrite(field, instance, raw)) {
                    continue; // not written: neither checked nor descended into
                }
                Object value = ConstraintCheck.writeDefault(field, instance, raw);
                path.add(entry.key());
                try {
                    for (FieldConstraints.Constraint constraint : violatedBy(field, value)) {
                        violations.add(ConstraintViolation.of(currentPath(), field, constraint,
                            value));
                    }
                    walkValue(value, entry.valueType(), null, false);
                } finally {
                    path.remove(path.size() - 1);
                }
            }
        }

        private List<FieldConstraints.Constraint> violatedBy(Field field, @Nullable Object value) {
            FieldConstraints constraints = SerdeConstraints.of(field);
            try {
                return constraints.violatedBy(value);
            } catch (SerdeException e) {
                // a pattern that exhausted the stack: not a violation, an error at this path
                throw new SerdeException(ConstraintViolation.displayPath(path, field) + ": "
                    + e.getMessage(), null, currentPath());
            }
        }
    }
}
