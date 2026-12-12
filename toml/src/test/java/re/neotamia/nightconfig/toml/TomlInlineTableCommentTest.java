package re.neotamia.nightconfig.toml;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentedConfig;

import java.io.StringReader;
import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The comments of an inline table, {@code { k = v }}. TOML 1.1 lets an inline table hold a line
 * break and the comment that ends it: the comment of the entry goes to the entry, in the table, and
 * a second write keeps it.
 *
 * @author NeoTamia
 */
public class TomlInlineTableCommentTest {

	private static CommentedConfig readV1_1(String text) {
		TomlParser parser = new TomlParser();
		parser.setTomlVersion(TomlVersion.v1_1);
		return parser.parse(new StringReader(text));
	}

	private static String write(CommentedConfig config) {
		StringWriter out = new StringWriter();
		new TomlWriter().write(config, out);
		return out.toString();
	}

	@Test
	public void testTheCommentAtTheEndOfTheLineOfAnInlineEntryBelongsToIt() {
		CommentedConfig config = readV1_1("x = { a = 1 # about a\n}\n");
		CommentedConfig inline = config.get("x");

		assertEquals(1, config.<Integer>get("x.a"));
		assertEquals("about a", inline.getComment("a"));
	}

	@Test
	public void testTheCommentOfAnInlineEntryIsWrittenAboveIt() {
		String text = "x = { a = 1 # about a\n}\n";
		String written = write(readV1_1(text));

		// a table that holds a comment is never written inline: it has no line for the comment
		assertEquals("[x]\n\t# about a\n\ta = 1\n", written);
		assertEquals(written, write(readV1_1(written)));
	}
}
