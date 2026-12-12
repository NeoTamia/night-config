package re.neotamia.nightconfig.yaml;

import org.snakeyaml.engine.v2.api.LoadSettings;
import org.snakeyaml.engine.v2.nodes.Tag;

import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Counters of {@link SafetySentinel}: how many times the class was loaded and instantiated.
 * <p>
 * The YAML safety tests never reference {@link SafetySentinel} directly in their inputs, only by
 * name inside the YAML documents, so that a load or an instantiation is proof that the parser built
 * a class from a tag.
 */
public final class SafetyCounters {
    /** Number of times {@link SafetySentinel} was loaded (its static initializer ran). */
    public static final AtomicInteger LOADS = new AtomicInteger();

    /** Number of times {@link SafetySentinel} was instantiated (one of its constructors ran). */
    public static final AtomicInteger INSTANCES = new AtomicInteger();

    private SafetyCounters() {
    }

    /**
     * The settings of {@link YamlFormat#LOAD_SETTINGS}, plus a tag constructor for the sentinel
     * tag registered by the caller.
     * <p>
     * A parser that trusts SnakeYAML Engine's own constructor lookup would call it; it must not,
     * because a tag constructor registered for an unknown tag is not a standard tag.
     *
     * @return settings that would build a {@link SafetySentinel} from its tag
     */
    public static LoadSettings settingsWithSentinelConstructor() {
        return LoadSettings.builder()
                .setAllowDuplicateKeys(false)
                .setMaxAliasesForCollections(50)
                .setAllowRecursiveKeys(false)
                .setParseComments(true)
                .setTagConstructors(Map.of(new Tag(SafetySentinel.class), node -> {
                    INSTANCES.incrementAndGet();
                    return new SafetySentinel(node == null ? "" : node.getTag().getValue());
                }))
                .build();
    }
}
