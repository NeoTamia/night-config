package re.neotamia.nightconfig.serde.jackson;

import org.jetbrains.annotations.NotNull;
import re.neotamia.nightconfig.core.serde.NamingStrategy;
import tools.jackson.databind.PropertyNamingStrategy;
import tools.jackson.databind.cfg.MapperConfig;
import tools.jackson.databind.introspect.AnnotatedField;
import tools.jackson.databind.introspect.AnnotatedMethod;
import tools.jackson.databind.introspect.AnnotatedParameter;

import java.io.IOException;
import java.io.NotSerializableException;
import java.io.ObjectOutputStream;
import java.util.Objects;

/**
 * Bridges a {@link NamingStrategy} of the fork to Jackson (FR-042, contract engine-modules J6).
 * <p>
 * The bridge gives every property the name the strategy makes of its implicit name (the name of
 * the field, of the accessor without its prefix, or of the parameter of the creator), a field that
 * carries {@code @SerdeConfig} included, like the default engine. A {@code @JsonProperty} with a
 * name wins over the bridge, which is the rule of Jackson: a strategy only renames implicit names.
 * <p>
 * The engine applies the bridge with
 * {@link JacksonSerdeEngine.Builder#namingStrategy(NamingStrategy)}; an integrator who builds their
 * own mapper sets it on their builder, with the same result:
 *
 * <pre>{@code
 * ObjectMapper mapper = JsonMapper.builder()
 *         .propertyNamingStrategy(JacksonNamingBridge.of(NamingStrategy.KEBAB_CASE))
 *         .build();
 * }</pre>
 */
public final class JacksonNamingBridge {

    private JacksonNamingBridge() {
    }

    /**
     * Creates a naming strategy of Jackson that applies a naming strategy of the fork.
     *
     * @param strategy the naming strategy of the fork
     * @return a naming strategy of Jackson 3, to set on a mapper builder
     * @throws NullPointerException if {@code strategy} is null
     */
    public static @NotNull PropertyNamingStrategy of(@NotNull NamingStrategy strategy) {
        return new Bridge(Objects.requireNonNull(strategy, "strategy"));
    }

    /** The bridge itself: the name the strategy makes of the implicit name of the property. */
    private static final class Bridge extends PropertyNamingStrategy {

        private static final long serialVersionUID = 1L;

        private final transient NamingStrategy strategy;

        private Bridge(NamingStrategy strategy) {
            this.strategy = strategy;
        }

        @Override
        public String nameForField(MapperConfig<?> config, AnnotatedField field,
                                   String defaultName) {
            return strategy.transformName(defaultName);
        }

        @Override
        public String nameForGetterMethod(MapperConfig<?> config, AnnotatedMethod method,
                                          String defaultName) {
            return strategy.transformName(defaultName);
        }

        @Override
        public String nameForSetterMethod(MapperConfig<?> config, AnnotatedMethod method,
                                          String defaultName) {
            return strategy.transformName(defaultName);
        }

        @Override
        public String nameForConstructorParameter(MapperConfig<?> config,
                                                  AnnotatedParameter parameter,
                                                  String defaultName) {
            return strategy.transformName(defaultName);
        }

        @Override
        public String toString() {
            return "JacksonNamingBridge[" + strategy + "]";
        }

        /**
         * A naming strategy of the fork is not serializable, so neither is the bridge: a mapper
         * that holds it is not either, which Java serialization reports instead of restoring a
         * bridge without strategy.
         */
        private void writeObject(ObjectOutputStream out) throws IOException {
            throw new NotSerializableException(JacksonNamingBridge.class.getName()
                    + ": a naming strategy of the fork is not serializable");
        }
    }
}
