# Implementation Plan: Gson and Jackson conversion engines

**Branch**: `spec/003-serde-engines` (from `dev`) | **Date**: 2026-12-14 | **Spec**: [spec.md](spec.md)

**Input**: Feature specification from `specs/003-serde-engines/spec.md`

## Summary

Two published modules, `serde-gson` then `serde-jackson`, implement the contracts
`ConfigSerializer` and `ConfigDeserializer` of spec 001 from a Gson or Jackson instance
configured by the developer. They convert through the engine tree (`JsonElement`, `JsonNode`)
and translate it into `Config`, lists and scalars of the format, without any engine object in the
configuration. Each module derives its own engine instance with a few settings imposed by
the spec (nulls, exact numbers, strict enums, key order, construction), and knows how to read
into an existing object.

`core` receives two public APIs, in new files:
- a **key access** (`ConfigKeyDescriber`, `TypeKeys`, `KeyEntry`): for a type, the keys
  written, the alternate names, the skipped fields and in which direction, section or opaque value,
  written names of the constants. It has the same shape for the default engine, Gson and Jackson;
- a **metadata layer** (`SerdeMetadata`): it applies `@SerdeComment`, `@SerdeDefault` and
  `@SerdeAssert` from this access, for any engine, by reusing
  `AnnotationProcessor` without changing the default engine.

Conversion errors carry a structured path (`SerdeException.getConfigPath()`). Bridges
apply a naming strategy of the fork to Gson and to Jackson. Gson is provided by the environment
(`compileOnly`) and tested at its two bounds, 2.10.1 and 2.15.0.

## Technical Context

**Language/Version**: Java 21 (toolchain fixed by `me.champeau.mrjar`, `multiRelease { targetVersions(21) }`). Gradle 9.9.1 (wrapper), which also runs under the JDK 27 of the machine.

**Primary Dependencies**: Gson 2.10.1 (`compileOnly`, lower bound) and 2.15.0 (tests, upper bound); `tools.jackson.core:jackson-databind` 3.3.0 (annotations `com.fasterxml.jackson.core:jackson-annotations` 2.23); JetBrains Annotations 26.0.2 (`compileOnly`). No new dependency in `core` nor in the formats.

**Storage**: N/A.

**Testing**: JUnit Jupiter 5.10.2 (JUnit Platform). Shared suites in the unpublished module `test-serde`; JVM suite `gsonUpperBound` for the upper bound of Gson; `./gradlew test-everything japicmp`.

**Target Platform**: JVM library (Java 21+), published on Maven Central and `repo.neotamia.re` by the `night-config-lib` plugin; main consumer: Minecraft 1.20.5+ mods and plugins (NTConfig).

**Project Type**: multi-module Gradle library (addition of `serde-gson`, `serde-jackson`, `test-serde`).

**Performance Goals**: no quantified goal. A Gson or Jackson conversion builds an intermediate tree then the configuration (two linear passes). Type descriptions are cached. Reading into an existing object with Gson creates one Gson instance per call (accepted: file loading, R8).

**Constraints**: no API break (japicmp, exclusions unchanged); Gson never transitive; default engine unchanged (FR-041); minimal divergence (constitution I); tests first (constitution V).

**Scale/Scope**: about 14 new classes in `core` (including 5 public ones of key access, 3 of the metadata layer), 3 upstream files modified by addition (`SerdeException`, `SerdeAssertException`, `ObjectSerializer`), 2 fork files modified (`SerdeContext`, `night-config-lib` convention), about 10 classes per engine module.

No "NEEDS CLARIFICATION" remains: the technical unknowns are lifted in
[research.md](research.md) (R1 to R17).

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

| Principle | Verification | Before Phase 0 | After Phase 1 |
|---|---|---|---|
| I. Minimal divergence | Key access, metadata layer, bridges, modules: new files. `SerdeMetadata` reuses `AnnotationProcessor` without modifying it. Upstream files modified, by addition only: `SerdeException` (constructor, field, accessor) and `SerdeAssertException` (a package-private constructor) for the error path (FR-012); `ObjectSerializer` (a package-private lookup method by class) for `DefaultKeyDescriber`; justified in "Complexity Tracking". | ✅ | ✅ ([R11](research.md), [R13](research.md)) |
| II. Registry kept up to date | No ported change from upstream; the registry is not touched. The two upstream files modified are so by addition, without changing the existing lines. | ✅ | ✅ |
| III. API compatibility | Only additions in `core` (types, `SerdeContext.keyDescriber()` method, constructor and method of `SerdeException`). japicmp green without new exclusion. Key access and the layer expose neither `ValueSerializer`, nor `SerializerContext`, nor `TypeConstraint`. | ✅ | ✅ ([R16](research.md)) |
| IV. Safe reading | The engines do not read text: the text is still read by the formats of the fork, already covered. No class name is read from the configuration; no polymorphism (out of scope). `disableJdkUnsafe()` prevents Gson from creating an object without constructor. | ✅ | ✅ |
| V. Tests first | Each behavior starts with a red test: shared suites of `test-serde`, module tests, tests of `core`; Gson tested at both bounds. | ✅ | ✅ |
| Technical constraints | Java 21 unchanged; new dependencies justified and never transitive outside the module that chooses them (FR-002, FR-003); Javadoc and JetBrains annotations on every public API. | ✅ | ✅ |
| Flow | Branch from `dev`, conventional commits, versions by release-please (single package: the new modules follow without configuration). | ✅ | ✅ |

