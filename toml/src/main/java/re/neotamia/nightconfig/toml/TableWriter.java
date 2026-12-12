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
import re.neotamia.nightconfig.core.UnmodifiableListComments;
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
		boolean hasHeader = headerComment != null && !headerComment.isBlank();
		if (hasHeader) {
			writer.writeIndentedComment(headerComment, output);
			writer.writeNewline(output);// the header is always followed by a blank line
		}
		writeWithHeader(commentedConfig, null, null, 0, false, false, configPath, output, writer);
		// the footer of the root is the end of the file: it comes after every table. Without a
		// table, it is written below the last entry, with the comment after it
		UnmodifiableCommentLayout layout = commentedConfig.getCommentLayout();
		boolean writtenBelowTheEntries = !commentedConfig.isEmpty()
				&& !hasTables(commentedConfig, writer);
		if (layout != null && layout.getFooterComment() != null && !writtenBelowTheEntries) {
			if (commentedConfig.isEmpty() && !hasHeader) {
				// a document of comments only: the footer is its first line, and the blank lines
				// above it are the first lines of the file, which the parser counts (as in YAML)
				for (int i = 0; i < layout.getBlankLinesBeforeFooter(); i++) {
					writer.writeNewline(output);
				}
			} else {
				// a table ends above it: a blank line keeps it from being read back as that
				// table's footer, which is indented or glued to the last entry of the table
				writer.writeBlankLines(hasTables(commentedConfig, writer)
						? Math.max(1, layout.getBlankLinesBeforeFooter())
						: layout.getBlankLinesBeforeFooter(), output);
			}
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
		 * for the end of the line, so the one of the key and the one of the value are written one
		 * after the other, as on the line of a simple entry (data-model § 6).
		 */
		String commentOf(Entry entry) {
			if (layout == null) {
				return null;
			}
			String name = entry.getKey();
			String key = layout.getComment(name, CommentTarget.KEY, CommentPosition.INLINE);
			String value = layout.getComment(name, CommentTarget.VALUE, CommentPosition.INLINE);
			if (key == null || key.isEmpty()) {
				return value;
			}
			return value == null || value.isEmpty() ? key : key + " # " + value;
		}

		/**
		 * The lines written above the header of the entry: its comment, then the positions a header
		 * has no line for, in the order of the file: after the key, before the value, after the
		 * value. They are read back as the comment of the key, so no text is lost.
		 */
		String aboveOf(Entry entry) {
			List<String> lines = new ArrayList<>();
			addComment(lines, entry.getComment());
			if (layout != null) {
				String key = entry.getKey();
				addComment(lines, layout.getComment(key, CommentTarget.KEY, CommentPosition.AFTER));
				addComment(lines,
						layout.getComment(key, CommentTarget.VALUE, CommentPosition.BEFORE));
				addComment(lines, itemComments(layout, key));
				addComment(lines,
						layout.getComment(key, CommentTarget.VALUE, CommentPosition.AFTER));
			}
			return String.join("\n", lines);
		}

		/** The blank lines the entry asks for before its header. */
		int blankLinesBefore(Entry entry) {
			return layout == null ? 0 : layout.getBlankLinesBefore(entry.getKey());
		}

		/**
		 * Tells whether the header of the table is redundant: the table holds only sub-tables. A
		 * comment at the end of the line of its header has no other line to go to, so such a table
		 * keeps its header.
		 *
		 * @param endOfLineComment the comment at the end of the line of the header, possibly null
		 */
		boolean canBeSkipped(String endOfLineComment) {
			return (comment.isEmpty() || !arraysOfTables.isEmpty()) // we can write the comment before the first array of tables
					&& (endOfLineComment == null || endOfLineComment.isEmpty())
					&& simples.isEmpty()
					&& (!subTables.isEmpty() || !arraysOfTables.isEmpty());
		}

		@Override
		public String toString() {
			return "OrganizedTable [simples=" + simples + ", subTables=" + subTables + ", arraysOfTables="
					+ arraysOfTables + ", comment=" + comment + ", canBeSkipped()="
					+ canBeSkipped(null) + "]";
		}

	}

	/**
	 * The comments of the items of a list, as a configuration read in YAML keeps them: TOML has no
	 * place per item, so they are folded in the lines before the value, in the order of the file,
	 * the comment above an item then the one at the end of its line (data-model § 3).
	 *
	 * @return the lines of the comments, or {@code null} if there is none
	 */
	private static String itemComments(UnmodifiableCommentLayout layout, String key) {
		UnmodifiableListComments comments = layout.getListComments(key);
		if (comments == null || comments.isEmpty()) {
			return null;
		}
		List<String> lines = new ArrayList<>();
		for (int index : comments.indices()) {
			addComment(lines, comments.getAbove(index));
			addComment(lines, comments.getInline(index));
		}
		return lines.isEmpty() ? null : String.join("\n", lines);
	}

	/**
	 * The comments of the sections inside a value written on one line, an array or an inline table,
	 * as a configuration read in YAML keeps them: TOML has no place for a comment there, so they
	 * are folded above the entry, in the order of the file.
	 *
	 * @return the lines of the comments, or {@code null} if there is none
	 */
	private static String commentsInside(Object value) {
		List<String> lines = new ArrayList<>();
		collectCommentsInside(value, lines);
		return lines.isEmpty() ? null : String.join("\n", lines);
	}

	private static void collectCommentsInside(Object value, List<String> lines) {
		if (value instanceof List<?> list) {
			for (Object item : list) {
				collectCommentsInside(item, lines);
			}
		} else if (value instanceof UnmodifiableCommentedConfig config) {
			UnmodifiableCommentLayout layout = config.getCommentLayout();
			for (Entry entry : config.entrySet()) {
				String key = entry.getKey();
				addComment(lines, entry.getComment());
				if (layout != null) {
					addComment(lines,
							layout.getComment(key, CommentTarget.KEY, CommentPosition.INLINE));
					addComment(lines,
							layout.getComment(key, CommentTarget.KEY, CommentPosition.AFTER));
					addComment(lines,
							layout.getComment(key, CommentTarget.VALUE, CommentPosition.BEFORE));
					addComment(lines,
							layout.getComment(key, CommentTarget.VALUE, CommentPosition.INLINE));
					addComment(lines, itemComments(layout, key));
				}
				collectCommentsInside(entry.getValue(), lines);
				if (layout != null) {
					addComment(lines,
							layout.getComment(key, CommentTarget.VALUE, CommentPosition.AFTER));
				}
			}
			if (layout != null) {
				addComment(lines, layout.getFooterComment());
			}
		}
	}

	private static void addComment(List<String> lines, String comment) {
		if (comment != null && !comment.isEmpty()) {
			lines.add(comment);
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
	 * Tells whether a configuration carries comments of its own: anything in its comment layout, a
	 * footer included. The header of the file is not one: TOML has a header for the root only, and a
	 * table carries the comment of its entry above its name.
	 *
	 * @param config the configuration to examine
	 * @return {@code true} if it has comments
	 */
	private static boolean hasOwnComments(UnmodifiableCommentedConfig config) {
		UnmodifiableCommentLayout layout = config.getCommentLayout();
		return layout != null && !layout.isEmpty();
	}

	/**
	 * What the last simple entry of a table left at the end of its body: whether a blank line
	 * follows its comments, and whether its comments are the last lines written.
	 */
	private record EntriesEnd(boolean blankLine, boolean comment) {
	}

	/**
	 * The footer written right below the last simple entry of a table, with the blank lines before
	 * it.
	 */
	private record Footer(String text, int blankLines) {
	}

	/**
	 * Writes a table: the comment of its header, the header, its simple entries with their comments,
	 * the footer of the table, then its sub-tables and its arrays of tables.
	 *
	 * @param blankLinesBefore the blank lines the parent asks for before this header, at least one
	 *                         blank line separates a header from what precedes it
	 * @return {@code true} if the last line written is a comment that belongs to this table, its
	 *         footer or the comments after its last entry: a header written right below it would
	 *         read it back as its own, so the caller separates them with a blank line
	 */
	private static boolean writeWithHeader(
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


		if (table.canBeSkipped(tableEndOfLineComment) && writer.isHidingRedundantLevels()) {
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
			boolean endsWithComment = false;
			if (!configPath.isEmpty()) {
				writeFooter(config, output, writer);
				endsWithComment = footerOf(config) != null;
			}
			if (!table.subTables.isEmpty()) {
				endsWithComment = writeSubTables(table, configPath, output, writer);
			}
			if (inArrayOfTables) {
				writer.decreaseIndentLevel();
			}

			// sub arrays of tables, if there is a comment we write it before them
			if (!table.comment.isEmpty()) {
				writer.writeIndentedComment(tableComment, output);
				endsWithComment = true;
			}
			if (!table.arraysOfTables.isEmpty()) {
				endsWithComment = writeArraysOfTables(table, configPath, output, writer);
			}
			writer.decreaseIndentLevel();
			return endsWithComment;
		} else {
			// the blank lines the parent asks for, but those it wrote already: the separator of the
			// tables, which an array of tables below entries without comment has none of
			writer.writeBlankLines(Math.max(0, blankLinesBefore - writer.blankLinesWritten(output)),
					output);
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
			// the footer of the table goes after its last simple entry, then a blank line, so that
			// it is read back as the footer of the table; the one of the root goes there when no
			// table follows. A table without entry has no line of its own for it, and it is written
			// glued above the first sub-table
			Footer footerBelow = null;
			if (!table.simples.isEmpty() && footerOf(config) != null
					&& (tableHeader || configPath.isEmpty() && !hasTablesBelow)) {
				UnmodifiableCommentLayout layout = config.getCommentLayout();
				footerBelow = new Footer(layout.getFooterComment(),
						layout.getBlankLinesBeforeFooter());
			}
			EntriesEnd entriesEnd = writeSimpleEntries(table.simples, config, hasTablesBelow,
					footerBelow, output, writer);

			boolean footerWritten = footerBelow != null && tableHeader;
			if (tableHeader && footerOf(config) != null && footerBelow == null) {
				if (hasTablesBelow) {
					writeFooterBelowBlankLine(config, entriesEnd.blankLine(), output, writer);
				} else {
					writeFooter(config, output, writer);
				}
				footerWritten = true;
			}
			// a blank line separates the body from what follows: always after a footer or a trailing
			// comment, so that it is not read back as the comment of the next header; before plain
			// sub-tables as the writer always did; never before arrays of tables alone, which kept
			// their header right below the entries
			boolean separate = footerWritten
					|| ((hasSubTables || entriesEnd.comment()) && !entriesEnd.blankLine());
			if (hasTablesBelow && separate) {
				writer.writeBlankLines(1, output);
			}
			// nothing follows a last entry but its own comments, when no table comes below
			boolean endsWithComment = !hasTablesBelow
					&& (footerWritten || entriesEnd.comment());
			if (!table.subTables.isEmpty()) {
				endsWithComment = writeSubTables(table, configPath, output, writer);
			}
			if (!table.arraysOfTables.isEmpty()) {
				endsWithComment = writeArraysOfTables(table, configPath, output, writer);
			}
			writer.decreaseIndentLevel();
			// end of body
			return endsWithComment;
		}
	}

	/**
	 * Writes the simple entries of a table: the blank lines and the comments above each of them, the
	 * entry, the comments at the end of its line, and the comments after it, followed by a blank line
	 * when another entry follows.
	 *
	 * @param footerBelow the footer written below the last entry, or {@code null}
	 * @return what the last entry left at the end of the body
	 */
	private static EntriesEnd writeSimpleEntries(List<Entry> entries, UnmodifiableCommentedConfig config,
												 boolean hasTablesBelow, Footer footerBelow,
												 CharacterOutput output, TomlWriter writer) {
		EntriesEnd end = new EntriesEnd(false, false);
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
				writer.writeIndentedComment(itemComments(layout, key), output);
			}
			writer.writeIndentedComment(commentsInside(entry.getValue()), output);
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
			boolean hasAfter = afterKey != null || afterValue != null;
			if (footerBelow != null && i + 1 == entries.size()) {
				// the comments after the last value go right above the footer, below its blank
				// lines: written above them, the reader would split the two blocks at the blank
				// line
				writer.writeBlankLines(footerBelow.blankLines(), output);
				writer.writeIndentedComment(afterKey, output);
				writer.writeIndentedComment(afterValue, output);
				writer.writeIndentedComment(footerBelow.text(), output);
				end = new EntriesEnd(false, true);
				break;
			}
			writer.writeIndentedComment(afterKey, output);
			writer.writeIndentedComment(afterValue, output);
			int blankLines = 0;
			if (hasAfter && (i + 1 < entries.size() || hasTablesBelow)) {
				// the blank line after the comment, unless the entry that follows asks for one
				int nextBlankLines = i + 1 < entries.size() && layout != null
						? layout.getBlankLinesBefore(entries.get(i + 1).getKey()) : 0;
				blankLines = Math.max(0, 1 - nextBlankLines);
				writer.writeBlankLines(blankLines, output);
			}
			end = new EntriesEnd(i + 1 == entries.size() && blankLines > 0,
					hasAfter && blankLines == 0);
		}
		return end;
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

	/**
	 * Writes the sub-tables of a table, a blank line between them.
	 *
	 * @return {@code true} if the last line written is a comment of the last sub-table, see
	 *         {@link #writeWithHeader}
	 */
	private static boolean writeSubTables(OrganizedTable table, List<String> configPath, CharacterOutput output, TomlWriter writer) {
		boolean hasArraysOfTables = !table.arraysOfTables.isEmpty();
		boolean endsWithComment = false;
		for (Iterator<Entry> it = table.subTables.iterator(); it.hasNext();) {
			Entry entry = it.next();
			UnmodifiableCommentedConfig sub = UnmodifiableCommentedConfig.fake(entry.getRawValue());
			configPath.add(entry.getKey());
			endsWithComment = writeWithHeader(sub, table.aboveOf(entry), table.commentOf(entry),
					table.blankLinesBefore(entry), false, true, configPath, output, writer);
			configPath.removeLast();

			// separate the tables
			if (hasArraysOfTables || it.hasNext()) {
				writer.writeNewline(output);
				endsWithComment = false;
			}
		}
		return endsWithComment;
	}

	/**
	 * Writes the arrays of tables of a table. A blank line separates two elements only when the one
	 * above ends with a comment: written glued, the header of the next element would take the footer
	 * of the previous one, or the comment after its last entry, for its own comment. A file without
	 * comments keeps the bytes it always had.
	 *
	 * @return {@code true} if the last line written is a comment of the last element
	 */
	private static boolean writeArraysOfTables(OrganizedTable table, List<String> configPath, CharacterOutput output, TomlWriter writer) {
		boolean endsWithComment = false;
		for (Iterator<Entry> it = table.arraysOfTables.iterator(); it.hasNext();) {
			Entry entry = it.next();
			configPath.add(entry.getKey());
			@SuppressWarnings({ "rawtypes", "unchecked" })
			List<? extends UnmodifiableConfig> array = entry.getRawValue();
			boolean first = true;
			for (UnmodifiableConfig sub : array) {
				if (!first && endsWithComment) {
					// a blank line separates the elements, without which the header of an element
					// would take the footer of the one above for its own comment
					writer.writeNewline(output);
				}
				// the model holds one comment per key of the parent: the comments of the header of
				// each element are folded in it, so they are written above the first element only
				endsWithComment = writeWithHeader(UnmodifiableCommentedConfig.fake(sub),
						first ? table.aboveOf(entry) : null, first ? table.commentOf(entry) : null,
						first ? table.blankLinesBefore(entry) : 0, true, true, configPath, output,
						writer);
				first = false;
			}
			configPath.removeLast();

			// separate the arrays of tables
			if (it.hasNext()) {
				writer.writeNewline(output);
				endsWithComment = false;
			}
		}
		return endsWithComment;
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
