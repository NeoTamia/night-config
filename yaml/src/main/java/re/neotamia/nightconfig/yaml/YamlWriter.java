package re.neotamia.nightconfig.yaml;

import re.neotamia.nightconfig.core.CommentPosition;
import re.neotamia.nightconfig.core.CommentTarget;
import re.neotamia.nightconfig.core.UnmodifiableCommentLayout;
import re.neotamia.nightconfig.core.UnmodifiableCommentedConfig;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.UnmodifiableListComments;
import re.neotamia.nightconfig.core.concurrent.StampedConfig;
import re.neotamia.nightconfig.core.io.ConfigWriter;
import re.neotamia.nightconfig.core.io.WritingException;
import re.neotamia.nightconfig.core.utils.TransformingList;
import re.neotamia.nightconfig.core.utils.TransformingMap;
import org.snakeyaml.engine.v2.api.Dump;
import org.snakeyaml.engine.v2.api.DumpSettings;
import org.snakeyaml.engine.v2.api.StreamDataWriter;
import org.snakeyaml.engine.v2.comments.CommentLine;
import org.snakeyaml.engine.v2.comments.CommentType;
import org.snakeyaml.engine.v2.common.FlowStyle;
import org.snakeyaml.engine.v2.common.ScalarStyle;
import org.snakeyaml.engine.v2.emitter.Emitter;
import org.snakeyaml.engine.v2.events.DocumentEndEvent;
import org.snakeyaml.engine.v2.events.DocumentStartEvent;
import org.snakeyaml.engine.v2.events.MappingEndEvent;
import org.snakeyaml.engine.v2.events.MappingStartEvent;
import org.snakeyaml.engine.v2.events.ScalarEvent;
import org.snakeyaml.engine.v2.events.SequenceEndEvent;
import org.snakeyaml.engine.v2.events.SequenceStartEvent;
import org.snakeyaml.engine.v2.events.StreamEndEvent;
import org.snakeyaml.engine.v2.events.StreamStartEvent;
import org.snakeyaml.engine.v2.nodes.*;
import org.snakeyaml.engine.v2.api.LoadSettings;
import org.snakeyaml.engine.v2.constructor.StandardConstructor;
import org.snakeyaml.engine.v2.representer.StandardRepresenter;

import java.io.Writer;
import java.lang.reflect.Array;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static re.neotamia.nightconfig.core.NullObject.NULL_OBJECT;
import static re.neotamia.nightconfig.yaml.YamlFormat.DUMP_SETTINGS;

/**
 * A YAML writer that uses the SnakeYaml Engine V2 library.
 * <p>
 * A writer built from {@link DumpSettings} produces the events itself and feeds the emitter of the
 * engine: the comments of the layout are written at the place of the format that holds them, the
 * footers of the sections are indented like their keys, and the comments of the items of a list
 * stay on their item. A writer built from a {@link Dump} writes the node graph of the
 * configuration, the way the engine does, because a {@code Dump} does not expose its settings.
 *
 * @author TheElectronWill
 */
public final class YamlWriter implements ConfigWriter {
    /**
     * The writer that produces the events, or {@code null} when this writer only dumps node graphs.
     */
    private final DumpSettings settings;
    private final Dump yaml;
    /** The length of the short form of the tag of a key, "!!str". */
    private static final int STR_TAG_LENGTH = "!!str".length();

    public YamlWriter() {
        this(DUMP_SETTINGS);
    }

    /**
     * Creates a writer that dumps a node graph, as the engine does. The comments of the layout are
     * not written by this writer: how the engine lays them out depends on settings a {@link Dump}
     * does not expose. Use {@link #YamlWriter(DumpSettings)} to write them.
     *
     * @param yaml the engine's dump to use
     */
    public YamlWriter(Dump yaml) {
        this.yaml = yaml;
        this.settings = null;
    }

    /**
     * Creates a writer that produces the events itself, so that it can write the comment layout.
     *
     * @param settings the settings of the dump, and of the events
     */
    public YamlWriter(DumpSettings settings) {
        this.yaml = new Dump(settings);
        this.settings = settings;
    }

    /**
     * The state one write keeps: whether the document it produces has content already, a header or
     * an entry, and the comment lines that follow the last value written. Every call builds its
     * own, so one writer can serve several threads.
     */
    private static final class WriteContext {
        private boolean documentHasContent;
        /**
         * The lines after the last value written, which wait for what follows it: they are written
         * below the blank lines of the next entry, of the footer, or above the next item. Written
         * above those blank lines, they would be read back as the comment of what follows with a
         * blank line below it, and the second write would move the blank line.
         */
        private List<String> linesAfterTheValue = new ArrayList<>();
        /**
         * Whether the last node written is a block scalar: the engine reads a blank line below it
         * as the end of the block, not as a blank line of the document, and a block that keeps its
         * last line breaks, "|+", would take it as one more. No blank line is written there.
         */
        private boolean afterABlock;
        /**
         * Whether the next entry is the first one of a section whose key is not a simple key, "?
         * key" then ": value": the engine writes that section on the line of the ":".
         */
        private boolean afterAComplexKey;
        /** The length of the key of the section whose first entry is written next. */
        private int sectionKeyLength;
        /** Represents the values the writer does not know, built on the first one. */
        private StandardRepresenter representer;
        /** Reads a represented value back, as the parser would, built on the first one. */
        private StandardConstructor constructor;

