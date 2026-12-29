# Contract: key access and error path

**Module**: `core` · **Package**: `re.neotamia.nightconfig.core.serde`
**Consumers**: [metadata-layer-api.md](metadata-layer-api.md) (metadata layer), modules
`serde-gson` and `serde-jackson`, NTConfig (`003-serialization-engines`: schema, unknown keys, version
key, migrations)
**Requirements**: FR-012, FR-020 to FR-025 · **Decisions**: [research.md](../research.md) R11, R12, R16

This document is authoritative for the public signatures. The parameter names and the Javadoc may be
refined at implementation; the types, the method names and the behaviors described may not
be, without going back on this contract. All the types are in new files, specific to the
fork, except § 6. The annotations `@NotNull` / `@Nullable` are those of `org.jetbrains.annotations`.

---

## 1. `ConfigKeyDescriber`

```java
package re.neotamia.nightconfig.core.serde;

/**
 * Describes, for a Java type, the keys that an engine writes and reads.
 * Implemented by the engines that offer it (Gson and Jackson modules); the default engine is
 * described by ConfigKeyDescriber.of(...).
 */
public interface ConfigKeyDescriber {

    /**
     * @param type the type to describe, generic parameters included
     * @return how the engine writes values of this type
     * @throws SerdeException if the engine cannot describe the type key by key
     *         (K5: unwrapped or dynamic properties, annotations of the default engine that change
     *         a key on a class converted by another engine)
     */
    @NotNull TypeKeys describe(@NotNull Type type);

    /**
     * The describer of an engine object (a ConfigSerializer or a ConfigDeserializer).
     *
     * @return the engine itself if it implements ConfigKeyDescriber; a describer of the default
     *         engine if engine is an ObjectSerializer or an ObjectDeserializer; empty otherwise
     *         ("not available", FR-025)
     */
    static @NotNull Optional<ConfigKeyDescriber> of(@NotNull Object engine) { … }
}
```

## 2. `TypeKeys`

```java
public sealed interface TypeKeys permits TypeKeys.Section, TypeKeys.EnumConstants, TypeKeys.Value {

    /** The described type. */
    @NotNull Type type();

    /** Written as a section: one entry per field, property or record component, in write order. */
    record Section(@NotNull Type type, @NotNull List<KeyEntry> entries) implements TypeKeys { }

    /** An enum written as a string: the written name of each constant, in ordinal order. */
    record EnumConstants(@NotNull Type type, @NotNull Map<Enum<?>, String> writtenNames)
            implements TypeKeys { }

    /** Written as a single value, not described key by key. */
    record Value(@NotNull Type type, @NotNull Reason reason) implements TypeKeys {
        public enum Reason {
            /** String, boolean, number, character, or any type the format stores as is. */
            SCALAR,
            /** Collection or array: describe the element type to go further. */
            COLLECTION,
            /** Map with string keys: describe the value type to go further. */
            MAP,
            /** Handled by an adapter, serializer or module registered on the engine. */
            ADAPTER
        }
    }
}
```

The records copy their lists and dictionaries (`List.copyOf`, unmodifiable dictionary that
keeps the order) and refuse `null`.

A **dynamic type** (`JsonElement`, `JsonObject`, `Object`) is answered `Value(SCALAR)` by the Gson
describer, which reads as "not described key by key" rather than as "a value the format stores as
is": the engine writes such a value by its runtime class, as a section when the value is an object
or a dictionary, and no description can name its keys before the value exists. An integrator treats
such a type as opaque; the default engine answers `Section` without entry for `Object` (K6), since
it chooses a serializer from the class it is given.

## 3. `KeyEntry`

```java
public record KeyEntry(
        @NotNull String javaName,          // field, property or component name
        @NotNull Kind kind,
        @NotNull String key,               // key written by the engine
        @NotNull List<String> alternateKeys, // other keys accepted on read, in engine order
        @NotNull Type valueType,           // declared type, generic parameters included
        @NotNull Skip writeSkip,
        @NotNull Skip readSkip,
        @Nullable Field field) {           // backing field, null for a Jackson property without one

    public enum Kind { FIELD, PROPERTY, RECORD_COMPONENT }

    public enum Skip {
        /** Never skipped in this direction. */
        NEVER,
        /** Skipped depending on the value (the key stays a declared key). */
        CONDITIONAL,
        /** Always skipped in this direction. */
        ALWAYS
    }
}
```

## 4. `SerdeContext.keyDescriber()` (fork-specific file, addition)

```java
/**
 * The describer of the engine that writes with this context: ConfigKeyDescriber.of(serializer),
 * or else ConfigKeyDescriber.of(deserializer).
 */
public @NotNull Optional<ConfigKeyDescriber> keyDescriber();
```

## 5. Rules

- K1. **Order**: `Section.entries` follows the order in which the engine writes the keys (FR-016,
  FR-023). A `writeSkip = ALWAYS` entry is at the place it would have if it were written.
  A description is a list of keys, so a class with two fields of the same key (a `transient` field
  and a `@SerializedName` field that names it, for example) is described key by key: both entries
  carry the verdicts of the key, although Gson binds only the field its exclusions keep. The
  conversion of the module follows the field Gson binds (`GsonFields.readEntries`); the other entry
  stays listed, and its `readSkip` and `writeSkip` are those of the key, not those of the field
  (limit, documented in the README).
