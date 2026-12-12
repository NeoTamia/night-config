package re.neotamia.nightconfig.toml;

import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.InMemoryCommentedFormat;
import re.neotamia.sharedtests.TestEnum;
import re.neotamia.nightconfig.core.concurrent.StampedConfig;
import re.neotamia.nightconfig.core.concurrent.SynchronizedConfig;
import re.neotamia.nightconfig.core.file.FileNotFoundAction;
import re.neotamia.nightconfig.core.io.AdditionalCharsets;
import re.neotamia.nightconfig.core.io.ParsingException;
import re.neotamia.nightconfig.core.io.ParsingMode;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.HashMap;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;
	import re.neotamia.nightconfig.core.CommentTarget;
	import re.neotamia.nightconfig.core.CommentPosition;

/**
 * @author TheElectronWill
 */
public class TomlParserTest {

	private static void parseAndPrint(String tomlString) {
		TomlParser parser = new TomlParser();
		CommentedConfig parsed = parser.parse(new StringReader(tomlString));
		System.out.println("parsed: " + parsed);
	}

	@Test
	public void utf8WithByteOrderMark() {
		var parser = new TomlParser();
		byte[] utf8WithBom = { (byte) 0xEF, (byte) 0xBB, (byte) 0xBF, 'k', '=', '1' };
		byte[] utf8WithoutBom = { 'k', '=', '1' };
		var config = parseBytes(parser, utf8WithBom, AdditionalCharsets.UTF_8_BOM);
		assertEquals(1, config.getInt("k"));
		assertEquals(1, config.size());

		config = parseBytes(parser, utf8WithoutBom, AdditionalCharsets.UTF_8_BOM);
		assertEquals(1, config.getInt("k"));
		assertEquals(1, config.size());
	}

	@Test
	public void utf8Or16MaybeBOM() {
		var parser = new TomlParser();
		byte[] utf16WithBomBe = { (byte) 0xFE, (byte) 0xFF, 0, 'k', 0, '=', 0, '1' };
		byte[] utf16WithBomLe = { (byte) 0xFF, (byte) 0xFE, 'k', 0, '=', 0, '1', 0 };
		byte[] utf8WithoutBom = { 'k', '=', '1' }; // UTF-16 without bom is not supported here
		var config = parseBytes(parser, utf16WithBomBe, AdditionalCharsets.UTF_8_OR_16);
		assertEquals(1, config.getInt("k"));
		assertEquals(1, config.size());

		config = parseBytes(parser, utf16WithBomLe, AdditionalCharsets.UTF_8_OR_16);
		assertEquals(1, config.getInt("k"));
		assertEquals(1, config.size());

		config = parseBytes(parser, utf8WithoutBom, AdditionalCharsets.UTF_8_OR_16);
		assertEquals(1, config.getInt("k"));
		assertEquals(1, config.size());
	}

	@Test
	public void utf16WithByteOrderMark() {
		var parser = new TomlParser();
		byte[] withBomBe = { (byte) 0xFE, (byte) 0xFF, 0, 'k', 0, '=', 0, '1' };
		byte[] withBomLe = { (byte) 0xFF, (byte) 0xFE, 'k', 0, '=', 0, '1', 0 };
		byte[] withoutBom = { 0, 'k', 0, '=', 0, '1' };
		var config = parseBytes(parser, withBomBe, StandardCharsets.UTF_16);
		assertEquals(1, config.getInt("k"));
		assertEquals(1, config.size());

		config = parseBytes(parser, withBomLe, StandardCharsets.UTF_16);
		assertEquals(1, config.getInt("k"));
		assertEquals(1, config.size());

		config = parseBytes(parser, withoutBom, StandardCharsets.UTF_16);
		assertEquals(1, config.getInt("k"));
		assertEquals(1, config.size());
	}

	CommentedConfig parseBytes(TomlParser parser, byte[] bytes, Charset charset) {
		return parser.parse(new ByteArrayInputStream(bytes), charset);
	}

	@Test
	public void readOfficialExample() {
		File f = new File("example.toml");
		CommentedConfig parsed = new TomlParser().parse(f, FileNotFoundAction.THROW_ERROR, StandardCharsets.UTF_8);
		Util.checkExample(parsed);
	}

	@Test
	public void utf8Or16ReadOfficialExample() {
		File f = new File("example.toml");
		var parsed = new TomlParser().parse(f, FileNotFoundAction.THROW_ERROR, AdditionalCharsets.UTF_8_OR_16);
		Util.checkExample(parsed);

		parsed = new TomlParser().parse(f, FileNotFoundAction.THROW_ERROR, AdditionalCharsets.UTF_8_BOM);
		Util.checkExample(parsed);
	}

