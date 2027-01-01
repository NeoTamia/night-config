package re.neotamia.nightconfig.core.serde;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.serde.FieldConstraints.AllowedValues;
import re.neotamia.nightconfig.core.serde.FieldConstraints.Constraint;
import re.neotamia.nightconfig.core.serde.FieldConstraints.Length;
import re.neotamia.nightconfig.core.serde.FieldConstraints.Maximum;
import re.neotamia.nightconfig.core.serde.FieldConstraints.Minimum;
import re.neotamia.nightconfig.core.serde.FieldConstraints.Pattern;
import re.neotamia.nightconfig.core.serde.FieldConstraints.Size;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The described constraints of a field (data-model § 2 and § 2.1; research R3, R4).
 */
class FieldConstraintsTest {

    private static final String EMOJI = "\uD83D\uDE00";

    private static Minimum min(String value, boolean exclusive) {
        return new Minimum(new BigDecimal(value), exclusive);
    }

    private static Maximum max(String value, boolean exclusive) {
        return new Maximum(new BigDecimal(value), exclusive);
    }

    private static Pattern pattern(String source) {
        return new Pattern(PortablePattern.compile(source));
    }

    // invariants

    @Test
    void theBoundsAreNotNull() {
        assertThrows(NullPointerException.class, () -> new Minimum(null, false));
        assertThrows(NullPointerException.class, () -> new Maximum(null, true));
    }

    @Test
    void theBoundsHaveNoTrailingZeros() {
        assertEquals(new Minimum(BigDecimal.ONE, false), min("1.0", false));
        assertEquals(new Maximum(BigDecimal.ONE, false), max("1.000", false));
        assertEquals("1", min("1.0", false).value().toString());
        assertEquals("1000", max("1000", false).value().toString());
        assertEquals("1000", max("1.000E+3", false).value().toString());
        assertEquals("0.1", min("0.100", false).value().toString());
        assertEquals("0", min("0.00", false).value().toString());
    }

    @Test
    void aBoundWithAHugeExponentIsNotExpanded() {
        Minimum huge = assertTimeoutPreemptively(java.time.Duration.ofSeconds(5),
            () -> new Minimum(new BigDecimal("1E+200000000"), false));
        assertFalse(huge.accepts(Long.MAX_VALUE));
        assertTrue(huge.accepts(Double.POSITIVE_INFINITY));
        assertEquals(huge, new Minimum(new BigDecimal("10E+199999999"), false));
    }

    @Test
    void theLengthAndTheSizeAreValidRanges() {
        assertThrows(IllegalArgumentException.class, () -> new Length(-1, 3));
        assertThrows(IllegalArgumentException.class, () -> new Length(3, 2));
        assertThrows(IllegalArgumentException.class, () -> new Size(-1, 3));
        assertThrows(IllegalArgumentException.class, () -> new Size(5, 1));
        assertEquals(new Length(0, Length.UNBOUNDED), new Length(0, Integer.MAX_VALUE));
        assertEquals(Integer.MAX_VALUE, Size.UNBOUNDED);
    }

    @Test
    void theAllowedValuesAreNotEmptyNorRepeatedAndCopied() {
        assertThrows(IllegalArgumentException.class, () -> new AllowedValues(List.of()));
        assertThrows(IllegalArgumentException.class, () -> new AllowedValues(List.of("a", "a")));
        assertThrows(NullPointerException.class, () -> new AllowedValues(null));
        assertThrows(NullPointerException.class,
            () -> new AllowedValues(Arrays.asList("a", null)));

        List<String> values = new ArrayList<>(List.of("b", "a"));
        AllowedValues allowed = new AllowedValues(values);
        values.add("c");
        assertEquals(List.of("b", "a"), allowed.values());
        assertThrows(UnsupportedOperationException.class, () -> allowed.values().add("d"));
    }

    // numeric bounds

    @Test
    void anInclusiveBoundAcceptsItsValue() {
        assertTrue(min("1", false).accepts(1));
        assertFalse(min("1", false).accepts(0));
        assertTrue(max("65535", false).accepts(65535));
        assertFalse(max("65535", false).accepts(65536));
    }

    @Test
    void anExclusiveBoundRefusesItsValue() {
        assertFalse(min("0", true).accepts(0.0));
        assertTrue(min("0", true).accepts(Double.MIN_VALUE));
        assertFalse(max("1", true).accepts(1));
        assertTrue(max("1", true).accepts(0.999));
    }