        /** Adds the lines of a comment that follows the value just written. */
        void after(String comment) {
            YamlCommentEvents.collect(linesAfterTheValue, comment);
        }

        /** @return the lines after the last value, which the caller writes now */
        List<String> takeLinesAfterTheValue() {
            List<String> lines = linesAfterTheValue;
            linesAfterTheValue = new ArrayList<>();
            return lines;
        }
    }

    @Override
    public void write(UnmodifiableConfig config, Writer writer) {
        if (config instanceof StampedConfig stampedConfig) {
            // StampedConfig does not support valueMap(), use the accumulator
            config = stampedConfig.newAccumulatorCopy();
        }
        StreamDataWriter streamWriter = new StreamWriter(writer);
        if (settings == null || !settings.getDumpComments() || settings.isCanonical()
                || !(config instanceof UnmodifiableCommentedConfig)) {
            // the emitter of the engine drops every comment event when the dump writes no comment:
            // the node path keeps the header of the file, which the settings of the format do not
            // take away. A configuration without comments is dumped by the engine, as it always
            // was. A canonical dump has no place for an end of line comment nor a blank line: it
            // writes the node graph too, as origin/dev did
            writeNodes(config, writer, streamWriter);
        } else {
            writeEvents((UnmodifiableCommentedConfig) config, streamWriter);
        }
    }

    /**
     * Writes the node graph of the configuration, with the comments the engine reads from the nodes
     * it is given.
     */
    private void writeNodes(UnmodifiableConfig config, Writer writer,
                            StreamDataWriter streamWriter) {
        if (config instanceof UnmodifiableCommentedConfig commentedConfig) {
            // create yaml nodes with comments
            try {
                if (commentedConfig.getHeaderComment() != null
                        && !commentedConfig.getHeaderComment().trim().isEmpty())
                    writer.write(processHeaderComment(commentedConfig.getHeaderComment()));
                Node rootNode = createNodeWithComments(commentedConfig);
                yaml.dumpNode(rootNode, streamWriter);
                return; // Don't fall through to regular dump
            } catch (Exception e) {
                throw new WritingException("YAML writing with comments failed", e);
            }
        }

        try {
            Map<String, Object> unwrappedMap = unwrap(config);
            // Use StreamDataWriter to wrap the Writer for SnakeYaml Engine V2
            yaml.dump(unwrappedMap, streamWriter);
        } catch (Exception e) {
            throw new WritingException("YAML writing failed", e);
        }
    }

    /**
     * Writes the configuration and its comments as a stream of events, which is what lets the
     * writer put every comment where the format can hold it.
     */
    private void writeEvents(UnmodifiableCommentedConfig commentedConfig,
                             StreamDataWriter streamWriter) {
        try {
            WriteContext context = new WriteContext();
            Emitter emitter = new Emitter(settings, streamWriter);
            emitter.emit(new StreamStartEvent());
            String header = commentedConfig.getHeaderComment();
            boolean hasHeader = header != null && !header.isBlank();
            if (hasHeader) {
                // the header of the file is written before the marker that opens the document, as a
                // dump of a node graph writes it: the emitter writes the marker with the root node,
                // so a comment event would land below it
                streamWriter.write(YamlCommentEvents.headerText(header));
                context.documentHasContent = true;
            }
            // the directives of the settings, as the serializer of the engine writes them
            emitter.emit(new DocumentStartEvent(settings.isExplicitStart(),
                    settings.getYamlDirective(), settings.getTagDirective()));
            UnmodifiableCommentLayout layout = commentedConfig.getCommentLayout();
            // a configuration that keeps no layout, as a third-party one may, has no position and
            // no footer: it is written like a configuration without any other comment
            String footer = layout == null ? null : layout.getFooterComment();
            if (footer != null && footer.isBlank()) {
                // a footer made only of bare markers is dropped, like such a header
                footer = null;
            }
            int blankLinesBeforeFooter = layout == null ? 0 : layout.getBlankLinesBeforeFooter();
            if (commentedConfig.isEmpty() && (hasHeader || footer != null)) {
                // a document without any entry holds nothing but comments: a mapping has no line to
                // write, and the emitter expects a node, so this writer writes the comments and the
                // markers itself
                // the header writes its own blank line: the footer counts the ones below it
                writeCommentOnlyDocument(streamWriter, footer, blankLinesBeforeFooter);
            } else {
                writeSection(emitter, commentedConfig, null, null, null, context);
                emitter.emit(new DocumentEndEvent(settings.isExplicitEnd()));
                emitter.emit(new StreamEndEvent());
            }
        } catch (Exception e) {
            throw new WritingException("YAML writing with comments failed", e);
        }
    }

    /**
     * Writes a document that holds nothing but comments: its footer, and the markers the settings
     * ask for. The header is written before the marker that opens the document, so the markers are
     * written here too, around the comments.
     *
     * @param writer                 the stream to write to
     * @param footer                 the footer of the root, possibly null
     * @param blankLinesBeforeFooter the blank lines before that footer
     */
    private void writeCommentOnlyDocument(StreamDataWriter writer, String footer,
                                          int blankLinesBeforeFooter) {
        if (settings.isExplicitStart()) {
            writer.write("---\n");
        }
        if (footer != null) {
            for (int i = 0; i < blankLinesBeforeFooter; i++) {
                writer.write("\n");
            }
            writer.write(YamlCommentEvents.blockText(footer));
            writer.write("\n");
        }
        if (settings.isExplicitEnd()) {
            writer.write("...\n");
        }
    }

