package re.neotamia.nightconfig.serde.gson;

import com.google.gson.Gson;
import com.google.gson.InstanceCreator;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.jetbrains.annotations.NotNull;
import re.neotamia.nightconfig.core.serde.SerdeException;

import java.lang.reflect.Type;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Writes configuration values into an object that already exists (contract engine-modules G4,
 * FR-018, research R8).
 * <p>
 * Gson has no merge: its reflective adapter fills the object it creates, so the object has to be
 * the one of the caller. The reader therefore builds, once per class read, a Gson instance with an
 * {@link InstanceCreator} that returns the destination of the read that runs on the current thread
 * the first time the reflective adapter asks for an instance, and a new instance afterwards (a
 * nested object of the same class). The later instances come from the Gson of the caller, so that
 * an {@link InstanceCreator} of the developer applies to them too. The instance is kept: building
 * one costs more than the read of a small object, and a read of a file fills many objects of the
 * same classes.
 * <p>
 * A type the supplied Gson writes as a single value (an adapter, a module) cannot be filled: the
 * adapter builds its own object, so the destination is left untouched and the reader raises a
 * {@link SerdeException}.
 */
final class ExistingInstanceReader {

    private final Gson gson;

    /** One instance of Gson per class read, built once: a read fills many objects of a class. */
    private final ConcurrentHashMap<Class<?>, Gson> readers = new ConcurrentHashMap<>();

    /** The destination of the read that runs on this thread, consumed by its creator. */
    private final ThreadLocal<Object> pending = new ThreadLocal<>();

    ExistingInstanceReader(@NotNull Gson gson) {
        this.gson = gson;
    }

    /**
     * @return how many instances of Gson this reader has built: one per class once the reader
     *         caches them
     */
    int builds() {
        return readers.size();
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
        Gson reader = readers.computeIfAbsent(type, this::readerFor);
        // an adapter of the read may start a read of its own on this thread: the slot of the
        // enclosing read is put back, so that its own creator still finds its destination
        Object enclosing = pending.get();
        pending.set(destination);
        Object result;
        try {
            result = reader.fromJson(tree, type);
        } finally {
            if (enclosing == null) {
                pending.remove();
            } else {
                pending.set(enclosing);
            }
        }
        if (result != destination) {
            throw new SerdeException("Cannot read into an existing " + type.getName()
                    + (type.isRecord()
                        ? ": a record is built from its components by Gson, so its fields cannot be"
                            + " filled. Read a new instance instead"
                        : ": this type is written as a single value by Gson, so its fields cannot"
                            + " be filled. Register an InstanceCreator, or read a new instance"
                            + " instead"));
        }
    }

    /**
     * @param type a class the reader fills
     * @return an instance of Gson that fills the destination of the read that runs on this thread
     */
    private Gson readerFor(Class<?> type) {
        return gson.newBuilder()
                .registerTypeAdapter(type, new DestinationCreator(gson, pending))
                .create();
    }

    /** Returns the destination once, then new instances of the same class. */
    private static final class DestinationCreator implements InstanceCreator<Object> {

        private final Gson gson;
        private final ThreadLocal<Object> pending;

        private DestinationCreator(@NotNull Gson gson, @NotNull ThreadLocal<Object> pending) {
            this.gson = gson;
            this.pending = pending;
        }

        @Override
        public Object createInstance(@NotNull Type type) {
            Object destination = pending.get();
            if (destination != null) {
                // the first ask of a read is the object of the caller; the next ones are nested
                pending.remove();
                return destination;
            }
            return newInstance(type);
        }

        /**
         * Builds a later instance through the Gson of the caller, so that the
         * {@link InstanceCreator} of the developer, which this reader does not see, applies.
         * <p>
         * A new {@link InstanceCreator} of the reader for the same type would loop: Gson asks it
         * for an instance of the nested object, and the reader would ask Gson for another one.
         *
         * @param type the type of the nested object
         * @return a new instance of that type
         */
        private Object newInstance(Type type) {
            return gson.fromJson(new JsonObject(), type);
        }
    }
}
