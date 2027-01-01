package re.neotamia.nightconfig.serde.gson;

import com.google.gson.FieldNamingStrategy;
import org.jetbrains.annotations.NotNull;
import re.neotamia.nightconfig.core.serde.NamingStrategy;

import java.lang.reflect.Field;
import java.util.Objects;

/**
 * Bridges a {@link NamingStrategy} of the fork to Gson (FR-042, contract engine-modules G9).
 * <p>
 * The bridge gives every field the name the strategy makes of its Java name, a field that carries
 * {@code @SerdeConfig} included, like the default engine does. A {@code @SerializedName} wins over
 * the bridge, which is the rule of Gson: it never asks the naming strategy for such a field.
 * <p>
 * The engine applies the bridge with
 * {@link GsonSerdeEngine.Builder#namingStrategy(NamingStrategy)}; an integrator who builds their
 * own instance sets it on their builder, with the same result:
 *
 * <pre>{@code
 * Gson gson = new GsonBuilder()
 *         .setFieldNamingStrategy(GsonNamingBridge.of(NamingStrategy.KEBAB_CASE))
 *         .create();
 * }</pre>
 * <p>
 * The strategies of the fork and the policies of Gson differ: {@code NamingStrategy.KEBAB_CASE}
 * names {@code maxHP} {@code max-hp}, {@code FieldNamingPolicy.LOWER_CASE_WITH_DASHES} names it
 * {@code max-h-p}.
 */
public final class GsonNamingBridge {

    private GsonNamingBridge() {
    }

    /**
     * Creates a naming strategy of Gson that applies a naming strategy of the fork.
     *
     * @param strategy the naming strategy of the fork
     * @return a naming strategy of Gson, to set on a {@code GsonBuilder}
     * @throws NullPointerException if {@code strategy} is null
     */
    public static @NotNull FieldNamingStrategy of(@NotNull NamingStrategy strategy) {
        return new Bridge(Objects.requireNonNull(strategy, "strategy"));
    }

    /** The bridge itself: the name the strategy makes of the Java name of the field. */
    private static final class Bridge implements FieldNamingStrategy {

        private final NamingStrategy strategy;

        private Bridge(NamingStrategy strategy) {
            this.strategy = strategy;
        }

        @Override
        public String translateName(Field field) {
            return strategy.transformName(field.getName());
        }

        @Override
        public String toString() {
            return "GsonNamingBridge[" + strategy + "]";
        }
    }
}
