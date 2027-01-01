package re.neotamia.nightconfig.serde.jackson;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.ConfigFormat;
import re.neotamia.nightconfig.core.NullObject;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.SerdeException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.NumericNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.node.POJONode;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Converts a {@link JsonNode} tree into configuration values, and back (research R15, contract
 * engine-modules J2).
 * <p>
 * The written configuration contains no Jackson object (rule S1 of {@code ConfigSerializer}): an
 * {@link ObjectNode} becomes a {@link Config} created by the received supplier at the root and by
 * {@link Config#createSubConfig()} below, an {@link ArrayNode} an {@code ArrayList}, a string, a
 * boolean or a number their Java value, and a {@link POJONode} the value it holds (a {@code Byte}
 * of {@link ExactNumbers}, for example). Every scalar, and {@code null}, is checked against
 * {@link ConfigFormat#supportsType(Class)}: a format that does not accept it gives a
 * {@link SerdeException} at the path of the value. {@code BigInteger} and {@code BigDecimal} are
 * written as text, like the default engine does.
 * <p>
 * In the other direction, a value JSON does not represent (a date of TOML or YAML, for example)
 * becomes a {@link POJONode}: a deserializer of Jackson receives it as is, and an untyped target
 * keeps it.
 */
final class JsonNodeConverter {

    /** The deepest configuration converted, like the Gson engine. */
    static final int MAX_DEPTH = 512;

    /**
     * What the conversion changes in place: the replacements of the metadata layer on write, the
     * omitted entries on read. It changes nothing by default.
     */
    interface Decisions {

        /** Writes nothing differently. */
        Decisions NONE = new Decisions() {
        };

        /**
         * @param path the path of the member about to be written
         * @return the tree to write instead of the member of the source, or null
         */
        default @Nullable JsonNode replacementTree(List<Object> path) {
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

    /** How an enum value of the configuration is written: as Jackson writes the constant. */
    interface Enums {
        /**
         * @param constant a constant of an enum
         * @return the node Jackson writes for it
         */
        @NotNull
        JsonNode written(@NotNull Enum<?> constant);
    }

    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    private final Decisions decisions;
    private final Enums enums;

    JsonNodeConverter(@NotNull Decisions decisions, @NotNull Enums enums) {
        this.decisions = decisions;
        this.enums = enums;
    }

    /**
     * Converts a tree into a configuration value, at the root of a conversion.
     *
     * @param node           the tree to convert
     * @param sectionFactory creates the configuration of the root section
     * @param path           the path of the value, filled while descending
     * @return a {@link Config}, a {@code List}, or a scalar the format accepts
     */
    @Nullable
    Object toConfigValue(@NotNull JsonNode node, @NotNull Supplier<? extends Config> sectionFactory,
                         @NotNull List<Object> path) {
        Config root = sectionFactory.get();
        if (node instanceof ObjectNode object) {
            writeMembers(object, root, path);
            return root;
        }
        return toValue(node, sectionFactory, root.configFormat(), path);
    }

    /**
     * Writes the members of an object into an existing configuration, in the order of the object.
     *
     * @param object      the object to write
     * @param destination the configuration to write into
     * @param path        the path of the object, filled while writing
     */
    void writeMembers(@NotNull ObjectNode object, @NotNull Config destination,
                      @NotNull List<Object> path) {
        for (Map.Entry<String, JsonNode> member : object.properties()) {
            path.add(member.getKey());
            try {
                JsonNode replacement = decisions.replacementTree(path);
                Object value = toMember(replacement == null ? member.getValue() : replacement,
                        destination, path);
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
     * @return the tree Jackson reads
     * @throws SerdeException if the configuration is nested deeper than {@link #MAX_DEPTH}
     */
    @NotNull
    JsonNode toTree(@Nullable Object value, @NotNull List<Object> path) {
        return toTree(value, path, 0);
    }

    private JsonNode toTree(@Nullable Object value, List<Object> path, int depth) {
        if (depth > MAX_DEPTH) {
            throw new SerdeException("The configuration is nested more than " + MAX_DEPTH
                    + " levels deep at " + render(path) + ", which the engine does not convert",
                    null, path);
        }
        if (value == null || value == NullObject.NULL_OBJECT) {
            return NODES.nullNode();
        }
        if (value instanceof UnmodifiableConfig config) {
            ObjectNode object = NODES.objectNode();
            for (UnmodifiableConfig.Entry entry : config.entrySet()) {
                path.add(entry.getKey());
                try {
                    if (!decisions.omits(path)) {
                        object.set(entry.getKey(), toTree(entry.getRawValue(), path, depth + 1));
                    }
                } finally {
                    path.remove(path.size() - 1);
                }
            }
            return object;
        }
        if (value instanceof Collection<?> collection) {
            ArrayNode array = NODES.arrayNode(collection.size());
            int index = 0;
            for (Object element : collection) {
                path.add(index++);
                try {
                    array.add(toTree(element, path, depth + 1));
                } finally {
                    path.remove(path.size() - 1);
                }
            }
            return array;
        }
        if (value instanceof String text) {
            return NODES.stringNode(text);
        }
        if (value instanceof Boolean flag) {
            return NODES.booleanNode(flag);
        }
        if (value instanceof Number number) {
            return numberNode(number);
        }
        if (value instanceof Character character) {
            return NODES.stringNode(String.valueOf(character));
        }
        if (value instanceof Enum<?> constant) {
            return enums.written(constant);
        }
        // a value JSON does not represent, a date of TOML or YAML for example: a deserializer of
        // Jackson receives it as is (R15)
        return NODES.pojoNode(value);
    }

    private static JsonNode numberNode(Number number) {
        if (number instanceof Integer i) {
            return NODES.numberNode(i);
        }
        if (number instanceof Long l) {
            return NODES.numberNode(l);
        }
        if (number instanceof Short s) {
            return NODES.numberNode(s);
        }
        if (number instanceof Byte b) {
            // Jackson reads an int node into a byte field (R15)
            return NODES.numberNode((int) b);
        }
        if (number instanceof Double d) {
            return NODES.numberNode(d);
        }
        if (number instanceof Float f) {
            return NODES.numberNode(f);
        }
        if (number instanceof BigInteger big) {
            return NODES.numberNode(big);
        }
        if (number instanceof BigDecimal decimal) {
            return NODES.numberNode(decimal);
        }
        return NODES.numberNode(new BigDecimal(number.toString()));
    }

    /**
     * Converts a tree read into an untyped target ({@code Object}, the values of a
     * {@code Map<String, Object>}): a section becomes an in-memory configuration, a list a
     * {@code List}, and a scalar its Java value (E14, rule S1).
     *
     * @param node the tree Jackson read
     * @return the value of the configuration
     */
    @Nullable
    Object toUntyped(@NotNull JsonNode node) {
        // a value read is not a value written: the format of a file does not apply, and the
        // number is the one of the configuration (G3, J2)
        if (node instanceof ObjectNode object) {
            Config section = Config.inMemory();
            for (Map.Entry<String, JsonNode> member : object.properties()) {
                section.set(List.of(member.getKey()), toUntyped(member.getValue()));
            }
            return section;
        }
        if (node instanceof ArrayNode array) {
            List<Object> list = new ArrayList<>(array.size());
            for (JsonNode element : array) {
                list.add(toUntyped(element));
            }
            return list;
        }
        if (node.isNull() || node.isMissingNode()) {
            return null;
        }
        if (node.isBoolean()) {
            return node.booleanValue();
        }
        if (node.isString()) {
            return node.stringValue();
        }
        if (node instanceof NumericNode) {
            return node.numberValue();
        }
        if (node instanceof POJONode pojo) {
            return pojo.getPojo();
        }
        return node.toString();
    }

    @Nullable
    private Object toValue(JsonNode node, Supplier<? extends Config> sectionFactory,
                           ConfigFormat<?> format, List<Object> path) {
        if (node instanceof ObjectNode object) {
            Config section = sectionFactory.get();
            writeMembers(object, section, path);
            return section;
        }
        if (node instanceof ArrayNode array) {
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
        return toScalar(node, format, path);
    }

    @Nullable
    private Object toMember(JsonNode node, Config destination, List<Object> path) {
        if (node instanceof ObjectNode object) {
            Config section = destination.createSubConfig();
            writeMembers(object, section, path);
            return section;
        }
        if (node instanceof ArrayNode array) {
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
        return toScalar(node, destination.configFormat(), path);
    }

    @Nullable
    private static Object toScalar(JsonNode node, ConfigFormat<?> format, List<Object> path) {
        if (node.isNull() || node.isMissingNode()) {
            checkSupported(format, null, path);
            return null;
        }
        if (node.isBoolean()) {
            checkSupported(format, Boolean.class, path);
            return node.booleanValue();
        }
        if (node.isString()) {
            checkSupported(format, String.class, path);
            return node.stringValue();
        }
        if (node instanceof NumericNode) {
            Number number = node.numberValue();
            if (number instanceof BigInteger || number instanceof BigDecimal) {
                // the default engine writes them as text, and no format accepts them as numbers
                checkSupported(format, String.class, path);
                return number.toString();
            }
            checkSupported(format, number.getClass(), path);
            return number;
        }
        if (node instanceof POJONode pojo) {
            Object value = pojo.getPojo();
            checkSupported(format, value == null ? null : value.getClass(), path);
            return value;
        }
        throw new SerdeException("No configuration value for the node " + node.getNodeType()
                + " at " + render(path), null, path);
    }

    private static void checkSupported(ConfigFormat<?> format, @Nullable Class<?> type,
                                       List<Object> path) {
        if (!format.supportsType(type)) {
            String refused = type == null ? "null" : "the type " + type.getName();
            throw new SerdeException("The format " + format.getClass().getSimpleName()
                    + " does not accept " + refused + ", at " + render(path), null, path);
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
