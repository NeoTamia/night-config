package re.neotamia.nightconfig.toml;

import re.neotamia.nightconfig.core.CommentLayout;
import re.neotamia.nightconfig.core.CommentPosition;
import re.neotamia.nightconfig.core.CommentTarget;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.Config.Entry;
import re.neotamia.nightconfig.core.ConfigFormat;
import re.neotamia.nightconfig.core.io.*;
import re.neotamia.nightconfig.core.utils.FakeCommentedConfig;

import java.io.Reader;
import java.util.*;
import java.util.function.Consumer;

/**
 * A configurable parser of TOML configurations. It is not thread-safe.
 *
 * @author TheElectronWill
 * @see <a href="https://github.com/toml-lang/toml">TOML specification</a>
 */
public final class TomlParser implements ConfigParser<CommentedConfig> {
	// --- Parser's settings ---
	private int initialStringBuilderCapacity = 16, initialListCapacity = 10;
	private boolean lenientBareKeys = false;
	private boolean lenientSeparators = false;
	private ParsingMode parsingMode;
	private TomlVersion tomlVersion = TomlVersion.v1_0;

	// --- Parser's state for TOML compliance ---
	private Set<Config> inlineTables = Collections.newSetFromMap(new IdentityHashMap<>());

	void registerInlineTable(Config table) {
		inlineTables.add(table);
		created(table);
	}

	boolean isInlineTable(Config table) {
		return inlineTables.contains(table);
	}

	/**
	 * The arrays of tables this parse declares, by table and key: the next elements of a "[[a]]",
	 * and the tables declared below its last element, go to the list this parse built.
	 */
	private Map<Config, Map<String, List<CommentedConfig>>> arraysOfTables =
			new IdentityHashMap<>();

	private List<CommentedConfig> arrayOfTables(Config parent, String key) {
		Map<String, List<CommentedConfig>> arrays = arraysOfTables.get(parent);
		return arrays == null ? null : arrays.get(key);
	}

	/**
	 * What this parse declares: the tables it creates, and the keys it declares in the other
	 * tables. A key declared twice by the file is an error in every mode. A parse reads into an
	 * empty table, REPLACE clears the destination and MERGE and ADD into a configuration that holds
	 * values read the file into a new one, so the values it meets are the ones of the file; one it
	 * did not declare, put by the configuration itself, is replaced or kept by the mode.
	 */
	private Set<Config> createdTables = Collections.newSetFromMap(new IdentityHashMap<>());
	/**
	 * The tables a header created on its path, "a" of "[a.b]": the only tables this parse created
	 * that a header may open again, once.
	 */
	private Set<Config> implicitTables = Collections.newSetFromMap(new IdentityHashMap<>());
	private Map<Config, Set<String>> declaredKeys = new IdentityHashMap<>();

	/** The configuration a wrapper made for the parse stands for, the one the tables hold. */
	private static Config unwrapped(Config table) {
		return table instanceof FakeCommentedConfig fake ? fake.unwrap() : table;
	}

	void created(Config table) {
		createdTables.add(unwrapped(table));
	}

	/** Defines a table: no header opens it again, it is not implicit any more. */
	void noLongerImplicit(Config table) {
		implicitTables.remove(unwrapped(table));
	}

	void declare(Config table, String key) {
		declaredKeys.computeIfAbsent(unwrapped(table), t -> new HashSet<>()).add(key);
	}

	/** Tells whether this parse declared the key in the table, or created the table. */
	boolean declared(Config table, String key) {
		Config unwrapped = unwrapped(table);
		if (createdTables.contains(unwrapped)) return true;
		Set<String> keys = declaredKeys.get(unwrapped);
		return keys != null && keys.contains(key);
	}

	/**
	 * Tells whether this parse declared the value at the path, a dotted key: the last part of the
	 * key, in the table its first parts lead to.
	 */
	boolean declared(Config table, List<String> path) {
		Config holder = table;
		for (String key : path.subList(0, path.size() - 1)) {
			if (!(holder.get(Collections.singletonList(key)) instanceof Config sub)) {
				return false;
			}
			holder = sub;
		}
		return declared(holder, path.getLast());
	}

	/** Notes that this parse declared each part of a dotted key, in the table it leads to. */
	void declare(Config table, List<String> path) {
		Config holder = table;
		for (String key : path) {
			declare(holder, key);
			if (!(holder.get(Collections.singletonList(key)) instanceof Config sub)) {
				return;
			}
			holder = sub;
		}
	}

	/**
	 * Forgets the state of a parse. The collections are allocated again rather than cleared: a
	 * cleared identity map keeps the capacity a large file gave it, as long as the parser lives.
	 */
	private void clearParsingState() {
		inlineTables = Collections.newSetFromMap(new IdentityHashMap<>());
		arraysOfTables = new IdentityHashMap<>();
		createdTables = Collections.newSetFromMap(new IdentityHashMap<>());
		implicitTables = Collections.newSetFromMap(new IdentityHashMap<>());
		declaredKeys = new IdentityHashMap<>();
	}

	// --- Parser's methods ---
	@Override
	public CommentedConfig parse(Reader reader) {
		return parse(new ReaderInput(reader), TomlFormat.instance().createConfig(), ParsingMode.MERGE);
	}

	@Override
	public void parse(Reader reader, Config destination, ParsingMode parsingMode) {
        parse(new ReaderInput(reader), destination, parsingMode);
	}

