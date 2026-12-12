package re.neotamia.nightconfig.yaml;

import re.neotamia.nightconfig.core.CommentLayout;
import re.neotamia.nightconfig.core.CommentTarget;
import re.neotamia.nightconfig.core.CommentPosition;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.ConfigFormat;
import re.neotamia.nightconfig.core.ListComments;
import re.neotamia.nightconfig.core.UnmodifiableListComments;
import re.neotamia.nightconfig.core.concurrent.ConcurrentConfig;
import re.neotamia.nightconfig.core.io.ConfigParser;
import re.neotamia.nightconfig.core.io.ParsingException;
import re.neotamia.nightconfig.core.io.ParsingMode;
import org.snakeyaml.engine.v2.api.LoadSettings;
import org.snakeyaml.engine.v2.api.lowlevel.Compose;
import org.snakeyaml.engine.v2.comments.CommentLine;
import org.snakeyaml.engine.v2.comments.CommentType;
import org.snakeyaml.engine.v2.common.FlowStyle;
import org.snakeyaml.engine.v2.common.ScalarStyle;
import org.snakeyaml.engine.v2.constructor.StandardConstructor;
import org.snakeyaml.engine.v2.exceptions.Mark;
import org.snakeyaml.engine.v2.nodes.*;

import java.io.*;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * A YAML parser that uses the SnakeYaml Engine V2 library.
 * <p>
 * The comments the engine reads are attributed to the position of the layout they belong to: the
 * comment above a key, the comment at the end of the line of the key or of the value, the comment
 * after them, the comment of each item of a list, the footer of a section and the end of the file.
 * The indentation of a comment line tells which section it closes.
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

    /**
     * A section of the document: the configuration it fills, and the column of its keys. A comment
     * line whose column is that of the keys of a section is the footer of that section, when it is
     * below the last value of the section and above the node that follows it in the document.
     *
     * @param lastLine the line where the last node of the section starts, -1 if unknown
     * @param nextLine the line where the node after the section starts, -1 if none or unknown
     */
    private record Section(CommentedConfig config, int keyColumn, int lastLine, int nextLine) {
        /** Tells whether a comment line on this line can close the section. */
        boolean isOpenAt(int line) {
            return line < 0 || lastLine < 0
                    || (line > lastLine && (nextLine < 0 || line < nextLine));
        }
    }

    /** The tag the engine gives to a document that holds nothing but comments. */
    private static final String COMMENT_TAG = "tag:yaml.org,2002:comment";

    /**
     * The state one parse keeps: the root of the configuration it fills, the footer of that root,
     * and the sections whose footer it has written already. Every call builds its own, so one
     * parser can serve several threads.
     */
    private static final class ParseContext {
        /** The root of the configuration being parsed: its footer is applied once, at the end. */
        private final CommentedConfig rootConfig;
        /** The lines of the footer of the root, in the order of the document. */
        private final List<String> rootFooter = new ArrayList<>();
        private int rootFooterBlankLines;
        /**
         * The lines of the footer of each section, in the order of the document. A footer is set
         * once, at the end of the parse: it replaces the one the section may have kept, so that
         * reading a document again does not write the previous one again.
         */
        private final Map<CommentedConfig, List<String>> footers = new IdentityHashMap<>();
        /**
         * For each mapping, the line where its last node starts and the line where the node after
         * it starts, see {@link #measure}.
         */
        private final Map<Node, int[]> extents = new IdentityHashMap<>();
        /** The lines of the text whose text starts with a comment marker. */
        private BitSet commentLines = new BitSet();
        /** The "?" indicators of the text, by line, see {@link BlankLineReader#questionMarks}. */
        private Map<Integer, int[]> questionMarks = Map.of();
        /** The lines that open with ": ", see {@link BlankLineReader#valueLines}. */
        private BitSet valueLines = new BitSet();

        /** Sets the footer of each section, once. */
        void applyFooters() {
            footers.forEach((section, lines) -> {
                CommentLayout layout = section.getCommentLayout();
                if (layout != null) {
                    layout.setFooterComment(String.join("\n", lines));
                }
            });
        }

        ParseContext(CommentedConfig rootConfig) {
            this.rootConfig = rootConfig;
        }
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
                BlankLineReader source = new BlankLineReader(reader);
                Optional<Node> optionalNode = composeChecked(source);
                if (optionalNode.isEmpty()) return;

                Node rootNode = optionalNode.get();
                parsingMode.prepareParsing(destination);
                if (parsingMode == ParsingMode.REPLACE) {
                    // the footer of a section survives clear(): a REPLACE starts from an empty
                    // layout
                    CommentLayout layout = commentedConfig.getCommentLayout();
                    if (layout != null) {
                        layout.clear();
                    }
                }
                if (isCommentOnly(rootNode)) {
                    parseCommentOnlyDocument(rootNode, commentedConfig, parsingMode);
                    return;
                }
                // MERGE and ADD into a configuration that holds values read the document into a
                // new section, then put it into the destination by the mode: the sections are
                // merged key by key, and a document that is refused leaves the destination as it
                // was
                CommentedConfig target = parsingMode == ParsingMode.REPLACE
                        || destination.isEmpty() ? commentedConfig
                        : commentedConfig.createSubConfig();
                ParseContext context = new ParseContext(target);
                restoreTheBlankLinesAfterPlainScalars(rootNode, source.blankLines());
                context.commentLines = source.commentLines();
                context.questionMarks = source.questionMarks();
                context.valueLines = source.valueLines();
                moveTheLinesBelowBlockScalars(rootNode);
                parseFileHeader(rootNode, target, parsingMode);
                measure(rootNode, context.extents);
                // only the mapping of the document is read: a configuration has one entry per
                // key, and a document whose root is a scalar or a sequence has no key
                if (rootNode instanceof MappingNode mappingNode) {
                    parseMapping(mappingNode, target, Collections.emptyList(),
                            parsingMode, new ArrayList<>(), context);
                }
                context.applyFooters();
                // the footer of the root is the end of the document: it is set once, whatever the
                // mode says
                parsingMode.putFooterComment(target,
                        context.rootFooter.isEmpty() ? null : String.join("\n", context.rootFooter),
                        context.rootFooterBlankLines);
                if (target != commentedConfig) {
                    parsingMode.putParsed(commentedConfig, target);
                }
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
            if (isCommentOnly(rootNode)) {
                // a document that holds nothing but comments is an empty configuration, as on the
                // commented path
                parsingMode.prepareParsing(destination);
                return;
            }
            Object loadedData = new StandardConstructor(loadSettings).constructSingleDocument(Optional.of(rootNode));
            if (loadedData == null) return;

            @SuppressWarnings("unchecked")
            Map<Object, Object> map = (Map<Object, Object>) loadedData;
            parsingMode.prepareParsing(destination);
            // MERGE and ADD into a configuration that holds values merge the sections key by key
            Config target = parsingMode == ParsingMode.REPLACE || destination.isEmpty()
                    ? destination : destination.createSubConfig();
            for (Map.Entry<Object, Object> entry : map.entrySet()) {
                parsingMode.put(target, Collections.singletonList(String.valueOf(entry.getKey())), convertValue(entry.getValue(), destination));
            }
            if (target != destination) {
                parsingMode.putParsed(destination, target);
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
        if (!isCommentOnly(rootNode)) {
            applyTagPolicy(rootNode);
        }
        return optionalNode;
    }

    /**
     * Tells whether a document holds nothing but comments: the engine composes it as an empty
     * mapping that carries the comment tag, whose comments are the lines of the document. A node
     * that carries the tag but holds entries is not such a document: its tag is checked like any
     * other, so no document slips through the policy by wearing it.
     *
     * @param node the composed root node
     * @return {@code true} if the document is a block of comments only
     */
    private static boolean isCommentOnly(Node node) {
        return COMMENT_TAG.equals(node.getTag().getValue())
                && node instanceof MappingNode mappingNode && mappingNode.getValue().isEmpty();
    }

    /**
     * Gives back to a key the blank lines the engine swallows above it. After a plain scalar, the
     * scanner of SnakeYAML Engine 2.10 looks at the next line to tell whether the scalar goes on:
     * it stops before the blank lines, which it then reports, only when that line is less
     * indented, is a comment, or starts with a word that ends with ":". Above a key whose first
     * word is followed by a space, "max players: 2", or above the "- " of an item, it takes the
     * blank lines as the line breaks of the scalar, then ends the scalar on the less indented line
     * and drops them: no event tells them. When every line between the end of the scalar and the
     * key holds only spaces or tabs in the text read, and the engine reports nothing on any of
     * them, they are put above the key, as the engine does with the blank lines it reports
     * (data-model § 4). A line that holds an indicator, "-" or "?", or a tag or an anchor, is not
     * a blank line: the gap is left alone.
     *
     * @param root       the composed root node
     * @param blankLines the lines of the text read that hold only spaces or tabs
     */
    private static void restoreTheBlankLinesAfterPlainScalars(Node root, BitSet blankLines) {
        Set<Integer> commentLines = new HashSet<>();
        collectCommentLines(root, commentLines, Collections.newSetFromMap(new IdentityHashMap<>()));
        restoreBlankLines(root, null, commentLines, blankLines, new int[] {-1});
    }

    /**
     * Collects the lines on which the engine reports a comment or a blank line.
     *
     * @param visited the collections walked already: an alias is walked once
     */
    private static void collectCommentLines(Node node, Set<Integer> lines, Set<Node> visited) {
        if (!visited.add(node)) return;
        for (List<CommentLine> comments : List.of(listOrEmpty(node.getBlockComments()),
                listOrEmpty(node.getInLineComments()), listOrEmpty(node.getEndComments()))) {
            for (CommentLine comment : comments) {
                comment.getStartMark().ifPresent(mark -> lines.add(mark.getLine()));
            }
        }
        if (node instanceof MappingNode mapping) {
            for (NodeTuple tuple : mapping.getValue()) {
                collectCommentLines(tuple.getKeyNode(), lines, visited);
                collectCommentLines(tuple.getValueNode(), lines, visited);
            }
        } else if (node instanceof SequenceNode sequence) {
            for (Node item : sequence.getValue()) {
                collectCommentLines(item, lines, visited);
            }
        }
    }

    private static List<CommentLine> listOrEmpty(List<CommentLine> lines) {
        return lines == null ? List.of() : lines;
    }

    /**
     * Walks the nodes in the order of the document and gives back the blank lines swallowed above
     * each key of a block mapping.
     *
     * @param previous     the last node before this one in the document, {@code null} if unknown
     * @param commentLines the lines on which the engine reports a comment or a blank line
     * @param blankLines   the lines of the text read that hold only spaces or tabs
     * @param lastIndex    the furthest position of the document walked so far: a node that starts
     *                     before it is an alias of a node met already, not the text at that place
     * @return the last node of this one in the document, {@code null} if unknown
     */
    private static Node restoreBlankLines(Node node, Node previous, Set<Integer> commentLines,
                                          BitSet blankLines, int[] lastIndex) {
        int start = node.getStartMark().map(Mark::getIndex).orElse(-1);
        if (start < 0 || start < lastIndex[0]) {
            // an alias: the node stands elsewhere in the document
            return null;
        }
        lastIndex[0] = start;
        if (node instanceof MappingNode mapping && mapping.getFlowStyle() == FlowStyle.BLOCK) {
            for (NodeTuple tuple : mapping.getValue()) {
                Node key = tuple.getKeyNode();
                restoreBlankLinesAbove(key, previous, commentLines, blankLines);
                restoreBlankLines(key, previous, commentLines, blankLines, lastIndex);
                // the ":" that follows a key ends it: the engine reports the lines after it
                previous = restoreBlankLines(tuple.getValueNode(), null, commentLines, blankLines,
                        lastIndex);
            }
            return previous;
        }
        if (node instanceof SequenceNode sequence && sequence.getFlowStyle() == FlowStyle.BLOCK) {
            for (Node item : sequence.getValue()) {
                previous = restoreBlankLines(item, previous, commentLines, blankLines,
                        lastIndex);
            }
            return previous;
        }
        // a scalar, or a flow collection, whose lines hold no key
        node.getEndMark().ifPresent(mark -> lastIndex[0] = Math.max(lastIndex[0], mark.getIndex()));
        return node;
    }

    /**
     * Puts above a key the blank lines the engine swallowed between it and the plain scalar before
     * it, if any.
     */
    private static void restoreBlankLinesAbove(Node key, Node previous, Set<Integer> commentLines,
                                               BitSet blankLines) {
        if (!(previous instanceof ScalarNode scalar) || scalar.getScalarStyle() != ScalarStyle.PLAIN
                || scalar.getValue().isEmpty()
                || (key.getBlockComments() != null && !key.getBlockComments().isEmpty())) {
            return;
        }
        int end = line(scalar.getEndMark());
        int keyLine = line(key.getStartMark());
        if (end < 0 || keyLine <= end + 1) return;
        List<CommentLine> swallowed = new ArrayList<>();
        for (int line = end + 1; line < keyLine; line++) {
            if (commentLines.contains(line) || !blankLines.get(line)) {
                // the engine reports what is between them, or a line holds more than spaces:
                // nothing was swallowed
                return;
            }
            swallowed.add(new CommentLine(Optional.empty(), Optional.empty(), "\n",
                    CommentType.BLANK_LINE));
        }
        key.setBlockComments(swallowed);
    }

    /**
     * A reader that notes the lines of the text that hold only spaces or tabs, and those that hold
     * only a comment, numbered as the engine numbers them: a line ends with "\n", "\r\n" or a
     * lone "\r". The marks of the engine do not give the text back, its window slides.
     */
    private static final class BlankLineReader extends FilterReader {
        private final BitSet blankLines = new BitSet();
        private final BitSet commentLines = new BitSet();
        private final Map<Integer, int[]> questionMarks = new HashMap<>();
        private final BitSet valueLines = new BitSet();
        private int line;
        private boolean lineHasText;
        private boolean afterCarriageReturn;
        /** The column of the next character of the line, in code points, as the engine counts. */
        private int column;
        /** Whether the line holds only spaces and "- " or ": " indicators so far. */
        private boolean inIndicators = true;
        /** The indicator, "-", ":" or "?", that the next character may confirm, or 0. */
        private char pendingIndicator;
        private int pendingColumn;
        /** The column of the "?" indicator of the line, or -1. */
        private int questionColumn = -1;
        /** Whether nothing but spaces follows that "?" so far, a comment aside. */
        private boolean questionAlone;
        private boolean afterQuestion;
        /** Whether a character other than a leading byte order mark was read. */
        private boolean sawCharacter;

        BlankLineReader(Reader reader) {
            super(reader);
        }

        /** @return the lines read so far that hold only spaces or tabs, and a line break */
        BitSet blankLines() {
            return blankLines;
        }

        /** @return the lines read so far whose text starts with a comment marker */
        BitSet commentLines() {
            return commentLines;
        }

        /**
         * The "?" indicators that open a line, after its indentation, the "- " of its items and the
         * ": " of the value of a key that is not a simple key: by line, the column of the "?", and
         * 1 when nothing but a comment follows it on its line.
         *
         * @return the indicators of the lines read, the last one included
         */
        /** @return the lines that open with the ": " of the value of a key that is not simple */
        BitSet valueLines() {
            return valueLines;
        }

        Map<Integer, int[]> questionMarks() {
            endLine(true);
            return questionMarks;
        }

        /** Notes the "?" of the line that ends, and starts the next one. */
        private void endLine(boolean last) {
            if (pendingIndicator == '?') {
                questionColumn = pendingColumn;
                questionAlone = true;
            }
            if (questionColumn >= 0) {
                questionMarks.put(line, new int[] {questionColumn, questionAlone ? 1 : 0});
            }
            if (last) return;
            column = 0;
            inIndicators = true;
            pendingIndicator = 0;
            questionColumn = -1;
            questionAlone = false;
            afterQuestion = false;
        }

        private void seeIndicator(char c) {
            if (Character.isLowSurrogate(c)) {
                return; // the second half of a code point the high surrogate counted
            }
            if (c == '\uFEFF' && line == 0 && !sawCharacter) {
                // the engine drops a byte order mark at the start of the text, and only there
                return;
            }
            sawCharacter = true;
            boolean space = c == ' ' || c == '\t';
            if (inIndicators) {
                if (pendingIndicator != 0) {
                    if (space && pendingIndicator == '?') {
                        questionColumn = pendingColumn;
                        questionAlone = true;
                        afterQuestion = true;
                        inIndicators = false;
                    } else if (space && pendingIndicator == ':') {
                        valueLines.set(line);
                    } else if (!space) {
                        inIndicators = false;
                    }
                    pendingIndicator = 0;
                } else if (c == '-' || c == ':' || c == '?') {
                    pendingIndicator = c;
                    pendingColumn = column;
                } else if (!space) {
                    inIndicators = false;
                }
            } else if (afterQuestion && !space) {
                // a comment leaves the "?" alone on its line, anything else is its key
                questionAlone = c == '#';
                afterQuestion = false;
            }
            column++;
        }

        @Override
        public int read() throws IOException {
            int c = super.read();
            if (c >= 0) {
                see((char) c);
            }
            return c;
        }

        @Override
        public int read(char[] buffer, int offset, int length) throws IOException {
            int count = super.read(buffer, offset, length);
            for (int i = 0; i < count; i++) {
                see(buffer[offset + i]);
            }
            return count;
        }

        private void see(char c) {
            if (afterCarriageReturn) {
                afterCarriageReturn = false;
                if (c == '\n') return; // the end of the line the carriage return ended
            }
            if (c == '\n' || c == '\r') {
                if (!lineHasText) {
                    blankLines.set(line);
                }
                endLine(false);
                line++;
                lineHasText = false;
                afterCarriageReturn = c == '\r';
            } else {
                seeIndicator(c);
                if (c != ' ' && c != '\t' && c != '\uFEFF') {
                    if (!lineHasText && c == '#') {
                        commentLines.set(line);
                    }
                    lineHasText = true;
                }
            }
        }
    }

    /**
     * Gives the comment lines the engine reads below a block scalar, "|" or "&gt;", to what follows
     * it. The engine attaches them to the scalar as end of line comments, but they are on lines of
     * their own: like any other comment line, they belong to the next key, the next item, or the
     * end of the section, which the indentation of each line then tells apart (data-model § 4,
     * rule 4 ter). A comment on the line of the indicator stays where it is.
     *
     * @param root the composed root node
     */
    private static void moveTheLinesBelowBlockScalars(Node root) {
        List<CommentLine> below = linesBelow(root);
        if (!below.isEmpty()) {
            root.setEndComments(concat(below, root.getEndComments()));
        }
    }

    /**
     * Moves the comment lines below the block scalars a node holds to the node that follows each of
     * them, and returns those below its last value, which the node after it takes.
     *
     * @param node the node to walk
     * @return the comment lines that follow the node, in the order of the document
     */
    private static List<CommentLine> linesBelow(Node node) {
        List<CommentLine> below = new ArrayList<>();
        if (node instanceof ScalarNode scalar) {
            ScalarStyle style = scalar.getScalarStyle();
            List<CommentLine> inLine = scalar.getInLineComments();
            if ((style == ScalarStyle.LITERAL || style == ScalarStyle.FOLDED) && inLine != null) {
                int line = line(scalar.getStartMark());
                List<CommentLine> onItsLine = new ArrayList<>();
                for (CommentLine comment : inLine) {
                    int commentLine = line(comment.getStartMark());
                    (commentLine > line && line >= 0 ? below : onItsLine).add(comment);
                }
                scalar.setInLineComments(onItsLine);
            }
        } else if (node instanceof MappingNode mapping) {
            for (NodeTuple tuple : mapping.getValue()) {
                prepend(tuple.getKeyNode(), below);
                below = linesBelow(tuple.getValueNode());
            }
        } else if (node instanceof SequenceNode sequence) {
            for (Node item : sequence.getValue()) {
                // the lines above a section that is an item are the comment of its first key,
                // where the engine reads the ones the writer puts above that item
                prepend(item instanceof MappingNode section && !section.getValue().isEmpty()
                        ? section.getValue().get(0).getKeyNode() : item, below);
                below = linesBelow(item);
            }
        }
        List<CommentLine> end = node.getEndComments();
        if (!below.isEmpty() && end != null && !end.isEmpty()) {
            // the end of the collection follows: its own end comments come after these lines
            node.setEndComments(concat(below, end));
            return new ArrayList<>();
        }
        return below;
    }

    /** Puts lines above the block comments of a node. */
    private static void prepend(Node node, List<CommentLine> lines) {
        if (!lines.isEmpty()) {
            node.setBlockComments(concat(lines, node.getBlockComments()));
        }
    }

    private static List<CommentLine> concat(List<CommentLine> first, List<CommentLine> second) {
        List<CommentLine> lines = new ArrayList<>(first);
        if (second != null) {
            lines.addAll(second);
        }
        return lines;
    }

    /**
     * @return the line of a mark, or -1 when the engine gives no position
     */
    private static int line(Optional<Mark> mark) {
        return mark.map(Mark::getLine).orElse(-1);
    }

    /**
     * Parses a section: its entries, the comments of each of them, and the comment after its last
     * entry.
     */
    private void parseMapping(MappingNode mappingNode, CommentedConfig config, List<String> path,
                              ParsingMode parsingMode, List<Section> sections,
                              ParseContext context) {
        CommentLayout layout = config.getCommentLayout();
        int keyColumn = mappingNode.getValue().isEmpty() ? -1
                : mappingNode.getFlowStyle() == FlowStyle.BLOCK
                        ? keyColumn(mappingNode.getValue().get(0).getKeyNode(), context)
                        : column(mappingNode.getValue().get(0).getKeyNode());
        int[] extent = context.extents.getOrDefault(mappingNode, new int[] {-1, -1});
        Section section = new Section(config, keyColumn, extent[0], extent[1]);
        sections.add(section);
        int depth = sections.size();
        for (NodeTuple tuple : mappingNode.getValue()) {
            Node keyNode = tuple.getKeyNode();
            Node valueNode = tuple.getValueNode();

            // the tag policy has already refused a key that is not a scalar, for both read paths
            String key = ((ScalarNode) keyNode).getValue();
            List<String> keyPath = new ArrayList<>(path);
            keyPath.add(key);

            List<String> beforeKey = new ArrayList<>();
            int blankLines = readAboveTheKey(keyNode, layout, sections, column(keyNode), beforeKey,
                    context);
            // the sections the value of the previous key opened end above this key: a comment that
            // comes after it is no longer their footer
            sections.subList(depth, sections.size()).clear();

            Object value = parseNodeValue(valueNode, config, keyPath, sections, false, context);
            parsingMode.put(config, keyPath, value);
            if (!beforeKey.isEmpty())
                config.setComment(keyPath, String.join("\n", beforeKey));

            if (layout != null) {
                readEntryComments(layout, key, keyNode, valueNode, value, blankLines);
            }
        }
        readEndComments(mappingNode, section, sections, context);
    }

    /**
     * Reads the comment lines the engine put above a key: the blank lines, the footers of the
     * sections some lines close, and the lines of the comment of the key.
     *
     * @return the number of blank lines that remain before the entry itself
     */
    private int readAboveTheKey(Node keyNode, CommentLayout layout, List<Section> sections,
                                int keyColumn, List<String> beforeKey, ParseContext context) {
        List<CommentLine> blockComments = keyNode.getBlockComments();
        if (blockComments == null || blockComments.isEmpty()) return 0;

        int blankLines = 0;
        FooterReader footers = new FooterReader(sections, context);
        for (CommentLine line : blockComments) {
            if (line.getCommentType() == CommentType.BLANK_LINE) {
                blankLines++;
                continue;
            }
            Section footer = footers.next(line, keyColumn);
            if (footer != null) {
                appendFooter(footer, line, blankLines, context);
                blankLines = 0;
            } else {
                beforeKey.add(text(line));
            }
        }
        return blankLines;
    }

    /**
     * Reads the comments of an entry: the end of the line of the key, the comments after the key
     * and the value, and the comments of the items of a list. A position the entry has no comment
     * at is left as it is: the destination of a MERGE keeps its comment there, and the other
     * sections are new.
     */
    private void readEntryComments(CommentLayout layout, String key, Node keyNode, Node valueNode,
                                   Object value, int blankLines) {
        // the comments of the items of a list belong to the list they were read with: the ones
        // the destination of a MERGE has for its previous value are dropped, never mixed
        layout.removeListComments(key);
        if (blankLines > 0)
            layout.setBlankLinesBefore(key, blankLines);
        // SnakeYAML Engine reads a comment line aligned with an end of line comment as its
        // continuation, but an end of line comment has one line: the lines that continue it are
        // folded into the block position that follows the line in the file
        List<CommentLine> keyInline = keyNode.getInLineComments();
        List<CommentLine> valueInline = valueNode.getInLineComments();
        String continuation = join(continuation(keyInline), continuation(valueInline));
        setComment(layout, key, CommentTarget.KEY, CommentPosition.INLINE, firstLine(keyInline));
        // a comment on the line of a flow collection, "{a: 1} # ...", is read on the value node: it
        // is written back on the line of the key
        setComment(layout, key, CommentTarget.VALUE, CommentPosition.INLINE,
                firstLine(valueInline));
        String afterKey = text(keyNode.getEndComments());
        if (valueNode instanceof MappingNode) {
            // A section has no other position of its own: a line between the key and its first
            // key is the comment before that first key, and so are the lines that continue the
            // comment of its line. An empty section has no key: they are its "after the key".
            if (continuation != null && value instanceof CommentedConfig section
                    && !section.isEmpty()) {
                List<String> firstKey = List.of(section.entrySet().iterator().next().getKey());
                section.setComment(firstKey, join(continuation, section.getComment(firstKey)));
            } else {
                afterKey = join(continuation, afterKey);
            }
            setComment(layout, key, CommentTarget.KEY, CommentPosition.AFTER, afterKey);
            return;
        }
        String beforeValue = text(valueNode.getBlockComments());
        String afterValue = text(valueNode.getEndComments());
        if (valueNode instanceof SequenceNode) {
            // written above the key, with the comment before the value
            beforeValue = join(continuation, beforeValue);
        } else {
            // a scalar written below the comment of its key: what continues that comment comes
            // between the key and the value
            afterKey = join(continuation(keyInline), afterKey);
            afterValue = join(continuation(valueInline), afterValue);
        }
        setComment(layout, key, CommentTarget.KEY, CommentPosition.AFTER, afterKey);
        setComment(layout, key, CommentTarget.VALUE, CommentPosition.BEFORE, beforeValue);
        setComment(layout, key, CommentTarget.VALUE, CommentPosition.AFTER, afterValue);

        if (valueNode instanceof SequenceNode sequenceNode && value instanceof List<?> list) {
            readItemComments(layout, key, sequenceNode, list);
        }
    }

    /** Sets a comment of an entry, if there is one: no comment leaves the position as it is. */
    private static void setComment(CommentLayout layout, String key, CommentTarget node,
                                   CommentPosition position, String comment) {
        if (comment != null && !comment.isEmpty()) {
            layout.setComment(key, node, position, comment);
        }
    }

    /**
     * Reads the comments of the items of a list, by index, with the fingerprint of the list they
     * were read from. An item that is a section keeps the comments of its entries in its own
     * layout: only the comments of the item itself are read here.
     */
    private void readItemComments(CommentLayout layout, String key, SequenceNode sequenceNode,
                                  List<?> list) {
        List<Node> items = sequenceNode.getValue();
        if (items.isEmpty()) {
            return;
        }
        ListComments comments = layout.getOrCreateListComments(key);
        boolean hasComment = false;
        int index = 0;
        for (Node item : items) {
            if (item instanceof ScalarNode) {
                // the lines that continue the comment of the line of the item are folded above it
                String above = join(text(item.getBlockComments()),
                        continuation(item.getInLineComments()));
                String inline = firstLine(item.getInLineComments());
                if (above != null) {
                    comments.setAbove(index, above);
                    hasComment = true;
                }
                if (inline != null) {
                    comments.setInline(index, inline);
                    hasComment = true;
                }
            } else {
                // a collection has no line of its own for an end of line comment, and the comments
                // of its items have no place per item: they are folded above the item, in the order
                // of the document, which keeps their text and is stable
                List<String> folded = new ArrayList<>();
                collectComments(item, folded);
                if (!folded.isEmpty()) {
                    comments.setAbove(index, String.join("\n", folded));
                    hasComment = true;
                }
            }
            index++;
        }
        if (hasComment) {
            comments.setFingerprint(UnmodifiableListComments.ListFingerprint.of(list));
        } else {
            layout.removeListComments(key);
        }
    }

    /**
     * Collects the comments a node carries, and those of the nodes it holds, in the order of the
     * document: the block comment above it, the one at the end of its line, then its items.
     * <p>
     * A mapping is not opened: the comments of its entries are read into its own layout, which
     * writes them back where they were. Collecting them here as well would write them twice.
     *
     * @param node   the node to read
     * @param target the lines collected so far
     */
    private static void collectComments(Node node, List<String> target) {
        YamlCommentEvents.collect(target, text(node.getBlockComments()));
        YamlCommentEvents.collect(target, text(node.getInLineComments()));
        YamlCommentEvents.collect(target, text(node.getEndComments()));
        if (node instanceof SequenceNode sequenceNode) {
            for (Node item : sequenceNode.getValue()) {
                collectComments(item, target);
            }
        }
    }

    /**
     * Reads the comment lines the engine put at the end of a section: the deepest section whose
     * keys have the column of the line takes it as its footer, and the section itself takes the
     * others.
     */
    private void readEndComments(MappingNode mappingNode, Section section, List<Section> sections,
                                 ParseContext context) {
        List<CommentLine> endComments = mappingNode.getEndComments();
        if (endComments == null || endComments.isEmpty()) return;

        int blankLines = 0;
        for (CommentLine line : endComments) {
            if (line.getCommentType() == CommentType.BLANK_LINE) {
                blankLines++;
                continue;
            }
            appendFooter(footerFor(sections, line, section), line, blankLines, context);
            blankLines = 0;
        }
    }

    /**
     * Reads the footers the engine gives to a scalar item of a list: a comment line above it that
     * is indented like the keys of a section the item above opened closes that section, as it would
     * above a key. The other lines stay above the item.
     * <p>
     * In a list that is itself an item of a list, a line at the column of the item closes such a
     * section too: the engine writes a comment line emitted before a scalar item after its "- ",
     * at the column of the keys of a section item above it, and an item of such a list has no
     * comment of its own, so the line would be folded above the item that holds the list and
     * written elsewhere. When the item is itself a list, the engine gives the line to the first
     * scalar of that list, and writes it after the "- " of the item, the list starting on the next
     * line: a line at any column can close such a section.
     *
     * @param item     the scalar item, or the first scalar of the list that is the item
     * @param sections the sections the item above opened
     * @param column   the column a line must pass to close a section
     */
    private void readFootersAbove(Node item, List<Section> sections, int column,
                                  ParseContext context) {
        List<CommentLine> blockComments = item.getBlockComments();
        if (sections.isEmpty() || blockComments == null || blockComments.isEmpty()) return;

        List<CommentLine> above = new ArrayList<>();
        List<CommentLine> blankLines = new ArrayList<>();
        FooterReader footers = new FooterReader(sections, context);
        for (CommentLine line : blockComments) {
            if (line.getCommentType() == CommentType.BLANK_LINE) {
                blankLines.add(line);
                continue;
            }
            Section footer = footers.next(line, column);
            if (footer != null) {
                appendFooter(footer, line, blankLines.size(), context);
            } else {
                above.addAll(blankLines);
                above.add(line);
            }
            blankLines.clear();
        }
        above.addAll(blankLines);
        item.setBlockComments(above);
    }

    /**
     * Reads, in the order of the document, the lines of a block of comments the engine put above a
     * key or an item: the first ones may close sections, the rest is the comment of what follows.
     * Once a line closes nothing, the lines after it close nothing either, so that the footers stay
     * above the comment. A line alone on its own line before the "- " of an item, indented like
     * the keys of the section of the item above, which are those of the item too, closes that
     * section; a line after the "- " is the comment of the item, and so is every line below it.
     */
    private static final class FooterReader {
        private final List<Section> sections;
        private final ParseContext context;
        private boolean closing = true;
        private boolean afterTheDash;

        FooterReader(List<Section> sections, ParseContext context) {
            this.sections = sections;
            this.context = context;
        }

        /**
         * @param keyColumn the column a line after the "- ", or above a key, must pass to close a
         *                  section
         * @return the section the line closes, or {@code null}
         */
        Section next(CommentLine line, int keyColumn) {
            if (!closing) return null;
            int lineNumber = line(line.getStartMark());
            boolean alone = lineNumber >= 0 && context.commentLines.get(lineNumber);
            if (!alone) {
                afterTheDash = true;
            }
            Section footer = footerOf(sections, line,
                    alone && !afterTheDash ? Integer.MIN_VALUE : keyColumn);
            closing = footer != null;
            return footer;
        }
    }

    /**
     * Finds the section a comment line closes, among the sections that are open: the innermost one
     * whose keys have the column of the line, and that the line is below. A line at the column of
     * the key it is above, or above it, closes nothing.
     *
     * @param keyColumn the column of the key or the item the line is above
     * @return the section, or {@code null} if the line is not a footer
     */
    private static Section footerOf(List<Section> sections, CommentLine line, int keyColumn) {
        int column = column(line);
        int lineNumber = line(line.getStartMark());
        if (column <= keyColumn) return null;
        for (int i = sections.size() - 1; i >= 0; i--) {
            Section section = sections.get(i);
            if (section.keyColumn() == column && section.isOpenAt(lineNumber)) return section;
        }
        return null;
    }

    /**
     * Finds the section a comment line at the end of the document closes: the deepest one whose
     * keys have the column of the line, and that the line is below, and the section that holds the
     * line otherwise.
     */
    private static Section footerFor(List<Section> sections, CommentLine line, Section fallback) {
        int column = column(line);
        int lineNumber = line(line.getStartMark());
        for (int i = sections.size() - 1; i >= 0; i--) {
            Section section = sections.get(i);
            if (section.keyColumn() == column && section.isOpenAt(lineNumber)) return section;
        }
        return fallback;
    }

    /**
     * Measures where each mapping ends: the line where its last node starts, and the line where the
     * node after it in the document starts. A comment line closes a section only between the two:
     * a section the document has gone past, as the one of an item above the previous one, takes no
     * footer, whatever the column of the line.
     *
     * @param root    the composed root node
     * @param extents the measures, filled by mapping
     */
    private static void measure(Node root, Map<Node, int[]> extents) {
        measure(root, extents, new ArrayList<>(), new int[] {-1});
    }

    /**
     * @param waiting   the measures of the mappings whose next node is not met yet
     * @param lastIndex the furthest position of the document walked so far: a node that starts
     *                  before it is an alias of a node met already
     * @return the line where the last node of this one starts, -1 if unknown
     */
    private static int measure(Node node, Map<Node, int[]> extents, List<int[]> waiting,
                               int[] lastIndex) {
        int index = node.getStartMark().map(Mark::getIndex).orElse(-1);
        if (index < 0 || index < lastIndex[0]) return -1;
        lastIndex[0] = index;
        int start = line(node.getStartMark());
        for (int[] extent : waiting) {
            extent[1] = start;
        }
        waiting.clear();
        int last = start;
        if (node instanceof MappingNode mapping) {
            for (NodeTuple tuple : mapping.getValue()) {
                last = Math.max(last, measure(tuple.getKeyNode(), extents, waiting, lastIndex));
                if (isEmptyValue(tuple.getValueNode())) {
                    // the engine marks an empty value at the token that follows it, below the
                    // comment lines after its key: it stands on the line of its key
                    continue;
                }
                last = Math.max(last, measure(tuple.getValueNode(), extents, waiting, lastIndex));
            }
            int[] extent = {last, -1};
            extents.put(mapping, extent);
            waiting.add(extent);
        } else if (node instanceof SequenceNode sequence) {
            for (Node item : sequence.getValue()) {
                last = Math.max(last, measure(item, extents, waiting, lastIndex));
            }
        }
        return last;
    }

    /**
     * Tells whether a node is a value left empty in the text, "key:" with nothing after it: a plain
     * scalar without text, tag nor anchor.
     */
    private static boolean isEmptyValue(Node node) {
        return node instanceof ScalarNode scalar && scalar.getValue().isEmpty()
                && scalar.getScalarStyle() == ScalarStyle.PLAIN && Tag.NULL.equals(scalar.getTag())
                && scalar.getAnchor().isEmpty();
    }

    private void appendFooter(Section section, CommentLine line, int blankLines,
                              ParseContext context) {
        CommentLayout layout = section.config().getCommentLayout();
        if (layout == null) return;
        String lineText = text(line);
        if (section.config() == context.rootConfig) {
            // the footer of the root is the end of the document: it is applied at the end, once.
            // The blank lines before its first block are counted, the ones between its blocks are
            // an empty line of its text: nothing follows it to carry them (data-model § 5)
            if (context.rootFooter.isEmpty()) {
                context.rootFooterBlankLines = blankLines;
            } else {
                for (int i = 0; i < blankLines; i++) {
                    context.rootFooter.add("");
                }
            }
            context.rootFooter.add(lineText);
            return;
        }
        context.footers.computeIfAbsent(section.config(), config -> new ArrayList<>())
                .add(lineText);
        if (blankLines > 0)
            layout.setBlankLinesBeforeFooter(blankLines);
    }

    /**
     * Reads a document that holds nothing but comments: the first block is the header of the file
     * when a blank line separates it from the rest, and the rest is the footer of the root, the end
     * of the document. Without a blank line, the whole block is that footer, as in TOML.
     *
     * @param rootNode    the composed root node, which carries the comments
     * @param config      the configuration to fill
     * @param parsingMode how to put the header and the footer
     */
    private void parseCommentOnlyDocument(Node rootNode, CommentedConfig config,
                                          ParsingMode parsingMode) {
        List<String> lines = new ArrayList<>(); // a null stands for a blank line
        for (CommentLine line : rootNode.getBlockComments()) {
            lines.add(line.getCommentType() == CommentType.BLANK_LINE ? null : text(line));
        }
        int start = 0;
        while (start < lines.size() && lines.get(start) == null) start++;
        int separator = start;
        while (separator < lines.size() && lines.get(separator) != null) separator++;

        List<String> header = new ArrayList<>();
        int footerBlankLines;
        List<String> footer = new ArrayList<>();
        if (separator == start || separator == lines.size()) {
            // no blank line after the first block, or no block at all: the lines are the footer
            footerBlankLines = start;
            addFooterLines(footer, lines, start);
        } else {
            header.addAll(lines.subList(start, separator));
            int footerStart = separator;
            while (footerStart < lines.size() && lines.get(footerStart) == null) footerStart++;
            // the blank line after the header is the one the writer writes with it, as in TOML
            // (data-model § 4, rule 1): the footer counts the ones below it
            footerBlankLines = footerStart - separator - 1;
            addFooterLines(footer, lines, footerStart);
        }
        parsingMode.putHeaderComment(config, header.isEmpty() ? null : String.join("\n", header));
        parsingMode.putFooterComment(config,
                footer.isEmpty() ? null : String.join("\n", footer), footerBlankLines);
    }

    /**
     * Adds the lines of a footer, a blank line of the document becoming an empty line of its text.
     *
     * @param footer the lines of the footer so far
     * @param lines  the lines of the document, a {@code null} standing for a blank line
     * @param from   the index of the first line to add
     */
    private static void addFooterLines(List<String> footer, List<String> lines, int from) {
        for (int i = from; i < lines.size(); i++) {
            String line = lines.get(i);
            footer.add(line == null ? "" : line);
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

        // the blank line itself isn't part of any comment, and the writer writes it after the
        // header: the blank lines below it are the ones of the first entry
        firstKeyNode.setBlockComments(
                new ArrayList<>(blockComments.subList(separator + 1, blockComments.size())));

        // a header made only of empty comment lines is dropped, like the TOML parser does
        String header = text(blockComments.subList(start, separator));
        parsingMode.putHeaderComment(config, header == null || header.isBlank() ? null : header);
    }

    /**
     * Extracts the comment text from the comment lines of a node.
     *
     * @return the lines of the comment, separated by a line break, or {@code null} if there is none
     */
    private static String text(List<CommentLine> lines) {
        if (lines == null || lines.isEmpty()) return null;

        StringBuilder commentBuilder = new StringBuilder();
        boolean hasLine = false;
        for (CommentLine line : lines) {
            if (line.getCommentType() == CommentType.BLANK_LINE) continue;
            if (hasLine)
                commentBuilder.append('\n');
            commentBuilder.append(text(line));
            hasLine = true;
        }
        return hasLine ? commentBuilder.toString() : null;
    }

    /**
     * The first line of an end of line comment. SnakeYAML Engine reads a comment line aligned with
     * an end of line comment as its continuation, but an end of line comment has one line: the
     * lines that continue it go to a block position, see {@link #continuation}.
     *
     * @return the text of the first line, or {@code null} if there is none
     */
    private static String firstLine(List<CommentLine> lines) {
        if (lines == null) return null;
        for (CommentLine line : lines) {
            if (line.getCommentType() != CommentType.BLANK_LINE) return text(line);
        }
        return null;
    }

    /**
     * The lines that continue an end of line comment, below its first line.
     *
     * @return the lines, separated by a line break, or {@code null} if there is none
     */
    private static String continuation(List<CommentLine> lines) {
        if (lines == null) return null;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).getCommentType() != CommentType.BLANK_LINE) {
                return text(lines.subList(i + 1, lines.size()));
            }
        }
        return null;
    }

    /**
     * Joins two comments, the first above the second.
     *
     * @return the lines of both, or the one that is not null or empty, or {@code null}
     */
    private static String join(String first, String second) {
        if (first == null || first.isEmpty()) {
            return second == null || second.isEmpty() ? null : second;
        }
        if (second == null || second.isEmpty()) return first;
        return first + "\n" + second;
    }

    /**
     * Extracts the text of a comment line: the single space that may follow the marker is removed,
     * and the rest is kept as it is, trailing spaces excepted. The engine scans the line without its
     * marker.
     */
    private static String text(CommentLine line) {
        String text = line.getValue();
        if (text.startsWith(" "))
            text = text.substring(1);
        int end = text.length();
        while (end > 0 && (text.charAt(end - 1) == ' ' || text.charAt(end - 1) == '\t'))
            end--;
        return text.substring(0, end);
    }

    /**
     * Parses a value node, handling different node types.
     *
     * @param item whether the node is an item of a list
     */
    private Object parseNodeValue(Node valueNode, CommentedConfig parentConfig, List<String> path,
                                  List<Section> sections, boolean item, ParseContext context) {
        if (valueNode instanceof MappingNode mappingNode) {
            CommentedConfig subConfig = parentConfig.createSubConfig();
            parseMapping(mappingNode, subConfig, Collections.emptyList(), ParsingMode.MERGE,
                    sections, context);
            return subConfig;
        } else if (valueNode instanceof SequenceNode sequenceNode) {
            List<Object> list = new ArrayList<>();
            List<Section> previousItemSections = List.of();
            for (Node itemNode : sequenceNode.getValue()) {
                if (itemNode instanceof ScalarNode) {
                    readFootersAbove(itemNode, previousItemSections,
                            item ? column(itemNode) - 1 : column(itemNode), context);
                } else if (itemNode instanceof SequenceNode) {
                    Node first = itemNode;
                    while (first instanceof SequenceNode inner && !inner.getValue().isEmpty()) {
                        first = inner.getValue().get(0);
                    }
                    if (first instanceof ScalarNode) {
                        // the engine moves the list below the "- " of the item: in a list inside
                        // a list, a line after it at any column closes a section; in a list of a
                        // key, it is the comment of the item, and only the lines above the "- "
                        // close one
                        readFootersAbove(first, previousItemSections,
                                item ? -1 : Integer.MAX_VALUE, context);
                    }
                }
                int opened = sections.size();
                list.add(parseNodeValue(itemNode, parentConfig, path, sections, true, context));
                previousItemSections = new ArrayList<>(sections.subList(opened, sections.size()));
            }
            return list;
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
        try {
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
        } catch (NumberFormatException e) {
            // a number Java does not parse, ".nan", ".inf" or one too big for a long, as the
            // engine dumps them: the engine builds it, as on the path without comments
            return new StandardConstructor(loadSettings)
                    .constructSingleDocument(Optional.of(value));
        }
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

    /**
     * Finds the column of the keys of a block mapping: the one of the "?" of its first key when it
     * is not a simple key, whose node starts after the "? ", the one of that key otherwise. The
     * "?" is on the line of the key, or alone on the line above it. The mapping itself starts at
     * its tag or its anchor when it has one, which says nothing of the column of its keys.
     *
     * @return the column, or -1 when the engine gives no position for the key
     */
    private static int keyColumn(Node firstKey, ParseContext context) {
        Mark keyMark = firstKey.getStartMark().orElse(null);
        if (keyMark == null) return -1;
        int keyColumn = keyMark.getColumn();
        int[] onItsLine = context.questionMarks.get(keyMark.getLine());
        if (onItsLine != null && onItsLine[0] < keyColumn) {
            return onItsLine[0];
        }
        // a key on the line of the ": " of a key above is the value of that key, not its text
        int[] above = context.valueLines.get(keyMark.getLine()) ? null
                : context.questionMarks.get(keyMark.getLine() - 1);
        if (above != null && above[1] == 1 && above[0] < keyColumn) {
            return above[0];
        }
        return keyColumn;
    }

    /**
     * @return the column of a node, or -1 when the engine gives no position for it
     */
    private static int column(Node node) {
        return node.getStartMark().map(Mark::getColumn).orElse(-1);
    }

    /**
     * @return the column of a comment line, or -1 when the engine gives no position for it
     */
    private static int column(CommentLine line) {
        return line.getStartMark().map(Mark::getColumn).orElse(-1);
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