    @Test
    void everyIntegerTypeIsCompared() {
        Maximum ten = max("10", false);
        assertTrue(ten.accepts((byte)10));
        assertFalse(ten.accepts((short)11));
        assertTrue(ten.accepts(10L));
        assertFalse(ten.accepts(Long.valueOf(11)));
        assertTrue(ten.accepts(BigInteger.TEN));
    }

    @Test
    void aLongAboveTwoToTheFiftyThreeIsComparedExactly() {
        Maximum bound = new Maximum(BigDecimal.valueOf(9007199254740992L), false);

        assertFalse(bound.accepts(9007199254740993L));
        assertTrue(bound.accepts(9007199254740992L));
    }

    @Test
    void aBigIntegerAboveTwoToTheSixtyThreeIsComparedExactly() {
        Maximum bound = new Maximum(BigDecimal.valueOf(Long.MAX_VALUE), false);
        BigInteger above = BigInteger.valueOf(Long.MAX_VALUE).add(BigInteger.ONE);

        assertFalse(bound.accepts(above));
        assertTrue(new Minimum(BigDecimal.valueOf(Long.MAX_VALUE), true).accepts(above));
    }

    @Test
    void aDecimalOnTheBoundIsAccepted() {
        Minimum bound = new Minimum(BigDecimal.valueOf(0.1), false);

        assertTrue(bound.accepts(new BigDecimal("0.1")));
        assertTrue(bound.accepts(BigDecimal.valueOf(0.1)));
        assertTrue(bound.accepts(0.1));
        assertFalse(new Minimum(BigDecimal.valueOf(0.1), true).accepts(new BigDecimal("0.1")));
    }

    @Test
    void aFloatIsComparedByItsShortestText() {
        assertTrue(max("0.1", false).accepts(0.1f));
        assertTrue(min("0.1", false).accepts(0.1f));
        assertFalse(max("0.1", true).accepts(0.1f));
    }

    @Test
    void notANumberViolatesEveryBound() {
        assertFalse(min("0", false).accepts(Double.NaN));
        assertFalse(max("0", false).accepts(Double.NaN));
        assertFalse(min("0", false).accepts(Float.NaN));
    }

    @Test
    void theInfinitiesSatisfyOneSideOnly() {
        assertTrue(min("1E+300", false).accepts(Double.POSITIVE_INFINITY));
        assertFalse(max("1E+300", false).accepts(Double.POSITIVE_INFINITY));
        assertFalse(min("-1E+300", false).accepts(Double.NEGATIVE_INFINITY));
        assertTrue(max("-1E+300", false).accepts(Float.NEGATIVE_INFINITY));
    }

    // length

    @Test
    void theLengthCountsCodePoints() {
        Length length = new Length(0, 16);

        assertTrue(length.accepts(EMOJI.repeat(16)));
        assertFalse(length.accepts(EMOJI.repeat(17)));
        assertTrue(new Length(1, 1).accepts("\uD800"));
        assertTrue(new Length(2, 2).accepts("a\uDC00"));
        assertFalse(new Length(1, Length.UNBOUNDED).accepts(""));
    }

    @Test
    void theLengthAcceptsACharSequence() {
        assertTrue(new Length(3, 3).accepts(new StringBuilder("abc")));
        assertFalse(new Length(4, 5).accepts(new StringBuilder("abc")));
    }

    // size

    @Test
    void theSizeCountsTheElementsOfEveryContainer() {
        Size size = new Size(1, 2);

        assertTrue(size.accepts(List.of("a")));
        assertFalse(size.accepts(List.of()));
        assertFalse(size.accepts(Set.of(1, 2, 3)));
        assertTrue(size.accepts(Map.of("a", 1, "b", 2)));
        assertFalse(size.accepts(new int[0]));
        assertTrue(size.accepts(new int[] {1, 2}));
        assertFalse(size.accepts(new String[] {"a", "b", "c"}));

        Config config = Config.inMemory();
        assertFalse(size.accepts(config));
        config.set("a", 1);
        assertTrue(size.accepts(config));
    }

    // text

    @Test
    void theAllowedValuesAreCaseSensitive() {
        AllowedValues allowed = new AllowedValues(List.of("survival", "creative"));

        assertTrue(allowed.accepts("creative"));
        assertFalse(allowed.accepts("Creative"));
        assertTrue(allowed.accepts(new StringBuilder("survival")));
    }

