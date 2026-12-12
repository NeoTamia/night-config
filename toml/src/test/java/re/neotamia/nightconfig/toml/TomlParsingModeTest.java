package re.neotamia.nightconfig.toml;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.io.ParsingException;
import re.neotamia.nightconfig.core.io.ParsingMode;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * MERGE and ADD into a configuration that already holds values: the file is read alone, as REPLACE
 * reads it, then its values are put into the destination by the mode. MERGE puts the values of the
 * file where both define one, ADD keeps the ones of the destination, and both keep the values only
 * the destination has. Reading a file again, or over the values of another file, refuses and
 * accepts the same files as reading it into an empty configuration.
 *
 * @author NeoTamia
 */
public class TomlParsingModeTest {

	private static final ParsingMode[] MERGE_AND_ADD = {ParsingMode.MERGE, ParsingMode.ADD};

	/** The kinds of destination: commented or not, concurrent or not. */
	private static final List<Supplier<Config>> DESTINATIONS = List.of(CommentedConfig::inMemory,
			Config::inMemory, CommentedConfig::inMemoryConcurrent, Config::inMemoryConcurrent,
			() -> TomlFormat.instance().createConfig());

	private static <C extends Config> C parse(C destination, String text, ParsingMode mode) {
		new TomlParser().parse(new StringReader(text), destination, mode);
		return destination;
	}

	private static String write(UnmodifiableConfig config) {
		return new TomlWriter().writeToString(config);
	}

	/** Files with headers, arrays of tables, dotted keys, inline tables and comments. */
	private static final String[] FILES = {
			"# header\n\ntitle = \"one\" # t\n\n# owner\n[owner]\nname = \"Tom\"\n\n[database]\n"
					+ "ports = [1, 2]\nenabled = true\n# footer of database\n",
			"[t]\nx = 1\n[t.u]\ny = 2\n[v.w]\nz = 3\n[v]\nq = 4\n",
			"# products\n[[products]] # first\nname = \"Hammer\"\n\n[[products]]\nname = \"Nail\"\n"
					+ "[products.dims]\nw = 1\n[[products.parts]]\np = 1\n"
					+ "[[products.parts]]\np = 2\n",
			"owner.name = \"Ann\"\nowner.dob = 1979-05-27\n[servers]\nalpha.ip = \"10.0.0.2\"\n"
					+ "beta = { ip = \"10.0.0.3\", port = 80 }\n",
			"[[a.b]]\nq = 1\n[a.b.c]\nd = 2\n[[a.b]]\nq = 3\n[a]\ne = 4\n",
			"x = [{ y = 1 }, { y = 2 }]\n[[z]]\n[[z]]\nw = 1\n# end\n",
	};

	/**
	 * Reading a file again into the configuration it was read into changes nothing, and never
	 * fails: the tables the destination holds are not tables this parse declared.
	 */
	@Test
	public void testReadingAFileAgainChangesNothing() {
		for (String text : FILES) {
			for (Supplier<Config> destination : DESTINATIONS) {
				String once = write(parse(destination.get(), text, ParsingMode.REPLACE));
				for (ParsingMode mode : MERGE_AND_ADD) {
					Config config = destination.get();
					for (int i = 0; i < 3; i++) {
						parse(config, text, mode);

						assertEquals(once, write(config), mode + " read " + (i + 1) + ": " + text);
					}
				}
			}
		}
	}

	/** The toml-test file of the reported failure: a non-empty table read again in MERGE or ADD. */
	@Test
	public void testATableWithEntriesIsReadAgain() {
		String text = "[t]\nx = 1\n";
		for (ParsingMode mode : MERGE_AND_ADD) {
			CommentedConfig config = parse(CommentedConfig.inMemory(), text, mode);

			parse(config, text, mode);

			assertEquals("[t]\n\tx = 1\n", write(config), mode.name());
		}
	}

