package re.neotamia.nightconfig.core.serde;

import org.jetbrains.annotations.NotNull;

import java.lang.reflect.Type;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * How a conversion engine writes values of a type, as answered by a {@link ConfigKeyDescriber}.
 * <p>
 * Three shapes are possible: a {@link Section}, described key by key, an {@link EnumConstants}, an
 * enum written under the name of each of its constants, and a {@link Value}, written as a single
 * configuration value. A value of a type the engine cannot describe key by key is an opaque
 * {@code Value} whose {@link Value.Reason reason} says why; the description of a whole type is
 * never {@code null} and never partial.
 *
 * @see ConfigKeyDescriber
 * @see KeyEntry
 */
public sealed interface TypeKeys permits TypeKeys.Section, TypeKeys.EnumConstants, TypeKeys.Value {

    /**
     * The type this description is about.
     *
     * @return the described type, generic parameters included
     */
    @NotNull
    Type type();

    /**
     * A type written as a section: one entry per field, property or record component, in the order
     * the engine writes them.
     *
     * @param type    the described type
     * @param entries the keys of the section, in write order; may be empty
     */
    record Section(@NotNull Type type, @NotNull List<KeyEntry> entries) implements TypeKeys {

        /**
         * Copies the entries, so that the description cannot change after it is given.
         *
         * @throws NullPointerException if an argument or an entry is null
         */
        public Section {
            Objects.requireNonNull(type, "type");
            entries = List.copyOf(Objects.requireNonNull(entries, "entries"));
        }
    }

    /**
     * An enum written as a string: the name the engine writes for each of its constants.
     *
     * @param type         the described enum type
     * @param writtenNames the written name of each constant, in ordinal order
     */
    record EnumConstants(@NotNull Type type, @NotNull Map<Enum<?>, String> writtenNames)
            implements TypeKeys {

        /**
         * Copies the names, in their order, so that the description cannot change after it is
         * given.
         *
         * @throws NullPointerException if an argument, a constant or a name is null
         */
        public EnumConstants {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(writtenNames, "writtenNames");
            LinkedHashMap<Enum<?>, String> copy = new LinkedHashMap<>(writtenNames.size());
            for (Map.Entry<Enum<?>, String> entry : writtenNames.entrySet()) {
                copy.put(Objects.requireNonNull(entry.getKey(), "constant"),
                        Objects.requireNonNull(entry.getValue(), "written name"));
            }
            writtenNames = Collections.unmodifiableMap(copy);
        }
    }

    /**
     * A type the engine writes as a single configuration value, not described key by key.
     *
     * @param type   the described type
     * @param reason why it is written as a single value
     */
    record Value(@NotNull Type type, @NotNull Reason reason) implements TypeKeys {

        /**
         * Copies nothing, checks the arguments.
         *
         * @throws NullPointerException if an argument is null
         */
        public Value {
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(reason, "reason");
        }

        /**
         * Why a type is written as a single value.
         */
        public enum Reason {
            /**
             * A string, a boolean, a number, a character, or any type the format stores as is.
             */
            SCALAR,
            /**
             * A collection or an array: describe the element type to go further.
             */
            COLLECTION,
            /**
             * A dictionary with textual keys: describe the value type to go further.
             */
            MAP,
            /**
             * A type taken by an adapter, a serializer or a module registered on the engine.
             */
            ADAPTER
        }
    }
}
