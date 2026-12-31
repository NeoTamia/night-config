package re.neotamia.nightconfig.serde.gson;

import org.jetbrains.annotations.NotNull;
import re.neotamia.nightconfig.core.serde.SerdeException;

import java.util.List;

/**
 * Refuses a local, anonymous or synthetic class instead of losing its fields (rule D1).
 * <p>
 * Gson writes such a class as nothing at all, without an error: its {@code Excluder} answers before
 * any factory of this module is asked, so the module cannot intercept it. The engine therefore
 * refuses the class it is given, which is the one of the root value.
 * <p>
 * A nested value stays out of reach: a field of type {@code Object} that holds an anonymous class,
 * inside a named class, is written as a {@code null} entry. The limit is documented, with a pinned
 * test, in the known gaps of the engine (gap E17 of the specification, section "Using another
 * serialization engine" of the README).
 * <p>
 * An enum is never refused: the constants of an enum that have a body are anonymous subclasses of
 * it, and Gson writes them under their name like any other constant.
 */
final class UnnamedClasses {

    private UnnamedClasses() {
    }

    /**
     * @param type a class, possibly the body of an enum constant, which is an anonymous subclass
     * @return the enum type that declares the constants, or the class itself
     */
    static @NotNull Class<?> enumDeclaration(@NotNull Class<?> type) {
        return Enum.class.isAssignableFrom(type) && !type.isEnum() ? type.getSuperclass() : type;
    }

    /**
     * @param type the class of a value the engine is about to write
     * @return true if Gson would write the value as nothing, and the engine refuses it
     */
    static boolean refuses(@NotNull Class<?> type) {
        return !Enum.class.isAssignableFrom(type)
                && (type.isAnonymousClass() || type.isLocalClass() || type.isSynthetic());
    }

    /**
     * @param type the refused class
     * @param path the path of the value, empty at the root
     * @return the error that names the class and what to do instead
     */
    static @NotNull SerdeException refusal(@NotNull Class<?> type, @NotNull List<Object> path) {
        return new SerdeException("Gson cannot convert a local, anonymous or synthetic class: "
                + type.getName() + ". Convert an instance of a named class instead", null, path);
    }
}
