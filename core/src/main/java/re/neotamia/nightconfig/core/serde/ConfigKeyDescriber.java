package re.neotamia.nightconfig.core.serde;

import org.jetbrains.annotations.NotNull;

import java.lang.reflect.Type;
import java.util.Objects;
import java.util.Optional;

/**
 * Describes, for a Java type, the keys an engine writes and reads.
 * <p>
 * The description is the source of a schema, of the check of the unknown keys and of the
 * migrations of an integrator: it gives the keys of a section in write order, the names an enum is
 * written under, and the types the engine writes as a single value. It never guesses: a type the
 * engine cannot describe key by key is reported as an opaque {@link TypeKeys.Value}, and an engine
 * that gives no description at all is reported by an empty {@link Optional} (rule K6 of the fork
 * contract).
 * <p>
 * The engines of the fork implement the interface: the Gson and Jackson modules describe their own
 * conversion, and the default engine is described by {@link #of(Object)}, which accepts an
 * {@link ObjectSerializer} or an {@link ObjectDeserializer}. An engine of another library, which
 * implements only {@link ConfigSerializer} and {@link ConfigDeserializer}, gives no description.
 *
 * @see TypeKeys
 * @see KeyEntry
 */
public interface ConfigKeyDescriber {

    /**
     * Describes how the engine writes and reads values of a type.
     *
     * @param type the type to describe, generic parameters included
     * @return how the engine writes values of this type, never null and never partial
     * @throws SerdeException if the engine cannot describe the type key by key, with the reason and
     *                        the member in the message (rule K5)
     */
    @NotNull
    TypeKeys describe(@NotNull Type type);

    /**
     * The describer of an engine object.
     * <p>
     * An engine that implements this interface describes itself. An {@link ObjectSerializer} or an
     * {@link ObjectDeserializer} is an instance of the default engine: it is described by the rules
     * of the default engine, read from its current state (rule K7). Any other engine, which
     * implements only the conversion contracts, gives no description.
     * <p>
     * The description of a deserializer alone reads the shape of a type from its class, because a
     * deserializer is looked up with a value rather than with a class: a type handled by a
     * serializer, an adapter or a deserializer the developer registered is then described by its
     * class, and {@link TypeKeys.Value.Reason#ADAPTER} is never answered. An adapter registered
     * with {@code registerTypeAdapter} would be findable in principle (the engine keeps the
     * registered adapters without a class to look them up, and a dummy class would serve as the
     * key), but it is not looked up; and a deserializer registered with
     * {@code registerDeserializerForClass} could not be found that way at all. The whole branch
     * therefore stays on the class, and an integrator that needs the exact shape of the read side
     * takes the describer of the serializer of its {@link SerdeContext}.
     *
     * @param engine the engine object, a {@link ConfigSerializer} or a {@link ConfigDeserializer}
     * @return the describer of the engine, or an empty optional if the engine has none
     * @throws NullPointerException if {@code engine} is null
     */
    static @NotNull Optional<ConfigKeyDescriber> of(@NotNull Object engine) {
        Objects.requireNonNull(engine, "engine");
        if (engine instanceof ConfigKeyDescriber describer) {
            return Optional.of(describer);
        }
        if (engine instanceof ObjectSerializer serializer) {
            return Optional.of(new DefaultKeyDescriber(serializer, null));
        }
        if (engine instanceof ObjectDeserializer deserializer) {
            return Optional.of(new DefaultKeyDescriber(null, deserializer));
        }
        return Optional.empty();
    }
}