	private <T extends Config> T parse(CharacterInput input, T destination, ParsingMode parsingMode) {
		try {
			return parseData(input, destination, parsingMode);
		} finally {
			// the tables this parse declared hold the destination: a failed parse forgets them too
			clearParsingState();
		}
	}

	@SuppressWarnings("unchecked")
	private <T extends Config> T parseData(CharacterInput input, T destination,
										   ParsingMode parsingMode) {
		this.parsingMode = parsingMode;
		clearComments();// forgets the comments that a previous parse may have left pending
		parsingMode.prepareParsing(destination);
		CommentedConfig commentedConfig = CommentedConfig.fake(destination);
		if (parsingMode == ParsingMode.REPLACE) {
			// the footer of a section survives clear(): a REPLACE starts from an empty layout
			CommentLayout layout = commentedConfig.getCommentLayout();
			if (layout != null) {
				layout.clear();
			}
		}
		// MERGE and ADD into a configuration that holds values read the file alone, into a new
		// table, then put its values into the destination by the mode: the file is checked against
		// its own values only, the way REPLACE checks it, so that reading it again, or over the
		// values of another file, refuses and accepts the same files; and the destination, its
		// header included, is only changed by a file that is read to its end
		CommentedConfig target = parsingMode == ParsingMode.REPLACE || destination.isEmpty()
				? commentedConfig : commentedConfig.createSubConfig();
		parseFileHeader(input, target);
		CommentedConfig rootTable = TableParser.parseNormal(input, this, target);
		CommentedConfig currentTable = target;// the table the last parsed entries belong to
		boolean currentTableIsRoot = true;// whether that table is the root, which has no footer
		int next;
		while ((next = input.peek()) != -1 || lastUsefulChar == '[') {
			if (next == -1) {
				// the "[" of a declaration is the last character of the data
				throw new ParsingException("Invalid table declaration: the data ends after its \"[\"");
			}
			// the "[" read above is this declaration's: the next one is read by the table below
			lastUsefulChar = -1;
			final boolean isArray = (next == '[');
			if (isArray) {
				input.skipPeeks();
			}
			final List<String> path = TableParser.parseTableName(input, this, isArray);
			final int lastIndex = path.size() - 1;
			final List<String> parentPath = path.subList(0, lastIndex);
			final List<String> lastPath = Collections.singletonList(path.get(lastIndex));
			final Config parentConfig = getSubTable(rootTable, parentPath);

			if (parentConfig instanceof CommentedConfig parentCommentedConfig) {
				// Places the comments read before the declaration: the part the table that ends owns,
				// then the comment of the new table
				applyTableComments(currentTable, currentTableIsRoot, parentCommentedConfig, lastPath);
				currentTableIsRoot = false;
			}
			applyTableInlineComment(parentConfig, lastPath);
			if (isArray) {// It's an element of an array of tables
				if (parentConfig == null) {
					throw new ParsingException("Cannot create entry " + path + " because of an invalid " + "parent that isn't a table.");
				}
				CommentedConfig table = TableParser.parseNormal(target, input, this);
				currentTable = table;
				created(table);
				List<CommentedConfig> built = arrayOfTables(parentConfig, lastPath.getFirst());
				if (built != null) {
					// an element of an array of tables this parse declared
					built.add(table);
				} else {
					Object existing = parentConfig.get(lastPath);
					if (existing != null && declared(parentConfig, lastPath.getFirst())) {
						// a value this parse declared, which is not an array of tables
						throw new ParsingException("Cannot create entry " + path
								+ " because of an invalid parent that is not an array of tables");
					}
					// the first element of an array of tables of the file
					List<CommentedConfig> arrayOfTables = createList();
					arrayOfTables.add(table); // fill the array of tables before put because put could convert the value and copy it
					parsingMode.put(parentConfig, lastPath, arrayOfTables);
					Object stored = parentConfig.get(lastPath);
					if (stored != existing && stored instanceof List<?> list) {
						arrayOfTables = (List<CommentedConfig>) list;
					}
					arraysOfTables.computeIfAbsent(parentConfig, c -> new HashMap<>())
							.put(lastPath.getFirst(), arrayOfTables);
					declare(parentConfig, lastPath.getFirst());
				}
			} else {// It's a table
				if (parentConfig == null) {
					throw new ParsingException("Cannot create entry "
											   + path
											   + " because of an invalid "
											   + "parent that isn't a table.");
				}
				Object alreadyDeclared = parentConfig.get(lastPath);
				if (alreadyDeclared == null) {
					CommentedConfig table = TableParser.parseNormal(target, input, this);
					created(table);
					parsingMode.put(parentConfig, lastPath, table);
					declare(parentConfig, lastPath.getFirst());
					currentTable = table;
				} else {
					if (alreadyDeclared instanceof Config table) {
						// a table this parse created is opened again only when a header created
						// it on its path: one a header, an inline table or a dotted key defined is
						// defined twice
						Config unwrappedTable = unwrapped(table);
						if (createdTables.contains(unwrappedTable)
								&& !implicitTables.remove(unwrappedTable)) {
							throw new ParsingException("Table with path " + path
									+ " has been declared twice.");
						}
						// check that there is no conflict with the existing declaration
                        checkContainsOnlySubtables(table, path);
						declare(parentConfig, lastPath.getFirst());
						CommentedConfig commentedTable = CommentedConfig.fake(table);
						TableParser.parseNormal(input, this, commentedTable);
						currentTable = commentedTable;
					} else if (declared(parentConfig, lastPath.getFirst())) {
						throw new ParsingException("Entry " + path + " has been defined twice.");
					} else {
						// a value this parse did not declare, that is not a table: the parsing mode
						// tells which one wins, the table of the file in MERGE, the value in ADD.
						// The entries of the table are read either way
						CommentedConfig table =
								TableParser.parseNormal(target, input, this);
						created(table);
						parsingMode.put(parentConfig, lastPath, table);
						declare(parentConfig, lastPath.getFirst());
						currentTable = table;
					}
				}
			}
		}
		applyEndComments(currentTable, currentTableIsRoot, target);
		applyFoldedComments();
		if (target != commentedConfig) {
			putParsed(commentedConfig, target);
			// the header is put with the values, once the file is read to its end
			parsingMode.putHeaderComment(commentedConfig, target.getHeaderComment());
		}
		// the footer of the root is the end of the file: it is set once, whatever the mode says
		parsingMode.putFooterComment(commentedConfig,
				rootFooter.isEmpty() ? null : join(rootFooter), rootFooterBlankLines);
		return destination;
	}

