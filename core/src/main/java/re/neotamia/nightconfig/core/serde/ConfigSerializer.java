package re.neotamia.nightconfig.core.serde;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.Config;

import java.util.List;
import java.util.function.Supplier;

/**
 * Contract for converting Java objects into configuration values.
 * <p>
 * {@link ObjectSerializer} is the default implementation. An external engine (Gson, Jackson, ...)
 * implements this interface and is plugged into a {@link SerdeContext}; the rest of the API, in
 * particular {@link Config#setTyped}, then goes through it.
 * <p>
 * The contract is deliberately small: an implementation provides {@link #serialize} and
 * {@link #serializeFields(Object, Config)}, and may override
 * {@link #serializeFields(Object, Supplier)}. It never has to know about value converters, type
 * adapters or naming strategies, which belong to the default engine.
 *
 * <h2>Rules</h2>
 * <ul>
 * <li>S1. {@link #serialize} never returns an object of the engine: a section becomes a
 * {@link Config} created by the supplier (or a sub-configuration of such a config), a list becomes
 * a {@link List}, and a scalar becomes a type accepted by
 * {@code configSupplier.get().configFormat().supportsType(...)}.</li>
 * <li>S2. A conversion error is thrown as a {@link SerdeException}, never as the native exception
 * of the engine. The native exception may be given as the cause.</li>
 * <li>S3. A {@code null} field is written as {@code null}, which the configuration turns into its
 * own representation of nullity. The engine does not return a null marker of its own.</li>
 * </ul>
 */
public interface ConfigSerializer {

    /**
     * Converts a single value into a value that can be stored in a configuration.
     *
     * @param value          value to convert, may be null
     * @param configSupplier creates the configurations used for nested sections; the format of the
     *                       configurations it returns defines which value types are allowed
     * @return a {@link Config} (for sections), a {@link List}, or a plain value supported by the
     *         configuration format; null if {@code value} is null
     * @throws SerdeException if the value cannot be converted
     */
    @Nullable Object serialize(@Nullable Object value, @NotNull Supplier<? extends Config> configSupplier);

    /**
     * Writes the fields of {@code source} into {@code destination}, as configuration entries.
     *
     * @param source      object to write
     * @param destination configuration to write into
     * @throws SerdeException if a field cannot be converted
     */
    void serializeFields(@NotNull Object source, @NotNull Config destination);

    /**
     * Creates a configuration with {@code configSupplier} and writes the fields of {@code source}
     * into it.
     * <p>
     * The default implementation calls {@link #serializeFields(Object, Config)} on the created
     * configuration. An engine that can build the configuration itself may override it.
     *
     * @param source         object to write
     * @param configSupplier creates the destination configuration
     * @param <C>            type of the destination configuration
     * @return the created configuration, with the fields of {@code source} written into it
     * @throws SerdeException if a field cannot be converted
     */
    default <C extends Config> @NotNull C serializeFields(@NotNull Object source, @NotNull Supplier<C> configSupplier) {
        C destination = configSupplier.get();
        serializeFields(source, destination);
        return destination;
    }
}