	@Test
	public void readToSynchronizedConfig() {
		File f = new File("example.toml");
		SynchronizedConfig config = new SynchronizedConfig(
				InMemoryCommentedFormat.defaultInstance(), HashMap::new);
		new TomlParser().parse(f, config, ParsingMode.REPLACE, FileNotFoundAction.THROW_ERROR);
		Util.checkExample(config);
	}

	@Test
	public void readToStampedConfig() {
		File f = new File("example.toml");
		StampedConfig config = new StampedConfig(InMemoryCommentedFormat.defaultInstance(),
				HashMap::new);
		new TomlParser().parse(f, config, ParsingMode.REPLACE, FileNotFoundAction.THROW_ERROR);
		Util.checkExample(config);
	}

	@Test
	public void readWriteReadAgain() {
		File file = new File("test.toml");
		CommentedConfig parsed = new TomlParser().parse(file, FileNotFoundAction.THROW_ERROR);

		System.out.println("--- parsed --- \n" + parsed);
		System.out.println("--------------------------------------------");
		assertNull(parsed.getComment("without_comment"));
		// the comment above the key and the one at the end of its line are two positions, they are no
		// longer merged in the same text
		assertEquals("CommentA", parsed.getComment("with_comments"));
		assertEquals("CommentB", parsed.getCommentLayout()
				.getComment("with_comments", CommentTarget.VALUE, CommentPosition.INLINE));
		assertEquals(TestEnum.A, parsed.getEnum("enum", TestEnum.class));

		java.io.StringWriter sw = new StringWriter();
		TomlWriter writer = new TomlWriter();
		writer.write(parsed, sw);
		System.out.println("--- written --- \n" + sw);
		System.out.println("--------------------------------------------");

		CommentedConfig reparsed = new TomlParser().parse(new StringReader(sw.toString()));
		System.out.println("--- reparsed --- \n" + reparsed);
		assertEquals(parsed, reparsed);
	}

	@Test
	public void readInvalidString() {
		assertThrows(ParsingException.class, this::testAlreadyDefinedTable);
		assertThrows(ParsingException.class, this::testAlreadyDefinedTable2);
		assertThrows(ParsingException.class, this::testAlreadyDefinedKey);
		assertThrows(ParsingException.class, this::testAlreadyDefinedKeyInline);
		assertThrows(ParsingException.class, this::testAlreadyDefinedKeyInlineDotted);
		assertThrows(ParsingException.class, this::testInvalidKeyValueSeparator);
		assertThrows(ParsingException.class, this::testInvalidArrayValueSeparator);
		assertThrows(ParsingException.class, this::testInvalidArrayDoubleComma);
		assertThrows(ParsingException.class, this::testInvalidInlineEntrySeparator);
		assertThrows(ParsingException.class, this::testInvalidNotAComment);
		assertThrows(ParsingException.class, this::testInvalidNotAComment2);
		assertThrows(ParsingException.class, this::testInvalidUnquotedString);
		assertThrows(ParsingException.class, this::testInvalidTableDeclaration);
		assertThrows(ParsingException.class, this::testInvalidTableDeclaration2);
		assertThrows(ParsingException.class, this::testInvalidTableDeclaration3);
		assertThrows(ParsingException.class, this::testInvalidTableDeclaration4);
		assertThrows(ParsingException.class, this::testInvalidTableDeclaration5);
		assertThrows(ParsingException.class, this::testInvalidTableDeclaration6);
		assertThrows(ParsingException.class, this::testInvalidTableDeclaration7);
		assertThrows(ParsingException.class, this::testInvalidTableArrayDeclaration);
		assertThrows(ParsingException.class, this::testInvalidTableArrayDeclaration2);
		assertThrows(ParsingException.class, this::testMixedArraySubtableTable);
		assertThrows(ParsingException.class, this::testMixedArraySubtablePrimitive);
		assertThrows(ParsingException.class, this::testInlineTableArraySubtable);
		assertThrows(ParsingException.class, this::testInlineTableArraySubtable2);
		assertThrows(ParsingException.class, this::testInvalidTrailingCommaInInlineTable);
		assertThrows(ParsingException.class, this::testInvalidOnlyCommaInInlineTable);
	}

	private void testAlreadyDefinedTable() {
		String toml = """
                string = "value"
                [table.subTable.subDefinedFirst]
                   test = 'success'
                [table.subTable]
                    subDefinedFirst = {}\
                \r
                # 'key' = 0.2""";
		parseAndPrint(toml);
	}

