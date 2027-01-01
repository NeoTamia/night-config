# Contract: `serde-gson` and `serde-jackson` modules

**Modules**: `serde-gson` (package `re.neotamia.nightconfig.serde.gson`), `serde-jackson` (package
`re.neotamia.nightconfig.serde.jackson`)
**Requirements**: FR-001 to FR-005, FR-010 to FR-019, FR-024, FR-030, FR-042 · **Decisions**:
[research.md](../research.md) R2 to R11, R14, R15

This document is authoritative for the public signatures (same reservations as
[key-access-api.md](key-access-api.md)). The rules S1 to S3 and D1 to D3 of
[serde-engine-api.md](../../001-serde-seam-upstream-sync/contracts/serde-engine-api.md) apply.

---

## 1. Artifacts and dependencies

| Module | Artifact | Engine dependency | Module name (manifest) |
|---|---|---|---|
| `serde-gson` | `re.neotamia.night-config:serde-gson` | `compileOnly` Gson **2.10.1**; tested against 2.10.1 and **2.15.0**; never published as a dependency | `re.neotamia.nightconfig.serde.gson` |
| `serde-jackson` | `re.neotamia.night-config:serde-jackson` | `api` `tools.jackson.core:jackson-databind` **3.3.0** (annotations `com.fasterxml.jackson.core:jackson-annotations` 2.23, transitive) | `re.neotamia.nightconfig.serde.jackson` |

Both depend on `core` in `api`. No other module depends on them (FR-002, SC-002).

## 2. `serde-gson`

```java
package re.neotamia.nightconfig.serde.gson;

/** A conversion engine backed by a Gson instance configured by the developer. */
public final class GsonSerdeEngine implements ConfigSerializer, ConfigDeserializer, ConfigKeyDescriber {

    /** An engine for this Gson instance, without naming bridge. */
    public static @NotNull GsonSerdeEngine of(@NotNull Gson gson);

    public static @NotNull Builder builder(@NotNull Gson gson);

    /** A new SerdeContext that reads and writes with this engine (new SerdeContext(this, this)). */
    public @NotNull SerdeContext serdeContext();

    // ConfigSerializer: serialize(Object, Supplier<? extends Config>), serializeFields(Object, Config)
    // ConfigDeserializer: deserialize(Object, Type), deserializeFields(UnmodifiableConfig, Object),
    //                     deserializeToRecord(UnmodifiableConfig, Class) (overridden: metadata, path)
    // ConfigKeyDescriber: describe(Type)

    public static final class Builder {
        /** Applies a naming strategy of the fork to the Gson instance (FR-042). */
        public @NotNull Builder namingStrategy(@NotNull NamingStrategy strategy);
        public @NotNull GsonSerdeEngine build();
    }
}

/** Bridges a NamingStrategy of the fork to Gson. */
public final class GsonNamingBridge {
    public static @NotNull FieldNamingStrategy of(@NotNull NamingStrategy strategy);
}
```

Rules:
- G1. **Derived instance**: the supplied instance is never modified. The engine derives one by
  `gson.newBuilder()` with exactly the changes of research R10 (nulls, numbers, strict
  enums, `disableJdkUnsafe()`, naming bridge on request). The output options (indentation,
  HTML escaping) stay without effect: the text is written by the format of the fork.
- G2. **Conversion**: through the `JsonElement` tree (R4). A written configuration contains only
  `Config` of the received supplier, `ArrayList` and scalars accepted by the format (S1);
  otherwise `SerdeException` at the path.
- G3. **Numbers**: an integer keeps the Java type written (`Integer`, `Long`, `Short`, `Byte`), a
  decimal stays `Float` or `Double`; `BigInteger` and `BigDecimal` are written as text, like the
  default engine (R4); an untyped target receives exactly the number of the configuration; a
  lossy conversion towards an integer is refused (R5).
- G4. **Existing object**: `deserializeFields` fills `destination`; only the fields whose key
  is present change (R8). Destination type handled by an adapter → `SerdeException`.
