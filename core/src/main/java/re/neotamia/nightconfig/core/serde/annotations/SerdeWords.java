package re.neotamia.nightconfig.core.serde.annotations;

import java.lang.annotation.*;

/**
 * Sets the <em>words</em> of the key to use when serializing/deserializing an element, instead of
 * the key itself, so that each naming strategy builds the key in its own convention.
 * <p>
 * A key set with {@link SerdeKey} or {@link SerdeConfig#key()} is written as is, in every format.
 * This annotation is for the opposite case: the same class is (de)serialized with several naming
 * strategies, and each format must get the key of its own convention. Splitting the words
 * automatically is not always possible ({@code IPv4Address}, {@code OAuth2}, {@code maxHPValue}),
 * and an explicit key would freeze the key to one convention.
 * <p>
 * Example:
 *
 * <pre>
 * <code>
 *class MyObject {
 *    {@code @SerdeWords({"max", "hp", "value"})}
 *    int maxHPValue;
 *
 *    {@code @SerdeWords({"ipv4", "address"})}
 *    String ipv4Address;
 *}
 * </code>
 * </pre>
 *
 * The key of {@code maxHPValue}, per naming strategy:
 *
 * <pre>
 * <code>
 *IDENTITY    -> "maxHpValue"
 *SNAKE_CASE  -> "max_hp_value"
 *KEBAB_CASE  -> "max-hp-value"
 *CAMEL_CASE  -> "maxHpValue"
 *PASCAL_CASE -> "MaxHpValue"
 * </code>
 * </pre>
 *
 * The key of {@code ipv4Address}, per naming strategy:
 *
 * <pre>
 * <code>
 *IDENTITY    -> "ipv4Address"
 *SNAKE_CASE  -> "ipv4_address"
 *KEBAB_CASE  -> "ipv4-address"
 *CAMEL_CASE  -> "ipv4Address"
 *PASCAL_CASE -> "Ipv4Address"
 * </code>
 * </pre>
 *
 * <h2>Precedence</h2>
 * The key of a field is, in order: a non-blank {@link SerdeConfig#key()}, then {@link SerdeKey},
 * then this annotation, then the naming strategy applied to the field name. A field that has both
 * {@code @SerdeKey} and {@code @SerdeWords} therefore uses {@code @SerdeKey}.
 *
 * <h2>Validation</h2>
 * The words are checked when the key is resolved, that is when the field is (de)serialized. The
 * annotation must have at least one word, and every word must be non-empty and contain only letters
 * or digits (by code point, see {@link Character#isLetterOrDigit(int)}). Otherwise a
 * {@link re.neotamia.nightconfig.core.serde.SerdeException} is thrown, naming the class, the field
 * and the offending word.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.FIELD)
public @interface SerdeWords {
	/**
	 * The words of the key, in the order they must appear in it. The words are already split: the
	 * naming strategy joins them in its own convention, without splitting them again.
	 *
	 * @return the words of the key
	 */
	String[] value();
}
