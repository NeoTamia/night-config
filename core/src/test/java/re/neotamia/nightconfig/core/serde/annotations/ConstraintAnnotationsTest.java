package re.neotamia.nightconfig.core.serde.annotations;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.lang.annotation.Annotation;
import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Repeatable;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The eight constraint annotations (contract constraint-annotations § 1 to § 4, data-model § 1).
 */
class ConstraintAnnotationsTest {

    static Stream<Class<? extends Annotation>> annotations() {
        return Stream.of(SerdeMin.class, SerdeMax.class, SerdeDecimalMin.class,
            SerdeDecimalMax.class, SerdeLength.class, SerdeSize.class, SerdePattern.class,
            SerdeAllowedValues.class);
    }

    @ParameterizedTest
    @MethodSource("annotations")
    void isARuntimeDocumentedAnnotationOfFieldsAndRecordComponents(
        Class<? extends Annotation> annotation) {
        Retention retention = annotation.getAnnotation(Retention.class);
        assertNotNull(retention);
        assertEquals(RetentionPolicy.RUNTIME, retention.value());
        assertTrue(annotation.isAnnotationPresent(Documented.class));
        Target target = annotation.getAnnotation(Target.class);
        assertNotNull(target);
        assertEquals(Set.of(ElementType.FIELD, ElementType.RECORD_COMPONENT),
            Set.of(target.value()));
        assertEquals(2, target.value().length);
        assertFalse(annotation.isAnnotationPresent(Repeatable.class));
    }

    @Test
    void theNumericBoundsHaveTheirMembers() throws Exception {
        assertMembers(SerdeMin.class, Map.of("value", long.class));
        assertMembers(SerdeMax.class, Map.of("value", long.class));
        assertMembers(SerdeDecimalMin.class, Map.of("value", double.class,
            "exclusive", boolean.class));
        assertMembers(SerdeDecimalMax.class, Map.of("value", double.class,
            "exclusive", boolean.class));
        assertNull(SerdeMin.class.getMethod("value").getDefaultValue());
        assertNull(SerdeDecimalMin.class.getMethod("value").getDefaultValue());
        assertEquals(false, SerdeDecimalMin.class.getMethod("exclusive").getDefaultValue());
        assertEquals(false, SerdeDecimalMax.class.getMethod("exclusive").getDefaultValue());
    }

    @Test
    void theLengthAndTheSizeHaveTheirMembersAndDefaults() throws Exception {
        for (Class<? extends Annotation> annotation : List.of(SerdeLength.class,
            SerdeSize.class)) {
            assertMembers(annotation, Map.of("min", int.class, "max", int.class));
            assertEquals(0, annotation.getMethod("min").getDefaultValue());
            assertEquals(Integer.MAX_VALUE, annotation.getMethod("max").getDefaultValue());
        }
    }

    @Test
    void theTextAnnotationsHaveTheirMembers() throws Exception {
        assertMembers(SerdePattern.class, Map.of("value", String.class));
        assertMembers(SerdeAllowedValues.class, Map.of("value", String[].class));
        assertNull(SerdePattern.class.getMethod("value").getDefaultValue());
        assertNull(SerdeAllowedValues.class.getMethod("value").getDefaultValue());
    }

    record R(@SerdeMax(3) int a) {
    }

    @Test
    void anAnnotationOfARecordComponentIsOnTheComponentAndOnItsField() throws Exception {
        SerdeMax onComponent = R.class.getRecordComponents()[0].getAnnotation(SerdeMax.class);
        SerdeMax onField = R.class.getDeclaredField("a").getAnnotation(SerdeMax.class);

        assertNotNull(onComponent);
        assertNotNull(onField);
        assertEquals(3, onComponent.value());
        assertEquals(3, onField.value());
    }

    @Test
    void theMembersAreReadAsDeclared() throws Exception {
        class Model {
            @SerdeDecimalMin(value = 0, exclusive = true) @SerdeDecimalMax(1)
            double ratio;
            @SerdeLength(min = 1, max = 16) @SerdePattern("^[a-z]+$")
            String name;
            @SerdeAllowedValues({"survival", "creative"})
            String mode;
            @SerdeSize(min = 1)
            int[] slots;
        }
        SerdeDecimalMin min = Model.class.getDeclaredField("ratio")
            .getAnnotation(SerdeDecimalMin.class);
        assertEquals(0.0, min.value());
        assertTrue(min.exclusive());
        assertFalse(Model.class.getDeclaredField("ratio").getAnnotation(SerdeDecimalMax.class)
            .exclusive());
        SerdeLength length = Model.class.getDeclaredField("name").getAnnotation(SerdeLength.class);
        assertEquals(1, length.min());
        assertEquals(16, length.max());
        assertEquals("^[a-z]+$", Model.class.getDeclaredField("name")
            .getAnnotation(SerdePattern.class).value());
        assertArrayEquals(new String[] {"survival", "creative"},
            Model.class.getDeclaredField("mode").getAnnotation(SerdeAllowedValues.class).value());
        SerdeSize size = Model.class.getDeclaredField("slots").getAnnotation(SerdeSize.class);
        assertEquals(1, size.min());
        assertEquals(Integer.MAX_VALUE, size.max());
    }

    private static void assertMembers(Class<? extends Annotation> annotation,
                                      Map<String, Class<?>> expected) {
        Map<String, Class<?>> members = Arrays.stream(annotation.getDeclaredMethods())
            .collect(Collectors.toMap(Method::getName, Method::getReturnType, (a, b) -> a,
                TreeMap::new));
        assertEquals(new TreeMap<>(expected), members, annotation.getSimpleName());
    }
}
