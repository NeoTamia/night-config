package re.neotamia.nightconfig.core.io;

import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.CommentLayout;
import re.neotamia.nightconfig.core.CommentPosition;
import re.neotamia.nightconfig.core.CommentTarget;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.IncompatibleIntermediaryLevelException;
import re.neotamia.nightconfig.core.ListComments;
import re.neotamia.nightconfig.core.UnmodifiableCommentLayout;
import re.neotamia.nightconfig.core.UnmodifiableCommentedConfig;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.UnmodifiableListComments;
import re.neotamia.nightconfig.core.utils.StringUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * @author TheElectronWill
 */
public enum ParsingMode {
	/**
	 * Replaces the existing config by the parsed one: the values, the comments, the header and the
	 * footer of the destination are those of the parsed config.
	 */
	REPLACE(Config::clear, Config::set, Map::put),

	/**
	 * Merges the parsed config with the existing one: the parsed values are prioritary.
	 * <p>
	 * The merge is deep for the tables: a table of the parsed config over a table of the
	 * destination puts its entries into it, key by key, recursively, and the entries only the
	 * destination has are kept. Any other value is put whole, the parsed one replacing the one of
	 * the destination: a list, an array of tables, and a table a format writes as a single value,
	 * a TOML inline table. {@code a = {x = 1}} read over a table {@code a} that holds {@code x}
	 * and {@code y} gives {@code a = {x = 1}}; {@code [a]\nx = 1} gives {@code x = 1, y = 2}.
	 * <p>
	 * The comments of the parsed entries are prioritary too: a comment the parsed entry has
	 * replaces the one the destination has at the same position, and a position the parsed entry
	 * has no comment at keeps the comment of the destination. MERGE never removes a comment: a
	 * comment deleted from a file comes back from the destination when the file is merged into it
	 * again; {@link #REPLACE} reads a file again as it is. When an entry changes between a table
	 * and another value, the destination drops the comments of the entry other than the one before
	 * its key, which described the value it had. The comments of the items of a list are those of
	 * the parsed list. The header and the footer are put the same way (see {@link #putParsed}).
	 */
	MERGE(c -> {}, (cfg, path, value) -> {
		try {
			return cfg.set(path, value);
		} catch (IncompatibleIntermediaryLevelException ex) {
			// remove intermediary levels until it works
			for (int i = path.size(); i > 0; i--) {
				List<String> prefix = path.subList(0, i);
				cfg.remove(prefix);
				try {
					return cfg.set(path, value);
				} catch (IncompatibleIntermediaryLevelException again) {
					// ignore and continue to remove intermediary levels
				}
			}
			return null;
		}
	}, Map::put),

	/**
	 * Adds the parsed values to the config: the existing values are prioritary and will not be
	 * replaced.
	 * <p>
	 * The add is deep for the tables, like {@link #MERGE}: a table of the parsed config over a
	 * table of the destination adds the entries the destination does not have, recursively. Any
	 * other value of the destination is kept whole: a list, an array of tables, a TOML inline
	 * table, and a value that is not a table where the parsed config has a table.
	 * <p>
	 * The comments follow the values: an entry the destination keeps keeps its comments, its blank
	 * lines and the comments of its list items, and the comments of the parsed entry are dropped
	 * with its value; an entry that is added comes with its comments. The header and the footer are
	 * put only when the destination has none (see {@link #putParsed}).
	 */
	ADD(c -> {}, (cfg, path, value) -> {
		try {
			cfg.add(path, value);
		} catch (IncompatibleIntermediaryLevelException ex) {
			// ignore: we keep the existing value
		}
		return null;
	}, Map::putIfAbsent);

	private final Consumer<? super Config> preparationAction;
	private final PutAction putAction;
	private final MapPutAction mapPutAction;

	ParsingMode(Consumer<? super Config> preparationAction, PutAction putAction, MapPutAction mapPutAction) {
		this.preparationAction = preparationAction;
		this.putAction = putAction;
		this.mapPutAction = mapPutAction;
	}

	/**
	 * Prepare the config to be parsed with this mode. This method is called before the parsed
	 * data is put into the config.
	 *
	 * @param config the config that will be parsed
	 */
	public void prepareParsing(Config config) {
		preparationAction.accept(config);
	}

	/**
	 * Puts (set or add) a value into the config
	 *
	 * @return the previous value if any, or null if none
	 */
	public Object put(Config config, List<String> key, Object value) {
		return putAction.put(config, key, value);
	}

	/**
	 * Puts (set or add) a value into the config
	 *
	 * @return the previous value if any, or null if none
	 */
	public Object put(Config config, String key, Object value) {
		return putAction.put(config, key, value);
	}

	/**
	 * Puts (set or add) a value into the config
	 *
	 * @return the previous value if any, or null if none
	 */
	public Object put(Map<String, Object> map, String key, Object value) {
		return mapPutAction.put(map, key, value);
	}