    /**
     * A section that is an item of a list. The blank lines of its first entry are written by the
     * item above, see {@link #writeItems}. The reader gives the comment lines below its last key to
     * the item that follows, if any: they are written above that item.
     *
     * @param followedByAnItem whether another item of the list follows this one
     * @param blankLinesAtEnd  the blank lines the next item asks for, written last
     */
    private record ListItem(boolean followedByAnItem, int blankLinesAtEnd) {
    }

    /**
     * Writes a section: its entries, then the comment after its last entry.
     *
     * @param emitter     the emitter to feed
     * @param config      the section
     * @param keyInline   the end of line comment of the entry this section is the value of, written
     *                    on the line of the key; {@code null} for the root
     * @param listItem    the place of the section in a list, {@code null} if it is not an item
     */
    private void writeSection(Emitter emitter, UnmodifiableCommentedConfig config, String keyInline,
                              String valueInline, ListItem listItem, WriteContext context) {
        UnmodifiableCommentLayout layout = config.getCommentLayout();
        emitter.emit(new MappingStartEvent(Optional.empty(), Optional.of(Tag.MAP.getValue()), true,
                FlowStyle.BLOCK));
        YamlCommentEvents.inline(emitter, keyInline);
        YamlCommentEvents.inline(emitter, valueInline);
        boolean first = true;
        for (UnmodifiableCommentedConfig.Entry entry : config.entrySet()) {
            writeEntry(emitter, entry, layout, listItem != null && first,
                    first && (keyInline != null || valueInline != null), context);
            first = false;
        }
        // a footer made only of bare markers is dropped, like such a header, with its blank lines
        String footer = layout == null ? null : layout.getFooterComment();
        boolean hasFooter = footer != null && !footer.isBlank();
        if (hasFooter && config.isEmpty()) {
            // an empty section is written as an empty flow mapping, with no line for a footer: it
            // follows the mapping, as the comment after a value does
            context.after(footer);
        } else if (hasFooter && listItem != null && listItem.followedByAnItem()) {
            // the reader gives the lines below the last key of an item to the item that follows
            context.after(footer);
        } else if (hasFooter) {
            if (!context.afterABlock) {
                YamlCommentEvents.blankLines(emitter, layout.getBlankLinesBeforeFooter());
            }
            YamlCommentEvents.block(emitter, context.takeLinesAfterTheValue());
            YamlCommentEvents.block(emitter, footer);
        }
        if (!config.isEmpty()) {
            if (listItem == null) {
                // nothing of this section follows its last value: the lines after it end it. Those
                // of an item of a list go above the next item, where the reader finds them
                YamlCommentEvents.block(emitter, context.takeLinesAfterTheValue());
            } else if (!context.afterABlock) {
                YamlCommentEvents.blankLinesAtTheEnd(emitter, listItem.blankLinesAtEnd());
            }
        }
        emitter.emit(new MappingEndEvent());
    }

    /**
     * The comments of one entry, as the writer places them: the lines above its key, and the
     * positions that stay where they are. A position the engine has no place for is folded above
     * the key, after what is there already, and taken away from its own place.
     */
    private static final class EntryComments {
        private final List<String> aboveTheKey;
        private String keyInline;
        private String valueInline;
        private String afterKey;
        private String beforeValue;
        private final String afterValue;

        /**
         * @param aboveTheKey the lines that go above the key already, before its own comment
         */
        EntryComments(List<String> aboveTheKey, UnmodifiableCommentedConfig.Entry entry,
                      UnmodifiableCommentLayout layout) {
            this.aboveTheKey = aboveTheKey;
            YamlCommentEvents.collect(aboveTheKey, entry.getComment());
            String key = entry.getKey();
            keyInline = layout == null ? null
                    : layout.getComment(key, CommentTarget.KEY, CommentPosition.INLINE);
            valueInline = layout == null ? null
                    : layout.getComment(key, CommentTarget.VALUE, CommentPosition.INLINE);
            afterKey = layout == null ? null
                    : layout.getComment(key, CommentTarget.KEY, CommentPosition.AFTER);
            beforeValue = layout == null ? null
                    : layout.getComment(key, CommentTarget.VALUE, CommentPosition.BEFORE);
            afterValue = layout == null ? null
                    : layout.getComment(key, CommentTarget.VALUE, CommentPosition.AFTER);
        }

        void foldKeyInline() {
            YamlCommentEvents.collect(aboveTheKey, keyInline);
            keyInline = null;
        }

        void foldValueInline() {
            YamlCommentEvents.collect(aboveTheKey, valueInline);
            valueInline = null;
        }

        void foldAfterKey() {
            YamlCommentEvents.collect(aboveTheKey, afterKey);
            afterKey = null;
        }

        void foldBeforeValue() {
            YamlCommentEvents.collect(aboveTheKey, beforeValue);
            beforeValue = null;
        }
    }

