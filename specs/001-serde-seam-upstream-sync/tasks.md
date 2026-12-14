---

description: "Task list: replaceable conversion engine and synchronization with upstream night-config"
---

# Tasks: Replaceable conversion engine and synchronization with upstream night-config

**Input**: documents of `specs/001-serde-seam-upstream-sync/`

**Prerequisites**: [plan.md](plan.md), [spec.md](spec.md), [research.md](research.md),
[data-model.md](data-model.md), [contracts/](contracts/), [quickstart.md](quickstart.md)

**Tests**: mandatory. The constitution (principle V, non-negotiable) requires a test that fails before
every new behavior.

**Organization**: one phase per user story, in dependency order. US5 (P3) is split: the port tooling is
in Phase 2 (foundation, because US3 and US4 depend on it), and the registry and the periodic check are
in Phase 7.

## Conventions (read before any task)

- **JDK**: all `./gradlew` commands assume `JAVA_HOME` pointed at a **JDK 21**. Gradle 8.8 does not
  start with a more recent JDK. Example:
  `export JAVA_HOME=$HOME/.gradle/jdks/amazon_com_inc_-21-amd64-linux.2`. Add
  `--console=plain` for readable logs.
- **Red / green**: "Expected red" gives a command that MUST fail with the stated symptom before the
  implementation. "Done when" gives the command that MUST succeed at the end of the task. A
  compilation error due to a missing symbol counts as red.
- **Do not modify** the existing tests (SC-001), except those that the porting tasks bring from
  upstream.
- **Style**: keep the indentation of each file (tabs in most upstream files, 4 spaces in
  `SerdeContext.java`, `ObjectSerializer.java` and the typed access block of `UnmodifiableConfig.java`).
  Lines of at most 100 characters. Code and Javadoc in English.
  `org.jetbrains.annotations.NotNull` / `Nullable` annotations on every added public API, and Javadoc
  on every added public API.
- **Upstream files**: change only what the task asks (constitution I). Do not reformat, do not add
  `@Override` to existing methods.
- **Commits**: conventional, at the stated "Commit" point, never on a red state. Never push. The
  porting commits are created by `scripts/upstream/port.sh`.
- **References**: "contract X § n" refers to `contracts/X.md`, and "data-model § n `Entity.field`"
  refers to `data-model.md`.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: parallelizable (different files, no dependency on an unfinished task).
- **[USn]**: user story of `spec.md`.

---

## Phase 1: Setup

**Purpose**: a reproducible environment and a green base.

- [X] T001 Check the environment, at the repository root.
  1. `./gradlew --version` shows `JVM: 21`.
  2. `git remote get-url upstream` returns `https://github.com/TheElectronWill/night-config.git`.
     Otherwise: `git remote add upstream https://github.com/TheElectronWill/night-config.git && git remote set-url --push upstream DISABLED && git config remote.upstream.tagOpt --no-tags`.
  3. `git fetch upstream --no-tags`.
  4. `git merge-base --is-ancestor a3f403b HEAD`.

  **Done when**: the four commands succeed, and
  `git rev-list --no-merges --count a3f403b..upstream/master` shows `12`. If the number is different,
  stop and report it: new upstream commits have arrived, and the registry (T045) will have to include
  them.
- [X] T002 Initialize the TOML test submodule `test-multiple/src/test/resources/toml-test`, over HTTPS.
  1. Prerequisite: the branch contains the `fix(build): fetch the toml-test submodule over HTTPS` fix
     (PR #19, branch `fix/toml-test-https`, assumed merged into `dev`; `dev` is then integrated into
     this branch). Check:
     `git config -f .gitmodules submodule.test-multiple/src/test/resources/toml-test.url` shows
     `https://github.com/toml-lang/toml-test.git`. Otherwise, stop and report it: do not modify
     `.gitmodules` in this branch.
  2. `git submodule sync && git submodule update --init`.

  **Done when**: `ls test-multiple/src/test/resources/toml-test/tests/files-toml-1.0.0 | head -1`
  shows a file name.
- [X] T003 Establish the test base: `./gradlew test-everything`. **Done when**: exit code 0.
  If tests fail, stop and report them without fixing anything. (Finding of 2026-12-02: only
  `StandardTomlTests` fails, for lack of T002.)
  **Deviation found (2026-12-09)**: with the submodule of T002 initialized, `test-everything` still
  fails. `:test-multiple:test` has 12 failures of `StandardTomlTests` (invalid TOML 1.0 cases accepted
  by the parser: `a = 0x-1`, `[t1]` + `t2.t3.v` + `[t1.t2]`, time offsets without minutes, etc.),
  already present on `origin/dev`. They fall under T037 and T038. Until then, the checkpoints require
  "the same 12 failures, no new one"; from T037 on, none.
  **Second deviation found (2026-12-09)**: `:toml:test` has a preexisting failure, already red on
  `dev`: `TomlWriterTest.writeCategoryAndValueComments` expects `#Header Comment` whereas the fork
  writer writes `# Header Comment` (the upstream expectation on this test was changed on the fork
  side, not that of the header). No porting task fixes it, and SC-001 forbids touching an existing
  test: the "exit code 0" checkpoints of `:toml:test` therefore read as "no new failure".

**Checkpoint**: environment ready, green base.

---

## Phase 2: Foundational (blocks all the user stories)

**Purpose**: a reliable API check before any API modification, and the port tool used by US3, US4 and
US5.

### japicmp (research R6)

- [X] T004 Rewrite the `japicmp` task of `build.gradle.kts` (root) according to "Reference
  implementation" of [research.md](research.md) R6:
  - add the `https://repo.neotamia.re/snapshots` repository, the `japicmpBaseline` configuration and
    the `japicmpBaselineVersion` property (default `latest.release`);
  - replace `oldClasspath.from(previousJars)` and `newClasspath.from(newJars)` with `oldArchives`,
    `oldClasspath`, `newArchives` and `newClasspath`;
  - remove the `previousJars` variable;
  - keep `htmlOutputFile`, `onlyBinaryIncompatibleModified`, `failOnSourceIncompatibility`,
    `compatibilityChangeExcludes` and `classExcludes` identical.

  **Done when**: `./gradlew japicmp` and `./gradlew japicmp -PjapicmpBaselineVersion=3.10.5` exit with
  code 0, and `grep -c previousJars build.gradle.kts` shows `0`.
- [X] T005 Counter-check of T004, without commit.
  1. In `core/src/main/java/re/neotamia/nightconfig/core/serde/SerdeContext.java`, remove `public`
     from `getSerializer()`.
  2. `./gradlew japicmp` MUST fail, and its output MUST contain `Detected binary changes`.
  3. Undo: `git checkout -- core/src/main/java/re/neotamia/nightconfig/core/serde/SerdeContext.java`.

  **Done when**: step 2 failed as expected, and `git status --short core/` is empty.
  Depends on T004.