    @Test
    void thePatternIsSearchedAnywhere() {
        assertTrue(pattern("b").accepts("abc"));
        assertFalse(pattern("^b").accepts("abc"));
        assertEquals("b", pattern("b").source());
        assertEquals(pattern("b"), pattern("b"));
        assertEquals(pattern("b").hashCode(), pattern("b").hashCode());
        assertNotEquals(pattern("b"), pattern("c"));
        assertEquals("Pattern[source=b]", pattern("b").toString());
    }

    // null and other types

    @Test
    void nullIsAcceptedByEveryConstraint() {
        for (Constraint constraint : List.of(min("1", false), max("1", true), new Length(1, 2),
            new Size(1, 2), pattern("^a$"), new AllowedValues(List.of("a")))) {
            assertTrue(constraint.accepts(null), constraint::toString);
        }
    }

    @Test
    void aValueOfAnotherTypeIsAnError() {
        assertThrows(IllegalArgumentException.class, () -> min("1", false).accepts("1"));
        assertThrows(IllegalArgumentException.class, () -> max("1", false).accepts('1'));
        assertThrows(IllegalArgumentException.class, () -> new Length(1, 2).accepts(12));
        assertThrows(IllegalArgumentException.class, () -> new Size(1, 2).accepts("ab"));
        assertThrows(IllegalArgumentException.class, () -> pattern("a").accepts(List.of()));
        assertThrows(IllegalArgumentException.class,
            () -> new AllowedValues(List.of("a")).accepts(1));
    }

    // the set

    @Test
    void allIsInTheOrderOfTheDataModel() {
        FieldConstraints constraints = new FieldConstraints(min("1", false), max("10", false),
            new Length(1, 3), new Size(0, 1), pattern("a"), new AllowedValues(List.of("a")));

        assertEquals(List.of(min("1", false), max("10", false), new Length(1, 3), new Size(0, 1),
            pattern("a"), new AllowedValues(List.of("a"))), constraints.all());
        assertThrows(UnsupportedOperationException.class, () -> constraints.all().clear());
        assertFalse(constraints.isEmpty());
        assertEquals(min("1", false), constraints.minimum().orElseThrow());
        assertEquals(new Length(1, 3), constraints.length().orElseThrow());
        assertEquals(pattern("a"), constraints.pattern().orElseThrow());
    }

    @Test
    void violatedByGivesTheRefusingConstraintsInOrder() {
        FieldConstraints text = new FieldConstraints(null, null, new Length(2, 3), null,
            pattern("^[a-z]+$"), new AllowedValues(List.of("ab", "abc")));

        assertEquals(List.of(), text.violatedBy("ab"));
        assertEquals(List.of(new Length(2, 3), pattern("^[a-z]+$"),
            new AllowedValues(List.of("ab", "abc"))), text.violatedBy("A"));
        assertEquals(List.of(pattern("^[a-z]+$"), new AllowedValues(List.of("ab", "abc"))),
            text.violatedBy("A1"));
        assertEquals(List.of(), text.violatedBy(null));

        FieldConstraints port = new FieldConstraints(min("1", false), max("65535", false), null,
            null, null, null);
        assertEquals(List.of(max("65535", false)), port.violatedBy(70000));
    }

    @Test
    void noneIsEmpty() {
        assertTrue(FieldConstraints.NONE.isEmpty());
        assertEquals(List.of(), FieldConstraints.NONE.all());
        assertTrue(FieldConstraints.NONE.minimum().isEmpty());
        assertTrue(FieldConstraints.NONE.allowedValues().isEmpty());
        assertEquals(List.of(), FieldConstraints.NONE.violatedBy(42));
        assertEquals(FieldConstraints.NONE,
            new FieldConstraints(null, null, null, null, null, null));
        assertSame(FieldConstraints.NONE, FieldConstraints.NONE);
    }

    @Test
    void theSetIsEqualByValue() {
        FieldConstraints a = new FieldConstraints(min("1.0", false), null, null, null,
            pattern("x"), null);
        FieldConstraints b = new FieldConstraints(min("1", false), null, null, null,
            pattern("x"), null);

        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertNotEquals(a, new FieldConstraints(min("1", true), null, null, null, pattern("x"),
            null));
    }
}