	private void testAlreadyDefinedTable2() {
		String toml = """
                string = "value"
                [table.subTable]
                   test = 'success'
                [table.subTable]
                   subDefinedFirst = {}""";
		parseAndPrint(toml);
	}

	private void testAlreadyDefinedKey() {
		String toml = """
                string = "value"
                test = 'success'
                test = 'already defined!'""";
		parseAndPrint(toml);
	}

	private void testAlreadyDefinedKeyInline() {
		String toml = "string = \"value\"\n"
				+ "inline = {test = 'success', test = 'already defined!'}";
		parseAndPrint(toml);
	}

	private void testAlreadyDefinedKeyInlineDotted() {
		parseAndPrint("tbl = { a.b = \"a_b\", a.b.c = \"a_b_c\" }");
	}

	private void testInvalidKeyValueSeparator() {
		String toml = "string : \"value\"\n";
		parseAndPrint(toml);
	}

	private void testInvalidArrayValueSeparator() {
		String toml = "array = [0,1,2,3;4]\n";
		parseAndPrint(toml);
	}

	private void testInvalidArrayDoubleComma() {
		parseAndPrint("bad_array = [1,2,,]");
	}

	private void testInvalidNotAComment() {
		String toml = "value = 'literal string' this is not a real comment";
		parseAndPrint(toml);
	}

	private void testInvalidNotAComment2() {
		String toml = "value = 2.7 this is not a real comment";
		parseAndPrint(toml);
	}

	private void testInvalidUnquotedString() {
		String toml = "string = this is invalid";
		parseAndPrint(toml);
	}

	private void testInvalidInlineEntrySeparator() {
		String toml = "inlineTable = {a = 1; b = 2}\n";
		parseAndPrint(toml);
	}

	private void testInvalidTableDeclaration() {
		String toml = "[missing.closing.bracket \n";
		parseAndPrint(toml);
	}

	private void testInvalidTableDeclaration2() {
		String toml = "[]\n";
		parseAndPrint(toml);
	}

	private void testInvalidTableDeclaration3() {
		String toml = "[.]\n";
		parseAndPrint(toml);
	}

	private void testInvalidTableDeclaration4() {
		String toml = "[a.]\n";
		parseAndPrint(toml);
	}

	private void testInvalidTableDeclaration5() {
		String toml = "[.a]\n";
		parseAndPrint(toml);
	}

	private void testInvalidTableDeclaration6() {
		String toml = "[a.b..'']\n";
		parseAndPrint(toml);
	}

	private void testInvalidTableDeclaration7() {
		String toml = "[ 	]\n";
		parseAndPrint(toml);
	}

	private void testInvalidTableArrayDeclaration() {
		String toml = "[[missing.closing.brackets \n";
		parseAndPrint(toml);
	}

	private void testInvalidTrailingCommaInInlineTable() {
		parseAndPrint("a = { wrong = 1, }");
	}

	private void testInvalidOnlyCommaInInlineTable() {
		parseAndPrint("a = {,}");
	}

	private void testInvalidTableArrayDeclaration2() {
		String toml = "[[missing.closing.bracket] \n";
		parseAndPrint(toml);
	}

	private void testMixedArraySubtableTable() {
		String toml = """
                array = [{}, 42, {}]
                [array.subtable]
                   test = 'success'
                """;
		parseAndPrint(toml);
	}

	private void testMixedArraySubtablePrimitive() {
		String toml = """
                array = [{}, 42]
                [array.subtable]
                   test = 'success'
                """;
		parseAndPrint(toml);
	}

	private void testInlineTableArraySubtable() {
		String toml = """
                array_full_inline = [{}, {}]
                [array_full_inline.subtable]
                   test = 'success'
                """;
		parseAndPrint(toml);
	}

	private void testInlineTableArraySubtable2() {
		String toml = """
                array_full_inline = [{}, {}]
                [array_full_inline.sub2.subtable]
                   test = 'success'
                """;
		parseAndPrint(toml);
	}

	@Test
	public void testInlineTables() {
		String toml = "dotted_key_in_inline_table = { version.number = \"1.2.3\", \"a.b.c\" = \"normal key\" }";
		CommentedConfig config = new TomlParser().parse(toml);
		CommentedConfig sub = config.get("dotted_key_in_inline_table");
		assertEquals(2, sub.size());
		assertEquals("1.2.3", sub.get(Arrays.asList("version", "number")));
		assertEquals("normal key", sub.get(Arrays.asList("a.b.c")));
	}