	/**
	 * A header below a key the destination holds as an array of tables, or as a value that is not a
	 * table: MERGE puts the table of the file, ADD keeps the value of the destination. In ADD, the
	 * header no longer goes to the last element of the array of the destination.
	 */
	@Test
	public void testAHeaderBelowAValueOfTheDestinationFollowsTheMode() {
		String[] destinations = {"[[a]]\nx = 0\n[[a]]\nx = 5\n", "a = [{ x = 0 }]\n", "a = 1\n",
				"a = []\n", "a = \"s\"\n"};
		String[][] files = {
				// the file, then the table MERGE leaves at "a"
				{"[a.sub]\ny = 1\n", "{sub={y=1}}"},
				{"[[a.list]]\nz = 1\n", "{list=[{z=1}]}"},
				{"[a.b.c]\nd = 1\n", "{b={c={d=1}}}"},
				{"a.b = 1\n", "{b=1}"},
		};
		for (String before : destinations) {
			for (String[] file : files) {
				CommentedConfig merged = parse(parse(CommentedConfig.inMemory(), before,
						ParsingMode.REPLACE), file[0], ParsingMode.MERGE);
				assertEquals(file[1], tree(merged.get("a")),
						"MERGE over " + before + ": " + file[0]);

				CommentedConfig added = parse(CommentedConfig.inMemory(), before,
						ParsingMode.REPLACE);
				String expected = write(added);
				parse(added, file[0], ParsingMode.ADD);
				assertEquals(expected, write(added), "ADD over " + before + ": " + file[0]);
			}
		}
	}

	/** In one file, a header after "[[a]]" goes to the last element of the array of the file. */
	@Test
	public void testAHeaderGoesToTheLastElementOfTheArrayOfTheFile() {
		String text = "[[a]]\nx = 1\n[[a]]\nx = 2\n[a.sub]\ny = 3\n[[a.list]]\nz = 4\n";
		String expected = "[{x=1}, {list=[{z=4}], sub={y=3}, x=2}]";
		for (ParsingMode mode : ParsingMode.values()) {
			CommentedConfig config = parse(CommentedConfig.inMemory(), "o = 1\n[[a]]\nx = 0\n",
					ParsingMode.REPLACE);

			parse(config, text, mode);

			assertEquals(mode == ParsingMode.ADD ? "[{x=0}]" : expected, tree(config.get("a")),
					mode.name());
		}
	}

	/**
	 * ADD keeps the comments of the values it keeps, the comment before the key, the end of line
	 * comment and the blank lines: the comments of the file go with its values, which it drops.
	 */
	@Test
	public void testAddKeepsTheCommentsOfTheValuesItKeeps() {
		String[][] cases = {
				// the destination, the file, what ADD leaves
				{"# ca\na = 1\n", "# new\n[[a]]\nx = 1\n", "# ca\na = 1\n"},
				{"# ca\na = 1 # ia\n", "# new\na = 2 # in\n", "# ca\na = 1 # ia\n"},
				{"o = 0\n\n\n# ca\na = 1 # ia\n", "\n# new\na = 2 # in\n",
						"o = 0\n\n\n# ca\na = 1 # ia\n"},
				{"# ct\n[t] # it\n\tx = 0 # ix\n",
						"# new\n[t] # in\nx = 1 # in\n# cy\ny = 2 # iy\n",
						"# ct\n[t] # it\n\tx = 0 # ix\n\t# cy\n\ty = 2 # iy\n"},
				{"# ca\n[[a]] # ia\n\tx = 0\n", "# new\n[[a]] # in\nx = 1\n",
						"# ca\n[[a]] # ia\n\tx = 0\n"},
				{"# ca\na = 1 # ia\n", "# new\n[a.b] # in\nc = 1\n", "# ca\na = 1 # ia\n"},
		};
		for (String[] c : cases) {
			CommentedConfig config = parse(CommentedConfig.inMemory(), c[0], ParsingMode.REPLACE);

			parse(config, c[1], ParsingMode.ADD);

			assertEquals(c[2], write(config), c[0] + " + " + c[1]);
		}
	}

