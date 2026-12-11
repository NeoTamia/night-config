package re.neotamia.nightconfig.toml;

import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.io.CharacterInput;
import re.neotamia.nightconfig.core.io.CharsWrapper;
import re.neotamia.nightconfig.core.io.ParsingException;
import java.util.ArrayList;
import java.util.List;

/**
 * @author TheElectronWill
 * @see <a href="https://github.com/toml-lang/toml#user-content-array">TOML specification - Arrays</a>
 */
final class ArrayParser {
	/**
	 * Parses a plain array, not an array of tables.
	 */
	static List<?> parse(CharacterInput input, TomlParser parser, CommentedConfig parentConfig) {
		List<Object> list = parser.createList();
		boolean first = true;
		while (true) {
			char firstChar = readUseful(input, parser);
			if (firstChar == ']') {// End of the array
				return list;// handle [] and [v1,v2,... ,]
			} else if (firstChar == ',') {// Handles [,] or [v1,,] which are both invalid
				if (first) {
					throw new ParsingException("Invalid array: [,]");
				} else {
					throw new ParsingException("Invalid double comma in array.");
				}
			}
			Object value = ValueParser.parse(input, firstChar, parser, parentConfig);
			list.add(value);
			char after = readUseful(input, parser);
			if (after == ']') {// End of the array
				return list;
			}
			if (after != ',') {// Invalid character between two elements of the array
				throw new ParsingException("Invalid separator '" + Toml.display(after)
						+ "' in array.");
			}
			first = false;
		}
	}

	/**
	 * Reads the next useful character, giving the parser the comments found on the way: TOML has no
	 * place for a comment inside a list, they are folded in the comments before the value of the
	 * entry.
	 */
	private static char readUseful(CharacterInput input, TomlParser parser) {
		List<CharsWrapper> comments = new ArrayList<>(2);
		int next = Toml.readUseful(input, comments);
		if (next == -1) {
			throw new ParsingException("Invalid array: the data ends inside it, before its \"]\"");
		}
		parser.addValueComments(comments);
		return (char) next;
	}

	private ArrayParser() {}
}
