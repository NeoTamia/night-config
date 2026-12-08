package re.neotamia.nightconfig.yaml;

import org.snakeyaml.engine.v2.api.ConstructNode;
import org.snakeyaml.engine.v2.api.LoadSettings;
import org.snakeyaml.engine.v2.constructor.StandardConstructor;
import org.snakeyaml.engine.v2.nodes.Node;
import org.snakeyaml.engine.v2.nodes.Tag;

import java.util.Optional;

/**
 * A constructor that keeps the data of a node whose tag is unknown, in
 * {@link UnknownTagPolicy#KEEP_RAW} mode.
 * <p>
 * The standard constructor refuses such a node. This one reads it as a plain value instead: a
 * string for a scalar, a list for a sequence, a map for a mapping. No class is ever built from a
 * tag.
 */
final class KeepRawTagConstructor extends StandardConstructor {

    KeepRawTagConstructor(LoadSettings settings) {
        super(settings);
    }

    @Override
    protected Optional<ConstructNode> findConstructorFor(Node node) {
        Optional<ConstructNode> constructor = super.findConstructorFor(node);
        if (constructor.isPresent()) {
            return constructor;
        }
        Tag rawTag = switch (node.getNodeType()) {
            case SEQUENCE -> Tag.SEQ;
            case MAPPING -> Tag.MAP;
            default -> Tag.STR;
        };
        return Optional.ofNullable(tagConstructors.get(rawTag));
    }
}
