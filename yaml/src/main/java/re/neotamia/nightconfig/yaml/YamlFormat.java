package re.neotamia.nightconfig.yaml;

import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.ConfigFormat;
import re.neotamia.nightconfig.core.file.FormatDetector;
import re.neotamia.nightconfig.core.io.ConfigParser;
import re.neotamia.nightconfig.core.io.ConfigWriter;
import org.snakeyaml.engine.v2.api.Dump;
import org.snakeyaml.engine.v2.api.DumpSettings;
import org.snakeyaml.engine.v2.api.Load;
import org.snakeyaml.engine.v2.api.LoadSettings;
import org.snakeyaml.engine.v2.common.FlowStyle;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * YAML format using SnakeYaml Engine V2 with comment support.
 *
 * @author TheElectronWill
 */
public final class YamlFormat implements ConfigFormat<CommentedConfig> {
    public static final LoadSettings LOAD_SETTINGS = LoadSettings.builder()
            .setAllowDuplicateKeys(false)
            .setMaxAliasesForCollections(50)
            .setAllowRecursiveKeys(false)
            .setParseComments(true)
            .build();
    public static final DumpSettings DUMP_SETTINGS = DumpSettings.builder()
            .setDefaultFlowStyle(FlowStyle.BLOCK)
            .setIndent(2)
            .setCanonical(false)
            .setDumpComments(true)
            .setMultiLineFlow(false)
            .setIndicatorIndent(2)
            .setIndentWithIndicator(true)
            .build();
    private static final ThreadLocal<YamlFormat> LOCAL_DEFAULT_FORMAT = ThreadLocal.withInitial(
            () -> new YamlFormat(LOAD_SETTINGS, DUMP_SETTINGS, UnknownTagPolicy.REJECT));

    /**
     * @return the default instance of YamlFormat
     */
    public static YamlFormat defaultInstance() {
        return LOCAL_DEFAULT_FORMAT.get();
    }

    /**
     * Creates an instance of YamlFormat, set with the specified Load and Dump objects.
     *
     * @param loadSettings the LoadSettings object to use for parsing
     * @param dumpSettings the DumpSettings object to use for writing
     * @return a new instance of YamlFormat
     */
    public static YamlFormat configuredInstance(LoadSettings loadSettings, DumpSettings dumpSettings) {
        return new YamlFormat(loadSettings, dumpSettings, UnknownTagPolicy.REJECT);
    }

    /**
     * Creates an instance of YamlFormat with the specified settings and unknown tag policy.
     *
     * @param loadSettings     the LoadSettings object to use for parsing
     * @param dumpSettings     the DumpSettings object to use for writing
     * @param unknownTagPolicy what the parser does with a tag that is not a standard YAML tag
     * @return a new instance of YamlFormat
     */
    public static YamlFormat configuredInstance(LoadSettings loadSettings, DumpSettings dumpSettings,
                                                UnknownTagPolicy unknownTagPolicy) {
        return new YamlFormat(loadSettings, dumpSettings, unknownTagPolicy);
    }

    /**
     * Creates an instance of YamlFormat, set with the specified Load object.
     *
     * @param loadSettings the LoadSettings object to use
     * @return a new instance of YamlFormat
     */
    public static YamlFormat configuredInstance(LoadSettings loadSettings) {
        return new YamlFormat(loadSettings, DUMP_SETTINGS, UnknownTagPolicy.REJECT);
    }

    /**
     * @return a new config with the format {@link YamlFormat#defaultInstance()}.
     */
    public static Config newConfig() {
        return defaultInstance().createConfig();
    }

    /**
     * @return a new config with the given map creator
     */
    public static Config newConfig(Supplier<Map<String, Object>> mapCreator) {
        return defaultInstance().createConfig(mapCreator);
    }

    /**
     * @return a new concurrent config with the format {@link YamlFormat#defaultInstance()}.
     */
    public static Config newConcurrentConfig() {
        return defaultInstance().createConcurrentConfig();
    }

    static {
        if (FormatDetector.isAutoRegisterEnabled()) {
            FormatDetector.registerExtension("yaml", YamlFormat::defaultInstance);
            FormatDetector.registerExtension("yml", YamlFormat::defaultInstance);
        }
    }

    private final LoadSettings loadSettings;
    private final Load yaml;
    private final DumpSettings dumpSettings;
    private final Dump yamlDump;
    private final UnknownTagPolicy unknownTagPolicy;

    private YamlFormat(LoadSettings loadSettings, DumpSettings dumpSettings, UnknownTagPolicy unknownTagPolicy) {
        this.yaml = new Load(loadSettings);
        this.yamlDump = new Dump(dumpSettings);
        this.loadSettings = loadSettings;
        this.dumpSettings = dumpSettings;
        this.unknownTagPolicy = unknownTagPolicy;
    }

    @Override
    public ConfigWriter createWriter() {
        return new YamlWriter(dumpSettings);
    }

    @Override
    public ConfigParser<CommentedConfig> createParser() {
        return new YamlParser(this);
    }

    @Override
    public CommentedConfig createConfig(Supplier<Map<String, Object>> mapCreator) {
        return CommentedConfig.of(mapCreator, this);
    }

    @Override
    public boolean supportsComments() {
        return true;
    }

    @Override
    public boolean supportsType(Class<?> type) {
        return type == null
                || type.isEnum()
                || type == Boolean.class
                || type == String.class
                || type == java.util.Date.class
                || type == java.sql.Date.class
                || type == java.sql.Timestamp.class
                || type == byte[].class
                || type == Object[].class
                || Number.class.isAssignableFrom(type)
                || Set.class.isAssignableFrom(type)
                || List.class.isAssignableFrom(type)
                || Map.class.isAssignableFrom(type)
                || Config.class.isAssignableFrom(type);
    }

    public LoadSettings getLoadSettings() {
        return loadSettings;
    }

    /**
     * @return the SnakeYAML Engine loader built from the settings of this format
     * <p>
     * It is the raw engine: it bypasses the unknown tag policy and the safety checks of the parser.
     * A {@code !!binary}, a {@code !!set} or a constructor registered in the settings all work
     * through it, so it builds the Java objects a configuration must never hold. Use
     * {@link #createParser()} to read a configuration.
     */
    public Load getYaml() {
        return yaml;
    }

    public DumpSettings getDumpSettings() {
        return dumpSettings;
    }

    public Dump getYamlDump() {
        return yamlDump;
    }

    /**
     * @return what the parser does with a tag that is not a standard YAML tag
     */
    public UnknownTagPolicy getUnknownTagPolicy() {
        return unknownTagPolicy;
    }
}