- [X] T006 [P] Remove the `japicmp-previous-version/` directory (`git rm -r japicmp-previous-version`).
  In `CONTRIBUTING.md`, rewrite the "How to check for backward-compatibility" section: reference
  downloaded automatically (latest release on `repo.neotamia.re/snapshots`), command
  `./gradlew japicmp`, override `-PjapicmpBaselineVersion=<version>`, JDK 21, report in
  `build/reports/japicmp.html`.
  **Done when**: `test ! -e japicmp-previous-version && grep -q japicmpBaselineVersion CONTRIBUTING.md`.
  Depends on T004.
- [X] T007 [P] In `.github/workflows/test.yml`, add under `jobs.test.with` the line
  `test-command: "./gradlew test japicmp --continue"`, at the same level as `submodules` and `codecov`.
  `--continue` is necessary: without it, a failing test stops Gradle before `japicmp`.
  **Done when**: `grep -q 'test-command: "./gradlew test japicmp --continue"' .github/workflows/test.yml`.
  Depends on T004.
  **Commit (T004 to T007)**: `build(api): check API compatibility against the last published release`.

### Port tool (contract upstream-sync-registry § 2, research R8)

- [X] T008 [P] Write the rewriting test, which must be red.
  - `scripts/upstream/test/fixtures/sample.patch`: a patch in `git format-patch` format that contains
    the paths `core/src/main/java/com/electronwill/nightconfig/core/A.java`,
    `core/src/main/java17/com/electronwill/nightconfig/core/serde/B.java`,
    `toml/src/test/java11/com/electronwill/nightconfig/toml/CTest.java` and
    `core/src/test/java17/com/electronwill/nightconfig/core/DTest.java`, plus the lines
    `package com.electronwill.nightconfig.core;` and `import com.electronwill.nightconfig.toml.X;`.
  - `scripts/upstream/test/fixtures/sample.expected.patch`: the same patch with the four rules of the
    contract § 2, step 3, applied by hand.
  - `scripts/upstream/test/run.sh` (executable, `set -euo pipefail`): it runs
    `sed -f scripts/upstream/rewrite.sed` on the fixture, compares the output with `diff -u` to the
    expected result, then runs all the `scripts/upstream/test/*_test.sh` files.

  **Expected red**: `scripts/upstream/test/run.sh` fails, because `rewrite.sed` cannot be found.
- [X] T009 Create `scripts/upstream/rewrite.sed`, with exactly the four rules of the contract § 2,
  step 3, one per line and commented. **Done when**: `scripts/upstream/test/run.sh` exits with code 0.
  Depends on T008.
- [X] T010 Write `scripts/upstream/test/port_test.sh`, which must be red. The test creates a throwaway
  git repository with `mktemp -d`:
  - an `up` branch where `core/src/main/java/com/electronwill/nightconfig/core/A.java` lives
    (`package com.electronwill.nightconfig.core;`), with a "Change A" commit that modifies one line;
  - a `main` branch with the same file under `re/neotamia/nightconfig`.

  The throwaway repository configures `user.name` and `user.email` locally, without touching the
  global configuration. On `main`, the test runs
  `scripts/upstream/port.sh --type 'fix(core)' <sha of Change A>` (absolute path of the repository
  script) and checks three things:
  1. the subject of `HEAD` is `fix(core): Change A`;
  2. `git log -1 --format=%B` contains `Upstream-Commit: <full sha>`;
  3. the modified line is present in the `re/neotamia` file.

  A second run of the same call MUST exit with code 2 and a message that contains `already ported`.
  **Expected red**: `scripts/upstream/test/run.sh` fails, because `port.sh` cannot be found.
  Depends on T009.
  **Clarification (revision 2026-12-09)**: the test also covers a subject of more than 78 columns
  (folded by `git format-patch`), a subject that already carries the scope (`core: …`), a commit
  whose two variants of one file rewrite onto the same path, and the conflict path (code 1, real
  conflict markers, no commit, porting procedure displayed).
- [X] T011 Create `scripts/upstream/port.sh` (executable, `set -euo pipefail`), conforming to the
  contract § 2.
  - It requires a clean worktree.
  - It requires each SHA to exist locally (`git cat-file -e <sha>^{commit}`). Otherwise, it shows
    `run: git fetch upstream` and exits with code 2.
  - It uses `scripts/upstream/rewrite.sed`, whose path is resolved from the location of the script.
  - It rewrites the subject as `<type>: <upstream subject>` and adds the trailer with
    `git interpret-trailers`.
  - It applies with `git am -3`.
  - On conflict, it exits with code 1 and shows the files in conflict and what to do next.
  - It requests `git format-patch --full-index`, removes the continuation lines of the folded subject,
    removes the scope of the upstream subject when it is already there, and refuses (code 2, nothing is
    applied) a commit whose rewriting would land two files on one path.

  Messages in English.
  **Done when**: `scripts/upstream/test/run.sh` exits with code 0, and `shellcheck scripts/upstream/*.sh`
  reports no error (if `shellcheck` is installed). Depends on T010.
  **Commit (T008 to T011)**: `build(sync): add upstream port script with package rewriting`.

**Checkpoint**: `./gradlew japicmp` is reliable, and `port.sh` is tested. US1 and US2 can start as early
as T007. US3 and US4 start after T011, in parallel only if each has its own worktree.

---

## Phase 3: User Story 1 - Plugging in an alternative conversion engine (Priority: P1) 🎯 MVP

**Goal**: two public contracts, implemented by the default engine, accepted by `SerdeContext`, and used
by typed access, including with a generic type.

**Independent Test**: `./gradlew :core:test --tests '*SerdeEngineContractTest*' --tests '*DefaultEngineContractTest*'`,
then `./gradlew japicmp`.

- [X] T012 [P] [US1] Create `core/src/main/java/re/neotamia/nightconfig/core/serde/ConfigSerializer.java`,
  conforming to the serde-engine-api contract § 1 and to data-model § 1 `ConfigSerializer.Invariants`
  (output in configuration types, errors as `SerdeException`): exact signatures, Javadoc of rules S1 to
  S3, default method
  `serializeFields(Object, Supplier<C>)` implemented. **Done when**:
  `./gradlew :core:compileJava`. Depends on Phase 2.
