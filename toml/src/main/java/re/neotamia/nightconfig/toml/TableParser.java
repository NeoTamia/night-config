package re.neotamia.nightconfig.toml;

import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.io.CharacterInput;
import re.neotamia.nightconfig.core.io.CharsWrapper;
import re.neotamia.nightconfig.core.io.ParsingException;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * @author TheElectronWill
 * @see <a href="https://github.com/toml-lang/toml#user-content-table">TOML specification -
 * Tables</a>
 */
final class TableParser {

	private static final char[] KEY_END = {'\t', ' ', '=', '.', '\n', '\r', ']', ':'};

	static <T extends CommentedConfig> T parseInline(CharacterInput input, TomlParser parser, T config) {
		switch (parser.getTomlVersion()) {
			case v1_0:
				return parseInlineV1_0(input, parser, config);
			case v1_1:
				return parseInlineV1_1(input, parser, config);
			default:
				throw new RuntimeException("unexpected");
		}
	}

	static <T extends CommentedConfig> T parseInlineV1_0(CharacterInput input, TomlParser parser, T config) {
		parser.registerInlineTable(config);
		boolean configWasInitiallyEmpty = config.isEmpty();
		boolean expectNextElement = false;
		while (true) {
			char keyFirst = Toml.readNonSpaceChar(input, false);
			if (keyFirst == '}') {
				if (expectNextElement) {
					throw new ParsingException("Invalid trailing comma in inline table. NOTE: this is accepted in TOML v1.1 (see TomlParser#setTomlVersion).");
				}
				return config;// handles {} and {k1=v1,... ,}
			}
			List<String> key = parseDottedKey(input, keyFirst, parser);
			// Forbid the insertion if a parent already exists
			checkDuplicateKeyBecauseOfParents(key, config, configWasInitiallyEmpty);
			checkNoInlineParent(key, config, parser);

			// an inline table holds nothing but what it declares: in ADD, put tells no previous
			// value
			if (valueAt(config, key) != null) {
				throw new ParsingException("Invalid TOML data: entry \"" + key
						+ "\" defined twice in its table.");
			}
			Object value = ValueParser.parse(input, parser, config);
			parser.getParsingMode().put(config, key, value);

			char after = Toml.readNonSpaceChar(input, false);
			if (after == '}') {
				return config;
			}
			if (after != ',') {
				throw new ParsingException("Invalid entry separator '" + Toml.display(after)
						+ "' in inline table.");
			}
			expectNextElement = true;
		}
	}

	static <T extends CommentedConfig> T parseInlineV1_1(CharacterInput input, TomlParser parser, T config) {
		parser.registerInlineTable(config);
		boolean configWasInitiallyEmpty = config.isEmpty();
		boolean expectNextElement = false;
		while (true) {
			List<CharsWrapper> commentsList = new ArrayList<>(2);
			int keyFirst = Toml.readUseful(input, commentsList);
			if (keyFirst == -1) {
				throw new ParsingException("Invalid inline table: missing closing brace }");
			} else if (keyFirst == '}') {
				if (expectNextElement) {
					// accept trailing commas
				}
				return config;// handles {} and {k1=v1,... ,}
			}
			List<String> key = parseDottedKey(input, (char)keyFirst, parser);
			// Forbid the insertion if a parent already exists
			checkDuplicateKeyBecauseOfParents(key, config, configWasInitiallyEmpty);
			checkNoInlineParent(key, config, parser);

			// an inline table holds nothing but what it declares: in ADD, put tells no previous
			// value
			if (valueAt(config, key) != null) {
				throw new ParsingException("Invalid TOML data: entry \"" + key
						+ "\" defined twice in its table.");
			}
			Object value = ValueParser.parse(input, parser, config);
			parser.getParsingMode().put(config, key, value);

			char after = Toml.readNonSpaceChar(input, false);
			boolean expectComma = false;
			if (after == '}') {
				// end of the inline config table
				return config;
			} else if (after == '#') {
				CharsWrapper comment = parser.readEndOfLineComment(input);
				commentsList.add(comment);
			} else if (after != ',') {
				if (after == '\n' || after == '\r') {
					expectComma = true;
				} else {
					throw new ParsingException(
						"Invalid entry separator '" + Toml.display(after) + "' in inline table.");
				}
			}
			parser.setComment(commentsList);
			config.setComment(key, parser.consumeComment());

			if (expectComma) {
				after = Toml.readUsefulChar(input);
				expectComma = false;
				if (after == '}') {
					// end of the table
					return config;
				} else if (after != ',') {
					throw new ParsingException(
						"Invalid entry separator '" + Toml.display(after) + "' in inline table.");
				}
			}
			
			expectNextElement = true;
		}
	}

