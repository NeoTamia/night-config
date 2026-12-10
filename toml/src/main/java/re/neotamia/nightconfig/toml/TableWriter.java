package re.neotamia.nightconfig.toml;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import re.neotamia.nightconfig.core.CommentPosition;
import re.neotamia.nightconfig.core.CommentTarget;
import re.neotamia.nightconfig.core.UnmodifiableCommentLayout;
import re.neotamia.nightconfig.core.UnmodifiableCommentedConfig;
import re.neotamia.nightconfig.core.UnmodifiableCommentedConfig.Entry;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.io.CharacterOutput;
import re.neotamia.nightconfig.core.io.WritingException;

/**
 * @author TheElectronWill
 */
final class TableWriter {

	private static final char[] KEY_VALUE_SEPARATOR = { ' ', '=', ' ' },
			INLINE_ENTRY_SEPARATOR = ArrayWriter.ELEMENT_SEPARATOR,
			ARRAY_OF_TABLES_NAME_BEGIN = { '[', '[' },
			ARRAY_OF_TABLES_NAME_END = { ']', ']' },
			TABLE_NAME_BEGIN = { '[' },
			TABLE_NAME_END = { ']' };

	static void writeInline(UnmodifiableConfig config, CharacterOutput output, TomlWriter writer) {
		output.write('{');
		Iterator<? extends UnmodifiableConfig.Entry> iterator = config.entrySet().iterator();
		while (iterator.hasNext()) {
			UnmodifiableConfig.Entry entry = iterator.next();
			String key = entry.getKey();
			Object value = entry.getValue();
			// Comments aren't written in an inline table
			writer.writeKey(key, output);
			output.write(KEY_VALUE_SEPARATOR);
			ValueWriter.write(value, output, writer);
			if (iterator.hasNext()) {
				output.write(INLINE_ENTRY_SEPARATOR);
			}
		}
		output.write('}');
	}

	static void writeTopLevel(UnmodifiableConfig config, List<String> configPath, CharacterOutput output, TomlWriter writer) {
		UnmodifiableCommentedConfig commentedConfig = UnmodifiableCommentedConfig.fake(config);

		String headerComment = commentedConfig.getHeaderComment();
		if (headerComment != null && !headerComment.isBlank()) {
			writer.writeIndentedComment(headerComment, output);
			writer.writeNewline(output);// the header is always followed by a blank line
		}
		writeWithHeader(commentedConfig, null, null, 0, false, false, configPath, output, writer);
		// the footer of the root is the end of the file: it comes after every table
		UnmodifiableCommentLayout layout = commentedConfig.getCommentLayout();
		if (layout != null && layout.getFooterComment() != null) {
			// a table ends above it: a blank line keeps it from being read back as that table's
			// footer, which is indented or glued to the last entry of the table
			writer.writeBlankLines(hasTables(commentedConfig, writer)
					? Math.max(1, layout.getBlankLinesBeforeFooter())
					: layout.getBlankLinesBeforeFooter(), output);
			writer.writeIndentedComment(layout.getFooterComment(), output);
		}
	}

	/**
	 * Tells whether a table of the configuration is written below its simple entries: such a table
	 * ends the file, and the footer of the root that follows it needs a blank line in between.
	 *
	 * @param config the configuration to examine
	 * @param writer the writer, which knows which sections are written inline
	 * @return {@code true} if a sub-table or an array of tables is written
	 */
	private static boolean hasTables(UnmodifiableCommentedConfig config, TomlWriter writer) {
		for (Entry entry : config.entrySet()) {
			Object value = entry.getValue();
			if (value instanceof UnmodifiableCommentedConfig sub) {
				if (writesAsTable(sub, writer)) {
					return true;
				}
			} else if (value instanceof List<?> list) {
				if (!list.isEmpty() && list.stream().allMatch(UnmodifiableConfig.class::isInstance)) {
					return true;
				}
			}
		}
		return false;
	}

	static class OrganizedTable {
		List<UnmodifiableCommentedConfig.Entry> simples, subTables, arraysOfTables;
		String comment; // comment on the table itself
		UnmodifiableCommentLayout layout; // layout of the table that holds these entries

		OrganizedTable(String comment, UnmodifiableCommentLayout layout, List<Entry> simpleEntries,
					   List<Entry> tablesEntries, List<Entry> tableArraysEntries) {
			this.comment = (comment == null) ? "" : comment;
			this.layout = layout;
			this.simples = simpleEntries;
			this.subTables = tablesEntries;
			this.arraysOfTables = tableArraysEntries;
		}

