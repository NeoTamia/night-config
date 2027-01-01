package re.neotamia.nightconfig.serde.gson;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.ConfigFormat;
import re.neotamia.nightconfig.core.NullObject;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.SerdeException;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Converts a {@link JsonElement} tree into configuration values, and back.
 * <p>
 * The written configuration contains no Gson object (rule S1 of {@code ConfigSerializer}): a
 * {@link JsonObject} becomes a {@link Config} created by the received supplier at the root and by
 * {@link Config#createSubConfig()} below, a {@link JsonArray} an {@code ArrayList}, and a
 * {@link JsonPrimitive} a scalar the format accepts. Every scalar, and {@code null}, is checked
 * against {@link ConfigFormat#supportsType(Class)}: a format that does not accept it gives a
 * {@link SerdeException} at the path of the value.
 * <p>
 * In the other direction, a value without a JSON representation (a date of TOML or YAML, for
 * example) gives a {@link SerdeException} that names the path and the class.
 * <p>
 * The numbers are normalized as the default engine does: {@code BigInteger} and {@code BigDecimal}
 * are written as text, and a {@code Number} of another class, which Gson creates when it reads
 * text, goes through {@link BigDecimal}.
 */
final class JsonTreeConverter {

    /**
     * What the conversion changes in place: the replacements of the metadata layer on write, the
     * omitted entries on read. It changes nothing by default.
     */
    interface Decisions {
        /**
         * Returned by {@link #replacementFor(List)} when the source value is written as it is.
         */
        Object NO_DECISION = new Object();

        /** Writes nothing differently. */
        Decisions NONE = new Decisions() {
        };

        /**
         * @param path the path of the member about to be written
         * @return the value to write instead of the one of the source, or {@link #NO_DECISION}
         */
        default Object replacementFor(List<Object> path) {
            return NO_DECISION;
        }

        /**
         * A replacement given as the tree Gson writes for it, which the conversion converts at
         * the path of the member, with the same decisions below it: it takes precedence over
         * {@link #replacementFor(List)}.
         *
         * @param path the path of the member about to be written
         * @return the tree to write instead of the member of the source, or null to decide with
         *         {@link #replacementFor(List)}
         */
        default @Nullable JsonElement replacementTree(List<Object> path) {
            return null;
        }

        /**
         * @param path the path of the entry about to be read
         * @return {@code true} if the entry is left out of the tree
         */
        default boolean omits(List<Object> path) {
            return false;
        }
    }

    /**
     * How an enum value of the configuration is written: Gson writes a constant under the name its
     * adapter gives it, which {@code @SerializedName} changes, and the read of the tree is the read
     * of Gson.
     */
    interface Enums {
        /**
         * @param constant a constant of an enum
         * @return the value Gson writes for it
         */
        @NotNull
        JsonElement written(@NotNull Enum<?> constant);
    }

    private final Decisions decisions;
    private final Enums enums;

    JsonTreeConverter(@NotNull Enums enums) {
        this(Decisions.NONE, enums);
    }

    JsonTreeConverter(@NotNull Decisions decisions, @NotNull Enums enums) {
        this.decisions = decisions;
        this.enums = enums;
    }

    /**
     * Converts a tree into a configuration value, at the root of a conversion.
     *
     * @param element        the tree to convert
     * @param sectionFactory creates the configuration of the root section
     * @param path           the path of the value, filled while descending
     * @return a {@link Config}, a {@code List}, or a scalar the format accepts
     */
    @Nullable
    Object toConfigValue(@NotNull JsonElement element,
                         @NotNull Supplier<? extends Config> sectionFactory,
                         @NotNull List<Object> path) {
        // the root configuration is created once: a section is written into it, and a scalar or a
        // list only borrows its format
        Config root = sectionFactory.get();
        if (element instanceof JsonObject object) {
            writeMembers(object, root, path);
            return root;
        }
        return toValue(element, sectionFactory, root.configFormat(), path);
    }

    /**
     * Writes the members of an object into an existing configuration, in the order of the object.
     *
     * @param object      the object to write
     * @param destination the configuration to write into
     * @param path        the path of the object, filled while writing
     */
    void writeMembers(@NotNull JsonObject object, @NotNull Config destination,
                      @NotNull List<Object> path) {
        for (Map.Entry<String, JsonElement> member : object.entrySet()) {
            path.add(member.getKey());
            try {
                JsonElement tree = decisions.replacementTree(path);
                Object replacement = tree == null ? decisions.replacementFor(path)
                        : Decisions.NO_DECISION;
                Object value;
                if (tree != null) {
                    value = toMember(tree, destination, path);
                } else if (replacement == Decisions.NO_DECISION) {
                    value = toMember(member.getValue(), destination, path);
                } else {
                    value = replacement;
                }
                destination.set(List.of(member.getKey()), value);
            } finally {
                path.remove(path.size() - 1);
            }
        }
    }

    /**
     * Converts a configuration value into a tree.
     *
     * @param value the value of the configuration
     * @param path  the path of the value, filled while descending
     * @return the tree Gson reads
     * @throws SerdeException if the value has no JSON representation
     */
    @NotNull
    JsonElement toTree(@Nullable Object value, @NotNull List<Object> path) {
        return toTree(value, path, 0);
    }

    /**
     * @param value the value of the configuration
     * @param path  the path of the value, filled while descending
     * @param depth how many containers hold the value
     * @return the tree Gson reads
     * @throws SerdeException if the value has no JSON representation, or if the configuration is
     *                        nested deeper than {@link UntypedValues#MAX_DEPTH}, which a recursive
     *                        conversion cannot convert (code review of the PR, comment 5091409325)
     */
    private JsonElement toTree(@Nullable Object value, List<Object> path, int depth) {
        if (depth > UntypedValues.MAX_DEPTH) {
            throw new SerdeException("The configuration is nested more than "
                    + UntypedValues.MAX_DEPTH + " levels deep at " + path
                    + ", which Gson does not convert");
        }
        if (value == null || value == NullObject.NULL_OBJECT) {
            return JsonNull.INSTANCE;
        }
        if (value instanceof UnmodifiableConfig config) {
            JsonObject object = new JsonObject();
            for (UnmodifiableConfig.Entry entry : config.entrySet()) {
                path.add(entry.getKey());
                try {
                    if (!decisions.omits(path)) {
                        object.add(entry.getKey(), toTree(entry.getValue(), path, depth + 1));
                    }
                } finally {
                    path.remove(path.size() - 1);
                }
            }
            return object;
        }
        if (value instanceof Collection<?> collection) {
            JsonArray array = new JsonArray(collection.size());
            int index = 0;
            for (Object element : collection) {
                path.add(index);
                try {
                    array.add(toTree(element, path, depth + 1));
                } finally {
                    path.remove(path.size() - 1);
                }
                index++;
            }
            return array;
        }
        if (value instanceof String text) {
            return new JsonPrimitive(text);
        }
        if (value instanceof Boolean flag) {
            return new JsonPrimitive(flag);
        }
        if (value instanceof Number number) {
            return new JsonPrimitive(number);
        }
        if (value instanceof Character character) {
            return new JsonPrimitive(String.valueOf(character));
        }
        if (value instanceof Enum<?> constant) {
            return enums.written(constant);
        }
        throw new SerdeException("No JSON representation for the value at " + render(path) + ": "
                + value.getClass().getName(), null, path);
    }

    @Nullable
    private Object toValue(JsonElement element, Supplier<? extends Config> sectionFactory,
                           ConfigFormat<?> format, List<Object> path) {
        if (element instanceof JsonObject object) {
            Config section = sectionFactory.get();
            writeMembers(object, section, path);
            return section;
        }
        if (element instanceof JsonArray array) {
            List<Object> list = new ArrayList<>(array.size());
            for (int i = 0; i < array.size(); i++) {
                path.add(i);
                try {
                    list.add(toValue(array.get(i), sectionFactory, format, path));
                } finally {
                    path.remove(path.size() - 1);
                }
            }
            return list;
        }
        return toScalar(element, format, path);
    }

    @Nullable
    private Object toMember(JsonElement element, Config destination, List<Object> path) {
        if (element instanceof JsonObject object) {
            Config section = destination.createSubConfig();
            writeMembers(object, section, path);
            return section;
        }
        if (element instanceof JsonArray array) {
            List<Object> list = new ArrayList<>(array.size());
            for (int i = 0; i < array.size(); i++) {
                path.add(i);
                try {
                    list.add(toMember(array.get(i), destination, path));
                } finally {
                    path.remove(path.size() - 1);
                }
            }
            return list;
        }
        return toScalar(element, destination.configFormat(), path);
    }

    @Nullable
    private Object toScalar(JsonElement element, ConfigFormat<?> format, List<Object> path) {
        if (element instanceof JsonNull) {
            checkSupported(format, null, path);
            return null;
        }
        JsonPrimitive primitive = (JsonPrimitive) element;
        if (primitive.isBoolean()) {
            checkSupported(format, Boolean.class, path);
            return primitive.getAsBoolean();
        }
        if (primitive.isString()) {
            checkSupported(format, String.class, path);
            return primitive.getAsString();
        }
        Number number;
        try {
            number = ExactNumberStrategy.exact(primitive.getAsNumber());
        } catch (NumberFormatException notADecimal) {
            // a Number of the developer whose text is not a decimal, `1/2` for example: the
            // configuration is written with the numbers of the format, and the failure names where
            throw new SerdeException("The number " + primitive.getAsNumber() + " of "
                    + primitive.getAsNumber().getClass().getName()
                    + " has no decimal form, at " + render(path)
                    + ", so the configuration cannot write it", notADecimal, path);
        }
        if (number instanceof BigInteger || number instanceof BigDecimal) {
            // the default engine writes them as text, and no format accepts them as numbers
            checkSupported(format, String.class, path);
            return number.toString();
        }
        checkSupported(format, number.getClass(), path);
        return number;
    }

    private static void checkSupported(ConfigFormat<?> format, @Nullable Class<?> type,
                                       List<Object> path) {
        if (!format.supportsType(type)) {
            String refused = type == null ? "null" : "the type " + type.getName();
            throw new SerdeException("The format " + format.getClass().getSimpleName()
                    + " does not accept " + refused
                    + ", at " + render(path), null, path);
        }
    }

    /**
     * Renders a path as configuration keys and list indexes, for the messages.
     *
     * @param path the path, from the root
     * @return a text such as {@code section.list[0].key}
     */
    static String render(@NotNull List<Object> path) {
        if (path.isEmpty()) {
            return "the root";
        }
        StringBuilder builder = new StringBuilder();
        for (Object element : path) {
            if (element instanceof Integer index) {
                builder.append('[').append(index).append(']');
            } else {
                if (builder.length() > 0) {
                    builder.append('.');
                }
                builder.append(element);
            }
        }
        return builder.toString();
    }
}