- G5. **Records**: `deserialize(config, RecordClass)` and `deserializeToRecord` build the record
  through Gson (canonical), missing components at their Java default value, like Gson.
- G6. **Errors**: every exception raised during the conversion (except a `SerdeException`, which
  surfaces as is) becomes a `SerdeException` whose cause is the original exception and whose
  `getConfigPath()` is the path found by the diagnostic pass (R11). Cases covered: type not
  constructible (interface, abstract class, class without a no-argument constructor nor
  `InstanceCreator`), value of a wrong type, unknown constant (message: accepted names), value
  of configuration without a JSON representation (native date…). A dictionary with non-textual keys
  is not an error: its keys are written as text (`String.valueOf`) and read back (gap E13).
- G7. **Metadata**: `serialize`, `serializeFields`, `deserialize`, `deserializeFields` and
  `deserializeToRecord` follow the protocol of [metadata-layer-api.md § 4](metadata-layer-api.md),
  with `SerdeMetadata.of(...)` over the describer of the engine. The refusals of FR-019 (§ 4) are
  surfaced by every conversion; for the other refusals of the describer (K5: a class the probe
  cannot instantiate, a constructor that refuses the default values, an adapter Gson cannot
  build), the layer walks the section of the fields Gson binds, observed in each direction without
  instance (rule M9): a bound field that carries an annotation of the fork is refused (FR-019 with
  its equivalent, a metadata annotation with the reason of the describer), a field with its own
  `@JsonAdapter` and a type with an adapter are not walked, and the values of the other fields are
  walked like those of any section. The conversion keeps the error and the path of Gson (SC-003,
  SC-006). Known gap: the metadata of such a class itself cannot be applied, so the class converts
  only if the fields Gson binds carry none. `describe` itself still raises (K5).
- G8. **Key access**: `describe` follows research R12 (probe: write of a fresh instance,
  skips observed on read); it raises the errors of § 4 (FR-019) and a `SerdeException` for
  a class the probe cannot instantiate (limits of R12).
- G9. **Naming bridge**: `translateName(field)` returns `strategy.transformName(field.getName())`,
  for any field, `@SerdeConfig` included (gap E4, fixed rule of the default engine);
  `@SerializedName` wins (rule of Gson).
- G10. **JPMS**: no symbolic reference to `com.google.gson.internal.*` (package not exported by
  the Gson module; research R18), in the main code as in the tests.

## 3. `serde-jackson`

```java
package re.neotamia.nightconfig.serde.jackson;

/** A conversion engine backed by a Jackson 3 ObjectMapper configured by the developer. */
public final class JacksonSerdeEngine implements ConfigSerializer, ConfigDeserializer, ConfigKeyDescriber {
    public static @NotNull JacksonSerdeEngine of(@NotNull ObjectMapper mapper);
    public static @NotNull Builder builder(@NotNull ObjectMapper mapper);
    public @NotNull SerdeContext serdeContext();

    public static final class Builder {
        public @NotNull Builder namingStrategy(@NotNull NamingStrategy strategy);
        public @NotNull JacksonSerdeEngine build();
    }
}

/** Bridges a NamingStrategy of the fork to Jackson. */
public final class JacksonNamingBridge {
    public static @NotNull PropertyNamingStrategy of(@NotNull NamingStrategy strategy);
}
```

`ObjectMapper` and `PropertyNamingStrategy` are those of `tools.jackson.databind` (Jackson 3.x).

Rules:
- J1. **Derived instance**: `mapper.rebuild()` with exactly the changes of research R10
  (inclusion `ALWAYS`, `ACCEPT_FLOAT_AS_INT` disabled, `ExactNumbers` (the type and the range of a
  `byte`), the constants written and read by their name (`WRITE_ENUMS_USING_TO_STRING` and
  `READ_ENUMS_USING_TO_STRING` disabled), order module, `ConfigValues`, naming bridge on request).
  `ConfigValues` reads an untyped target (`Object`, the values of a `Map<String, Object>`) and a
  field declared as a configuration into configuration values, and writes a held configuration as
  its section (rule S1); its deserializer of `Object` takes precedence over one of the developer,
  and the serializer and deserializer of `byte` of `ExactNumbers` over those of the developer.