- [X] T013 [P] [US1] Create `core/src/main/java/re/neotamia/nightconfig/core/serde/ConfigDeserializer.java`,
  conforming to the serde-engine-api contract § 2 and to data-model § 2 `ConfigDeserializer.Invariants`
  (input never `null`, result assignable to the requested type, errors as `SerdeException` /
  `SerdeAssertException`): exact signatures, Javadoc of rules D1 to D3.
  - Default method `deserializeFields(UnmodifiableConfig, Supplier)`: creates the object, calls
    `deserializeFields(source, object)`, then returns it.
  - Default method `deserializeToRecord`: throws `IllegalArgumentException` if
    `!recordClass.isRecord()`, otherwise returns `deserialize(source, recordClass)`.

  **Done when**: `./gradlew :core:compileJava`. Depends on Phase 2.
- [X] T014 [US1] Write the contract test
  `core/src/test/java/re/neotamia/nightconfig/core/serde/external/SerdeEngineContractTest.java`,
  in the `re.neotamia.nightconfig.core.serde.external` package. The different package proves that
  everything is public (SC-002). The file must import only public types.
  - **Test engine**: a nested class `RecordingEngine implements ConfigSerializer, ConfigDeserializer`
    that converts by hand a `record Point(int x, int y)` to and from a `Config` `{x, y}`, and a
    `List<Point>` to and from a `List<Config>`. It records each call (method and `Type` received) and
    uses no class of the default engine.
  - **Parameterized type**: a small local implementation of `java.lang.reflect.ParameterizedType` for
    `List<Point>` (`TypeConstraint.ManuallyParameterized` is not public).

  Cases, one `@Test` each:
  - (a) `setTyped("p", point)` then `getTyped("p", Point.class)` return an equal point, and both calls
    go through the engine (US1, scenario 1);
  - (b) `getTyped("l", typeListPoint)` and
    `getTypedOrElse(List.of("l"), typeListPoint, defaultValue)`: the engine receives a
    `ParameterizedType` equal to `typeListPoint`, and the result is a `List<Point>`
    (US1, scenario 5; contract § 6, T2);
  - (c) an engine that throws `new SerdeException("bad")`: `getTyped` propagates the same instance
    (`assertSame`). Same thing with `new SerdeAssertException("bad", cause)` (US1, scenario 4);
  - (d) with the external engine, `getSerializer()` and `getDeserializer()` throw
    `IllegalStateException`, whose message contains `getConfigSerializer` (respectively
    `getConfigDeserializer`); `getConfigSerializer()` returns the engine (contract § 5, C2);
  - (e) mixed context (`ObjectSerializer.standard()` and external engine for reading):
    `registerTypeAdapter(adapter)` throws `IllegalStateException`, and a following `setTyped` with a
    type that only the adapter would be able to handle behaves as before the call, proof that no
    partial registration took place (C2, C3);
  - (f) `new SerdeContext(ObjectSerializer.standard(), ObjectDeserializer.standard())`:
    `getSerializer()` returns the same instance (US1, scenario 2);
  - (g) `getTyped` on an absent key returns `null` without calling the engine (C1);
  - (h) an engine that does not override `deserializeToRecord`: the call delegates to `deserialize`, and
    `deserializeToRecord(config, (Class) String.class)` throws `IllegalArgumentException`;
  - (i) without an attached `SerdeContext`, `getTyped("p", typeListPoint)` throws
    `IllegalStateException` (T1).

  **Expected red**: `./gradlew :core:compileTestJava` fails. The errors concern the
  `SerdeContext(ConfigSerializer, ConfigDeserializer)` constructor, `getConfigSerializer`,
  `getTyped(…, Type)` and the access to the `SerdeException` constructors. Depends on T012 and T013.
- [X] T015 [P] [US1] Write
  `core/src/test/java/re/neotamia/nightconfig/core/serde/DefaultEngineContractTest.java`:
  - `ConfigSerializer s = ObjectSerializer.standard();` and
    `ConfigDeserializer d = ObjectDeserializer.standard();` compile;
  - `d.deserialize(List.of(1, 2), <List<Integer>>)` returns `[1, 2]`;
  - `d.deserialize(sectionConfig, Pojo.class)` fills the fields of a test POJO;
  - `d.deserialize("B", MyEnum.class)` returns `MyEnum.B`;
  - for the same inputs, `new SerdeContext(ObjectSerializer.standard(), ObjectDeserializer.standard()).deserialize(raw, Cls.class)`
    gives the same result as `d.deserialize(raw, Cls.class)` (default behavior unchanged, FR-002).

  **Expected red**: `./gradlew :core:compileTestJava` reports errors in
  `DefaultEngineContractTest` (no `implements`, no `deserialize(Object, Type)`). Depends on T012 and
  T013.
- [X] T016 [US1] Make `public` the two constructors of
  `core/src/main/java/re/neotamia/nightconfig/core/serde/SerdeException.java` and those of
  `core/src/main/java/re/neotamia/nightconfig/core/serde/SerdeAssertException.java`, adding a Javadoc to
  each (contract § 4; data-model § 4 `SerdeException.External creation` and
  `SerdeAssertException.External creation`). Nothing else changes: `SerdeAssertException` stays
  `final`.
  **Done when**: `./gradlew :core:compileJava`.
- [X] T017 [US1] Make the two classes of the default engine implement the contracts (contract § 3).
  - `core/src/main/java/re/neotamia/nightconfig/core/serde/ObjectSerializer.java`: add
    `implements ConfigSerializer`, and nothing else.
  - `core/src/main/java/re/neotamia/nightconfig/core/serde/ObjectDeserializer.java`: add
    `implements ConfigDeserializer`. Add, just after `deserializeToRecord`, the public method
    `<T> T deserialize(Object configValue, Type targetType)`, with its Javadoc, which returns
    `(T) new DeserializerContext(this).deserializeValue(configValue, new TypeConstraint(targetType))`.

  **Done when**: `./gradlew :core:compileTestJava 2>&1 | grep -c DefaultEngineContractTest` shows `0`.
  Depends on T012, T013 and T015.
- [X] T018 [US1] Modify `core/src/main/java/re/neotamia/nightconfig/core/serde/SerdeContext.java`
  according to the serde-engine-api contract § 5 (C1 to C3) and to data-model § 3:
  - the `SerdeContext.serializer` / `SerdeContext.deserializer` fields typed by the contracts, not null
    (`Objects.requireNonNull` in the new constructor);
  - the old constructor delegates to the new one;
  - `getSerializer()` and `getDeserializer()`: `instanceof`, otherwise `IllegalStateException`;
  - `registerTypeAdapter` checks both sides before modifying anything;
  - `deserialize(Object, Class)` and `deserialize(Object, Type)` delegate to
    `deserializer.deserialize(raw, type)` after the `null` short-circuit;
  - `serialize` delegates to `serializer.serialize(value, Config::inMemory)`;
  - class Javadoc completed (external engine).

  `Builder` does not change. Depends on T016 and T017.