	@Test
	public void readTomlExamplev1_1() {
		File f = new File("update_v1.1.toml");
		TomlParser parser = new TomlParser();
		parser.setTomlVersion(TomlVersion.v1_1);
		CommentedConfig config = parser.parse(f, FileNotFoundAction.THROW_ERROR, StandardCharsets.UTF_8);
		assertEquals("a string", config.get("tbl.key"));
		assertEquals(1, config.getInt("tbl.moar-tbl.key"));
		assertEquals("null byte: " + String.valueOf((char)0) + "; letter a: a", config.get("null"));
		assertEquals(String.valueOf((char)0x1B) + "[", config.get("csi"));
		assertEquals(LocalDateTime.of(2010, 02, 03, 14, 15, 00), config.get("dt"));
		assertEquals(LocalTime.of(14, 15, 00), config.get("t"));
	}

	@Test
	public void testValidTrailingHexE() {
		var config = new TomlParser().parse("mask = 0x0000000E");
		assertEquals(14, config.getInt("mask"));
	}

	@Test
	public void testTheEndOfLineCommentIsNotMergedWithTheOneAbove() {
		CommentedConfig config = new TomlParser().parse("# above a\na = 1 # inline a\n");

		assertEquals("above a", config.getComment("a"));
		assertEquals("inline a", config.getCommentLayout()
				.getComment("a", CommentTarget.VALUE, CommentPosition.INLINE));
	}

	@Test
	public void testTheTextIsKeptAfterTheMarkerAndOneSpace() {
		CommentedConfig config = new TomlParser().parse("#  above a\na = 1\n");

		// the marker and a single space are removed, the rest is kept as it is
		assertEquals(" above a", config.getComment("a"));
	}

	@Test
	public void testControlCharactersInCommentsAreRefused() {
		String toml = "# comment with " + (char) 1 + " control\na = 1\n";

		assertThrows(ParsingException.class, () -> new TomlParser().parse(toml));
	}

	/** A file may end with the declaration of a table, without a newline after it. */
	@Test
	public void testATableDeclarationOnTheLastLineWithoutNewlineIsRead() {
		String[][] cases = {
				{"[t]", "t = {}\n"},
				{"[t]  ", "t = {}\n"},
				{"x = 1\r\n[t]", "x = 1\nt = {}\n"},
				{"[[a]]", "[[a]]\n"},
				{"[[a]]\nk = 1\n[[a]]", "[[a]]\n\tk = 1\n[[a]]\n"},
		};
		for (String[] c : cases) {
			assertEquals(c[1], writeRead(c[0]), c[0]);
		}
		CommentedConfig config = new TomlParser().parse("[t] # c");
		assertEquals("c", config.getCommentLayout()
				.getComment("t", CommentTarget.KEY, CommentPosition.INLINE));
		assertEquals(0, config.<CommentedConfig>get("t").size());
	}

	@Test
	public void testTheCharacterAfterAnEntryIsNamedInTheError() {
		ParsingException exception = assertThrows(ParsingException.class,
				() -> new TomlParser().parse("a = \"s\" x\n"));

		assertTrue(exception.getMessage().startsWith("Invalid character 'x' after table entry"),
				exception.getMessage());
	}

	/**
	 * A table declared over a value of the destination that is not a table: MERGE puts the table of
	 * the file, ADD keeps the value, and the entries of the table are read in both modes.
	 */
	@Test
	public void testATableDeclaredOverAValueThatIsNotATableFollowsTheParsingMode() {
		String[] texts = {"[t]", "[t]\n", "x = 2\n[t]", "[t]\ny = 1\n",
				"[t]\ny = 1\n[u]\nz = 3\n"};
		for (String text : texts) {
			CommentedConfig merged = CommentedConfig.inMemory();
			merged.set("t", 1);
			new TomlParser().parse(new StringReader(text), merged, ParsingMode.MERGE);

			CommentedConfig table = merged.get("t");
			assertEquals(text.contains("y = 1") ? 1 : 0, table.size(), text);
			assertEquals(text.contains("[u]") ? 3 : null, merged.<Integer>get("u.z"), text);

			CommentedConfig added = CommentedConfig.inMemory();
			added.set("t", 1);
			new TomlParser().parse(new StringReader(text), added, ParsingMode.ADD);

			assertEquals(1, added.<Integer>get("t"), text);
			assertEquals(text.contains("[u]") ? 3 : null, added.<Integer>get("u.z"), text);
			assertEquals(text.contains("x = 2") ? 2 : null, added.<Integer>get("x"), text);
		}
	}

