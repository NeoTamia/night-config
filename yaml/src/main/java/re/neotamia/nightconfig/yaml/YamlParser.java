package re.neotamia.nightconfig.yaml;

import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.ConfigFormat;
import re.neotamia.nightconfig.core.concurrent.ConcurrentConfig;
import re.neotamia.nightconfig.core.io.ConfigParser;
import re.neotamia.nightconfig.core.io.ParsingException;
import re.neotamia.nightconfig.core.io.ParsingMode;
import org.snakeyaml.engine.v2.api.LoadSettings;
import org.snakeyaml.engine.v2.api.lowlevel.Compose;
import org.snakeyaml.engine.v2.comments.CommentLine;
import org.snakeyaml.engine.v2.comments.CommentType;
import org.snakeyaml.engine.v2.constructor.StandardConstructor;
import org.snakeyaml.engine.v2.nodes.*;

import java.io.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * A YAML parser that uses the SnakeYaml Engine V2 library.
 *
 * @author TheElectronWill
 */
public final class YamlParser implements ConfigParser<CommentedConfig> {
    private final LoadSettings loadSettings;
    private final ConfigFormat<CommentedConfig> configFormat;
    private final UnknownTagPolicy unknownTagPolicy;

    public YamlParser() {
        this(YamlFormat.defaultInstance());
    }

    public YamlParser(YamlFormat configFormat) {
        this.loadSettings = configFormat.getLoadSettings();
        this.configFormat = configFormat;
        this.unknownTagPolicy = configFormat.getUnknownTagPolicy();
    }

    public YamlParser(LoadSettings loadSettings) {
        this.loadSettings = loadSettings;
        this.configFormat = YamlFormat.configuredInstance(loadSettings);
        this.unknownTagPolicy = UnknownTagPolicy.REJECT;
    }

    @Override
    public ConfigFormat<CommentedConfig> getFormat() {
        return configFormat;
    }

    @Override
    public CommentedConfig parse(Reader reader) {
        CommentedConfig config = configFormat.createConfig();
        parse(reader, config, ParsingMode.MERGE);
        return config;
    }

    @Override
    public void parse(Reader reader, Config destination, ParsingMode parsingMode) {
        if (destination instanceof ConcurrentConfig concurrentConfig) {
            concurrentConfig.bulkUpdate((view) -> {
                parse(reader, view, parsingMode);
            });
            return;
        }

        // Use Node-based parsing for CommentedConfig to preserve comments
        if (destination instanceof CommentedConfig commentedConfig) {
            try {
                Optional<Node> optionalNode = composeChecked(reader);
                if (optionalNode.isEmpty()) return;

                Node rootNode = optionalNode.get();
                parsingMode.prepareParsing(destination);
                parseFileHeader(rootNode, commentedConfig, parsingMode);
                parseNodeWithComments(rootNode, commentedConfig, Collections.emptyList(), parsingMode);
            } catch (ParsingException e) {
                throw e;
            } catch (Exception e) {
                throw new ParsingException("YAML parsing with comments failed", e);
            }
            return;
        }

        // Fallback to regular parsing for non-commented configs.
        // The document is composed and checked exactly like the commented path, then constructed:
        // the same tags are refused, so no class is built from a tag (contract § 2, rule Y2).
        try {
            Optional<Node> optionalNode = composeChecked(reader);
            if (optionalNode.isEmpty()) return;

            Node rootNode = optionalNode.get();
            Object loadedData = new StandardConstructor(loadSettings).constructSingleDocument(Optional.of(rootNode));
            if (loadedData == null) return;

            @SuppressWarnings("unchecked")
            Map<Object, Object> map = (Map<Object, Object>) loadedData;
            parsingMode.prepareParsing(destination);
            for (Map.Entry<Object, Object> entry : map.entrySet()) {
                parsingMode.put(destination, Collections.singletonList(String.valueOf(entry.getKey())), convertValue(entry.getValue(), destination));
            }
        } catch (ParsingException e) {
            throw e;
        } catch (Exception e) {
            throw new ParsingException("YAML parsing failed", e);
        }
    }

    /**
     * Composes the document and applies the checks and the tag policy of the format, so that both
     * reading paths see the same node graph.
     */
    private Optional<Node> composeChecked(Reader reader) {
        Optional<Node> optionalNode = new Compose(loadSettings).composeReader(reader);
        if (optionalNode.isEmpty()) return optionalNode;

        Node rootNode = optionalNode.get();
        checkNoRecursion(rootNode);
        applyTagPolicy(rootNode);
        return optionalNode;
    }