- [X] T019 [US1] Add in `core/src/main/java/re/neotamia/nightconfig/core/UnmodifiableConfig.java`, just
  after the existing `getTypedOrElse(…, Class<T>, …)` variants, the four default methods of the
  contract § 6 (`getTyped(String, Type)`, `getTyped(List<String>, Type)`,
  `getTypedOrElse(String, Type, T)`, `getTypedOrElse(List<String>, Type, T)`), with the same
  `IllegalStateException` message (T1) and a Javadoc. Import `java.lang.reflect.Type`.
  **Done when**: `./gradlew :core:test` exits with code 0 (including T014 and T015). Depends on T018.
- [X] T020 [US1] Check non-regression: `./gradlew test-everything japicmp`.
  **Done when**: exit code 0. If japicmp fails, fix the code (not the exclusions, SC-007).
  **Commit (T012 to T020)**: `feat(core): add pluggable serde engine contracts`.
- [X] T021 [P] [US1] In `README.md`, section "SerdeContext: Type-Aware Config Operations", add a
  subsection "Using another serialization engine". It shows a `SerdeContext` built with an external
  `ConfigSerializer` and `ConfigDeserializer`, `getTyped(path, Type)` for a generic list, and recalls
  that `registerTypeAdapter` only applies to the default engine.
  **Done when**: `grep -q ConfigDeserializer README.md`.
  **Commit**: `docs(core): document pluggable serde engines`. Depends on T020.

**Checkpoint**: US1 is deliverable on its own. This is the unblocking of NTConfig 003.

---

## Phase 4: User Story 2 - Safe YAML loading, proven by a test (Priority: P1)

**Goal**: an identical and safe behavior on both YAML read paths, conforming to the yaml-unknown-tags
contract.

**Independent Test**: `./gradlew :yaml:test --tests '*YamlSafetyTest*'`.

- [X] T022 [P] [US2] Create `yaml/src/main/java/re/neotamia/nightconfig/yaml/UnknownTagPolicy.java`
  (Javadoc of the yaml-unknown-tags contract § 1). Values: data-model § 5 `UnknownTagPolicy.REJECT`
  (default value) and `UnknownTagPolicy.KEEP_RAW`. **Done when**: `./gradlew :yaml:compileJava`. Depends on Phase 2.
- [X] T023 [US2] Carry the policy without changing the behavior (contract § 1).
  - `yaml/src/main/java/re/neotamia/nightconfig/yaml/YamlFormat.java`: `unknownTagPolicy` field, new
    factory `configuredInstance(LoadSettings, DumpSettings, UnknownTagPolicy)` and accessor
    `getUnknownTagPolicy()`. The existing factories and `LOCAL_DEFAULT_FORMAT` use `REJECT`.
  - `yaml/src/main/java/re/neotamia/nightconfig/yaml/YamlParser.java`: `unknownTagPolicy` field, read
    from the format in `YamlParser(YamlFormat)`; `REJECT` in `YamlParser()` and
    `YamlParser(LoadSettings)`.

  **Done when**: `./gradlew :yaml:test` exits with code 0, without a behavior change.
  Depends on T022.
- [X] T024 [P] [US2] Create the test sentinel classes.
  - `yaml/src/test/java/re/neotamia/nightconfig/yaml/SafetyCounters.java`: `public final class` with
    `public static final AtomicInteger LOADS` and `INSTANCES`.
  - `yaml/src/test/java/re/neotamia/nightconfig/yaml/SafetySentinel.java`: `public class`, whose static
    initializer increments `SafetyCounters.LOADS`, and whose public no-argument and `(String)`
    constructors increment `SafetyCounters.INSTANCES`.

  The tests never reference `SafetySentinel` directly, only by its name as a string in the YAML.
  **Done when**: `./gradlew :yaml:compileTestJava`.
- [X] T025 [US2] Write `yaml/src/test/java/re/neotamia/nightconfig/yaml/YamlSafetyTest.java`.
  - Parameterized tests (JUnit `@ParameterizedTest`) on the path: `PLAIN` (destination
    `Config.inMemory()`) and `COMMENTED` (destination `CommentedConfig.inMemory()`). Parser:
    `YamlFormat.configuredInstance(YamlFormat.LOAD_SETTINGS, YamlFormat.DUMP_SETTINGS, policy).createParser()`,
    method `parse(new StringReader(yaml), destination, ParsingMode.REPLACE)`.
  - Cover each row of the table of the yaml-unknown-tags contract § 2, for both policies, including the
    recursive key `&k [*k]: 1` (constitution IV, FR-012).
    Add `a: !!re.neotamia.nightconfig.yaml.SafetySentinel x` and
    `a: !!re.neotamia.nightconfig.yaml.SafetySentinel {b: 1}`. The alias bomb is generated by code: 10
    levels, 9 references per level.
  - Assertions:
    - `REJECT`: `ParsingException`, and a message of the cause chain contains the name of the tag
      (`foo`, `java.io.File`, `SafetySentinel`) **and** the word `line`, which gives the position
      (FR-011, Y3);
    - `KEEP_RAW`: the expected values (`String`, `List`, `Config`);
    - always: no value of the configuration, traversed recursively, is an
      `org.snakeyaml.engine.v2.nodes.Node` (Y1);
    - after each case: `SafetyCounters.LOADS.get() == 0` and `SafetyCounters.INSTANCES.get() == 0`
      (Y2, SC-003);
    - the "self-referencing structure" cases expect `assertThrows(ParsingException.class, …)`, which
      fails if an `Error` escapes (Y4).

  **Expected red**: `./gradlew :yaml:test --tests '*YamlSafetyTest*'` fails. Expected failures,
  according to the finding of research R7:
  - `COMMENTED` in `REJECT`: the three unknown tags, the duplicate key, the non-scalar key and the
    recursive key (entries silently lost);
  - both paths: the self-referencing structure; `PLAIN`: the recursive key (`StackOverflowError`);
  - all the `KEEP_RAW` cases with a tag.

  Depends on T023 and T024.