	/**
	 * A dotted key cannot add to or overwrite a value of an inline table, outside or inside another
	 * inline table, in any parsing mode; a dotted key inside an inline table still builds tables.
	 */
	@Test
	public void testADottedKeyCannotModifyAnInlineTable() {
		String[] invalid = {"c = {a.b = 1}\nc.a.b = 2\n", "c = {a = 1}\nc.b = 2\n",
				"[p]\nt = {n = 1}\nt.e = false\n", "t = {i = {d = 1}, i.c = 2}\n",
				"t = {f = {a.c = 1}, f.a.t = {s = true}}\n"};
		for (String text : invalid) {
			for (ParsingMode mode : ParsingMode.values()) {
				ParsingException exception = assertThrows(ParsingException.class,
						() -> new TomlParser().parse(new StringReader(text),
								CommentedConfig.inMemory(), mode), text + " " + mode);
				assertTrue(exception.getMessage().startsWith("Cannot modify an inline table"),
						exception.getMessage());
			}
		}
		CommentedConfig config = new TomlParser().parse("a = {b.c = 1, b.d = 2}\ne.f = {g = 1}\ne.h = 2\n");
		assertEquals(1, config.<Integer>get("a.b.c"));
		assertEquals(2, config.<Integer>get("a.b.d"));
		assertEquals(2, config.<Integer>get("e.h"));
	}

	/** A character that cannot be read is shown as its code in an error, not as itself. */
	@Test
	public void testACharacterThatCannotBeReadIsEscapedInTheError() {
		ParsingException exception = assertThrows(ParsingException.class,
				() -> new TomlParser().parse("a = \"s\" \u0000\n"));
		assertTrue(exception.getMessage()
						.startsWith("Invalid character '\\u0000' after table entry"),
				exception.getMessage());

		exception = assertThrows(ParsingException.class,
				() -> new TomlParser().parse("x = { a = 1\n}"));
		assertTrue(exception.getMessage().startsWith("Invalid entry separator '\\n'"),
				exception.getMessage());

		exception = assertThrows(ParsingException.class,
				() -> new TomlParser().parse("[t] \uFFFD\n"));
		assertTrue(exception.getMessage().startsWith("Invalid character '\\uFFFD' after a table"),
				exception.getMessage());
	}

	@Test
	public void testAnArrayCutByTheEndOfTheDataIsRefused() {
		for (String text : new String[] {"x = [", "x = [1", "x = [1,", "x = [1, # c\n"}) {
			ParsingException exception = assertThrows(ParsingException.class,
					() -> new TomlParser().parse(text), text);
			assertTrue(exception.getMessage().contains("the data ends inside it"),
					exception.getMessage());
		}
	}

	private static CommentedConfig parseInto(CommentedConfig destination, String text,
			ParsingMode mode) {
		new TomlParser().parse(new StringReader(text), destination, mode);
		return destination;
	}

	/** The tables of an array of tables, as text: "{x=1}" per element. */
	private static String elements(Object value) {
		if (!(value instanceof java.util.List<?> list)) {
			return String.valueOf(value);
		}
		StringBuilder text = new StringBuilder("[");
		for (Object item : list) {
			text.append(item instanceof CommentedConfig table ? table.valueMap().toString() : item)
					.append(';');
		}
		return text.append(']').toString();
	}

	/**
	 * An array of tables declared over a value of the destination: MERGE puts the array of the
	 * file, ADD keeps the value, REPLACE starts from an empty destination. The elements are never
	 * added to a list the destination held before.
	 */
	@Test
	public void testAnArrayOfTablesDeclaredOverAValueOfTheDestinationFollowsTheParsingMode() {
		String text = "[[a]]\nx = 1\n";
		Object[][] cases = {
				// the value before, then what MERGE, ADD and REPLACE leave
				{1, "[{x=1};]", "1", "[{x=1};]"},
				{java.util.List.of(1, 2), "[{x=1};]", "[1;2;]", "[{x=1};]"},
				{null, "[{x=1};]", "[{x=1};]", "[{x=1};]"},
		};
		for (Object[] c : cases) {
			for (int i = 0; i < 3; i++) {
				ParsingMode mode = ParsingMode.values()[i];
				String expected = (String) c[mode == ParsingMode.MERGE ? 1
						: mode == ParsingMode.ADD ? 2 : 3];
				CommentedConfig destination = CommentedConfig.inMemory();
				destination.set("other", 0);
				if (c[0] != null) {
					destination.set("a", c[0] instanceof java.util.List<?> l
							? new java.util.ArrayList<>(l) : c[0]);
				}

				parseInto(destination, text, mode);

				assertEquals(expected, elements(destination.get("a")), mode + " over " + c[0]);
			}
		}
	}

