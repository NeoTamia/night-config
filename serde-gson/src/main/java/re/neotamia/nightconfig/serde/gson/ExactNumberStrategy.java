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
     * @param number a number of any class
     * @return the number itself if it is of a standard class, or the closest standard type
     */
    @NotNull
    static Number exact(@NotNull Number number) {
        if (isStandard(number)) {
            return number;
        }
        BigDecimal decimal = new BigDecimal(number.toString());
        if (decimal.scale() <= 0) {
            BigInteger integer = decimal.toBigInteger();
            if (integer.bitLength() < Integer.SIZE) {
                return integer.intValue();
            }
            if (integer.bitLength() < Long.SIZE) {
                return integer.longValue();
            }
            return integer;
        }
        double approximate = decimal.doubleValue();
        // `BigDecimal.valueOf` compares the decimal the double *prints* as, not its exact binary
        // value: 0.1 or 3.14 have no exact binary value and are still the decimal a double carries
        if (Double.isFinite(approximate)
                && BigDecimal.valueOf(approximate).compareTo(decimal) == 0) {
            return approximate;
        }
        // a double keeps 17 significant digits and its range is bounded: the value stays a
        // BigDecimal rather than losing a digit or becoming an infinity
        return decimal;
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
