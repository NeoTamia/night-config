# Research: replaceable conversion engine and synchronization with upstream

**Date**: 2026-12-01 · **Spec**: [spec.md](spec.md) · **Plan**: [plan.md](plan.md)

Each section gives the decision, the reason and the rejected alternatives. The findings marked
"verified" were reproduced on 2026-12-01 on the spec branch, then based on `dev` at commit `ab68f27`.

---

## R1. Shape of the extension point

**Decision**: two new public interfaces in `re.neotamia.nightconfig.core.serde`, `ConfigSerializer`
(writing) and `ConfigDeserializer` (reading), in two fork-specific files. `ObjectSerializer` and
`ObjectDeserializer` implement them (`implements` added, existing methods unchanged). Detail:
[contracts/serde-engine-api.md](contracts/serde-engine-api.md).

- Writing: `serialize(Object, Supplier<? extends Config>)` (value → configuration value) and
  `serializeFields(Object, Config)` (object → existing configuration); variant
  `serializeFields(Object, Supplier<C>)` as a default method.
- Reading: `deserialize(Object, Type)` (value → new object, generic type accepted) and
  `deserializeFields(UnmodifiableConfig, Object)` (→ existing object); default variants
  `deserializeFields(UnmodifiableConfig, Supplier)` (→ new object) and
  `deserializeToRecord(UnmodifiableConfig, Class)` (→ record).

**Reason**: the signatures match exactly those of the current classes, so the two classes implement
the contracts without a new method, except `ObjectDeserializer.deserialize(Object, Type)` (see R2). An
external engine only has two abstract methods to provide per contract. The default variants leave it
free to override them (Gson and Jackson can build a record directly). No method touches the converters,
adapters or naming strategies (FR-006).

**Names**: `ConfigSerializer` / `ConfigDeserializer`. Rejected: `ObjectWriter` / `ObjectReader`
(collision with the Jackson classes of the same name, which NTConfig 003 will import in the same
files), `Serializer` / `Deserializer` (too generic, collision with Gson), a single `SerdeEngine` (a
single contract would prevent combining a different write engine and read engine, which `SerdeContext`
already allows).

**Rejected alternatives**:
- *Make `ObjectSerializer` / `ObjectDeserializer` non `final` and let the engines inherit from them*:
  the external engine would inherit all the internal mechanics (registration, naming), contrary to
  FR-006 and the constitution (III). It would also force modifying these two upstream files more than
  needed.
- *Abstract classes rather than interfaces*: a Gson or Jackson engine would have an imposed superclass.
  Interfaces with default methods are enough.

## R2. Reading a value into an arbitrary type

**Decision**: add to `ObjectDeserializer` the public method
`<T> T deserialize(Object configValue, Type targetType)`. It does exactly what
`SerdeContext.deserialize` does today: `new DeserializerContext(this).deserializeValue(value, new TypeConstraint(targetType))`.

**Reason**: `getTyped` reads any value (string, list, section), not only a section. The contract must
therefore have a "value → object" read. `TypeConstraint` already accepts a full
`java.lang.reflect.Type`. The default behavior does not change, since it is the same code, moved. It is
the only method added to an upstream file for the extension point.

**Rejected alternative**: keep it in `SerdeContext` with an `instanceof ObjectDeserializer`. That would
force the contract to expose `DeserializerContext`, an internal mechanism.

## R3. `SerdeContext` with an external engine

**Decision**:
- The fields become `ConfigSerializer` and `ConfigDeserializer`. The constructor
  `SerdeContext(ObjectSerializer, ObjectDeserializer)` is kept, and the constructor
  `SerdeContext(ConfigSerializer, ConfigDeserializer)` is added. With the concrete types, the most
  specific overload (the old one) is chosen, so existing code recompiles identically.
- `getSerializer()` and `getDeserializer()` keep their concrete return type. They throw
  `IllegalStateException` if the matching engine is not the default one; the message points to
  `getConfigSerializer()` / `getConfigDeserializer()`, two new methods.
- `registerTypeAdapter` throws `IllegalStateException` as soon as one of the two engines is not the
  default one. The check happens before any modification, so no partial registration. This matches
  scenario 4 of NTConfig 003: the error is explicit when registering an adapter specific to the
  default engine on a Gson engine.
