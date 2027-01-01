package re.neotamia.nightconfig.core.serde;

import org.junit.jupiter.api.Test;
import re.neotamia.nightconfig.core.serde.FieldConstraints.AllowedValues;
import re.neotamia.nightconfig.core.serde.FieldConstraints.Length;
import re.neotamia.nightconfig.core.serde.FieldConstraints.Maximum;
import re.neotamia.nightconfig.core.serde.FieldConstraints.Minimum;
import re.neotamia.nightconfig.core.serde.FieldConstraints.Size;
import re.neotamia.nightconfig.core.serde.annotations.SerdeAllowedValues;
import re.neotamia.nightconfig.core.serde.annotations.SerdeDecimalMax;
import re.neotamia.nightconfig.core.serde.annotations.SerdeDecimalMin;
import re.neotamia.nightconfig.core.serde.annotations.SerdeLength;
import re.neotamia.nightconfig.core.serde.annotations.SerdeMax;
import re.neotamia.nightconfig.core.serde.annotations.SerdeMin;
import re.neotamia.nightconfig.core.serde.annotations.SerdePattern;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSize;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Reading of the constraint annotations of a field and the rules of the inconsistent declarations
 * (contract constraints-api § 1 and § 7; data-model § 1; research R13).
 */
class ConstraintReaderTest {

    private static final String PREFIX = "Invalid constraint on field ";

    // ---- models ----

    static class Server {
        @SerdeMin(1) @SerdeMax(65535)
        int port;
        @SerdeDecimalMin(value = 0, exclusive = true) @SerdeDecimalMax(1)
        double ratio;
        @SerdeLength(min = 1, max = 16) @SerdePattern("^[a-z]+$")
        String name;
        @SerdeAllowedValues({"survival", "creative"})
        String mode;
        @SerdeSize(min = 1, max = 5)
        List<String> servers;
        @SerdeSize(max = 3)
        Map<String, Integer> weights;
        @SerdeSize(min = 1)
        String[] tags;
        @SerdeMax(10)
        BigInteger big;
        @SerdeDecimalMin(0.5)
        BigDecimal decimal;
        @SerdeLength(max = 4)
        StringBuilder builder;
        int plain;
    }

    record Point(@SerdeMin(0) int x, @SerdeMax(9) int y) {
    }

    static class Base {
        @SerdeMax(100)
        int inherited;
    }

    static class Derived extends Base {
        int own;
    }

    enum Mode { A, B }

    static class WrongTypes<T> {
        @SerdeMin(1)
        Object object;
        @SerdeMax(1)
        Number number;
        @SerdeLength(min = 1)
        Optional<String> optional;
        @SerdeAllowedValues("A")
        Mode mode;
        @SerdeMin(1)
        char letter;
        @SerdeMax(1)
        T variable;
        @SerdeSize(min = 1)
        LocalDate date;
        @SerdePattern("a")
        int notText;
        @SerdeSize(max = 1)
        String notSized;
        @SerdeLength(max = 1)
        List<String> notText2;
    }

    static class Bad {
        @SerdeMin(1) @SerdeDecimalMin(1)
        int twoLower;
        @SerdeMax(1) @SerdeDecimalMax(1)
        int twoUpper;
        @SerdeDecimalMin(Double.NaN)
        double nan;
        @SerdeDecimalMax(Double.POSITIVE_INFINITY)
        double infinite;
        @SerdeDecimalMin(value = Double.NEGATIVE_INFINITY, exclusive = true)
        double negativeInfinite;
        @SerdeMin(10) @SerdeMax(1)
        int inverted;
        @SerdeDecimalMin(value = 1.0, exclusive = true) @SerdeDecimalMax(1.0)
        double emptyExclusive;
        @SerdeDecimalMin(2.5) @SerdeDecimalMax(1)
        double invertedDecimal;
        @SerdeMin(300)
        byte tooLargeForByte;
        @SerdeMax(-200)
        Byte tooSmallForByte;
        @SerdeDecimalMin(0.5) @SerdeDecimalMax(0.9)
        int noInteger;
        @SerdeDecimalMin(value = 1, exclusive = true) @SerdeDecimalMax(value = 2, exclusive = true)
        long noIntegerExclusive;
        @SerdeDecimalMin(1e100) @SerdeDecimalMax(1e101)
        float beyondFloat;
        @SerdeLength(min = -1)
        String negativeLength;
        @SerdeLength(min = 5, max = 2)
        String invertedLength;
        @SerdeSize(max = -1)
        List<String> negativeSize;
        @SerdePattern("a(?<=b)")
        String lookbehind;
        @SerdePattern("a{3,2}")
        String invalidPattern;
        @SerdeAllowedValues({})
        String noValue;
        @SerdeAllowedValues({"a", "b", "a"})
        String repeated;
        @SerdeLength(max = 3) @SerdeAllowedValues({"abc", "abcd"})
        String tooLong;
        @SerdePattern("^[a-z]+$") @SerdeAllowedValues({"abc", "Abc"})
        String notMatching;
    }

