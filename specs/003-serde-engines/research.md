# Research: Gson and Jackson conversion engines

**Date**: 2026-12-14 · **Spec**: [spec.md](spec.md) · **Plan**: [plan.md](plan.md)

Each section gives the decision, the reason and the rejected alternatives. The findings marked
"verified" were made on 2026-12-14:

- on the branch of the spec, then based on `dev` at commit `22eb2e39` (extension point of
  spec 001 shipped: `ConfigSerializer`, `ConfigDeserializer`, `SerdeContext(ConfigSerializer,
  ConfigDeserializer)`);
- on the Maven Central metadata (`maven-metadata.xml`);
- on the published sources (`-sources.jar` of Maven Central) of Gson 2.10.1, 2.11.0, 2.12.0, 2.13.2,
  2.14.0 and 2.15.0, of `tools.jackson.core:jackson-databind:3.3.0` and of
  `tools.jackson.core:jackson-core:3.3.0`.

The line numbers quoted refer to these sources.

---

## R1. Verified versions

**Findings (verified)**:

| Artifact | Fact | Source |
|---|---|---|
| `com.google.code.gson:gson` | 2.10.1 and 2.15.0 published (2.15.0 on 2026-10-24); 2.15.0 is the latest version | `maven-metadata.xml`, `lastUpdated 20261024012745` |
| `tools.jackson.core:jackson-databind` | latest version **3.3.0** (published on 2026-11-08); series 3.1.x, 3.2.x then 3.3.0 | `maven-metadata.xml`, `lastUpdated 20261124221823` |
| Jackson 3.3.0 annotations | `com.fasterxml.jackson.core:jackson-annotations` **2.23** (package `com.fasterxml.jackson.annotation`) | `jackson-bom-3.3.0.pom`: `jackson.version.annotations = 2.23`; `jackson-databind-3.3.0.pom`: "Annotations remain at Jackson 2.x group id" |
| Java required by Jackson 3.x | 17 (`javac.src.version 17` of `jackson-base-3.3.0.pom`): compatible with the fork (Java 21) | |

Versions of `jackson-annotations` `3.0-rc1` to `3.0-rc5` exist on Central, but Jackson 3.3.0
depends on 2.23: the annotated classes of users keep `com.fasterxml.jackson.annotation`.

**Decision**: Gson is compiled against **2.10.1** (lower bound) and also tested against **2.15.0**
(upper bound); Jackson is in **3.3.0**. The three versions go into `gradle/libs.versions.toml`
(R3, R15).

## R2. Modules, artifacts and publication

**Findings (verified)**:
- `settings.gradle.kts` includes `core`, `hocon`, `json`, `toml`, `yaml`, `test-shared`,
  `test-multiple`. The published modules apply the convention plugin `night-config-lib`
  (`buildSrc/src/main/kotlin/night-config-lib.gradle.kts`) and `me.champeau.mrjar` 0.1.1 with
  `multiRelease { targetVersions(21) }`, which fixes the Java 21 target. `test-shared` and `test-multiple`
  do not apply `night-config-lib`: they are not published.
- The convention publishes each module with `groupId = re.neotamia.night-config`,
  `artifactId = <project name>`, via `com.vanniktech.maven.publish.base` (Maven Central on
  `-PmavenCentral=true`, otherwise `repo.neotamia.re`). release-please has only one package (`"."`) and one
  common version (`gradle.properties`): every module that applies the convention is published by the
  build workflow on a `v*` tag, without other configuration.
- The convention writes `Automatic-Module-Name = re.neotamia.nightconfig.${project.name}` and
  `Bundle-SymbolicName` likewise. A project name with a dash (`serde-gson`) would give
  `re.neotamia.nightconfig.serde-gson`, which is not a valid JPMS module name.
- The aggregated Jacoco report of the root lists its modules hard-coded (`build.gradle.kts`, block
  `jacocoAggregation`). `test-everything` depends on the `Test` tasks of all the subprojects.

**Decision**:
- Two published modules: **`serde-gson`** and **`serde-jackson`** (artifacts
  `re.neotamia.night-config:serde-gson` and `:serde-jackson`), packages
  `re.neotamia.nightconfig.serde.gson` and `re.neotamia.nightconfig.serde.jackson`.
- In the convention, the module name and the `Bundle-SymbolicName` replace `-` with `.`:
  `re.neotamia.nightconfig.serde.gson`. The existing modules have no dash: their manifest does not
  change (verified by a task).
- Each module applies `night-config-lib` and `me.champeau.mrjar` like `json` or `toml`, is added
  to `settings.gradle.kts` and to `jacocoAggregation`. The publication and the changelog follow without
  other change.
- An unpublished test module, **`test-serde`** (like `test-shared`), carries the models and the
  abstract suites common to both engines (R17).

**Reason**: `serde-` says that these are conversion engines, not formats. An artifact
`gson` would suggest a JSON format read by Gson, which the spec excludes (out of scope).

**Rejected alternatives**: `gson` / `jackson` (ambiguous, see above); a single module
`serde-engines` (would impose Jackson on the users of Gson, contrary to FR-002); changing the rule
of the module name only for these two projects (one more exception in the convention).

## R3. Gson dependency and tests at both bounds

**Findings**:
- FR-003: Gson is neither embedded nor imposed; it is the environment (Minecraft, server) that
  provides it. The public API of the module exposes `Gson` and `FieldNamingStrategy`.
