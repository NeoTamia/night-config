package re.neotamia.nightconfig.core.serde;

import java.lang.reflect.Type;
import java.util.Collection;
import java.util.Map;
import java.util.function.Supplier;

import org.jetbrains.annotations.NotNull;
import re.neotamia.nightconfig.core.Config;
import re.neotamia.nightconfig.core.UnmodifiableConfig;

/**
 * Deserializes configs ({@link UnmodifiableConfig}, {@link Config}, etc.) to
 * Java objects.
 *
 * <h2>Example</h2>
 *
 * Given a class like this:
 * 
 * <pre>
 * <code>
 * class Position {
 *     private final int x, y, z;
 *
 *     public Position(int x, int y, int z) {
 *         this.x=x; this.y=y; this.z=z;
 *     }
 * }
 * </code>
 * </pre>
 *
 * And a configuration like this:
 * 
 * <pre>
 * <code>
 * Config conf = Config.inMemory();
 * conf.set("x", 12);
 * conf.set("y", -20);
 * conf.set("z", 42);
 * </code>
 * </pre>
 *
 * You can deserialize the Config to an instance of Position with:
 * 
 * <pre>
 * <code>
 * Position deserialized = new ObjectDeserializer.standard().deserializeFields(conf, Position::new);
 * // result: Position(12, -20, 42)
 * </code>
 * </pre>
 *
 * <p>
 * Use {@link #builder()} or {@link #blankBuilder()} to precisely configure
 * the deserialization process.
 */