    static class Accepted {
        @SerdeMax(1000)
        byte wideByte;
        @SerdeDecimalMin(1e100)
        float onlyInfinity;
        @SerdeMin(Long.MIN_VALUE) @SerdeMax(Long.MAX_VALUE)
        long wholeLong;
        @SerdeDecimalMin(0.5) @SerdeDecimalMax(1.5)
        int one;
        @SerdeDecimalMin(1e30) @SerdeDecimalMax(1e31)
        BigInteger huge;
        @SerdeDecimalMin(0.25) @SerdeDecimalMax(0.25)
        BigDecimal single;
        @SerdeMin(-128) @SerdeMax(-128)
        byte lowest;
        @SerdeLength(min = 2, max = 2) @SerdePattern("^[a-z]+$")
        @SerdeAllowedValues({"ab", "cd"})
        String code;
    }

    // ---- helpers ----

    private static Field field(Class<?> type, String name) {
        try {
            return type.getDeclaredField(name);
        } catch (NoSuchFieldException e) {
            throw new AssertionError(e);
        }
    }

    private static FieldConstraints of(Class<?> type, String name) {
        return SerdeConstraints.of(field(type, name));
    }

    private static void assertRefused(Class<?> type, String name, String reason) {
        SerdeException error = assertThrows(SerdeException.class, () -> of(type, name));
        assertEquals(PREFIX + type.getName() + "." + name + ": " + reason, error.getMessage());
    }

    // ---- reading ----

    @Test
    void readsTheIntegerBounds() {
        FieldConstraints port = of(Server.class, "port");

        assertEquals(List.of(new Minimum(BigDecimal.ONE, false),
            new Maximum(BigDecimal.valueOf(65535), false)), port.all());
        assertEquals(Optional.of(new Minimum(BigDecimal.ONE, false)), port.minimum());
        assertTrue(port.length().isEmpty());
        assertTrue(port.pattern().isEmpty());
    }

    @Test
    void readsTheDecimalBounds() {
        FieldConstraints ratio = of(Server.class, "ratio");

        assertEquals(List.of(new Minimum(BigDecimal.ZERO, true),
            new Maximum(BigDecimal.ONE, false)), ratio.all());
        assertEquals("1", ratio.maximum().orElseThrow().value().toString());
        assertEquals("0.5", of(Server.class, "decimal").minimum().orElseThrow().value()
            .toString());
    }

    @Test
    void readsTheTextAndSizeConstraints() {
        FieldConstraints name = of(Server.class, "name");
        assertEquals(new Length(1, 16), name.length().orElseThrow());
        assertEquals("^[a-z]+$", name.pattern().orElseThrow().source());
        assertEquals(new AllowedValues(List.of("survival", "creative")),
            of(Server.class, "mode").allowedValues().orElseThrow());
        assertEquals(new Size(1, 5), of(Server.class, "servers").size().orElseThrow());
        assertEquals(new Size(0, 3), of(Server.class, "weights").size().orElseThrow());
        assertEquals(new Size(1, Size.UNBOUNDED), of(Server.class, "tags").size().orElseThrow());
        assertEquals(new Length(0, 4), of(Server.class, "builder").length().orElseThrow());
        assertEquals(1, of(Server.class, "big").all().size());
    }

    @Test
    void aFieldWithoutAnnotationGivesNone() {
        assertSame(FieldConstraints.NONE, of(Server.class, "plain"));
        assertSame(FieldConstraints.NONE, of(Derived.class, "own"));
    }

    @Test
    void aRecordComponentGivesTheSameInstanceAsItsField() {
        for (var component : Point.class.getRecordComponents()) {
            assertSame(SerdeConstraints.of(field(Point.class, component.getName())),
                SerdeConstraints.of(component));
        }
        assertEquals(new Minimum(BigDecimal.ZERO, false),
            SerdeConstraints.of(Point.class.getRecordComponents()[0]).minimum().orElseThrow());
    }