    /**
     * Writes one entry: the comments that go above its key, its key, its value, and the comments
     * the format lets it keep around the value.
     *
     * @param firstOfAListItem         whether the entry is the first of an item of a list
     * @param belowAnEndOfLineComment  whether the line above the entry ends with a comment, the one
     *                                 of the key of the section
     */
    private void writeEntry(Emitter emitter, UnmodifiableCommentedConfig.Entry entry,
                            UnmodifiableCommentLayout layout, boolean firstOfAListItem,
                            boolean belowAnEndOfLineComment, WriteContext context) {
        boolean firstOfTheDocument = !context.documentHasContent;
        context.documentHasContent = true;
        boolean afterAComplexKey = context.afterAComplexKey;
        context.afterAComplexKey = false;
        String key = entry.getKey();
        Object value = entry.getValue();
        List<?> list = value instanceof List<?> items ? items : null;
        UnmodifiableListComments itemComments = layout == null ? null : layout.getListComments(key);
        boolean byIndex = list != null && itemComments != null
                && writesItemsByIndex(itemComments, list);

        // the lines after the value of the entry above, below the blank lines of this one
        EntryComments comments = new EntryComments(context.takeLinesAfterTheValue(), entry, layout);
        if (layout != null) {
            foldAboveTheKey(comments, key, value, byIndex ? null : itemComments);
        }
        // no blank line at the top of the document, as in TOML: the header writes its own. The
        // first entry of an item of a list has its blank lines written above the "- " of the item.
        // The engine reads a comment line aligned with the end of line comment above it as its
        // continuation, and fails when a blank line separates them: the comment of the first key
        // of a section can be aligned with the one of the key of the section, and the blank lines
        // between them are not written. That comment is written ": " after the key, the first key
        // of the section one indentation to the right of the key: they can be aligned only when
        // the key is at most that indentation less two code points long (longer when the emitter
        // quotes it, never shorter)
        boolean alignedComment = belowAnEndOfLineComment
                && context.sectionKeyLength + 2 <= settings.getIndent()
                && !comments.aboveTheKey.isEmpty();
        int blankLines = layout == null || firstOfTheDocument || firstOfAListItem
                || context.afterABlock || alignedComment ? 0 : layout.getBlankLinesBefore(key);
        if (afterAComplexKey && (blankLines > 0 || !comments.aboveTheKey.isEmpty())) {
            // the engine writes the first key of the section on the line of the ":" of its
            // parent, and the lines above it there too: a comment line would be read back as the
            // end of line comment of the parent. A line break first puts them on lines of their
            // own, below the ":", where they are read back as those of this entry
            YamlCommentEvents.blankLines(emitter, 1);
        }
        YamlCommentEvents.blankLines(emitter, blankLines);
        YamlCommentEvents.block(emitter, comments.aboveTheKey);
        emitter.emit(scalarEvent(Tag.STR, key, keyStyle(key)));
        context.afterABlock = false;

        if (isSection(value)) {
            // both end of line comments stay on the line of the key: the value has none of its
            // own
            context.afterAComplexKey = !isSimpleKey(key);
            // the engine counts the columns of a line in code points, the quotes of a key included
            context.sectionKeyLength = key.codePointCount(0, key.length())
                    + (keyStyle(key) == ScalarStyle.DOUBLE_QUOTED ? 2 : 0);
            writeSectionValue(emitter, value, comments.keyInline, comments.valueInline, null,
                    context);
            context.afterAComplexKey = false;
        } else if (list != null) {
            // written after the start of the sequence, still on the line of the key: written
            // before it, the engine would indent the items one level too deep
            emitter.emit(new SequenceStartEvent(Optional.empty(),
                    Optional.of(Tag.SEQ.getValue()), true, FlowStyle.BLOCK));
            YamlCommentEvents.inline(emitter, comments.keyInline);
            YamlCommentEvents.inline(emitter, comments.valueInline);
            writeItems(emitter, list, itemComments, byIndex, context);
            emitter.emit(new SequenceEndEvent());
        } else {
            YamlCommentEvents.inline(emitter, comments.keyInline);
            YamlCommentEvents.block(emitter, comments.afterKey);
            YamlCommentEvents.block(emitter, comments.beforeValue);
            writeValue(emitter, value, context);
            YamlCommentEvents.inline(emitter, comments.valueInline);
        }
        context.after(comments.afterValue);
    }

    /**
     * Folds above the key the positions of an entry that the engine has no place for, in the order
     * of the file (data-model § 6 bis).
     *
     * @param itemComments the comments of the items of a list that are not written on their item,
     *                     or {@code null}
     */
    private void foldAboveTheKey(EntryComments comments, String key, Object value,
                                 UnmodifiableListComments itemComments) {
        boolean section = isSection(value);
        boolean list = value instanceof List;
        boolean simpleKey = isSimpleKey(key);
        if ((section || list) && (!simpleKey || isEmptyCollection(value))) {
            // the comments of the line of a collection come before the lines below its key, in the
            // file: they are folded first. An empty collection is written "{}" or "[]", and a key
            // that is not a simple key "? key" then ": value": the engine has no place for an end
            // of line comment on such a line
            comments.foldKeyInline();
            comments.foldValueInline();
        }
        if (section) {
            // a comment line between "section:" and its first key belongs to that key. The reader
            // gives a section no position of its value (FR-005), but one set by code, or read in
            // TOML, is kept: the one before it goes above the key too
            comments.foldAfterKey();
            comments.foldBeforeValue();
        } else if (list) {
            // a comment line before the first "- " belongs to item 0
            comments.foldAfterKey();
            comments.foldBeforeValue();
            collectItemComments(comments.aboveTheKey, itemComments);
        }
        if (!simpleKey) {
            // a key that is empty, too long or on several lines is written "? key" then
            // ": value", with no place for a comment between them nor on their lines
            comments.foldKeyInline();
            comments.foldAfterKey();
            comments.foldBeforeValue();
            comments.foldValueInline();
        } else if (isWrittenAsABlock(value)) {
            // a block scalar ends with its last line: the engine writes a comment emitted after
            // it on a line of its own, which is read back as the comment of what follows
            comments.foldValueInline();
        } else if ((section || list) && comments.keyInline != null
                && comments.valueInline != null) {
            // a collection has one line for both: two end of line comments written one below
            // the other are read back as one comment on two lines, so the one of the value
            // goes above the key
            comments.foldValueInline();
        }
    }