	/**
	 * MERGE puts the comments of the file with its values, and keeps the comments of the
	 * destination where the file has none.
	 */
	@Test
	public void testMergePutsTheCommentsOfTheFile() {
		String[][] cases = {
				{"# ca\na = 1 # ia\n", "# new\na = 2 # in\n", "# new\na = 2 # in\n"},
				{"# ca\na = 1 # ia\n", "a = 2\n", "# ca\na = 2 # ia\n"},
				{"# ca\na = 1\n", "# new\n[[a]] # in\nx = 1\n", "# new\n[[a]] # in\n\tx = 1\n"},
				{"# ct\n[t] # it\n\tx = 0 # ix\n", "# new\n[t]\nx = 1\n# cy\ny = 2 # iy\n",
						"# new\n[t] # it\n\tx = 1 # ix\n\t# cy\n\ty = 2 # iy\n"},
		};
		for (String[] c : cases) {
			CommentedConfig config = parse(CommentedConfig.inMemory(), c[0], ParsingMode.REPLACE);

			parse(config, c[1], ParsingMode.MERGE);

			assertEquals(c[2], write(config), c[0] + " + " + c[1]);
		}
	}

	/**
	 * A file that is invalid by itself is refused in every mode, whatever the destination holds:
	 * the file is checked against its own values, not against the ones ADD keeps. From toml-test:
	 * array/extending-table, inline-table/overwrite-02 to 05 and 09.
	 */
	@Test
	public void testAnInvalidFileIsRefusedOverTheValuesOfTheDestination() {
		String[][] cases = {
				// the file, then what the destination holds
				{"a = [{ b = 1 }]\n[a.c]\nfoo = 1\n", "a = [{ b = 0 }]\n"},
				{"a = [{ b = 1 }]\n[a.c]\nfoo = 1\n", "a = 1\n"},
				{"a = [{ b = 1 }]\n[a.c]\nfoo = 1\n", "[a]\nx = 0\n"},
				{"a={}\n[a.b]\n", "[a]\nx = 0\n"},
				{"a={}\n[a.b]\n", "a = 1\n"},
				{"a = { b = 1 }\na.b = 2\n", "[a]\nb = 0\n"},
				{"inline-t = { nest = {} }\n\n[[inline-t.nest]]\n", "[[inline-t.nest]]\n"},
				{"inline-t = { nest = {} }\n\n[inline-t.nest]\n", "[inline-t.nest]\n"},
				{"[tab.nested]\ninline-t = { nest = {} }\n\n[tab]\nnested.inline-t.nest = 2\n",
						"[tab.nested.inline-t]\nnest = 0\n"},
		};
		for (String[] c : cases) {
			for (ParsingMode mode : ParsingMode.values()) {
				CommentedConfig config = parse(CommentedConfig.inMemory(), c[1],
						ParsingMode.REPLACE);
				String before = write(config);

				assertThrows(ParsingException.class, () -> parse(config, c[0], mode),
						mode + " over " + c[1] + ": " + c[0]);
				if (mode != ParsingMode.REPLACE) {
					// the destination is changed only by a file that is read to its end
					assertEquals(before, write(config), mode + " over " + c[1] + ": " + c[0]);
				}
			}
		}
	}

	/**
	 * A file that is refused leaves the header and the footer of the destination as they were,
	 * and so does a file read over a destination without them: they are put with the values, once
	 * the file is read to its end.
	 */
	@Test
	public void testAnInvalidFileLeavesTheHeaderAndTheFooterOfTheDestination() {
		String text = "# H2\n\nx = 2\n[t]\ny = 1\n[t]\nz = 2\n\n# F2\n";
		for (String before : new String[] {"# H\n\no = 0\n\n# F\n", "o = 0\n"}) {
			for (ParsingMode mode : MERGE_AND_ADD) {
				for (Supplier<Config> destination : DESTINATIONS) {
					Config config = parse(destination.get(), before, ParsingMode.REPLACE);
					String expected = write(config);

					assertThrows(ParsingException.class, () -> parse(config, text, mode),
							mode + " over " + before);

					assertEquals(expected, write(config), mode + " over " + before);
				}
			}
		}
	}

	/**
	 * A file that holds a bare marker and nothing else has no footer, not an empty one: MERGE and
	 * ADD keep the footer of the destination, and REPLACE takes the footer of the file, here none.
	 */
	@Test
	public void testAFileOfABareMarkerOnlyKeepsTheFooterOfTheDestination() {
		String before = "a = 1\n\n# footer\n";
		for (String text : new String[] {"#\n", "#   \n"}) {
			for (ParsingMode mode : MERGE_AND_ADD) {
				for (Supplier<Config> destination : DESTINATIONS) {
					Config config = parse(destination.get(), before, ParsingMode.REPLACE);
					String expected = write(config);

					parse(config, text, mode);

					assertEquals(expected, write(config), mode + " over " + text);
				}
			}
			Config replaced = parse(CommentedConfig.inMemory(), before, ParsingMode.REPLACE);

			parse(replaced, text, ParsingMode.REPLACE);

			assertEquals("", write(replaced), "REPLACE over " + text);
		}
	}