- Renovate is active (`.github/renovate.json5`, `config:best-practices`): it would suggest raising
  the lower bound, which must stay 2.10.1.

**Decision**:
- `serde-gson` declares Gson in `compileOnly(libs.gson)` (2.10.1): neither the POM nor the published
  Gradle metadata cite it. A project outside Minecraft adds Gson itself (README).
- The test source set uses the lower bound (`testImplementation(libs.gson)`).
- A JVM test suite `gsonUpperBound` (Gradle `testing.suites` API) reuses the sources of
  `src/test/java` with `libs.gsonUpperBound` (2.15.0) and `project()`. The jar of the module, compiled
  against 2.10.1, is therefore run against 2.15.0: what counts for a user is the binary
  compatibility. `check` depends on `gsonUpperBound`, and the test command of the CI
  (`.github/workflows/test.yml`, `test-command`) adds it to `test`. `finalizedBy` is rejected: it
  ignores `--tests`, so that a test filtered at the lower bound would launch the whole suite at the upper
  bound (reproduced by the review).
- Renovate: a rule disables the updates of `com.google.code.gson:gson`; the bounds only
  move with Minecraft.
- **Raising the upper bound** (procedure of the README, development section of `CONTRIBUTING.md`):
  1. read the Gson version in the Mojang version manifest of the new Minecraft version
     (`libraries[].name = com.google.code.gson:gson:<v>`);
  2. change `gsonUpperBound` in `gradle/libs.versions.toml`;
  3. `./gradlew :serde-gson:gsonUpperBound`; fix the module if a test fails (never raise the lower
     bound for that);
  4. update the version table of the README and the range of the spec.

**Rejected alternatives**:
- `implementation` or `api`: would make Gson transitive, contrary to FR-003.
- `compileOnlyApi`: published in the Gradle metadata, which FR-003 does not want.
- A hand-made `Test` task with a recomposed classpath: more build code and more
  fragile than the JVM suite (the `mrjar` plugin already configures the `Test` tasks). It remains the fallback
  if the suite conflicts with `mrjar` (noted in the task concerned).

## R4. Gson conversion path: the `JsonElement` tree

**Findings (verified)**:
- `Gson` 2.10.1 and 2.15.0 offer `toJsonTree(Object, Type)` and `fromJson(JsonElement, Type)`
  (`Gson.java`), which go through the internal classes `JsonTreeWriter` and `JsonTreeReader`.
- A subclass of `JsonReader` that would read a `Config` directly does not work for
  dictionaries: `MapTypeAdapterFactory` calls `JsonReaderInternalAccess.INSTANCE.promoteNameToValue(in)`,
  which treats specially only `JsonTreeReader` and, otherwise, manipulates the private fields of `JsonReader`
  (`peeked`, `doPeek()`), which a subclass cannot feed.
- A subclass of `JsonWriter` would have to override all the methods `value(...)`, whose list
  changes from one version to another; `JsonTreeWriter` is maintained by Gson.

**Decision**: write = `gson.toJsonTree(source, type)` then conversion of the tree into
configuration values; read = conversion of the configuration value into a tree then
`gson.fromJson(tree, type)`. The converter (internal class `JsonTreeConverter`) applies rule
S1 of spec 001:

| `JsonElement` | Configuration value |
|---|---|
| `JsonObject` | `Config`: `configSupplier.get()` at the root, `parent.createSubConfig()` below; members in the order of the object |
| `JsonArray` | `ArrayList` |
| `JsonPrimitive` string / boolean | `String` / `Boolean` |
| `JsonPrimitive` number | the stored `Number` (R5); `BigInteger` and `BigDecimal` as text (`toString()`) |
| `JsonNull` | `null` (`Config.set` transforms it) |

`BigInteger` and `BigDecimal` become text as with the default engine, whose standard
serializer writes them by `toString()` (`ObjectSerializerBuilder.registerStandardSerializers`);
the default predicate of the JSON, TOML and HOCON formats (`InMemoryFormat.DEFAULT_PREDICATE`) does not
accept them anyway. Gson and Jackson read this text back into a `BigInteger` or
`BigDecimal` field. Each scalar is checked by `configFormat().supportsType(type)` of the target configuration;
a type not accepted gives a `SerdeException` at the path (R11). In the other direction: `Config` →
`JsonObject`, `List` → `JsonArray`, `String`, `Boolean`, `Number`, `NullObject.NULL_OBJECT` →
`JsonNull`, `Character` → string, `Enum` → `name()`. Any other value (native dates of TOML or
YAML, `byte[]`, …) gives a `SerdeException` that names the path and the type (gap E2 of
[tasks.md](tasks.md)).

A dictionary with non-textual keys (`Map<Integer, String>`) is not an error: Gson
(`MapTypeAdapterFactory`, without `enableComplexMapKeySerialization`) and Jackson (standard key
serializers) write the key by `String.valueOf` and read it back. The default engine, for its part,
raises a `SerdeException`. The edge case of the spec allows this conversion into text; it is a known gap,
documented (E13 of [tasks.md](tasks.md)).

A `Number` of a class other than `Byte`, `Short`, `Integer`, `Long`, `Float`, `Double`,
`BigInteger` and `BigDecimal` (for example the "lazy" number Gson creates when reading text)
is normalized by `new BigDecimal(n.toString())`, without naming its class (R18).

