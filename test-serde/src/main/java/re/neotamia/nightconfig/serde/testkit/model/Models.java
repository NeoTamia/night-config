package re.neotamia.nightconfig.serde.testkit.model;

import java.lang.reflect.Constructor;
import java.util.List;

/**
 * The models of the equivalence suite, and their blank counterparts.
 */
public final class Models {

    private Models() {
    }

    /**
     * @return one filled instance of each model, in a stable order; the values all differ from the
     *         ones of the no-argument constructor
     */
    public static List<Object> all() {
        return List.of(
                Scalars.filled(),
                Mode.BETA,
                Nested.filled(),
                Derived.filled(),
                Point.filled(),
                Collections.filled(),
                Holder.filled());
    }

    /**
     * Creates an instance with the values of the no-argument constructor.
     *
     * @param type the class of the model, which has a no-argument constructor
     * @param <T>  the type of the model
     * @return a blank instance of this type
     * @throws IllegalArgumentException if the class has no no-argument constructor
     */
    public static <T> T blank(Class<T> type) {
        try {
            Constructor<T> constructor = type.getDeclaredConstructor();
            // a model of an engine module may be package-private: its constructor stays usable
            constructor.setAccessible(true);
            return constructor.newInstance();
        } catch (ReflectiveOperationException exception) {
            throw new IllegalArgumentException(type.getName()
                    + " has no usable no-argument constructor", exception);
        }
    }
}
