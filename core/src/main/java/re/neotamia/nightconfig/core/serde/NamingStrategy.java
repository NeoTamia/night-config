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
     * Example: "userName" -> "user_name", "maxHPValue" -> "max_hp_value"
     */
    NamingStrategy SNAKE_CASE = new SnakeCaseStrategy();

    /**
     * Converts field names to kebab-case.
     * Example: "userName" -> "user-name", "maxHPValue" -> "max-hp-value"
     */
    NamingStrategy KEBAB_CASE = new KebabCaseStrategy();

    /**
     * Converts field names to camelCase.
     * Example: "UserName" -> "userName"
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

            return toDelimitedCase(fieldName, '_');
        }
    }

    /**
     * Kebab case implementation
     */
    final class KebabCaseStrategy implements NamingStrategy {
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
     * Camel case implementation
     */
    final class CamelCaseStrategy implements NamingStrategy {
        public static String toCamelCase(String input) {
            if (input == null || input.isEmpty()) {
                return input;
            }

            StringBuilder out = new StringBuilder(input.length());
            boolean firstWord = true;
            boolean upperNext = false;

            for (int i = 0; i < input.length(); i++) {
                char c = input.charAt(i);

                if (!Character.isLetterOrDigit(c)) {
                    upperNext = true;
                    continue;
                }

                if (firstWord) {
                    out.append(Character.toLowerCase(c));
                    firstWord = false;
                } else if (upperNext) {
                    out.append(Character.toUpperCase(c));
                    upperNext = false;
                } else {
                    if (Character.isUpperCase(c)) {
                        boolean nextIsLower = (i + 1 < input.length()) && Character.isLowerCase(input.charAt(i + 1));
                        if (nextIsLower)
                            out.append(Character.toUpperCase(c));
                        else
                            out.append(Character.toLowerCase(c));
                    } else
                        out.append(c);
                }
            }

            return out.toString();
        }

        @Override
        public String transformName(String fieldName) {
            if (fieldName == null || fieldName.isEmpty()) return fieldName;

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