    /**
     * Writes the items of a list, with the comment of each item when the list is the one its
     * comments were read from.
     */
    private void writeItems(Emitter emitter, List<?> list, UnmodifiableListComments comments,
                            boolean byIndex, WriteContext context) {
        for (int index = 0; index < list.size(); index++) {
            Object item = list.get(index);
            boolean scalar = !isSection(item) && !(item instanceof List)
                    && !isWrittenAsABlock(item);
            // a list whose first item opens a section, at any depth: the engine reads a comment
            // line written before it, after its "- ", as the comment of the first key of that
            // section. The lines wait for that section and are written above its first key, where
            // the second write puts them too
            boolean opensASection = leadsToASection(item);
            if (!isEmptyCollection(item) && !opensASection) {
                // the lines after the last value of the item above. An empty collection is written
                // "{}" or "[]", and a comment line emitted before it breaks the indentation: they
                // wait for the item after it
                YamlCommentEvents.block(emitter, context.takeLinesAfterTheValue());
            }
            if (byIndex && opensASection) {
                context.after(comments.getAbove(index));
                context.after(comments.getInline(index));
            } else if (byIndex) {
                YamlCommentEvents.block(emitter, comments.getAbove(index));
                if (!scalar) {
                    // a collection, or a block scalar, has no line of its own for an end of line
                    // comment
                    YamlCommentEvents.block(emitter, comments.getInline(index));
                }
            }
            if (isSection(item)) {
                // the engine writes a comment line emitted before an item after its "- ": the
                // blank lines before the next item are written at the end of this one instead
                boolean followedByAnItem = index + 1 < list.size();
                // the engine reads no blank line before a "- " when the lines end with a lone CR
                boolean blankLinesRead = !"\r".equals(settings.getBestLineBreak());
                ListItem listItem = new ListItem(followedByAnItem,
                        followedByAnItem && blankLinesRead
                                ? blankLinesBeforeItem(list.get(index + 1)) : 0);
                writeSectionValue(emitter, item, null, null, listItem, context);
            } else {
                writeValue(emitter, item, context);
            }
            if (byIndex && scalar) {
                YamlCommentEvents.inline(emitter, comments.getInline(index));
            }
        }
    }

    /**
     * Tells whether an item is a list whose first item, or the first item of that one and so on,
     * is a section with an entry.
     */
    private static boolean leadsToASection(Object item) {
        Object first = item;
        while (first instanceof List<?> items && !items.isEmpty()) {
            first = items.get(0);
        }
        return first != item && isSection(first) && !isEmptyCollection(first);
    }

    /**
     * The blank lines an item of a list asks for before its "- ": those of the first entry of a
     * section, where the reader finds them.
     */
    private static int blankLinesBeforeItem(Object item) {
        if (!(item instanceof UnmodifiableCommentedConfig section) || section.isEmpty()) return 0;
        UnmodifiableCommentLayout layout = section.getCommentLayout();
        return layout == null ? 0
                : layout.getBlankLinesBefore(section.entrySet().iterator().next().getKey());
    }

    /**
     * Collects the comments of the items of a list as block lines, in the order of the file: the
     * comment above an item, then the one at the end of its line.
     */
    private void collectItemComments(List<String> target, UnmodifiableListComments comments) {
        if (comments == null) return;
        for (int index : comments.indices()) {
            YamlCommentEvents.collect(target, comments.getAbove(index));
            YamlCommentEvents.collect(target, comments.getInline(index));
        }
    }

    /**
     * Writes a value, without the comments of an entry: the writer only writes the comments of the
     * layout of a configuration, and the values of a plain map or list have none.
     */
    private void writeValue(Emitter emitter, Object value, WriteContext context) {
        context.afterABlock = false;
        if (value == null || value == NULL_OBJECT) {
            emitter.emit(scalarEvent(Tag.NULL, "null", ScalarStyle.PLAIN));
        } else if (value instanceof UnmodifiableConfig sub) {
            writeSectionValue(emitter, sub, null, null, null, context);
        } else if (value instanceof Map<?, ?> map) {
            writeMap(emitter, map, null, null, context);
        } else if (value instanceof List<?> list) {
            emitter.emit(new SequenceStartEvent(Optional.empty(), Optional.of(Tag.SEQ.getValue()),
                    true, FlowStyle.BLOCK));
            writeItems(emitter, list, null, false, context);
            emitter.emit(new SequenceEndEvent());
        } else if (value instanceof Enum<?> enumValue) {
            emitter.emit(scalarEvent(Tag.STR, enumValue.name(), ScalarStyle.PLAIN));
        } else if (value instanceof String str) {
            // a string on several lines is written as a literal block, or between double quotes
            // when the emitter refuses a block for it: asked for a literal block, the emitter
            // writes the quotes but lays the comments around the value out as for a block
            boolean block = isWrittenAsABlock(str);
            emitter.emit(scalarEvent(Tag.STR, str, block ? ScalarStyle.LITERAL
                    : str.contains("\n") ? ScalarStyle.DOUBLE_QUOTED : ScalarStyle.PLAIN));
            context.afterABlock = block;
        } else if (value instanceof Integer || value instanceof Long || value instanceof Short
                || value instanceof Byte) {
            emitter.emit(scalarEvent(Tag.INT, value.toString(), ScalarStyle.PLAIN));
        } else if (value instanceof Boolean bool) {
            emitter.emit(scalarEvent(Tag.BOOL, bool.toString(), ScalarStyle.PLAIN));
        } else if (value.getClass().isArray()) {
            // an array is a list of its items, each one written as any value
            List<Object> items = new ArrayList<>();
            for (int i = 0; i < Array.getLength(value); i++) {
                items.add(Array.get(value, i));
            }
            writeValue(emitter, items, context);
        } else {
            writeRepresented(emitter, value, context);
        }
    }