	static <T extends CommentedConfig> T parseNormal(CharacterInput input, TomlParser parser, T config) {
		List<String> previousKey = null;
		while (true) {
			int keyFirst = parser.readUseful(input);
			if (keyFirst == -1 || keyFirst == '[') {
				// the comments left are for the caller: the footer of this table, or the comment of the
				// table that follows
				return config;// No more data, or beginning of an other table
			}
			List<String> key = parseDottedKey(input, (char)keyFirst, parser);
			checkDeclaredParents(key, config, parser);
			// the value the table holds before this entry: a value of the destination is replaced
			// or kept by the parsing mode, one this parse declared is a key defined twice
			Object existing = valueAt(config, key);
			if (existing != null && parser.declared(config, key)) {
				throw new ParsingException("Invalid TOML data: entry \"" + key
						+ "\" defined twice in its table.");
			}

			// the tables of a dotted key: a header cannot open again the ones this entry
			// creates, nor the ones it extends
			int created = firstAbsentTable(config, key);
			Object value = ValueParser.parse(input, parser, config);
			parser.getParsingMode().put(config, key, value);
			parser.declare(config, key);
			markTraversedTables(config, key, created, parser);
			// a dotted key declares its entry in the sub-table it creates: the comments of the entry
			// belong to that table, with the last part of the key
			CommentedConfig holder = parser.holderOf(config, key);
			String entryKey = key.getLast();
			String previousEntryKey = previousKey == null || parser.holderOf(config, previousKey) != holder
					? null : previousKey.getLast();
			// the comments read before the key, placed before the end of line comment is read
			parser.applyEntryComments(holder, entryKey, previousEntryKey);
			parser.applyValueComments(holder, entryKey);
			parser.setLastEntry(holder, entryKey);

			int after = Toml.readNonSpace(input, false);
			if (after == -1) {// End of the stream
				return config;
			}
			if (after == '#') {
				// the end of the line of the value: TOML has no separate place for the key's one
				CharsWrapper comment = parser.readEndOfLineComment(input);
				parser.setValueInlineComment(holder, entryKey, comment);
			} else if (after == '\n' || after == '\r') {
				Toml.skipLineFeed(input, (char) after);
			} else {
				throw new ParsingException("Invalid character '" + Toml.display(after)
										   + "' after table entry \""
										   + key + "\" = " + value);
			}
			previousKey = key;
		}
	}

	private static void checkDuplicateKeyBecauseOfParents(List<String> key, Config config, boolean emptyConfig) {
		if (!emptyConfig || key.size() <= 1) {
			return;
		}
		Config current = config;
		int i = 0;
		for (String k : key.subList(0, key.size()-1)) {
			List<String> singleKey = Collections.singletonList(k);
			Object sub = current.get(singleKey);
			if (sub == null) {
				return;
			}
			if (!(sub instanceof Config)) {
				throw new ParsingException(String.format("Wrong duplicate key %s: intermediary level %s already exists", key, key.subList(0, i+1)));
			}
			current = (Config)sub;
			i += 1;
		}
	}

	/**
	 * Refuses a dotted key whose first parts lead to an inline table: an inline table holds
	 * nothing but what it declares, "a = {b = 1}" then "a.c = 2" is invalid.
	 */
	private static void checkNoInlineParent(List<String> key, Config config, TomlParser parser) {
		Config current = config;
		for (int i = 0; i < key.size() - 1; i++) {
			if (!(current.get(Collections.singletonList(key.get(i))) instanceof Config sub)) {
				return;
			}
			if (parser.isInlineTable(sub)) {
				throw new ParsingException("Cannot modify an inline table after its creation. Key path: "
						+ key);
			}
			current = sub;
		}
	}

	/**
	 * Refuses a dotted key whose first parts lead to a value this parse declared that is not a
	 * table: "a = 1" then "a.b = 2", or to an inline table: "a = {b = 1}" then "a.c = 2".
	 */
	private static void checkDeclaredParents(List<String> key, Config config, TomlParser parser) {
		checkNoInlineParent(key, config, parser);
		Config current = config;
		for (int i = 0; i < key.size() - 1; i++) {
			Object sub = current.get(Collections.singletonList(key.get(i)));
			if (sub == null) {
				return;
			}
			if (!(sub instanceof Config subConfig)) {
				if (parser.declared(current, key.get(i))) {
					throw new ParsingException(String.format(
							"Wrong duplicate key %s: intermediary level %s already exists", key,
							key.subList(0, i + 1)));
				}
				return;
			}
			current = subConfig;
		}
	}

	/**
	 * @return the index of the first part of a dotted key, its last part aside, that leads to no
	 * value yet: the table it names is created by the entry; the size of the key less one if none
	 */
	private static int firstAbsentTable(Config config, List<String> key) {
		Object current = config;
		for (int i = 0; i < key.size() - 1; i++) {
			if (!(current instanceof Config table)) {
				return key.size() - 1;
			}
			current = table.get(Collections.singletonList(key.get(i)));
			if (current == null) {
				return i;
			}
		}
		return key.size() - 1;
	}

