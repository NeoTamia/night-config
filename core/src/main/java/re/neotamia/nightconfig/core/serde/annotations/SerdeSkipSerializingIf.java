package re.neotamia.nightconfig.core.serde.annotations;

import java.lang.annotation.*;

/**
 * Don't serialize the annotated field if some condition is true.
 *
 * <h2>Example: skipping null fields</h2>
 *
 * <pre><code>
 * class MyObject {
 *     {@code @SerdeSkipSerializingIf(SkipSerIf.IS_NULL)}
 *     String name;
 * }
 * </code></pre>
 *
 * <h2>Example: skipping empty lists</h2>
 *
 * <pre><code>
 * class MyObject {
 *     {@code @SerdeSkipSerializingIf(SkipSerIf.IS_EMPTY)}
 *     {@code List<String>} servers;
 * }
 * </code></pre>
 *
 * <h2>Advanced example: skipping a field based on a custom condition</h2>
 *
 * <pre><code>
 * class MyObject {
 *     {@code @SerdeSkipSerializingIf(value = SkipSerIf.CUSTOM, customCheck="skipName")}
 *     String name;
 *
 *     private boolean skipName(String name) {
 *         return name == null || name.equals("skip me");
 *     }
 * }
 * </code></pre>
 *
 * <h2>Advanced example: skipping a field based on a custom condition defined
 * in another class</h2>
 *
 * <pre><code>
 * class MyObject {
 *     {@code @SerdeSkipSerializingIf(value = SkipSerIf.CUSTOM, customClass=SkipChecker.class, customCheck="skipName")}
 *     String name;
 *
 *     {@code @SerdeSkipSerializingIf(value = SkipSerIf.CUSTOM, customClass=SkipChecker.class, customCheck="skipId")}
 *     int id;
 * }
 *
 * class SkipChecker {
 *     // The predicate can be defined by a `Predicate` field too!
 *     static final {@code Predicate<String> skipName = name -> name == null || name.equals("skip me")};
 *
 *     // Note that skip predicates defined in another class must be static.
 *     static boolean skipId(int id) {
 *         return id == -1; // skip if id is -1
 *     }
 * }
 * </code></pre>
 *
 * <h2>Reading a skipped key</h2>
 * A key missing from the config means that the condition held when the config was written. With
 * the default deserializer, the field is then read as the value its condition implies, so that a
 * config is read back as it was written:
 * <ul>
 * <li>{@code IS_EMPTY}: an empty value of the declared type (an empty collection, map, array,
 * config, string or {@code Optional}); for a type the deserializer cannot build empty
 * ({@code EnumSet}, {@code EnumMap}, a plain object...), the field keeps its current value;</li>
 * <li>{@code IS_NULL}: {@code null}; a primitive is never skipped as null, so its missing key still
 * fails;</li>
 * <li>{@code CUSTOM}: the field keeps its current value.</li>
 * </ul>
 * With several conditions, {@code IS_EMPTY} wins (an empty value, or the current value when none
 * can be built), then {@code IS_NULL}, then keeping the current value. A record component has no
 * current value: when the current value would be kept, its missing key fails with an explicit
 * error. {@code ALWAYS} implies nothing: the missing key fails as for a field without any skip.
 * <p>
 * A {@link SerdeDefault} for {@code IS_MISSING} and a {@link SerdeSkipDeserializingIf} are applied
 * first and keep their priority. A {@link SerdeDefault} for {@code IS_NULL} or {@code IS_EMPTY} is
 * not applied to an implied value: the serializer skips the field before looking at its defaults,
 * so the implied value is the one that was skipped. The same rules apply to {@link SerdeSkip} and
 * to the skips of {@link SerdeConfig}; a {@code CUSTOM} {@link SerdeSkip} predicate is never
 * called with a missing key.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface SerdeSkipSerializingIf {
	/**
	 * The type of skip predicate: either a predefined condition, or {@code CUSTOM}.
	 * <p>
	 * If set to {@code CUSTOM}, you must provide the {@link #customCheck()}
	 * parameter, and you may provide the {@link #customClass()} parameter.
	 */
	SkipSerIf[] value() default { SkipSerIf.ALWAYS };

	/**
	 * The class where to find the custom skip predicate.
	 * <p>
	 * By default, it is set to {@code Object.class}, which is treated as a special
	 * value.
	 * It means that the actual class to use is the one of the object that is
	 * currently being (de)serialized.
	 *
	 * @see #customCheck()
	 * @return the class that defines the skip predicate
	 */
	Class<?> customClass() default Object.class;

	/**
	 * The name of the field or method that defines the predicate to apply
	 * in order to test whether the field that we are serializing should
	 * be skipped. The predicate is applied on the field's value.
	 *
	 * <strong>Constraints on methods</strong>
	 * The predicate method must take exactly one parameter of type {@code T}, where
	 * {@code T} is the type of the field to serialize.
	 * If {@link #customClass()} is set to its non-default value, the method must be
	 * static.
	 *
	 * <strong>Constraints on fields</strong>
	 * The predicate field must be of type {@code java.util.function.Predicate<T>},
	 * where {@code T} is the type of the field to serialize.
	 * In most cases, the predicate field should be declared with the
	 * {@code transient} keyword, to prevent it from being (de)serialized.
	 *
	 * @return the name of the skip predicate
	 * @see java.util.function.Predicate
	 */
	String customCheck() default "";

	/**
	 * A condition that defines when to skip the field during serialization.
	 * <p>
	 * The field is skipped if the condition is true.
	 */
    enum SkipSerIf {
        /**
         * Always skip the field.
         */
        ALWAYS,
		/**
		 * Skip the field if it's null.
		 */
		IS_NULL,
		/**
		 * Skip the field if it's empty.
		 * <p>
		 * Determining whether an object is "empty" or not is done in a "logical" way
		 * for common Java objects.
		 * For instance, a {@code CharSequence} is empty is its {@code length()} is
		 * zero, a {@code Collection} is empty if calling {@code isEmpty()} returns
		 * true, etc.
		 *
		 * As a last-resort try to implement the "is empty" check, reflection is used to
		 * find and call the method {@code boolean isEmpty()} on the value.
		 */
		IS_EMPTY,
		/**
		 * Skip the field if its value satisfies a custom condition,
		 * defined by {@link SerdeSkipSerializingIf#customCheck()}.
		 */
		CUSTOM,
	}
}
