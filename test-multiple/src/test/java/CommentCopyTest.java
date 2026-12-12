import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.ConfigComments;
import re.neotamia.nightconfig.core.ConfigFormat;
import re.neotamia.nightconfig.core.UnmodifiableCommentedConfig;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.io.ConfigParser;
import re.neotamia.nightconfig.core.io.ConfigWriter;
import re.neotamia.nightconfig.toml.TomlFormat;
import re.neotamia.nightconfig.yaml.YamlFormat;
import re.neotamia.sharedtests.CommentCorpus;

import java.io.StringReader;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Copies the comments of a configuration the way an integrator would: the file of the corpus is
 * read once, an empty configuration of the same shape is built from it,
 * {@link ConfigComments#copyAll} carries the comments over, and the result is written back and
 * compared with the expected file.
 * <p>
 * The text of the file is never read again: only the configuration and its comments are copied, so
 * a comment that only survives in the text of the file would be lost here (SC-005).
 *
 * @author NeoTamia
 */
public class CommentCopyTest {
	/** The cases shared by both formats. */
	private static final List<String> CASES = List.of("header", "above-inline", "key-value-positions",
			"multiline-values", "inline-collections", "footers", "blank-lines", "lists");

	/** The case of TOML only. */
	private static final List<String> TOML_ONLY = List.of("toml-merge");

	@Test
	public void testYamlCopyGivesTheExpectedFile() {
		copyAll("yaml", YamlFormat.defaultInstance(), CASES);
	}

	@Test
	public void testTomlCopyGivesTheExpectedFile() {
		copyAll("toml", TomlFormat.instance(), CASES);
		copyAll("toml", TomlFormat.instance(), TOML_ONLY);
	}

	private static void copyAll(String extension, ConfigFormat<? extends CommentedConfig> format,
								List<String> cases) {
		ConfigParser<? extends CommentedConfig> parser = format.createParser();
		ConfigWriter writer = format.createWriter();
		for (String caseName : cases) {
			String text = CommentCorpus.input(caseName, extension);
			CommentedConfig source = parser.parse(new StringReader(text));
			CommentedConfig target = rebuild(source);
			ConfigComments.copyAll(source, target);

			StringWriter out = new StringWriter();
			writer.write(target, out);
			assertEquals(CommentCorpus.expected(caseName, extension), out.toString(),
					"copying the comments of " + caseName);
		}
	}

	/**
	 * Builds an empty configuration of the same shape: the same entries, nested the same way, and no
	 * comment at all.
	 */
	private static CommentedConfig rebuild(UnmodifiableCommentedConfig source) {
		CommentedConfig target = CommentedConfig.inMemory();
		for (UnmodifiableConfig.Entry entry : source.entrySet()) {
			target.set(entry.getKey(), rebuildValue(entry.getRawValue()));
		}
		return target;
	}

	private static Object rebuildValue(Object value) {
		if (value instanceof UnmodifiableCommentedConfig sub) {
			return rebuild(sub);
		}
		if (value instanceof List<?> list) {
			List<Object> copy = new ArrayList<>(list.size());
			for (Object element : list) {
				copy.add(rebuildValue(element));
			}
			return copy;
		}
		return value;
	}
}