		/**
		 * The comment at the end of the line of the header of the entry, or null: TOML has one place
		 * for the end of the line, so the one a value carries comes back on the header of its table.
		 */
		String commentOf(Entry entry) {
			if (layout == null) {
				return null;
			}
			String comment = layout.getComment(entry.getKey(), CommentTarget.KEY, CommentPosition.INLINE);
			return comment != null ? comment
					: layout.getComment(entry.getKey(), CommentTarget.VALUE, CommentPosition.INLINE);
		}

		/** The blank lines the entry asks for before its header. */
		int blankLinesBefore(Entry entry) {
			return layout == null ? 0 : layout.getBlankLinesBefore(entry.getKey());
		}

		boolean canBeSkipped() {
			return (comment.isEmpty() || !arraysOfTables.isEmpty()) // we can write the comment before the first array of tables
					&& simples.isEmpty()
					&& (!subTables.isEmpty() || !arraysOfTables.isEmpty());
		}

		@Override
		public String toString() {
			return "OrganizedTable [simples=" + simples + ", subTables=" + subTables + ", arraysOfTables="
					+ arraysOfTables + ", comment=" + comment + ", canBeSkipped()=" + canBeSkipped() + "]";
		}

	}

	/** Separate the table in three groups: simple values, sub-configurations, and arrays of tables. */
	static OrganizedTable prepareTable(UnmodifiableCommentedConfig config, String comment, TomlWriter writer) {
		List<Entry> simpleEntries = new ArrayList<>();
		List<Entry> tablesEntries = new ArrayList<>();
		List<Entry> tableArraysEntries = new ArrayList<>();

		for (Entry entry : config.entrySet()) {
			Object value = entry.getValue();
			if (value instanceof UnmodifiableCommentedConfig sub) {
				if (writesAsTable(sub, writer)) {
					tablesEntries.add(entry);
				} else {
					simpleEntries.add(entry);
				}
			} else if (value instanceof List<?> list) {
                if (!list.isEmpty() && list.stream().allMatch(UnmodifiableConfig.class::isInstance)) {
					tableArraysEntries.add(entry);
				} else {
					simpleEntries.add(entry);
				}
			} else {
				simpleEntries.add(entry);
			}
		}

		return new OrganizedTable(comment, config.getCommentLayout(), simpleEntries, tablesEntries,
				tableArraysEntries);
	}

	/**
	 * Tells whether a sub-configuration is written as a table: an inline table has no line for a
	 * comment, so a configuration that carries comments of its own is never written inline.
	 *
	 * @param config the sub-configuration to examine
	 * @param writer the writer, which knows which sections are written inline
	 * @return {@code true} if it is written as a table
	 */
	private static boolean writesAsTable(UnmodifiableCommentedConfig config, TomlWriter writer) {
		return !writer.writesInline(config) || hasOwnComments(config);
	}

	/**
	 * Tells whether a configuration carries comments of its own: a header, or anything in its comment
	 * layout, a footer included.
	 *
	 * @param config the configuration to examine
	 * @return {@code true} if it has comments
	 */
	private static boolean hasOwnComments(UnmodifiableCommentedConfig config) {
		if (config.getHeaderComment() != null) {
			return true;
		}
		UnmodifiableCommentLayout layout = config.getCommentLayout();
		return layout != null && !layout.isEmpty();
	}

