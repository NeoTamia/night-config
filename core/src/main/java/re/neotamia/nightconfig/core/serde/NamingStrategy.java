package re.neotamia.nightconfig.core.serde;

import java.util.List;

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
     * Builds the key from the words of a
     * {@link re.neotamia.nightconfig.core.serde.annotations.SerdeWords} annotation.
     * <p>
     * The words are already split, so this method must not split them again: it joins them in the
     * convention of the strategy. The default implementation joins them in camelCase (the first word
     * lowercased, each later word with its first code point uppercased and the rest lowercased, with
     * {@link java.util.Locale#ROOT}) and passes the result to {@link #transformName(String)}, so that
     * a custom strategy written as a lambda still applies. The built-in strategies override it to
     * join the words exactly.
     *
     * @param words the words of the key, in order; must not be null and must not contain null
     * @return the key to use
     */
    default String transformWords(List<String> words) {
        return transformName(Util.joinCamelCase(words));
    }

    /**
     * Identity strategy that returns the field name unchanged.
     * This is the default behavior.
     * <p>
     * For {@link re.neotamia.nightconfig.core.serde.annotations.SerdeWords}, it uses the default
     * {@link #transformWords(List)} and therefore the camelCase join: {@code {"max", "hp", "value"}}
     * gives {@code maxHpValue}.
     */
    NamingStrategy IDENTITY = fieldName -> fieldName;

    /**
     * Converts field names to snake_case.
     * Example: "userName" -> "user_name", "maxHPValue" -> "max_hp_value"
     */
    NamingStrategy SNAKE_CASE = new SnakeCaseStrategy();

    /**
     * Converts field names to kebab-case.
     * Example: "userName" -> "user-name", "maxHPValue" -> "max-hp-value"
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
        public String transformWords(List<String> words) {
            return Util.joinWords(words, "_");
        }

        @Override
        public String transformName(String fieldName) {
            if (fieldName == null || fieldName.isEmpty()) return fieldName;

            return toDelimitedCase(fieldName, '_');
        }
    }

    /**
     * Kebab case implementation
     */
    final class KebabCaseStrategy implements NamingStrategy {
        @Override
        public String transformWords(List<String> words) {
            return Util.joinWords(words, "-");
        }

        @Override
        public String transformName(String fieldName) {
            if (fieldName == null || fieldName.isEmpty()) return fieldName;

            return toDelimitedCase(fieldName, '-');
        }
    }

    /**
     * Splits a name into words and joins them with {@code separator}, in lower case.
     * <p>
     * An uppercase letter starts a new word when the previous character is a lowercase letter or a
     * digit ({@code userName} -> {@code user_name}, {@code level2Boss} -> {@code level2_boss}), or
     * when it ends an acronym, that is when it follows an uppercase letter and is followed by a
     * lowercase letter ({@code HTTPServer} -> {@code http_server}, {@code maxHPValue} ->
     * {@code max_hp_value}, {@code HTTPStatus} -> {@code http_status}). The exception is a lone
     * plural {@code s}: an uppercase letter followed by nothing but an {@code s} stays in the
     * acronym, so {@code userIDs} -> {@code user_ids} and {@code URLs} -> {@code urls}. A digit
     * stays in the previous word ({@code level2} -> {@code level2}).
     * <p>
     * Any other character is a word separator: a run of separators between two words is written as
     * one {@code separator} ({@code user_Name} -> {@code user_name}, {@code user-_Name} ->
     * {@code user_name}), while the leading and trailing runs are kept verbatim, so {@code _value}
     * and {@code value} stay distinct and a name made only of separators is returned unchanged. The
     * name is read by code point, so letters outside the basic multilingual plane are kept too.
     *
     * @param fieldName the name to convert, not {@code null} and not empty
     * @param separator the character to join the words with
     * @return the words of {@code fieldName} in lower case, joined by {@code separator}
     */
    private static String toDelimitedCase(String fieldName, char separator) {
        int length = fieldName.length();

        int first = 0;
        while (first < length && !Character.isLetterOrDigit(fieldName.codePointAt(first))) {
            first += Character.charCount(fieldName.codePointAt(first));
        }
        if (first == length) {
            // Only separators: there is no word to join, keep the name as it is
            return fieldName;
        }

        // `first` holds a letter or a digit, so this stops before reaching it
        int end = length;
        while (!Character.isLetterOrDigit(fieldName.codePointBefore(end))) {
            end -= Character.charCount(fieldName.codePointBefore(end));
        }

        StringBuilder result = new StringBuilder(length);
        // The leading separators are not a word boundary: they are kept as they are
        result.append(fieldName, 0, first);

        boolean firstWord = true;
        boolean separatorPending = false;
        for (int i = first; i < end; i += Character.charCount(fieldName.codePointAt(i))) {
            int c = fieldName.codePointAt(i);

            if (!Character.isLetterOrDigit(c)) {
                // A separator between two words: written at most once
                separatorPending = true;
                continue;
            }

            if (separatorPending) {
                result.appendCodePoint(separator);
                separatorPending = false;
            } else if (Character.isUpperCase(c) && startsNewWord(fieldName, i) && !firstWord) {
                result.appendCodePoint(separator);
            }

            result.appendCodePoint(Character.toLowerCase(c));
            firstWord = false;
        }

        // So are the trailing ones
        result.append(fieldName, end, length);
        return result.toString();
    }

    /**
     * Tells whether the uppercase character at {@code index} starts a word of the name it belongs
     * to: it does when it follows a lowercase letter or a digit, or when it follows an uppercase
     * letter and is followed by a lowercase letter, which makes it the last letter of an acronym.
     * A lone plural {@code s} does not count as a word of its own, so the acronym keeps it.
     *
     * @param fieldName the name being split
     * @param index     the index of the character to test
     * @return {@code true} if a word starts at {@code index}
     */
    private static boolean startsNewWord(String fieldName, int index) {
        if (index == 0) {
            return true;
        }

        int previous = fieldName.codePointBefore(index);
        if (Character.isLowerCase(previous) || Character.isDigit(previous)) {
            return true;
        }
        if (!Character.isUpperCase(previous)) {
            return false;
        }

        int next = index + Character.charCount(fieldName.codePointAt(index));
        if (next == fieldName.length() || !Character.isLowerCase(fieldName.codePointAt(next))) {
            return false;
        }

        // The lowercase run after this capital is a word unless it is a lone plural s:
        // userIDs -> user_ids, URLs -> urls, but HTTPStatus -> http_status
        if (fieldName.codePointAt(next) != 's') {
            return true;
        }
        int afterS = next + 1;
        return afterS < fieldName.length() && Character.isLowerCase(fieldName.codePointAt(afterS));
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
        public String transformWords(List<String> words) {
            return Util.joinCamelCase(words);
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
        public String transformWords(List<String> words) {
            return Util.joinPascalCase(words);
        }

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