## Project Structure

### Documentation (this feature)

```text
specs/003-serde-engines/
├── spec.md
├── plan.md                       # this file
├── research.md                   # Phase 0: decisions R1 to R17
├── data-model.md                 # Phase 1: entities and constraints
├── quickstart.md                 # Phase 1: end-to-end validation
├── contracts/
│   ├── key-access-api.md         # ConfigKeyDescriber, TypeKeys, KeyEntry, error path
│   ├── metadata-layer-api.md     # SerdeMetadata, WritePlan, ReadPlan, protocol of an engine
│   └── engine-modules.md         # GsonSerdeEngine, JacksonSerdeEngine, bridges, FR-019
├── checklists/requirements.md
└── tasks.md                      # Phase 2 (/speckit-tasks)
```

### Source Code (repository root)

```text
settings.gradle.kts                      # include serde-gson, serde-jackson, test-serde
build.gradle.kts                         # jacocoAggregation: serde-gson, serde-jackson
gradle/libs.versions.toml                # gson, gsonUpperBound, jackson, junitJupiterApi, junitJupiterParams
buildSrc/src/main/kotlin/night-config-lib.gradle.kts   # module name: '-' → '.'
.github/renovate.json5                   # no automatic Gson update
README.md, CONTRIBUTING.md               # Gson and Jackson sections; raising of the Gson bound

core/src/main/java/re/neotamia/nightconfig/core/serde/
├── ConfigKeyDescriber.java              # NEW (public)
├── TypeKeys.java                        # NEW (public, sealed: Section, EnumConstants, Value)
├── KeyEntry.java                        # NEW (public)
├── DefaultKeyDescriber.java             # NEW (package-private)
├── SerdeMetadata.java                   # NEW (public)
├── WritePlan.java                       # NEW (public)
├── ReadPlan.java                        # NEW (public)
├── MetadataWalker.java                  # NEW (package-private: shared walk)
├── SerdeContext.java                    # fork: keyDescriber()
├── SerdeException.java                  # upstream: path (addition)
├── SerdeAssertException.java            # upstream: constructor with path (addition)
└── ObjectSerializer.java                # upstream: findValueSerializerForClass, package-private (addition)
core/src/test/java/re/neotamia/nightconfig/core/serde/
├── SerdeExceptionPathTest.java          # NEW
├── DefaultKeyDescriberTest.java         # NEW
└── metadata/                            # separate package: uses only the public API
    ├── SerdeMetadataTest.java           # NEW
    └── NaiveEngine.java                 # NEW: test engine that ignores the annotations

test-serde/                              # NEW, unpublished
├── build.gradle.kts
└── src/main/java/re/neotamia/nightconfig/serde/testkit/
    ├── Formats.java, ConfigAssertions.java
    ├── model/…                          # equivalence and metadata models
    ├── AbstractEngineEquivalenceTest.java
    ├── AbstractKeyConformanceTest.java
    └── AbstractMetadataEquivalenceTest.java
test-serde/src/test/java/…/ConfigAssertionsTest.java

serde-gson/                              # NEW, published
├── build.gradle.kts                     # compileOnly gson; gsonUpperBound suite, on which check depends
└── src/main/java/re/neotamia/nightconfig/serde/gson/
    ├── GsonSerdeEngine.java             # public
    ├── GsonNamingBridge.java            # public
    ├── package-info.java
    ├── JsonTreeConverter.java           # tree ↔ configuration (S1)
    ├── ExactNumberStrategy.java, IntegralNumbers.java, StrictEnums.java
    ├── ExistingInstanceReader.java      # read into an existing object
    ├── GsonFields.java, GsonFieldProbe.java   # fields, keys; exclusions observed by probe (R12)
    ├── GsonKeyDescriber.java            # key access and FR-019
    └── GsonErrorLocator.java            # diagnostic pass (error path)
serde-gson/src/test/java/re/neotamia/nightconfig/serde/gson/
    ├── GsonEquivalenceTest.java, GsonConversionTest.java, GsonExistingObjectTest.java,
    ├── GsonErrorTest.java, GsonKeyAccessTest.java, GsonKeyConformanceTest.java,
    └── GsonMetadataTest.java, GsonNamingBridgeTest.java, GsonForbiddenAnnotationsTest.java

serde-jackson/                           # NEW, published (parallel structure)
└── src/main/java/re/neotamia/nightconfig/serde/jackson/
    ├── JacksonSerdeEngine.java, JacksonNamingBridge.java, package-info.java
    ├── JsonNodeConverter.java, DeclarationOrder.java, ExactNumbers.java
    └── JacksonKeyDescriber.java
```