- [X] T026 [US2] Fix the commented path in
  `yaml/src/main/java/re/neotamia/nightconfig/yaml/YamlParser.java` (`parseNodeWithComments` and
  `convertScalarValue`), according to the yaml-unknown-tags contract § 2 (Y1, Y3, Y5):
  - **tags**: on each node (scalar, sequence, table), a tag outside `Tag.STR`, `Tag.INT`, `Tag.FLOAT`,
    `Tag.BOOL`, `Tag.NULL`, `Tag.SEQ` and `Tag.MAP` is unknown. In `REJECT`, it throws
    `ParsingException` with the tag and `node.getStartMark()` (line and column); in `KEEP_RAW`, it is
    handled as `STR`, `SEQ` or `MAP` according to the nature of the node;
  - **keys**: a non-scalar key, including a recursive key, throws `ParsingException`; a key already seen
    in the same table throws `ParsingException` if `!loadSettings.getAllowDuplicateKeys()`;
  - **no stored `Node`**: remove the final `return value;` of `convertScalarValue`.

  **Done when**: in `YamlSafetyTest`, all the `COMMENTED` cases pass, except the self-referencing
  structure. The recursive key is already rejected as a non-scalar key. Depends on T025.
- [X] T027 [P] [US2] Create `yaml/src/main/java/re/neotamia/nightconfig/yaml/KeepRawTagConstructor.java`
  (new file, package-private `final` class), which extends
  `org.snakeyaml.engine.v2.constructor.StandardConstructor`. Override
  `protected Optional<ConstructNode> findConstructorFor(Node node)`: if `super` returns an empty
  result, return `Optional.ofNullable(tagConstructors.get(t))`, where `t` is `Tag.STR`, `Tag.SEQ` or
  `Tag.MAP` according to `node.getNodeType()`.
  **Done when**: `./gradlew :yaml:compileJava`. Depends on T023.
- [X] T028 [US2] In `YamlFormat.java`, build `Load` with
  `new Load(loadSettings, new KeepRawTagConstructor(loadSettings))` when the policy is `KEEP_RAW`, and
  `new Load(loadSettings)` otherwise. **Done when**: all the `PLAIN` cases in `KEEP_RAW` of
  `YamlSafetyTest` pass, except the self-referencing structure and the recursive key.
  Depends on T026 and T027.
- [X] T029 [US2] Self-referencing structures and recursive keys (Y4, research R7, point 5) in
  `yaml/src/main/java/re/neotamia/nightconfig/yaml/YamlParser.java`. Findings of 2026-12-02: `a: &r [*r]`
  overflows in `convertValue`; `&k [*k]: 1` overflows in SnakeYAML Engine (`ArrayList.hashCode` of the
  key) before any fork code.
  - Add a private method `checkNoRecursion(Node root)`. It walks `MappingNode` (keys and values) and
    `SequenceNode`, with an identity set of the nodes on the current path, and throws
    `ParsingException("recursive YAML structure at line N")` (line taken from `getStartMark()`) if a
    node reappears on its own path.
  - `COMMENTED` path: call `checkNoRecursion` just after `compose.composeReader(reader)`.
  - `PLAIN` path: replace `yaml.loadFromReader(reader)` with `new Compose(loadSettings).composeReader(reader)`,
    then `checkNoRecursion`, then the construction
    `constructor.constructSingleDocument(Optional.of(node))`. `constructor` is
    `new KeepRawTagConstructor(loadSettings)` in `KEEP_RAW` and `new StandardConstructor(loadSettings)`
    otherwise; it is created on each call of `parse`, because a constructor keeps state. An empty
    document (`Optional.empty()`) changes nothing, as today.
  - Do not catch `StackOverflowError`.
  **Done when**: `./gradlew :yaml:test` exits with code 0 (including all of `YamlSafetyTest`).
  Depends on T028.
  **Commit (T022 to T029)**: `fix(yaml): apply the same safety checks on both YAML read paths`,
  with in body "Adds UnknownTagPolicy (REJECT by default, KEEP_RAW opt-in)."
- [X] T030 [P] [US2] In `README.md`, YAML section: the default behavior faced with unknown tags, and
  `YamlFormat.configuredInstance(…, UnknownTagPolicy.KEEP_RAW)`.
  **Done when**: `grep -q UnknownTagPolicy README.md`.
  **Commit**: `docs(yaml): document unknown tag policy`. Depends on T029.

**Checkpoint**: US2 is deliverable on its own. The proof that drops `9c3631b` exists: it is
`YamlSafetyTest`.

---

## Phase 5: User Story 3 - Record deserialization fixed (Priority: P2)

**Goal**: port `77d6684`, `311c857` and `bd97c85` (research R8).

**Independent Test**: `./gradlew :core:test --tests '*SerdeWithRecordTest*' --tests '*SerdeRecordKeyTest*'`.

- [X] T031 [US3] Write `core/src/test/java/re/neotamia/nightconfig/core/serde/SerdeRecordKeyTest.java`
  (fork-specific test):
  - (a) `record Settings(int maxPlayers, String serverName)`, serialized then deserialized by
    `ObjectSerializer` and `ObjectDeserializer` built with
    `withNamingStrategy(NamingStrategy.SNAKE_CASE)`: the round trip returns an equal record, and the
    configuration contains `max_players`;
  - (b) a record whose component carries `@SerdeKey("custom")` is read from `custom`;
  - (c) a record with a component that is another record, or a POJO, is read from a sub-configuration
    (`311c857`);
  - (d) a configuration without the entry of a component: the `SerdeException` message contains the name
    of the record class and the missing key (US3, scenario 2).

  **Expected red**: `./gradlew :core:test --tests '*SerdeRecordKeyTest*'` fails, at least on (a), (b)
  and (c). Depends on Phase 2.
- [X] T032 [US3] Port the three commits:
  `scripts/upstream/port.sh --type 'fix(core)' 77d6684 311c857 bd97c85`. Resolve the conflicts of
  `core/src/main/java/re/neotamia/nightconfig/core/serde/ConfigToPojoDeserializer.java`:
  - component key: `ctx.configKey(field)`, the method inherited from `AbstractDeSerializerContext`, and
    not the private `configKey` method added by upstream (do not port it);
  - `ctx.deserializeValue(configValue, resultType)`: the fork signature takes a nullable
    `TypeConstraint`, not an `Optional`;
  - keep `deserializeToRecord(value, cls, ctx)` with the context as parameter.

  For `core/src/test/java/re/neotamia/nightconfig/core/serde/SerdeWithRecordTest.java`, keep the fork
  tests and add those of upstream. After each conflict: `git add` the files, then `git am --continue`.
  **Proof of the red**, once the three commits are applied:
  1. `git checkout HEAD~3 -- core/src/main/java/re/neotamia/nightconfig/core/serde/ConfigToPojoDeserializer.java`;
  2. `./gradlew :core:test --tests '*SerdeWithRecordTest*'` MUST fail;
  3. `git checkout HEAD -- core/src/main/java/re/neotamia/nightconfig/core/serde/ConfigToPojoDeserializer.java`.

  **Done when**: `git log -3 --format=%B | grep -c '^Upstream-Commit:'` shows `3`, and
  `./gradlew :core:test` exits with code 0 (including T031). Depends on T031.