	/**
	 * Notes the tables a dotted key created, from the part at the given index, and defines the
	 * tables it traverses: a table a header created on its path is opened again by no header,
	 * since the dotted key extended it.
	 */
	private static void markTraversedTables(Config config, List<String> key, int from,
											TomlParser parser) {
		Object current = config;
		for (int i = 0; i < key.size() - 1; i++) {
			if (!(current instanceof Config table)) {
				return;
			}
			current = table.get(Collections.singletonList(key.get(i)));
			if (current instanceof Config sub) {
				if (i >= from) {
					parser.created(sub);
				}
				parser.noLongerImplicit(sub);
			}
		}
	}

	/** @return the value at a dotted key, or null if there is none */
	private static Object valueAt(Config config, List<String> key) {
		Object current = config;
		for (String part : key) {
			if (!(current instanceof Config table)) {
				return null;
			}
			current = table.get(Collections.singletonList(part));
		}
		return current;
	}

	static CommentedConfig parseNormal(CommentedConfig parentConfig, CharacterInput input, TomlParser parser) {
		return parseNormal(input, parser, parentConfig.createSubConfig());
	}

	static List<String> parseTableName(CharacterInput input, TomlParser parser, boolean array) {
		List<String> list = parser.createList();
		while (true) {
			char firstChar = Toml.readNonSpaceChar(input, false);
			if (firstChar == ']') {
				throw new ParsingException("Tables names must not be empty.");
			}
			String key = parseNonDottedKey(input, firstChar, parser);
			list.add(key);

			char separator = Toml.readNonSpaceChar(input, false);
			if (separator == ']') {// End of the declaration
				if (array) {
					char after = input.readChar();
					if (after != ']') {
						throw new ParsingException("Invalid declaration of an element of an array"
												   + " of tables: it ends by ]"
												   + Toml.display(after)
												   + " but should end by ]]");

					}
				}
				// the declaration may be the last line of the file, without a newline
				int after = Toml.readNonSpace(input, false);
				if (after == -1) {
					return list;
				}
				if (after == '#') {// Comment
					CharsWrapper comment = parser.readEndOfLineComment(input);
					parser.setTableInlineComment(comment);
				} else if (after == '\n' || after == '\r') {
					Toml.skipLineFeed(input, (char) after);
				} else {
					throw new ParsingException("Invalid character '" + Toml.display(after)
											   + "' after a table "
											   + "declaration.");
				}
				return list;
			} else if (separator != '.') {
				throw new ParsingException("Invalid separator '" + Toml.display(separator)
										   + "' in table name.");
			}
		}
	}

	/**
	 * Parses a key that can be dotted (e.g. {@code a.b.c}, quoted {@code "abc"} or bare {@code abc}).
	 * The next non-space character is also read, and an exception is thrown if it's not a key-value separator.
	 *
	 * @return the components of the key
	 */
	static List<String> parseDottedKey(CharacterInput input, char firstChar, TomlParser parser) {
		List<String> list = parser.createList();
		char first = firstChar;
		while (true) {
			String part = parseNonDottedKey(input, first, parser);
			list.add(part);

			char sep = Toml.readNonSpaceChar(input, false);
			if (Toml.isKeyValueSeparator(sep, parser.isLenientWithSeparators())) {
				return list;
			} else if (sep != '.') {
				throw new ParsingException("Invalid character '" + Toml.display(sep)
						+ "' after key " + list);
			}
			first = Toml.readNonSpaceChar(input, false);
		}
	}

	static String parseNonDottedKey(CharacterInput input, char firstChar, TomlParser parser) {
		// Note that a key can't be multiline
		// Empty keys are allowed if and only if they are quoted (with double or single quotes)
		if (firstChar == '\"') {
			return StringParser.parseBasic(input, parser);
		} else if (firstChar == '\'') {
			return StringParser.parseLiteral(input, parser);
		} else {
			CharsWrapper restOfKey = input.readCharsUntil(KEY_END);
			@SuppressWarnings("resource")
			String bareKey = new CharsWrapper.Builder(restOfKey.length() + 1).append(firstChar)
																			 .append(restOfKey)
																			 .toString();
			// Checks that the bare key is conform to the specification
			if (bareKey.isEmpty()) {
				throw new ParsingException("Empty bare keys aren't allowed.");
			}
			if (!Toml.isValidBareKey(bareKey, parser.isLenientWithBareKeys())) {
				throw new ParsingException("Invalid bare key: '" + bareKey + "'");
			}
			return bareKey;
		}
	}

	private TableParser() {}
}