**Structure Decision**: the multi-module structure is kept. The new types of `core` go
into `core.serde`, in new files. Each engine has its published module, named `serde-…`,
and the shared suites are in an unpublished test module, like `test-shared`.

## Implementation order (indicative for `/speckit-tasks`)

1. **Build and foundations**: version catalog, module name in the convention, empty
   `test-serde` and `serde-gson` modules (dependencies checked), error path in `SerdeException`.
2. **US1, Gson** (P1): red equivalence suite → tree converter → numbers → engine →
   existing object → enums and errors → two bounds.
3. **US3, key access** (P2, moved forward because US2 depends on it): API and describer of the
   default engine in `core` → shared conformance → Gson describer.
4. **US2, metadata and naming** (P1): layer in `core` (proven against the default engine)
   → Gson naming bridge → integration in the Gson engine → FR-019 → Gson documentation. The Gson
   module is then shippable (FR-030).
5. **US4, Jackson** (P3): module, conversion, order, key access, metadata, documentation.
   Shippable in a later version (FR-030).

US1 depends only on the foundations. US3 needs the Gson engine (US1) for its Gson describer. US2
needs US3. US4 reuses everything.

## Decisions taken (2026-12-14)

- Names: `serde-gson` and `serde-jackson`, packages `re.neotamia.nightconfig.serde.gson` and
  `.serde.jackson` (R2).
- Gson 2.10.1 to 2.15.0 (spec); procedure for raising the upper bound in R3 and the README.
- Jackson 3.3.0, current version on 2026-12-14 (R1).
- The gaps found between spec, code and engines are listed in [tasks.md](tasks.md) (E1 to
  E13), all settled.
- **E1 (user)**: the Gson engine disables construction by `Unsafe`
  (`disableJdkUnsafe()`); a class without a usable no-argument constructor requires an
  `InstanceCreator`.
- **E4 (user)**: the default engine is fixed, not copied: a `@SerdeConfig` with an empty `key`
  follows the naming strategy. The fix is a separate night-config PR (branch
  `fix/serde-config-key-naming`), merged before the implementation of this spec (prerequisite, T001);
  the bridges and the key access therefore have no special case.
- No reference to `com.google.gson.internal`: Gson is a named module under NeoForge and Forge
  (R18).

## Open questions

- **Records on read**: the default engine applies neither `@SerdeDefault` nor `@SerdeAssert` when
  reading a record (E3); the metadata layer does the same. A fix of the default engine
  would change both together.
- **japicmp for the new modules**: to add to the list of `build.gradle.kts` after the
  first release that publishes them (R16).
- **Proposing the modules upstream**: out of scope (spec).

## Complexity Tracking

| Violation | Why Needed | Simpler Alternative Rejected Because |
|---|---|---|
| Additions in two upstream files (`SerdeException`, `SerdeAssertException`), whereas the assumptions of the spec planned fork-specific files (gap E7, assumption fixed in the spec) | FR-012 requires a path usable without parsing the message, including for an assertion error | A fork-specific subclass does not cover `SerdeAssertException`, which is `final`; a path only in the message does not satisfy FR-012. The additions change no existing line (sync conflict unlikely). |
| Addition of a package-private method `findValueSerializerForClass(Class<?>, SerializerContext)` in `ObjectSerializer` (upstream file, gap E7) | `DefaultKeyDescriber` must know whether a type is a section without having a value: the providers are private and `findValueSerializer` takes a value | A copy of the providers by reflection in a fork file would be more fragile than a method of a few lines; the existing lines do not change (R12). |
| Probe of the Gson fields (`GsonFieldProbe`) instead of reading the exclusion rules | `Gson.excluder()` returns a class of `com.google.gson.internal`, not exported: `IllegalAccessError` when Gson is a named module (NeoForge, Forge) (R18) | Reimplementing the exclusions would ignore the strategies of the user; the probe observes all of them, including `Object`, `JsonElement` and `@JsonAdapter` fields (it observes the skips on read), with two documented limits: non-constructible class, constructor that refuses the default values (R12). |