	/**
	 * Puts the header comment of a parsed config into a destination config, according to this
	 * parsing mode.
	 * <p>
	 * {@link #REPLACE} always updates the header, and removes it when the parsed config has none.
	 * {@link #MERGE} updates it only when the parsed config has one. {@link #ADD} updates it only
	 * when the destination doesn't have one yet.
	 *
	 * @param destination   the config to update
	 * @param headerComment the header comment that has been parsed, or null if there is none
	 */
	public void putHeaderComment(CommentedConfig destination, @Nullable String headerComment) {
		switch (this) {
			case REPLACE:
				if (headerComment == null) {
					destination.removeHeaderComment();
				} else {
					destination.setHeaderComment(headerComment);
				}
				break;
			case MERGE:
				if (headerComment != null) {
					destination.setHeaderComment(headerComment);
				}
				break;
			case ADD:
				if (headerComment != null && destination.getHeaderComment() == null) {
					destination.setHeaderComment(headerComment);
				}
				break;
		}
	}

	/**
	 * Puts the footer comment of the root of a parsed config into a destination config, according to
	 * this parsing mode, the way {@link #putHeaderComment} does for the header.
	 * <p>
	 * {@link #REPLACE} always updates the footer, and removes it when the parsed config has none.
	 * {@link #MERGE} updates it only when the parsed config has one. {@link #ADD} updates it only when
	 * the destination doesn't have one yet.
	 * <p>
	 * The footer of a section survives {@code clear()}, so a parser that appends to it instead of
	 * setting it once writes it again on every reload.
	 * <p>
	 * A footer that holds no text is no footer for {@link #MERGE} and {@link #ADD}, which keep the
	 * one of the destination. {@link #REPLACE} takes the footer of the document as it is, a footer
	 * of bare markers included: the TOML writer writes such a footer back, while the YAML writer
	 * drops it.
	 *
	 * @param destination            the config to update
	 * @param footerComment          the footer comment that has been parsed, or null if there is none
	 * @param blankLinesBeforeFooter the blank lines the parsed config has before its footer
	 */
	public void putFooterComment(CommentedConfig destination, @Nullable String footerComment,
			int blankLinesBeforeFooter) {
		CommentLayout layout = destination.getCommentLayout();
		if (layout == null) {
			return;
		}
		String footer = footerComment == null || footerComment.isBlank() ? null : footerComment;
		switch (this) {
			case REPLACE:
				layout.setFooterComment(footerComment);
				layout.setBlankLinesBeforeFooter(footerComment == null ? 0 : blankLinesBeforeFooter);
				break;
			case MERGE:
				if (footer != null) {
					layout.setFooterComment(footer);
					layout.setBlankLinesBeforeFooter(blankLinesBeforeFooter);
				}
				break;
			case ADD:
				if (footer != null && layout.getFooterComment() == null) {
					layout.setFooterComment(footer);
					layout.setBlankLinesBeforeFooter(blankLinesBeforeFooter);
				}
				break;
		}
	}

	/**
	 * Puts a parsed config into a destination, according to this parsing mode: its values, the
	 * comments of its entries, its header and its footer. The tables are merged deeply and the
	 * other values are put whole, as {@link #MERGE} and {@link #ADD} describe; {@link #REPLACE}
	 * clears the destination, its comments included, before it puts the parsed config.
	 * <p>
	 * A parser reads a document alone, into a new section made by the destination, then puts it
	 * with this method: the document is checked against its own values only, and a document that
	 * is refused leaves the destination as it was.
	 * <p>
	 * A table the destination lacks is put by reference, not copied: the destination holds it, so
	 * the parsed config must not be modified afterwards. The parsed config should be created with
	 * {@code destination.createSubConfig()}, so that the tables it holds have the type of the
	 * tables of the destination, a StampedConfig for instance. A destination that refuses a
	 * value, a checked config for instance, may be left partially merged.
	 * <p>
	 * A config put into itself is put nowhere: it is left exactly as it is, whatever the mode.
	 *
	 * @param destination the config to put the parsed values into
	 * @param parsed      the parsed config
	 */
	public void putParsed(Config destination, UnmodifiableConfig parsed) {
		putParsed(destination, parsed, null);
	}

	/**
	 * Puts a parsed config into a destination, according to this parsing mode, like
	 * {@link #putParsed(Config, UnmodifiableConfig)}, with the tables the format writes as a
	 * single value: they are put whole, never merged into a table of the destination.
	 *
	 * @param destination the config to put the parsed values into
	 * @param parsed      the parsed config
	 * @param putWhole    tells the tables of the parsed config that are put whole, a TOML inline
	 *                    table; {@code null} if there is none
	 */
	public void putParsed(Config destination, UnmodifiableConfig parsed,
			@Nullable Predicate<? super UnmodifiableConfig> putWhole) {
		if (destination == parsed) {
			return;// a config put into itself has nothing to put, a REPLACE would empty it
		}
		CommentedConfig section = CommentedConfig.fake(destination);
		if (this == REPLACE) {
			prepareParsing(destination);
			section.clearComments();
			CommentLayout layout = section.getCommentLayout();
			if (layout != null) {
				layout.clear();// the footer of a section survives clear()
			}
		}
		putSection(section, parsed, putWhole);
	}