	/**
	 * A file whose footer holds bare markers and nothing else is written back as it is when it is
	 * read again with REPLACE: the TOML writer writes such a footer, so a REPLACE keeps it. MERGE
	 * and ADD have no footer to put, and keep the one of the destination.
	 */
	@Test
	public void testAFooterOfBareMarkersSurvivesAReplace() {
		List<Supplier<Config>> commentedDestinations = List.of(CommentedConfig::inMemory,
				CommentedConfig::inMemoryConcurrent);
		for (String text : new String[] {"a = 1\n#\n#\n", "a = 1\n\n#\n#\n", "a = 1\n#\n#\n#\n"}) {
			for (Supplier<Config> destination : commentedDestinations) {
				Config config = parse(destination.get(), text, ParsingMode.REPLACE);

				assertEquals(text, write(config), "REPLACE of " + text);
			}
		}
		String before = "a = 1\n\n# footer\n";
		for (String text : new String[] {"#\n#\n", "#\n#\n#\n"}) {
			for (ParsingMode mode : MERGE_AND_ADD) {
				for (Supplier<Config> destination : DESTINATIONS) {
					Config config = parse(destination.get(), before, ParsingMode.REPLACE);
					String expected = write(config);

					parse(config, text, mode);

					assertEquals(expected, write(config), mode + " over " + text);
				}
			}
		}
	}

	/**
	 * A file read over the values of another one: MERGE gives the values of the second file where
	 * both define one, ADD the ones of the first, and both keep the values only one of them has;
	 * the tables both define are merged. Reading the second file again changes nothing.
	 */
	@Test
	public void testAFileReadOverTheValuesOfAnotherFollowsTheMode() {
		for (String first : FILES) {
			for (String second : FILES) {
				Map<String, Object> a = map(parse(CommentedConfig.inMemory(), first,
						ParsingMode.REPLACE));
				Map<String, Object> b = map(parse(CommentedConfig.inMemory(), second,
						ParsingMode.REPLACE));
				for (ParsingMode mode : MERGE_AND_ADD) {
					String expected = merge(a, b, mode).toString();
					for (Supplier<Config> destination : DESTINATIONS) {
						Config config = parse(destination.get(), first, ParsingMode.REPLACE);
						for (int i = 0; i < 3; i++) {
							parse(config, second, mode);

							assertEquals(expected, map(config).toString(),
									mode + " read " + (i + 1) + ": " + second + " over " + first);
						}
					}
				}
			}
		}
	}

	/**
	 * What the modes give, on plain maps: a table both define is merged, any other value both
	 * define is the one of the second file in MERGE, the one of the first in ADD. The files hold no
	 * inline table where another one holds a table, which would be put whole.
	 */
	@SuppressWarnings("unchecked")
	private static Map<String, Object> merge(Map<String, Object> first, Map<String, Object> second,
			ParsingMode mode) {
		Map<String, Object> result = new TreeMap<>(first);
		second.forEach((key, value) -> {
			Object existing = first.get(key);
			if (existing instanceof Map<?, ?> table && value instanceof Map<?, ?> other) {
				result.put(key,
						merge((Map<String, Object>)table, (Map<String, Object>)other, mode));
			} else if (existing == null || mode == ParsingMode.MERGE) {
				result.put(key, value);
			}
		});
		return result;
	}

	/** The values of a configuration, as sorted maps and lists. */
	private static Map<String, Object> map(UnmodifiableConfig config) {
		Map<String, Object> map = new TreeMap<>();
		for (UnmodifiableConfig.Entry entry : config.entrySet()) {
			map.put(entry.getKey(), plain(entry.getRawValue()));
		}
		return map;
	}

	private static Object plain(Object value) {
		if (value instanceof UnmodifiableConfig table) {
			return map(table);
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

	private static String tree(Object value) {
		return String.valueOf(plain(value));
	}
}