    /**
     * Writes a value the writer does not know: a floating point number, a big number, or any other
     * object. The engine represents it when the scalar it builds carries a standard tag and reads
     * back as the value itself, or as a number of the same kind: a floating point number is read as
     * a {@code Double}, an integer as the smallest type that holds it. Any other value is written
     * as its text, as origin/dev wrote it: a tag the parser refuses, {@code !!set}, {@code
     * !!binary} or a Java tag, is never written, nor a value that would come back different, a
     * decimal as a {@code Double} or an atomic number as a floating point one.
     */
    private void writeRepresented(Emitter emitter, Object value, WriteContext context) {
        Node node;
        try {
            if (context.representer == null) {
                context.representer = new StandardRepresenter(settings);
            }
            node = context.representer.represent(value);
        } catch (RuntimeException e) {
            node = null;
        }
        if (node instanceof ScalarNode scalar && isStandardScalarTag(scalar.getTag())
                && readsBackAs(value, readBack(scalar, context))) {
            emitter.emit(scalarEvent(scalar.getTag(), scalar.getValue(), scalar.getScalarStyle()));
        } else {
            emitter.emit(scalarEvent(Tag.STR, String.valueOf(value), ScalarStyle.PLAIN));
        }
    }

    /**
     * Reads a represented scalar back, as the constructor of the engine builds it for the parser.
     *
     * @return the value, or the scalar itself when the engine cannot build it, which matches no
     * value
     */
    private Object readBack(ScalarNode scalar, WriteContext context) {
        try {
            if (context.constructor == null) {
                context.constructor = new StandardConstructor(LoadSettings.builder()
                        .setSchema(settings.getSchema()).build());
            }
            return context.constructor.constructSingleDocument(Optional.of(scalar));
        } catch (RuntimeException e) {
            return scalar;
        }
    }

    private static boolean isStandardScalarTag(Tag tag) {
        return Tag.STR.equals(tag) || Tag.INT.equals(tag) || Tag.FLOAT.equals(tag)
                || Tag.BOOL.equals(tag) || Tag.NULL.equals(tag);
    }

    /**
     * Tells whether a value read back stands for the value written: the same value, or a number of
     * the same kind and the same value.
     */
    private static boolean readsBackAs(Object value, Object read) {
        if (value instanceof Float number) {
            return read instanceof Double readNumber
                    && Float.compare(number, readNumber.floatValue()) == 0;
        }
        if (value instanceof Double number) {
            return read instanceof Double readNumber && Double.compare(number, readNumber) == 0;
        }
        if (value instanceof BigInteger number) {
            return (read instanceof Integer || read instanceof Long || read instanceof BigInteger)
                    && new BigInteger(read.toString()).equals(number);
        }
        return value.equals(read);
    }

