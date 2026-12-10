package re.neotamia.nightconfig.yaml;

import org.snakeyaml.engine.v2.comments.CommentType;
import org.snakeyaml.engine.v2.emitter.Emitter;
import org.snakeyaml.engine.v2.events.CommentEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Translates the comment layout of a configuration into the comment events of SnakeYAML Engine.
 * <p>
 * The engine writes a block comment at the indentation of the node that follows it, and an end of
 * line comment on the line it is emitted from. Every position of the layout is therefore written
 * where the engine can put it, and falls back to a block comment just above when it cannot: an end of
 * line comment on a value the writer does not write on its own line becomes block lines.
 *
 * @author NeoTamia
 */
final class YamlCommentEvents {
    /**
     * The text of the comment line that ends the blank lines written at the end of a section, see
     * {@link #blankLinesAtTheEnd}. YAML refuses this character in a document, so no comment of a
     * configuration that can be read back holds it.
     */
    static final char END_OF_BLANK_LINES = '\u0000';

    /** The separator of the lines of a comment that spans several lines. */
    private static final String LINE_SEPARATOR = "\n";

    private YamlCommentEvents() {
    }

    /**
     * Splits a comment into the lines that are written for it.
     *
     * @param comment the comment, possibly null or empty
     * @return the lines of the comment, an empty line standing for a line without text
     */
    static List<String> lines(String comment) {
        List<String> lines = new ArrayList<>();
        if (comment == null || comment.isEmpty()) return lines;
        int start = 0;
        int index = comment.indexOf(LINE_SEPARATOR);
        while (index >= 0) {
            lines.add(comment.substring(start, index));
            start = index + LINE_SEPARATOR.length();
            index = comment.indexOf(LINE_SEPARATOR, start);
        }
        lines.add(comment.substring(start));
        return lines;
    }

    /**
     * Appends the lines of a comment to a list of block lines. A null or empty comment adds
     * nothing.
     *
     * @param target  the lines collected so far
     * @param comment the comment to append
     */
    static void collect(List<String> target, String comment) {
        target.addAll(lines(comment));
    }

    /**
     * Emits one block comment event per line of the given text, so that each line lands on its own
     * line of the document, above the node that follows.
     *
     * @param emitter the emitter to feed
     * @param comment the comment, possibly null or empty
     */
    static void block(Emitter emitter, String comment) {
        block(emitter, lines(comment));
    }

    /**
     * Emits one block comment event per given line.
     *
     * @param emitter the emitter to feed
     * @param lines   the lines to write, an empty line standing for a line without text
     */
    static void block(Emitter emitter, List<String> lines) {
        for (String line : lines) {
            emitter.emit(comment(CommentType.BLOCK, value(line)));
        }
    }

    /**
     * The text of a block of comments, written where no comment event can go: the header of the file,
     * which comes before the marker that opens the document, and the comments of a document that
     * holds no entry.
     *
     * @param comment the comment, possibly null or empty
     * @return the lines of the comment, each one with its marker, and no line break at the end
     */
    static String blockText(String comment) {
        StringBuilder text = new StringBuilder();
        for (String line : lines(comment)) {
            if (!text.isEmpty()) {
                text.append('\n');
            }
            text.append('#');
            if (!line.isEmpty()) {
                text.append(' ').append(line);
            }
        }
        return text.toString();
    }

    /**
     * The text of the header of a file: the block of comments, then the blank line that separates it
     * from what comes next.
     *
     * @param header the header, possibly null or empty
     * @return the lines of the header, each one with its marker, then a blank line
     */
    static String headerText(String header) {
        return blockText(header) + "\n\n";
    }

    /**
     * Emits an end of line comment. The layout refuses a line break in this position, so the comment
     * has one line: it goes on the line it belongs to.
     *
     * @param emitter the emitter to feed
     * @param comment the comment, possibly null or empty
     */
    static void inline(Emitter emitter, String comment) {
        List<String> lines = lines(comment);
        if (lines.isEmpty()) return;
        emitter.emit(comment(CommentType.IN_LINE, value(lines.get(0))));
    }

    /**
     * Emits the given number of blank line events.
     *
     * @param emitter the emitter to feed
     * @param count   the number of blank lines to write, 0 or less writes none
     */
    static void blankLines(Emitter emitter, int count) {
        for (int i = 0; i < count; i++) {
            emitter.emit(comment(CommentType.BLANK_LINE, ""));
        }
    }

    /**
     * Emits the given number of blank line events at the end of a section that the engine follows
     * with a line less indented, the "- " of the next item of a list. The engine writes the
     * indentation of the section after a blank line, then breaks that line again before the less
     * indented one: the last blank line would be written twice. A comment line that holds only
     * {@link #END_OF_BLANK_LINES} ends them, and the stream of the writer drops it.
     *
     * @param emitter the emitter to feed
     * @param count   the number of blank lines to write, 0 or less writes none
     */
    static void blankLinesAtTheEnd(Emitter emitter, int count) {
        if (count <= 0) return;
        blankLines(emitter, count);
        emitter.emit(comment(CommentType.BLOCK, String.valueOf(END_OF_BLANK_LINES)));
    }

    /**
     * @param line one line of a comment
     * @return the text the engine expects after the marker: a space, then the line, which is what
     * it reads back; a line without text is written as a bare marker
     */
    private static String value(String line) {
        return line.isEmpty() ? "" : " " + line;
    }

    private static CommentEvent comment(CommentType type, String text) {
        return new CommentEvent(type, text, Optional.empty(), Optional.empty());
    }
}
