package re.neotamia.nightconfig.core.serde;

/**
 * Strategy for transforming field names during serialization and deserialization.
 * <p>
 * This interface defines how Java field names are converted to configuration keys.
 * For example, a field named "userName" might be converted to "user_name" (snake_case)
 * or "user-name" (kebab-case) depending on the strategy used.
 */
@FunctionalInterface
public interface NamingStrategy {

    /**
     * Transforms a field name according to this naming strategy.
     *
     * @param fieldName the original field name from the Java class
     * @return the transformed name to use as a configuration key
     */
    String transformName(String fieldName);

    /**
     * Identity strategy that returns the field name unchanged.
     * This is the default behavior.
     */
    NamingStrategy IDENTITY = fieldName -> fieldName;

    /**
     * Converts field names to snake_case.
     * Example: "userName" -> "user_name"
     */
    NamingStrategy SNAKE_CASE = new SnakeCaseStrategy();

    /**
     * Converts field names to kebab-case.
     * Example: "userName" -> "user-name"
     */
    NamingStrategy KEBAB_CASE = new KebabCaseStrategy();

    /**
     * Converts field names to camelCase, keeping a name that is already camelCase unchanged.
     * Example: "UserName" -> "userName", "max_players" -> "maxPlayers", "serverURL" -> "serverURL"
     */
    NamingStrategy CAMEL_CASE = new CamelCaseStrategy();

    /**
     * Converts field names to PascalCase.
     * Example: "userName" -> "UserName"
     */
    NamingStrategy PASCAL_CASE = new PascalCaseStrategy();

    /**
     * Snake case implementation
     */
    final class SnakeCaseStrategy implements NamingStrategy {
        @Override
        public String transformName(String fieldName) {
            if (fieldName == null || fieldName.isEmpty()) return fieldName;

            StringBuilder result = new StringBuilder();
            boolean lastWasUpper = false;

            for (int i = 0; i < fieldName.length(); i++) {
                char c = fieldName.charAt(i);

                if (Character.isUpperCase(c)) {
                    // Add underscore before uppercase letter if it's not the first character
                    // and the previous character wasn't uppercase
                    if (i > 0 && !lastWasUpper) {
                        result.append('_');
                    }
                    result.append(Character.toLowerCase(c));
                    lastWasUpper = true;
                } else {
                    result.append(c);
                    lastWasUpper = false;
                }
            }

            return result.toString();
        }
    }

    /**
     * Kebab case implementation
     */
    final class KebabCaseStrategy implements NamingStrategy {
        @Override
        public String transformName(String fieldName) {
            if (fieldName == null || fieldName.isEmpty()) return fieldName;

            StringBuilder result = new StringBuilder();
            boolean lastWasUpper = false;

            for (int i = 0; i < fieldName.length(); i++) {
                char c = fieldName.charAt(i);

                if (Character.isUpperCase(c)) {
                    // Add hyphen before uppercase letter if it's not the first character
                    // and the previous character wasn't uppercase
                    if (i > 0 && !lastWasUpper) {
                        result.append('-');
                    }
                    result.append(Character.toLowerCase(c));
                    lastWasUpper = true;
                } else {
                    result.append(c);
                    lastWasUpper = false;
                }
            }

            return result.toString();
        }
    }

    /**
     * Camel case implementation.
     * <p>
     * A name that is already camelCase, as a Java field name is, is kept as it is: {@code posX},
     * {@code serverURL} and {@code maxHPValue} are unchanged. Otherwise:
     * <ul>
     *     <li>words separated by any character that is neither a letter nor a digit are joined,
     *     and each word after the first starts with an uppercase letter:
     *     {@code max_players}, {@code max-players} and {@code Max Players} become
     *     {@code maxPlayers}; the case inside a word is kept, {@code user_URL} becomes
     *     {@code userURL};</li>
     *     <li>a leading capital is lowercased, {@code ServerName} becomes {@code serverName}; a
     *     leading acronym is lowercased as a whole, {@code URLPath} becomes {@code urlPath} and
     *     {@code URL} becomes {@code url}; an acronym followed by a lowercase suffix is a known
     *     limit, its last capital is taken as the start of the next word, so {@code URLs} becomes
     *     {@code urLs};</li>
     *     <li>a name without any lowercase letter is a constant whose words are lowercased,
     *     {@code MAX_PLAYERS} becomes {@code maxPlayers}.</li>
     * </ul>
     */
    final class CamelCaseStrategy implements NamingStrategy {
        /**
         * Converts a name to camelCase, as described by {@link CamelCaseStrategy}.
         *
         * @param input the name to convert, may be {@code null}
         * @return the name in camelCase, or {@code input} if it is {@code null} or empty
         */
        public static String toCamelCase(String input) {
            if (input == null || input.isEmpty()) {
                return input;
            }

            final boolean constant = input.chars().noneMatch(Character::isLowerCase);
            final StringBuilder out = new StringBuilder(input.length());
            final int length = input.length();
            int i = 0;
            while (i < length) {
                while (i < length && !Character.isLetterOrDigit(input.charAt(i))) {
                    i++;
                }
                final int start = i;
                while (i < length && Character.isLetterOrDigit(input.charAt(i))) {
                    i++;
                }
                if (start == i) {
                    break;
                }

                final String word = constant ? lowercase(input, start, i) : input.substring(start, i);
                if (out.isEmpty()) {
                    out.append(lowercaseLeadingCapitals(word));
                } else {
                    out.append(Character.toUpperCase(word.charAt(0))).append(word, 1, word.length());
                }
            }

            return out.toString();
        }

        /**
         * Lowercases the leading capitals of a word: all of them, except the last one when it starts
         * the next word ({@code URLPath} becomes {@code urlPath}).
         */
        private static String lowercaseLeadingCapitals(final String word) {
            int capitals = 0;
            while (capitals < word.length() && Character.isUpperCase(word.charAt(capitals))) {
                capitals++;
            }
            if (capitals == 0) {
                return word;
            }

            final boolean nextWordStarts = capitals > 1
                    && capitals < word.length()
                    && Character.isLowerCase(word.charAt(capitals));
            final int lowered = nextWordStarts ? capitals - 1 : capitals;
            return lowercase(word, 0, lowered) + word.substring(lowered);
        }

        /**
         * Lowercases {@code text} from {@code start} to {@code end} char by char, so the length is
         * kept ({@link String#toLowerCase} turns {@code İ} into two chars).
         */
        private static String lowercase(final String text, final int start, final int end) {
            final StringBuilder out = new StringBuilder(end - start);
            for (int i = start; i < end; i++) {
                out.append(Character.toLowerCase(text.charAt(i)));
            }
            return out.toString();
        }

        @Override
        public String transformName(String fieldName) {
            return toCamelCase(fieldName);
        }
    }

    /**
     * Pascal case implementation
     */
    final class PascalCaseStrategy implements NamingStrategy {
        @Override
        public String transformName(String fieldName) {
            if (fieldName == null || fieldName.isEmpty()) return fieldName;

            // Convert first character to uppercase
            char firstChar = fieldName.charAt(0);
            if (Character.isLowerCase(firstChar)) {
                return Character.toUpperCase(firstChar) + fieldName.substring(1);
            }

            return fieldName;
        }
    }
}