- [X] T033 [US3] `./gradlew japicmp`. **Done when**: exit code 0.
  **Commit**: `test(core): cover record component keys with naming strategy`. This commit contains T031
  alone. Depends on T032.
- [X] T034 [US3] Announce the record key change (FR-024) in the changelog.
  release-please builds the changelog from the commit subjects. A `test(core)` commit only appears in
  "Tests", and a `BREAKING CHANGE` trailer would bump the version to major: neither is used.
  1. Create an empty commit:
     `git commit --allow-empty -m "fix(core): read record components with the naming strategy" -m "Record components are now read with the same keys as written: @SerdeKey (or @SerdeConfig) first, then the naming strategy. Records read with a non-identity naming strategy now use the transformed keys."`.
  2. If the PR is merged by squash, copy this message into the body of the PR, between the
     `BEGIN_COMMIT_OVERRIDE` and `END_COMMIT_OVERRIDE` lines, with the other wanted entries
     (release-please mechanism). Report it in the PR description.
  3. Also copy the `Upstream-Commit:` trailers of the ported commits into this body: a squash merge
     rewrites the fork SHAs, and it is through these trailers that `check.sh` proves the `ported` lines
     of the registry (R4, contract upstream-sync-registry § 1).

  **Done when**:
  `git log --format=%s dev..HEAD | grep -qx 'fix(core): read record components with the naming strategy'`.
  Depends on T033.

**Checkpoint**: US3 is deliverable. SC-004 is reached for records.

---

## Phase 6: User Story 4 - TOML 1.1 (Priority: P2)

**Goal**: port `71da4cc`, `8e767c2`, `d47ee2a`, `7d4b04f`, `9d2c956` (`toml/` hunks) and `6c02403`. The
default version stays `v1_0` (research R8; data-model § 6 `TomlVersion`).

**Independent Test**: `./gradlew :toml:test :test-multiple:test`.

> US3 and US4 touch different files, but `port.sh` works on the current branch.
> They can only move forward in parallel in two worktrees, rebased on each other at the end.

- [X] T035 [US4] Write the TOML 1.0 non-regression guard (US4, scenario 2), **before** any porting.
  - `toml/src/test/resources/roundtrip-v1.0.toml`: tables, arrays of tables, multiline literal strings,
    dates, hexadecimal integers, comments.
  - `toml/src/test/resources/roundtrip-v1.0.expected.toml`: the result of reading then rewriting this
    file by `TomlParser` and `TomlWriter`, **generated with the current fork code**.
  - `toml/src/test/java/re/neotamia/nightconfig/toml/TomlRoundTripTest.java`: reads the first file
    again, rewrites it, and compares to the second.

  **Done when**: `./gradlew :toml:test --tests '*TomlRoundTripTest*'` passes on the current code.
  **Commit**: `test(toml): add TOML 1.0 round-trip regression guard`. Depends on Phase 2.
- [X] T036 [US4] `scripts/upstream/port.sh --type 'fix(toml)' 71da4cc`. Conflict expected in
  `buildSrc/src/main/kotlin/night-config-lib.gradle.kts`: keep the fork version
  (`git checkout --ours -- buildSrc/src/main/kotlin/night-config-lib.gradle.kts`), then `git add`, then
  `git am --continue`.
  **Proof of the red**: `git checkout HEAD~1 -- toml/src/main/java/re/neotamia/nightconfig/toml/StringWriter.java`,
  then `./gradlew :toml:test --tests '*TomlWriterTest*'` MUST fail, then
  `git checkout HEAD -- toml/src/main/java/re/neotamia/nightconfig/toml/StringWriter.java`.
  **Done when**: `./gradlew :toml:test` exits with code 0, and
  `git show --stat HEAD | grep -c buildSrc` shows `0`. Depends on T035.
- [X] T037 [US4] `scripts/upstream/port.sh --type 'feat(toml)' 8e767c2`, then
  `scripts/upstream/port.sh --type 'fix(toml)' d47ee2a`.
  - Version: data-model § 6 `TomlVersion.v1_0` (default value, to be kept) and `TomlVersion.v1_1`. Do
    not change the initial value of `tomlVersion` ported in `TomlParser.java`.
  - Conflicts expected in `toml/src/main/java/re/neotamia/nightconfig/toml/StringParser.java` and
    `TableParser.java`: keep the fork code and add the upstream branches conditioned by
    `parser.getTomlVersion()`.
  - `d47ee2a` changes the submodule pointer: then run
    `git submodule update --init test-multiple/src/test/resources/toml-test`.

  **Proof of the red**: `git checkout HEAD~2 -- toml/src/main`, then
  `./gradlew :toml:test :test-multiple:test` MUST fail (compilation of the ported tests or TOML 1.1
  tests), then `git checkout HEAD -- toml/src/main`.
  **Done when**: `./gradlew :toml:test :test-multiple:test` exits with code 0, and
  `git ls-tree HEAD test-multiple/src/test/resources/toml-test` gives the same SHA as
  `git ls-tree upstream/master test-multiple/src/test/resources/toml-test`. Depends on T036.
- [X] T038 [US4] `scripts/upstream/port.sh --type 'fix(toml)' 7d4b04f`. Conflict expected in
  `toml/src/test/java/re/neotamia/nightconfig/toml/TomlParserTest.java`: keep the tests of both sides.
  **Proof of the red**: `git checkout HEAD~1 -- toml/src/main/java/re/neotamia/nightconfig/toml/ValueParser.java`,
  then `./gradlew :toml:test --tests '*TomlParserTest*'` MUST fail, then
  `git checkout HEAD -- toml/src/main/java/re/neotamia/nightconfig/toml/ValueParser.java`.
  **Done when**: `./gradlew :toml:test` exits with code 0. Depends on T037.
- [X] T039 [US4] `scripts/upstream/port.sh --type 'docs(toml)' 9d2c956`. Conflicts expected:
  - `yaml/src/main/java/re/neotamia/nightconfig/yaml/YamlFormat.java`: hunk irrelevant, to remove with
    `git checkout --ours -- yaml/src/main/java/re/neotamia/nightconfig/yaml/YamlFormat.java`;
  - `toml/src/main/java/re/neotamia/nightconfig/toml/TomlParser.java`: keep the upstream Javadoc and the
    fork code.

  **Done when**: `./gradlew :toml:javadoc` exits with code 0, and `git show --stat HEAD | grep -c yaml/`
  shows `0`. Depends on T038.
- [X] T040 [US4] `scripts/upstream/port.sh --type 'docs' 6c02403`. Conflict expected in `README.md`: the
  line of the format list becomes `- [TOML](https://github.com/toml-lang/toml) v1.0 and v1.1`.
  **Done when**: `grep -q 'v1.0 and v1.1' README.md`. Depends on T039.
