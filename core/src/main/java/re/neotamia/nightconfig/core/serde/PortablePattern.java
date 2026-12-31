package re.neotamia.nightconfig.core.serde;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A pattern of the portable subset of ECMA-262 (contract pattern-subset), checked with the
 * ECMA-262 meaning.
 * <p>
 * {@link #compile(String)} parses the pattern by recursive descent, refuses any construct outside
 * the subset with its name and its position, and translates the accepted pattern into a
 * {@link Pattern} that has the meaning of {@code new RegExp(pattern, 'u')}: the dot, the dollar,
 * the white space classes, the vertical tab and the word boundaries are rewritten (§ 2), the rest
 * is copied. {@link #find(CharSequence)} searches the pattern anywhere in the text, like
 * {@code RegExp.prototype.test}. Instances are immutable and safe to share between threads.
 */
final class PortablePattern {

    /** The white spaces and line terminators of ECMA-262, as members of a Java class. */
    private static final String WHITE_SPACE = "\\t\\n\\x0B\\f\\r \\u00A0\\u1680\\u2000-\\u200A"
        + "\\u2028\\u2029\\u202F\\u205F\\u3000\\uFEFF";
    private static final String WORD = "[A-Za-z0-9_]";
    private static final String DOT = "[^\\n\\r\\u2028\\u2029]";
    private static final String END = "\\z";
    private static final String BOUNDARY =
        "(?:(?<=" + WORD + ")(?!" + WORD + ")|(?<!" + WORD + ")(?=" + WORD + "))";
    private static final String NOT_BOUNDARY =
        "(?:(?<=" + WORD + ")(?=" + WORD + ")|(?<!" + WORD + ")(?!" + WORD + "))";
    private static final String SYNTAX_CHARACTERS = "^$\\.*+?()[]{}|";

    private final String source;
    private final String javaPattern;
    private final Pattern pattern;

    private PortablePattern(String source, String javaPattern) {
        this.source = source;
        this.javaPattern = javaPattern;
        this.pattern = Pattern.compile(javaPattern);
    }

    /**
     * Parses a pattern of the portable subset.
     *
     * @param source the pattern, as written in {@code @SerdePattern}
     * @return the compiled pattern
     * @throws RefusedException if the pattern uses a construct outside the subset or is invalid
     */
    static @NotNull PortablePattern compile(@NotNull String source) {
        Objects.requireNonNull(source, "source");
        try {
            return new PortablePattern(source, new Parser(source).parse());
        } catch (StackOverflowError e) {
            throw new RefusedException(RefusedException.INVALID, 0, "too deeply nested");
        }
    }

    /**
     * Searches the pattern anywhere in a text ({@code Matcher.find()}).
     *
     * @param text the text
     * @return true if the pattern is found in the text
     * @throws SerdeException if the match exhausts the stack of the thread (contract pattern-subset
     *                        § 4)
     */
    boolean find(@NotNull CharSequence text) {
        try {
            Matcher matcher = pattern.matcher(text);
            int from = 0;
            while (from <= text.length() && matcher.find(from)) {
                int start = matcher.start();
                if (!insidePair(text, start)) {
                    return true;
                }
                // ECMA-262 (u) has no position between the two halves of a supplementary
                // character: such a match does not exist
                from = start + 1;
            }
            return false;
        } catch (StackOverflowError e) {
            int length = Character.codePointCount(text, 0, text.length());
            throw new SerdeException("the pattern \"" + source
                + "\" exhausted the stack on a text of " + length + " characters");
        }
    }

    private static boolean insidePair(CharSequence text, int index) {
        return index > 0 && index < text.length() && Character.isLowSurrogate(text.charAt(index))
            && Character.isHighSurrogate(text.charAt(index - 1));
    }

    /** @return the pattern as written */
    @NotNull String source() {
        return source;
    }

    /** @return the translated {@link Pattern} source, compiled without flag */
    @NotNull String javaPattern() {
        return javaPattern;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof PortablePattern other && source.equals(other.source);
    }

    @Override
    public int hashCode() {
        return source.hashCode();
    }

    @Override
    public String toString() {
        return source;
    }

    /**
     * A construct outside the portable subset, or an invalid pattern.
     * <p>
     * {@link #construct()} is the name of the construct (contract pattern-subset § 3), or
     * {@code "invalid pattern"}; {@link #position()} is its 0-based index in UTF-16 units of the
     * pattern.
     */
    static final class RefusedException extends IllegalArgumentException {

        private static final long serialVersionUID = 1L;
        static final String INVALID = "invalid pattern";

        private final String construct;
        private final int position;
        private final @Nullable String detail;

        private RefusedException(String construct, int position, @Nullable String detail) {
            super(detail == null
                ? construct + " at position " + position + " is not in the portable subset"
                : INVALID + " at position " + position + ": " + detail);
            this.construct = construct;
            this.position = position;
            this.detail = detail;
        }

        /** @return the name of the refused construct, or {@code "invalid pattern"} */
        @NotNull String construct() {
            return construct;
        }

        /** @return the 0-based position of the construct, in UTF-16 units of the pattern */
        int position() {
            return position;
        }

        /** @return the detail of an invalid pattern, null for a construct outside the subset */
        @Nullable String detail() {
            return detail;
        }
    }

    /** Kind of a term, which decides whether it can be quantified. */
    private enum Kind { ATOM, ASSERTION, LOOKAHEAD }

    /** A member of a class: a single code point, or a class escape (a set). */
    private record ClassAtom(int codePoint, String java, int position) {
        boolean isSet() {
            return codePoint < 0;
        }
    }

    private static final class Parser {

        private final String s;
        private final StringBuilder out = new StringBuilder();
        private int pos;
        /** Whether the group parsed last may match the empty text. */
        private boolean groupMayMatchEmpty;

        Parser(String s) {
            this.s = s;
        }

        String parse() {
            parseDisjunction();
            if (pos < s.length()) {
                // only a ')' stops a disjunction before the end
                throw invalid(pos, "unmatched )");
            }
            return out.toString();
        }

        /** @return true if the disjunction may match the empty text */
        private boolean parseDisjunction() {
            boolean mayMatchEmpty = parseAlternative();
            while (pos < s.length() && s.charAt(pos) == '|') {
                out.append('|');
                pos++;
                mayMatchEmpty |= parseAlternative();
            }
            return mayMatchEmpty;
        }

        private boolean parseAlternative() {
            boolean mayMatchEmpty = true;
            while (pos < s.length() && s.charAt(pos) != '|' && s.charAt(pos) != ')') {
                mayMatchEmpty &= parseTerm();
            }
            return mayMatchEmpty;
        }

        /** @return true if the term may match the empty text */
        private boolean parseTerm() {
            int start = pos;
            int c = s.codePointAt(pos);
            Kind kind = Kind.ATOM;
            boolean group = false;
            switch (c) {
                case '^' -> {
                    out.append('^');
                    pos++;
                    kind = Kind.ASSERTION;
                }
                case '$' -> {
                    out.append(END);
                    pos++;
                    kind = Kind.ASSERTION;
                }
                case '\\' -> {
                    char next = pos + 1 < s.length() ? s.charAt(pos + 1) : 0;
                    if (next == 'b' || next == 'B') {
                        out.append(next == 'b' ? BOUNDARY : NOT_BOUNDARY);
                        pos += 2;
                        kind = Kind.ASSERTION;
                    } else {
                        out.append(parseEscape(false).java());
                    }
                }
                case '(' -> {
                    kind = parseGroup();
                    group = true;
                }
                case '.' -> {
                    out.append(DOT);
                    pos++;
                }
                case '[' -> parseClass();
                case '*', '+', '?' -> throw refused("nothing to repeat", start);
                case '{' -> {
                    if (quantifierEnd(pos) >= 0) {
                        throw refused("nothing to repeat", start);
                    }
                    throw refused("lone brace or bracket", start);
                }
                case '}', ']' -> throw refused("lone brace or bracket", start);
                default -> {
                    out.append(literal(c));
                    pos += Character.charCount(c);
                }
            }
            boolean mayMatchEmpty = kind != Kind.ATOM || (group && groupMayMatchEmpty);
            int min = parseQuantifier(kind, group && groupMayMatchEmpty);
            return mayMatchEmpty || min == 0;
        }

        /**
         * @return the minimum of the quantifier that follows the term, -1 if there is none
         */
        private int parseQuantifier(Kind kind, boolean mayMatchEmpty) {
            if (!atQuantifier()) {
                return -1;
            }
            int start = pos;
            int min;
            if (kind == Kind.ASSERTION) {
                throw refused("quantified assertion", start);
            }
            if (kind == Kind.LOOKAHEAD) {
                throw refused("quantified lookahead", start);
            }
            char c = s.charAt(pos);
            if (c == '{') {
                int end = quantifierEnd(pos);
                min = checkBounds(start, end);
                if (min >= 2 && mayMatchEmpty) {
                    // java.util.regex ends the loop at the first empty iteration, ECMA-262 goes on
                    throw refused("quantified group that may match empty", start);
                }
                out.append(s, pos, end);
                pos = end;
            } else {
                min = c == '+' ? 1 : 0;
                out.append(c);
                pos++;
            }
            if (pos < s.length() && s.charAt(pos) == '+') {
                throw refused("possessive quantifier", pos);
            }
            if (pos < s.length() && s.charAt(pos) == '?') {
                out.append('?');
                pos++;
            }
            if (atQuantifier()) {
                throw refused("nothing to repeat", pos);
            }
            return min;
        }

        private boolean atQuantifier() {
            if (pos >= s.length()) {
                return false;
            }
            char c = s.charAt(pos);
            return c == '*' || c == '+' || c == '?' || (c == '{' && quantifierEnd(pos) >= 0);
        }

        /**
         * @return the index after the {@code '}'} of a quantifier {@code {n}}, {@code {n,}} or
         * {@code {n,m}} that starts at {@code from}, or -1 if there is none
         */
        private int quantifierEnd(int from) {
            int i = from + 1;
            int digits = i;
            while (i < s.length() && isDigit(s.charAt(i))) {
                i++;
            }
            if (i == digits) {
                return -1;
            }
            if (i < s.length() && s.charAt(i) == ',') {
                i++;
                while (i < s.length() && isDigit(s.charAt(i))) {
                    i++;
                }
            }
            return i < s.length() && s.charAt(i) == '}' ? i + 1 : -1;
        }

        /** @return the minimum of the quantifier */
        private int checkBounds(int start, int end) {
            String body = s.substring(start + 1, end - 1);
            int comma = body.indexOf(',');
            long min = bound(comma < 0 ? body : body.substring(0, comma), start);
            if (comma >= 0 && comma + 1 < body.length()) {
                long max = bound(body.substring(comma + 1), start);
                if (min > max) {
                    throw invalid(start, "numbers out of order in {} quantifier");
                }
            }
            return (int)min;
        }

        private long bound(String digits, int start) {
            String trimmed = digits.replaceFirst("^0+(?=.)", "");
            if (trimmed.length() > 10 || Long.parseLong(trimmed) > Integer.MAX_VALUE) {
                throw refused("quantifier bound too large", start);
            }
            return Long.parseLong(trimmed);
        }

        private Kind parseGroup() {
            int start = pos;
            Kind kind = Kind.ATOM;
            if (pos + 1 < s.length() && s.charAt(pos + 1) == '?') {
                char next = pos + 2 < s.length() ? s.charAt(pos + 2) : 0;
                char after = pos + 3 < s.length() ? s.charAt(pos + 3) : 0;
                switch (next) {
                    case ':' -> out.append("(?:");
                    case '=', '!' -> {
                        out.append("(?").append(next);
                        kind = Kind.LOOKAHEAD;
                    }
                    case '<' -> throw refused(
                        after == '=' || after == '!' ? "lookbehind" : "named group", start);
                    case '>' -> throw refused("atomic group", start);
                    default -> throw refused("inline flag", start);
                }
                pos += 3;
            } else {
                out.append('(');
                pos++;
            }
            boolean mayMatchEmpty = parseDisjunction();
            if (pos >= s.length()) {
                throw invalid(start, "unterminated group");
            }
            groupMayMatchEmpty = mayMatchEmpty;
            out.append(')');
            pos++;
            return kind;
        }

        private void parseClass() {
            int start = pos;
            pos++;
            boolean negated = pos < s.length() && s.charAt(pos) == '^';
            if (negated) {
                pos++;
            }
            if (pos < s.length() && s.charAt(pos) == ']') {
                throw refused("empty class", start);
            }
            out.append(negated ? "[^" : "[");
            while (true) {
                if (pos >= s.length()) {
                    throw invalid(start, "unterminated class");
                }
                if (s.charAt(pos) == ']') {
                    pos++;
                    break;
                }
                ClassAtom first = parseClassAtom(start);
                if (pos + 1 < s.length() && s.charAt(pos) == '-' && s.charAt(pos + 1) != ']') {
                    pos++;
                    ClassAtom last = parseClassAtom(start);
                    if (first.isSet()) {
                        throw refused("class escape in a range", first.position());
                    }
                    if (last.isSet()) {
                        throw refused("class escape in a range", last.position());
                    }
                    if (first.codePoint() > last.codePoint()) {
                        throw invalid(first.position(), "range out of order in character class");
                    }
                    out.append(first.java()).append('-').append(last.java());
                } else {
                    out.append(first.java());
                }
            }
            out.append(']');
        }

        private ClassAtom parseClassAtom(int classStart) {
            if (pos >= s.length()) {
                throw invalid(classStart, "unterminated class");
            }
            int start = pos;
            int c = s.codePointAt(pos);
            if (c == '\\') {
                return parseEscape(true);
            }
            if (c == '[' || (c == '&' && pos + 1 < s.length() && s.charAt(pos + 1) == '&')) {
                throw refused("nested class or class intersection", start);
            }
            pos += Character.charCount(c);
            return new ClassAtom(c, literal(c), start);
        }

        /** Parses an escape at {@code pos}, outside a class or inside one. */
        private ClassAtom parseEscape(boolean inClass) {
            int start = pos;
            if (pos + 1 >= s.length()) {
                throw invalid(start, "unterminated escape");
            }
            int c = s.codePointAt(pos + 1);
            pos += 1 + Character.charCount(c);
            switch (c) {
                case 'd', 'D', 'w', 'W' -> {
                    return new ClassAtom(-1, "\\" + (char)c, start);
                }
                case 's' -> {
                    return new ClassAtom(-1, "[" + WHITE_SPACE + "]", start);
                }
                case 'S' -> {
                    return new ClassAtom(-1, "[^" + WHITE_SPACE + "]", start);
                }
                case 't' -> {
                    return new ClassAtom('\t', "\\t", start);
                }
                case 'n' -> {
                    return new ClassAtom('\n', "\\n", start);
                }
                case 'r' -> {
                    return new ClassAtom('\r', "\\r", start);
                }
                case 'f' -> {
                    return new ClassAtom('\f', "\\f", start);
                }
                case 'v' -> {
                    return new ClassAtom(0x0B, "\\x0B", start);
                }
                case 'x' -> {
                    int code = hex(pos, 2);
                    if (code < 0) {
                        throw invalid(start, "incomplete \\x escape");
                    }
                    pos += 2;
                    return new ClassAtom(code, s.substring(start, pos), start);
                }
                case 'u' -> {
                    if (pos < s.length() && s.charAt(pos) == '{') {
                        throw refused("code point escape", start);
                    }
                    int code = hex(pos, 4);
                    if (code < 0) {
                        throw invalid(start, "incomplete \\u escape");
                    }
                    if (Character.isSurrogate((char)code)) {
                        throw refused("surrogate escape", start);
                    }
                    pos += 4;
                    return new ClassAtom(code, s.substring(start, pos), start);
                }
                case 'b' -> throw refused("backspace escape in a class", start);
                case 'c' -> throw refused("control letter escape", start);
                case 'p', 'P' -> throw refused("Unicode property escape", start);
                case 'k' -> throw refused("named backreference", start);
                case '0' -> throw refused("null escape", start);
                default -> {
                    if (c >= '1' && c <= '9') {
                        throw refused("backreference", start);
                    }
                    if (SYNTAX_CHARACTERS.indexOf(c) >= 0 || c == '/' || (inClass && c == '-')) {
                        return new ClassAtom(c, "\\" + (char)c, start);
                    }
                    if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')) {
                        throw refused("unknown escape \\" + (char)c, start);
                    }
                    throw refused("invalid identity escape", start);
                }
            }
        }

        private int hex(int from, int count) {
            if (from + count > s.length()) {
                return -1;
            }
            int value = 0;
            for (int i = from; i < from + count; i++) {
                char c = s.charAt(i);
                int digit = c < 0x80 ? Character.digit(c, 16) : -1;
                if (digit < 0) {
                    return -1;
                }
                value = value * 16 + digit;
            }
            return value;
        }

        /** A literal code point, written so that Java reads it as itself, inside a class or not. */
        private static String literal(int c) {
            if ((c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || isDigit(c)) {
                return String.valueOf((char)c);
            }
            if (c > 0x20 && c < 0x7F) {
                return "\\" + (char)c;
            }
            return "\\x{" + Integer.toHexString(c) + "}";
        }

        private static boolean isDigit(int c) {
            return c >= '0' && c <= '9';
        }

        private RefusedException refused(String construct, int position) {
            return new RefusedException(construct, position, null);
        }

        private RefusedException invalid(int position, String detail) {
            return new RefusedException(RefusedException.INVALID, position, detail);
        }
    }
}