public final class ObjectDeserializer extends AbstractObjectDeserializer
		implements ConfigDeserializer {
	// This is the Java 8 version of ObjectDeserializer.
	// Remember to make this version in sync with the version for Java 17+ (methods
	// and comments).

	/**
	 * Creates a new {@link ObjectDeserializerBuilder} with some standard
	 * deserializers already registered.
	 *
	 * @return a new builder
	 */
	public static ObjectDeserializerBuilder builder() {
		return new ObjectDeserializerBuilder(true);
	}

	/**
	 * Creates a new {@link ObjectDeserializerBuilder} without the standard
	 * deserializers already registered.
	 *
	 * @return a new builder
	 */
	public static ObjectDeserializerBuilder blankBuilder() {
		return new ObjectDeserializerBuilder(false);
	}

	/**
	 * Creates a new {@link ObjectDeserializer} with the standard deserializers.
	 * <p>
	 * This is equivalent to {@code ObjectDeserializer.builder().build()}.
	 */
	public static ObjectDeserializer standard() {
		return builder().build();
	}

	ObjectDeserializer(ObjectDeserializerBuilder builder) {
		super(builder);
	}

	// NOTE: it would make no sense to provide a method deserialize(Object) ->
	// Object, because
	// the trivial deserialization can always be applied when there is no constraint
	// on the result.
	// ObjectSerializer.serialize does exist, however, because there is a constraint
	// on the type of
	// values that the configuration can contain, through its ConfigFormat.

	/**
	 * Deserializes a value into an instance of the collection {@code C<V>}.
	 *
	 * @param <C>             type of the collection
	 * @param <V>             type of the values in the collection
	 * @param configValue     config value to deserialize
	 * @param collectionClass class of the collection
	 * @param valueClass      class of the values in the collection
	 * @return the deserialized collection
	 */
	public <C extends Collection<V>, V> C deserializeToCollection(Object configValue, Class<C> collectionClass, Class<V> valueClass) {
		return ConstraintCheck.read(this, new TypeConstraint.ManuallyParameterized(collectionClass, valueClass), configValue, () -> super.deserializeToCollection(configValue, collectionClass, valueClass));
	}

	/**
	 * Deserializes a value into an instance of the map {@code M<String, V>}.
	 *
	 * @param <M>         type of the map
	 * @param <V>         type of the values in the map
	 * @param configValue config value to deserialize
	 * @param mapClass    class of the map
	 * @param valueClass  class of the values in the collection
	 * @return the deserialized map
	 */
	public <M extends Map<String, V>, V> M deserializeToMap(Object configValue, Class<M> mapClass, Class<V> valueClass) {
		return ConstraintCheck.read(this, new TypeConstraint.ManuallyParameterized(mapClass, String.class, valueClass), configValue, () -> super.deserializeToMap(configValue, mapClass, valueClass));
	}

	/**
	 * Deserializes a {@code Config} as an object by transforming the config entries
	 * into fields.
	 * The fields of the {@code destination} are modified through reflection.
	 *
	 * @param source      config to deserialize
	 * @param destination object to store the result in
	 */
	public void deserializeFields(UnmodifiableConfig source, Object destination) {
		ConstraintCheck.readInto(this, destination, source, () -> super.deserializeFields(source, destination));
	}

	/**
	 * Deserializes a {@code Config} as an object of type {@code R} by transforming
	 * the config entries
	 * into fields. A new instance of the object is created, and its fields are
	 * modified through reflection.
	 *
	 * @param <R>                 type of the resulting object
	 * @param source              config to deserialize
	 * @param destinationSupplier supplier of the resulting object
	 * @return the deserialized object
	 */
	public <R> R deserializeFields(UnmodifiableConfig source, Supplier<? extends R> destinationSupplier) {
		return super.deserializeFields(source, destinationSupplier);
	}

	/**
	 * Deserializes a {@code Config} to a record of type {@code R} by transforming
	 * the config entries
	 * into record's components.
	 *
	 * @param <R>         type of the record
	 * @param source      config to deserialize
	 * @param recordClass class of the record
	 * @return a new, deserialized record
	 */
	@SuppressWarnings("unchecked")
	public <R extends Record> R deserializeToRecord(UnmodifiableConfig source, Class<R> recordClass) {
		if (!recordClass.isRecord()) {
			throw new IllegalArgumentException("Argument recordClass = " + recordClass
					+ " is not the class of a record! Please don't silence errors about incompatible types :)");
		}
		DeserializerContext ctx = new DeserializerContext(this);
		TypeConstraint t = new TypeConstraint(recordClass);
		return (R) ConstraintCheck.read(this, recordClass, source, () -> ctx.deserializeValue(source, t));
	}

	/**
	 * Deserializes a config value into a new object of the given type, generic parameters included.
	 * <p>
	 * This is the reading side of {@link ConfigDeserializer}: the value can be an
	 * {@link UnmodifiableConfig} (a section), a {@code List}, or a plain value.
	 *
	 * @param <T>         the target type
	 * @param configValue config value to deserialize, never null
	 * @param targetType  the full target type, for example {@code List<ResourceLocation>}
	 * @return the new object, assignable to {@code targetType}
	 */
	@SuppressWarnings("unchecked")
	public <T> T deserialize(Object configValue, Type targetType) {
		return (T) ConstraintCheck.read(this, targetType, configValue, () -> new DeserializerContext(this).deserializeValue(configValue, new TypeConstraint(targetType)));
	}

	/**
	 * Adds a {@link ValueDeserializer} that will be used to deserialize config
	 * values
	 * of type {@code valueClass} to objects of type {@code resultClass}.
	 *
	 * @param <V>          type of the config values to deserialize
	 * @param <R>          resulting type of the deserialization
	 * @param valueClass   class of the config values to deserialize
	 * @param resultClass  class of the deserialization result
	 * @param deserializer deserializer to register
	 */
	public <V, R> void registerDeserializerForClass(Class<V> valueClass, Class<R> resultClass,
			ValueDeserializer<? super V, ? extends R> deserializer) {
		super.registerDeserializerForClass(valueClass, resultClass, deserializer);
	}

	/**
	 * Adds a {@link ValueDeserializerProvider} that provides
	 * {@link ValueDeserializer} to
	 * deserialize config values.
	 *
	 * @param <V>      type of the config values to deserialize
	 * @param <R>      resulting type of the deserialization
	 * @param provider provider to register
	 */
	public <V, R> void registerDeserializerProvider(ValueDeserializerProvider<V, R> provider) {
		super.registerDeserializerProvider(provider);
	}

	public void setNamingStrategy(@NotNull NamingStrategy namingStrategy) {
		super.setNamingStrategy(namingStrategy);
	}

	/**
	 * Registers a {@link TypeAdapter} that handles both serialization and
	 * deserialization
	 * for types that match {@link TypeAdapter#canHandle(java.lang.reflect.Type)}.
	 * <p>
	 * This is a convenience method that wraps the TypeAdapter as a
	 * {@link ValueDeserializerProvider}.
	 * The adapter's {@link TypeAdapter#canHandle(java.lang.reflect.Type)} method is
	 * called with
	 * the full {@link java.lang.reflect.Type} (including generic parameters) from
	 * the field declaration.
	 *
	 * @param adapter the type adapter to register
	 * @param <J>     the Java type the adapter handles
	 * @param <C>     the config value type
	 */
	@SuppressWarnings({ "rawtypes", "unchecked" })
	public <J, C> void registerTypeAdapter(@NotNull TypeAdapter<J, C> adapter) {
		if (adapter == null) throw new IllegalArgumentException("adapter must not be null");

		super.registerDeserializerProvider((valueClass, resultType) -> {
			if (adapter.canHandle(resultType.getFullType())) {
				return (ValueDeserializer) adapter;
			}
			return null;
		});
	}
}
