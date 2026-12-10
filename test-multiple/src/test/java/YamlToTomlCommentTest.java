import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.toml.TomlFormat;
import re.neotamia.nightconfig.yaml.YamlFormat;
import re.neotamia.sharedtests.CommentCorpus;

import java.io.StringReader;
import java.io.StringWriter;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A configuration read in YAML then written in TOML keeps the comments of the items of its lists:
 * TOML has no place per item, so they are folded above the entry, after its comment before the
 * value (data-model § 3), and the TOML file is stable once written.
 *
 * @author NeoTamia
 */
public class YamlToTomlCommentTest {

	private static String toToml(CommentedConfig config) {
		StringWriter out = new StringWriter();
		TomlFormat.instance().createWriter().write(config, out);
		return out.toString();
	}

	private static CommentedConfig readYaml(String text) {
		return YamlFormat.defaultInstance().createParser().parse(new StringReader(text));
	}

	private static CommentedConfig readToml(String text) {
		return TomlFormat.instance().createParser().parse(new StringReader(text));
	}

	@Test
	public void testTheItemCommentsOfAYamlListAreFoldedAboveTheTomlEntry() {
		String written = toToml(readYaml(CommentCorpus.input("lists", "yaml")));

		assertEquals(CommentCorpus.expected("lists", "toml"), written);
		assertEquals(written, toToml(readToml(written)));
	}

	@Test
	public void testTheItemCommentsOfAYamlListOfSectionsAreKeptInToml() {
		String written = toToml(readYaml(CommentCorpus.input("mixed-list", "yaml")));

		for (String comment : new String[] {"c1", "c2"}) {
			assertTrue(written.contains("# " + comment), comment + " lost from\n" + written);
		}
		assertEquals(written, toToml(readToml(written)));
	}

	@Test
	public void testTheItemCommentsOfAYamlArrayOfTablesAreKeptInToml() {
		String yaml = "steps:\n  # build first\n  - name: build\n  # then test\n  - name: test\n";

		String written = toToml(readYaml(yaml));

		for (String comment : new String[] {"build first", "then test"}) {
			assertTrue(written.contains("# " + comment), comment + " lost from\n" + written);
		}
		assertEquals(written, toToml(readToml(written)));
	}

	/**
	 * A list that mixes sections and scalars is written as an array on one line, with inline
	 * tables: TOML has no place for a comment there, so the comments of its sections are folded
	 * above the entry, like the comments of its items.
	 */
	@Test
	public void testTheCommentsOfTheSectionsOfAMixedListAreKeptInToml() {
		String yaml = "k0:\n  k1: # c1\n  - i3\n  # c2\n  - k6: 75 # c3\n    k8: 28\n";

		String written = toToml(readYaml(yaml));

		for (String comment : new String[] {"c1", "c2", "c3"}) {
			assertTrue(written.contains("# " + comment), comment + " lost from\n" + written);
		}
		assertEquals(written, toToml(readToml(written)));
	}

	/**
	 * The comment after the last value of a table comes right above its footer, below the blank
	 * lines of the footer: written above them, the reader would split the two blocks at the blank
	 * line, and the second write would move it.
	 */
	@Test
	public void testTheCommentAfterTheLastValueIsWrittenBelowTheBlankLinesOfTheFooter() {
		String written = toToml(
				readYaml("s:\n  a: 1 # x\n       # y\n  t:\n    k: 1\n  # f\nb: 2\n"));

		assertEquals("b = 2\n\n[s]\n\ta = 1 # x\n\t# y\n\t# f\n\n\t[s.t]\n\t\tk = 1\n", written);
		assertEquals(written, toToml(readToml(written)));

		written = toToml(readYaml("a: 1 # x\n     # y\n\n# eof\n"));

		assertEquals("a = 1 # x\n\n# y\n# eof\n", written);
		assertEquals(written, toToml(readToml(written)));
	}
}
