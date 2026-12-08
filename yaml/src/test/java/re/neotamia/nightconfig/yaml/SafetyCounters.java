package re.neotamia.nightconfig.yaml;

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
}
