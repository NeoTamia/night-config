package re.neotamia.nightconfig.serde.testkit.model;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Objects;

/**
 * The scalar types, primitive and boxed, with the two big numbers the default engine writes as
 * text.
 * <p>
 * {@code char} is out of the equivalence suite (the default engine writes a {@code Character}, the
 * alternative engines a string) and is covered by the module tests.
 * <p>
 * No value is an empty string: the HOCON writer writes an empty string without quotes, which its
 * own parser refuses, so an empty string would fail the text round trip of the suite for a reason
 * that has nothing to do with the engines.
 */
public final class Scalars {

    public boolean booleanValue = false;
    public int intValue = 0;
    public long longValue = 0L;
    public float floatValue = 0f;
    public double doubleValue = 0d;
    public String text = "blank text";

    public Boolean boxedBoolean = Boolean.FALSE;
    public Integer boxedInt = 0;
    public Long boxedLong = 0L;
    public Float boxedFloat = 0f;
    public Double boxedDouble = 0d;

    public BigInteger bigInteger = BigInteger.ZERO;
    public BigDecimal bigDecimal = BigDecimal.ZERO;

    /**
     * @return an instance whose values all differ from the ones of the constructor
     */
    public static Scalars filled() {
        Scalars scalars = new Scalars();
        scalars.booleanValue = true;
        scalars.intValue = -42;
        scalars.longValue = 9007199254740993L;
        scalars.floatValue = 2.5f;
        scalars.doubleValue = -3.25d;
        scalars.text = "night-config value";
        scalars.boxedBoolean = Boolean.TRUE;
        scalars.boxedInt = 7;
        scalars.boxedLong = 9007199254740995L;
        scalars.boxedFloat = -1.5f;
        scalars.boxedDouble = 0.125d;
        scalars.bigInteger = new BigInteger("123456789012345678901234567890");
        scalars.bigDecimal = new BigDecimal("12345.6789");
        return scalars;
    }

    @Override
    public boolean equals(Object other) {
        if (!(other instanceof Scalars scalars)) {
            return false;
        }
        return booleanValue == scalars.booleanValue
                && intValue == scalars.intValue
                && longValue == scalars.longValue
                && Float.compare(floatValue, scalars.floatValue) == 0
                && Double.compare(doubleValue, scalars.doubleValue) == 0
                && Objects.equals(text, scalars.text)
                && Objects.equals(boxedBoolean, scalars.boxedBoolean)
                && Objects.equals(boxedInt, scalars.boxedInt)
                && Objects.equals(boxedLong, scalars.boxedLong)
                && Objects.equals(boxedFloat, scalars.boxedFloat)
                && Objects.equals(boxedDouble, scalars.boxedDouble)
                && Objects.equals(bigInteger, scalars.bigInteger)
                && bigDecimal.compareTo(scalars.bigDecimal) == 0;
    }

    @Override
    public int hashCode() {
        return Objects.hash(booleanValue, intValue, longValue, floatValue, doubleValue, text,
                boxedBoolean, boxedInt, boxedLong, boxedFloat, boxedDouble, bigInteger,
                bigDecimal.stripTrailingZeros());
    }

    @Override
    public String toString() {
        return "Scalars[booleanValue=" + booleanValue + ", intValue=" + intValue
                + ", longValue=" + longValue + ", floatValue=" + floatValue
                + ", doubleValue=" + doubleValue + ", text=" + text
                + ", boxedBoolean=" + boxedBoolean + ", boxedInt=" + boxedInt
                + ", boxedLong=" + boxedLong + ", boxedFloat=" + boxedFloat
                + ", boxedDouble=" + boxedDouble + ", bigInteger=" + bigInteger
                + ", bigDecimal=" + bigDecimal + "]";
    }
}