    /**
     * Parses a YAML node with comments, extracting both data and comments.
     */
    private void parseNodeWithComments(Node node, CommentedConfig config, List<String> path, ParsingMode parsingMode) {
        if (node instanceof MappingNode mappingNode) {
            for (NodeTuple tuple : mappingNode.getValue()) {
                Node keyNode = tuple.getKeyNode();
                Node valueNode = tuple.getValueNode();

                if (keyNode instanceof ScalarNode scalarKeyNode) {
                    String key = scalarKeyNode.getValue();
                    List<String> keyPath = new java.util.ArrayList<>(path);
                    keyPath.add(key);

                    // Extract comment from key node
                    String comment = extractCommentFromNode(keyNode);

                    // Parse the value
                    Object value = parseNodeValue(valueNode, config, keyPath);

                    // Set the value and comment
                    parsingMode.put(config, keyPath, value);
                    if (comment != null && !comment.trim().isEmpty())
                        config.setComment(keyPath, comment);
                } else {
                    throw new ParsingException("a YAML key must be a scalar, found " + keyNode.getNodeType()
                            + " at " + position(keyNode));
                }
            }
        } else if (node instanceof ScalarNode scalarNode) {
            // Handle scalar root nodes
            Object value = convertScalarValue(scalarNode);
            if (!path.isEmpty())
                parsingMode.put(config, path, value);
        }
    }

    /**
     * Extracts the header of the file from the comment block of the first key, when that block is
     * followed by a blank line.
     * <p>
     * The lines before the blank line are the header of the file: they are stored as the header
     * comment and they are removed from the comment of the first key. Without a blank line, the
     * whole block is the comment of the first key.
     */
    private void parseFileHeader(Node rootNode, CommentedConfig config, ParsingMode parsingMode) {
        if (!(rootNode instanceof MappingNode mappingNode) || mappingNode.getValue().isEmpty()) {
            parsingMode.putHeaderComment(config, null);
            return;
        }
        Node firstKeyNode = mappingNode.getValue().get(0).getKeyNode();
        List<CommentLine> blockComments = firstKeyNode.getBlockComments();
        if (blockComments == null || blockComments.isEmpty()) {
            parsingMode.putHeaderComment(config, null);
            return;
        }

        int start = 0; // blank lines before the block are not part of it
        while (start < blockComments.size()
                && blockComments.get(start).getCommentType() == CommentType.BLANK_LINE)
            start++;

        int separator = start;
        while (separator < blockComments.size()
                && blockComments.get(separator).getCommentType() != CommentType.BLANK_LINE)
            separator++;
        if (separator == start || separator == blockComments.size()) {
            // the block isn't followed by a blank line, it belongs to the first key
            parsingMode.putHeaderComment(config, null);
            return;
        }

        int firstKeyComment = separator + 1; // the blank line itself isn't part of any comment
        while (firstKeyComment < blockComments.size()
                && blockComments.get(firstKeyComment).getCommentType() == CommentType.BLANK_LINE)
            firstKeyComment++;
        firstKeyNode.setBlockComments(
                new ArrayList<>(blockComments.subList(firstKeyComment, blockComments.size())));

        // a header made only of empty comment lines is dropped, like the TOML parser does
        String header = extractCommentText(blockComments.subList(start, separator));
        parsingMode.putHeaderComment(config, header.isBlank() ? null : header);
    }

    /**
     * Extracts comment from a node's block comments.
     */
    private String extractCommentFromNode(Node node) {
        return extractCommentText(node.getBlockComments());
    }

    /**
     * Extracts the comment text from a list of comment lines.
     */
    private String extractCommentText(List<CommentLine> blockComments) {
        if (blockComments == null || blockComments.isEmpty()) return null;

        StringBuilder commentBuilder = new StringBuilder();
        for (CommentLine commentLine : blockComments) {
            String line = commentLine.getValue();
            // Remove leading # and whitespace but preserve the content
            if (line.startsWith("#")) {
                line = line.substring(1);
                // Remove exactly one space if present, but keep other spaces
                if (line.startsWith(" "))
                    line = line.substring(1);
            }
            // Trim leading and trailing whitespace to clean up the comment
            line = line.trim();
            if (!commentBuilder.isEmpty())
                commentBuilder.append("\n");
            commentBuilder.append(line);
        }

        return commentBuilder.toString();
    }