	/**
	 * Puts the values a file was read into, alone, into the destination, by the parsing mode: a
	 * table of the file over a table of the destination puts its entries into it, one by one; any
	 * other value, an inline table, an array of tables, is put whole, by the mode: MERGE puts the
	 * value of the file, ADD keeps the one of the destination. The comments of an entry follow its
	 * value.
	 *
	 * @param destination the table of the destination
	 * @param parsed      the table of the file at the same path
	 */
	private void putParsed(CommentedConfig destination, CommentedConfig parsed) {
		// the entries are read before anything is put: a StampedConfig holds its lock while its
		// entries are iterated
		List<String> keys = new ArrayList<>();
		List<Object> values = new ArrayList<>();
		for (CommentedConfig.Entry entry : parsed.entrySet()) {
			keys.add(entry.getKey());
			values.add(entry.getRawValue());
		}
		for (int i = 0; i < keys.size(); i++) {
			String key = keys.get(i);
			Object value = values.get(i);
			List<String> path = Collections.singletonList(key);
			boolean destinationHadValue = destination.contains(path);
			if (destination.get(path) instanceof Config table && value instanceof Config parsedTable
					&& !isInlineTable(parsedTable)) {
				CommentedConfig section = CommentedConfig.fake(table);
				CommentedConfig parsedSection = CommentedConfig.fake(parsedTable);
				putParsed(section, parsedSection);
				CommentLayout parsedLayout = parsedSection.getCommentLayout();
				if (parsedLayout != null) {
					parsingMode.putFooterComment(section, parsedLayout.getFooterComment(),
							parsedLayout.getBlankLinesBeforeFooter());
				}
			} else {
				parsingMode.put(destination, path, value);
			}
			parsingMode.putEntryComments(destination, key, parsed, destinationHadValue);
		}
	}

	private Config getSubTable(Config parentTable, List<String> path) {
		if (path.isEmpty()) {
			return parentTable;
		}
		Config currentConfig = parentTable;
		for (String key : path) {
			List<String> singleKey = Collections.singletonList(key);
			List<CommentedConfig> built = arrayOfTables(currentConfig, key);
			if (built != null) {
				// an array of tables this parse declared holds nothing but its tables, none of them
				// inline: the header goes to its last one without reading the others, so that n
				// elements followed by a header each are read in a time that grows with n, not
				// with its square
				declare(currentConfig, key);
				currentConfig = built.getLast();
				continue;
			}
			Object value = currentConfig.get(singleKey);
			if (value == null) {
				Config sub = parentTable.createSubConfig();
				created(sub);
				implicitTables.add(unwrapped(sub));
				currentConfig.set(singleKey, sub);
				declare(currentConfig, key);
				currentConfig = sub;
			} else if (value instanceof Config) {
				declare(currentConfig, key);
				currentConfig = (Config)value;
			} else if (value instanceof List<?> list) {
                if (!list.isEmpty() && list.stream().allMatch(Config.class::isInstance)) {// Arrays of tables
					declare(currentConfig, key);
					int lastIndex = list.size() - 1;
					currentConfig = (Config)list.get(lastIndex);
				} else {
					return null;
				}
			} else {
				return null;
			}
			if (this.isInlineTable(currentConfig)) {
				// reject modification of inline tables
				throw new ParsingException("Cannot modify an inline table after its creation. Key path: " + path);
			}
		}
		return currentConfig;
	}

	private void checkContainsOnlySubtables(Config table, List<String> path) {
		for (Entry entry : table.entrySet()) {
			Object value = entry.getValue();
			if (!(value instanceof Config || (value instanceof List && !((List<?>)value).isEmpty() && ((List<?>)value).getFirst() instanceof Config))) {
				throw new ParsingException("Table with path " + path + " has been declared twice.");
			}
		}
	}

	// --- Getters/setters for the settings ---
	public boolean isLenientWithSeparators() {
		return lenientSeparators;
	}

	/**
	 * Makes this parser lenient (if true) or strict (if false - this is the default) with
	 * key/values separators. In lenient mode, the parser accepts both '=' and ':' between
	 * keys and values. In strict mode, only the standard '=' is accepted.
	 *
	 * @param lenientSeparators true for lenient, false for strict
	 * @return this parser
	 */
	public TomlParser setLenientWithSeparators(boolean lenientSeparators) {
		this.lenientSeparators = lenientSeparators;
		return this;
	}

