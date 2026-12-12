import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.DynamicContainer.dynamicContainer;
import static org.junit.jupiter.api.DynamicTest.dynamicTest;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.MalformedInputException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Supplier;

import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.io.ParsingException;
import re.neotamia.nightconfig.core.io.ParsingMode;
import re.neotamia.nightconfig.toml.TomlFormat;
import re.neotamia.nightconfig.toml.TomlParser;
import re.neotamia.nightconfig.toml.TomlVersion;
import re.neotamia.nightconfig.toml.TomlWriter;

/**
 * Reads the files of toml-test in MERGE and ADD, into an empty configuration, into one that holds
 * other values, again into the configuration they were read into, and over the values of the
 * beginning of the same file: each mode accepts and refuses the files REPLACE accepts and refuses,
 * and gives what REPLACE gives into an empty configuration.
 */
public class TomlParsingModeStandardTests {

	private static final Path TOML_TEST_DIR =
			Path.of("src/test/resources/toml-test/tests").toAbsolutePath();
	private static final ParsingMode[] MERGE_AND_ADD = {ParsingMode.MERGE, ParsingMode.ADD};

	private static final Map<String, Supplier<Config>> DESTINATIONS = Map.of(
			"commented", CommentedConfig::inMemory,
			"plain", Config::inMemory,
			"concurrent", CommentedConfig::inMemoryConcurrent,
			"toml", () -> TomlFormat.instance().createConfig());

	@TestFactory
	public List<? extends DynamicNode> testParsingModes() throws IOException {
		var validTests = new ArrayList<DynamicTest>();
		var invalidTests = new ArrayList<DynamicTest>();
		for (TomlVersion version : TomlVersion.values()) {
			Path list = TOML_TEST_DIR.resolve(version == TomlVersion.v1_0
					? "files-toml-1.0.0" : "files-toml-1.1.0");
			for (String testPath : Files.readAllLines(list)) {
				if (!testPath.endsWith(".toml")) {
					continue;
				}
				String name = testPath + "(" + version + ")";
				Path file = TOML_TEST_DIR.resolve(testPath);
				if (testPath.startsWith("valid/")) {
					validTests.add(dynamicTest(name, () -> checkValid(read(file), version)));
				} else if (testPath.startsWith("invalid/")) {
					invalidTests.add(dynamicTest(name, () -> {
						String text = read(file);
						if (text != null) {
							checkInvalid(text, version);
						}
					}));
				}
			}
		}
		return List.of(dynamicContainer("valid documents in every mode", validTests),
				dynamicContainer("invalid documents in every mode", invalidTests));
	}

	/**
	 * Reads a file as text, or returns null for a file that is not valid UTF-8: the text of the
	 * tests cannot hold it, the other tests read its bytes.
	 */
	private static String read(Path file) throws IOException {
		try {
			return Files.readString(file);
		} catch (MalformedInputException e) {
			return null;
		}
	}

	/** Parses a text, and tells the result: its written form, or "refused". */
	private static String parse(Config destination, String text, ParsingMode mode,
			TomlVersion version) {
		TomlParser parser = new TomlParser();
		parser.setTomlVersion(version);
		try {
			parser.parse(new StringReader(text), destination, mode);
		} catch (ParsingException e) {
			return "refused";
		}
		return new TomlWriter().writeToString(destination);
	}

	/** The lines of a text that parse alone in REPLACE, as the beginnings of the text. */
	private static List<String> validBeginnings(String text, TomlVersion version) {
		List<String> beginnings = new ArrayList<>();
		String[] lines = text.split("(?<=\n)");
		StringBuilder beginning = new StringBuilder();
		for (int i = 0; i < lines.length - 1; i++) {
			beginning.append(lines[i]);
			String prefix = beginning.toString();
			if (!parse(CommentedConfig.inMemory(), prefix, ParsingMode.REPLACE, version)
					.equals("refused")) {
				beginnings.add(prefix);
			}
		}
		return beginnings;
	}

	private static void checkValid(String text, TomlVersion version) {
		List<String> beginnings = validBeginnings(text, version);
		DESTINATIONS.forEach((kind, destination) -> {
			String expected = parse(destination.get(), text, ParsingMode.REPLACE, version);
			for (ParsingMode mode : MERGE_AND_ADD) {
				String context = mode + " into a " + kind + " config";
				Config config = destination.get();
				for (int i = 0; i < 3; i++) {
					assertEquals(expected, parse(config, text, mode, version),
							context + ", read " + (i + 1) + " times");
				}

				Config other = destination.get();
				other.set("other-key", 1);
				parse(other, text, mode, version);
				other.remove("other-key");
				assertEquals(expected, new TomlWriter().writeToString(other),
						context + " that holds another value");

				Map<String, Object> values = values(config);
				for (String beginning : beginnings) {
					Config over = destination.get();
					parse(over, beginning, ParsingMode.REPLACE, version);
					String result = parse(over, text, mode, version);
					assertEquals(false, result.equals("refused"),
							context + " over the values of:\n" + beginning);
					if (mode == ParsingMode.MERGE) {
						assertEquals(values, values(over),
								context + " over the values of:\n" + beginning);
					}
				}
			}
		});
	}

	private static void checkInvalid(String text, TomlVersion version) {
		List<String> beginnings = validBeginnings(text, version);
		DESTINATIONS.forEach((kind, destination) -> {
			// a configuration without comments does not read all of them: it refuses what REPLACE
			// refuses
			boolean refused = parse(destination.get(), text, ParsingMode.REPLACE, version)
					.equals("refused");
			for (ParsingMode mode : MERGE_AND_ADD) {
				String context = mode + " into a " + kind + " config";
				assertEquals(refused, parse(destination.get(), text, mode, version)
						.equals("refused"), context);

				Config other = destination.get();
				other.set("other-key", 1);
				assertEquals(refused, parse(other, text, mode, version).equals("refused"),
						context + " that holds another value");

				for (String beginning : beginnings) {
					Config over = destination.get();
					parse(over, beginning, ParsingMode.REPLACE, version);
					assertEquals(refused, parse(over, text, mode, version).equals("refused"),
							context + " over the values of:\n" + beginning);
				}
			}
		});
	}

	/** The values of a configuration, as sorted maps and lists. */
	private static Map<String, Object> values(UnmodifiableConfig config) {
		Map<String, Object> map = new TreeMap<>();
		for (UnmodifiableConfig.Entry entry : config.entrySet()) {
			map.put(entry.getKey(), plain(entry.getRawValue()));
		}
		return map;
	}

	private static Object plain(Object value) {
		if (value instanceof UnmodifiableConfig table) {
			return values(table);
		}
		if (value instanceof List<?> list) {
			List<Object> items = new ArrayList<>();
			for (Object item : list) {
				items.add(plain(item));
			}
			return items;
		}
		return value;
	}
}
