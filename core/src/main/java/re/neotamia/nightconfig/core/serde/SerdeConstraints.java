package re.neotamia.nightconfig.core.serde;

import org.jetbrains.annotations.NotNull;

import java.lang.reflect.Field;
import java.lang.reflect.RecordComponent;
import java.util.Objects;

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
}