	public boolean isLenientWithBareKeys() {
		return lenientBareKeys;
	}

	/**
	 * Makes this parser lenient (if true) or strict (if false - this is the default) with bar keys.
	 * In lenient mode, almost all characters are allowed in bare keys. In struct mode, only the
	 * standard A-Za-z0-9_- range is allowed.
	 *
	 * @param lenientBareKeys true for lenient, false for strict
	 * @return this parser
	 */
	public TomlParser setLenientWithBareKeys(boolean lenientBareKeys) {
		this.lenientBareKeys = lenientBareKeys;
		return this;
	}

	public TomlParser setInitialStringBuilderCapacity(int initialStringBuilderCapacity) {
		this.initialStringBuilderCapacity = initialStringBuilderCapacity;
		return this;
	}

	public TomlParser setInitialListCapacity(int initialListCapacity) {
		this.initialListCapacity = initialListCapacity;
		return this;
	}

	@Override
	public ConfigFormat<CommentedConfig> getFormat() {
		return TomlFormat.instance();
	}

	ParsingMode getParsingMode() {
		return parsingMode;
	}

	public TomlVersion getTomlVersion() {
		return tomlVersion;
	}

	/**
	 * Sets the version of the TOML format that is accepted by this parser.
	 * See the TOML changelog at https://github.com/toml-lang/toml/blob/main/CHANGELOG.md.
	 *
	 * @param version the accepted version
	 */
	public void setTomlVersion(TomlVersion version) {
		this.tomlVersion = version;
	}

	// --- Configured objects creation ---
	<T> List<T> createList() {
		return new ArrayList<>(initialListCapacity);
	}

	CharsWrapper.Builder createBuilder() {
		return new CharsWrapper.Builder(initialStringBuilderCapacity);
	}

	// --- Comment management ---
	private String currentComment;

	/** One comment line, with what tells where its text goes. */
	private static final class CommentLine {
		private final String text;
		private final boolean indented;
		private final int blankLinesBefore;

		private CommentLine(String text, boolean indented, int blankLinesBefore) {
			this.text = text;
			this.indented = indented;
			this.blankLinesBefore = blankLinesBefore;
		}
	}

	/** The comment lines read before the next useful character, in the order of the file. */
	private final List<CommentLine> pendingComments = new ArrayList<>();
	/** The number of blank lines between the last comment line read and the next useful character. */
	private int trailingBlankLines;
	/** The configuration and the key of the last entry read, for the comment that closes it. */
	private CommentedConfig lastEntryConfig;
	private String lastEntryKey;
	/** The comment read after the name of a declared table, on the same line. */
	private CharsWrapper tableInlineComment;
	/** The comments read inside the value of the entry being parsed. */
	private final List<String> valueComments = new ArrayList<>();
	/** The first useful character, read while the header of the file was; -1 at the end of the
	 * data. */
	private int firstUsefulChar;
	/**
	 * The last character {@link #readUseful} returned: a table stops reading its entries on the
	 * "[" that opens the next declaration, which it consumes.
	 */
	private int lastUsefulChar = -1;
	private boolean resumeAfterHeader;
	/** The lines of the footer of the root, built during the parse and set once at its end. */
	private final List<CommentLine> rootFooter = new ArrayList<>();
	private int rootFooterBlankLines;
	/** The tables whose footer this parse has written already: a footer is set, never appended. */
	private final Set<CommentedConfig> footersWritten = Collections.newSetFromMap(new IdentityHashMap<>());
	/**
	 * The positions this parse has placed a comment at, per table. A key declared several times,
	 * an element of an array of tables, appends its comment to the one placed before it; a comment
	 * the table kept from a previous parse is replaced: {@code StampedConfig.clear()} and
	 * {@code MERGE} keep the comments of the entries.
	 */
	private final Map<CommentedConfig, Set<String>> placedComments = new IdentityHashMap<>();
	/**
	 * The comments this parse folds several blocks into, per table and position: the lines are
	 * gathered here and each comment is set once, at the end of the parse, so that reading n
	 * elements of an array of tables takes a time that grows with n, not with its square.
	 */
	private final Map<CommentedConfig, Map<String, FoldedComment>> foldedComments =
			new IdentityHashMap<>();

	/** The lines of a comment this parse folds blocks into, and how to set it on its table. */
	private static final class FoldedComment {
		private final StringBuilder text;
		private final Consumer<String> setter;
		/** Whether lines were added since the comment was set. */
		private boolean pending;

		private FoldedComment(String text, Consumer<String> setter) {
			this.text = new StringBuilder(text);
			this.setter = setter;
		}
	}

	private void clearComments() {
		currentComment = null;
		resumeAfterHeader = false;
		firstUsefulChar = -1;
		lastUsefulChar = -1;
		tableInlineComment = null;
		valueComments.clear();
		pendingComments.clear();
		trailingBlankLines = 0;
		lastEntryConfig = null;
		lastEntryKey = null;
		rootFooter.clear();
		rootFooterBlankLines = 0;
		footersWritten.clear();
		placedComments.clear();
		foldedComments.clear();
	}

	/**
	 * Records that this parse places a comment at a position of a table.
	 *
	 * @return {@code true} if this parse placed one there already, which the new one is appended to
	 */
	private boolean placedAlready(CommentedConfig table, String position, String key) {
		return !placedComments.computeIfAbsent(table, t -> new HashSet<>())
				.add(position + '\0' + key);
	}

