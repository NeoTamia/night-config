package re.neotamia.nightconfig.core;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.serde.SerdeContext;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Live read-only view with a named runtime class for serializers. */
class UnmodifiableConfigView<C extends Config> implements UnmodifiableConfig {

    final C config;

    UnmodifiableConfigView(C config) {
        this.config = config;
    }

    @Override
    public <T> T getRaw(@NotNull List<String> path) {
        return config.getRaw(path);
    }

    @Override
    public boolean contains(@NotNull List<String> path) {
        return config.contains(path);
    }

    @Override
    public int size() {
        return config.size();
    }

    @Override
    public Map<String, Object> valueMap() {
        return Collections.unmodifiableMap(config.valueMap());
    }

    @Override
    public Set<? extends UnmodifiableConfig.Entry> entrySet() {
        return config.entrySet();
    }

    @Override
    public ConfigFormat<?> configFormat() {
        return config.configFormat();
    }

    @Override
    public @Nullable SerdeContext getSerdeContext() {
        return config.getSerdeContext();
    }
}
