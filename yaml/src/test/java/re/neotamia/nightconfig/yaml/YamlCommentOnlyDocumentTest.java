package re.neotamia.nightconfig.yaml;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentedConfig;

import java.io.StringReader;
import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A YAML document that holds nothing but comments, or nothing at all. The engine composes it as a
 * node of the comment tag, which the parser used to refuse as an unknown tag: it has to read as an
 * empty configuration that keeps the comments, and write the same text back.
 *
 * @author NeoTamia
 */
public class YamlCommentOnlyDocumentTest {

	private static CommentedConfig read(String text) {
		return new YamlParser().parse(new StringReader(text));
	}

	private static String write(CommentedConfig config) {
		StringWriter out = new StringWriter();
		new YamlWriter().write(config, out);
		return out.toString();
	}

	@Test
	public void testADocumentOfCommentsOnlyIsAnEmptyConfig() {
		CommentedConfig config = read("# only\n# comments\n");

		assertTrue(config.isEmpty());
		assertEquals("# only\n# comments\n", write(config));
	}

	@Test
	public void testADocumentOfAHeaderAndAFooterKeepsBoth() {
		CommentedConfig config = read("# header\n\n# footer\n");

		assertTrue(config.isEmpty());
		assertEquals("# header\n\n# footer\n", write(config));
	}

	@Test
	public void testADocumentOfCommentsOnlyIsStable() {
		String written = write(read("# header\n\n# footer\n"));

		assertEquals(written, write(read(written)));
	}

	@Test
	public void testAnEmptyDocumentIsAnEmptyConfig() {
		CommentedConfig config = read("");

		assertTrue(config.isEmpty());
		assertNull(config.getHeaderComment());
		assertNull(config.getCommentLayout().getFooterComment());
	}

	@Test
	public void testADocumentOfBlankLinesIsAnEmptyConfig() {
		CommentedConfig config = read("\n\n\n");

		assertTrue(config.isEmpty());
		assertNull(config.getCommentLayout().getFooterComment());
	}
}