	/**
	 * Places a comment at a position of a table. The first one this parse places there replaces the
	 * comment the table may have kept, and is set at once; the next ones are appended to it, in the
	 * order of the file, and the whole comment is set by {@link #applyFoldedComments()}.
	 *
	 * @param table    the table that holds the position
	 * @param position the name of the position
	 * @param key      the key of the entry
	 * @param text     the lines to place
	 * @param setter   sets the comment of the position on the table
	 */
	private void fold(CommentedConfig table, String position, String key, String text,
					  Consumer<String> setter) {
		Map<String, FoldedComment> positions =
				foldedComments.computeIfAbsent(table, t -> new HashMap<>());
		FoldedComment folded = positions.get(position + '\0' + key);
		if (folded == null) {
			positions.put(position + '\0' + key, new FoldedComment(text, setter));
			setter.accept(text);
			return;
		}
		if (!folded.text.isEmpty()) {
			folded.text.append('\n');
		}
		folded.text.append(text);
		folded.pending = true;
	}

	/** Sets the comments this parse appended blocks to, once each. */
	private void applyFoldedComments() {
		for (Map<String, FoldedComment> positions : foldedComments.values()) {
			for (FoldedComment folded : positions.values()) {
				if (folded.pending) {
					folded.setter.accept(folded.text.toString());
				}
			}
		}
		foldedComments.clear();
	}

	/**
	 * Reads the comment that ends a line, and leaves the input at the beginning of the next line:
	 * {@link Toml#readLine} stops before the newline, which would otherwise be read as a blank line.
	 *
	 * @param input the input to read
	 * @return the text of the comment, without the marker
	 */
	CharsWrapper readEndOfLineComment(CharacterInput input) {
		CharsWrapper comment = Toml.readLine(input);
		if (input.peek() == '\n') {
			input.read();
		}
		return comment;
	}

	void setTableInlineComment(CharsWrapper comment) {
		this.tableInlineComment = comment;
	}

	/**
	 * Stores the comment read after the name of a declared table: TOML has one place at the end of the
	 * line, and it is read back on the key of the table. The model has one end of line comment per
	 * key, so the one of a second element of an array of tables is folded in the comment before the
	 * key rather than replacing the one of the first element.
	 */
	private void applyTableInlineComment(Config parentConfig, List<String> key) {
		if (tableInlineComment == null) {
			return;
		}
		// the characters of a comment are checked whether a layout keeps it or not
		String text = normalizeComment(tableInlineComment);
		tableInlineComment = null;
		if (!(parentConfig instanceof CommentedConfig parent)
				|| parent.getCommentLayout() == null) {
			return;
		}
		CommentLayout layout = parent.getCommentLayout();
		if (!placedAlready(parent, "inline", key.getFirst())) {
			layout.setComment(key.getFirst(), CommentTarget.KEY, CommentPosition.INLINE, text);
			return;
		}
		fold(parent, "before", key.getFirst(), text, comment -> parent.setComment(key, comment));
	}

	/**
	 * Remembers the comments read inside the value of an entry: TOML has no place for them, they are
	 * folded in the comments before the value of the entry.
	 */
	void addValueComments(List<CharsWrapper> comments) {
		for (CharsWrapper comment : comments) {
			valueComments.add(normalizeComment(comment));
		}
	}

	/**
	 * Returns the table that holds an entry: the table it is declared in, or the sub-table that a
	 * dotted key creates. TOML declares {@code a.b = 1} in the table {@code a}, so the layout of that
	 * table carries the comments of the entry, under the key {@code b}.
	 *
	 * @param config the table the entry is declared in
	 * @param key    the key of the entry, possibly dotted
	 * @return the table that holds the entry
	 */
	CommentedConfig holderOf(CommentedConfig config, List<String> key) {
		if (key.size() <= 1) {
			return config;
		}
		Object sub = config.getRaw(key.subList(0, key.size() - 1));
		return sub instanceof CommentedConfig commented ? commented : config;
	}

	/**
	 * Places the comments read inside the value of the entry, after the ones before the key.
	 */
	void applyValueComments(CommentedConfig config, String key) {
		if (valueComments.isEmpty()) {
			return;
		}
		String text = String.join("\n", valueComments);
		valueComments.clear();
		CommentLayout layout = config.getCommentLayout();
		if (layout == null) {
			return;
		}
		fold(config, "beforeValue", key, text, comment ->
				layout.setComment(key, CommentTarget.VALUE, CommentPosition.BEFORE, comment));
	}

	void setLastEntry(CommentedConfig config, String key) {
		lastEntryConfig = config;
		lastEntryKey = key;
	}

	/**
	 * Skips the spaces, the newlines and the comments before the next useful character, remembering
	 * every comment line with the blank lines that precede it and whether it is indented: the blank
	 * lines and the indentation tell a footer from a comment before a key.
	 * <p>
	 * It must be called at the beginning of a line.
	 *
	 * @param input the input to read
	 * @return the next useful character, or -1 at the end of the data
	 */
	int readUseful(CharacterInput input) {
		lastUsefulChar = readUsefulChar(input);
		return lastUsefulChar;
	}

