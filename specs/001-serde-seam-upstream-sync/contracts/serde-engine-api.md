# Contract: extension point of the conversion engine

**Module**: `core` · **Package**: `re.neotamia.nightconfig.core.serde` (and `re.neotamia.nightconfig.core` for typed access)
**Main consumer**: [`003-serde-engines`](../../003-serde-engines/spec.md) (Gson then Jackson engines), integrated into NTConfig by its spec `003-serialization-engines`
**Requirements**: FR-001 to FR-009 · **Decisions**: [research.md](../research.md) R1 to R6

This document is authoritative for the public signatures. The parameter names and the Javadoc can be
refined at implementation time; the types, the method names and the described behaviors cannot,
without revisiting this contract.

The `@NotNull` / `@Nullable` annotations are those of `org.jetbrains.annotations`.

---

## 1. `ConfigSerializer` (new, fork-specific file)

```java
package re.neotamia.nightconfig.core.serde;

/**
 * Converts Java objects into configuration values.
 * Implemented by ObjectSerializer (default engine) and by external engines.
 */
public interface ConfigSerializer {

    /**
     * Converts a single value into a value that can be stored in a configuration.
     *
     * @param value          value to convert, may be null
     * @param configSupplier creates the configurations used for nested sections; the format of
     *                       the configurations it returns defines which value types are allowed
     * @return a Config (for sections), a List, or a plain value supported by the configuration
     *         format; null if value is null
     * @throws SerdeException if the value cannot be converted
     */
    @Nullable Object serialize(@Nullable Object value, @NotNull Supplier<? extends Config> configSupplier);

    /**
     * Writes the fields of source into destination, as configuration entries.
     *
     * @throws SerdeException if a field cannot be converted
     */
    void serializeFields(@NotNull Object source, @NotNull Config destination);

    /**
     * Creates a configuration with configSupplier and writes the fields of source into it.
     * Default: serializeFields(source, configSupplier.get()), then returns that configuration.
     */
    default <C extends Config> @NotNull C serializeFields(@NotNull Object source, @NotNull Supplier<C> configSupplier) { … }
}
```

**Rules imposed on the implementations**:
- S1. `serialize` never returns an object specific to the engine, such as a `JsonElement` or a
  `JsonNode`. A section becomes a `Config` created by `configSupplier` (or by `createSubConfig()` on a
  `Config` created that way), a list becomes a `java.util.List`, and a scalar becomes a type accepted
  by `configSupplier.get().configFormat().supportsType(...)`.
- S2. A conversion error throws `SerdeException` (see §4), never the native exception of the engine.
  The native exception can be passed as cause.
- S3. A `null` field is written as `null` (`Config.set` transforms it according to the rules of the
  configuration). The engine does not return its own null marker.

## 2. `ConfigDeserializer` (new, fork-specific file)

```java
package re.neotamia.nightconfig.core.serde;

/**
 * Converts configuration values into Java objects.
 * Implemented by ObjectDeserializer (default engine) and by external engines.
 */
public interface ConfigDeserializer {

    /**
     * Converts a configuration value into a new object of the given type.
     *
     * @param configValue a value as returned by UnmodifiableConfig#get: an UnmodifiableConfig
     *                    (section), a List, or a plain value; never null
     * @param targetType  the full target type, generic parameters included
     *                    (e.g. List<ResourceLocation>)
     * @return the new object, assignable to targetType
     * @throws SerdeException if the value cannot be converted to targetType
     */
    <T> T deserialize(@NotNull Object configValue, @NotNull Type targetType);

    /**
     * Writes the entries of source into the fields of an existing object.
     *
     * @throws SerdeException if an entry cannot be converted
     */
    void deserializeFields(@NotNull UnmodifiableConfig source, @NotNull Object destination);

    /**
     * Creates an object with destinationSupplier and writes the entries of source into it.
     * Default: deserializeFields(source, destinationSupplier.get()), then returns that object.
     */
    default <R> R deserializeFields(@NotNull UnmodifiableConfig source, @NotNull Supplier<? extends R> destinationSupplier) { … }

    /**
     * Converts a section into a new record.
     * Default: throws IllegalArgumentException if recordClass is not a record,
     * otherwise returns deserialize(source, recordClass).
     *
     * @throws SerdeException if the engine cannot build the record; the message names the
     *                        record and the component involved
     */
    default <R extends Record> R deserializeToRecord(@NotNull UnmodifiableConfig source, @NotNull Class<R> recordClass) { … }
}
```

**Rules imposed on the implementations**:
- D1. A conversion error throws `SerdeException`; an unverified assertion throws
  `SerdeAssertException`. An engine that does not handle records throws `SerdeException` with an
  explicit message: no `null`, no partially built object.
- D2. `deserialize` never receives `null`: `SerdeContext` returns `null` itself for an absent value.
- D3. The returned value is assignable to `targetType` (raw type for a parameterized type).

## 3. Default implementations (upstream files, minimal change)