- `serialize(Object)` and `deserialize(Object, Class)` delegate to the contracts.
  `deserialize(Object, Type)` is added.
- `SerdeContext.Builder` stays unchanged: it still builds the default engine.

**Reason**: FR-003 (current constructors kept) and FR-007 (no modified signature). Changing the return
type of `getSerializer()` would be a binary break, which japicmp would detect. Returning `null` instead
of an exception would move the error far from its cause.

## R4. Typed access and generic types (clarification Q3)

**Decision**: four new default methods in `UnmodifiableConfig`, next to the `Class<T>` variants specific
to the fork: `getTyped(String, Type)`, `getTyped(List<String>, Type)`, `getTypedOrElse(String, Type, T)`,
`getTypedOrElse(List<String>, Type, T)`. They call `SerdeContext.deserialize(Object, Type)`.
`Config.setTyped` does not change: it serializes the value from its runtime type, through
`SerdeContext.serialize`, hence through the contract.

**Reason**: `METHOD_NEW_DEFAULT` is already excluded from breaks in the japicmp task. With a `Foo.class`
argument, the `Class<T>` variant is more specific and remains chosen, so no existing call changes
target. The typed access block of `UnmodifiableConfig` is specific to the fork, which adds no conflict
with upstream.

**Generic type on the caller side**: any `java.lang.reflect.Type` is accepted. Integrators provide
theirs: `TypeToken.getType()` from Gson, `TypeReference.getType()` from Jackson, or an implementation of
`ParameterizedType`. `TypeConstraint.ManuallyParameterized` is package-private and stays so. The fork
adds no "type token", which avoids one more API.

## R5. Error types creatable by an external engine

**Decision**: the two constructors of `SerdeException` and those of `SerdeAssertException` go from
package-private to `public`, with Javadoc. The classes do not change otherwise: `SerdeAssertException`
stays `final`.

**Reason**: FR-005. Widening the visibility of a constructor is compatible, both binary and source. The
change is one line per constructor in two upstream files.

**Rejected alternative**: static factories in a fork file. That would be a parallel API, with no gain.

## R6. japicmp verification (clarification Q4)

**Findings (verified)**:
- `japicmp-previous-version/` is empty (`*.jar` is ignored by git): the current task compares nothing as
  long as nobody has copied jars there by hand.
- The fork releases are published in the **`snapshots`** repository of `https://repo.neotamia.re`
  (default name of `repository.name`). `releases` returns 404. For `core`, `maven-metadata.xml` gives
  `release = 3.10.5` (versions 3.9.1 → 3.10.5).
- The current task, once the 3.10.5 jars are copied, **fails before any comparison**:
  `Class not found: org.snakeyaml.engine.v2.api.StreamDataWriter`. The module dependencies are not on
  the classpath.
- Fix prototyped in a throwaway worktree: a `japicmpBaseline` Gradle configuration (transitive
  dependencies), `oldArchives` limited to the five `re.neotamia.night-config` jars, `oldClasspath` =
  the complete configuration, `newArchives` = the five built jars and `newClasspath` = the
  `runtimeClasspath` of the modules. Result: **`dev` passes against 3.10.5**, and a break introduced on
  purpose (`getSerializer()` made package-private) makes the task fail ("Detected binary changes").
- Gradle 8.8 does not start with the machine default JDK 27 ("27.0.1.0.3"); JDK 21 required
  (`JAVA_HOME`). The CI already uses Java 21.

**Reference implementation** (verified prototype, to be taken as is into `build.gradle.kts`):