	/** Puts the entries, the header and the footer of a parsed section into a section. */
	private void putSection(CommentedConfig destination, UnmodifiableConfig parsed,
			@Nullable Predicate<? super UnmodifiableConfig> putWhole) {
		UnmodifiableCommentedConfig commented =
				parsed instanceof UnmodifiableCommentedConfig c ? c : null;
		if (commented != null) {
			putHeaderComment(destination, commented.getHeaderComment());
		}
		// the entries are read before anything is put: a StampedConfig holds its lock while its
		// entries are iterated
		List<String> keys = new ArrayList<>();
		List<Object> values = new ArrayList<>();
		for (UnmodifiableConfig.Entry entry : parsed.entrySet()) {
			keys.add(entry.getKey());
			values.add(entry.getRawValue());
		}
		for (int i = 0; i < keys.size(); i++) {
			putEntry(destination, keys.get(i), values.get(i), commented, putWhole);
		}
		UnmodifiableCommentLayout layout = commented == null ? null : commented.getCommentLayout();
		if (layout != null) {
			putFooterComment(destination, layout.getFooterComment(),
					layout.getBlankLinesBeforeFooter());
		}
	}

	/** Puts an entry of a parsed section, and its comments, into a section. */
	private void putEntry(CommentedConfig destination, String key, Object value,
			@Nullable UnmodifiableCommentedConfig parsed,
			@Nullable Predicate<? super UnmodifiableConfig> putWhole) {
		List<String> path = Collections.singletonList(key);
		boolean hadValue = destination.contains(path);
		Object existing = hadValue ? destination.get(path) : null;
		if (existing instanceof Config table && value instanceof UnmodifiableConfig parsedTable
				&& (putWhole == null || !putWhole.test(parsedTable))) {
			putSection(CommentedConfig.fake(table), parsedTable, putWhole);
		} else {
			put(destination, path, value);
		}
		if (parsed == null || !takesEntry(hadValue)) {
			return;// ADD keeps the comments of the value it keeps
		}
		boolean kindChanged = hadValue
				&& (existing instanceof UnmodifiableConfig) != (value instanceof UnmodifiableConfig);
		putEntryComments(destination, key, parsed, kindChanged);
	}

	/** Whether the parsed entry takes the place of the entry of the destination. */
	private boolean takesEntry(boolean destinationHasValue) {
		return this != ADD || !destinationHasValue;
	}

	/**
	 * Puts the comments of a parsed entry over the ones of the destination: each comment the
	 * parsed entry has replaces the one at the same position, and a position it has no comment at
	 * keeps the one of the destination; so do the blank lines. The comments of the items of a list
	 * are those of the parsed list.
	 *
	 * @param kindChanged whether the entry changed between a table and another value: the
	 *                    comments of the destination other than the one before the key are dropped
	 */
	private static void putEntryComments(CommentedConfig destination, String key,
			UnmodifiableCommentedConfig parsed, boolean kindChanged) {
		List<String> path = Collections.singletonList(key);
		String comment = parsed.getComment(path);
		if (comment != null && !comment.isEmpty()) {
			destination.setComment(path, comment);
		}
		CommentLayout layout = destination.getCommentLayout();
		if (layout == null) {
			return;
		}
		if (kindChanged) {
			layout.removeEntry(key);
		} else {
			layout.removeListComments(key);// they belong to the previous value
		}
		UnmodifiableCommentLayout parsedLayout = parsed.getCommentLayout();
		if (parsedLayout == null) {
			return;
		}
		for (CommentTarget node : CommentTarget.values()) {
			for (CommentPosition position : CommentPosition.values()) {
				if (node == CommentTarget.KEY && position == CommentPosition.BEFORE) {
					continue;// the comment before the key, put above
				}
				String text = parsedLayout.getComment(key, node, position);
				if (text != null && !text.isEmpty()) {
					layout.setComment(key, node, position, text);
				}
			}
		}
		int blankLines = parsedLayout.getBlankLinesBefore(key);
		if (blankLines > 0) {
			layout.setBlankLinesBefore(key, blankLines);
		}
		UnmodifiableListComments items = parsedLayout.getListComments(key);
		if (items != null && !items.isEmpty()) {
			ListComments copy = layout.getOrCreateListComments(key);
			for (int index : items.indices()) {
				copy.setAbove(index, items.getAbove(index));
				copy.setInline(index, items.getInline(index));
			}
			copy.setFingerprint(items.getFingerprint());
		}
	}

	@FunctionalInterface
	private interface PutAction {
		Object put(Config config, List<String> key, Object value);

		default Object put(Config config, String key, Object value) {
			return put(config, StringUtils.split(key, '.'), value);
		}
	}

	@FunctionalInterface
	private interface MapPutAction {
		Object put(Map<String, Object> map, String key, Object value);
	}
}
