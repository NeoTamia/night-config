package re.neotamia.nightconfig.toml;

import re.neotamia.nightconfig.core.CommentPosition;
import re.neotamia.nightconfig.core.CommentTarget;
import re.neotamia.nightconfig.core.UnmodifiableCommentLayout;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.io.*;
import re.neotamia.nightconfig.core.utils.StringUtils;

import java.io.Writer;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * @author TheElectronWill
 */
public final class TomlWriter implements ConfigWriter {
	// --- Writer's settings ---
	private boolean lenientBareKeys = false;
	private Predicate<UnmodifiableConfig> writeTableInlinePredicate = UnmodifiableConfig::isEmpty;
	private Predicate<String> writeStringLiteralPredicate = str -> false;
	private Predicate<String> writeStringMultilinePredicate = str -> {
		int i0 = str.indexOf('\n'); // index of first newline
		int i1 = str.indexOf('\n', i0+1);
		int i2 = str.indexOf('\n', i1+1);
		int cr = str.indexOf('\r');
		return cr == -1 // no \r (it causes problem with splitLines and tests)
			&& ((i0 >= 0 && i1 > 0 && i2 > 0) // at least 3 newlines
			|| (i0 > 0 && i0 < str.length()-1)); // at least one newline in the middle
	};
	private Predicate<List<?>> indentArrayElementsPredicate = elem -> false;
	private char[] indent = IndentStyle.TABS.chars;
	private char[] newline = NewlineStyle.system().chars;
	private boolean hideRedundantLevels = true;

	// state
	private int currentIndentLevel;
	private boolean written;

	// --- Writer's methods ---
	@Override
	public void write(UnmodifiableConfig config, Writer writer) {
		currentIndentLevel = -1;//-1 to make the root entries not indented
		written = false;
		CharacterOutput output = new TailOutput(new WriterOutput(writer));
		TableWriter.writeTopLevel(config, new ArrayList<>(), output, this);
	}

	/**
	 * An output that remembers the end of what it wrote, so that the writer knows how many blank
	 * lines end the output before it writes the ones a header asks for.
	 */
	private static final class TailOutput implements CharacterOutput {
		/** How many characters of the end of the output are kept: enough for a few blank lines. */
		private static final int TAIL_LENGTH = 64;
		private final CharacterOutput delegate;
		private final StringBuilder tail = new StringBuilder();

		TailOutput(CharacterOutput delegate) {
			this.delegate = delegate;
		}

		private void remember(char c) {
			tail.append(c);
			if (tail.length() > 2 * TAIL_LENGTH) {
				tail.delete(0, tail.length() - TAIL_LENGTH);
			}
		}

		@Override
		public void write(char c) {
			delegate.write(c);
			remember(c);
		}

		@Override
		public void write(char[] chars, int offset, int length) {
			delegate.write(chars, offset, length);
			for (int i = offset; i < offset + length; i++) {
				remember(chars[i]);
			}
		}

		@Override
		public void write(String s, int offset, int length) {
			delegate.write(s, offset, length);
			for (int i = offset; i < offset + length; i++) {
				remember(s.charAt(i));
			}
		}

		/**
		 * @return the number of blank lines that end the output, which ends with a newline
		 */
		int blankLines(char[] newline) {
			String end = new String(newline);
			int newlines = 0;
			int index = tail.length();
			while (index >= end.length()
					&& tail.substring(index - end.length(), index).equals(end)) {
				newlines++;
				index -= end.length();
			}
			return Math.max(0, newlines - 1);
		}
	}

	// --- Getters/setters for the settings ---
	/**
	 * Gets the "hide redundant levels" policy. It is enabled by default.
	 * <p>
	 * If set to false, a possible output would be:
	 * <pre>
	 * {@literal
	 * [table]
	 * [table.sub]
	 * [table.sub.nested]
	 * value = 1
	 * }
	 * </pre>
	 * <p>
	 * If set to true, the same config will be written as:
	 * <pre>
	 * {@literal
	 * [table.sub.nested]
	 * value = 1
	 * }
	 * </pre>
	 * @return true if this writer hides the redundant intermediate levels.
	 */
	public boolean isHidingRedundantLevels() {
		return hideRedundantLevels;
	}

	/**
	 * Sets whether redundant intermediate levels should be hidden or written to the TOML output.
	 * @param hideRedundantLevels true to hide, false to write
	 * @see #isHidingRedundantLevels()
	 */
	public void setHideRedundantLevels(boolean hideRedundantLevels) {
		this.hideRedundantLevels = hideRedundantLevels;
	}

	/**
	 * @see #isHidingRedundantLevels()
	 * @return true to hide, false to write
	 */
	public boolean isOmitIntermediateLevels() {
		return hideRedundantLevels;
	}

	/**
	 * @see #setHideRedundantLevels(boolean)
	 * @param omitIntermediateLevels true to hide, false to write
	 */
	public void setOmitIntermediateLevels(boolean omitIntermediateLevels) {
		setHideRedundantLevels(omitIntermediateLevels);
	}

	public boolean isLenientWithBareKeys() {
		return lenientBareKeys;
	}

	public void setLenientWithBareKeys(boolean lenientBareKeys) {
		this.lenientBareKeys = lenientBareKeys;
	}