**Reason**: the only public and stable path over the whole range; the member order of `JsonObject`
is the insertion order (`LinkedTreeMap`).

## R5. Numbers with Gson

**Findings (verified)**:
- `TypeAdapters.INTEGER`, `SHORT` and `BYTE` write `out.value(value.intValue())` (resp.
  `shortValue`, `byteValue`), that is `JsonWriter.value(long)`; `JsonTreeWriter.value(long)`
  creates `new JsonPrimitive(long)`. An `int` field therefore becomes a `Long` in the tree, whereas the
  default engine writes an `Integer` (trivial serializer). `FLOAT` passes a `Number` (`Float`) and
  `DOUBLE` a `double`: their type is kept. (2.10.1: `TypeAdapters.java` l. 175-260; 2.15.0:
  l. 192-283.)
- An untyped target (`Object`, `Map<String, Object>`) goes through `ObjectTypeAdapter` and the
  `ToNumberStrategy` (default `DOUBLE`): an integer would become a `Double`. The strategy receives
  only the `JsonReader`.
- `JsonParser.parseReader(JsonReader)` calls `TypeAdapters.JSON_ELEMENT.read`, which, for a
  `JsonTreeReader`, returns `nextJsonElement()`, that is **the `JsonElement` instance of the tree**
  (2.10.1: `TypeAdapters.java` l. 763, `JsonTreeReader.java` l. 258; 2.15.0:
  `JsonElementTypeAdapter.java` l. 79, `JsonTreeReader.java` l. 311). `JsonPrimitive.getAsNumber()`
  returns the stored `Number`.
- `JsonTreeReader.nextInt()` silently truncates a decimal (`getAsInt()` on `3.5` returns `3`); the
  default engine refuses a lossy conversion (`RiskyNumberDeserializer`).

**Decision**: the Gson instance derived by the module (R10) receives:
1. an "exact" `ToNumberStrategy` (`ExactNumberStrategy`), set by `setObjectToNumberStrategy`
   and `setNumberToNumberStrategy`: `JsonParser.parseReader(in).getAsNumber()`, then normalization
   (a `Number` of a class other than the eight standard classes → `Integer`, `Long`, `BigInteger`
   or `Double` according to the value, without reference to an internal class of Gson, R18). An untyped
   target therefore receives exactly the number of the configuration (FR-014);
2. an adapter factory for `byte`, `short`, `int`, `long` and their wrappers
   (`IntegralNumbers`), which applies only if the delegate adapter
   (`gson.getDelegateAdapter`) is the built-in adapter, recognized by identity with that of a
   `new Gson()` instance (the built-in adapters are static singletons). An adapter
   registered by the user for these types is left as is (FR-010).
   - write: the original Java value (`Integer`, `Short`, `Byte`, `Long`) is passed to
     `out.value(Number)`, which keeps its type in the tree;
   - read: the number of the tree is converted without loss, with the rule of
     `RiskyNumberDeserializer` of the default engine; otherwise error at the path (FR-014). A
     `JsonPrimitive` string is left to the built-in adapter (Gson accepts `"5"` for an `int`,
     documented gap).

**Rejected alternatives**: leaving `Long` (types different from those of the default engine, contrary
to the equivalence suite); `ToNumberPolicy.LONG_OR_DOUBLE` (an `Integer` read back as `Long`, a large
integer as `Double`); `registerTypeAdapter(Object.class, …)` (refused since Gson 2.11.0,
"Cannot override built-in adapter", and without effect before: `ObjectTypeAdapter` comes before the
factories of the user).

## R6. Null values

**Findings (verified)**:
- Gson omits null fields unless `serializeNulls()`. The default engine writes `null` by
  `destination.set(path, null)`.
- With a format that does not accept `null` (`TomlFormat.supportsType(null)` returns `false`), the default
  engine fails: no standard serializer fits, the default provider chooses
  `FieldsToConfigSerializer`, which raises a `NullPointerException`, turned into a `SerdeException`
  ("Error during serialization of field"). Rule S3 of spec 001 ("`Config.set` transforms it")
  does not describe this case.
- Jackson: the inclusion of the properties follows `JsonInclude` (global setting and annotations).

**Decision**:
- Gson: `serializeNulls()` on the derived instance (FR-013). Jackson: global inclusion forced to
  `ALWAYS` (`changeDefaultPropertyInclusion`). An explicit `@JsonInclude` annotation on a class
  or a property stays respected, and key access reports it as "skipped on write according to
  its value" (gap E6).
- `null` towards a format that does not accept it: `SerdeException` at the path, like the default engine
  (R4, `supportsType` check) (gap E9).

## R7. Key order

**Findings (verified)**:
- Default engine: `SerializerContext.serializeFields` walks the class, then its superclasses
  (fields of the subclass first), in the order of `getDeclaredFields()`.
- Gson: `ReflectiveTypeAdapterFactory.getBoundFields` does the same walk (subclass first) and
  stores the fields in a `LinkedHashMap`: same order as the default engine.
