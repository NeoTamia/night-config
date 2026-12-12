package re.neotamia.nightconfig.toml;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentPosition;
import re.neotamia.nightconfig.core.CommentTarget;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.ConfigComments;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The comments of a dotted key. TOML declares {@code a.b = 1} in the table {@code a}, so the comments
 * of the entry belong to that table too, with {@code b} as their key.
 *
 * @author NeoTamia
 */
public class TomlDottedKeyCommentTest {

	private static CommentedConfig read(String text) {
		return new TomlParser().parse(new StringReader(text));
	}

	private static String write(CommentedConfig config) {
		StringWriter out = new StringWriter();
		new TomlWriter().write(config, out);
		return out.toString();
	}

	private static String comment(CommentedConfig config, String path, CommentTarget node,
			CommentPosition position) {
		return ConfigComments.getComment(config, path, node, position);
	}

	@Test
	public void testTheInlineCommentOfADottedKeyIsRead() {
		CommentedConfig config = read("name = \"x\"\na.b = 1 # inline ab\n");

		assertEquals("inline ab", comment(config, "a.b", CommentTarget.VALUE, CommentPosition.INLINE));
		// it is the comment of the entry of the sub-table, not the one of the entry of the root
		assertNull(config.getCommentLayout().getComment("b", CommentTarget.VALUE,
				CommentPosition.INLINE));
	}

	@Test
	public void testTheCommentsInsideADottedKeyValueAreRead() {
		CommentedConfig config = read("a.c = [ # open\n\t1, # one\n] # close\n");

		assertEquals("open\none", comment(config, "a.c", CommentTarget.VALUE,
				CommentPosition.BEFORE));
		assertEquals("close", comment(config, "a.c", CommentTarget.VALUE, CommentPosition.INLINE));
	}

	@Test
	public void testTheCommentsOfASubTableDottedKeyAreRead() {
		CommentedConfig config = read("[server]\n# host comment\nnet.host = \"localhost\" # inline host\n");

		CommentedConfig net = config.getRaw(List.of("server", "net"));
		assertEquals("host comment", net.getComment("host"));
		assertEquals("inline host", comment(config, "server.net.host", CommentTarget.VALUE,
				CommentPosition.INLINE));
	}

	@Test
	public void testADottedKeyIsWrittenWithItsComments() {
		String text = "a.b = 1 # inline ab\n# above c\na.c = 2\n";

		assertEquals("[a]\n\tb = 1 # inline ab\n\t# above c\n\tc = 2\n", write(read(text)));
	}

	@Test
	public void testTheCommentsOfTheProbeFileAreNotLost() {
		String text = "name = \"x\"\n# about a.b\na.b = 1 # inline ab\n"
				+ "a.c = [ # open\n\t1, # one\n\t2,\n] # close\n# about after\n\n"
				+ "[server]\n# host comment\nnet.host = \"localhost\" # inline host\nnet.port = 1 # inline port\n";
		String written = write(read(text));

		for (String expected : List.of("# inline ab", "# open", "# one", "# about after",
				"# inline host", "# inline port")) {
			if (!written.contains(expected)) {
				throw new AssertionError("lost " + expected + " in:\n" + written);
			}
		}
		assertEquals(written, write(read(written)));
	}
}
