package re.neotamia.nightconfig.yaml;

/**
 * A class that a YAML parser must never load nor instantiate from a tag.
 * <p>
 * The tests refer to it only by its name inside the YAML document, never by a Java reference, so
 * that {@link SafetyCounters} staying at zero proves that nothing was built.
 */
public class SafetySentinel {
    static {
        SafetyCounters.LOADS.incrementAndGet();
    }

    public SafetySentinel() {
        SafetyCounters.INSTANCES.incrementAndGet();
    }

    public SafetySentinel(String value) {
        SafetyCounters.INSTANCES.incrementAndGet();
    }
}
