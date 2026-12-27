package re.neotamia.nightconfig.serde.testkit;

import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.ConfigFormat;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.io.ConfigParser;
import re.neotamia.nightconfig.core.io.ConfigWriter;
import re.neotamia.nightconfig.hocon.HoconFormat;
import re.neotamia.nightconfig.json.JsonFormat;
import re.neotamia.nightconfig.toml.TomlFormat;
import re.neotamia.nightconfig.yaml.YamlFormat;

import java.util.List;

/**
 * The formats of the fork, used by the shared suites of the conversion engines: a configuration is
 * written and read in every format, since the accepted value types and the text round trip differ
 * from one format to the next.
 */
public final class Formats {

    private static final List<Format> ALL = List.of(
            new Format("json", JsonFormat.fancyInstance()),
            new Format("toml", TomlFormat.instance()),
            new Format("yaml", YamlFormat.defaultInstance()),
            new Format("hocon", HoconFormat.instance()));

    private Formats() {
    }

    /**
     * @return the four formats of the fork, JSON first
     */
    public static List<Format> all() {
        return ALL;
    }

    /**
     * @return the formats that accept comments, in the order of {@link #all()}
     */
    public static List<Format> commented() {
        return ALL.stream().filter(Format::supportsComments).toList();
    }

    /**
     * One format of the fork, with the operations the suites need.
     */
    public static final class Format {
        private final String name;
        private final ConfigFormat<? extends Config> format;

        private Format(String name, ConfigFormat<? extends Config> format) {
            this.name = name;
            this.format = format;
        }

        /**
         * @return the name of the format, used in the test names
         */
        public String name() {
            return name;
        }

        /**
         * @return {@code true} if the format supports {@code CommentedConfig}
         */
        public boolean supportsComments() {
            return format.supportsComments();
        }

        /**
         * @return a new empty configuration of this format
         */
        public Config createConfig() {
            return format.createConfig();
        }

        /**
         * @return a writer of this format
         */
        public ConfigWriter createWriter() {
            return format.createWriter();
        }

        /**
         * @return a parser of this format
         */
        public ConfigParser<? extends Config> createParser() {
            return format.createParser();
        }

        /**
         * Writes a configuration to text.
         *
         * @param config the configuration to write
         * @return the text of the configuration in this format
         */
        public String writeToString(UnmodifiableConfig config) {
            return format.createWriter().writeToString(config);
        }

        /**
         * Parses the text of a configuration.
         *
         * @param text a configuration in this format
         * @return the parsed configuration
         */
        public Config parse(String text) {
            return format.createParser().parse(text);
        }

        @Override
        public String toString() {
            return name;
        }
    }
}
