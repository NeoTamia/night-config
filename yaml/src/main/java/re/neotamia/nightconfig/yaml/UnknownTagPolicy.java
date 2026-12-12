package re.neotamia.nightconfig.yaml;

/**
 * What the YAML parser does with a tag that is not a standard YAML tag.
 * <p>
 * A standard tag is one of the tags of the YAML 1.2 core schema that SnakeYAML Engine knows
 * ({@code !!str}, {@code !!int}, {@code !!float}, {@code !!bool}, {@code !!null}, {@code !!seq},
 * {@code !!map}), plus the implicit tags (no tag written at all). Every other tag is unknown, for
 * example {@code !foo}, {@code !!java.io.File} or {@code !<tag:example.com,2026:x>}.
 * <p>
 * The policy is carried by {@link YamlFormat} and applied the same way on both reading paths: the
 * one that preserves comments, and the one that does not.
 *
 * @see YamlFormat#configuredInstance(org.snakeyaml.engine.v2.api.LoadSettings,
 *      org.snakeyaml.engine.v2.api.DumpSettings, UnknownTagPolicy)
 */
public enum UnknownTagPolicy {
    /**
     * Fail with a {@link re.neotamia.nightconfig.core.io.ParsingException} that names the tag and its
     * position. This is the default.
     */
    REJECT,

    /**
     * Ignore the tag and keep the data as a plain value: a {@link String} for a scalar, a
     * {@link java.util.List} for a sequence, a {@link re.neotamia.nightconfig.core.Config} for a
     * mapping.
     */
    KEEP_RAW
}