    /**
     * Parses a value node, handling different node types.
     */
    private Object parseNodeValue(Node valueNode, CommentedConfig parentConfig, List<String> path) {
        if (valueNode instanceof MappingNode) {
            CommentedConfig subConfig = parentConfig.createSubConfig();
            parseNodeWithComments(valueNode, subConfig, Collections.emptyList(), ParsingMode.MERGE);
            return subConfig;
        } else if (valueNode instanceof SequenceNode sequenceNode) {
            // Use the same list type as the regular parser to maintain consistency
            List<Object> list = new ArrayList<>();
            for (Node itemNode : sequenceNode.getValue()) {
                list.add(parseNodeValue(itemNode, parentConfig, path));
            }
            // Return List.of() to match the type used in test data
            return List.of(list.toArray());
        } else if (valueNode instanceof ScalarNode scalarNode) {
            return convertScalarValue(scalarNode);
        }
        return null;
    }

    /**
     * Converts a scalar string value to appropriate Java type, according to its tag.
     * <p>
     * The tag is one of the standard tags: {@link #applyTagPolicy} has already accepted or
     * neutralised the others, so an unknown tag is read as a plain string. A node is never
     * returned: no SnakeYAML Engine object may end up in a configuration.
     */
    private Object convertScalarValue(ScalarNode value) {
        if (value == null) return null;
        Tag tag = value.getTag();
        if (Tag.NULL.equals(tag))
            return null;
        if (Tag.BOOL.equals(tag))
            return Boolean.parseBoolean(value.getValue());
        if (Tag.INT.equals(tag)) {
            try {
                return Integer.parseInt(value.getValue());
            } catch (NumberFormatException e) {
                // Fallback to Long if Integer parsing fails
                return Long.parseLong(value.getValue());
            }
        }
        if (Tag.FLOAT.equals(tag))
            return Double.parseDouble(value.getValue());
        return value.getValue();
    }

    /**
     * Applies the unknown tag policy to a whole node graph, before anything is constructed: a tag
     * that is not a standard YAML tag is refused in {@code REJECT} mode, and neutralised into the
     * tag of its node type in {@code KEEP_RAW} mode. The same checks therefore apply to both
     * reading paths, and a tag never reaches a constructor.
     * <p>
     * The walk also refuses a duplicated key and a standard tag that does not describe its node,
     * before {@code ParsingMode.prepareParsing} touches the destination: a refused document leaves
     * the destination as it was, on both paths and whatever the policy.
     */
    private void applyTagPolicy(Node node) {
        Tag tag = node.getTag();
        if (!isStandardTag(tag)) {
            if (unknownTagPolicy == UnknownTagPolicy.REJECT) {
                throw new ParsingException("unknown YAML tag " + tag.getValue() + " at " + position(node));
            }
            node.setTag(rawTagFor(node.getNodeType()));
        } else if (tagDoesNotMatchTheNode(tag, node.getNodeType())) {
            throw new ParsingException("the tag " + describeTag(tag) + " cannot be applied to a "
                    + node.getNodeType() + " node at " + position(node));
        }
        if (node instanceof MappingNode mappingNode) {
            Set<String> seenKeys = new HashSet<>();
            for (NodeTuple tuple : mappingNode.getValue()) {
                Node keyNode = tuple.getKeyNode();
                if (!(keyNode instanceof ScalarNode scalarKeyNode)) {
                    throw new ParsingException("a YAML key must be a scalar, found " + keyNode.getNodeType()
                            + " at " + position(keyNode));
                }
                String key = scalarKeyNode.getValue();
                if (!seenKeys.add(key) && !loadSettings.getAllowDuplicateKeys()) {
                    throw new ParsingException("duplicate YAML key '" + key + "' at " + position(keyNode));
                }
                applyTagPolicy(keyNode);
                if (scalarKeyNode.getAnchor().isEmpty()) {
                    // Both paths read a key from its text, as written in the file. A key that
                    // carries an anchor may be shared with a value, so its tag is left alone.
                    scalarKeyNode.setTag(Tag.STR);
                }
                applyTagPolicy(tuple.getValueNode());
            }
        } else if (node instanceof SequenceNode sequenceNode) {
            for (Node itemNode : sequenceNode.getValue()) {
                applyTagPolicy(itemNode);
            }
        }
    }