	private int readUsefulChar(CharacterInput input) {
		if (resumeAfterHeader) {
			// the header of the file was read with this method: its comments are the ones left
			resumeAfterHeader = false;
			return firstUsefulChar;
		}
		pendingComments.clear();
		trailingBlankLines = 0;
		int blankLines = 0;
		boolean lineHasContent = false;
		boolean lineHasIndent = false;
		while (true) {
			int next = input.read();
			if (next == -1) {
				trailingBlankLines = blankLines;
				return -1;
			}
			char c = (char)next;
			if (c == '\r') {
				// a CRLF line ending: the line ends here, and the line feed that follows belongs to
				// the same ending instead of starting an empty line
				if (!lineHasContent) {
					blankLines++;
				}
				lineHasContent = false;
				lineHasIndent = false;
				if (input.peek() == '\n') {
					input.read();
				}
			} else if (c == '\n') {
				if (!lineHasContent) {
					blankLines++;
				}
				lineHasContent = false;
				lineHasIndent = false;
			} else if (c == ' ' || c == '\t') {
				lineHasIndent = true;
			} else if (c == '#') {
				CharsWrapper comment = Toml.readLine(input);
				pendingComments.add(new CommentLine(normalizeComment(comment), lineHasIndent, blankLines));
				blankLines = 0;
				lineHasContent = true;
			} else {
				trailingBlankLines = blankLines;
				return next;// the character is consumed, like Toml.readUseful does
			}
		}
	}

	private List<CommentLine> takePendingComments() {
		List<CommentLine> group = new ArrayList<>(pendingComments);
		pendingComments.clear();
		return group;
	}

	private int takeTrailingBlankLines() {
		int blankLines = trailingBlankLines;
		trailingBlankLines = 0;
		return blankLines;
	}

	/**
	 * Places the comments read before an entry: the ones that end on its line are its comment before
	 * the key; the ones a blank line separates from it belong to the previous entry of the table,
	 * which has no other place for them.
	 *
	 * @param config      the table of the entry
	 * @param key         the key of the entry in that table
	 * @param previousKey the key of the entry above it, or {@code null} if there is none
	 */
	void applyEntryComments(CommentedConfig config, String key, String previousKey) {
		List<CommentLine> group = takePendingComments();
		int trailing = takeTrailingBlankLines();
		CommentLayout layout = config.getCommentLayout();
		int blankLinesBefore;
		if (group.isEmpty()) {
			blankLinesBefore = trailing;
		} else if (trailing > 0 && previousKey != null && layout != null) {
			// a blank line separates the comment from the entry: it closes the one above. The blank
			// lines above it have no place there: they are written below it, with the others
			// (data-model § 6 bis)
			layout.setComment(previousKey, CommentTarget.VALUE, CommentPosition.AFTER, join(group));
			blankLinesBefore = trailing + group.getFirst().blankLinesBefore;
		} else {
			// a blank line inside the block splits it, as above a table: the part above the last
			// blank line closes the entry above, the rest is glued to this one
			int split = previousKey == null || layout == null ? -1 : lastSplit(group);
			int closedBlankLines = 0;
			if (split > 0) {
				layout.setComment(previousKey, CommentTarget.VALUE, CommentPosition.AFTER,
						join(group.subList(0, split)));
				closedBlankLines = group.getFirst().blankLinesBefore;
				group = group.subList(split, group.size());
			}
			config.setComment(Collections.singletonList(key), join(group));
			// the blank lines above the comment and the ones below it: the model has one place for
			// both, and the second are written above the comment rather than lost
			blankLinesBefore = closedBlankLines + group.getFirst().blankLinesBefore + trailing;
		}
		if (layout != null && blankLinesBefore > 0) {
			layout.setBlankLinesBefore(key, blankLinesBefore);
		}
	}

	/**
	 * Places the comments read before the declaration of a table. A comment line glued to the header
	 * is the comment before the key of the new table; a line a blank line separates from the previous
	 * entry closes that entry; a line a blank line separates from the header is the footer of the
	 * table that ends, and the group is split at its last blank line when it holds both. A root that
	 * has no entry yet closes nothing: every line is the comment before the key of the new table.
	 *
	 * @param endingTable the table the previous entries belong to
	 * @param parent      the table that holds the declared table
	 * @param key         the key of the declared table
	 */
	void applyTableComments(CommentedConfig endingTable, boolean endingTableIsRoot,
							CommentedConfig parent, List<String> key) {
		List<CommentLine> group = takePendingComments();
		int trailing = takeTrailingBlankLines();
		if (group.isEmpty()) {
			placeBlankLinesBefore(parent, key.getFirst(), trailing);
			return;
		}
		if (endingTableIsRoot && lastEntryConfig == null) {
			// the root has no entry yet, so a block that would close it closes nothing: it is the
			// comment before the key of the declared table, in the order of the file
			// (data-model § 4, rule 4)
			setBeforeKey(parent, key, group);
			placeBlankLinesBefore(parent, key.getFirst(), group.getFirst().blankLinesBefore);
			return;
		}
		int split = lastSplit(group);
		if (split < 0 && trailing > 0) {
			// separated from the header by a blank line: the comment closes what precedes it
			int unplaced = closeWithTheEndingTable(endingTable, endingTableIsRoot, group);
			placeBlankLinesBefore(parent, key.getFirst(), trailing + unplaced);
			return;
		}
		if (split < 0) {
			setBeforeKey(parent, key, group);
			placeBlankLinesBefore(parent, key.getFirst(), group.getFirst().blankLinesBefore);
			return;
		}
		// the part above the last blank line closes the table that ends, the rest is glued to the
		// header of the declared table
		int unplaced = closeWithTheEndingTable(endingTable, endingTableIsRoot,
				group.subList(0, split));
		setBeforeKey(parent, key, group.subList(split, group.size()));
		// the blank lines below the block and those the closed part could not carry are written
		// above the comment of the declared table
		placeBlankLinesBefore(parent, key.getFirst(),
				group.get(split).blankLinesBefore + unplaced + trailing);
	}

