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
 * where the engine can put it, and falls back to a block comment just above when it cannot:
 * an end of line comment on several lines, or an end of line comment on a value the writer does not
 * write on its own line, becomes block lines.
 *
 * @author NeoTamia
 */
final class YamlCommentEvents {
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
     * Emits an end of line comment. A comment on several lines cannot be written on the line it
     * belongs to: it is written as block lines just above, which is where the reference
     * implementation puts it too, and nothing is lost.
     *
     * @param emitter the emitter to feed
     * @param comment the comment, possibly null or empty
     */
    static void inline(Emitter emitter, String comment) {
        List<String> lines = lines(comment);
        if (lines.isEmpty()) return;
        if (lines.size() > 1) {
            block(emitter, lines);
            return;
        }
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