    @Test
    void aFieldOfASuperclassIsRead() throws Exception {
        Field inherited = Derived.class.getSuperclass().getDeclaredField("inherited");
        assertEquals(new Maximum(BigDecimal.valueOf(100), false),
            SerdeConstraints.of(inherited).maximum().orElseThrow());
    }

    @Test
    void aSecondCallGivesTheSameInstance() {
        assertSame(of(Server.class, "name"), of(Server.class, "name"));
        assertSame(of(Server.class, "port"), of(Server.class, "port"));
    }

    @Test
    void thePatternOfAFieldIsSearchedAnywhere() {
        class Texts {
            @SerdePattern("b")
            String anywhere;
            @SerdePattern("^b")
            String anchored;
            @SerdePattern("b")
            String same;
        }
        FieldConstraints.Pattern anywhere = of(Texts.class, "anywhere").pattern().orElseThrow();
        FieldConstraints.Pattern anchored = of(Texts.class, "anchored").pattern().orElseThrow();

        assertTrue(anywhere.accepts("abc"));
        assertFalse(anchored.accepts("abc"));
        assertEquals("^b", anchored.source());
        assertEquals(anywhere, of(Texts.class, "same").pattern().orElseThrow());
        assertEquals(of(Texts.class, "anywhere"), of(Texts.class, "same"));
    }

    // ---- inconsistent declarations (§ 7) ----

    @Test
    void anAnnotationOnATypeOutsideItsFamilyIsRefused() {
        Class<?> c = WrongTypes.class;
        assertRefused(c, "object", "@SerdeMin does not apply to the type java.lang.Object");
        assertRefused(c, "number", "@SerdeMax does not apply to the type java.lang.Number");
        assertRefused(c, "optional",
            "@SerdeLength does not apply to the type java.util.Optional<java.lang.String>");
        assertRefused(c, "mode", "@SerdeAllowedValues does not apply to the type "
            + Mode.class.getName());
        assertRefused(c, "letter", "@SerdeMin does not apply to the type char");
        assertRefused(c, "variable", "@SerdeMax does not apply to the type T");
        assertRefused(c, "date", "@SerdeSize does not apply to the type java.time.LocalDate");
        assertRefused(c, "notText", "@SerdePattern does not apply to the type int");
        assertRefused(c, "notSized", "@SerdeSize does not apply to the type java.lang.String");
        assertRefused(c, "notText2",
            "@SerdeLength does not apply to the type java.util.List<java.lang.String>");
    }

    @Test
    void twoBoundsOnOneSideAreRefused() {
        assertRefused(Bad.class, "twoLower", "@SerdeMin and @SerdeDecimalMin cannot be combined");
        assertRefused(Bad.class, "twoUpper", "@SerdeMax and @SerdeDecimalMax cannot be combined");
    }

    @Test
    void aDecimalBoundThatIsNotFiniteIsRefused() {
        assertRefused(Bad.class, "nan", "@SerdeDecimalMin(NaN) is not a finite number");
        assertRefused(Bad.class, "infinite", "@SerdeDecimalMax(Infinity) is not a finite number");
        assertRefused(Bad.class, "negativeInfinite",
            "@SerdeDecimalMin(value = -Infinity, exclusive = true) is not a finite number");
    }

    @Test
    void anEmptyIntervalIsRefused() {
        assertRefused(Bad.class, "inverted", "@SerdeMin(10) is above @SerdeMax(1)");
        assertRefused(Bad.class, "emptyExclusive", "@SerdeDecimalMin(value = 1.0, exclusive = true)"
            + " and @SerdeDecimalMax(1.0) give an empty interval");
        assertRefused(Bad.class, "invertedDecimal",
            "@SerdeDecimalMin(2.5) is above @SerdeDecimalMax(1.0)");
    }

    @Test
    void anIntervalOutsideTheTypeIsRefused() {
        assertRefused(Bad.class, "tooLargeForByte",
            "@SerdeMin(300) and the type byte give an empty interval");
        assertRefused(Bad.class, "tooSmallForByte",
            "@SerdeMax(-200) and the type java.lang.Byte give an empty interval");
        assertRefused(Bad.class, "noInteger", "@SerdeDecimalMin(0.5) and @SerdeDecimalMax(0.9)"
            + " contain no value of the integer type int");
        assertRefused(Bad.class, "noIntegerExclusive",
            "@SerdeDecimalMin(value = 1.0, exclusive = true) and"
                + " @SerdeDecimalMax(value = 2.0, exclusive = true)"
                + " contain no value of the integer type long");
        assertRefused(Bad.class, "beyondFloat", "@SerdeDecimalMin(1.0E100) and"
            + " @SerdeDecimalMax(1.0E101) and the type float give an empty interval");
    }