- J2. **Conversion**: through the `JsonNode` tree (R15); same rule S1 as G2 and same numbers as G3
  (`BigInteger` and `BigDecimal` as text; `Byte` kept by the module `ExactNumbers`, `Short` already
  kept by Jackson),
  except the decimal towards an integer (gap E10). A value of
  configuration that JSON does not represent becomes a `POJONode` on read. A `byte`, and an
  element of a `byte[]`, is read from a number in the range of a byte only (no text, no base64),
  like the default engine. The numbers of an untyped target and of a field declared as a
  configuration are those of the configuration, `Byte`, `BigInteger` and `BigDecimal` included
  (they stay numbers). A cycle Jackson does not break itself fails in Jackson, and the engine
  reports it as a `SerdeException` that names it, with a path cut after 64 keys; a cycle Jackson
  breaks (`@JsonIdentityInfo`, an ignoral or an inclusion of the back reference, a serializer of
  the back field) is written. The engine never refuses a value before Jackson writes it.
- J3. **Order**: order of the default engine (most derived class first, then declaration),
  except `@JsonPropertyOrder` or `@JsonProperty(index)` (R7).
- J4. **Existing object**: `readerForUpdating(destination)` (R8).
- J5. **Errors**: like G6; the path comes from `JacksonException.getPath()`. `@JsonUnwrapped`,
  any-getter and any-setter → `SerdeException` on conversion as on key access (FR-024).
- J6. **Metadata**, **key access**, **naming bridge**: like G7 to G9, with
  `nameForField`, `nameForGetterMethod`, `nameForSetterMethod` and `nameForConstructorParameter`, which
  apply the strategy to the implicit name, without a special case; `@JsonProperty` with a name
  wins (rule of Jackson).
- J7. **Visibility**: not modified; a private field without accessor is not a property (gap
  E5, documented).

## 4. Default engine annotations on a class converted by Gson or Jackson (FR-019)

`describe` (and therefore also every conversion, through the metadata layer) raises a `SerdeException` if
a field of a section carries an annotation that changes a key or the presence of a field. The message
names the class, the field, the annotation and the equivalent:

| Annotation of the default engine | Gson | Jackson |
|---|---|---|
| `@SerdeKey("k")`, `@SerdeConfig(key = "k")` | `@SerializedName("k")` | `@JsonProperty("k")` |
| `@SerdeSkip` (`ALWAYS`), `@SerdeConfig(skip = …ALWAYS)` | `transient`, or `@Expose` with `excludeFieldsWithoutExposeAnnotation()` | `@JsonIgnore` |
| `@SerdeSkipSerializingIf(ALWAYS)` | `@Expose(serialize = false)` | `@JsonProperty(access = WRITE_ONLY)` |
| `@SerdeSkipDeserializingIf(ALWAYS)` | `@Expose(deserialize = false)` | `@JsonProperty(access = READ_ONLY)` |
| `@SerdeSkip…` according to the value (`IS_NULL`, `IS_EMPTY`, `IS_MISSING`, `CUSTOM`) | no equivalent | `@JsonInclude(NON_NULL / NON_EMPTY)` on write; none on read |

A `@SerdeConfig` that fills only `comments`, `defaults` or `asserts` is not concerned: the
metadata layer applies it.

## 5. Verification

- Equivalence (FR-031, SC-001): shared suite of `test-serde`, for each format, extended by
  `GsonEquivalenceTest` (at both bounds of Gson) and `JacksonEquivalenceTest`.
- Behaviors G1 to G10, J1 to J7 and § 4: tests of each module, cited by the tasks.
- Dependencies (FR-002, FR-003, SC-002): dependency graph of `core` and of the formats unchanged;
  POM and Gradle metadata of `serde-gson` without Gson; `runtimeClasspath` of `serde-jackson` with
  `jackson-databind`.
