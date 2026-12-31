package re.neotamia.nightconfig.serde.gson;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.google.gson.ToNumberStrategy;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;

/**
 * Gives an untyped target ({@code Object}, {@code Map<String, Object>}) exactly the number the
 * configuration holds, instead of the {@code Double} Gson produces by default (FR-014).
 * <p>
 * The tree the engine builds from a configuration already carries the Java type of each number;
 * this strategy only has to hand it over. A number of a class that Gson creates when it reads text
 * is
 * turned into the closest standard type, by its value.
 */
final class ExactNumberStrategy implements ToNumberStrategy {

    static final ExactNumberStrategy INSTANCE = new ExactNumberStrategy();

    private ExactNumberStrategy() {
    }

    @Override
    public Number readNumber(@NotNull JsonReader in) throws IOException {
        if (in.peek() != JsonToken.NUMBER) {
            throw new IllegalStateException("Expected a number but was " + in.peek()
                    + " at " + in.getPath());
        }
        JsonElement element = JsonParser.parseReader(in);
        if (!(element instanceof JsonPrimitive primitive) || !primitive.isNumber()) {
            throw new IllegalStateException("Expected a number but was " + element
                    + " at " + in.getPath());
        }
        return exact(primitive.getAsNumber());
    }

    /**
     * A literal is read by the shape it is written with: {@code 100} gives an {@code Integer},
     * {@code 1E2} a {@code Double} (the value a double carries), a fraction or an exponent that a
     * double carries exactly gives that {@code Double}, and a literal no double carries exactly,
     * {@code 1e400} or {@code 12345678901234567890.5}, gives a {@code BigDecimal}, where a plain
     * Gson gives an {@code Infinity} or loses a digit.
     *
     * @param number a number of any class
     * @return the number itself if it is of a standard class, or the closest standard type
     */
    @NotNull
    static Number exact(@NotNull Number number) {
        if (isStandard(number)) {
            return number;
        }
        String literal = number.toString();
        BigDecimal decimal = new BigDecimal(literal);
        if (hasFractionOrExponent(literal)) {
            // a literal with a fraction or an exponent is the value a double carries, whatever the
            // scale of its decimal: an integral scale does not make 1.5e300 an integer
            double approximate = approximate(literal, decimal);
            // `BigDecimal.valueOf` compares the decimal the double *prints* as, not its exact
            // binary value: 0.1 or 3.14 have no exact binary value and are still the decimal a
            // double carries
            if (Double.isFinite(approximate)
                    && BigDecimal.valueOf(approximate).compareTo(decimal) == 0) {
                return approximate;
            }
            // a double keeps 17 significant digits and its range is bounded: the value stays a
            // BigDecimal rather than losing a digit or becoming an infinity
            return decimal;
        }
        BigInteger integer = decimal.toBigInteger();
        if (integer.bitLength() < Integer.SIZE) {
            return integer.intValue();
        }
        if (integer.bitLength() < Long.SIZE) {
            return integer.longValue();
        }
        return integer;
    }

    /**
     * @param literal a decimal literal
     * @return true if it carries a fraction or an exponent
     */
    private static boolean hasFractionOrExponent(@NotNull String literal) {
        return literal.indexOf('.') >= 0
                || literal.indexOf('e') >= 0
                || literal.indexOf('E') >= 0;
    }

    /**
     * @param literal a decimal literal, parsed as a double rather than through a decimal, so that
     *                the sign of a zero is kept
     * @param decimal the same literal as a decimal, for a literal no double accepts
     * @return the closest double to the literal
     */
    private static double approximate(@NotNull String literal, @NotNull BigDecimal decimal) {
        try {
            return Double.parseDouble(literal);
        } catch (NumberFormatException exception) {
            return decimal.doubleValue();
        }
    }

    /**
     * @param number a number of any class
     * @return true if the class is one Gson and the formats use as they are
     */
    static boolean isStandard(@NotNull Number number) {
        return number instanceof Byte
                || number instanceof Short
                || number instanceof Integer
                || number instanceof Long
                || number instanceof Float
                || number instanceof Double
                || number instanceof BigInteger
                || number instanceof BigDecimal;
    }
}