    /**
     * Tells whether a standard tag contradicts the kind of its node: a scalar tag on a collection,
     * {@code !!seq} on a node that is not a sequence, {@code !!map} on a node that is not a
     * mapping. Without this check the two paths disagree: the constructor of the plain path fails
     * with a {@code ClassCastException}, and the commented path reads a section or a list as a
     * string.
     */
    private static boolean tagDoesNotMatchTheNode(Tag tag, NodeType nodeType) {
        return switch (nodeType) {
            case MAPPING -> Tag.SEQ.equals(tag) || isScalarTag(tag);
            case SEQUENCE -> Tag.MAP.equals(tag) || isScalarTag(tag);
            default -> Tag.SEQ.equals(tag) || Tag.MAP.equals(tag);
        };
    }

    private static boolean isScalarTag(Tag tag) {
        return Tag.STR.equals(tag) || Tag.INT.equals(tag) || Tag.FLOAT.equals(tag) || Tag.BOOL.equals(tag)
                || Tag.NULL.equals(tag);
    }

    /**
     * @return the short form of a standard tag, {@code !!str} for {@code tag:yaml.org,2002:str}
     */
    private static String describeTag(Tag tag) {
        String value = tag.getValue();
        String prefix = "tag:yaml.org,2002:";
        return value.startsWith(prefix) ? "!!" + value.substring(prefix.length()) : value;
    }

    /**
     * @return the standard tag that reads a node of this type as raw data: String, List or Config
     */
    private static Tag rawTagFor(NodeType nodeType) {
        return switch (nodeType) {
            case SEQUENCE -> Tag.SEQ;
            case MAPPING -> Tag.MAP;
            default -> Tag.STR;
        };
    }

    /**
     * A tag is standard when it is one of the seven tags of the contract ({@code !!str}, {@code
     * !!int}, {@code !!float}, {@code !!bool}, {@code !!null}, {@code !!seq}, {@code !!map}) or an
     * implicit tag, which the resolver turns into one of them. The comparison is by value: the
     * engine returns the shared constants only for implicit tags, an explicit {@code !!str} is a
     * new instance.
     */
    private static boolean isStandardTag(Tag tag) {
        return Tag.STR.equals(tag) || Tag.INT.equals(tag) || Tag.FLOAT.equals(tag) || Tag.BOOL.equals(tag)
                || Tag.NULL.equals(tag) || Tag.SEQ.equals(tag) || Tag.MAP.equals(tag);
    }

    /**
     * Refuses a structure that contains itself, on any path of the node graph.
     */
    private static void checkNoRecursion(Node root) {
        collectAndCheck(root, Collections.newSetFromMap(new IdentityHashMap<>()));
    }

    private static void collectAndCheck(Node node, Set<Node> ancestors) {
        if (!ancestors.add(node)) {
            throw new ParsingException("recursive YAML structure at " + position(node));
        }
        if (node instanceof MappingNode mappingNode) {
            for (NodeTuple tuple : mappingNode.getValue()) {
                collectAndCheck(tuple.getKeyNode(), ancestors);
                collectAndCheck(tuple.getValueNode(), ancestors);
            }
        } else if (node instanceof SequenceNode sequenceNode) {
            for (Node itemNode : sequenceNode.getValue()) {
                collectAndCheck(itemNode, ancestors);
            }
        }
        ancestors.remove(node);
    }

    private static String position(Node node) {
        return node.getStartMark()
                .map(mark -> "line " + (mark.getLine() + 1) + ", column " + (mark.getColumn() + 1))
                .orElse("an unknown position");
    }

    @SuppressWarnings("unchecked")
    private static Object convertValue(Object v, Config parentConfig) {
        if (v instanceof Map<?, ?> map) {
            Config sub = parentConfig.createSubConfig();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                // A key is read as its string form, like the text of a key node on the commented path:
                // StandardConstructor builds an Integer key for "1", a Boolean one for "true".
                sub.set(Collections.singletonList(String.valueOf(entry.getKey())),
                        convertValue(entry.getValue(), sub));
            }
            return sub;
        } else if (v instanceof List) {
            List<Object> list = (List<Object>) v;
            list.replaceAll(e -> convertValue(e, parentConfig));
            return list;
        } else {
            return v;
        }
    }
}
