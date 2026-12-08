package re.neotamia.nightconfig.core.serde;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import re.neotamia.nightconfig.core.NullObject;
import re.neotamia.nightconfig.core.UnmodifiableConfig;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Deserialize a {@code Config} to the fields of a Plain-Old-Java-Object (POJO).
 */
final class ConfigToPojoDeserializer implements ValueDeserializer<UnmodifiableConfig, Object> {

	@Override
	public @NotNull Object deserialize(@NotNull UnmodifiableConfig value, @Nullable TypeConstraint resultType, @NotNull DeserializerContext ctx) {
		if (resultType == null) {
			// no constraint, we don't know the type of the POJO!
			// Assume the easiest result: return the value as is
			return value;
		} else {
            Class<?> cls = resultType.getSatisfyingRawType().orElseThrow(() -> new SerdeException("Could not find a concrete type that can satisfy the constraint " + resultType));

			if (cls.isRecord()) return deserializeToRecord(value, cls, ctx);
			return deserializeToNormalClass(value, cls, ctx);
		}
	}

	private Object deserializeToNormalClass(UnmodifiableConfig value, Class<?> cls, DeserializerContext ctx) {
		Object instance;
		try {
			Constructor<?> constructor = cls.getDeclaredConstructor();
			if (!Modifier.isPublic(constructor.getModifiers())) {
				constructor.setAccessible(true);
			}
			instance = constructor.newInstance();
		} catch (Exception e) {
			throw new SerdeException("Failed to create an instance of " + cls, e);
		}
		ctx.deserializeFields(value, instance);
		return instance;
	}

	private Object deserializeToRecord(UnmodifiableConfig value, Class<?> objectClass,
			DeserializerContext ctx) {
		var components = objectClass.getRecordComponents();
		var constructor = getCanonicalRecordConstructor(objectClass, components);
		var componentFields = new Field[components.length];
		var componentKeys = new String[components.length];
		var componentValues = new Object[components.length];
		for (int i = 0; i < components.length; i++) {
			Field field;
			try {
				field = objectClass.getDeclaredField(components[i].getName());
			} catch (NoSuchFieldException e) {
				throw new SerdeException(
						"Failed to get declared field " + components[i].getName()
							+ " of record " + objectClass, e);
			}
			componentFields[i] = field;
			componentKeys[i] = ctx.configKey(field);
		}
		for (int i = 0; i < components.length; i++) {
			Object configValue = value.getRaw(Collections.singletonList(componentKeys[i]));
			if (configValue == null) {
				// missing component!
				// find all the missing components to emit a more helpful error message
				List<String> missingComponents = Arrays.stream(componentKeys)
						.filter(c -> !value.contains(Collections.singletonList(c))).collect(Collectors.toList());
				var missingComponentsStr = String.join(", ", missingComponents);
				throw new SerdeException("Could not deserialize this configuration to a record of type " + objectClass
						+ " because the following components (entries) are missing: " + missingComponentsStr);
			}
			if (configValue == NullObject.NULL_OBJECT) {
				// component of value null
				configValue = null;
			}

			// deserialize
			TypeConstraint resultType = new TypeConstraint(componentFields[i].getGenericType());
			componentValues[i] = ctx.deserializeValue(configValue, resultType);
		}
		try {
			return constructor.newInstance(componentValues);
		} catch (Exception e) {
			throw new SerdeException("Failed to create an instance of record " + objectClass, e);
		}
	}

	private static Constructor<?> getCanonicalRecordConstructor(Class<?> cls, RecordComponent[] components) {
		Class<?>[] paramTypes = Arrays.stream(components)
			.map(RecordComponent::getType)
			.toArray(Class<?>[]::new);
		try {
			return cls.getDeclaredConstructor(paramTypes);
		} catch (Exception e) {
			throw new SerdeException("Failed to get the canonical constructor of record " + cls, e);
		}
	}
}
