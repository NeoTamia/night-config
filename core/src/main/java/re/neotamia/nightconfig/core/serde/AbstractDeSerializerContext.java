package re.neotamia.nightconfig.core.serde;

import re.neotamia.nightconfig.core.serde.annotations.SerdeConfig;
import re.neotamia.nightconfig.core.serde.annotations.SerdeKey;
import re.neotamia.nightconfig.core.serde.annotations.SerdeWords;

import java.lang.reflect.Field;
import java.util.List;

public abstract class AbstractDeSerializerContext {
    /**
     * Gets the naming strategy to use for field name transformation.
     * This method should be implemented by subclasses to provide access to their naming strategy.
     */
    protected abstract NamingStrategy getNamingStrategy();

    /**
     * Resolves the config key of a field: the non-blank {@code key} of {@link SerdeConfig} first, then
     * {@link SerdeKey}, then the words of {@link SerdeWords} built by the naming strategy, then the
     * naming strategy applied to the field name.
     *
     * @param field the field
     * @return the key of the field in the config
     * @throws SerdeException if {@link SerdeWords} has no word, or a word that is empty or not made of
     *                        letters and digits only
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

        // Then the words of the key, joined by the naming strategy of this context
        SerdeWords wordsAnnot = field.getAnnotation(SerdeWords.class);
        if (wordsAnnot != null) return getNamingStrategy().transformWords(resolveWords(wordsAnnot, field));

        // No explicit key annotation found, apply naming strategy to the field name
        return getNamingStrategy().transformName(field.getName());
    }

    /**
     * Reads and validates the words of a {@link SerdeWords} annotation.
     *
     * @param annotation the annotation of the field
     * @param field      the annotated field, for the error message
     * @return the words of the key, in order
     * @throws SerdeException if there is no word, or if a word is empty or not made of letters and
     *                        digits only
     */
    private static List<String> resolveWords(SerdeWords annotation, Field field) {
        String[] words = annotation.value();
        if (words.length == 0) {
            throw new SerdeException("@SerdeWords on " + field.getDeclaringClass().getName() + "."
                    + field.getName() + " must have at least one word");
        }
        for (String word : words) {
            if (!isLetterOrDigit(word)) {
                throw new SerdeException("@SerdeWords on " + field.getDeclaringClass().getName() + "."
                        + field.getName() + " has the invalid word \"" + word
                        + "\": a word must be non-empty and contain only letters or digits");
            }
        }
        return List.of(words);
    }

    /**
     * Checks that a word is made of letters and digits only.
     *
     * @param word the word to check
     * @return true if the word is not empty and every code point is a letter or a digit
     */
    private static boolean isLetterOrDigit(String word) {
        if (word.isEmpty()) return false;
        for (int i = 0; i < word.length(); ) {
            int codePoint = word.codePointAt(i);
            if (!Character.isLetterOrDigit(codePoint)) return false;
            i += Character.charCount(codePoint);
        }
        return true;
    }
}
