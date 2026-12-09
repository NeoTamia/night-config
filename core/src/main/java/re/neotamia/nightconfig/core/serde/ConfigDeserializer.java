package re.neotamia.nightconfig.core.serde;

import org.jetbrains.annotations.NotNull;
import re.neotamia.nightconfig.core.UnmodifiableConfig;

import java.lang.reflect.Type;
import java.util.function.Supplier;

/**
 * Contract for converting configuration values into Java objects.
 * <p>
 * {@link ObjectDeserializer} is the default implementation. An external engine (Gson, Jackson, ...)
 * implements this interface and is plugged into a {@link SerdeContext}; the rest of the API, in
 * particular {@link UnmodifiableConfig#getTyped}, then goes through it.
 * <p>
 * The contract is deliberately small: an implementation provides {@link #deserialize} and
 * {@link #deserializeFields(UnmodifiableConfig, Object)}, and may override
 * {@link #deserializeFields(UnmodifiableConfig, Supplier)} and {@link #deserializeToRecord}. It
 * never has to know about value converters, type adapters or naming strategies, which belong to the
 * default engine.
 *
 * <h2>Rules</h2>
 * <ul>
 * <li>D1. A conversion error is thrown as a {@link SerdeException}; a failed assertion is thrown as
 * a {@link SerdeAssertException}. An engine that does not support records throws a
 * {@link SerdeException} with an explicit message: no {@code null}, no partially built object.</li>
 * <li>D2. {@link #deserialize} never receives {@code null}: {@link SerdeContext} returns
 * {@code null} itself for an absent value.</li>
 * <li>D3. The returned value is assignable to {@code targetType} (the raw type, for a parameterized
 * type).</li>
 * </ul>
 */
public interface ConfigDeserializer {

    /**
     * Converts a configuration value into a new object of the given type.
     *
     * @param configValue a value as returned by {@link UnmodifiableConfig#get}: an
     *                    {@link UnmodifiableConfig} (section), a {@link java.util.List}, or a plain
     *                    value; never null
     * @param targetType  the full target type, generic parameters included
     *                    (for example {@code List<ResourceLocation>})
     * @param <T>         the target type
     * @return the new object, assignable to {@code targetType}
     * @throws SerdeException if the value cannot be converted to {@code targetType}
     */
    <T> T deserialize(@NotNull Object configValue, @NotNull Type targetType);

    /**
     * Writes the entries of {@code source} into the fields of an existing object.
     *
     * @param source      configuration to read
     * @param destination object to write into
     * @throws SerdeException if an entry cannot be converted
     */
    void deserializeFields(@NotNull UnmodifiableConfig source, @NotNull Object destination);

    /**
     * Creates an object with {@code destinationSupplier} and writes the entries of {@code source}
     * into it.
     * <p>
     * The default implementation calls
     * {@link #deserializeFields(UnmodifiableConfig, Object)} on the created object. An engine that
     * can build the object itself may override it.
     *
     * @param source              configuration to read
     * @param destinationSupplier creates the destination object
     * @param <R>                 type of the destination object
     * @return the created object, with the entries of {@code source} written into it
     * @throws SerdeException if an entry cannot be converted
     */
    default <R> R deserializeFields(@NotNull UnmodifiableConfig source, @NotNull Supplier<? extends R> destinationSupplier) {
        R destination = destinationSupplier.get();
        deserializeFields(source, destination);
        return destination;
    }

    /**
     * Converts a section into a new record.
     * <p>
     * The default implementation refuses a class that is not a record, and otherwise delegates to
     * {@link #deserialize(Object, Type)}. An engine that builds records directly, without reflection
     * on the canonical constructor, may override it.
     *
     * @param source      configuration to read
     * @param recordClass class of the record
     * @param <R>         type of the record
     * @return a new record
     * @throws IllegalArgumentException if {@code recordClass} is not the class of a record
     * @throws SerdeException           if the record cannot be built; the message names the record
     *                                  and the component involved
     */
    default <R extends Record> R deserializeToRecord(@NotNull UnmodifiableConfig source, @NotNull Class<R> recordClass) {
        if (!recordClass.isRecord()) {
            throw new IllegalArgumentException("Argument recordClass = " + recordClass
                    + " is not the class of a record! Please don't silence errors about incompatible types :)");
        }
        return deserialize(source, recordClass);
    }
}