	public void setWriteTableInlinePredicate(Predicate<UnmodifiableConfig> predicate) {
		this.writeTableInlinePredicate = predicate;
	}

	public void setWriteStringLiteralPredicate(Predicate<String> predicate) {
		this.writeStringLiteralPredicate = predicate;
	}

	public void setWriteStringMultilinePredicate(Predicate<String> predicate) {
		this.writeStringMultilinePredicate = predicate;
	}

	public void setIndentArrayElementsPredicate(Predicate<List<?>> predicate) {
		this.indentArrayElementsPredicate = predicate;
	}

	/**
	 * Changes the indentation style using a predefined style.
	 * For example, to indent with four spaces, call {@code setIndent(IndentStyle.SPACES_4)}.
	 *
	 * @param indentStyle style to use
	 */
	public void setIndent(IndentStyle indentStyle) {
		this.indent = indentStyle.chars;
	}

	/**
	 * Changes the indentation style using a custom string.
	 * For example, to indent with tabs, call {@code setIndent("\t")}.
	 *
	 * @param indentString content of one indentation
	 */
	public void setIndent(String indentString) {
		this.indent = indentString.toCharArray();
	}

	public void setNewline(NewlineStyle newlineStyle) {
		this.newline = newlineStyle.chars;
	}

	/**
	 * Changes the string to write for newlines.
	 * By default, the system's line separator is used.
	 *
	 * @param newlineString content of one newline
	 */
	public void setNewline(String newlineString) {
		this.newline = newlineString.toCharArray();
	}

	// --- Methods used by the writing classes ---
	void increaseIndentLevel() {
		currentIndentLevel++;
	}

	void decreaseIndentLevel() {
		currentIndentLevel--;
	}

	void writeIndent(CharacterOutput output) {
		for (int i = 0; i < currentIndentLevel; i++) {
			output.write(indent);
		}
	}

	void writeNewline(CharacterOutput output) {
		output.write(newline);
		written = true;
	}

	/**
	 * Tells how many blank lines end what was written so far.
	 *
	 * @param output the output written to
	 * @return the number of blank lines at the end of the output
	 */
	int blankLinesWritten(CharacterOutput output) {
		return output instanceof TailOutput tail ? tail.blankLines(newline) : 0;
	}

	/**
	 * Writes the given number of blank lines, and nothing before the first line of the output.
	 *
	 * @param count  the number of blank lines to write
	 * @param output the output to write to
	 */
	void writeBlankLines(int count, CharacterOutput output) {
		if (!written) return;
		for (int i = 0; i < count; i++) {
			writeNewline(output);
		}
	}

	/**
	 * Writes the comments of the end of the line of an entry: TOML has one place for the comment of
	 * the key and the one of the value, they are written one after the other.
	 *
	 * @param layout the layout that holds them, possibly null
	 * @param key    the key of the entry
	 * @param output the output to write to
	 */
	void writeEndOfLineComment(UnmodifiableCommentLayout layout, String key, CharacterOutput output) {
		if (layout == null) return;
		writeEndOfLineComment(layout.getComment(key, CommentTarget.KEY, CommentPosition.INLINE), output);
		writeEndOfLineComment(layout.getComment(key, CommentTarget.VALUE, CommentPosition.INLINE),
				output);
	}

	/**
	 * Writes a comment at the end of the current line, after the marker and a space.
	 *
	 * @param comment the text of the comment, possibly null or empty
	 * @param output  the output to write to
	 */
	void writeEndOfLineComment(String comment, CharacterOutput output) {
		if (comment == null || comment.isEmpty()) return;
		output.write(' ');
		writeComment(comment, output);
	}

	/**
	 * Writes the marker of a comment and its text, after the space that follows the marker. An empty
	 * line of a comment is the bare marker: the format has no trailing space.
	 *
	 * @param comment the text of the comment, not null
	 * @param output  the output to write to
	 */
	private void writeComment(String comment, CharacterOutput output) {
		output.write('#');
		if (!comment.isEmpty()) {
			output.write(' ');
			output.write(comment);
		}
	}

	void writeIndentedComment(String commentString, CharacterOutput output) {
		if (commentString == null || commentString.isEmpty()) return;
		List<String> comments = StringUtils.splitLines(commentString);
		for (String comment : comments) {
			writeIndent(output);
			writeComment(comment, output);
			output.write(newline);
		}
	}

	void writeIndentedKey(String key, CharacterOutput output) {
		writeIndent(output);
		writeKey(key, output);
	}

	void writeKey(String key, CharacterOutput output) {
		if (Toml.isValidBareKey(key, lenientBareKeys)) {
			output.write(key);
		} else if (writeStringLiteralPredicate.test(key)) {
			StringWriter.writeLiteral(key, output);
		} else {
			StringWriter.writeBasic(key, output);
		}
	}

	boolean writesInline(UnmodifiableConfig config) {
		return writeTableInlinePredicate.test(config);
	}

	boolean writesLiteral(String string) {
		return writeStringLiteralPredicate.test(string);
	}

	boolean writesMultiline(String string) {
		return writeStringMultilinePredicate.test(string);
	}

	boolean writesIndented(List<?> list) {
		return indentArrayElementsPredicate.test(list);
	}
}