    /**
     * Writes a plain map as a block mapping. It carries no comments: it is not a configuration.
     */
    private void writeMap(Emitter emitter, Map<?, ?> map, String keyInline, String valueInline,
                          WriteContext context) {
        emitter.emit(new MappingStartEvent(Optional.empty(), Optional.of(Tag.MAP.getValue()), true,
                FlowStyle.BLOCK));
        YamlCommentEvents.inline(emitter, keyInline);
        YamlCommentEvents.inline(emitter, valueInline);
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            writeValue(emitter, entry.getKey(), context);
            writeValue(emitter, entry.getValue(), context);
        }
        emitter.emit(new MappingEndEvent());
    }

    /**
     * Builds a scalar event whose tag is omitted exactly when the resolver of the schema detects
     * it, which is what the representer of the engine does.
     */
    private ScalarEvent scalarEvent(Tag tag, String value, ScalarStyle style) {
        Tag plainTag = settings.getSchema().getScalarResolver().resolve(value, true);
        Tag defaultTag = settings.getSchema().getScalarResolver().resolve(value, false);
        return new ScalarEvent(Optional.empty(), Optional.of(tag.getValue()),
                new org.snakeyaml.engine.v2.events.ImplicitTuple(tag.equals(plainTag),
                        tag.equals(defaultTag)),
                value, style);
    }

    /**
     * Tells whether the comments of the items are written on their item: the list must be the one
     * they were read from, and no commented item may be an empty collection, which the engine
     * writes "{}" or "[]" with no place for a comment around it.
     */
    private static boolean writesItemsByIndex(UnmodifiableListComments comments, List<?> list) {
        UnmodifiableListComments.ListFingerprint fingerprint = comments.getFingerprint();
        if (fingerprint == null || comments.isEmpty() || !fingerprint.matches(list)) return false;
        for (int index : comments.indices()) {
            if (index >= list.size() || isEmptyCollection(list.get(index))) return false;
        }
        return true;
    }

    /**
     * The style of a key: plain, or between double quotes when it holds a byte order mark, U+FEFF.
     * The engine drops that character at the start of the text, and a plain key that starts with
     * it there would lose it: between quotes, the key is read back whole wherever it is.
     */
    private static ScalarStyle keyStyle(String key) {
        return key.indexOf('\uFEFF') >= 0 ? ScalarStyle.DOUBLE_QUOTED : ScalarStyle.PLAIN;
    }

    /**
     * Tells whether the engine writes a key on the line of its value, "key: value", rather than
     * "? key" then ": value": the key is not empty, has one line, and with its tag it is shorter
     * than the longest simple key of the settings.
     */
    private boolean isSimpleKey(String key) {
        if (key.isEmpty()) return false;
        for (int i = 0; i < key.length(); i++) {
            char c = key.charAt(i);
            if (c == '\n' || c == '\r' || c == '\u0085' || c == '\u2028' || c == '\u2029') {
                return false;
            }
        }
        // the emitter counts the tag of the key, "!!str", with the text of the key
        return key.length() + STR_TAG_LENGTH < settings.getMaxSimpleKeyLength();
    }

    private static boolean isEmptyCollection(Object value) {
        return value instanceof UnmodifiableConfig config ? config.isEmpty()
                : value instanceof Map<?, ?> map ? map.isEmpty()
                : value instanceof List<?> list && list.isEmpty();
    }

    /**
     * Tells whether a value is written as a block scalar, which ends with its last line. A string
     * on several lines is given to the emitter as a literal block, but the emitter writes it
     * between double quotes when its analysis of the text refuses a block. This is the rule of
     * that analysis in SnakeYAML Engine 2.10 ({@code Emitter.analyzeScalar}, {@code allowBlock}):
     * a space at the end of the text or before a line break, or a character other than a line
     * feed and printable ASCII, unless it is a printable unicode character and the settings let
     * the emitter write unicode. A tab and a carriage return are such characters.
     */
    private boolean isWrittenAsABlock(Object value) {
        if (!(value instanceof String str) || !str.contains("\n")) return false;
        if (str.endsWith(" ") || str.contains(" \n")) return false;
        boolean allowUnicode = settings.isUseUnicodeEncoding();
        for (int i = 0; i < str.length(); ) {
            int c = str.codePointAt(i);
            boolean printable = c == '\n' || (0x20 <= c && c <= 0x7E)
                    || (allowUnicode && (c == 0x85 || (0xA0 <= c && c <= 0xD7FF)
                            || (0xE000 <= c && c <= 0xFFFD) || (0x10000 <= c && c <= 0x10FFFF)));
            if (!printable) return false;
            i += Character.charCount(c);
        }
        return true;
    }

    private static boolean isSection(Object value) {
        return value instanceof UnmodifiableConfig || value instanceof Map;
    }

    /**
     * Writes a value that is written as a block mapping: a section of the configuration, or a plain
     * map.
     */
    private void writeSectionValue(Emitter emitter, Object value, String keyInline,
                                   String valueInline, ListItem listItem, WriteContext context) {
        if (value instanceof UnmodifiableCommentedConfig commented) {
            writeSection(emitter, commented, keyInline, valueInline, listItem, context);
        } else if (value instanceof UnmodifiableConfig config) {
            writeSection(emitter, UnmodifiableCommentedConfig.fake(config), keyInline, valueInline,
                    listItem, context);
        } else {
            writeMap(emitter, (Map<?, ?>) value, keyInline, valueInline, context);
        }
    }

    /**
     * A stream that never ends a line with the indentation of a blank comment line: the engine
     * writes the indentation before it knows that the line has no comment, and the format has no
     * trailing space. The spaces of a line that has text are kept.
     */
    private static final class StreamWriter implements StreamDataWriter {
        private final Writer writer;
        private final StringBuilder pending = new StringBuilder();
        private boolean lineHasText;
        /** Whether the pending text ends with a comment marker, which may open the end mark. */
        private boolean markerPending;
        /** Whether the current line is the end mark of blank lines, which is not written. */
        private boolean droppingLine;
        /** Whether a line feed that comes next ends the line that was dropped. */
        private boolean skipLineFeed;

        StreamWriter(Writer writer) {
            this.writer = writer;
        }

        @Override
        public void write(String str) {
            write(str, 0, str.length());
        }

        @Override
        public void write(String str, int off, int len) {
            for (int i = off; i < off + len; i++) {
                char c = str.charAt(i);
                if (skipLineFeed) {
                    skipLineFeed = false;
                    if (c == '\n') continue;
                }
                if (droppingLine) {
                    // the end mark of blank lines, see YamlCommentEvents.blankLinesAtTheEnd: the
                    // line is dropped with its line break
                    if (c == '\n' || c == '\r') {
                        droppingLine = false;
                        skipLineFeed = c == '\r';
                    }
                    continue;
                }
                if (markerPending) {
                    markerPending = false;
                    if (c == YamlCommentEvents.END_OF_BLANK_LINES) {
                        pending.setLength(0);
                        droppingLine = true;
                        continue;
                    }
                    flushPending();
                    lineHasText = true;
                }
                if (c == '#' && !lineHasText) {
                    // held back until the next character tells whether it is the end mark
                    pending.append(c);
                    markerPending = true;
                } else if (c == ' ' || c == '\t') {
                    pending.append(c);
                } else if (c == '\n' || c == '\r') {
                    pending.setLength(0); // a blank line keeps no indentation
                    lineHasText = false;
                    writeChar(c);
                } else {
                    flushPending();
                    lineHasText = true;
                    writeChar(c);
                }
            }
        }

        private void flushPending() {
            for (int i = 0; i < pending.length(); i++) {
                writeChar(pending.charAt(i));
            }
            pending.setLength(0);
        }

        private void writeChar(char c) {
            try {
                writer.write(c);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }

        @Override
        public void flush() {
            if (markerPending) {
                // a marker that nothing followed is text
                markerPending = false;
                flushPending();
            }
            try {
                writer.flush();
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        }
    }

    /**
     * Creates a YAML node with comments from an UnmodifiableCommentedConfig.
     */
    private static Node createNodeWithComments(UnmodifiableCommentedConfig config) {
        List<NodeTuple> tuples = new ArrayList<>();

        for (UnmodifiableCommentedConfig.Entry entry : config.entrySet()) {
            String key = entry.getKey();
            Object value = entry.getValue();
            String comment = entry.getComment();

            // Create key node with comment
            Node keyNode = new ScalarNode(Tag.STR, key, keyStyle(key));

            // Attach comment to key node if present
            if (comment != null && !comment.trim().isEmpty()) {
                List<CommentLine> blockComments = new ArrayList<>();
                // Split multi-line comments and add each line
                String[] commentLines = comment.split("\n");
                for (String commentLine : commentLines) {
                    String trimmedLine = commentLine.trim();
                    // Remove leading # if present, SnakeYAML will add it automatically with proper spacing
                    if (trimmedLine.startsWith("#"))
                        trimmedLine = trimmedLine.substring(1).trim();
                    // Pass comment with leading space for proper formatting
                    blockComments.add(new CommentLine(Optional.empty(), Optional.empty(), " " + trimmedLine, CommentType.BLOCK));
                }
                keyNode.setBlockComments(blockComments);
            }

            // Create value node
            Node valueNode = createValueNode(value);

            tuples.add(new NodeTuple(keyNode, valueNode));
        }

        return new MappingNode(Tag.MAP, tuples, FlowStyle.BLOCK);
    }

    /**
     * Creates a YAML node for a value, handling different types appropriately.
     */
    private static Node createValueNode(Object value) {
        if (value == null || value == NULL_OBJECT) {
            return new ScalarNode(Tag.NULL, "null", ScalarStyle.PLAIN);
        } else if (value instanceof UnmodifiableCommentedConfig commentedConfig) {
            return createNodeWithComments(commentedConfig);
        } else if (value instanceof UnmodifiableConfig config) {
            return createNodeWithComments(UnmodifiableCommentedConfig.fake(config));
        } else if (value instanceof Map<?, ?> map) {
            List<NodeTuple> tuples = new ArrayList<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                Node keyNode = createValueNode(entry.getKey());
                Node valueNode = createValueNode(entry.getValue());
                tuples.add(new NodeTuple(keyNode, valueNode));
            }
            return new MappingNode(Tag.MAP, tuples, FlowStyle.BLOCK);
        } else if (value instanceof List<?> list) {
            List<Node> nodes = new ArrayList<>();
            for (Object item : list) {
                nodes.add(createValueNode(item));
            }
            return new SequenceNode(Tag.SEQ, nodes, FlowStyle.BLOCK);
        } else if (value instanceof Enum<?> enumValue) {
            return new ScalarNode(Tag.STR, enumValue.name(), ScalarStyle.PLAIN);
        } else if (value instanceof String str) {
            // Use literal style for multiline strings
            ScalarStyle style = str.contains("\n") ? ScalarStyle.LITERAL : ScalarStyle.PLAIN;
            return new ScalarNode(Tag.STR, str, style);
        } else if (value instanceof Float || value instanceof Double) {
            return new ScalarNode(Tag.FLOAT, value.toString(), ScalarStyle.PLAIN);
        } else if (value instanceof Integer || value instanceof Long || value instanceof Short || value instanceof Byte) {
            return new ScalarNode(Tag.INT, value.toString(), ScalarStyle.PLAIN);
        } else if (value instanceof Boolean bool) {
            return new ScalarNode(Tag.BOOL, bool.toString(), ScalarStyle.PLAIN);
        }
        return new ScalarNode(Tag.STR, String.valueOf(value), ScalarStyle.PLAIN);
    }

    private static Map<String, Object> unwrap(UnmodifiableConfig config) {
        return new TransformingMap<>(config.valueMap(), YamlWriter::unwrapObject, v -> v, v -> v);
    }

    private static List<Object> unwrapList(List<Object> list) {
        return new TransformingList<>(list, YamlWriter::unwrapObject, v -> v, v -> v);
    }

    private static Map<Object, Object> unwrapMap(Map<Object, Object> map) {
        return new TransformingMap<>(map, YamlWriter::unwrapObject, v -> v, v -> v);
    }

    @SuppressWarnings("unchecked")
    private static Object unwrapObject(Object value) {
        if (value instanceof UnmodifiableConfig unmodifiableConfig)
            return unwrap(unmodifiableConfig);
        if (value instanceof Map)
            return unwrapMap((Map<Object, Object>) value);
        if (value instanceof List)
            return unwrapList((List<Object>) value);
        if (value == NULL_OBJECT)
            return null;
        // Convert enums to their string representation to avoid SnakeYAML Engine tags
        if (value instanceof Enum)
            return ((Enum<?>) value).name();
        return value;
    }
}