	@Test
	public void testAnArrayOfTablesOfAPreviousParseIsReplacedOrKept() {
		for (ParsingMode mode : ParsingMode.values()) {
			CommentedConfig destination = parseInto(CommentedConfig.inMemory(),
					"other = 0\n[[a]]\nx = 0\n", ParsingMode.MERGE);

			parseInto(destination, "[[a]]\nx = 1\n", mode);

			assertEquals(mode == ParsingMode.ADD ? "[{x=0};]" : "[{x=1};]",
					elements(destination.get("a")), mode.name());
		}
	}

	/** Reading the same file again gives the same arrays of tables, not longer ones. */
	@Test
	public void testReadingAFileAgainDoesNotLengthenItsArraysOfTables() {
		String text = "[[a]]\nx = 1\n[[a]]\nx = 2\n";
		for (ParsingMode mode : ParsingMode.values()) {
			CommentedConfig destination = CommentedConfig.inMemory();
			for (int i = 0; i < 3; i++) {
				parseInto(destination, text, mode);
			}

			assertEquals("[{x=1};{x=2};]", elements(destination.get("a")), mode.name());
		}
	}

	/**
	 * The next elements of an array of tables, and the tables declared below its last element,
	 * go to the array this parse built, even when ADD keeps the value of the destination: they
	 * are read, and none of them leaks into the destination.
	 */
	@Test
	public void testTheNextElementsGoToTheArrayOfTablesOfThisParse() {
		String text = "[[a]]\nx = 1\n[[a]]\nx = 2\n[a.sub]\ny = 3\n[[a.list]]\nz = 4\n";
		for (Object before : new Object[] {1, java.util.List.of(1, 2)}) {
			for (ParsingMode mode : ParsingMode.values()) {
				CommentedConfig destination = CommentedConfig.inMemory();
				destination.set("other", 0);
				destination.set("a", before instanceof java.util.List<?> l
						? new java.util.ArrayList<>(l) : before);

				parseInto(destination, text, mode);

				if (mode == ParsingMode.ADD) {
					assertEquals(elements(before), elements(destination.get("a")), mode.name());
				} else {
					java.util.List<CommentedConfig> a = destination.get("a");
					assertEquals(2, a.size(), mode.name());
					assertEquals(2, a.get(1).<Integer>get("x"), mode.name());
					assertEquals(3, a.get(1).<Integer>get("sub.y"), mode.name());
					assertEquals("[{z=4};]", elements(a.get(1).get("list")), mode.name());
				}
			}
		}
	}

	/** A value this parse declared is no array of tables, in every mode. */
	@Test
	public void testAnArrayOfTablesDeclaredOverAValueOfTheSameFileIsRefused() {
		String text = "a = 1\n[[a]]\nx = 1\n";
		assertThrows(ParsingException.class, () -> new TomlParser().parse(text));
		for (ParsingMode mode : ParsingMode.values()) {
			assertThrows(ParsingException.class,
					() -> parseInto(CommentedConfig.inMemory(), text, mode), mode.name());
		}
		assertThrows(ParsingException.class, () -> {
			CommentedConfig destination = CommentedConfig.inMemory();
			destination.set("other", 0);
			parseInto(destination, text, ParsingMode.REPLACE);
		});
	}

	/**
	 * A key, a table or an array of tables the file declares twice is refused in every mode, into
	 * an empty destination or not: what this parse declared is told apart from the values of the
	 * destination, which the mode replaces or keeps.
	 */
	@Test
	public void testAKeyTheFileDeclaresTwiceIsRefusedInEveryMode() {
		String[] texts = {
				"x = 1\nx = 2\n",
				"a.b = 1\na.b = 2\n",
				"a = 1\na.b = 2\n",
				"a = {b = 1, b = 2}\n",
				"a = 1\n[[a]]\nx = 1\n",
				"a = 1\n[a]\n",
				"[t]\nx = 1\n[t]\ny = 2\n",
				"[[a]]\nx = 1\n[a]\ny = 2\n",
				// toml-test: table/array-implicit, duplicate-key-03, duplicate-key-06,
				// overwrite-bool-with-array
				"[[albums.songs]]\nname = \"Glory Days\"\n\n[[albums]]\nname = \"Born\"\n",
				"[fruit]\napple.color = \"red\"\n\n[[fruit.apple]]\n",
				"[tbl]\n[[tbl]]\n",
				"a=true\n[[a]]\n",
		};
		for (String text : texts) {
			for (ParsingMode mode : ParsingMode.values()) {
				for (boolean empty : new boolean[] {true, false}) {
					CommentedConfig destination = CommentedConfig.inMemory();
					if (!empty) {
						destination.set("other", 0);
					}
					assertThrows(ParsingException.class,
							() -> parseInto(destination, text, mode),
							mode + (empty ? " into an empty config: " : ": ") + text);
				}
			}
		}
	}