- K2. **Presence**: a `writeSkip = ALWAYS` and `readSkip = ALWAYS` entry is not a key of the
  file; it stays listed so that an integrator knows that the field is skipped. A `CONDITIONAL`
  entry is a declared key (FR-020).
- K3. **Exactness**: for each engine, a test confronts each answer with what the engine actually
  writes and reads (FR-023, SC-004): keys and order, alternate names accepted, skipped fields, opaque
  types written as a single value, written names of the constants.
- K4. **Default engine** (`DefaultKeyDescriber`, package-private):
  - fields of the class then of its superclasses, in the order of `getDeclaredFields()`; without the
    static and synthetic fields; without the `transient` fields if `applyTransientModifier`;
  - key: non-empty `@SerdeConfig.key`, otherwise `@SerdeKey`, otherwise the naming strategy; a
    `@SerdeConfig` with an empty `key` is not a special case (rule of the default engine after the
    prerequisite fix, gap E4);
  - `alternateKeys` empty;
  - `@SerdeSkip(ALWAYS)` → `ALWAYS` in both directions; another condition → `CONDITIONAL`;
    `@SerdeSkipSerializingIf` / `@SerdeSkipDeserializingIf` (and the `skip…` members of
    `@SerdeConfig`) → `ALWAYS` or `CONDITIONAL` in their direction;
  - `Section` if no registered provider, no class serializer and no type adapter handles the type
    (lookup by the package-private method
    `ObjectSerializer.findValueSerializerForClass(Class<?>, SerializerContext)`, the only addition to
    `ObjectSerializer.java`, research R12), and the default provider would choose `FieldsToConfigSerializer`
    for the `InMemoryFormat.defaultInstance()` format; enum without a dedicated serializer →
    `EnumConstants` with `name()`; `Collection`, array, `Iterable` → `COLLECTION`; `Map` → `MAP`;
    type handled by a provider or an adapter registered by the user → `ADAPTER`; other →
    `SCALAR`;
  - records: one `KeyEntry` per component, `kind = RECORD_COMPONENT`, key resolved like a field.
- K5. **Errors**: `describe` raises `SerdeException` (never `null`, never a partial
  description) for `@JsonUnwrapped`, an any-getter or an any-setter (FR-024), for a class that the
  Gson describer cannot instantiate for its probe (research R12: no usable constructor, or a
  constructor that refuses the default values), and, with Gson or
  Jackson, for an annotation of the default engine that changes a key or the presence of a field
  (FR-019, table of [engine-modules.md § 4](engine-modules.md)). The message names the class, the
  member and the equivalent of the engine, or says that there is none. `getConfigPath()` is `[key]`, the
  key the engine gives to the member in question (relative to the described type); the metadata layer
  prefixes it with the path of the section (M9), which gives the complete path required by SC-003.
- K6. **Not available**: `ConfigKeyDescriber.of` and `SerdeContext.keyDescriber()` return
  `Optional.empty()` for an external engine that does not implement the interface; a class without field
  gives `Section` with an empty list (FR-025).
- K7. **Cache**: the describers of Gson and of Jackson compute one description per `Type` a
  single time (their derived instance is immutable). The describer of the default engine caches
  **nothing**, neither from one `describe` call to the next, nor from one
  `SerdeContext.keyDescriber()` call to the next: `ObjectSerializer` stays modifiable
  (`setNamingStrategy`, `registerTypeAdapter`) and each answer reflects its current state. All the
  describers are safe under concurrent access.

## 6. Error path (upstream files, minimal change)

| Class | Addition | Visibility |
|---|---|---|
| `SerdeException` | constructor `SerdeException(String message, Throwable cause, List<?> configPath)` | `public` |
| `SerdeException` | `@NotNull List<Object> getConfigPath()` | `public` |
| `SerdeAssertException` | constructor `SerdeAssertException(String message, List<?> configPath)` | package-private |

- P1. `getConfigPath()` returns an unmodifiable list of `String` (configuration key) and
  `Integer` (list index), from the root to the value in question; empty if the path is unknown,
  which remains the case of all the errors of the default engine.
- P2. The constructor refuses an element that is neither `String` nor `Integer`
  (`IllegalArgumentException`) and copies the list.
- P3. The existing constructors do not change; `SerdeAssertException` stays `final`.
- P4. The Gson and Jackson modules fill the path for every conversion error (FR-012); the
  metadata layer fills it for the assertion errors that it raises.

## 7. Verification

- japicmp against the last release: no break (R16).
- `DefaultKeyDescriberTest` (core): K1, K2, K4, K6, K7 on models of the default engine (including
  a context that mixes default engine and external engine), and K3 against the real output of
  `ObjectSerializer`.
- Shared conformance (`test-serde`) extended by Gson and Jackson: K1 to K3, K5.
- `SerdeExceptionPathTest` (core): P1 to P3.