- [X] T041 [US4] Write `toml/src/test/java/re/neotamia/nightconfig/toml/TomlVersionDefaultTest.java`.
  It checks that `new TomlParser().getTomlVersion() == TomlVersion.v1_0`, that a construction specific to
  TOML 1.1 ported from the upstream tests is rejected by default, and that it is accepted after
  `setTomlVersion(TomlVersion.v1_1)`.
  This test pins a fork choice (default `v1_0`): it is green from its creation, and that is intended.
  **Done when**: `./gradlew :toml:test :test-multiple:test japicmp` exits with code 0, including
  `TomlRoundTripTest` unchanged.
  **Commit**: `test(toml): pin TOML 1.0 as the default parser version`. Depends on T040.

**Checkpoint**: US4 is deliverable. SC-004 is reached for TOML.

---

## Phase 7: User Story 5 - Sync registry and alert (Priority: P3)

**Goal**: complete registry, local and weekly check (contract upstream-sync-registry § 1, § 3 and § 4;
data-model § 7 and § 8).

**Independent Test**: `scripts/upstream/check.sh --ref upstream/master; echo $?` shows `0`.

- [X] T042 [US5] `scripts/upstream/port.sh --type 'build(deps)' 9e61e56`. The commit applies cleanly.
  **Done when**: `grep -q 'foojay-resolver-convention") version "1.0.0"' settings.gradle.kts` and
  `./gradlew help` exit with code 0. Depends on Phase 2.
- [X] T043 [P] [US5] Write `scripts/upstream/test/check_test.sh`, which must be red. The test creates a
  throwaway repository with `mktemp -d`: a base commit, three ordinary commits and a merge commit of a
  side branch. Cases checked:
  - complete registry → code 0;
  - one line removed → code 1, and the missing SHA in the output;
  - invalid registries (unknown status; `declined` without reason; `ported` without the
    `Upstream-Commit` trailer, or citing a fork SHA or a `#n`; duplicate SHA; absent base) → code 2,
    one case per rule R1 to R7 of the contract § 1;
  - the merge is never requested;
  - `--format issue` produces a Markdown table with a link
    `https://github.com/TheElectronWill/night-config/commit/<sha>`.

  **Expected red**: `scripts/upstream/test/run.sh` fails, because `check.sh` cannot be found.
  **Clarification (revision 2026-12-09)**: the R4 case is checked in both directions. A `ported`
  line is valid when an `Upstream-Commit: <upstream sha>` trailer of the history proves it (the test
  sets it in the body of a merge commit, as a squash merge does), and invalid when it only cites a
  fork SHA or a free note.
- [X] T044 [US5] Create `scripts/upstream/check.sh` (executable, `set -euo pipefail`, messages in
  English), conforming to the contract § 3 and to rules R1 to R7 of § 1, which implement data-model § 7
  `Header.fork base` (a single base) and `Entry.upstream SHA` (at least 7 characters, unique), as well
  as `Entry.status` (`ported`, `pending` or `declined`). Options `--registry` (default
  `UPSTREAM-SYNC.md`), `--ref` (default `upstream/master`) and `--format text|issue`.
  **Done when**: `scripts/upstream/test/run.sh` exits with code 0. Depends on T043.
- [X] T045 [US5] Create `UPSTREAM-SYNC.md` at the root, in the format of the contract § 1 (data-model § 7
  `Header` and `Entry`, including `Entry.status` and `Entry.detail`).
  - The 12 lines follow the "planned initial content", with the final statuses.
  - Each `ported` is proven by the `Upstream-Commit: <upstream sha>` trailer of its fork commit
    (`git log --format=%B | grep "^Upstream-Commit: <full sha>"`). The Detail column cites no fork SHA:
    a squash merge rewrites them all, whereas it keeps the body of the merged commit. For `6c02403`,
    the trailer is in the commit of T040.
  - `9c3631b` (`declined`) cites `yaml/src/test/java/re/neotamia/nightconfig/yaml/YamlSafetyTest.java`.
  - A "Porting a change" section describes the procedure: `git fetch upstream`, `port.sh --type …`,
    conflict resolution, proof of the red (model of T032), update of the registry line, then `check.sh`.

  **Done when**: `scripts/upstream/check.sh --ref upstream/master; echo $?` shows `0`, and
  `grep -c '| ported |' UPSTREAM-SYNC.md` shows `10`. Depends on T029, T034, T041, T042 and T044.
- [X] T046 [P] [US5] Write `scripts/upstream/test/sync_issue_test.sh`, which must be red. A fake `gh`
  (temporary script passed through the `GH` variable) records its arguments in a file. It simulates the
  state "`upstream-sync` issue number 7 open" or "no issue" according to an environment variable of the
  test. Cases, one per row of the table of the contract upstream-sync-registry § 4:
  - missing and no issue → calls `label create upstream-sync` then `issue create`;
  - missing and issue number 7 → `issue edit 7` with `--title` and `--body-file`, without
    `issue create`;
  - up to date and issue number 7 → `issue comment 7` then `issue close 7`;
  - up to date and no issue → no write call;
  - invalid registry (code 2) → exit with code 2, no call.

  Uniqueness check: two successive runs of the "missing" case, the second simulating the issue created
  by the first, give a single `issue create` (data-model § 8 `Notification.Key`: at most one open
  issue).
  **Expected red**: `scripts/upstream/test/run.sh` fails, because `sync-issue.sh` cannot be found.
  Depends on T044.
- [X] T047 [US5] Create `scripts/upstream/sync-issue.sh` (executable, `set -euo pipefail`), conforming
  to the contract § 4 and to data-model § 8 (`Notification.Key`, `Notification.Content`,
  `Notification.Closing`). The GitHub CLI is called through `"${GH:-gh}"`. Issue lookup:
  `issue list --label upstream-sync --state open --json number --jq '.[0].number'`.
  **Done when**: `scripts/upstream/test/run.sh` exits with code 0. Depends on T046.
- [X] T048 [US5] Create `.github/workflows/upstream-sync.yml`, conforming to the contract § 4:
  `schedule` `0 6 * * 1` and `workflow_dispatch`; permissions `contents: read` and `issues: write`;
  `actions/checkout` with `fetch-depth: 0`; `git fetch --no-tags https://github.com/TheElectronWill/night-config.git master`.
  The following steps chain together:
  1. `scripts/upstream/check.sh --ref FETCH_HEAD --format issue > "$RUNNER_TEMP/body.md"`, with
     `set +e` to keep the exit code;
  2. `scripts/upstream/sync-issue.sh "$code" "$RUNNER_TEMP/body.md" "$(git rev-parse FETCH_HEAD)"`,
     with `GH_TOKEN: ${{ github.token }}`.

  The workflow contains no other issue logic.
  **Done when**:
  `grep -q "cron: '0 6 \* \* 1'" .github/workflows/upstream-sync.yml && grep -q 'issues: write' .github/workflows/upstream-sync.yml && grep -q sync-issue.sh .github/workflows/upstream-sync.yml`,
  and `actionlint .github/workflows/upstream-sync.yml` reports nothing (if `actionlint` is installed).
  Depends on T047.
