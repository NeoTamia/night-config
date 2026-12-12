package re.neotamia.nightconfig.core.file;

import re.neotamia.nightconfig.core.CommentedConfig;

/** A filter that is applied when a {@link FileConfig} is loaded and reloaded.
 * It can accept or reject the (re)load, based on the new version of the config.
 * If the (re)load is rejected, the config will not change.
 */
@FunctionalInterface
public interface ConfigLoadFilter {
    /**
     * Filters the new version of a config, before it has been applied on the config itself.
     * <p>
     * The new version is a config of its own, and it is not always the one that is applied: in
     * {@link re.neotamia.nightconfig.core.io.ParsingMode#MERGE} and
     * {@link re.neotamia.nightconfig.core.io.ParsingMode#ADD} the filter is given a copy of the new
     * version of the file, and the file is then read into the configuration again, by the mode. A
     * change the filter makes to the configuration it receives is therefore dropped: it can only
     * accept or reject the load. A {@link re.neotamia.nightconfig.core.io.ParsingMode#REPLACE}
     * load applies that configuration, changes included.
     * 
     * @param newConfig the new configuration
     * @return {@code true} to accept the new version, {@code false} to reject it
     */
    boolean acceptNewVersion(CommentedConfig newConfig);
}
