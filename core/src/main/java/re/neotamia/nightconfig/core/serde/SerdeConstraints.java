package re.neotamia.nightconfig.core.serde;

import org.jetbrains.annotations.NotNull;

import java.lang.reflect.Field;
import java.lang.reflect.RecordComponent;
import java.util.Objects;
import java.util.Optional;

/**
 * Entry point of the declarative constraints of the serde: the constraints declared on a field,
 * read from the annotations {@code @SerdeMin}, {@code @SerdeMax}, {@code @SerdeDecimalMin},
 * {@code @SerdeDecimalMax}, {@code @SerdeLength}, {@code @SerdeSize}, {@code @SerdePattern} and
 * {@code @SerdeAllowedValues} of the package
 * {@link re.neotamia.nightconfig.core.serde.annotations}.
 * <p>
 * The declarations are checked the first time a field is read: a declaration that no value could
 * satisfy, or an annotation on a type it does not apply to, raises a {@link SerdeException} whose
 * message is {@code Invalid constraint on field <Class>.<field>: <reason>}. The constraints of a
 * valid field are cached; a refused field is not, and fails again at every use.
 */
public final class SerdeConstraints {

    private SerdeConstraints() {
    }

    /**
     * The constraints declared on a field.
     *
     * @param field the field
     * @return its constraints, {@link FieldConstraints#NONE} if it declares none
     * @throws SerdeException if the declaration is inconsistent
     */
    public static @NotNull FieldConstraints of(@NotNull Field field) {
        Objects.requireNonNull(field, "field");
        return ConstraintReader.of(field);
    }

    /**
     * The constraints declared on a record component, read from the private field of the
     * component: the same instance as {@link #of(Field)} of that field.
     *
     * @param component the record component
     * @return its constraints, {@link FieldConstraints#NONE} if it declares none
     * @throws SerdeException if the declaration is inconsistent
     */
    public static @NotNull FieldConstraints of(@NotNull RecordComponent component) {
        Objects.requireNonNull(component, "component");
        Field field;
        try {
            field = component.getDeclaringRecord().getDeclaredField(component.getName());
        } catch (NoSuchFieldException e) {
            throw new SerdeException("No field for the record component " + component, e);
        }
        return ConstraintReader.of(field);
    }

    /**
     * A validator that finds the keys with a describer.
     *
     * @param describer the describer of the engine whose write is predicted
     * @return the validator
     */
    public static @NotNull ConstraintValidator validator(@NotNull ConfigKeyDescriber describer) {
        return new ConstraintValidator(describer);
    }

    /**
     * A validator for the engines of a context: its {@link SerdeContext#keyDescriber()} mapped to
     * a validator.
     *
     * @param context the context
     * @return the validator, or an empty optional if no engine of the context describes its keys
     */
    public static @NotNull Optional<ConstraintValidator> validator(@NotNull SerdeContext context) {
        Objects.requireNonNull(context, "context");
        return context.keyDescriber().map(ConstraintValidator::new);
    }

    /**
     * An evaluator of the reads and writes of the engines of a context: every assertion and every
     * constraint, collected instead of raised.
     *
     * @param context the context
     * @return the evaluator, or an empty optional if no engine of the context describes its keys
     */
    public static @NotNull Optional<SerdeEvaluator> evaluator(@NotNull SerdeContext context) {
        Objects.requireNonNull(context, "context");
        return context.keyDescriber().map(describer -> new SerdeEvaluator(context, describer));
    }
}
