# Quickstart: validating the feature

**Spec**: [spec.md](spec.md) · **Plan**: [plan.md](plan.md)

This guide lists the end-to-end verifications. The detail of the behaviors is in
[contracts/](contracts/); the test code is produced at implementation.

## Prerequisites

- A JDK that runs Gradle 9.9.1 (verified with the JDK 27 of the machine); the modules
  compile with the Java 21 toolchain, provided by Foojay.
- `toml-test` submodule initialized: `git submodule update --init`.
- Network access to Maven Central (Gson 2.10.1 and 2.15.0, Jackson 3.3.0) and to
  `https://repo.neotamia.re/snapshots` (japicmp reference).

## 1. Non-regression and compatibility (SC-006)

```sh
./gradlew test-everything japicmp --continue
```

Expected result: success, without any existing test modified; japicmp without break nor new exclusion.

## 2. Dependencies (FR-002, FR-003, SC-002)

```sh
./gradlew :core:dependencies :json:dependencies :toml:dependencies :yaml:dependencies :hocon:dependencies --configuration runtimeClasspath
./gradlew :serde-gson:dependencies --configuration runtimeClasspath
./gradlew :serde-gson:generatePomFileForMavenPublication :serde-gson:generateMetadataFileForMavenPublication
```

Expected result: the first output is identical to the one before the feature (snapshot taken in
Phase 1 of [tasks.md](tasks.md)) and contains neither `gson` nor `jackson`; the second does not contain
`com.google.code.gson`; the POM and the `.module` file of `serde-gson` (in
`serde-gson/build/publications/maven/`) do not cite Gson. `serde-jackson` cites
`tools.jackson.core:jackson-databind:3.3.0`.

## 3. Gson engine, two bounds (US1, FR-031, FR-032, SC-001)

```sh
./gradlew :serde-gson:check            # test (Gson 2.10.1) and gsonUpperBound (Gson 2.15.0)
./gradlew :serde-gson:gsonUpperBound   # Gson 2.15.0 only
! grep -rn 'com\.google\.gson\.internal' serde-gson/src   # R18: no reference
```

Expected result: both tasks pass, the `grep` finds nothing. `GsonEquivalenceTest` compares, for each format and
each model, the configuration written by Gson with that of the default engine (keys, order, values,
classes of the values, no Gson object) and reads each configuration back into a new object, into an existing
object and into a record. Check in the reports
(`serde-gson/build/reports/tests/test/index.html` and `…/gsonUpperBound/index.html`) that the number of
tests is the same.

Manual try (optional), in a throwaway test:

```java
Gson gson = new GsonBuilder().create();
GsonSerdeEngine engine = GsonSerdeEngine.builder(gson).namingStrategy(NamingStrategy.KEBAB_CASE).build();
CommentedConfig config = TomlFormat.instance().createConfig();
config.setSerdeContext(engine.serdeContext());
engine.serializeFields(new Settings(), config);   // keys in kebab-case, comments set
```

## 4. Key access (US3, FR-020 to FR-025, SC-004)

```sh
./gradlew :core:test --tests '*DefaultKeyDescriberTest*'
./gradlew :serde-gson:test --tests '*KeyAccess*' --tests '*KeyConformance*' \
          :serde-gson:gsonUpperBound --tests '*KeyAccess*' --tests '*KeyConformance*'
```

Expected result: success. The conformance confronts each answer of `describe` with what the engine
writes and reads. A `SerdeContext` built with an external test engine without the interface returns
`Optional.empty()`.

## 5. Metadata and naming (US2, FR-040 to FR-042, SC-005)

```sh
./gradlew :core:test --tests '*metadata.SerdeMetadataTest*'
./gradlew :serde-gson:check   # both bounds
```

Expected result: same comments, same default values, same assertion errors as with the
default engine; `maxHP` becomes `max-hp` with the bridge (and `max-h-p` with
`FieldNamingPolicy.LOWER_CASE_WITH_DASHES`); a TOML file written by the default engine in
kebab-case is read back then rewritten by Gson without an unrecognized key.

## 6. Jackson engine (US4)

```sh
./gradlew :serde-jackson:test
```

Expected result: success, including the equivalence suite, the key order with inheritance despite the
alphabetical sort by default of Jackson 3, and the explicit errors for `@JsonUnwrapped`, any-getter and
any-setter.

## 7. Documentation (FR-033, SC-007)

Read the Gson and Jackson sections of `README.md`: building and attaching the context, naming
bridge, Gson version range and procedure to raise it, annotation equivalence table, known gaps. Review
criterion SC-007: a reader who knows Gson plugs the engine onto an existing configuration following only
the README.

`--tests` applies only to the task that precedes it: to filter both bounds, repeat it after
`test` and after `gsonUpperBound`.
