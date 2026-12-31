package re.neotamia.nightconfig.hocon;

import re.neotamia.nightconfig.core.UnmodifiableCommentedConfig;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.io.*;
import re.neotamia.nightconfig.core.utils.FakeUnmodifiableCommentedConfig;
import re.neotamia.nightconfig.core.utils.StringUtils;

import java.io.Writer;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.function.Predicate;

import static re.neotamia.nightconfig.core.NullObject.NULL_OBJECT;

/**
 * A configurable HOCON writer.
 *
 * @author TheElectronWill
 */
public final class HoconWriter implements ConfigWriter {
	// --- Constant char arrays ---
	private static final char[] NULL_CHARS = {'n', 'u', 'l', 'l'};
	private static final char[] TRUE_CHARS = {'t', 'r', 'u', 'e'};
	private static final char[] FALSE_CHARS = {'f', 'a', 'l', 's', 'e'};
	private static final char[] EMPTY_OBJECT = {'{', '}'}, EMPTY_ARRAY = {'[', ']'};

	private static final char[] TO_ESCAPE = {'"', '\n', '\r', '\t', '\\'};
	private static final char[] ESCAPED = {'"', 'n', 'r', 't', '\\'};

	private static final char[] VALUE_SEPARATOR = {',', ' '};
	private static final char[] FORBIDDEN_IN_UNQUOTED = {'$', '"', '{', '}', '[', ']', ':', '=',
														 ',', '+', '#', '`', '^', '?', '!', '@',
														 '*', '&', '\\'};
	private static final char[] HEX_DIGITS = "0123456789abcdef".toCharArray();

	// --- Writer's settings ---
	private Predicate<UnmodifiableConfig> indentObjectElementsPredicate = c -> true;
	private Predicate<Collection<?>> indentArrayElementsPredicate = c -> true;
	private boolean newlineAfterObjectStart;
	private char[] newline = NewlineStyle.system().chars;
	private char[] indent = IndentStyle.TABS.chars;
	private char[] kvSeparator = KeyValueSeparatorStyle.COLON.chars;
	private char[] commentPrefix = CommentStyle.HASH_WITH_SPACE.chars;
	private int currentIndentLevel;

	// --- Writer's methods ---
	@Override
	public void write(UnmodifiableConfig config, Writer writer) {
		currentIndentLevel = -1;
		UnmodifiableCommentedConfig commentedConfig;
		if (config instanceof UnmodifiableCommentedConfig) {
			commentedConfig = (UnmodifiableCommentedConfig)config;
		} else {
			commentedConfig = new FakeUnmodifiableCommentedConfig(config);
		}
		writeObject(commentedConfig, new WriterOutput(writer), true);
	}

	private void writeObject(UnmodifiableCommentedConfig config, CharacterOutput output, boolean root) {
        if (config.getHeaderComment() != null && !config.getHeaderComment().trim().isEmpty())
            output.write(processHeaderComment(config.getHeaderComment()));
		if (config.isEmpty()) {
			output.write(EMPTY_OBJECT);
			return;
		}
		if (!root) {
			output.write('{');// HOCON allows to omit the root braces
			if (newlineAfterObjectStart) {
				output.write(newline);
			}
		}
		final Iterator<? extends UnmodifiableCommentedConfig.Entry> it = config.entrySet().iterator();
		final boolean indentElements = indentObjectElementsPredicate.test(config);
		if (indentElements) {
			if (!root && !newlineAfterObjectStart) {
				// only write newline if there isn't already one
				output.write(newline);
			}
			increaseIndentLevel();
		}
		do {
			final UnmodifiableCommentedConfig.Entry entry = it.next();
			final String key = entry.getKey();
			final Object value = entry.getValue();
			final List<String> comments = StringUtils.splitLines(entry.getComment());
			for (String comment : comments) {
				writeIndent(output);
				output.write(commentPrefix);
				output.write(comment);
				output.write(newline);
			}
			if (indentElements) {
				writeIndent(output);// Indents the line
			}
			writeString(key, true, output);// key
			if (value instanceof UnmodifiableConfig) {
				output.write(' ');
			} else {
				output.write(kvSeparator);
				// HOCON allows to omit the separator if the value is a config
			}
			writeValue(value, output);// value
			if (indentElements) {
				output.write(newline);
			} else {
				output.write(',');
			}
		} while (it.hasNext());
		if (indentElements) {
			decreaseIndentLevel();
			writeIndent(output);
		}
		if (!root) {
			output.write('}');// HOCON allows to omit the root braces
		}
	}

	private void writeValue(Object v, CharacterOutput output) {
		if (v == null || v == NULL_OBJECT) {
			output.write(NULL_CHARS);
		} else if (v instanceof String) {
			writeString(v.toString(), false, output);
		} else if (v instanceof Enum) {
			writeString(((Enum<?>)v).name(), false, output);
		} else if (v instanceof Number) {
			output.write(v.toString());
		} else if (v instanceof UnmodifiableCommentedConfig) {
			writeObject((UnmodifiableCommentedConfig)v, output, false);
		} else if (v instanceof UnmodifiableConfig) {
			writeObject(new FakeUnmodifiableCommentedConfig((UnmodifiableConfig)v), output, false);
		} else if (v instanceof Collection) {
			writeArray((Collection<?>)v, output);
		} else if (v instanceof Boolean) { writeBoolean((boolean)v, output); } else {
			throw new WritingException("Unsupported value type: " + v.getClass());
		}
	}