    @Test
    void aBoundWiderThanTheTypeIsAccepted() {
        assertEquals(new Maximum(BigDecimal.valueOf(1000), false),
            of(Accepted.class, "wideByte").maximum().orElseThrow());
        assertEquals(1, of(Accepted.class, "onlyInfinity").all().size());
        assertEquals(2, of(Accepted.class, "wholeLong").all().size());
        assertEquals(2, of(Accepted.class, "one").all().size());
        assertEquals(2, of(Accepted.class, "huge").all().size());
        assertEquals(2, of(Accepted.class, "single").all().size());
        assertEquals(2, of(Accepted.class, "lowest").all().size());
        assertEquals(3, of(Accepted.class, "code").all().size());
    }

    @Test
    void anInvalidLengthOrSizeIsRefused() {
        assertRefused(Bad.class, "negativeLength",
            "@SerdeLength(min = -1, max = 2147483647) is not a valid range");
        assertRefused(Bad.class, "invertedLength",
            "@SerdeLength(min = 5, max = 2) is not a valid range");
        assertRefused(Bad.class, "negativeSize",
            "@SerdeSize(min = 0, max = -1) is not a valid range");
    }

    @Test
    void aPatternOutsideTheSubsetIsRefusedWithItsConstructAndPosition() {
        assertRefused(Bad.class, "lookbehind",
            "@SerdePattern(\"a(?<=b)\"): lookbehind at position 1 is not in the portable subset");
        SerdeException error = assertThrows(SerdeException.class,
            () -> of(Bad.class, "invalidPattern"));
        assertTrue(error.getMessage().startsWith(PREFIX + Bad.class.getName()
            + ".invalidPattern: @SerdePattern(\"a{3,2}\"): invalid pattern at position 1: "),
            error.getMessage());
    }

    static class QuotedPattern {
        @SerdePattern("\"\\d(?<=x)\n")
        String value;
    }

    @Test
    void theRefusedPatternIsEscapedInTheMessage() {
        assertRefused(QuotedPattern.class, "value", "@SerdePattern(\"\\\"\\\\d(?<=x)\\n\"): "
            + "lookbehind at position 3 is not in the portable subset");
    }

    @Test
    void invalidAllowedValuesAreRefused() {
        assertRefused(Bad.class, "noValue", "@SerdeAllowedValues is empty");
        assertRefused(Bad.class, "repeated", "@SerdeAllowedValues repeats \"a\"");
        assertRefused(Bad.class, "tooLong",
            "@SerdeAllowedValues contains \"abcd\", which @SerdeLength refuses");
        assertRefused(Bad.class, "notMatching",
            "@SerdeAllowedValues contains \"Abc\", which @SerdePattern refuses");
    }

    @Test
    void aRefusedFieldFailsAgainOnASecondCall() {
        SerdeException first = assertThrows(SerdeException.class,
            () -> of(Bad.class, "inverted"));
        SerdeException second = assertThrows(SerdeException.class,
            () -> of(Bad.class, "inverted"));
        assertEquals(first.getMessage(), second.getMessage());
        // the valid fields of the same class are still read
        assertEquals(2, of(Accepted.class, "lowest").all().size());
    }

    static class Fresh {
        @SerdeMin(1) @SerdeMax(2)
        int a;
        @SerdeLength(max = 3)
        String b;
        @SerdeSize(min = 1)
        List<Integer> c;
    }

    @Test
    void theFirstUseFromSeveralThreadsGivesEqualAnswers() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<List<FieldConstraints>>> results = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                results.add(pool.submit(() -> {
                    start.await();
                    return List.of(of(Fresh.class, "a"), of(Fresh.class, "b"),
                        of(Fresh.class, "c"));
                }));
            }
            start.countDown();
            List<FieldConstraints> expected = results.get(0).get(30, TimeUnit.SECONDS);
            for (Future<List<FieldConstraints>> result : results) {
                assertEquals(expected, result.get(30, TimeUnit.SECONDS));
            }
            assertEquals(new Length(0, 3), expected.get(1).length().orElseThrow());
        } finally {
            pool.shutdownNow();
        }
    }
}