- Jackson 3.3.0:
  - `MapperFeature.SORT_PROPERTIES_ALPHABETICALLY(true)`: "enabled by default since 3.0 (in 2.x was
    disabled)" (`MapperFeature.java` l. 343-360);
  - `SORT_CREATOR_PROPERTIES_FIRST(true)` (l. 380) puts the creator properties first
    (`POJOPropertiesCollector._sortProperties`, l. 1987-2079);
  - `AnnotatedFieldCollector._findFields` adds the fields of the **superclass first**
    (l. 61, "Let's add super-class' fields first, then ours").

**Decision**:
- Gson: nothing to do; an inheritance test proves it.
- Jackson: a `ValueSerializerModifier.orderProperties` (registered by a `SimpleModule` of the module)
  puts the properties back in the order of the default engine (most derived class first, then field
  declaration order; properties without a field at the end, in Jackson order); it does
  nothing if the class requests an explicit order (`@JsonPropertyOrder` with names or `alphabetic`,
  or a `@JsonProperty(index)`), which stays respected (FR-016). This mechanism neutralizes the
  alphabetical sort whatever the setting of the instance.
- Both engines: key access returns the entries in write order (FR-023).

**Rejected alternative**: disabling `SORT_PROPERTIES_ALPHABETICALLY` and
`SORT_CREATOR_PROPERTIES_FIRST`: does not reverse the superclass / subclass order.

## R8. Read into an existing object (FR-018)

**Findings (verified)**:
- Gson has no merge. Its reflective adapter only modifies the fields present in the input;
  the instance comes from an `InstanceCreator` if one exists for the exact type.
- Jackson 3.3.0: `ObjectMapper.readerForUpdating(Object)` (l. 2200), then
  `ObjectReader.readValue(JsonNode)` (l. 1388). Nested objects are replaced, not merged,
  without `@JsonMerge`: like the default engine, which creates a new object for a nested
  section.

**Decision**:
- Gson: on each call, `derived.newBuilder().registerTypeAdapter(destination.getClass(), creator).create()`,
  then `fromJson(tree, destination.getClass())`. `creator` returns `destination` on the first request,
  then a new instance through the no-argument constructor (case of a nested object of the same
  class), otherwise `SerdeException`. If the type of the destination is handled by an adapter
  (opaque value), reading into the existing object is impossible: `SerdeException`.
- Jackson: `readerForUpdating(destination).readValue(tree)`.
- The cost of creating one Gson instance per call is accepted: NTConfig reads a file only on
  loading and on reloading.

**Rejected alternative (Gson)**: reading into a new object then copying the fields present. It
requires a constructible object and key access from User Story 1 on, and also copies the fields that
Gson would have left.

## R9. Enums

