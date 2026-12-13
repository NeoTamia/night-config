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
import java.util.List;
import java.util.Map;
import java.util.Optional;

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
 * instantiation rules apply; an empty string; {@code Optional.empty()};</li>
 * <li>{@code IS_NULL}: {@code null}, for a type that is not primitive (the serializer never skips a
 * primitive as null);</li>
 * <li>{@code IS_EMPTY} for a type without an empty value, or {@code CUSTOM}: the current value of
 * the field is kept. A record component has no current value: its missing key fails.</li>
 * </ul>
 * When several conditions apply, the first one that gives a value wins, in this order:
 * {@code IS_EMPTY}, then {@code IS_NULL}, then the current value. An empty value comes first
 * because it is safe for code that does not expect {@code null}.
 * <p>
 * A field skipped with {@code ALWAYS} implies no value: its missing key fails as for a field
 * without any skip. The deserialization skips and the defaults for a missing value are applied
 * before, and keep their priority.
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
		boolean isNull = false, isEmpty = false, custom = false;
		for (Enum<?> condition : conditions(field)) {
			switch (condition.name()) {
				case "ALWAYS":
					return null;
				case "IS_NULL":
					isNull = true;
					break;
				case "IS_EMPTY":
					isEmpty = true;
					break;
				case "CUSTOM":
					custom = true;
					break;
				default:
					break;
			}
		}
		if (isEmpty) {
			Optional<Object> empty = emptyValue(field, ctx);
			if (empty.isPresent()) {
				return new Implied(false, empty.get());
			}
		}
		if (isNull && !field.getType().isPrimitive()) {
			return new Implied(false, null);
		}
		return isEmpty || custom ? KEEP : null;
	}

	/**
	 * Explains why a record component without a key cannot be read, when its key was skipped on
	 * save by a condition whose value cannot be rebuilt.
	 *
	 * @param field the field of the record component
	 * @param ctx   the deserialization context
	 * @return the explanation, or null when the component has no conditional skip
	 */
	static @Nullable String explainForRecord(Field field, DeserializerContext ctx) {
		Implied implied = resolve(field, ctx);
		if (implied == null || !implied.keepsCurrentValue()) {
			return null;
		}
		return "component `" + field.getName() + "` is skipped on save by a condition (CUSTOM, or IS_EMPTY for a"
				+ " type without an empty value) whose value cannot be rebuilt, and a record has no current value"
				+ " to keep";
	}

	private static List<Enum<?>> conditions(Field field) {
		List<Enum<?>> conditions = new ArrayList<>();
		SerdeSkip skip = field.getAnnotation(SerdeSkip.class);
		if (skip != null) {
			conditions.addAll(List.of(skip.value()));
		}
		SerdeSkipSerializingIf skipSerializing = field.getAnnotation(SerdeSkipSerializingIf.class);
		if (skipSerializing != null) {
			conditions.addAll(List.of(skipSerializing.value()));
		}
		SerdeConfig config = field.getAnnotation(SerdeConfig.class);
		if (config != null) {
			for (SerdeSkip nested : config.skip()) {
				conditions.addAll(List.of(nested.value()));
			}
			for (SerdeSkipSerializingIf nested : config.skipSerializingIf()) {
				conditions.addAll(List.of(nested.value()));
			}
		}
		return conditions;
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
		if (Collection.class.isAssignableFrom(raw) || raw.isArray()) {
			return Optional.of(ctx.deserializeValue(new ArrayList<>(0), type));
		}
		if (Map.class.isAssignableFrom(raw) || UnmodifiableConfig.class.isAssignableFrom(raw)) {
			return Optional.of(ctx.deserializeValue(CommentedConfig.inMemory(), type));
		}
		return Optional.empty();
	}
}
