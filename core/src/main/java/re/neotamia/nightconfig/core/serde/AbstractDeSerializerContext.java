package re.neotamia.nightconfig.core.serde;

import re.neotamia.nightconfig.core.serde.annotations.SerdeConfig;
import re.neotamia.nightconfig.core.serde.annotations.SerdeKey;

import java.lang.reflect.Field;

public abstract class AbstractDeSerializerContext {
    /**
     * Gets the naming strategy to use for field name transformation.
     * This method should be implemented by subclasses to provide access to their naming strategy.
     */
    protected abstract NamingStrategy getNamingStrategy();

    /**
     * Resolves the config key of a field: the non-blank {@code key} of {@link SerdeConfig} first, then
     * {@link SerdeKey}, then the naming strategy applied to the field name.
     *
     * @param field the field
     * @return the key of the field in the config
     */
    protected String configKey(Field field) {
        // Check for a non-blank SerdeConfig key first
        SerdeConfig configAnnot = field.getAnnotation(SerdeConfig.class);
        if (configAnnot != null) {
            String configKey = AnnotationProcessor.resolveSerdeConfigKey(configAnnot);
            if (configKey != null) return configKey;
        }

        // Check for standalone SerdeKey
        SerdeKey keyAnnot = field.getAnnotation(SerdeKey.class);
        if (keyAnnot != null) return keyAnnot.value();

        // No explicit key annotation found, apply naming strategy to the field name
        return getNamingStrategy().transformName(field.getName());
    }
}
