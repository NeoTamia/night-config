package re.neotamia.nightconfig.toml;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.io.ParsingException;
import re.neotamia.nightconfig.core.io.ParsingMode;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The text of a comment line: the space that may follow the marker and the spaces at the end of the
 * line are dropped, so that a rewritten file has no trailing space, and a comment that holds a
 * character TOML refuses is a parsing error rather than a value in the configuration
 * (data-model § 5).
 *
 * @author NeoTamia
 */
public class TomlCommentTextTest {

	private static CommentedConfig read(String text) {
		return new TomlParser().parse(new StringReader(text));
	}

	private static String write(CommentedConfig config) {
		StringWriter out = new StringWriter();
		new TomlWriter().write(config, out);
		return out.toString();
	}

	@Test
	public void testTheSpacesAtTheEndOfACommentAreDropped() {
		CommentedConfig config = read("x = 1\n# about   \nb = 2\n");

		assertEquals("about", config.getComment("b"));
		assertEquals("x = 1\n# about\nb = 2\n", write(config));
	}

	@Test
	public void testASpaceAndATabAtTheEndOfAFooterAreDropped() {
		CommentedConfig config = read("[a]\n\tx = 1\n\t# footer \t \n");
		CommentedConfig section = config.get("a");

		assertEquals("footer", section.getCommentLayout().getFooterComment());
		assertEquals("[a]\n\tx = 1\n\t# footer\n", write(config));
	}

	@Test
	public void testAnUnpairedSurrogateInACommentIsRefused() {
		ParsingException exception = assertThrows(ParsingException.class,
				() -> read("x = 1\n# bad \uD800\n"));

		assertTrue(exception.getMessage().contains("Invalid unicode codepoint in comment"),
				exception.getMessage());
	}

	/**
	 * A control character in a comment at the end of a line is refused, whether the destination
	 * keeps the comment or not: a plain configuration has no layout, and the comment is still read.
	 */
	@Test
	public void testAControlCharacterInAnEndOfLineCommentIsRefusedInEveryDestination() {
		String[] texts = {"a = 1 #\u0000\n", "a = \"x\" # \u007f\n", "a = 1 # \u001f x\n",
				"[t] #\u0000\nb = 1\n", "[[t]] # \u0010\nb = 1\n", "[a.b] #\u0000\nc = 1\n",
				"[a]\n[a.b] #\u0000\n"};
		for (String text : texts) {
			for (ParsingMode mode : ParsingMode.values()) {
				for (Config destination : new Config[] {Config.inMemory(),
						CommentedConfig.inMemory()}) {
					assertThrows(ParsingException.class,
							() -> new TomlParser().parse(new StringReader(text), destination, mode),
							mode + " " + destination.getClass().getSimpleName() + ": " + text);
				}
			}
		}
	}

	@Test
	public void testParsingIntoAPlainConfigKeepsTheDataAndDropsTheComments() {
		// a plain configuration has no comment layout: there is no place for a comment, and the
		// writer reads the file back without one
		Config destination = Config.inMemory();
		new TomlParser().parse(new StringReader("x = 1 # inline\n[sec]\ny = [ # inner\n1 ]\n"),
				destination, ParsingMode.MERGE);

		assertEquals(1, destination.<Integer>get("x"));
		assertEquals(List.of(1), destination.get("sec.y"));
	}

	/**
	 * Every place a comment can take, read into a plain configuration in each parsing mode: the
	 * comments have no place to go, and the data is read as without them.
	 */
	@Test
	public void testParsingACommentedFileIntoAPlainConfigKeepsTheDataInEveryMode() {
		String text = "# header\n\n# above a\na = 1 # c\n\n# after a\n\nb = [1, # in\n 2]\n"
				+ "d.e = 3 # dotted\n\n# closes d.e\n\n"
				+ "[t] # t\n# above x\nx = 1\n  # foot t\n[[arr]] # e\ny = 1\n[[arr]] # f\ny = 2\n"
				+ "\n# eof\n";
		for (ParsingMode mode : ParsingMode.values()) {
			Config destination = Config.inMemory();
			destination.set("a", 0);
			new TomlParser().parse(new StringReader(text), destination, mode);

			assertEquals(mode == ParsingMode.ADD ? 0 : 1, destination.<Integer>get("a"),
					mode.name());
			assertEquals(List.of(1, 2), destination.get("b"), mode.name());
			assertEquals(3, destination.<Integer>get("d.e"), mode.name());
			assertEquals(1, destination.<Integer>get("t.x"), mode.name());
			assertEquals(2, destination.<List<Config>>get("arr").size(), mode.name());
		}
	}

	@Test
	public void testAnEmptyCommentSetByCodeWritesNoLine() {
		CommentedConfig config = CommentedConfig.inMemory();
		config.set("a", 1);
		config.setComment("a", "");

		assertEquals("a = 1\n", write(config));
	}

	@Test
	public void testTheEmptyLinesAroundABannerAreKept() {
		String comment = "#\n# banner\n#\nk = 1\n";
		String header = "#\n# header\n#\n\nk = 1\n";
		String footer = "[t]\n\tk = 1\n\t#\n\t# end of t\n";
		String rootFooter = "k = 1\n\n#\n# end\n";

		assertEquals("\nbanner\n", read(comment).getComment("k"));
		for (String text : List.of(comment, header, footer, rootFooter)) {
			assertEquals(text, write(read(text)));
		}
	}
}