	/**
	 * Writes a table: the comment of its header, the header, its simple entries with their comments,
	 * the footer of the table, then its sub-tables and its arrays of tables.
	 *
	 * @param blankLinesBefore the blank lines the parent asks for before this header, at least one
	 *                         blank line separates a header from what precedes it
	 */
	private static void writeWithHeader(
			UnmodifiableCommentedConfig config,
			String tableComment,
			String tableEndOfLineComment,
			int blankLinesBefore,
			boolean inArrayOfTables,
			boolean tableHeader,
			List<String> configPath,
			CharacterOutput output, TomlWriter writer) {

		// First, analyze the table so that we can skip useless intermediate levels and create a nice result
		OrganizedTable table = prepareTable(config, tableComment, writer);
		boolean hasSubTables = !table.subTables.isEmpty();
		boolean hasTablesBelow = hasSubTables || !table.arraysOfTables.isEmpty();

		// System.out.println("writeWithHeader: " + table);

		if (table.canBeSkipped() && writer.isHidingRedundantLevels()) {
			writer.increaseIndentLevel();

			// subtables, but first header if in array of tables
			if (inArrayOfTables) {
				writeTableArrayName(configPath, output, writer);
				writer.writeNewline(output);
				writer.increaseIndentLevel();
			}
			// the footer of a table that has sub-tables is written above the first one, at its
			// indentation: TOML has no other place for it. The one of the root is the end of the
			// file, which writeTopLevel writes after every table
			if (!configPath.isEmpty()) {
				writeFooter(config, output, writer);
			}
			writeSubTables(table, configPath, output, writer);
			if (inArrayOfTables) {
				writer.decreaseIndentLevel();
			}

			// sub arrays of tables, if there is a comment we write it before them
			if (!table.comment.isEmpty()) {
				writer.writeIndentedComment(tableComment, output);
			}
			writeArraysOfTables(table, configPath, output, writer);
			writer.decreaseIndentLevel();
		} else {
			// the blank lines the parent asks for, the parent having written the separator already
			writer.writeBlankLines(Math.max(0, blankLinesBefore - 1), output);
			// header comment
			if (!table.comment.isEmpty()) {
				writer.writeIndentedComment(tableComment, output);
			}
			// header
			if (inArrayOfTables) {
				writeTableArrayName(configPath, output, writer);
				writer.writeEndOfLineComment(tableEndOfLineComment, output);
				writer.writeNewline(output);
			} else if (tableHeader) {
				writeTableName(configPath, output, writer);
				writer.writeEndOfLineComment(tableEndOfLineComment, output);
				writer.writeNewline(output);
			}

			// body
			writer.increaseIndentLevel();
			boolean endsWithBlankLine = writeSimpleEntries(table.simples, config, hasTablesBelow,
					output, writer);

			// the footer of the table goes after its last simple entry, then a blank line, so that it
			// is read back as the footer of the table; a table without entry has no line of its own
			// for it, and it is written glued above the first sub-table
			boolean footerWritten = false;
			if (tableHeader && footerOf(config) != null) {
				if (hasTablesBelow && table.simples.isEmpty()) {
					writeFooterBelowBlankLine(config, endsWithBlankLine, output, writer);
				} else {
					writeFooter(config, output, writer);
				}
				footerWritten = true;
			}
			if (hasTablesBelow && (footerWritten || !endsWithBlankLine)) {
				writer.writeBlankLines(1, output);
			}
			writeSubTables(table, configPath, output, writer);
			writeArraysOfTables(table, configPath, output, writer);
			writer.decreaseIndentLevel();
			// end of body
		}
	}

	/**
	 * Writes the simple entries of a table: the blank lines and the comments above each of them, the
	 * entry, the comments at the end of its line, and the comments after it, followed by a blank line
	 * when another entry follows.
	 */
	private static boolean writeSimpleEntries(List<Entry> entries, UnmodifiableCommentedConfig config,
											  boolean hasTablesBelow, CharacterOutput output, TomlWriter writer) {
		boolean endsWithBlankLine = false;
		UnmodifiableCommentLayout layout = config.getCommentLayout();
		for (int i = 0; i < entries.size(); i++) {
			Entry entry = entries.get(i);
			String key = entry.getKey();
			if (layout != null) {
				writer.writeBlankLines(layout.getBlankLinesBefore(key), output);
			}
			// above the line: the comment of the key, then the one of the value
			writer.writeIndentedComment(entry.getComment(), output);
			if (layout != null) {
				writer.writeIndentedComment(layout.getComment(key, CommentTarget.VALUE,
						CommentPosition.BEFORE), output);
			}
			writer.writeIndentedKey(key, output);
			output.write(KEY_VALUE_SEPARATOR);
			ValueWriter.write(entry.getValue(), output, writer);
			writer.writeEndOfLineComment(layout, key, output);
			writer.writeNewline(output);

			// after the line: the twin positions, then a blank line when an entry follows
			String afterKey = layout == null ? null
					: layout.getComment(key, CommentTarget.KEY, CommentPosition.AFTER);
			String afterValue = layout == null ? null
					: layout.getComment(key, CommentTarget.VALUE, CommentPosition.AFTER);
			writer.writeIndentedComment(afterKey, output);
			writer.writeIndentedComment(afterValue, output);
			boolean hasAfter = afterKey != null || afterValue != null;
			if (hasAfter && (i + 1 < entries.size() || hasTablesBelow)) {
				// the blank line after the comment, unless the entry that follows asks for one
				int nextBlankLines = i + 1 < entries.size() && layout != null
						? layout.getBlankLinesBefore(entries.get(i + 1).getKey()) : 0;
				int blankLines = Math.max(0, 1 - nextBlankLines);
				writer.writeBlankLines(blankLines, output);
				endsWithBlankLine = i + 1 == entries.size() && blankLines > 0;
			}
		}
		return endsWithBlankLine;
	}

