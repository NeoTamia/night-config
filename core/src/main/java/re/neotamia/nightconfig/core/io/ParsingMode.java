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

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * @author TheElectronWill
 */
public enum ParsingMode {
	/**
	 * Replaces the existing config by the parsed one.
	 */
	REPLACE(Config::clear, Config::set, Map::put),

	/**
	 * Merges the parsed config with the existing one: the parsed values are prioritary.
	 * When used with a parser, it performs a shallow merge, not a deep one.
	 * <p>
	 * The comments of the parsed entries are prioritary too: a comment the parsed entry has
	 * replaces the one the destination has at the same position, and a position the parsed entry
	 * has no comment at keeps the comment of the destination; the comments of the items of a list
	 * are those of the parsed list (see {@link #putEntryComments}).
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
	 * When used with a parser, it performs a shallow add, not a deep one.
	 * <p>
	 * The comments follow the values: an entry the destination keeps keeps its comments, its blank
	 * lines and the comments of its list items, and the comments of the parsed entry are dropped
	 * with its value; an entry that is added comes with its comments (see
	 * {@link #putsEntryComments}).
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
		switch (this) {
			case REPLACE:
				layout.setFooterComment(footerComment);
				layout.setBlankLinesBeforeFooter(footerComment == null ? 0 : blankLinesBeforeFooter);
				break;
			case MERGE:
				if (footerComment != null) {
					layout.setFooterComment(footerComment);
					layout.setBlankLinesBeforeFooter(blankLinesBeforeFooter);
				}
				break;
			case ADD:
				if (footerComment != null && layout.getFooterComment() == null) {
					layout.setFooterComment(footerComment);
					layout.setBlankLinesBeforeFooter(blankLinesBeforeFooter);
				}
				break;
		}
	}

	/**
	 * Tells whether a parser puts the comments of a parsed entry into the destination: the
	 * comments of an entry follow its value. {@link #REPLACE} and {@link #MERGE} put them, the
	 * value of the parsed entry being put; {@link #ADD} puts them only when the destination has
	 * no value at the key, and keeps the comments of a value it keeps.
	 * <p>
	 * It must be called before the parsed value is put into the destination.
	 *
	 * @param destination the section the entry is put into
	 * @param key         the key of the entry in that section, a direct key
	 * @return {@code true} if the parser puts the comments of the parsed entry
	 */
	public boolean putsEntryComments(UnmodifiableConfig destination, String key) {
		return takesEntry(destination.contains(Collections.singletonList(key)));
	}

	/** Whether the parsed entry takes the place of the entry of the destination. */
	private boolean takesEntry(boolean destinationHasValue) {
		return this != ADD || !destinationHasValue;
	}

	/**
	 * Puts the comments of an entry of a parsed section into the destination section, according
	 * to this parsing mode: its comment before the key, its comments at the other positions, the
	 * blank lines before it and the comments of its list items.
	 * <p>
	 * When the parsed entry takes the place of the entry of the destination (see
	 * {@link #putsEntryComments}), each comment the parsed entry has replaces the one the
	 * destination has at the same position, and the positions the parsed entry has no comment at
	 * keep the comment of the destination, the way {@link #MERGE} keeps a header when the parsed
	 * config has none; so do the blank lines. The comments of the items of a list belong to the
	 * list they were read with: they are replaced by those of the parsed entry, or removed when it
	 * has none. Otherwise, in {@link #ADD}, the destination keeps all of them.
	 *
	 * @param destination         the section the entry is put into
	 * @param key                 the key of the entry, a direct key
	 * @param parsed              the section the entry was parsed into
	 * @param destinationHadValue whether the destination had a value at the key before the
	 *                            parsed one was put
	 */
	public void putEntryComments(CommentedConfig destination, String key,
			UnmodifiableCommentedConfig parsed, boolean destinationHadValue) {
		if (!takesEntry(destinationHadValue)) {
			return;
		}
		List<String> path = Collections.singletonList(key);
		String comment = parsed.getComment(path);
		if (comment != null && !comment.isEmpty()) {
			destination.setComment(path, comment);
		}
		CommentLayout layout = destination.getCommentLayout();
		UnmodifiableCommentLayout parsedLayout = parsed.getCommentLayout();
		if (layout == null || parsedLayout == null) {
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
		// the comments of the items belong to the list they were read with, which replaces the
		// value of the destination: the ones of the previous value are dropped
		layout.removeListComments(key);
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