- [X] T049 [P] [US5] In `CONTRIBUTING.md`, add an "Upstream synchronization" section pointing to
  `UPSTREAM-SYNC.md` and to `scripts/upstream/`.
  **Done when**: `grep -q UPSTREAM-SYNC.md CONTRIBUTING.md`.
  **Commit (T042 to T049; T042 is already a commit of `port.sh`)**:
  `build(sync): add upstream sync registry and weekly check`. Depends on T045 and T048.

**Checkpoint**: US5 is deliverable (SC-005). SC-006 will become measurable at the next release, which
brings the workflow onto `main` (plan decision).

---

## Phase 8: Polish & Cross-Cutting Concerns

- [X] T050 Complete verification: `./gradlew test-everything japicmp`. **Done when**: exit code 0.
  Depends on all the phases.
  **Deviation found (2026-12-09)**: `--continue --rerun-tasks` runs 2165 tests for 1 failure,
  `TomlWriterTest.writeCategoryAndValueComments` (red on `dev` before this branch, see T003); `japicmp`
  passes. The exit code is therefore 1 and not 0: the preexisting failure is the only one.
- [X] T051 Walk through [quickstart.md](quickstart.md), sections 1 to 6 (section 7 awaits the next
  release).
  **Done when**: each command gives the expected result. Note any deviation in the PR.
  Depends on T050.
  **Finding (2026-12-09)**: §2 green with `latest.release` and with `3.10.5`; §3, 9 tests;
  §4, 22 cases, and the manual trial `a: !foo bar` does throw `ParsingException` on both paths — on the
  `Config` path, the tag is only named by the direct cause (the `ConstructorException` of SnakeYAML),
  which satisfies Y3 of the contract but not the wording
  "mentioning "!foo"" of §4; §5, 6 tests; §6, `check.sh` exits 0.
  **Deviation fixed (2026-12-09)**: the port of `7d4b04f` was not refused as §6 announces.
  `port.sh` tests idempotence by `git log --format=%B HEAD | grep -qx`; with `pipefail`, `git log` dies
  of SIGPIPE as soon as the history exceeds the pipe buffer, and the guard let the port through. The
  test of `port.sh` did not see it (fake repository too small). Fixed by the commit "fix(sync): keep the
  already-ported check working on a large history": the history is captured before being searched, and a
  `git am` that created nothing is reported instead of reporting the previous HEAD as porting commit.
  The case is covered by `port_test.sh`.
- [X] T052 Check the branch history:
  `git log --format=%s dev..HEAD | grep -vE '^(feat|fix|docs|test|build|ci|chore|refactor)(\([a-z0-9-]+\))?!?: '`
  must show nothing. `git log --format=%B dev..HEAD | grep -c '^Upstream-Commit:'` must show `10`.
  Depends on T050.
  **Finding (2026-12-09)**: no output of the first command, `10` for the second, on 32 commits since
  `dev`.

---

## Dependencies & Execution Order

### Phases

| Phase | Depends on | Blocks |
|---|---|---|
| 1 Setup (T001 to T003) | — | everything |
| 2 Foundational (T004 to T011) | 1 | 3 to 7 (japicmp T004 to T007 for all; `port.sh` T008 to T011 for 5, 6 and 7 only) |
| 3 US1 (T012 to T021) | T004 to T007 | 8 |
| 4 US2 (T022 to T030) | T004 to T007 | T045 |
| 5 US3 (T031 to T034) | 2 (`port.sh`) | T045 |
| 6 US4 (T035 to T041) | 2 (`port.sh`) | T045 |
| 7 US5 (T042 to T049) | 2; T045 also awaits T029, T034 and T041 | 8 |
| 8 Polish (T050 to T052) | 3 to 7 | — |

### Critical path

T001 → T002 → T003 → T008 → T009 → T010 → T011 → T035 → T036 → T037 → T038 → T039 → T040 → T041 →
T045 → T049 → T050 → T051 → T052 (19 tasks). T004 to T007 run in parallel with T008 to T011, and must
be finished before T041, which runs `japicmp`.

US4 is the longest chain: six ports in series, five of them with expected conflicts. US1 (MVP) only
depends on T004 to T007 and can be delivered well before.

### Within each story

Red test, then contracts and types, then implementation, then verification (`japicmp` and module tests),
then commit, then documentation.

### Parallel Opportunities

- Phase 2: T006 and T007 in parallel after T004; the T008 to T011 chain in parallel with T004 to T007.
- After T004 to T007: US1 and US2 in parallel (disjoint files, except `README.md`: T021 and T030 touch
  different sections, to be merged). US3 and US4 in parallel only in two worktrees.
- US1: T012 ∥ T013, then T014 ∥ T015.
- US2: T022 ∥ T024; T027 ∥ T026.
- US5: T042 in parallel with T043; T046 in parallel with T045; T049 after T045.

## Parallel Example: User Story 1

```text
Agent A: T012 ConfigSerializer.java       Agent B: T013 ConfigDeserializer.java
Agent A: T014 SerdeEngineContractTest     Agent B: T015 DefaultEngineContractTest
then sequential: T016 → T017 → T018 → T019 → T020 → T021
```

## Parallel Example: User Story 2

```text
Agent A: T022 UnknownTagPolicy → T023 YamlFormat/YamlParser wiring
Agent B: T024 SafetyCounters + SafetySentinel
then: T025 (red) → T026 ∥ T027 → T028 → T029 → T030
```

## Implementation Strategy

### MVP First (User Story 1 only)

1. Phases 1 and 2.
2. Phase 3 (US1). We stop on `./gradlew test-everything japicmp`, and NTConfig 003 can start.

### Incremental Delivery

1. MVP (US1), then US2 (safety, P1).
2. US3 and US4 (ports), then US5 (complete registry and workflow), then Polish.
3. Each phase ends in a green and committed state, which can be reviewed on its own.

## Notes

- Review (Opus): at each checkpoint, re-read the diff of the phase against the cited contract; for the
  ports, the diff against the upstream commit (`git show <sha>`); and check that the "Expected red" were
  actually seen (task log).
- Nothing is pushed. The PR to `dev` is a separate decision.
