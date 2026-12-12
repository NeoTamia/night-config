package re.neotamia.nightconfig.toml;

import java.util.List;

import re.neotamia.nightconfig.core.io.CharacterInput;
import re.neotamia.nightconfig.core.io.CharsWrapper;
import re.neotamia.nightconfig.core.io.Utils;

/**
 * @author TheElectronWill
 */
final class Toml {

	private static final char[] WHITESPACE_OR_NEWLINE = {'\t', ' ', '\n', '\r'};
	private static final char[] WHITESPACE = {'\t', ' '};
	private static final char[] NEWLINE = {'\n'};
	private static final char[] FORBIDDEN_IN_ALL_BARE_KEYS = {'.', '[', ']', '#', '='};

	/**
	 * Shows a character in an error message: as itself when it can be read, a line break or a tab
	 * as its escape sequence, otherwise as a backslash, a "u" and its four hexadecimal digits: a
	 * control character, a surrogate, or the one a read past the end of the data gives.
	 *
	 * @param c the character
	 * @return the text to put in the message
	 */
	static String display(int c) {
		char ch = (char) c;
		switch (ch) {
			case '\n':
				return "\\n";
			case '\r':
				return "\\r";
			case '\t':
				return "\\t";
			default:
				break;
		}
		int type = Character.getType(ch);
		if (type == Character.CONTROL || type == Character.FORMAT || type == Character.SURROGATE
				|| type == Character.PRIVATE_USE || type == Character.UNASSIGNED
				|| ch == '\uFFFD') {
			return String.format("\\u%04X", (int) ch);
		}
		return String.valueOf(ch);
	}

	/**
	 * Returns the next "useful" character. Skips comments, spaces and newlines.
	 */
	static char readUsefulChar(CharacterInput input) {
		char next = input.readCharAndSkip(WHITESPACE_OR_NEWLINE);
		while (next == '#') {
			input.readCharsUntil(NEWLINE);
			next = input.readCharAndSkip(WHITESPACE_OR_NEWLINE);
		}
		return next;
	}

	/**
	 * Returns the next "useful" character. Skips comments, spaces and newlines.
	 */
	static int readUseful(CharacterInput input, List<CharsWrapper> commentsList) {
		int next = input.readAndSkip(WHITESPACE_OR_NEWLINE);
		while (next == '#') {
			CharsWrapper comment = readLine(input);
			commentsList.add(comment);
			next = input.readAndSkip(WHITESPACE_OR_NEWLINE);
		}
		return next;
	}

	/**
	 * Reads the next non-space character. Doesn't skip comments.
	 */
	static char readNonSpaceChar(CharacterInput input, boolean skipNewlines) {
		return skipNewlines ? input.readCharAndSkip(WHITESPACE_OR_NEWLINE)
							: input.readCharAndSkip(WHITESPACE);
	}

	/**
	 * Reads the next non-space character. Doesn't skip comments.
	 */
	static int readNonSpace(CharacterInput input, boolean skipNewlines) {
		return skipNewlines ? input.readAndSkip(WHITESPACE_OR_NEWLINE)
							: input.readAndSkip(WHITESPACE);
	}

	/**
	 * Consumes the line feed of a CRLF line ending. TOML accepts both endings, and the parser reads
	 * the carriage return as the end of the line: the line feed that follows is a part of the same
	 * ending, not an empty line.
	 *
	 * @param input the input to read
	 * @param read  the character that ended the line
	 */
	static void skipLineFeed(CharacterInput input, char read) {
		if (read == '\r' && input.peek() == '\n') {
			input.read();
		}
	}

	/**
	 * Reads all the characters before the next newline or the end of the data.
	 */
	static CharsWrapper readLine(CharacterInput input) {
		CharsWrapper chars = input.readUntil(NEWLINE);
		int lastIndex = chars.length() - 1;
		if (lastIndex >= 0 && chars.get(lastIndex) == '\r') {
			return chars.subView(0, lastIndex);
		}
		return chars;
	}

	static boolean isControlChar(char c) {
		return (c <= 0x1F || c == 0x7F) && !Character.isSurrogate(c);
	}

	static boolean isControlChar(int c) {
		return (c <= 0x1F || c == 0x7F);
	}

	static boolean isValidCodePoint(int c) {
		return (c <= 0xD7FF || (c >= 0xE000 && c <= 0x10FFFF));
	}

	static boolean isValidInBareKey(char c, boolean lenient) {
		if (lenient) { return c > ' ' && !Utils.arrayContains(FORBIDDEN_IN_ALL_BARE_KEYS, c) && !isControlChar(c); }
		return (c >= 'a' && c <= 'z')
			   || (c >= 'A' && c <= 'Z')
			   || (c >= '0' && c <= '9')
			   || c == '-'
			   || c == '_';
	}

	static boolean isValidBareKey(CharSequence csq, boolean lenient) {
		int len = csq.length();
		if (len == 0) {
			return false;
		}
		for (int i = 0; i < len; i++) {
			if (!isValidInBareKey(csq.charAt(i), lenient)) { return false; }
		}
		return true;
	}

	static boolean isKeyValueSeparator(char c, boolean lenient) {
		return c == '=' || (lenient && c == ':');
	}

	private Toml() {}
}
