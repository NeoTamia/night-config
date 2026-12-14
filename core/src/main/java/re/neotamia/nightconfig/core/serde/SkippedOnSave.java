package re.neotamia.nightconfig.core.serde;

import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.CommentedConfig;
import re.neotamia.nightconfig.core.UnmodifiableConfig;
import re.neotamia.nightconfig.core.serde.annotations.SerdeConfig;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkip;
import re.neotamia.nightconfig.core.serde.annotations.SerdeSkipSerializingIf;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

/**
 * Reads a key that a conditional serialization skip left out of a config.
 * <p>
 * A field annotated with {@link SerdeSkipSerializingIf} or {@link SerdeSkip} whose conditions are
 * {@code IS_NULL}, {@code IS_EMPTY} or {@code CUSTOM} (directly or through {@link SerdeConfig}) is
 * not written when its condition holds. A missing key therefore proves that the condition held
 * when the config was written, and the value it implies is read in place of the key:
 * <ul>
 * <li>{@code IS_EMPTY}: an empty value of the declared type, built by the deserializer from an
 * empty list (a collection or an array) or an empty config (a map or a config), so the usual
 * instantiation rules apply; an empty string; {@code Optional.empty()}. For a type the
 * deserializer cannot build empty ({@code EnumSet}, {@code EnumMap}, a plain object...), the
 * current value of the field is kept;</li>
 * <li>{@code IS_NULL}, without {@code IS_EMPTY}: {@code null}, for a type that is not primitive
 * (the serializer never skips a primitive as null);</li>
 * <li>{@code CUSTOM}: the current value of the field is kept.</li>
 * </ul>
 * When several conditions apply, {@code IS_EMPTY} wins: an empty value, or the current value when
 * none can be built, is safe for code that does not expect {@code null}. Then {@code IS_NULL},
 * then the current value. A record component has no current value: when the current value would
 * be kept, its missing key fails.
 * <p>
 * A field skipped with {@code ALWAYS} implies no value: its missing key fails as for a field
 * without any skip. The deserialization skips and the defaults for a missing value are applied
 * before, and keep their priority; the defaults for a null or an empty value are not applied to
 * an implied value, since the serializer skips the field before looking at its defaults. A
 * {@link SerdeSkip} predicate is never called with a missing key, see
 * {@link #missingKeySkipPredicate(SerdeSkip...)}.
 */
final class SkippedOnSave {
	/** The value implied by a missing key: keep the current value. */
	private static final Implied KEEP = new Implied(true, null);

	private SkippedOnSave() {}

	/**
	 * What a missing key implies.
	 *
	 * @param keepsCurrentValue whether the field keeps its current value
	 * @param value             the value to read, when the current value is not kept
	 */
	record Implied(boolean keepsCurrentValue, @Nullable Object value) {}

	/**
	 * Returns what the missing key of a field implies.
	 *
	 * @param field the field, or the field of a record component
	 * @param ctx   the deserialization context, used to build the empty values
	 * @return the implied value, or null when the missing key implies nothing and is an error
	 */
	static @Nullable Implied resolve(Field field, DeserializerContext ctx) {
		Set<String> conditions = conditions(field);
		if (conditions.contains(SerdeSkip.SkipIf.ALWAYS.name())) {
			return null;
		}
		if (conditions.contains(SerdeSkip.SkipIf.IS_EMPTY.name())) {
			return emptyValue(field, ctx).map(empty -> new Implied(false, empty)).orElse(KEEP);
		}
		if (conditions.contains(SerdeSkip.SkipIf.IS_NULL.name()) && !field.getType().isPrimitive()) {
			return new Implied(false, null);
		}
		return conditions.contains(SerdeSkip.SkipIf.CUSTOM.name()) ? KEEP : null;
	}

	/**
	 * Returns the deserialization predicate of {@link SerdeSkip} annotations for a missing key. A
	 * missing key is read by {@link #resolve(Field, DeserializerContext)}: the predicates, written
	 * for the values of the field, are not called with it. Only {@code ALWAYS} skips it.
	 *
	 * @param skips the {@link SerdeSkip} annotations of the field
	 * @return a predicate that is true when one of the annotations is {@code ALWAYS}
	 */
	static Predicate<Object> missingKeySkipPredicate(SerdeSkip... skips) {
		for (SerdeSkip skip : skips) {
			if (List.of(skip.value()).contains(SerdeSkip.SkipIf.ALWAYS)) {
				return v -> true;
			}
		}
		return v -> false;
	}

	/**
	 * Explains why a record component without a key cannot be read, when its key was skipped on
	 * save by a condition whose value cannot be rebuilt.
	 *
	 * @param key the config key of the component
	 * @return the explanation
	 */
	static String explainForRecord(String key) {
		return "component `" + key + "` is skipped on save by a condition (CUSTOM, or IS_EMPTY for a"
				+ " type without an empty value) whose value cannot be rebuilt, and a record has no current value"
				+ " to keep";
	}

	/**
	 * Returns the conditions of the skips of a field, by name: {@link SerdeSkip.SkipIf} and
	 * {@link SerdeSkipSerializingIf.SkipSerIf} declare the same conditions under the same names.
	 *
	 * @param field the field, or the field of a record component
	 * @return the names of the conditions that apply
	 */
	private static Set<String> conditions(Field field) {
		Set<String> conditions = new HashSet<>();
		SerdeSkip skip = field.getAnnotation(SerdeSkip.class);
		if (skip != null) {
			addNames(conditions, skip.value());
		}
		SerdeSkipSerializingIf skipSerializing = field.getAnnotation(SerdeSkipSerializingIf.class);
		if (skipSerializing != null) {
			addNames(conditions, skipSerializing.value());
		}
		SerdeConfig config = field.getAnnotation(SerdeConfig.class);
		if (config != null) {
			for (SerdeSkip nested : config.skip()) {
				addNames(conditions, nested.value());
			}
			for (SerdeSkipSerializingIf nested : config.skipSerializingIf()) {
				addNames(conditions, nested.value());
			}
		}
		return conditions;
	}

	private static void addNames(Set<String> conditions, Enum<?>[] values) {
		for (Enum<?> value : values) {
			conditions.add(value.name());
		}
	}

	private static Optional<Object> emptyValue(Field field, DeserializerContext ctx) {
		TypeConstraint type = new TypeConstraint(field.getGenericType());
		Class<?> raw = type.getSatisfyingRawType().orElse(null);
		if (raw == null || raw.isPrimitive()) {
			return Optional.empty();
		}
		if (raw == String.class || raw == CharSequence.class) {
			return Optional.of("");
		}
		if (raw == Optional.class) {
			return Optional.of(Optional.empty());
		}
		try {
			if (Collection.class.isAssignableFrom(raw) || raw.isArray()) {
				return Optional.of(ctx.deserializeValue(new ArrayList<>(0), type));
			}
			if (Map.class.isAssignableFrom(raw) || UnmodifiableConfig.class.isAssignableFrom(raw)) {
				return Optional.of(ctx.deserializeValue(CommentedConfig.inMemory(), type));
			}
		} catch (SerdeException e) {
			// a type the deserializer cannot build (EnumSet, EnumMap, Properties...): keep the value
			return Optional.empty();
		}
		return Optional.empty();
	}
}