	/**
	 * A header opens again only a table a header created on its path, once: a table an inline
	 * table, a dotted key or another header defined is defined twice, in every mode.
	 */
	@Test
	public void testAHeaderCannotOpenATableDefinedInlineOrByADottedKey() {
		String[] invalid = {
				"b = {}\n[b]\n",
				"\"q k\" = {}\n[\"q k\"]\n",
				"port.id = [{k7 = 1}]\n\n[port]\n",
				"'lit'.name = 0x1F\nb2.x-y7 = {}\n[b2]\n",
				"[a]\n[a]\n",
				"[a.b]\n[a]\n[a]\n",
				"[x]\nb = {}\n[x.b]\n",
		};
		for (String text : invalid) {
			for (ParsingMode mode : ParsingMode.values()) {
				CommentedConfig destination = CommentedConfig.inMemory();
				destination.set("other", 0);
				assertThrows(ParsingException.class, () -> parseInto(destination, text, mode),
						mode + ": " + text);
			}
		}
		String[] valid = {
				"[a.b]\nq = 1\n[a]\nx = 2\n",
				"[[a.b]]\nq = 1\n[a]\nx = 2\n",
				"[a.b.c]\n[a.b]\n[a]\n",
				"[fruit]\napple.color = \"red\"\n[fruit.apple.texture]\nsmooth = true\n",
		};
		for (String text : valid) {
			for (ParsingMode mode : ParsingMode.values()) {
				assertDoesNotThrow(() -> parseInto(CommentedConfig.inMemory(), text, mode),
						mode + ": " + text);
			}
		}
	}

	/**
	 * A dotted key defines every table it traverses, the ones it creates and the ones a header
	 * created on its path: a header no longer opens again an implicit table that a dotted key
	 * extended. Another header may still extend that table.
	 */
	@Test
	public void testADottedKeyDefinesTheTablesItTraverses() {
		String[] invalid = {
				"[a.b.c]\n[a]\nb.x.y = 1\n[a.b]\n",
				"[a.b.c]\n[a]\nb.x = 1\n[a.b]\n",
		};
		for (String text : invalid) {
			for (ParsingMode mode : ParsingMode.values()) {
				assertThrows(ParsingException.class,
						() -> parseInto(CommentedConfig.inMemory(), text, mode),
						mode + ": " + text);
			}
		}
		String[] valid = {
				"[a.b]\n[a]\n",
				"[a.b.c]\n[a.b]\n[a]\n",
				"[fruit]\napple.color = \"red\"\n[fruit.apple.texture]\nsmooth = true\n",
				"[a.b.c]\n[a]\nx = 1\n",
				"[a.b.c]\n[a]\nb.x = 1\n",
				"[a.b.c]\n[a]\nb.x.y = 1\n[a.b.d]\n",
				"[a.b.c]\nc.z = 1\n[a.b]\n",
		};
		for (String text : valid) {
			for (ParsingMode mode : ParsingMode.values()) {
				assertDoesNotThrow(() -> parseInto(CommentedConfig.inMemory(), text, mode),
						mode + ": " + text);
			}
		}
	}

	/**
	 * A header that leads to a table the destination holds declares that table for this parse: the
	 * file cannot declare it again as an array of tables, in any mode.
	 */
	@Test
	public void testAHeaderOverATableOfTheDestinationDeclaresIt() {
		String[][] cases = {
				// what the destination holds, then the file
				{"[tbl]\n", "[tbl]\n[[tbl]]\n"},
				{"[[albums.songs]]\nname = \"a\"\n",
						"[[albums.songs]]\nname = \"Glory Days\"\n\n[[albums]]\nname = \"Born\"\n"},
				{"[a]\nx = 0\n", "[a.b]\nq = 1\n[[a]]\n"},
				{"[a]\n", "[a.b]\nq = 1\n[[a]]\n"},
		};
		for (String[] c : cases) {
			for (ParsingMode mode : new ParsingMode[] {ParsingMode.MERGE, ParsingMode.ADD}) {
				CommentedConfig destination = parseInto(CommentedConfig.inMemory(), c[0],
						ParsingMode.REPLACE);
				assertThrows(ParsingException.class, () -> parseInto(destination, c[1], mode),
						mode + " over " + c[0] + ": " + c[1]);
			}
		}
	}

