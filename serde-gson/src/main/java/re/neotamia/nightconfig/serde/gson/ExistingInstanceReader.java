package re.neotamia.nightconfig.serde.gson;

import com.google.gson.Gson;
import com.google.gson.InstanceCreator;
import com.google.gson.JsonElement;
import com.google.gson.reflect.TypeToken;
import org.jetbrains.annotations.NotNull;
import re.neotamia.nightconfig.core.serde.SerdeException;

import java.lang.reflect.Constructor;
import java.lang.reflect.Type;

/**
 * Writes configuration values into an object that already exists (contract engine-modules G4,
 * FR-018, research R8).
 * <p>
 * Gson has no merge: its reflective adapter fills the object it creates, so the object has to be
 * the one of the caller. The reader therefore builds a Gson instance for a single call, with an
 * {@link InstanceCreator} that returns the destination the first time the reflective adapter asks
 * for an instance, and a new instance afterwards (a nested object of the same class). The cost is
 * accepted: it is the cost of loading a file, which happens once on load and once on reload.
 * <p>
 * A type the supplied Gson writes as a single value (an adapter, a module) cannot be filled: the
 * adapter builds its own object, so the destination is left untouched and the reader raises a
 * {@link SerdeException}.
 */
final class ExistingInstanceReader {

    private final Gson gson;

    ExistingInstanceReader(@NotNull Gson gson) {
        this.gson = gson;
    }

    /**
     * Fills the fields of the destination whose key is present in the tree.
     *
     * @param tree        the tree of the configuration to read
     * @param destination the object to fill
     * @throws SerdeException if the destination cannot be filled, or if a value cannot be converted
     */
    void readInto(@NotNull JsonElement tree, @NotNull Object destination) {
        Class<?> type = destination.getClass();
        Gson oneShot = gson.newBuilder()
                .registerTypeAdapter(type, new DestinationCreator(destination))
                .create();
        Object result = oneShot.fromJson(tree, type);
        if (result != destination) {
            throw new SerdeException("Cannot read into an existing " + type.getName()
                    + ": this type is written as a single value by Gson, so its fields cannot be"
                    + " filled. Register an InstanceCreator, or read a new instance instead");
        }
    }

    /** Returns the destination once, then new instances of the same class. */
    private static final class DestinationCreator implements InstanceCreator<Object> {

        private final Object destination;
        private boolean given;

        private DestinationCreator(@NotNull Object destination) {
            this.destination = destination;
        }

        @Override
        public Object createInstance(@NotNull Type type) {
            if (!given) {
                given = true;
                return destination;
            }
            return newInstance(type);
        }

        private Object newInstance(Type type) {
            Class<?> raw = type instanceof Class<?> clazz
                    ? clazz
                    : TypeToken.get(type).getRawType();
            try {
                Constructor<?> constructor = raw.getDeclaredConstructor();
                constructor.setAccessible(true);
                return constructor.newInstance();
            } catch (ReflectiveOperationException exception) {
                throw new SerdeException("Cannot create another instance of " + raw.getName()
                        + ": it has no usable no-argument constructor", exception);
            }
        }
    }
}