**Findings (verified)**:
- Gson: `EnumTypeAdapter.read` returns `null` for an unknown name (2.10.1 `TypeAdapters.java`
  l. 911-912; 2.15.0 `EnumTypeAdapter.java` l. 119-122, "If none of the approaches find the
  constant, this returns null"). The written name comes from `@SerializedName` on the constant.
- Jackson 3.3.0: `EnumFeature.READ_UNKNOWN_ENUM_VALUES_AS_NULL(false)`: an unknown name raises an
  exception, with its path.

**Decision**:
- Gson: a factory (`StrictEnums`) wraps the adapter of any enum type: it reads
  the element (`JsonParser.parseReader`), passes it to the delegate adapter, and raises an error if the
  result is `null` for a non-null element. The message lists the accepted names (FR-015).
- Jackson: default setting kept; a test verifies it.
- Key access: the written name of each constant is obtained by converting it with the engine
  (`gson.toJsonTree(constant)`, `mapper.valueToTree(constant)`): it reflects exactly what the
  engine writes, `@SerializedName`, `@JsonProperty`, `@JsonValue` included. If a constant does not give
  a string, the type is an opaque value.

## R10. Derived instance and object construction

**Findings (verified)**:
- `Gson.newBuilder()` (2.10.1 l. 353, 2.15.0 l. 287) returns a `GsonBuilder` that takes over all the
  settings of the instance (factories, `InstanceCreator`, naming and number strategies).
- Gson constructs a class without a no-argument constructor by `Unsafe`, without running a
  constructor; `GsonBuilder.disableJdkUnsafe()` (2.10.1 l. 714) forbids it. Records are supported
  since 2.10 (`ReflectiveTypeAdapterFactory.RecordAdapter`).
- Jackson 3.3.0: `ObjectMapper.rebuild()` (l. 368) returns a builder that takes over the settings.

**Decision**: each module derives, once, its own instance of the supplied engine, without modifying
the instance of the user. Changes, and only them (FR-004):

| Gson | Jackson | Reason |
|---|---|---|
| `serializeNulls()` | `changeDefaultPropertyInclusion(… ALWAYS)` | FR-013 (R6) |
| `setObjectToNumberStrategy`, `setNumberToNumberStrategy`, factory `IntegralNumbers` | `disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)`, module `ExactNumbers` (type and range of `Byte`) | FR-014 (R5, R15) |
| factory `StrictEnums` | (already strict by default) | FR-015 (R9) |
| (nothing) | order module (`orderProperties`) | FR-016 (R7) |
| (nothing) | `WRITE_ENUMS_USING_TO_STRING` and `READ_ENUMS_USING_TO_STRING` disabled (Jackson 3 enables them) | FR-015: a constant under its name, like the default engine (review of Phase 6) |
| (`UntypedValues`, configuration adapters) | module `ConfigValues` (untyped targets, held configurations) | rule S1, E14 (review of Phase 6) |
| `disableJdkUnsafe()` | (already: no construction without creator) | FR-017 (gap E1) |
| `setFieldNamingStrategy(bridge)`, on request | `propertyNamingStrategy(bridge)`, on request | FR-042 (R14) |

## R11. Error path (FR-012)

**Findings**:
- `SerdeException` and `SerdeAssertException` (upstream files) carry only a message.
- Gson exposes no structured path: `JsonReader.getPath()` returns a text (`$.a.b[0]`) which
  does not escape the keys containing `.` or `[`, and the tree reader is created in `Gson.fromJson`.
  Wrapping all the adapters to capture this path would change the choice of the adapter by
  `TypeAdapterRuntimeTypeWrapper`, which tests `instanceof ReflectiveTypeAdapterFactory.Adapter`.
- Jackson 3.3.0: `JacksonException.getPath()` returns a `List<Reference>` (`getPropertyName()`,
  `getIndex()`) (`jackson-core` `JacksonException.java` l. 35-98 and 391).

**Decision**:
- `SerdeException` receives an optional path: a public constructor
  `SerdeException(String, Throwable, List<?>)` and `getConfigPath()`, which returns an unmodifiable
  list of keys (`String`) and indexes (`Integer`), empty if the path is unknown.
  `SerdeAssertException` receives a package-private constructor `(String, List<?>)`, used by the
  metadata layer (same package). The errors of the default engine keep an empty path.
  Contract: [key-access-api.md § 6](contracts/key-access-api.md).
- Gson: on error, a diagnostic pass (`GsonErrorLocator`, only on the error path) descends the
  object (write) or the tree (read) field by field, element by element, with the same adapters
  (`toJsonTree(value, fieldType)` / `fromJson(subTree, fieldType)`), down to the deepest element
  that still fails. Its path is the path of the error. If the pass does not reproduce the failure,
  the path is empty. The descent stops on an opaque value.
- Jackson: the path comes from `JacksonException.getPath()`.
- Original error as cause (S2, D1); message in English which contains the path and, for a type,
  its name.

**Rejected alternatives**: parsing the text of `getPath()` (ambiguous); a fork-specific
`SerdePathException` subclass (does not cover `SerdeAssertException`, which is `final`); wrapping
all the Gson adapters (see finding).

## R12. Key access (US3)

**Decision**: new public API in `core`, detailed in
[contracts/key-access-api.md](contracts/key-access-api.md):
`ConfigKeyDescriber.describe(Type)` returns a sealed `TypeKeys`: `Section` (entries `KeyEntry` in
write order), `EnumConstants` (written name of each constant) or `Value` (reason: scalar,
collection, dictionary, adapter). `ConfigKeyDescriber.of(engine)` and
`SerdeContext.keyDescriber()` return `Optional.empty()` for an engine without access (FR-025).

Implementations:
- **Default engine**: `DefaultKeyDescriber`, new file of the `core.serde` package. It takes over
  the rules of `AbstractDeSerializerContext.configKey` (`@SerdeConfig.key`, then `@SerdeKey`, then the
  naming strategy), of `preCheck` (static, synthetic, `transient` according to
  `applyTransientModifier`) and of the `@SerdeSkip…` (always or according to the value). "Section" means:
  no registered provider nor serializer handles the type, and the default provider
  chooses `FieldsToConfigSerializer` for the `InMemoryFormat.defaultInstance()` format. The
  providers (`generalProviders`, `classBasedSerializers`, `defaultProvider`) are **private**
  in `ObjectSerializer`, and `findValueSerializer(Object, SerializerContext)` takes a value, not
  a class. Decision: add to `ObjectSerializer` a package-private method
  `@Nullable ValueSerializer<?, ?> findValueSerializerForClass(Class<?>, SerializerContext)` (same
  search order, `null` if nothing fits), without touching the existing lines; it is the
  third upstream file modified (gap E7, plan "Complexity Tracking"). On the read side,
  `AbstractObjectDeserializer.findValueDeserializer` is `protected`, therefore accessible from the same
  package with an empty `Config` as witness value.
  No cache: an `ObjectSerializer` stays modifiable (`setNamingStrategy`,
  `registerTypeAdapter`), so each `describe` rereads its state (K7).
- **Gson** (public API only, R18): candidates = non-synthetic fields of the class then of
  its superclasses (order of `getBoundFields`); key by `@SerializedName`, otherwise
  `gson.fieldNamingStrategy().translateName(field)`. The exclusions (modifiers, `@Expose`,
  `@Since` / `@Until`, exclusion strategies of the user) are not recomputed but
  **observed** with the Gson copy of the engine, by a probe (`GsonFieldProbe`):
  - write: a fresh instance (`fromJson(new JsonObject(), type)`, therefore no-argument constructor,
    `InstanceCreator` of the user or canonical constructor of a record, called with
    the default values of the components) is written by a copy of the derived instance
    (`serializeNulls()` is active there). A factory added to this copy replaces, when it
    can, the adapter of the fields by an adapter that writes `null`, so as not to descend into nested
    values; the fields it does not see (`Object`, `JsonElement`, whose built-in factories come before those
    of the user, and `@JsonAdapter`, whose field adapter does not go through the factories) are written with
    their real adapter and the value of the fresh instance, which does not change the presence of the key.
    The keys of the object obtained are exactly the keys written, in write order;
  - read: the **skips** are observed, not the reads. The reflective adapter calls
    `in.skipValue()` for a name that matches no readable field (2.10.1
    `ReflectiveTypeAdapterFactory.java` l. 391 and 509; 2.15.0 l. 539). For each candidate key,
    a call `gson.fromJson(reader, type)` (public API) reads the text `{"<key>": null}` (written
    by a `JsonWriter`, which escapes the key) with a `JsonReader` on this text whose
    `skipValue()` notes `getPath()` before calling the original method. The key is skipped on
    read if `$.<key>` was noted. An exception raised afterwards (adapter that refuses `null`,
    primitive component of a record: `readIntoArray` raises "null is not allowed as value for record
    component") is ignored: the skip, if it happened, is already noted. One key per call, because
    such an exception stops the reading of the following keys. This reader is a real
    `JsonReader` on text: none of the limits of a subclass that would read a `Config` (R4)
    applies. This read sees all the fields, `Object`, `JsonElement` and `@JsonAdapter`
    included, since it intercepts no adapter.
  A candidate key absent from the write result → `writeSkip = ALWAYS`; skipped on read →
  `readSkip = ALWAYS`. Documented limits (README, known gaps): the write probe needs
  a fresh instance, so (a) a class Gson cannot construct (no no-argument constructor, no
  `InstanceCreator`, no record) cannot be described (it is already a class the
  engine cannot read, E1); (b) a constructor that refuses the default values makes the probe fail,
  for example a record whose canonical constructor calls
  `Objects.requireNonNull` on a component, or a class whose no-argument constructor raises
  an exception. In both cases, `describe` raises a `SerdeException` that names the class and the
  limit, with the exception of the constructor in question. Consequence for NTConfig: such a type cannot
  enter a schema generated with the Gson engine; the user registers an
  `InstanceCreator` that returns a valid instance. Alternate names by
  `@SerializedName.alternate`, and, from Gson 2.13.1, by `FieldNamingStrategy.alternateNames`
  called by reflection (method absent from 2.10.1, added in 2.13.1: verified, absent from 2.12.0).
  "Section": the delegate adapter is of the same class as the one a `new Gson()` instance
  returns for this type and the type is neither a scalar, nor a collection, nor a dictionary, nor an
  enum; otherwise it is an adapter of the user, therefore an opaque value (US3-2).
  `Gson.excluder()` is rejected: it returns `com.google.gson.internal.Excluder`, from a package that the
  Gson module does not export (R18).
- **Jackson**: `mapper.serializationConfig().classIntrospectorInstance().introspectForSerialization(type, annotatedClass)`
  (and the deserialization equivalent); `BeanDescription.findProperties()`: name, alias
  (`findAliases()`), direction (`couldSerialize()`, `couldDeserialize()`), inclusion
  (`findInclusion()`); Java field when it exists. "Section": the serializer calls
  `expectObjectFormat` on a `JsonFormatVisitorWrapper` (`mapper.acceptJsonFormatVisitor`, public
  API); `expectMapFormat` → dictionary; anything else → scalar or adapter.
  `@JsonUnwrapped` (`AnnotationIntrospector.findUnwrappingNameTransformer` non-null), any-getter
  (`findAnyGetter()`) and any-setter (`findAnySetterAccessor()`) → `SerdeException` (FR-024).
- The three describers cache their answers by `Type`.

**Reason**: a single access, a single answer shape for the three engines (FR-022). The answers
are drawn from the same rules as the conversion, and a shared conformance test confronts them with what
each engine writes and reads (FR-023, SC-004).

**Rejected alternatives**: one method per question (key, alias, direction…) instead of a complete
description (more calls, more API); final classes with accessors instead of records (more
code for the same contract; adding a component to a record later will be a major
evolution, which the contract accepts).

## R13. Metadata layer (US2)

**Findings (verified)**:
- `AnnotationProcessor` (package-private) contains the resolution of the annotations: comments
  (`resolveSerdeConfigComment`, `getSerdeComment`, lines joined by `\n`), default values
  (`createSerdePhaseEnumMapEnumMap`, `resolveConfigDefaultProvider`), assertions
  (`resolveAssertPredicate`, `resolveSerdeConfigAssertPredicate`). The glue around it (order of the
  checks, value conditions) is private in `SerializerContext`, `DeserializerContext`,
  `ObjectSerializer.findDefaultValueSupplier` and `AbstractObjectDeserializer.findDefaultValueSupplier`.
- Observed rules of the default engine:
  - write, per field: skip, then default value (phase `SERIALIZING`, value `null` →
    `IS_NULL`, empty value → `IS_EMPTY`), then assertion on the effective value, then write,
    then comment;
  - read, per field: raw value (missing → `IS_MISSING`, `NULL_OBJECT` → `IS_NULL`, empty →
    `IS_EMPTY`); if a default value applies, it is used **without converting** the raw
    value; then assertion (phase `DESERIALIZING`); then assignment;
  - a `@SerdeConfig` that carries comments replaces the isolated `@SerdeComment`; its default
    values replace those of the isolated `@SerdeDefault` for the same condition;
  - read of a **record** (`ConfigToPojoDeserializer.deserializeToRecord`): only the key is
    resolved; neither default value, nor assertion (gap E3). Writing a record goes through
    `serializeFields` and applies everything;
  - an assertion that fails in a **nested section** surfaces wrapped: the conversion of the
    parent field is in a `try` / `catch (Exception)` that raises a `SerdeException` ("Error
    during serialization of field …", and the equivalent on read) with the
    `SerdeAssertException` in question. Only an assertion of a top-level field surfaces as
    `SerdeAssertException`.

**Decision**: `SerdeMetadata`, new file of `core.serde`, public, which relies on a
`ConfigKeyDescriber` to find the sections, the fields and their keys, and calls the package-private methods
of `AnnotationProcessor` (no modification of an upstream file, the default engine does not change:
FR-041). Contract: [contracts/metadata-layer-api.md](contracts/metadata-layer-api.md).
- Write: `planWrite(source)` resolves default values and assertions **before** the conversion (an
  assertion that fails leaves nothing written by the engine); the engine, during its own
  conversion, replaces in place a default value (`replacement(path)`), which keeps the key
  order and avoids converting a value the default engine would not have converted (a
  `null` towards TOML); then `applyComments(config)`.
- Read: `planRead(source, type)` / `planReadInto(source, destination)` decide, on the raw
  values, which default values apply; the engine does not convert these entries
  (`omits(path)`); then `complete(result)` assigns the default values (supplier resolved on
  the instance obtained, like the default engine) and checks the assertions.
- Records on read: nothing is applied, like the default engine (E3).
- The walk descends into nested sections, lists, arrays and dictionaries of
  sections.
- The layer raises the `SerdeAssertException` directly, with its path, at any depth.
  The equivalence is therefore judged on the cause chain: the first `SerdeAssertException` of the
  chain has the same message in both cases (metadata-layer contract M3, M7).
- The equivalence with the default engine is proven in `core` by a naive test engine (which
  ignores every annotation) combined with the layer, compared with the default engine on the
  metadata model (SC-005), then with Gson and Jackson.

**Rejected alternatives**: reworking `SerializerContext` and `DeserializerContext` so that they
call the new layer (modifies upstream files, risk of changing the default
engine); a pass after conversion that replaces the default values (changes the key order if
the entry had to be omitted, and converts values the default engine does not convert).

## R14. Naming bridges (FR-042)

**Findings (verified)**:
- Gson: `ReflectiveTypeAdapterFactory.getFieldNames` uses `@SerializedName` if it is present,
  otherwise `fieldNamingPolicy.translateName(f)`: the explicit rename wins (2.10.1 l. 85-99;
  2.15.0 l. 89-105). `FieldNamingPolicy.LOWER_CASE_WITH_DASHES` inserts a separator before each
  uppercase letter: `maxHP` → `max-h-p`; `NamingStrategy.KEBAB_CASE` of the fork gives `max-hp`.
- Jackson 3.3.0: `PropertyNamingStrategy` (class) exposes `nameForField`, `nameForGetterMethod`,
  `nameForSetterMethod`, `nameForConstructorParameter` (l. 58-117); a strategy applies
  only to implicit names: `@JsonProperty("x")` wins.
- Default engine, on `dev` on 2026-12-14: `AnnotationProcessor.resolveSerdeConfigKey` returns the
  raw Java name when a `@SerdeConfig` has no `key`: the naming strategy is **not**
  applied to this field (gap E4). Decision of the user: this default is fixed in the default
  engine by a separate PR (branch `fix/serde-config-key-naming`), merged before the
  implementation of this spec; after it, a `@SerdeConfig` with an empty `key` follows the strategy.

**Decision**:
- `GsonNamingBridge.of(NamingStrategy)` returns a `FieldNamingStrategy`;
  `JacksonNamingBridge.of(NamingStrategy)` returns a `PropertyNamingStrategy`. They are public, for
  an integrator who builds their instance themselves, and used by
  `GsonSerdeEngine.Builder.namingStrategy` / `JacksonSerdeEngine.Builder.namingStrategy`.
- Both apply the strategy to the Java name of any field without an explicit rename of the engine,
  without a special case for `@SerdeConfig`: it is the rule of the default engine once fixed
  (E4).

## R15. Jackson: other verified settings

**Findings (verified, Jackson 3.3.0)**:
- `DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES(false)`: unknown keys are ignored,
  like the default engine and Gson.
- `DeserializationFeature.ACCEPT_FLOAT_AS_INT(true)`: `3.5` towards an `int` is truncated.
- `FAIL_ON_NULL_FOR_PRIMITIVES(true)`.
- `java.time` is built into `jackson-databind` 3.x (`ext/javatime`), and
  `DateTimeFeature.WRITE_DATES_AS_TIMESTAMPS(false)`: dates are written in ISO-8601, like the
  `toString()` of the default engine. The `java.time` deserializers accept
  `VALUE_EMBEDDED_OBJECT` (`LocalDateDeserializer` l. 103 and 132), and
  `JsonNodeFactory.pojoNode(Object)` exists.
- `JsonNodeFactory.numberNode(int)` → `IntNode`, `numberNode(long)` → `LongNode`: the types of the
  numbers are kept in the tree, in both directions, **except** `Byte`. `valueToTree` writes
  directly into a generator which builds the tree (`TreeBuildingGenerator`), without rereading a
  buffer. `NumberSerializers` maps `Short` to `ShortSerializer`, which gives a `ShortNode`
  (`numberValue()` returns a `Short`): nothing to do. It maps `Byte` to `IntLikeSerializer`, which
  gives an `IntNode`: the `Byte` of the default engine would become an `Integer`. (Finding of the
  review.)
- `writePOJO` does not work to fix `Byte`: in `TreeBuildingGenerator` (l. 457-478), it
  calls back `_objectWriteContext.writeValue(this, value)` for everything that is neither `byte[]` nor
  `RawValue`, therefore the serializer that called it: endless recursion (`StackOverflowError`).
  `writeTree(JsonNode)` (l. 481-492) inserts the node as is.
- Default visibility: public fields and accessors; a private field without accessor is not a
  property.
- A Jackson 2.x instance (`com.fasterxml.jackson.databind.ObjectMapper`) is not a
  `tools.jackson.databind.ObjectMapper`: it does not compile with the module.

**Decision**:
- `JsonNode` tree (`mapper.valueToTree`, `mapper.readerFor(type).readValue(JsonNode)`), converter
  `JsonNodeConverter`: `ObjectNode` → `Config`, `ArrayNode` → `List`, `TextNode`, `BooleanNode`,
  `NumericNode.numberValue()`, `NullNode` → `null`, `POJONode` → its value if the format accepts it.
  In the other direction, a value JSON does not represent (native date) becomes a `POJONode`: a
  `java.time` deserializer receives it as is, an untyped target keeps it (no conversion
  into text).
- A small module (`ExactNumbers`) registers for `byte` and `Byte` only a serializer which
  calls `gen.writeTree(new POJONode(value))`: the configuration receives a `Byte`, as with the
  default engine and the Gson module (R5). `Short` keeps its type without help (`ShortNode`). On
  read, a `Byte` of the configuration becomes a numeric node (`numberNode(int)`), which Jackson
  reads into a `byte` field.
- `ACCEPT_FLOAT_AS_INT` disabled (FR-014): a decimal towards an integer is refused, even `3.0`, which the
  default engine accepts (gap E10, documented).
- The visibility is not modified (FR-004): the models of the equivalence suite have public fields
  or are records (gap E5).

## R16. Impact on the API of `core` (japicmp)

**Findings (verified)**: `./gradlew japicmp` compares `core`, `hocon`, `json`, `toml`, `yaml` with the
last published release and excludes the compatible changes (`compatibilityChangeExcludes`).

**Decision**:
- `core` receives only additions: new types (`ConfigKeyDescriber`, `TypeKeys` and its records,
  `KeyEntry`, `SerdeMetadata`, `WritePlan`, `ReadPlan`), method `SerdeContext.keyDescriber()`,
  constructor and method `getConfigPath()` of `SerdeException`, package-private constructor of
  `SerdeAssertException`. None is incompatible: japicmp must stay green without new exclusion.
- `serde-gson` and `serde-jackson` do not enter japicmp before their first release
  (`latest.release` would not exist). Adding them to the list after this release is a follow-up
  (plan, "Open questions").

## R17. Shared test tooling: `test-serde`

**Decision**: Gradle module `test-serde` (unpublished, like `test-shared`), which depends on `core`,
`json`, `toml`, `yaml`, `hocon` and the JUnit API. It contains:
- the models of the equivalence suite, with public fields or as records (scalars `boolean`, `int`,
  `long`, `float`, `double`, `String`, enum, nested sections, inheritance, record, `List` of
  scalars and of sections, `Map<String, …>`, untyped `Map<String, Object>`) and the metadata model
  of US2;
- `Formats`: the formats of the fork (`JsonFormat.fancyInstance()`, `TomlFormat.instance()`,
  `YamlFormat.defaultInstance()`, `HoconFormat.instance()`) and their configurations;
- `ConfigAssertions`: deep comparison of two configurations (keys in order, values,
  classes of the values) and check that no value is of a class of `com.google.gson` or of
  `tools.jackson` (S1);
- abstract JUnit suites, extended by each module: equivalence (US1, FR-031), conformance of
  key access (US3, FR-023), metadata equivalence (US2, SC-005).

Out of equivalence, and documented as gaps: `char` (the default engine writes a `Character`,
Gson and Jackson a string), dates and times, keys missing without default value. `BigInteger` and
`BigDecimal` are in the suite: the engines write them as text, like the default engine (R4).

## R18. Gson loaded as a named module (JPMS)

**Findings (verified)**: the `module-info.java` of Gson 2.10.1 and 2.15.0 exports only
`com.google.gson`, `com.google.gson.annotations`, `com.google.gson.reflect` and
`com.google.gson.stream`. NeoForge and Forge load Gson as a named module: a symbolic
reference to a class of `com.google.gson.internal` from another module (call of
`Gson.excluder()`, which returns `com.google.gson.internal.Excluder`, `instanceof LazilyParsedNumber`,
`ReflectiveTypeAdapterFactory.Adapter`…) raises `IllegalAccessError` at runtime, even if the
compilation passes on the classpath.

**Decision**: no symbolic reference to `com.google.gson.internal.*` in `serde-gson` (main code
and tests), checked by a `grep` in the final verification of the US1 module (tasks).
The decisions R5, R9 and R12 use only the exported API: adapter identity, comparison
of `Class` objects obtained by `getClass()`, `Number`, probe through the derived instance.