	/**
	 * Writes the footer of a table, with the blank lines the reader found before it.
	 */
	private static void writeFooter(UnmodifiableCommentedConfig config, CharacterOutput output,
									TomlWriter writer) {
		UnmodifiableCommentLayout layout = config.getCommentLayout();
		if (layout == null || layout.getFooterComment() == null) return;
		writer.writeBlankLines(layout.getBlankLinesBeforeFooter(), output);
		writer.writeIndentedComment(layout.getFooterComment(), output);
	}

	/**
	 * Writes the footer of a table that has sub-tables: the blank line that separates it from the last
	 * entry of the table, then the comment, which stays glued to the header that follows.
	 */
	private static void writeFooterBelowBlankLine(UnmodifiableCommentedConfig config,
												  boolean blankLineWritten, CharacterOutput output,
												  TomlWriter writer) {
		UnmodifiableCommentLayout layout = config.getCommentLayout();
		if (!blankLineWritten) {
			writer.writeBlankLines(Math.max(1, layout.getBlankLinesBeforeFooter()), output);
		}
		writer.writeIndentedComment(layout.getFooterComment(), output);
	}

	private static String footerOf(UnmodifiableCommentedConfig config) {
		UnmodifiableCommentLayout layout = config.getCommentLayout();
		return layout == null ? null : layout.getFooterComment();
	}

	private static void writeSubTables(OrganizedTable table, List<String> configPath, CharacterOutput output, TomlWriter writer) {
		boolean hasArraysOfTables = !table.arraysOfTables.isEmpty();
		for (Iterator<Entry> it = table.subTables.iterator(); it.hasNext();) {
			Entry entry = it.next();
			UnmodifiableCommentedConfig sub = UnmodifiableCommentedConfig.fake(entry.getRawValue());
			configPath.add(entry.getKey());
			writeWithHeader(sub, entry.getComment(), table.commentOf(entry),
					table.blankLinesBefore(entry), false, true, configPath, output, writer);
			configPath.removeLast();

			// separate the tables
			if (hasArraysOfTables || it.hasNext()) {
				writer.writeNewline(output);
			}
		}
	}

	private static void writeArraysOfTables(OrganizedTable table, List<String> configPath, CharacterOutput output, TomlWriter writer) {
		for (Iterator<Entry> it = table.arraysOfTables.iterator(); it.hasNext();) {
			Entry entry = it.next();
			configPath.add(entry.getKey());
			@SuppressWarnings({ "rawtypes", "unchecked" })
			List<? extends UnmodifiableConfig> array = entry.getRawValue();
			boolean first = true;
			for (UnmodifiableConfig sub : array) {
				if (!first) {
					// a blank line separates the elements, without which the header of an element
					// would take the footer of the one above for its own comment
					writer.writeNewline(output);
				}
				// the model holds one comment per key of the parent: the comments of the header of
				// each element are folded in it, so they are written above the first element only
				writeWithHeader(UnmodifiableCommentedConfig.fake(sub),
						first ? entry.getComment() : null, first ? table.commentOf(entry) : null,
						first ? table.blankLinesBefore(entry) : 0, true, true, configPath, output,
						writer);
				first = false;
			}
			configPath.removeLast();

			// separate the arrays of tables
			if (it.hasNext()) {
				writer.writeNewline(output);
			}
		}
	}

	private static void writeTableArrayName(List<String> name, CharacterOutput output, TomlWriter writer) {
		writeTableName(name, output, writer, ARRAY_OF_TABLES_NAME_BEGIN, ARRAY_OF_TABLES_NAME_END);
	}

	private static void writeTableName(List<String> name, CharacterOutput output, TomlWriter writer) {
		writeTableName(name, output, writer, TABLE_NAME_BEGIN, TABLE_NAME_END);
	}

	private static void writeTableName(List<String> name, CharacterOutput output, TomlWriter writer, char[] begin, char[] end) {
		if (name.isEmpty()) {
			throw new WritingException("Invalid empty table name.");
		}
		writer.writeIndent(output);// Indents the line.
		output.write(begin);
		Iterator<String> it = name.iterator();
		writer.writeKey(it.next(), output);// Writes the first part
		while (it.hasNext()) {
			output.write('.');// part separator
			writer.writeKey(it.next(), output);
		}
		output.write(end);
	}

	private TableWriter() {
	}
}