```kotlin
repositories {
	mavenCentral()
	maven("https://repo.neotamia.re/snapshots")
}

val japicmpBaseline by configurations.creating
val japicmpBaselineVersion = providers.gradleProperty("japicmpBaselineVersion").orElse("latest.release")
dependencies {
	for (m in listOf("core", "hocon", "json", "toml", "yaml")) {
		japicmpBaseline("re.neotamia.night-config:$m:${japicmpBaselineVersion.get()}")
	}
}

tasks.register<JapicmpTask>("japicmp") {
	val newJars = files(/* the five project(":x").tasks.named("jar") as today */)
	val baselineJars = japicmpBaseline.incoming.artifactView {
		componentFilter {
			it is org.gradle.api.artifacts.component.ModuleComponentIdentifier &&
				it.group == "re.neotamia.night-config"
		}
	}.files
	oldArchives.from(baselineJars)
	oldClasspath.from(japicmpBaseline)
	newArchives.from(newJars)
	newClasspath.from(
		project(":yaml").configurations.named("runtimeClasspath"),
		project(":hocon").configurations.named("runtimeClasspath"),
		newJars,
	)
	// htmlOutputFile, onlyBinaryIncompatibleModified, failOnSourceIncompatibility,
	// compatibilityChangeExcludes, classExcludes: unchanged
}
```

**Decision**:
- In `build.gradle.kts` (root): repository `https://repo.neotamia.re/snapshots`, `japicmpBaseline`
  configuration and Gradle property `japicmpBaselineVersion` (default `latest.release`, overridable
  with `-PjapicmpBaselineVersion=3.10.5`). The task uses the archives and classpaths described above.
  The `japicmp-previous-version/` directory and the manual step of `CONTRIBUTING.md` are removed;
  `CONTRIBUTING.md` describes the new command.
- CI: `.github/workflows/test.yml` passes `test-command: "./gradlew test japicmp"` to the reusable
  workflow `NeoTamia/actions/.github/workflows/jvm-test.yml`, which already exposes this parameter
  (default `./gradlew test`). A break makes the job fail, hence the PR.
- The existing exclusions (`FileConfigBuilder`, `CommentedFileConfigBuilder`, compatible changes,
  `METHOD_NEW_DEFAULT`) remain; none is added (SC-007).

**Reason**: `latest.release` automatically follows the latest published release, without a local tag
(no fork release tag exists on `origin`: the last one is `v3.8.3`, the upstream one). During a release
PR, the current version is not yet published, so the reference remains the previous one.

**Rejected alternatives**: build the reference from `main` (slower, and less faithful to what the
consumers received); pin the version in `gradle.properties` (one more manual update at every release).

## R7. YAML: unknown tags and limits, on both paths (clarification Q1)

**Findings (verified)**, with `YamlFormat.defaultInstance()` on this same base:

| Input | Without comments (`loadFromReader`) | With comments (`Compose`) |
|---|---|---|
| `a: !foo bar` | ParsingException (`ConstructorException`, tag named) | **accepted, SnakeYAML `ScalarNode` stored in the config** |
| `a: !!java.io.File /tmp/x` | ParsingException | **accepted, `ScalarNode` stored** |
| `a: !foo {b: 1}` | ParsingException | **accepted, tag silently ignored** |
| `a: 1\na: 2` | ParsingException (`DuplicateKeyException`) | **accepted, the last value wins** |
| `&k {x: 1}: 2` (non-scalar key) | ParsingException (cause `ClassCastException`) | **entry silently lost** |
| `a: &r [*r]` (self-referencing structure) | **`StackOverflowError` not caught** (in `YamlParser.convertValue`) | **`StackOverflowError` not caught** |
| `&k [*k]: 1` (recursive key, verified on 2026-12-02) | **`StackOverflowError` not caught** (in SnakeYAML Engine: `ArrayList.hashCode` of the key, despite `setAllowRecursiveKeys(false)`) | **entry silently lost** |
| Alias bomb (10 levels × 9) | ParsingException (`max=50`) | ParsingException (`max=50`) |

No arbitrary class instantiation: SnakeYAML Engine has no Java class constructor (it has no equivalent
of `!!java...` as SnakeYAML 1.x). This is the expected proof to classify `9c3631b` as "declined". On the
other hand, the commented path bypasses the constructor, and with it the SnakeYAML Engine checks (tags,
duplicate keys). Both paths crash on a self-referencing structure.

**Decision**:
1. Tests first: a test class parameterized on both paths (destination `Config` and destination
   `CommentedConfig`) covers each row of the table, plus a legitimate custom tag in tolerant mode. These
   tests fail today for the bold cells.
