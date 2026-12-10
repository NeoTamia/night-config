import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.toml.TomlFormat;
import re.neotamia.nightconfig.yaml.YamlFormat;

import java.io.StringReader;
import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A configuration read in TOML then written in YAML: the YAML file is the fixed point from the
 * first write (FR-013).
 *
 * @author NeoTamia
 */
public class TomlToYamlCommentTest {

	private static String toYaml(CommentedConfig config) {
		StringWriter out = new StringWriter();
		YamlFormat.defaultInstance().createWriter().write(config, out);
		return out.toString();
	}

	private static CommentedConfig readYaml(String text) {
		return YamlFormat.defaultInstance().createParser().parse(new StringReader(text));
	}

	private static CommentedConfig readToml(String text) {
		return TomlFormat.instance().createParser().parse(new StringReader(text));
	}

	private static void assertStable(String written) {
		assertEquals(written, toYaml(readYaml(written)), "a second write changes the file");
	}

	@Test
	public void testACommentThatClosesAnEntryIsWrittenBelowTheBlankLinesOfTheNext() {
		String written = toYaml(readToml("a = 1\n# note\n\nb = 2\n"));

		assertEquals("a: 1\n\n# note\nb: 2\n", written);
		assertStable(written);
	}
}
