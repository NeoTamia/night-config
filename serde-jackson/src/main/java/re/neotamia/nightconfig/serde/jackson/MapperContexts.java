package re.neotamia.nightconfig.serde.jackson;

import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.SerializationContext;

/**
 * The contexts of a mapper, which the key access needs to ask Jackson which serializer it chooses
 * and which properties it sees. Jackson 3 gives them by
 * {@code ObjectMapper._serializationContext()} and {@code ObjectMapper._deserializationContext()}:
 * public methods, but named as internals, so
 * the engine reaches them here only, where a change of Jackson would be adapted once.
 */
final class MapperContexts {

    private MapperContexts() {
    }

    /**
     * @param mapper the derived mapper
     * @return a context of serialization with the configuration of the mapper
     */
    static @NotNull SerializationContext serialization(@NotNull ObjectMapper mapper) {
        return mapper._serializationContext();
    }

    /**
     * @param mapper the derived mapper
     * @return a context of deserialization with the configuration of the mapper
     */
    static @NotNull DeserializationContext deserialization(@NotNull ObjectMapper mapper) {
        return mapper._deserializationContext();
    }
}