2. New public type specific to the fork, `UnknownTagPolicy { REJECT, KEEP_RAW }`, in
   `re.neotamia.nightconfig.yaml`. `REJECT` is the default value. It is carried by `YamlFormat` through
   a new factory `configuredInstance(LoadSettings, DumpSettings, UnknownTagPolicy)` and an accessor
   `getUnknownTagPolicy()`. The existing factories keep their signature and use `REJECT`. Contract:
   [contracts/yaml-unknown-tags.md](contracts/yaml-unknown-tags.md).
3. Path without comments: in `REJECT`, the current SnakeYAML Engine behavior is kept. In `KEEP_RAW`, a
   fork constructor is passed to `Load` (new file, subclass of `StandardConstructor`) which builds a
   node with an unknown tag according to its nature: string, list or table.
4. Commented path (`YamlParser`, fork code): explicit check of the tags on each node (scalar, sequence,
   table), according to the policy. Duplicate keys and non-scalar keys are rejected, like on the other
   path. No `Node` is stored: the `return value;` branch of `convertScalarValue` disappears.
5. Self-referencing structures and recursive keys: the path without comments also goes through
   `Compose` (`Load.loadFromReader` does nothing other than compose then construct). The same recursion
   check applies to the node graph on both paths, and throws an explicit `ParsingException`. Only then
   does the path without comments construct the document (`constructSingleDocument`) with
   `StandardConstructor` or `KeepRawTagConstructor`. The overflow in SnakeYAML Engine (recursive key) is
   thus never reached.
6. Error message: it names the tag and the position (line and column, taken from the `Mark` of the
   node), as a `ParsingException`, like the other read errors.

**Reason**: FR-010 to FR-012 and the constitution (IV): each path must be covered by tests, and safety
is proven by a test. The divergences of the commented path are defects of the fork code, not of
upstream. Fixing them creates no additional divergence.

**Rejected alternative**: route the commented path through the SnakeYAML Engine constructor (`Compose`
then construction). That would lose access to the comments carried by the nodes, the reason for this
path.

## R8. Porting upstream changes and package adaptation

**Findings (verified)**:
- `upstream` remote added (`https://github.com/TheElectronWill/night-config.git`, push disabled,
  `tagOpt --no-tags`). `a3f403b` is indeed an ancestor of `HEAD`.
- `a3f403b..upstream/master`: **16 commits, 12 of them outside merges** (the 14 of the analysis, plus
  `7d4b04f` and its merge `a971a95`). Full list and planned statuses:
  [contracts/upstream-sync-registry.md](contracts/upstream-sync-registry.md).
- The fork merged the multi-release source sets: one `src/main/java` and one `src/test/java` per module
  (Java 21). Upstream keeps `src/main/java`, `src/main/java17`, `src/test/java11` and
  `src/test/java17`.
- Application attempt (`git format-patch` → rewriting of packages and paths → `git am -3`), each commit
  being applied alone on `HEAD`: only `9e61e56` (foojay) applies cleanly. The others are in conflict or
  depend on a previous commit not applied: `71da4cc` (version hunk in `buildSrc`), `8e767c2`
  (`StringParser`, `TableParser`), `7d4b04f` (`TomlParserTest`), `311c857` / `bd97c85`
  (`ConfigToPojoDeserializer`, `SerdeWithRecordTest`), `9d2c956` (`TomlParser`, `YamlFormat`), `6c02403`
  (README) and `4279e15` (version).

**Decision**:
- Script `scripts/upstream/port.sh`: takes one or more SHAs in chronological order and a mandatory
  conventional type (`--type 'fix(toml)'`).
  1. `git format-patch -1 --stdout <sha>`.
  2. Rewriting: `com/electronwill/nightconfig` → `re/neotamia/nightconfig`,
     `com.electronwill.nightconfig` → `re.neotamia.nightconfig`, `src/main/java17/` → `src/main/java/`,
     `src/test/java11/` and `src/test/java17/` → `src/test/java/`.
  3. Subject rewritten as `<type>: <upstream subject>`, and trailer `Upstream-Commit: <full sha>` added.
  4. `git am -3`. On conflict, the script stops with the procedure to follow (resolve, then
     `git am --continue`) and reminds to update the registry.
  The script is idempotent: it refuses a SHA already present in an `Upstream-Commit` trailer of the
  branch.