	/**
	 * Finds where a block of comments splits: at its last blank line. The blank lines before its
	 * first line separate it from the entry above, they do not split it: a split point is a blank
	 * line between two of its lines.
	 *
	 * @return the index of the first line below the split point, or -1 if there is none
	 */
	private static int lastSplit(List<CommentLine> group) {
		int split = -1;
		for (int i = 1; i < group.size(); i++) {
			if (group.get(i).blankLinesBefore > 0) {
				split = i;
			}
		}
		return split;
	}

	/**
	 * Sets the blank lines before a declared table. A key declared several times, an array of
	 * tables, has one count for all its elements: the one before its first element, which the
	 * writer writes above it. The blank lines between two elements are not kept.
	 */
	private void placeBlankLinesBefore(CommentedConfig parent, String key, int blankLines) {
		CommentLayout layout = parent.getCommentLayout();
		if (layout != null && !placedAlready(parent, "blankLines", key) && blankLines > 0) {
			layout.setBlankLinesBefore(key, blankLines);
		}
	}

	/**
	 * Places a block that closes the table the previous entries belong to. The footer of a table is
	 * written above its first sub-table, glued, or at the end of the file; the footer of the root is
	 * the end of the file, so a block that closes the root elsewhere is not a footer: it closes the
	 * last entry of the root, its only other place.
	 *
	 * @param endingTable the table the previous entries belong to
	 * @param group       the lines of the block
	 * @return the blank lines above the block that the place it takes cannot carry: the caller
	 *         writes them below it, before the declared table (data-model § 6 bis)
	 */
	private int closeWithTheEndingTable(CommentedConfig endingTable, boolean endingTableIsRoot,
										List<CommentLine> group) {
		if (!endingTableIsRoot) {
			setFooter(endingTable, group);
			return 0;
		}
		CommentLayout endingLayout = lastEntryConfig == null ? null : lastEntryConfig.getCommentLayout();
		if (endingLayout == null || lastEntryKey == null) {
			return 0;
		}
		String key = lastEntryKey;
		fold(lastEntryConfig, "afterValue", key, join(group), comment ->
				endingLayout.setComment(key, CommentTarget.VALUE, CommentPosition.AFTER, comment));
		return group.getFirst().blankLinesBefore;
	}

	/**
	 * Places the comments left at the end of the file: the lines that are indented, or that are at
	 * column 0 and glued to the last entry, are the footer of the last table; a line at column 0 that
	 * a blank line separates from what precedes it opens the footer of the root, which is the end of
	 * the file. A file written by hand does not indent the entries of its tables, so a line in column
	 * 0 is still at the indentation of the last table; only the blank line before it tells the root
	 * apart.
	 *
	 * @param lastTable the table the last entries belong to
	 * @param root      the root of the configuration
	 */
	void applyEndComments(CommentedConfig lastTable, boolean lastTableIsRoot, CommentedConfig root) {
		List<CommentLine> group = takePendingComments();
		takeTrailingBlankLines();
		if (group.isEmpty()) {
			return;
		}
		if (lastTableIsRoot) {
			addRootFooter(group);// no table ends the file: every line is the footer of the root
			return;
		}
		int rootStart = group.size();
		for (int i = 0; i < group.size(); i++) {
			CommentLine line = group.get(i);
			// a line in column 0 after a blank line opens the footer of the root; an indented line,
			// or one glued to the entry above, closes the last table
			if (!line.indented && line.blankLinesBefore > 0) {
				rootStart = i;
				break;
			}
		}
		setFooter(lastTable, group.subList(0, rootStart));
		addRootFooter(group.subList(rootStart, group.size()));
	}

	/**
	 * Stores the comment at the end of the line of a value: TOML does not separate the end of the line
	 * of the key from the one of the value, so this text comes back in the value position.
	 */
	void setValueInlineComment(CommentedConfig config, String key, CharsWrapper comment) {
		if (comment == null) {
			return;
		}
		// the characters of a comment are checked whether a layout keeps it or not
		String text = normalizeComment(comment);
		CommentLayout layout = config.getCommentLayout();
		if (layout == null) {
			return;
		}
		layout.setComment(key, CommentTarget.VALUE, CommentPosition.INLINE, text);
	}

	private void setBeforeKey(CommentedConfig parent, List<String> key, List<CommentLine> group) {
		// a key that is declared several times, an element of an array of tables, has one comment
		// for all of them: the blocks are folded in the order of the file, so none is lost
		fold(parent, "before", key.getFirst(), join(group),
				comment -> parent.setComment(key, comment));
	}