| Class | Change | Compatibility |
|---|---|---|
| `ObjectSerializer` | `implements ConfigSerializer`; no method added (the signatures already exist) | interface addition: compatible |
| `ObjectDeserializer` | `implements ConfigDeserializer`; addition of `public <T> T deserialize(Object configValue, Type targetType)`, which does `new DeserializerContext(this).deserializeValue(configValue, new TypeConstraint(targetType))` | interface and method addition: compatible |

Both classes stay `final`. `deserializeFields(…, Supplier)` and `deserializeToRecord` already exist
with the same signature: they override the default methods.

## 4. Error types

| Class | Before | After |
|---|---|---|
| `SerdeException(String)` | package-private | `public` |
| `SerdeException(String, Throwable)` | package-private | `public` |
| `SerdeAssertException(String)` | package-private | `public` |
| `SerdeAssertException(String, Throwable)` | package-private | `public` |

Nothing else changes: `SerdeException extends RuntimeException`, `SerdeAssertException` stays
`final`.

## 5. `SerdeContext` (fork-specific file)

```java
public class SerdeContext {
    // existing, kept (binary signature unchanged)
    public SerdeContext(@NotNull ObjectSerializer serializer, @NotNull ObjectDeserializer deserializer);
    // new
    public SerdeContext(@NotNull ConfigSerializer serializer, @NotNull ConfigDeserializer deserializer);

    public static Builder builder();                                  // unchanged: builds the default engine

    // existing, kept: return the default engine, IllegalStateException if the engine is external
    public ObjectSerializer getSerializer();
    public ObjectDeserializer getDeserializer();
    // new
    public @NotNull ConfigSerializer getConfigSerializer();
    public @NotNull ConfigDeserializer getConfigDeserializer();

    // existing: IllegalStateException (with nothing modified) if either engine is external
    public <J, C> void registerTypeAdapter(@NotNull TypeAdapter<J, C> adapter);

    // existing, now delegate to the contracts
    public @Nullable Object serialize(@Nullable Object value);                        // serializer.serialize(value, Config::inMemory)
    public <T> @Nullable T deserialize(@Nullable Object rawValue, @NotNull Class<T> type);
    // new
    public <T> @Nullable T deserialize(@Nullable Object rawValue, @NotNull Type type);
}
```

Behaviors:
- C1. A `null` input to `serialize` or `deserialize` returns `null` without calling the engine
  (current behavior).
- C2. The `IllegalStateException` message names the class of the external engine and the accessor to
  use (`getConfigSerializer()` / `getConfigDeserializer()`), or, for `registerTypeAdapter`, states that
  the adapters are registered in the external engine itself.
- C3. An external engine and the default engine can be combined, for example writing with the default
  and reading with Gson. The concrete accessors then only work for the default side.

## 6. Typed access (`UnmodifiableConfig`, fork-specific block)

Existing and unchanged: `getTyped(String, Class<T>)`, `getTyped(List<String>, Class<T>)`,
`getTypedOrElse(String, Class<T>, T)`, `getTypedOrElse(List<String>, Class<T>, T)`,
`Config.setTyped(String, Object)`, `Config.setTyped(List<String>, Object)`.

New (default methods):

```java
default <T> @Nullable T getTyped(@NotNull String path, @NotNull Type type);
default <T> @Nullable T getTyped(@NotNull List<String> path, @NotNull Type type);
default <T> @NotNull T getTypedOrElse(@NotNull String path, @NotNull Type type, @NotNull T defaultValue);
default <T> @NotNull T getTypedOrElse(@NotNull List<String> path, @NotNull Type type, @NotNull T defaultValue);
```

- T1. Without an attached `SerdeContext`: `IllegalStateException` (same message as the existing
  variants).
- T2. Call chain: `getTyped(path, type)`, then `get(path)`, then
  `getSerdeContext().deserialize(raw, type)`, then `ConfigDeserializer.deserialize(raw, type)`.
  `setTyped(path, v)` calls `getSerdeContext().serialize(v)`, then
  `ConfigSerializer.serialize(v, Config::inMemory)`, then `set(path, …)`.
- T3. With a `Foo.class` argument, the `Class<T>` overload remains chosen: no existing call changes
  target.

## 7. What the contracts do not expose (FR-006)

Neither `ValueSerializer`, nor `ValueDeserializer`, nor their suppliers, nor `TypeAdapter`, nor
`NamingStrategy`, nor `SerializerContext`, nor `DeserializerContext`, nor `TypeConstraint`, nor the
constructors (builders). An external engine is configured with its own means, for example
`GsonBuilder` or `ObjectMapper`.

## 8. Verification

- japicmp against the latest published release (§ R6): no binary or source break.
- Contract test in `core/src/test`: a minimal engine written for the test, without any internal class
  of the default engine, is plugged into a `SerdeContext`. It checks that `setTyped` then
  `getTyped(Class)` and `getTyped(Type)` go through it (US1, scenarios 1 and 5), that a `SerdeException`
  created by it comes back unchanged (scenario 4), and that `registerTypeAdapter` and `getSerializer()`
  throw `IllegalStateException`.