	private void writeArray(Collection<?> collection, CharacterOutput output) {
		if (collection.isEmpty()) {
			output.write(EMPTY_ARRAY);
			return;
		}
		output.write('[');// Opens the array
		if (newlineAfterObjectStart) {
			output.write(newline);
		}
		final Iterator<?> it = collection.iterator();
		final boolean indentElements = indentArrayElementsPredicate.test(collection);
		if (indentElements) {
			output.write(newline);
			increaseIndentLevel();
		}
		while (true) {
			Object value = it.next();
			if (indentElements) {
				writeIndent(output);
			}
			writeValue(value, output);
			if (it.hasNext()) {
				output.write(VALUE_SEPARATOR);
				if (indentElements) {
					output.write(newline);
				}
			} else {
				if (indentElements) {
					output.write(newline);
				}
				break;// Nothing else to write
			}
		}
		if (indentElements) {
			decreaseIndentLevel();
			writeIndent(output);
		}
		output.write(']');// Closes the array
	}

	private void writeBoolean(boolean b, CharacterOutput output) {
		if (b) {
			output.write(TRUE_CHARS);
		} else {
			output.write(FALSE_CHARS);
		}
	}

	private void writeString(String s, boolean key, CharacterOutput output) {
		if (canBeUnquoted(s, key)) {
			output.write(s);
			return;
		}
		output.write('"');
		final int length = s.length();
		for (int i = 0; i < length; i++) {
			char c = s.charAt(i);
			int escapeIndex = Utils.arrayIndexOf(TO_ESCAPE, c);
			if (escapeIndex != -1) {// the character must be escaped
				char escaped = ESCAPED[escapeIndex];
				output.write('\\');
				output.write(escaped);
			} else if (c < ' ') {// the parser refuses a raw control character in a quoted string
				output.write('\\');
				output.write('u');
				output.write(HEX_DIGITS[(c >> 12) & 0xF]);
				output.write(HEX_DIGITS[(c >> 8) & 0xF]);
				output.write(HEX_DIGITS[(c >> 4) & 0xF]);
				output.write(HEX_DIGITS[c & 0xF]);
			} else {
				output.write(c);
			}
		}
		output.write('"');
	}

	/**
	 * Tells if the parser reads the string back unchanged when it is written without quotes.
	 *
	 * @param key {@code true} for a key, {@code false} for a value
	 */
	private boolean canBeUnquoted(String s, boolean key) {
		final int length = s.length();
		if (length == 0) {
			return false;
		}
		// the parser trims the whitespace around an unquoted string
		if (isHoconWhitespace(s.charAt(0)) || isHoconWhitespace(s.charAt(length - 1))) {
			return false;
		}
		for (int i = 0; i < length; i++) {
			char c = s.charAt(i);
			if (c < ' ' || Utils.arrayContains(FORBIDDEN_IN_UNQUOTED, c)) {
				return false;
			}
			if (c == '/' && i + 1 < length && s.charAt(i + 1) == '/') {
				return false;// starts a comment
			}
			if (key && c == '.') {
				return false;// separates the elements of a path
			}
		}
		if (key) {
			return !s.startsWith("include");// the keyword of an include statement
		}
		// the parser reads a number, or true, false or null at the start of an unquoted string
		char first = s.charAt(0);
		return !(first == '-' || (first >= '0' && first <= '9')
			|| s.startsWith("true") || s.startsWith("false") || s.startsWith("null"));
	}

	/** The whitespace of the HOCON specification: Java's, plus the non-breaking spaces and the BOM. */
	private static boolean isHoconWhitespace(char c) {
		return Character.isWhitespace(c) || Character.isSpaceChar(c) || c == '\uFEFF';
	}

	private void increaseIndentLevel() {
		currentIndentLevel++;
	}

	private void decreaseIndentLevel() {
		currentIndentLevel--;
	}

	private void writeIndent(CharacterOutput output) {
		for (int i = 0; i < currentIndentLevel; i++) {
			output.write(indent);
		}
	}

	// --- Settings ---
	public HoconWriter setIndentObjectElementsPredicate(
		Predicate<UnmodifiableConfig> indentObjectElementsPredicate) {
		this.indentObjectElementsPredicate = indentObjectElementsPredicate;
		return this;
	}

	public HoconWriter setIndentArrayElementsPredicate(
		Predicate<Collection<?>> indentArrayElementsPredicate) {
		this.indentArrayElementsPredicate = indentArrayElementsPredicate;
		return this;
	}

	public HoconWriter setNewlineAfterObjectStart(boolean newlineAfterObjectStart) {
		this.newlineAfterObjectStart = newlineAfterObjectStart;
		return this;
	}

	public HoconWriter setIndent(IndentStyle indentStyle) {
		this.indent = indentStyle.chars;
		return this;
	}

	public HoconWriter setIndent(String indentString) {
		this.indent = indentString.toCharArray();
		return this;
	}

	public HoconWriter setNewline(NewlineStyle newlineStyle) {
		this.newline = newlineStyle.chars;
		return this;
	}

	public HoconWriter setNewline(String newlineString) {
		this.newline = newlineString.toCharArray();
		return this;
	}

	public HoconWriter setKeyValueSeparator(KeyValueSeparatorStyle separatorStyle) {
		this.kvSeparator = separatorStyle.chars;
		return this;
	}

	public HoconWriter setKeyValueSeparator(String separatorString) {
		this.kvSeparator = separatorString.toCharArray();
		return this;
	}

	public HoconWriter setCommentPrefix(CommentStyle commentPrefixStyle) {
		this.commentPrefix = commentPrefixStyle.chars;
		return this;
	}

	public HoconWriter setCommentPrefix(String commentPrefixString) {
		this.commentPrefix = commentPrefixString.toCharArray();
		return this;
	}
}
