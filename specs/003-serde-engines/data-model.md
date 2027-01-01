# Data model: Gson and Jackson conversion engines

**Spec**: [spec.md](spec.md) · **Contracts**: [contracts/](contracts/)

This feature stores no data. The entities are API types, a derived engine instance and Gradle
modules. The canonical constraints of the fields are here; the tasks cite them
as `Entity.field`.

## 1. Conversion engine: `GsonSerdeEngine`, `JacksonSerdeEngine`

| Field | Type | Constraint |
|---|---|---|
| `GsonSerdeEngine.gson` | `Gson` | derived instance (§ 2), never that of the user; non-null |
| `GsonSerdeEngine.metadata` | `SerdeMetadata` | `SerdeMetadata.of(this)`; non-null |
| `GsonSerdeEngine.keys` | cache `Type` → `TypeKeys` | concurrent; filled on demand (K7); the derived instance is immutable, so the cache does not age |
| `JacksonSerdeEngine.mapper` | `ObjectMapper` (Jackson 3) | derived instance (§ 2); non-null |
| `JacksonSerdeEngine.metadata` | `SerdeMetadata` | `SerdeMetadata.of(this)` |
| `JacksonSerdeEngine.keys` | cache `Type` → `TypeKeys` | concurrent |

- Implements `ConfigSerializer`, `ConfigDeserializer` and `ConfigKeyDescriber`.
- Immutable and safe under concurrent access after `build()`.
- `serdeContext()` returns a fresh `SerdeContext` that uses it in both directions.

## 2. Derived engine instance

| Field | Gson | Jackson | Constraint |
|---|---|---|---|
| `Instance.nulls` | `serializeNulls()` | global inclusion `ALWAYS` | FR-013; an explicit `@JsonInclude` annotation stays |
| `Instance.numbers` | `ExactNumberStrategy` (object and `Number`) + factory `IntegralNumbers` | `ACCEPT_FLOAT_AS_INT` disabled + module `ExactNumbers` (`Byte` written by `writeTree(new POJONode(...))`, read in its range; `Short` already kept) | FR-014 |
| `Instance.enums` | factory `StrictEnums` | default (strict), by `name()` (`*_ENUMS_USING_TO_STRING` disabled) | FR-015 |
| `Instance.order` | no change (already the order of the default engine) | module `DeclarationOrder` (`orderProperties`) | FR-016; explicit order respected |
| `Instance.construction` | `disableJdkUnsafe()` | default | FR-017 (gap E1, decided): without a usable no-argument constructor, an `InstanceCreator` is required with Gson |
| `Instance.naming` | `GsonNamingBridge.of(s)` if requested | `JacksonNamingBridge.of(s)` if requested | FR-042; explicit rename takes precedence |
| `Instance.rest` | taken over from the supplied instance | taken over | FR-004: no other change |

Rule: the derivation happens once, in `build()`; the supplied instance is never modified.

## 3. Key description of a type: `TypeKeys`

| Variant | Fields | Constraint |
|---|---|---|
| `TypeKeys.Section` | `type`, `entries : List<KeyEntry>` | unmodifiable list, write order (K1), may be empty |
| `TypeKeys.EnumConstants` | `type`, `writtenNames : Map<Enum<?>, String>` | one entry per constant, ordinal order; name = what the engine writes |
| `TypeKeys.Value` | `type`, `reason : SCALAR / COLLECTION / MAP / ADAPTER` | `ADAPTER` for a type taken by an adapter, a serializer or a module of the instance |

"Not available" is not a variant: it is `Optional.empty()` of `ConfigKeyDescriber.of` and of
`SerdeContext.keyDescriber()` (FR-025).

## 4. Entry of a section: `KeyEntry`

| Field | Type | Constraint |
|---|---|---|
| `KeyEntry.javaName` | `String` | name of the field, the property or the component |
| `KeyEntry.kind` | `FIELD / PROPERTY / RECORD_COMPONENT` | `PROPERTY` only for Jackson |
| `KeyEntry.key` | `String` | written key; non-empty |
| `KeyEntry.alternateKeys` | `List<String>` | names accepted on read in addition to `key`; without duplicate nor `key` |
| `KeyEntry.valueType` | `Type` | declared type, generic parameters included |
| `KeyEntry.writeSkip` | `NEVER / CONDITIONAL / ALWAYS` | `CONDITIONAL` = according to the value; the key stays declared |
| `KeyEntry.readSkip` | `NEVER / CONDITIONAL / ALWAYS` | same on read |
| `KeyEntry.field` | `Field` or `null` | `null` only for a Jackson property without field |

## 5. Metadata layer: `SerdeMetadata`, `WritePlan`, `ReadPlan`

| Field | Type | Constraint |
|---|---|---|
| `SerdeMetadata.describer` | `ConfigKeyDescriber` | non-null; only source of the sections, fields and keys |
| `WritePlan.replacements` | path → Java value (may be `null`) | one entry per field for which a `SERIALIZING` default value applies (M2) |
| `WritePlan.comments` | path → text | one entry per commented field that will be written (M1) |
| `ReadPlan.omitted` | path → applicable `@SerdeDefault` annotation | one entry per field for which a `DESERIALIZING` default value applies; never under a record (M5) |
| `ReadPlan.asserted` | paths of the fields to check | phase `DESERIALIZING` or `BOTH` (M3) |

Life cycle: a plan is created for one conversion, used by the engine during this conversion,
then abandoned. It is not shared between threads.

## 6. Error path

| Field | Type | Constraint |
|---|---|---|
| `SerdeException.configPath` | `List<Object>` | unmodifiable; elements `String` (key) or `Integer` (index); empty if unknown (P1, P2) |

## 7. Naming bridge

| Field | Type | Constraint |
|---|---|---|
| `GsonNamingBridge.strategy` | `NamingStrategy` | applied to the Java name of any field, `@SerdeConfig` included (E4); `@SerializedName` takes precedence |
| `JacksonNamingBridge.strategy` | `NamingStrategy` | applied to the implicit name of the property; `@JsonProperty` with a name takes precedence |

## 8. Gradle modules

| Module | Published | Dependencies | Constraint |
|---|---|---|---|
| `serde-gson` | yes | `api(:core)`, `compileOnly(gson 2.10.1)` | Gson absent from the POM and the Gradle metadata (FR-003); suites `test` (2.10.1) and `gsonUpperBound` (2.15.0), `check` depends on both; no reference to `com.google.gson.internal` (R18) |
| `serde-jackson` | yes | `api(:core)`, `api(jackson-databind 3.3.0)` | - |
| `test-serde` | no | `api` of `core`, `json`, `toml`, `yaml`, `hocon`, JUnit API | models and abstract suites (R17) |
