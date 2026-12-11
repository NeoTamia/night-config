package re.neotamia.nightconfig.toml;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.io.ParsingMode;

import java.io.StringReader;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The comments of the elements of an array of tables are folded into one comment of the key: the
 * parser builds it once, so the time it takes grows with the size of the file, not with its square.
 * A table declared below an element goes to the last element without reading the others. The
 * bounds are far above the time a linear parse takes, a few hundred milliseconds at most, and far
 * below the minutes a quadratic one would.
 *
 * @author NeoTamia
 */
public class TomlParsingTimeTest {

	@Test
	public void testTheCommentsOfManyElementsAreReadInLinearTime() {
		int elements = 100_000;
		StringBuilder text = new StringBuilder();
		for (int i = 0; i < elements; i++) {
			text.append("# element ").append(i).append("\n[[x]] # inline ").append(i)
					.append("\nv = ").append(i).append('\n');
		}

		CommentedConfig config = assertTimeoutPreemptively(Duration.ofSeconds(10),
				() -> new TomlParser().parse(new StringReader(text.toString())));

		assertEquals(elements, config.<List<?>>get("x").size());
		String comment = config.getComment("x");
		assertTrue(comment.startsWith("element 0\nelement 1\ninline 1\n"),
				comment.substring(0, 40));
		assertTrue(comment.endsWith("element 99999\ninline 99999"));
	}

	@Test
	public void testTheTablesBelowManyElementsAreReadInLinearTime() {
		int elements = 100_000;
		StringBuilder text = new StringBuilder();
		for (int i = 0; i < elements; i++) {
			text.append("[[arr]]\nk = ").append(i)
					.append("\n[arr.sub]\nx = 1\n[[arr.list]]\ny = 1\n");
		}

		for (ParsingMode mode : ParsingMode.values()) {
			CommentedConfig config = CommentedConfig.inMemory();
			config.set("other", 0);
			assertTimeoutPreemptively(Duration.ofSeconds(10),
					() -> new TomlParser().parse(new StringReader(text.toString()), config, mode),
					mode.name());

			List<CommentedConfig> arr = config.get("arr");
			assertEquals(elements, arr.size(), mode.name());
			assertEquals(elements - 1, arr.getLast().<Integer>get("k"), mode.name());
			assertEquals(1, arr.getLast().<Integer>get("sub.x"), mode.name());
		}
	}
}