	/**
	 * Sets the footer of a section. The first block this parse writes replaces the footer the section
	 * may have kept, the ones that follow are appended to it: a footer is built once, so that reading
	 * a document again does not write the previous one again.
	 */
	private void setFooter(CommentedConfig config, List<CommentLine> group) {
		CommentLayout layout = config.getCommentLayout();
		String footer = join(group);
		// a block made only of bare markers is dropped with its blank lines, like such a header
		if (footer.isBlank() || layout == null) {
			return;
		}
		String previous = footersWritten.add(config) ? null : layout.getFooterComment();
		layout.setFooterComment(previous == null || previous.isEmpty()
				? footer : previous + '\n' + footer);
		if (group.getFirst().blankLinesBefore > 0) {
			layout.setBlankLinesBeforeFooter(group.getFirst().blankLinesBefore);
		}
	}

	/**
	 * Adds lines to the footer of the root. It is applied at the end of the parse, once, through the
	 * parsing mode, like the header.
	 *
	 * @param group the lines of the block
	 */
	private void addRootFooter(List<CommentLine> group) {
		if (group.isEmpty()) {
			return;
		}
		if (rootFooter.isEmpty()) {
			rootFooterBlankLines = group.getFirst().blankLinesBefore;
		}
		for (CommentLine line : group) {
			// the blank lines before the first block of the footer are counted, the ones between
			// its blocks are an empty line of its text: nothing follows it to carry them
			// (data-model § 5)
			if (!rootFooter.isEmpty() && line.blankLinesBefore > 0) {
				for (int i = 0; i < line.blankLinesBefore; i++) {
					rootFooter.add(new CommentLine("", false, 0));
				}
			}
			rootFooter.add(line);
		}
	}

	private static String join(List<CommentLine> group) {
		StringBuilder text = new StringBuilder();
		boolean first = true;
		for (CommentLine line : group) {
			// an empty first line, the top of a banner, is a line of the comment too
			if (!first) {
				text.append('\n');
			}
			text.append(line.text);
			first = false;
		}
		return text.toString();
	}


	/**
	 * Reads the comment block at the beginning of the file, if any.
	 * <p>
	 * If the block is followed by a blank line, it is the header of the file: it is stored as the
	 * header comment and it is not attached to any entry. The comments that follow the blank line
	 * are the comment of the first entry, whatever its level is. Without a blank line, the block
	 * is the comment of the first entry.
	 */
	private void parseFileHeader(CharacterInput input, CommentedConfig config) {
		firstUsefulChar = readUseful(input);
		resumeAfterHeader = true;
		List<CommentLine> group = takePendingComments();
		int trailing = takeTrailingBlankLines();
		if (group.isEmpty()) {
			parsingMode.putHeaderComment(config, null);
			return;
		}
		// blank lines before the first comment line are the start of the file, not a separator
		int separator = -1;
		for (int i = 1; i < group.size(); i++) {
			if (group.get(i).blankLinesBefore > 0) {
				separator = i;
				break;
			}
		}
		if (separator < 0 && trailing == 0) {
			// glued to the first entry: the block is its comment, not a header
			pendingComments.addAll(group);
			parsingMode.putHeaderComment(config, null);
			return;
		}
		List<CommentLine> header = separator < 0 ? group : group.subList(0, separator);
		// the blank line that separates the header from what follows is the one the writer writes
		// after it: it is not a blank line before the first entry, but the ones below it are. The
		// writer counts it among the blank lines before a table, so they keep it
		int headerBlankLine = firstUsefulChar == '[' ? 0 : 1;
		if (separator >= 0) {
			List<CommentLine> firstEntryComments = group.subList(separator, group.size());
			for (int i = 0; i < firstEntryComments.size(); i++) {
				CommentLine line = firstEntryComments.get(i);
				pendingComments.add(i == 0
						? new CommentLine(line.text, line.indented,
								line.blankLinesBefore - headerBlankLine)
						: line);
			}
			trailingBlankLines = trailing;
		} else {
			trailingBlankLines = trailing - headerBlankLine;
		}
		// a header made only of empty comment lines is dropped, like the YAML parser does
		String headerText = join(header);
		parsingMode.putHeaderComment(config, headerText.isBlank() ? null : headerText);
	}

	/**
	 * Validates a comment line, removes the space that may follow the '#' and the spaces at the end of
	 * the line, as the YAML parser does (data-model § 5).
	 *
	 * @param comment the content of a comment line, without the '#'
	 * @return the normalized content of the comment line
	 */
	private String normalizeComment(CharsWrapper comment) {
		String str = comment.toString();
		// control characters other than tab are not permitted in comments
		final String text = str;
		str.codePoints().forEach(c -> {
			if (c == '\t' || c == '\n') {
				return;
			}
			if (c <= 0x001F || c == 0x007F) {
				throw new ParsingException("Invalid control character in comment: " + text);
			}
			if (c > 0xD7FF && c < 0xE000) {
				throw new ParsingException("Invalid unicode codepoint in comment: " + text);
			}
		});
		if (str.startsWith(" ")) {
			str = str.substring(1);
		}
		int end = str.length();
		while (end > 0 && (str.charAt(end - 1) == ' ' || str.charAt(end - 1) == '\t')) {
			end--;
		}
		return str.substring(0, end);
	}

	String consumeComment() {
		String comment = currentComment;
		currentComment = null;
		return comment;
	}

	void setComment(CharsWrapper comment) {
		if (comment != null) {
			String str = normalizeComment(comment);
			if (currentComment == null) {
				currentComment = str;
			} else {
				currentComment = currentComment + '\n' + str;
			}
		}
	}

	void setComment(List<CharsWrapper> commentsList) {
		for (CharsWrapper comment : commentsList) {
			setComment(comment);// Appends the line to the current comment if any
		}
	}
}
