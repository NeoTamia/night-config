package re.neotamia.nightconfig.core.io;

import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.CommentLayout;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.IncompatibleIntermediaryLevelException;
import re.neotamia.nightconfig.core.utils.StringUtils;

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