- Port order: `71da4cc` → `8e767c2` → `d47ee2a` → `7d4b04f` (TOML), then `77d6684` → `311c857` →
  `bd97c85` (records), then `9d2c956` (Javadoc, only the hunks of the `toml/` files). `9e61e56`
  (foojay) is ported too, since it applies cleanly and only touches the build.
- Records: the key of a component is resolved by `configKey(field)` of the fork `DeserializerContext`
  (`@SerdeKey`, then naming strategy). This is the same rule as for fields, whereas upstream only has
  `@SerdeKey` (decision of 2026-12-03: intended behavior, FR-024). Consequence: a record read with a
  naming strategy other than identity now uses the transformed keys, as at writing. This behavior
  change is covered by a test and noted in the registry.
- TOML 1.1: `TomlVersion` (new public enum) and `TomlParser#get/setTomlVersion` are ported as is. The
  default version stays **`v1_0`**, as upstream (minimal divergence), and 1.1 is enabled by the parser.
  The `toml-test` submodule pointer follows the one of `d47ee2a`.
- The version hunk of `71da4cc` (`buildSrc`) is removed at resolution. The version comes from
  release-please.

**Rejected alternatives**: `git cherry-pick` without rewriting (paths not found, nothing applies); a
`git filter-repo` filter on the whole upstream history (heavy, and useless for about a dozen commits a
year).

## R9. Registry and periodic check (clarification Q5)

**Decision**:
- Registry: `UPSTREAM-SYNC.md` at the root, with a Markdown table of one line per upstream commit
  outside merges. The SHA column is read by the check script. Exact format:
  [contracts/upstream-sync-registry.md](contracts/upstream-sync-registry.md).
- Merge commits are not listed: `--no-merges`, since their content is that of the merged commits. The
  registry says so at the top.
- `scripts/upstream/check.sh`:
  - reads the base in the registry;
  - lists `git rev-list --no-merges <base>..<ref>`;
  - reports the missing SHAs;
  - validates the lines: status in the allowed set; reason mandatory for "declined"; for
    "ported", an `Upstream-Commit: <upstream sha>` trailer of the history whose value starts with
    the SHA of the line (a fork SHA or a `#n` proves nothing, R4).
  - Exit codes: 0 up to date, 1 missing commits, 2 invalid registry.
  - `--format issue` produces the body of the issue.
- `.github/workflows/upstream-sync.yml`:
  - trigger: `schedule` (Monday 06:00 UTC, which meets the 7-day limit of SC-006) and
    `workflow_dispatch`;
  - permissions: `contents: read`, `issues: write`;
  - steps: full checkout, then `git fetch --no-tags` of upstream `master`, then `check.sh`, then `gh`:
    - if there are missing commits and no open issue with the `upstream-sync` label, an issue is created
      (label created if needed);
    - if there are missing commits and the issue exists, its body is replaced;
    - if there are no more missing commits and the issue is open, a comment is added then the issue is
      closed.
  A duplicate is impossible: only one open issue with this label can exist, and the search is by label
  and by state.
- The same `check.sh` (registry valid and complete relative to `upstream/master` at the time of the
  merge) is run locally in the port procedure. It is not in PR CI, so that an upstream commit published
  during a PR does not block it.

**Constraint**: GitHub only runs a `schedule` workflow from the default branch of the repository, here
`main`. Decision of 2026-12-03: no early merge. The periodic check will be active from the next release,
which brings the workflow onto `main` (`gitflow-release` job). Before that, the script can be run by hand
or `workflow_dispatch` (which also requires the file to be on the default branch).

**Rejected alternatives**: registry in YAML or JSON (less readable for the maintainer, and one more
generated Markdown file to maintain); one issue per commit (rejected in clarification).

## R10. Dependencies and tools

- No new runtime dependency. The build adds a Gradle configuration limited to japicmp.
- The scripts are in Bash with `git`; the workflow uses `gh`, already present on the GitHub runners.
- JDK 21 to build (Gradle 8.8 does not handle the JDK 27 installed by default on the development
  machine).
