package re.neotamia.nightconfig.hocon;

import com.typesafe.config.*;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.ConfigFormat;
import re.neotamia.nightconfig.core.concurrent.ConcurrentCommentedConfig;
import re.neotamia.nightconfig.core.io.ConfigParser;
import re.neotamia.nightconfig.core.io.ParsingException;
import re.neotamia.nightconfig.core.io.ParsingMode;

import java.io.Reader;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.*;
import java.util.stream.Collectors;

import static re.neotamia.nightconfig.core.NullObject.NULL_OBJECT;

/**
 * A HOCON parser that uses the typesafehub config library.
 *
 * @author TheElectronWill
 * @see <a href="https://github.com/typesafehub/config/blob/master/HOCON.md">HOCON spec by
 * typesafehub</a>
 */
public final class HoconParser implements ConfigParser<CommentedConfig> {
    private static final ConfigParseOptions OPTIONS = ConfigParseOptions.defaults()
            .setAllowMissing(false)
            .setSyntax(ConfigSyntax.CONF);

    @Override
    public ConfigFormat<CommentedConfig> getFormat() {
        return HoconFormat.instance();
    }

    @Override
    public CommentedConfig parse(Reader reader) {
        CommentedConfig config = HoconFormat.instance().createConfig();
        parse(reader, config, ParsingMode.MERGE);
        return config;
    }

    @Override
    public void parse(Reader reader, Config destination, ParsingMode parsingMode) {
        try {
            // the document is read whole: the header is read again from its start, and the reader
            // of a file, a BufferedReader, cannot be read again
            StringWriter text = new StringWriter();
            reader.transferTo(text);
            String document = text.toString();
            ConfigObject parsed = ConfigFactory.parseString(document, OPTIONS).resolve().root();

            if (destination instanceof ConcurrentCommentedConfig conf) {
                conf.bulkCommentedUpdate(view -> {
                    parsingMode.prepareParsing(view);
                    put(parsed, view, parsingMode);
                    parseHeaderComment(new StringReader(document), view, parsingMode);
                });
            } else if (destination instanceof CommentedConfig commentedConfig) {
                parsingMode.prepareParsing(destination);
                put(parsed, commentedConfig, parsingMode);
                parseHeaderComment(new StringReader(document), commentedConfig, parsingMode);
            } else {
                parsingMode.prepareParsing(destination);
                if (parsingMode == ParsingMode.REPLACE || destination.isEmpty()) {
                    put(parsed, destination, parsingMode);
                } else {
                    // the objects are merged key by key, like on the commented path
                    Config section = destination.createSubConfig();
                    put(parsed, section, parsingMode);
                    parsingMode.putParsed(destination, section);
                }
            }
        } catch (Exception e) {
            throw new ParsingException("HOCON parsing failed", e);
        }
    }

    private static void put(ConfigObject typesafeConfig, Config destination, ParsingMode parsingMode) {
        for (Map.Entry<String, ConfigValue> entry : typesafeConfig.entrySet()) {
            List<String> path = ConfigUtil.splitPath(entry.getKey());
            parsingMode.put(destination, path, unwrap(entry.getValue().unwrapped()));
        }
    }

    /**
     * Puts a parsed object into the destination. MERGE and ADD into a configuration that holds
     * values put it into a new section first, then put that section by the mode: the objects are
     * merged key by key.
     */
    private static void put(ConfigObject typesafeConfig, CommentedConfig destination, ParsingMode parsingMode) {
        if (parsingMode == ParsingMode.REPLACE || destination.isEmpty()) {
            putEntries(typesafeConfig, destination, parsingMode);
        } else {
            CommentedConfig section = destination.createSubConfig();
            putEntries(typesafeConfig, section, parsingMode);
            parsingMode.putParsed(destination, section);
        }
    }

    private static void putEntries(ConfigObject typesafeConfig, CommentedConfig destination, ParsingMode parsingMode) {
        for (Map.Entry<String, ConfigValue> entry : typesafeConfig.entrySet()) {
            List<String> path = Collections.singletonList(entry.getKey());
            ConfigValue value = entry.getValue();
            if (value instanceof ConfigObject) {
                CommentedConfig subConfig = destination.createSubConfig();
                putEntries((ConfigObject) value, subConfig, parsingMode);
                parsingMode.put(destination, path, subConfig);
            } else {
                parsingMode.put(destination, path, unwrap(value.unwrapped()));
            }
            List<String> comments = value.origin().comments();
            if (!comments.isEmpty()) {
                destination.setComment(path, comments.stream()
                        .map(String::stripLeading)
                        .collect(Collectors.joining("\n"))
                        .replace("\r", ""));
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static Object unwrap(Object o) {
        if (o instanceof Map) {
            Map<String, ?> map = (Map<String, ?>) o;
            Map<String, Object> unwrappedMap = new HashMap<>(map.size());
            for (Map.Entry<String, ?> entry : map.entrySet()) {
                unwrappedMap.put(entry.getKey(), unwrap(entry.getValue()));
            }
            return Config.wrap(unwrappedMap, HoconFormat.instance());
        } else if (o instanceof List<?> list) {
            if (!list.isEmpty() && list.getFirst() instanceof Map) {
                List<Config> configList = new ArrayList<>();
                for (Object element : list) {
                    configList.add((Config) unwrap(element));
                }
                return configList;
            }
        } else if (o == null) {
            return NULL_OBJECT;
        }
        return o;
    }
}