	/**
	 * An array of tables under tables of the destination: reading the same file again gives the
	 * same configuration.
	 */
	@Test
	public void testAnArrayOfTablesUnderTablesOfTheDestinationIsReadAgainTheSameWay() {
		String text = "[[a.b]]\nq = 1\n[[c.d.e]]\nr = 2\n";
		for (ParsingMode mode : new ParsingMode[] {ParsingMode.MERGE, ParsingMode.ADD}) {
			CommentedConfig destination = parseInto(CommentedConfig.inMemory(),
					"[a]\nx = 0\n[c]\ny = 0\n", ParsingMode.REPLACE);
			String first = null;
			for (int i = 0; i < 3; i++) {
				parseInto(destination, text, mode);
				String written = new TomlWriter().writeToString(destination);
				if (first == null) {
					first = written;
				}
				assertEquals(first, written, mode.name());
			}
			assertEquals("[{q=1};]", elements(destination.get("a.b")), mode.name());
			assertEquals(0, destination.<Integer>get("a.x"), mode.name());
		}
	}

	/**
	 * A key the destination holds and the file declares once is no duplicate: MERGE puts the value
	 * of the file, ADD keeps the one of the destination, and reading the file again changes
	 * nothing.
	 */
	@Test
	public void testAKeyOfTheDestinationIsReplacedOrKeptByTheMode() {
		String text = "x = 1\na.b = 2\n[[t]]\ny = 3\n";
		for (ParsingMode mode : new ParsingMode[] {ParsingMode.MERGE, ParsingMode.ADD}) {
			CommentedConfig destination = CommentedConfig.inMemory();
			destination.set("x", 0);
			destination.set("a.b", 0);
			destination.set("t", 0);
			for (int i = 0; i < 3; i++) {
				parseInto(destination, text, mode);

				boolean merge = mode == ParsingMode.MERGE;
				assertEquals(merge ? 1 : 0, destination.<Integer>get("x"), mode.name());
				assertEquals(merge ? 2 : 0, destination.<Integer>get("a.b"), mode.name());
				Object t = destination.get("t");
				assertEquals(merge ? "[{y=3};]" : "0", elements(t), mode.name());
			}
		}
	}

	/** A parse that fails forgets what it declared: the parser reads the next file as new. */
	@Test
	public void testAParseThatFailsLeavesNothingToTheNextOne() {
		TomlParser parser = new TomlParser();
		CommentedConfig destination = CommentedConfig.inMemory();
		destination.set("other", 0);
		assertThrows(ParsingException.class, () -> parser.parse(
				new StringReader("x = 1\nx = 2\n"), destination, ParsingMode.MERGE));

		parser.parse(new StringReader("x = 3\n"), destination, ParsingMode.MERGE);

		assertEquals(3, destination.<Integer>get("x"));
	}

	@Test
	public void testAnIncompleteTableDeclarationAtTheEndOfTheDataIsRefused() {
		for (String text : new String[] {"[", "x = 1\n[", "x = 1\n[t]\ny = 2\n[", "# c\n\n["}) {
			ParsingException exception = assertThrows(ParsingException.class,
					() -> new TomlParser().parse(text), text);
			assertTrue(exception.getMessage().contains("ends after its \"[\""),
					exception.getMessage());
		}
		for (String text : new String[] {"[[", "x = 1\n[[", "x = 1\n[ ", "[t", "[[a]"}) {
			assertThrows(ParsingException.class, () -> new TomlParser().parse(text), text);
		}
	}

	@Test
	public void testATableDeclarationFollowedByAnythingButACommentOrANewlineIsRefused() {
		ParsingException exception = assertThrows(ParsingException.class,
				() -> new TomlParser().parse("[t] x = 1\n"));

		assertTrue(exception.getMessage().contains("after a table declaration"),
				exception.getMessage());
	}

	@Test
	public void testAnEmptySubConfigThatOnlyCarriesAHeaderCommentIsWrittenInline() {
		// the header belongs to the root in TOML: it has no place on a table, so the table is not
		// written for it, which would drop the comment and change the shape at the second write
		CommentedConfig config = CommentedConfig.inMemory();
		CommentedConfig section = config.createSubConfig();
		section.setHeaderComment("about sub");
		config.set("sub", section);

		StringWriter out = new StringWriter();
		new TomlWriter().write(config, out);

		assertEquals("sub = {}\n", out.toString());
		assertEquals(out.toString(), writeRead(out.toString()));
	}

	private static String writeRead(String text) {
		StringWriter out = new StringWriter();
		new TomlWriter().write(new TomlParser().parse(new StringReader(text)), out);
		return out.toString();
	}
}
